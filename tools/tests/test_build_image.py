import hashlib
import json
from pathlib import Path
import re
import unittest


class BuildImageContractTest(unittest.TestCase):
    def test_local_and_all_android_ci_jobs_use_the_same_immutable_image(self):
        root = Path(__file__).resolve().parents[2]
        lock = json.loads((root / 'personal/container/image.json').read_text(encoding='utf-8-sig'))
        self.assertRegex(lock['image'], r'^ghcr\.io/akunilovskii/salut-build@sha256:[a-f0-9]{64}$')
        recipe = (root / 'personal/container/Dockerfile').read_bytes()
        self.assertEqual(lock['recipeSha256'], hashlib.sha256(recipe).hexdigest(),
                         'Publish and qualify the changed recipe, then update its image reference.')
        workflow = (root / '.github/workflows/release.yml').read_text(encoding='utf-8')
        jobs = dict(re.findall(r'^  (test|benchmark|release|verify):\n(.*?)(?=^  [a-z][a-z-]*:|\Z)',
                               workflow, re.M | re.S))
        self.assertEqual(set(jobs), {'test', 'benchmark', 'release', 'verify'})
        for job, body in jobs.items():
            with self.subTest(job=job):
                self.assertIn('    container:\n      image: ' + lock['image'] + '\n', body)

    def test_unsigned_build_restores_main_dependencies_before_changing_gradle(self):
        workflow = (Path(__file__).resolve().parents[2] / '.github/workflows/release.yml').read_text()
        test, release = workflow.split('\n  release:\n')
        release, downstream = release.split('\n  sign:\n')
        restore = test[test.index('      - name: Restore dependency cache'):
                       test.index('      - name: Verify and prepare Robolectric runtimes')]
        self.assertIn('continue-on-error: true', restore)
        self.assertIn('SALUT_CACHE_NAMESPACE: salut-deps-v1', release)
        self.assertLess(release.index('actions/checkout@'), release.index(restore))
        self.assertLess(release.index(restore), release.index('Test the original release revision'))
        self.assertLess(release.index(restore), release.index('path.write_text(text)'))
        self.assertLess(release.index('export GRADLE_USER_HOME="$GITHUB_WORKSPACE/build/gradle-user-home"'),
                        release.index('bash ./gradlew'))
        self.assertNotIn('--offline', release)
        self.assertEqual(release.count('actions/cache'), 1)
        self.assertNotIn('actions/cache', downstream)


if __name__ == '__main__':
    unittest.main()
