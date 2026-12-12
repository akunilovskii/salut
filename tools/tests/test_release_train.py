from contextlib import chdir
from datetime import date, datetime, timedelta, timezone
import json
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import unittest
from textwrap import dedent
from unittest.mock import call, patch

from tools import release_train as train
from tools import update_manifest, verify_release

ROOT = Path(__file__).resolve().parents[2]


class ReleaseTrainTest(unittest.TestCase):
    def test_full_intervals_cross_month_and_year_boundaries(self):
        for day, expected in {
            "2026-12-10": None,
            "2026-12-11": None,
            "2026-12-12": "2026-12-12",
            "2026-12-19": "2026-12-12",
            "2026-12-26": "2026-12-26",
            "2027-01-02": "2026-12-26",
            "2027-01-09": "2027-01-09",
        }.items():
            with self.subTest(day=day):
                result = train.period(date.fromisoformat(day))
                self.assertEqual(str(result) if result else None, expected)

    def test_placeholder_notes_are_skipped(self):
        for content in ("", "### New\n<!--\n- Example\n-->\n", "```md\n- Example\n```\n"):
            with self.subTest(content=content):
                changelog = f"## Unreleased\n\n{content}\n## 1.18.0\n\n- Older\n"
                self.assertIsNone(train.roll_changelog(changelog, "1.19.0", date(2026, 11, 26)))

    def test_preparation_updates_note_version_and_code_together(self):
        identity = {"versionName": "1.19.0", "versionCode": 11900}
        changelog = "## Unreleased\n\n- **New** details.\n  Continued.\n\n## 1.19.0\n\n- Older\n"
        gradle = 'versionCode 11900\nversionName "1.19.0"\n'
        with TemporaryDirectory() as tmp:
            base = Path(tmp)
            files = {key: base / key for key in ("IDENTITY", "CHANGELOG", "GRADLE")}
            for key, content in (("CHANGELOG", changelog), ("GRADLE", gradle)):
                files[key].write_text(content, encoding="utf-8")
            with (patch.multiple(train, **files), patch.object(train, "git_remote", return_value="") as git,
                  patch.object(train, "output", side_effect=["[]", "boundary", changelog]),
                  patch.object(train, "run") as run,
                  patch.dict(os.environ, {"SALUT_RELEASE_PR_TOKEN": "test-token"})):
                train.prepare(identity, datetime.fromisoformat("2026-12-12T07:00:00+00:00"))
            self.assertEqual(json.loads(files["IDENTITY"].read_text(encoding="utf-8")), {
                "versionName": "1.20.0", "versionCode": 12000, "releasePeriod": "2026-12-12",
            })
            self.assertEqual(files["GRADLE"].read_text(encoding="utf-8"),
                             'versionCode 12000\nversionName "1.20.0"\n')
            self.assertEqual(update_manifest.parse_changelog(files["CHANGELOG"])["1.20.0"], ["New"])
            changelog = files["CHANGELOG"].read_text(encoding="utf-8")
            self.assertIn("## 1.20.0 - 2026-12-12\n", changelog)
            notes = train.extract_release_notes(changelog, "v1.20.0")
            self.assertEqual(notes, "- **New** details.\n  Continued.\n")
            git.assert_called_with("push", "origin", "HEAD:refs/heads/salut/release/v1.20.0")
            self.assertEqual(run.call_args.args[:3], ("gh", "pr", "create"))

    def test_empty_period_and_open_pull_request_do_not_write(self):
        for responses in (['[{"number":25,"isDraft":true}]'], ["[]", "boundary", "## Unreleased\n\n<!-- empty -->"]):
            with (patch.object(train, "output", side_effect=responses),
                  patch.object(train, "git_remote", return_value=""), patch.object(train, "run") as run):
                train.prepare({"versionName": "1.18.0", "versionCode": 11800}, datetime.fromisoformat("2026-12-12T07:00:00+00:00"))
            run.assert_not_called()

    def test_minor_release_resets_patch_and_checks_previous_android_code(self):
        self.assertEqual(train.next_version({"versionName": "1.19.4", "versionCode": 11904}), "1.20.0")
        with self.assertRaises(ValueError):
            train.next_version({"versionName": "1.19.4", "versionCode": 11900})

    def test_new_release_requires_the_local_window_and_an_unused_period(self):
        identity = {"versionName": "1.19.0", "versionCode": 11900, "releasePeriod": "2026-11-26"}
        for instant, cutoff in {
            "2026-12-10T06:23:00+00:00": None,
            "2026-12-12T04:59:59+00:00": None,
            "2026-12-12T06:59:59+00:00": None,
            "2026-12-12T07:00:00+00:00": "2026-12-12",
            "2026-12-13T06:23:00+00:00": "2026-12-12",
            "2026-12-19T06:23:00+00:00": "2026-12-12",
            "2026-12-26T07:00:00+00:00": "2026-12-26",
            "2027-01-09T07:00:00+00:00": "2027-01-09",
            "2027-03-20T05:59:59+00:00": "2027-03-06",
            "2027-03-20T06:00:00+00:00": "2027-03-20",
        }.items():
            with (self.subTest(instant=instant),
                  patch.object(train, "release_state", return_value="published"),
                  patch.object(train, "output", return_value="[]"),
                  patch.object(train, "git_remote", return_value=""),
                  patch.object(train, "prepare_release_files", return_value=False) as files,
                  patch.object(train, "run") as run):
                now = datetime.fromisoformat(instant)
                train.prepare(identity, now)
                if cutoff:
                    day = date.fromisoformat(cutoff)
                    self.assertLessEqual(train.release_boundary(day).astimezone(timezone.utc), now)
                    files.assert_called_once_with(identity, "1.20.0", day)
                    files.reset_mock()
                    train.prepare(dict(identity, releasePeriod=cutoff), now)
                files.assert_not_called()
                run.assert_not_called()

    def test_open_release_is_recovered_outside_the_window(self):
        identity = {"versionName": "1.19.0", "versionCode": 11900}
        with (patch.object(train, "output", return_value='[{"number": 41}]'),
              patch.object(train, "continue_release") as resume):
            train.prepare(identity, datetime.fromisoformat("2026-12-11T06:23:00+00:00"))
        resume.assert_called_once_with({"number": 41}, identity, "1.20.0",
                                       date(2026, 12, 11), "salut/release/v1.20.0")

    def test_automatic_merge_requires_exact_release_head_and_successful_test(self):
        identity = {"versionName": "1.19.0", "versionCode": 11900}
        cutoff = date(2026, 12, 10)
        head, base = "c" * 40, "b" * 40
        branch = "salut/release/v1.20.0"
        for fetched, state, check, expected in (
            (head, "CLEAN", "SUCCESS", True), (head, "BLOCKED", "SUCCESS", False),
            (head, "CLEAN", "FAILURE", False), ("d" * 40, "CLEAN", "SUCCESS", False),
        ):
            pr = dict(number=41, author={"login":"release[bot]"}, isDraft=False, headRefOid=head, mergeStateStatus=state,
                      statusCheckRollup=[dict(name="test", conclusion=check)])
            with (patch.dict(os.environ, SALUT_RELEASE_APP_SLUG="release"),
                  patch.object(train, "read_revision", return_value='{"releasePeriod":"2026-12-10"}'),
                  patch.object(train, "output", side_effect=[fetched, base, base, "true"]) as command,
                  patch.object(train, "git_remote"), patch.object(train, "verify_release_branch") as verify,
                  patch.object(train, "authorize_release") as authorize, patch.object(train, "run") as run):
                train.continue_release(pr, identity, "1.20.0", date(2026, 12, 24), branch)
                if expected:
                    verify.assert_called_once_with(base, head, "1.20.0", cutoff)
                    command.assert_called_with("gh", "api", "--method", "PUT", "repos/{owner}/{repo}/pulls/41/merge",
                                               "-f", f"sha={head}", "-f", "merge_method=merge", "--jq", ".merged")
                else:
                    authorize.assert_not_called()
                    run.assert_not_called()

    def test_release_branch_rejects_changes_outside_generated_files_and_modes(self):
        cutoff = date(2026, 12, 10)
        source = {train.IDENTITY: '{"versionName":"1.19.0","versionCode":11900}',
                  train.GRADLE: 'versionCode 11900\nversionName "1.19.0"\n',
                  train.CHANGELOG: "## Unreleased\n\n- New feature.\n"}
        generated = train.release_files(json.loads(source[train.IDENTITY]), "1.20.0", cutoff,
                                        source[train.CHANGELOG], source[train.GRADLE])
        paths = "\n".join(path.as_posix() for path in generated)
        for listing, summary, script, valid in (
            (paths, "", "", True), (paths + "\nother.py", "", "", False),
            (paths, " mode change 100644 => 100755", "", False), (paths, "", "// edited", False),
        ):
            candidate = dict(generated)
            candidate[train.GRADLE] += script
            def read(ref, path):
                return (source if ref == "base" else candidate)[path]
            with patch.object(train, "read_revision", side_effect=read), patch.object(train, "output", side_effect=[listing, summary]):
                if valid:
                    train.verify_release_branch("base", "head", "1.20.0", cutoff)
                else:
                    with self.assertRaises(ValueError):
                        train.verify_release_branch("base", "head", "1.20.0", cutoff)

    def test_behind_release_is_refreshed_and_must_pass_a_new_check(self):
        pr = dict(number=41, isDraft=False, author={"login":"app/release"}, headRefOid="old", mergeStateStatus="BEHIND", statusCheckRollup=[])
        with (patch.dict(os.environ, SALUT_RELEASE_APP_SLUG="release"),
              patch.object(train, "read_revision", return_value='{"releasePeriod":"2026-12-10"}'),
              patch.object(train, "output", side_effect=["old", "main", "base", "tree", "new"]) as git,
              patch.object(train, "git_remote") as remote, patch.object(train, "verify_release_branch") as verify,
              patch.object(train, "prepare_release_files", return_value=True), patch.object(train, "authorize_release"),
              patch.object(train, "run") as run):
            train.continue_release(pr, {}, "1.20.0", date(2026, 12, 10), "salut/release/v1.20.0")
            verify.assert_called_once_with("base", "old", "1.20.0", date(2026, 12, 10))
            self.assertIn(("tree", "-p", "old", "-p", "main"), [c.args[6:11] for c in git.call_args_list])
            remote.assert_called_with("push", "origin", "new:refs/heads/salut/release/v1.20.0")
            run.assert_called_once_with("git", "add", "--", str(train.CHANGELOG), str(train.GRADLE), str(train.IDENTITY))

    def test_release_service_leaves_a_human_authored_pr_alone(self):
        with patch.dict(os.environ, SALUT_RELEASE_APP_SLUG="release"), patch.object(train, "git_remote") as git:
            with self.assertRaisesRegex(ValueError, "own pull requests"):
                train.continue_release({"isDraft":False,"author":{"login":"owner"}}, {}, "1.20.0",
                                       date(2026, 12, 10), "salut/release/v1.20.0")
            git.assert_not_called()

    def test_merged_unpublished_release_dispatches_retry(self):
        with patch.object(train, "release_state", return_value="draft"), patch.object(train, "run") as run:
            train.prepare({"versionName": "1.18.1", "releasePeriod": "2026-12-09"}, datetime.fromisoformat("2027-01-06T06:23:00+00:00"))
        run.assert_called_once_with("gh", "workflow", "run", "release.yml", "--ref", "main",
                                    "-f", "validation=release-retry")

    def test_retry_resumes_draft_and_failed_upload_never_publishes(self):
        tag = "v1.18.1"
        remote = "tested\trefs/tags/v1.18.1"
        with (patch.object(train, "git_remote", return_value=remote),
              patch.object(train, "release_state", return_value="draft"),
              patch.object(train, "run", side_effect=[None, subprocess.CalledProcessError(1, "gh")]) as run):
            with self.assertRaises(subprocess.CalledProcessError):
                train.publish(tag, "tested")
        self.assertEqual(len(run.call_args_list), 2)
        self.assertEqual(run.call_args.args[:4], ("gh", "release", "upload", tag))

        with (patch.object(train, "git_remote", return_value=remote),
              patch.object(train, "release_state", return_value="draft"),
              patch.object(train, "verify_draft_assets") as check,
              patch.object(train, "run") as run):
            train.publish(tag, "tested")
        check.assert_called_once()
        self.assertEqual(run.call_args_list[-1],
                         call("gh", "release", "edit", tag, "--draft=false", "--latest"))

    def test_tag_conflict_is_rejected_before_release_mutations(self):
        with (patch.object(train, "git_remote", return_value="other\trefs/tags/v1.18.1"),
              patch.object(train, "run") as run):
            with self.assertRaisesRegex(ValueError, "tested release revision"):
                train.publish("v1.18.1", "tested")
        run.assert_not_called()

    def test_signed_apk_identity_and_manifest_use_the_same_tag(self):
        identity = json.loads((ROOT / "personal/release.json").read_text(encoding="utf-8"))
        version = identity["versionName"]
        tag = f"v{version}"
        with TemporaryDirectory() as tmp:
            dist = Path(tmp)
            for abi in ("arm64-v8a", "armeabi-v7a", "x86", "universal"):
                (dist / f"Salut_{version}_{abi}.apk").write_bytes(b"mock apk")
            badging = (f"package: name='{identity['packageName']}' versionCode='{identity['versionCode']}' "
                       f"versionName='{version}'")
            signature = f"Signer #1 certificate SHA-256 digest: {identity['certificateSha256']}"
            results = []
            for libs in ("'arm64-v8a'", "'armeabi-v7a'", "'x86'", "'armeabi-v7a' 'arm64-v8a'"):
                results.extend([badging + "\nnative-code: " + libs, signature])
            with patch.object(verify_release, "sdk_command", side_effect=results):
                verify_release.verify(dist, tag)
            manifest = json.loads((dist / "salut.json").read_text(encoding="utf-8"))
            self.assertEqual(manifest[version]["versionCode"], identity["versionCode"])
            self.assertTrue(manifest[version]["changelog"])
            url = manifest["package"]["downloadUrlList"][0]
            self.assertTrue(url.endswith(f"/{tag}/Salut_{version}_universal.apk"))
            self.assertIn("  salut.json\n", (dist / "SHA256SUMS").read_text(encoding="utf-8"))

    def test_dst_changes_utc_hour_without_shifting_saturday(self):
        for day, hour in (("2027-03-06", 7), ("2027-03-20", 6), ("2027-10-30", 6), ("2027-11-13", 7)):
            with self.subTest(day=day):
                instant = datetime.fromisoformat(f"{day}T0{hour}:00:00+00:00")
                self.assertEqual(train.due_period(instant), instant.date())
                self.assertEqual(train.release_boundary(instant.date()), instant)
                self.assertNotEqual(train.due_period(instant - timedelta(seconds=1)), instant.date())

    def test_same_day_retry_and_missed_weeks_select_only_latest_period(self):
        identity = {"versionName": "1.19.0", "versionCode": 11900}
        for instant in ("2027-01-09T13:17:00+00:00", "2027-01-22T23:10:00+00:00"):
            with (patch.object(train, "output", return_value="[]"),
                  patch.object(train, "git_remote", return_value=""),
                  patch.object(train, "prepare_release_files", return_value=False) as prepare):
                self.assertEqual(train.prepare(identity, datetime.fromisoformat(instant)), "empty")
                prepare.assert_called_once_with(identity, "1.20.0", date(2027, 1, 9))

    def test_later_notes_cannot_reopen_empty_boundary(self):
        identity = {"versionName": "1.19.0", "versionCode": 11900}
        with (patch.object(train, "output", side_effect=["[]", "commit", "## Unreleased\n"] * 2) as commands,
              patch.object(train, "git_remote", return_value=""), patch.object(train, "run") as run,
              patch.object(Path, "read_text", return_value="## Unreleased\n- Later\n") as current):
            for day in (12, 20):
                now = datetime(2026, 12, day, 14, tzinfo=timezone.utc)
                self.assertEqual(train.prepare(identity, now), "empty")
            self.assertEqual(commands.call_args_list.count(call(
                "git", "rev-list", "--first-parent", "--before=2026-12-12T02:00:00-05:00", "-1", "HEAD")), 2)
            current.assert_not_called()
            run.assert_not_called()

    def test_orphan_branch_is_verified_before_creating_only_the_missing_pr(self):
        identity = {"versionName": "1.19.0", "versionCode": 11900}
        with (patch.object(train, "output", side_effect=["[]", "head", "main", "base"]),
              patch.object(train, "git_remote", return_value="head") as remote,
              patch.object(train, "read_revision", return_value='{"releasePeriod":"2026-12-12"}'),
              patch.object(train, "verify_release_branch") as verify,
              patch.object(train, "authorize_release"), patch.object(train, "run") as run):
            self.assertEqual(train.prepare(identity, datetime(2027, 1, 10, tzinfo=timezone.utc)), "recovered")
            verify.assert_called_once_with("base", "head", "1.20.0", date(2026, 12, 12))
            self.assertEqual([c.args[0] for c in remote.call_args_list], ["ls-remote", "fetch"])
            self.assertEqual([c.args[:3] for c in run.call_args_list], [("gh", "pr", "create")])

    def test_future_branch_cannot_open_a_pr_before_two(self):
        with (patch.object(train, "output", side_effect=["[]", "head", "main", "base"]),
              patch.object(train, "git_remote", return_value="head"),
              patch.object(train, "read_revision", return_value='{"releasePeriod":"2026-12-12"}'),
              patch.object(train, "authorize_release") as authorize, self.assertRaisesRegex(ValueError, "period")):
            train.prepare({"versionName": "1.19.0", "versionCode": 11900},
                          datetime.fromisoformat("2026-12-12T06:59:59+00:00"))
        authorize.assert_not_called()

    def test_published_retry_is_a_noop(self):
        with (patch.object(train, "git_remote", return_value="tested refs/tags/v1.19.0"),
              patch.object(train, "release_state", return_value="published"), patch.object(train, "run") as run):
            train.publish("v1.19.0", "tested")
            run.assert_not_called()

    def test_remote_draft_requires_matching_hashes_and_exact_file_set(self):
        with TemporaryDirectory() as tmp:
            path = Path(tmp) / "salut.json"
            path.write_bytes(b"abc")
            asset = {"name": path.name, "digest": "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"}
            with patch.object(train, "output", return_value=json.dumps({"draft": True, "assets": [asset]})):
                train.verify_draft_assets("v1.19.0", [path])
            for assets in ([], [asset, asset], [dict(asset, digest="bad")], [asset, dict(asset, name="old.apk")]):
                with (patch.object(train, "output", return_value=json.dumps({"draft": True, "assets": assets})),
                      self.assertRaisesRegex(ValueError, "Draft assets")):
                    train.verify_draft_assets("v1.19.0", [path])

    def test_wrong_abi_or_nonexact_signer_blocks_manifest(self):
        identity = json.loads(train.IDENTITY.read_text())
        version = identity["versionName"]
        badge = (f"package: name='{identity['packageName']}' versionCode='{identity['versionCode']}' "
                 f"versionName='{version}'\nnative-code: 'arm64-v8a'")
        cert = f"Signer #1 certificate SHA-256 digest: {identity['certificateSha256']}"
        with TemporaryDirectory() as tmp:
            dist = Path(tmp)
            for abi in ("arm64-v8a", "armeabi-v7a", "x86", "universal"):
                (dist / f"Salut_{version}_{abi}.apk").touch()
            for badging, signature, error in (
                (badge.replace("arm64-v8a", "x86"), cert, "native libraries"),
                (badge, cert + "junk", "certificate"),
                (badge, cert + "\n" + cert.replace("#1", "#2"), "certificate"),
                (badge, "", "certificate"),
                (badge + "\napplication-debuggable", cert, "debuggable"),
            ):
                with (self.subTest(error=error), patch.object(verify_release, "sdk_command",
                      side_effect=[badging, signature]), self.assertRaisesRegex(ValueError, error)):
                    verify_release.verify(dist, "v" + version)
                self.assertFalse((dist / "salut.json").exists())

    def test_signing_job_has_only_artifacts_and_fixed_offline_tools(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text()
        build, rest = workflow.split("\n  sign:\n")
        signer, rest = rest.split("\n  verify:\n")
        verify, publish = rest.split("\n  publish:\n")
        self.assertEqual(workflow.count("secrets.SALUT_SIGNING_KEY_BASE64"), 1)
        self.assertIn("secrets.SALUT_SIGNING_KEY_BASE64", signer)
        self.assertIn(json.loads((ROOT / "personal/container/image.json").read_text())["image"], signer)
        for forbidden in ("checkout@", "gradlew", "Build.ps1", "python", "github.token", "contents: write"):
            self.assertNotIn(forbidden, signer)
        for required in ("permissions: {}", "--network none", "--read-only", "--tmpfs /tmp",
                         "artifact-ids:", "apksigner", "zipalign", json.loads(train.IDENTITY.read_text())["certificateSha256"]):
            self.assertIn(required, signer)
        self.assertNotIn("contents: write", build + verify)
        self.assertIn("needs: [release-plan, verify]", publish)
        self.assertIn("sha256sum --strict --check evidence SHA256SUMS", publish)
        self.assertIn("contents: write", publish)

    def test_daily_local_schedule_with_later_retry(self):
        workflow = (ROOT / ".github/workflows/release-train.yml").read_text()
        for cron in ("0 2 * * *", "17 8 * * *"):
            self.assertIn(f"cron: '{cron}'\n      timezone: America/New_York", workflow)

    def test_merged_revision_cannot_dispatch_or_sign_early(self):
        identity = {"versionName": "1.20.0", "releasePeriod": "2026-12-12"}
        now = datetime.fromisoformat("2026-12-12T06:59:59+00:00")
        with patch.object(train, "output") as output, patch.object(train, "run") as run:
            self.assertEqual(train.prepare(identity, now), "not_due")
            for retry in (False, True):
                train.select(identity, retry, now)
            output.assert_not_called()
            run.assert_not_called()

    def test_recovery_selects_original_merge_after_main_advances(self):
        identity = {"versionName": "1.20.0", "releasePeriod": "2026-12-12"}
        now = datetime.fromisoformat("2026-12-13T07:00:00+00:00")
        with (TemporaryDirectory() as tmp, patch.object(train, "output", return_value="original"),
              patch.object(train, "release_state", return_value="draft"),
              patch.dict(os.environ, GITHUB_SHA="new", GITHUB_OUTPUT=str(Path(tmp) / "outputs"))):
            outputs = Path(os.environ["GITHUB_OUTPUT"])
            train.select(identity, False, now)
            self.assertFalse(outputs.exists())
            train.select(identity, True, now)
            self.assertEqual(outputs.read_text(), "tag=v1.20.0\nrevision=original\n")

    def test_empty_slot_on_first_parent_stays_empty_after_real_next_day_commit(self):
        identity = {"versionName": "1.19.0", "versionCode": 11900}
        with TemporaryDirectory() as tmp, chdir(tmp):
            train.run("git", "init", "-q", "-b", "main")
            for day, notes in ((12, ""), (13, "- New after the cutoff\n")):
                stamp = f"2026-12-{day}T01:59:59-05:00"
                train.CHANGELOG.write_text("## Unreleased\n\n" + notes + "\n## 1.19.0\n- Old\n")
                train.run("git", "add", "CHANGELOG.md")
                with patch.dict(os.environ, GIT_AUTHOR_DATE=stamp, GIT_COMMITTER_DATE=stamp):
                    train.run("git", "-c", "user.name=Test", "-c", "user.email=test@example.org",
                              "commit", "-qm", str(day))
                self.assertFalse(train.prepare_release_files(identity, "1.20.0", date(2026, 12, 12)))
            self.assertIn("New after the cutoff", train.CHANGELOG.read_text())
            train.GRADLE.parent.mkdir()
            train.GRADLE.write_text('versionCode 11900\nversionName "1.19.0"\n')
            train.IDENTITY.parent.mkdir()
            self.assertTrue(train.prepare_release_files(identity, "1.20.0", date(2026, 12, 26)))
            self.assertIn("## 1.20.0 - 2026-12-26", train.CHANGELOG.read_text())

    def test_preview_transform_runs_only_in_ci_and_preserves_updater(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text()
        build = workflow.split("      - name: Build unsigned APKs\n")[1].split("      - uses:")[0]
        transform = dedent(build.split("python3 - <<'PY'\n")[1].split("\n          PY\n")[0])
        original = train.GRADLE.read_text()
        self.assertIn("System.getenv('SALUT_SIGNING_KEY')", original)
        self.assertIn("releaseIdentity.keyFileSha256", original)
        self.assertNotIn("salutUnsignedPreview", original)
        self.assertIn("test ! -e keystore.properties", build)
        self.assertIn(":smarttubetv:assembleStmobileRelease -PsalutRelease -PsalutUnsignedPreview", build)
        self.assertNotIn("-Pfdroid", build)
        self.assertIn("outputs/renamed_apks/stmobileRelease", build)
        self.assertIn('Salut_${version}_${nameTag.get()}${abi}.apk', original)
        with TemporaryDirectory() as tmp, chdir(tmp):
            train.GRADLE.parent.mkdir()
            train.GRADLE.write_text(original)
            exec(transform, {})
            updated = train.GRADLE.read_text()
            self.assertIn("&& !project.hasProperty('salutUnsignedPreview')", updated)
            self.assertIn("project.hasProperty('salutUnsignedPreview') ? null : signingConfigs.debug", updated)
            self.assertIn(''' "IN_APP_UPDATES", project.hasProperty('fdroid') ? "false" : "true"''', updated)
            with self.assertRaises(SystemExit):
                exec(transform, {})

    def test_local_release_build_still_mounts_and_checks_retained_key(self):
        native = (ROOT / "personal/tools/Build.ps1").read_text()
        linux = (ROOT / "personal/tools/Invoke-LinuxBuild.ps1").read_text()
        for helper in (native, linux):
            self.assertIn("$env:SALUT_SIGNING_KEY", helper)
            self.assertIn("-PsalutRelease", helper)
            self.assertIn("keyFileSha256", helper)
        self.assertIn("dst=/run/salut-signing.keystore,readonly", linux)
        self.assertIn("tools/verify_release.py", linux)

    def test_signed_upload_follows_all_apk_checks(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text()
        signer = workflow.split("\n  sign:\n")[1].split("\n  verify:\n")[0]
        before = signer.split("uses: actions/upload-artifact@")[0]
        for check in ("certificate SHA-256 digest:", "zipalign", "dump badging", "application-debuggable",
                      "native-code:", "versionCode=", "versionName=", "sha256sum"):
            self.assertIn(check, before)

    def test_signer_accepts_only_stable_v_tags_and_unprefixed_apk_versions(self):
        workflow = (ROOT / ".github/workflows/release.yml").read_text()
        step = workflow.split("      - name: Check input and pull pinned signer\n")[1]
        checks = dedent(step.split("        run: |\n")[1].split("          mkdir signed")[0])
        with TemporaryDirectory() as tmp:
            unsigned = Path(tmp) / "unsigned"
            unsigned.mkdir()
            for abi in ("arm64-v8a", "armeabi-v7a", "x86", "universal"):
                (unsigned / f"Salut_1.20.0_{abi}.apk").touch()
            for tag in ("v1.20.0", "1.20.0", "v1.20", "v1.20.0-rc1", "v1x20x0"):
                with self.subTest(tag=tag):
                    result = subprocess.run(["bash", "-c", checks], cwd=tmp, env=dict(os.environ, TAG=tag))
                    self.assertEqual(result.returncode == 0, tag == "v1.20.0")
            (unsigned / "Salut_1.20.0_x86.apk").rename(unsigned / "Salut_v1.20.0_x86.apk")
            result = subprocess.run(["bash", "-c", checks], cwd=tmp, env=dict(os.environ, TAG="v1.20.0"))
            self.assertNotEqual(result.returncode, 0)
