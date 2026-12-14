import contextlib
from http.client import HTTPConnection
import io
import json
import tempfile
import threading
import unittest
import uuid
from pathlib import Path
from unittest.mock import Mock, patch

from tools import feedback_delivery as delivery
from tools import feedback_server as server
from tools.tests.test_feedback import image_body, payload, picture


def config(**changes):
    result = dict(version=1, path='/site/feedback',
                  fields=dict(screen=80, description=6000, appVersion=64, platformVersion=32, steps=4000),
                  required=['description', 'appVersion'], max_body=16384, max_images=0,
                  max_image_bytes=1048576, max_image_pixels=4000000, per_ip=5, total=60)
    return dict(result, **changes)


def report():
    return dict(schemaVersion=1, reportId=str(uuid.uuid4()), kind='bug',
                description=' e\u0301\r\n test ', appVersion='1', platformVersion='2')


class PolicyTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)

    def test_exact_keys_and_integers(self):
        validate = server.validate_policy
        for key in config():
            partial = config()
            del partial[key]
            with self.assertRaises(ValueError):
                validate(partial)
        for bad in (None, [], config(extra=1), config(version=2)):
            with self.assertRaises(ValueError):
                validate(bad)
        caps = dict(version=1, max_images=3, max_body=32768, max_image_bytes=5242880,
                    max_image_pixels=16000000, per_ip=10, total=120)
        validate(config(**caps))
        for key, cap in caps.items():
            for bad in (True, False, 1.0, '1', None, -1, cap + 1, 0):
                if key == 'max_images' and type(bad) is int and bad == 0:
                    continue
                with self.subTest(key=key, bad=bad), self.assertRaises(ValueError):
                    validate(config(**{key: bad}))

    def test_paths_fields_and_required(self):
        for path in (None, '/', 'x', '//a', '/a/', '/a//b', '/a/../b', '/a/.', '/a%20b',
                     '/a?b', '/a#b', '/a\\b', '/a b', '/a\n', '/é', '/healthz', '/' + 'a' * 256):
            with self.subTest(path=path), self.assertRaises(ValueError):
                server.validate_policy(config(path=path))
        for required in ([], 'description', ['description'] * 2, ['description', []],
                         ['description', 'function'], ['appVersion']):
            with self.assertRaises(ValueError):
                server.validate_policy(config(required=required))
        for key in ('reportId', 'kind', 'schemaVersion', 'androidVersion', 'email'):
            with self.assertRaises(ValueError):
                server.validate_policy(config(fields=dict(config()['fields'], **{key: 1})))
        for key, limit in dict(config()['fields'], function=200, expected=4000).items():
            for bad in (True, 1.0, 0, limit + 1):
                with self.assertRaises(ValueError):
                    server.validate_policy(config(fields=dict(config()['fields'], **{key: bad})))

    def test_file_and_cli_fail_before_storage(self):
        path = self.root / 'policy.json'
        raw = json.dumps(config())
        for invalid in ('{', '{"version":1,' + raw[1:], raw.replace('"screen":', '"screen":1,"screen":')):
            path.write_text(invalid)
            with self.assertRaises(ValueError):
                server.load_policy(path)
        for extra in ([], ['--policy', str(path)], ['--per-ip', '1'], ['--global-limit', '1']):
            if extra:
                path.write_text(raw)
            with patch('sys.argv', ['receiver', '--policy', str(path), *extra]), patch.object(
                    server, 'connect') as connect, contextlib.redirect_stderr(io.StringIO()):
                with self.assertRaises(SystemExit) as error:
                    server.main()
                self.assertEqual(error.exception.code, 2)
                connect.assert_not_called()

    def test_snapshot_and_normalization(self):
        source = config()
        policy = server.validate_policy(source)
        source['fields'].clear()
        source['required'].clear()
        with self.assertRaises(TypeError):
            policy.fields['screen'] = 1
        value = report()
        normalized = server.normalize(value, policy)
        self.assertEqual(list(normalized), ['schemaVersion', 'reportId', 'kind', *config()['fields']])
        self.assertEqual(normalized['description'], 'é\n test')
        self.assertEqual(normalized['screen'], '')
        for changes in (dict(screen='x' * 81), dict(appVersion=' '), dict(platformVersion='x' * 33),
                        dict(androidVersion='1'), dict(policy={}), dict(schemaVersion=True)):
            with self.assertRaises(ValueError):
                server.normalize(dict(value, **changes), policy)
        del value['appVersion']
        with self.assertRaises(ValueError):
            server.normalize(value, policy)

    def start(self, name, **options):
        http = server.Server(('127.0.0.1', 0), self.root / name, **options)
        self.addCleanup(http.server_close)
        thread = threading.Thread(target=http.serve_forever, args=(0.02,))
        thread.start()
        self.addCleanup(thread.join)
        self.addCleanup(http.shutdown)
        return http

    def request(self, http, path, body=None, media='application/json', **headers):
        if isinstance(body, dict):
            body = json.dumps(body).encode()
        with contextlib.closing(HTTPConnection(*http.server_address, timeout=3)) as conn:
            conn.request('GET' if body is None else 'POST', path, body,
                         {'Content-Type': media, **headers})
            response = conn.getresponse()
            response.read()
            return response.status

    def test_concurrent_salut_and_portable_outboxes(self):
        file = self.root / 'policy.json'
        file.write_text(json.dumps(config()))
        site = self.start('site', policy=server.load_policy(file))
        file.unlink()
        salut = self.start('salut')
        path = '/site/feedback'
        value = report()
        lookup = dict(reportId=value['reportId'])
        self.assertEqual(self.request(site, '/healthz'), 200)
        self.assertEqual(self.request(site, '/v1/feedback', payload()), 400)
        self.assertEqual(self.request(salut, path, value), 400)
        self.assertEqual(self.request(site, path, value), 202)
        self.assertEqual(self.request(site, path, dict(value, screen='')), 202)
        self.assertEqual(self.request(site, path, dict(value, steps='changed')), 409)
        self.assertEqual(self.request(site, path + '/status', lookup), 200)
        self.assertEqual(self.request(salut, '/v1/feedback/status', lookup), 404)
        self.assertEqual(self.request(salut, '/v1/feedback', payload(**lookup)), 202)
        self.assertEqual(self.request(site, path, payload()), 400)
        binary = image_body(json.dumps(value).encode(), picture())
        self.assertEqual(self.request(site, path, binary, 'application/vnd.feedback'), 400)
        self.assertEqual(self.request(site, path, value), 429)
        self.assertEqual(self.request(site, path + '/status', lookup), 200)
        with contextlib.closing(server.connect(site.database)) as db:
            sender = Mock(return_value=(True, 0))
            self.assertTrue(delivery.deliver_one(db, 'unused', 'unused', sender))
            self.assertIn('platformVersion: 2', sender.call_args.args[2])

    def test_two_portable_servers_and_separate_status_budgets(self):
        policy = server.validate_policy(config(per_ip=1, total=2))
        first = self.start('one', policy=policy, trusted_proxies=['127.0.0.1'])
        second = self.start('two', policy=server.validate_policy(config(path='/other')))
        value = report()
        for n, expected in ((1, 202), (1, 429), (2, 202), (3, 429)):
            headers = {'X-Salut-Client-IP': f'192.0.2.{n}'}
            self.assertEqual(self.request(first, policy.path, value, **headers), expected)
        self.assertEqual(self.request(second, policy.path, value), 400)
        self.assertEqual(self.request(second, '/other', value), 202)
        for expected in (200, 429):
            self.assertEqual(self.request(first, policy.path + '/status', dict(reportId=value['reportId']),
                                          **headers), expected)

    def test_binary_limits_and_media(self):
        image = picture()
        raw = json.dumps(report()).encode()
        media = 'application/vnd.feedback'
        policy = server.validate_policy(config(max_body=256, max_images=1, max_image_pixels=4,
                                               max_image_bytes=len(image), per_ip=10))
        site = self.start('site', policy=policy)
        frame = image_body(raw.ljust(256), image)
        for body, mime, expected in (
                (raw.ljust(257), 'application/json', 413),
                (image_body(raw.ljust(257), b'x'), media, 413),
                (image_body(raw, image, b'x'), media, 400),
                (image_body(raw, image + b'x'), media, 400),
                (frame + b'x', media, 413), (frame, server.IMAGE_REQUEST, 400), (frame, media, 202)):
            self.assertEqual(self.request(site, policy.path, body, mime), expected)
        smaller = self.start('small', policy=server.validate_policy(config(max_images=1, max_image_pixels=3)))
        self.assertEqual(self.request(smaller, policy.path, frame, media), 400)
        self.assertEqual(self.request(site, policy.path, frame, media), 202)

    def test_ambiguous_requests(self):
        site = self.start('site', policy=server.validate_policy(config()))
        path = site.policy.path
        value = report()
        self.assertEqual(self.request(site, '/' + path, value), 400)
        self.assertEqual(self.request(site, path, value, **{'content-type': 'application/json'}), 400)
        self.assertEqual(self.request(site, path, '{"kind":"bug",' + json.dumps(value)[1:]), 400)
        self.assertEqual(self.request(site, path + '/status', dict(reportId="00000000-0000-0000-0000-000000000000")), 400)

    def test_documented_cli_policy_loaded_once(self):
        doc = (Path(server.__file__).parent / 'feedback_policy.md').read_text(encoding='utf-8')
        raw = doc.split('```json')[1].split('```')[0]
        self.assertEqual(json.loads(raw), config())
        path = self.root / 'policy.json'
        path.write_text(raw)
        argv = ['receiver', '--policy', str(path), '--database', str(self.root / 'db'),
                '--bind', '127.0.0.1', '--port', '0']
        with patch('sys.argv', argv), patch.object(server.Server, 'serve_forever', autospec=True) as run:
            server.main()
        self.assertEqual(run.call_args.args[0].policy, server.validate_policy(config()))

    def test_legacy_handler_and_accept_wrapper(self):
        class LegacyHandler(server.Handler):
            pass

        http = self.start('legacy')
        http.RequestHandlerClass = LegacyHandler
        del http.policy  # Existing hosts can provide only the original server attributes.
        original = server.accept
        calls = []

        def wrapped(db, value, images):
            calls.append(value)
            return original(db, value, images)

        value = payload(screen='', appVersion='', androidVersion='')
        with patch.object(server, 'accept', wrapped):
            self.assertEqual(self.request(http, '/v1/feedback', value), 202)
        self.assertEqual(calls, [server.normalize(value)])
