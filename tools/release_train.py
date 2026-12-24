"""Prepare a biweekly release PR and resume publication of its merged revision."""
import argparse
import hashlib
from datetime import date, datetime, time, timedelta, timezone
import json
import os
from pathlib import Path
import re
import subprocess
from zoneinfo import ZoneInfo

from tools.release_notes import extract_release_notes
from tools.release_adapters import StaticAssets, checksums
from tools.verify_release import Android

ANDROID = Android()
TARGETS = {"android": ANDROID, "static": StaticAssets("site")}
CHANGELOG = Path("CHANGELOG.md")
FRAGMENTS = "changes"
DIST = Path("bundle")
FIRST_RELEASE_PERIOD = date(2026, 12, 12)
LEGACY_FIRST_RELEASE_PERIOD = date(2026, 11, 26)
RELEASE_ZONE = ZoneInfo("America/New_York")
RELEASE_TIME = time(2)
INTERVAL = timedelta(days=14)


def output(*command):
    return subprocess.check_output(command, text=True, encoding="utf-8").strip()


def run(*command):
    subprocess.run(command, check=True)


def git_remote(*args):
    return output("git", "-c", "credential.helper=", "-c",
                  "credential.helper=!gh auth git-credential", *args)


def period(today):
    elapsed = (today - FIRST_RELEASE_PERIOD) // INTERVAL
    return FIRST_RELEASE_PERIOD + elapsed * INTERVAL if elapsed >= 0 else None


def release_boundary(cutoff):
    if cutoff < FIRST_RELEASE_PERIOD:
        return datetime.combine(cutoff, time.min, timezone.utc)
    return datetime.combine(cutoff, RELEASE_TIME, RELEASE_ZONE)


def due_period(now):
    local = now.astimezone(RELEASE_ZONE)
    day = local.date()
    if local.time() < RELEASE_TIME:
        day -= timedelta(days=1)
    return period(day)


def fragments_at(revision):
    """Read only ordinary tracked files from the pinned tree, in Git path order."""
    entries = subprocess.check_output(["git", "ls-tree", "-rz", revision, "--", FRAGMENTS])
    fragments = {}
    for entry in entries.split(b"\0"):
        if not entry:
            continue
        meta, name = entry.decode("utf-8").split("\t", 1)
        if not meta.startswith("100644 blob ") or not re.fullmatch(r"changes/[a-z0-9][a-z0-9-]*\.md", name):
            raise ValueError(f"Unexpected release note path or mode: {name}")
        path = Path(name)
        note = read_revision(revision, path).strip()
        if not re.fullmatch(r"- \S[^\r\n]*(?:\n- \S[^\r\n]*)*", note) or "<!--" in note:
            raise ValueError(f"Expected one Markdown bullet per line in {name}")
        fragments[path] = note
    return fragments


def check_task_notes(branch):
    fragments_at("HEAD")
    task = re.fullmatch(r"salut/task-([a-z0-9-]+)", branch)
    if task:
        # Actions checks out the PR merge commit. Its first parent is the base.
        allowed = f"{FRAGMENTS}/{task[1]}.md"
        paths = output("git", "diff", "--no-renames", "--name-only", "HEAD^1", "HEAD", "--",
                       str(CHANGELOG), FRAGMENTS).splitlines()
        if any(path != allowed for path in paths):
            raise ValueError(f"Task release notes belong only in {allowed}")


def roll_changelog(changelog, version, release_date, notes=()):
    heading = re.compile(r"^## Unreleased[ \t]*$", re.M)
    matches = list(heading.finditer(changelog))
    if len(matches) != 1:
        raise ValueError("Expected exactly one Unreleased heading")
    end = matches[0].end()
    additions = "\n\n" + "\n".join(notes) if notes else ""
    rolled = changelog[:end] + f"\n\n## {version} - {release_date.isoformat()}" + additions + changelog[end:]
    try:
        body = extract_release_notes(rolled, f"v{version}")
    except ValueError as error:
        if str(error).endswith(" is empty"):
            return None
        raise
    # The updater recognizes Markdown list items as user-facing notes.
    visible = re.sub(r"<!--.*?-->|^ {0,3}(`{3,}|~{3,}).*?^ {0,3}\1[ \t]*$",
                     "", body, flags=re.S | re.M)
    return rolled if re.search(r"^- [^\s]", visible, re.M) else None


def release_state(tag):
    rows = output("gh", "api", "--paginate", "repos/{owner}/{repo}/releases",
                  "--jq", ".[] | {tag_name, draft}")
    for line in rows.splitlines():
        release = json.loads(line)
        if release["tag_name"] == tag:
            return "draft" if release["draft"] else "published"
    return "missing"


def release_files(identity, version, cutoff, read, adapter, fragments=None):
    fragments = fragments or {}
    rolled = roll_changelog(read(CHANGELOG), version, cutoff, fragments.values())
    if rolled is None:
        return {}
    updated = dict(identity, versionName=version, releasePeriod=str(cutoff))
    return {CHANGELOG: rolled, **adapter.version_files(updated, identity, read),
            **{path: None for path in fragments}}


def prepare_release_files(identity, version, cutoff, adapter=ANDROID):
    boundary = output("git", "rev-list", "--first-parent",
                      f"--before={release_boundary(cutoff).isoformat()}", "-1", "HEAD")
    if not boundary:
        return {}
    prior = output("git", "show", f"{boundary}:{CHANGELOG}")
    if not roll_changelog(prior, version, cutoff) and not (adapter is ANDROID and fragments_at(boundary)):
        return {}
    fragments = fragments_at("HEAD") if adapter is ANDROID else {}
    files = release_files(identity, version, cutoff, lambda path: path.read_text(encoding="utf-8"), adapter, fragments)
    for path, content in files.items():
        if content is None:
            path.unlink()
        else:
            path.write_text(content, encoding="utf-8", newline="\n")
    return files


def read_revision(revision, path):
    return subprocess.check_output(["git", "show", f"{revision}:{path.as_posix()}"]).decode("utf-8")


def verify_release_branch(base, head, version, cutoff, adapter=ANDROID):
    identity = json.loads(read_revision(base, adapter.identity))
    if adapter.next_version(identity) != version:
        raise ValueError("Release branch does not follow its base version")
    fragments = fragments_at(base) if adapter is ANDROID else {}
    files = release_files(identity, version, cutoff, lambda path: read_revision(base, path), adapter, fragments)
    paths = output("git", "diff", "--no-renames", "--name-only", base, head).splitlines()
    summary = output("git", "diff", "--no-renames", "--summary", base, head).splitlines()
    if (not files or set(paths) != {p.as_posix() for p in files}
            or [line.strip() for line in summary] != [f"delete mode 100644 {p.as_posix()}" for p in fragments]
            or any(read_revision(head, path) != content for path, content in files.items() if content is not None)):
        raise ValueError("Release branch differs from the generated release files")


def authorize_release():
    token = os.environ.pop("SALUT_RELEASE_PR_TOKEN", "")
    if not token:
        raise ValueError("Missing authorization for release pull requests")
    os.environ["GH_TOKEN"] = token


def validate_pending(head, identity, version, cutoff, adapter):
    main = output("git", "rev-parse", "HEAD")
    base = output("git", "merge-base", main, head)
    # A delayed PR still belongs to its original period even when the next window opens.
    candidate = date.fromisoformat(json.loads(read_revision(head, adapter.identity))["releasePeriod"])
    # Accept an already-started Thursday release from before the schedule change.
    anchor = LEGACY_FIRST_RELEASE_PERIOD if candidate < FIRST_RELEASE_PERIOD else FIRST_RELEASE_PERIOD
    if (candidate < anchor or (candidate - anchor) % INTERVAL or candidate > cutoff or
            (identity.get("releasePeriod") and candidate <= date.fromisoformat(identity["releasePeriod"]))):
        raise ValueError("Unexpected period for the pending release")
    verify_release_branch(base, head, version, candidate, adapter)
    return main, base, candidate


def continue_release(pr, identity, version, cutoff, branch, adapter=ANDROID):
    if pr["isDraft"]:
        return
    app = os.environ["SALUT_RELEASE_APP_SLUG"]
    if pr["author"]["login"] not in (f"{app}[bot]", f"app/{app}"):
        raise ValueError("Only the release application's own pull requests can merge automatically")
    ref = f"refs/heads/{branch}"
    git_remote("fetch", "--no-tags", "origin", ref)
    head = output("git", "rev-parse", "FETCH_HEAD")
    if head != pr["headRefOid"]:
        return
    main, base, candidate = validate_pending(head, identity, version, cutoff, adapter)
    if base != main:
        files = prepare_release_files(identity, version, candidate, adapter)
        if not files:
            return
        # Preserve the previous release head when refreshing it against the latest main.
        run("git", "add", "--", *map(str, files))
        tree = output("git", "write-tree")
        refreshed = output("git", "-c", f"user.name={adapter.name} Release", "-c",
                           "user.email=41898282+github-actions[bot]@users.noreply.github.com",
                           "commit-tree", tree, "-p", head, "-p", main, "-m", f"Refreshed {adapter.name} v{version}")
        authorize_release()
        git_remote("push", "origin", f"{refreshed}:{ref}")
        return
    tests = [check.get("conclusion") for check in pr["statusCheckRollup"] if check.get("name") == "test"]
    if pr["mergeStateStatus"] == "CLEAN" and tests == ["SUCCESS"]:
        authorize_release()
        merged = output("gh", "api", "--method", "PUT", "repos/{owner}/{repo}/pulls/" + str(pr["number"]) + "/merge",
                        "-f", f"sha={head}", "-f", "merge_method=merge", "--jq", ".merged")
        if merged != "true":
            raise ValueError("GitHub did not confirm the release merge")


def prepare(identity, now, adapter=ANDROID):
    tag = "v" + identity["versionName"]
    if identity.get("releasePeriod") and now < release_boundary(date.fromisoformat(identity["releasePeriod"])):
        return "not_due"
    if identity.get("releasePeriod") and release_state(tag) != "published":
        # workflow_dispatch is permitted with GITHUB_TOKEN.
        run("gh", "workflow", "run", "release.yml", "--ref", "main",
            "-f", "validation=release-retry")
        return "publication_retry"

    due = due_period(now)
    # Legacy branches can still be pending before the first Saturday.
    cutoff = due or min(now.astimezone(RELEASE_ZONE).date(), FIRST_RELEASE_PERIOD - timedelta(days=1))

    version = adapter.next_version(identity)
    branch = f"{adapter.name.lower()}/release/v{version}"
    existing = json.loads(output("gh", "pr", "list", "--base", "main", "--head", branch, "--state", "open",
                                 "--json", "number,author,isCrossRepository,isDraft,headRefOid,mergeStateStatus,statusCheckRollup",
                                 "--jq", "[.[] | select(.isCrossRepository == false)]"))
    if existing:
        if len(existing) != 1:
            raise ValueError("Ambiguous release pull request")
        continue_release(existing[0], identity, version, cutoff, branch, adapter)
        return "pending"

    ref = f"refs/heads/{branch}"
    has_branch = bool(git_remote("ls-remote", "--heads", "origin", ref))
    if has_branch:
        git_remote("fetch", "--no-tags", "origin", ref)
        validate_pending(output("git", "rev-parse", "FETCH_HEAD"), identity, version, cutoff, adapter)
    else:
        last_period = identity.get("releasePeriod")
        if not due or (last_period and due <= date.fromisoformat(last_period)):
            return "not_due"
        files = prepare_release_files(identity, version, due, adapter)
        if not files:
            return "empty"
        run("git", "add", "--", *map(str, files))
        run("git", "-c", f"user.name={adapter.name} Release", "-c",
            "user.email=41898282+github-actions[bot]@users.noreply.github.com",
            "commit", "-m", f"Prepare {adapter.name} v{version}")
    authorize_release()
    if not has_branch:
        git_remote("push", "origin", f"HEAD:{ref}")

    run("gh", "pr", "create", "--base", "main", "--head", branch,
        "--title", f"{adapter.name} v{version}",
        "--body", "Prepared from the user-facing Unreleased notes. The release train merges the verified revision after the required checks pass.")
    return "recovered" if has_branch else "prepared"


def select(identity, retry, now, adapter=ANDROID):
    if not identity.get("releasePeriod") or now < release_boundary(date.fromisoformat(identity["releasePeriod"])):
        return
    version = identity["versionName"]
    tag = f"v{version}"
    # On main's first-parent history, identify the integration commit, including squash merges.
    revision = output("git", "log", "--first-parent", "-1", "--format=%H",
                      "-G", rf'"versionName": "{re.escape(version)}"', "--", str(adapter.identity))
    if not revision:
        raise ValueError("Cannot locate the merged release revision")
    if not retry and revision != os.environ["GITHUB_SHA"]:
        return
    if release_state(tag) == "published":
        return
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as stream:
        stream.write(f"tag={tag}\nrevision={revision}\n")


def verify_draft_assets(tag, assets):
    rows = json.loads(output("gh", "api", "--paginate", "repos/{owner}/{repo}/releases",
                             "--jq", f".[] | select(.tag_name == {json.dumps(tag)}) | {{assets, draft}}"))
    expected = {}
    for path in assets:
        with path.open("rb") as stream:
            expected[path.name] = "sha256:" + hashlib.file_digest(stream, "sha256").hexdigest()
    actual = {asset["name"]: asset["digest"] for asset in rows["assets"]}
    if not rows["draft"] or actual != expected or len(actual) != len(rows["assets"]):
        raise ValueError("Draft assets differ from the verified release")


def release_notes(source, tag, adapter):
    identity = json.loads((source / adapter.identity).read_text(encoding="utf-8"))
    if tag != "v" + identity["versionName"]:
        raise ValueError("Tag does not match release identity")
    return extract_release_notes((source / CHANGELOG).read_text(encoding="utf-8"), tag)


def build(adapter, source, dist, tag):
    # Fail before handing anything to an external signer, including on recovery.
    release_notes(source, tag, adapter)
    dist.mkdir()
    adapter.build(source, dist, tag)


def verify(adapter, dist, tag):
    notes = release_notes(Path.cwd(), tag, adapter)
    adapter.verify(dist, tag)
    assets = adapter.assets(dist, tag)
    if set(dist.iterdir()) != set(assets) or any(p.is_symlink() or not p.is_file() for p in assets):
        raise ValueError("Unexpected release files")
    (dist / "SHA256SUMS").write_text(checksums(assets), encoding="utf-8")
    (dist / "release-notes.md").write_text(notes, encoding="utf-8")


def publish(tag, revision, adapter=ANDROID, dist=DIST):
    if not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", tag):
        raise ValueError("Invalid release tag")
    ref = f"refs/tags/{tag}"
    existing = git_remote("ls-remote", "origin", ref, ref + "^{}")
    if existing:
        targets = {name: sha for sha, name in (line.split() for line in existing.splitlines())}
        if targets.get(ref + "^{}", targets.get(ref)) != revision:
            raise ValueError(f"{tag} does not point to the tested release revision")
    state = release_state(tag)
    if state == "published":
        return

    assets = adapter.assets(dist, tag)
    sums = dist / "SHA256SUMS"
    notes = dist / "release-notes.md"
    if (any(p.is_symlink() or not p.is_file() for p in [*assets, sums, notes])
            or sums.read_text(encoding="utf-8") != checksums(assets)
            or not notes.read_text(encoding="utf-8").strip()):
        raise ValueError("Incomplete or changed release bundle")
    assets.append(sums)
    if not existing:
        run("gh", "api", "--method", "POST", "repos/{owner}/{repo}/git/refs",
            "-f", f"ref={ref}", "-f", f"sha={revision}", "--silent")
    action = ["create", tag, "--verify-tag", "--draft"] if state == "missing" else ["edit", tag]
    run("gh", "release", *action, "--title", f"{adapter.name} {tag}", "--notes-file", str(notes))
    run("gh", "release", "upload", tag, "--clobber", *map(str, assets))
    verify_draft_assets(tag, assets)
    run("gh", "release", "edit", tag, "--draft=false", "--latest")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--target", choices=TARGETS, default="android")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("prepare")
    select_parser = commands.add_parser("select")
    select_parser.add_argument("--retry", action="store_true")
    for name in ("build", "verify", "publish"):
        command = commands.add_parser(name)
        command.add_argument("--tag", required=True)
        if name == "build":
            command.add_argument("--source", type=Path, default=Path.cwd())
        else:
            command.add_argument("--revision", required=True)
    args = parser.parse_args()
    adapter = TARGETS[args.target]
    if args.command == "build":
        build(adapter, args.source.resolve(), Path("unsigned"), args.tag)
    elif args.command == "verify":
        # Keep current verification code, restore only the original data files.
        run("git", "-c", f"safe.directory={Path.cwd()}", "restore", f"--source={args.revision}",
            "--", str(adapter.identity), *map(str, adapter.metadata))
        verify(adapter, DIST, args.tag)
    elif args.command == "publish":
        publish(args.tag, args.revision, adapter)
    else:
        identity = json.loads(adapter.identity.read_text(encoding="utf-8"))
        if args.command == "prepare":
            now = datetime.now(timezone.utc)
            result = prepare(identity, now, adapter)
            print(json.dumps({"duePeriod": due_period(now), "outcome": result}, default=str))
        else:
            select(identity, args.retry, datetime.now(timezone.utc), adapter)


if __name__ == "__main__":
    main()
