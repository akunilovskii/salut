"""Salut Android release adapter and standalone signed APK verifier."""
import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys

if __package__:
    from tools.release_adapters import ReleaseAdapter, checksums
    from tools.update_manifest import version_code
else:  # Local PowerShell builds invoke this file directly.
    from release_adapters import ReleaseAdapter, checksums
    from update_manifest import version_code

ROOT = Path(__file__).resolve().parent.parent


class Android(ReleaseAdapter):
    name = "Salut"
    identity = Path("personal/release.json")
    gradle = Path("smarttubetv/build.gradle")
    metadata = (*ReleaseAdapter.metadata, gradle)
    output = Path("smarttubetv/build/outputs/renamed_apks/stmobileRelease")

    def next_version(self, identity):
        version = super().next_version(identity)
        code = identity["versionCode"]
        if version_code(identity["versionName"]) != code or version_code(version) <= code:
            raise ValueError("Release identity has inconsistent version numbers")
        return version

    def version_files(self, updated, previous, read):
        version = updated["versionName"]
        updated["versionCode"] = version_code(version)
        name = re.escape(previous["versionName"])
        pair = rf'(\bversionCode\s+){previous["versionCode"]}(\s+versionName\s+"){name}(")'
        text, count = re.subn(pair, lambda m: (
            f'{m[1]}{updated["versionCode"]}{m[2]}{version}{m[3]}'), read(self.gradle))
        if count != 1:
            raise ValueError("Expected exactly one matching Gradle release identity")
        return {self.gradle: text, **super().version_files(updated, previous, read)}

    def build(self, source, dist, tag):
        properties = source / "keystore.properties"
        if properties.exists() or properties.is_symlink():
            raise ValueError("Unexpected keystore.properties")
        path = source / self.gradle
        original = path.read_bytes()
        text = original.decode("utf-8")
        before = "if (project.hasProperty('salutRelease')) {"
        signing = '            signingConfig signingConfigs.debug\n'
        if text.count(before) != 1 or text.count(signing) != 1:
            raise ValueError("Unexpected release signing configuration")
        text = text.replace(before, "if (project.hasProperty('salutRelease') && !project.hasProperty('salutUnsignedRelease')) {")
        text = text.replace(signing, "            signingConfig project.hasProperty('salutUnsignedRelease') ? null : signingConfigs.debug\n")
        try:
            path.write_text(text, encoding="utf-8")
            subprocess.run(["bash", "./gradlew", "--console=plain", "--max-workers=4",
                            ":smarttubetv:assembleStmobileRelease", "-PsalutRelease", "-PsalutUnsignedRelease"],
                           cwd=source, check=True,
                           env=dict(os.environ, GRADLE_USER_HOME=str(source.resolve() / "build/gradle-user-home")))
        finally:
            path.write_bytes(original)
        for apk in require_apks(source / self.output, tag[1:]):
            shutil.copyfile(apk, dist / apk.name)

    def assets(self, dist, tag):
        return [*apk_paths(dist, tag[1:]), dist / "salut.json"]

    def verify(self, dist, tag):
        verify_apks(dist, tag)


def sdk_command(name, *arguments):
    sdk = Path(os.environ["ANDROID_HOME"])
    suffix = ".bat" if name == "apksigner" and os.name == "nt" else ".exe" if os.name == "nt" else ""
    tool = sdk / "build-tools" / "37.0.0" / (name + suffix)
    command = [str(tool), *map(str, arguments)]
    if suffix == ".bat":
        command = ["cmd.exe", "/d", "/c", *command]
    return subprocess.check_output(command, text=True, encoding="utf-8", errors="replace")


def apk_paths(dist, version):
    return [dist / f"Salut_{version}_{abi}.apk"
            for abi in ("arm64-v8a", "armeabi-v7a", "x86", "universal")]


def require_apks(dist, version):
    apks = apk_paths(dist, version)
    if set(dist.glob("*.apk")) != set(apks) or any(p.is_symlink() or not p.is_file() for p in apks):
        raise ValueError("Release must contain exactly the four expected APKs")
    return apks


def verify_apks(dist, tag):
    identity = json.loads((ROOT / Android.identity).read_text(encoding="utf-8"))
    version = identity["versionName"]
    if tag != "v" + version:
        raise ValueError("Tag does not match personal/release.json")
    apks = require_apks(dist, version)
    for apk in apks:
        abi = apk.stem.split("_")[-1]
        expected = {"arm64-v8a", "armeabi-v7a"} if abi == "universal" else {abi}
        badging = sdk_command("aapt", "dump", "badging", apk)
        package = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
        if not package or package.groups() != (identity["packageName"], str(identity["versionCode"]), version):
            raise ValueError(f"Unexpected package or version: {apk.name}")
        if "application-debuggable" in badging:
            raise ValueError(f"Public release is debuggable: {apk.name}")
        native = re.search(r"^native-code:(.*)$", badging, re.M)
        if not native or set(re.findall(r"'([^']+)'", native[1])) != expected:
            raise ValueError(f"Unexpected native libraries: {apk.name}")
        signatures = sdk_command("apksigner", "verify", "--print-certs", apk)
        signers = [line for line in signatures.splitlines() if "certificate SHA-256 digest:" in line]
        expected = f"certificate SHA-256 digest: {identity['certificateSha256']}"
        if signers not in ([f"V3.0 Signer: {expected}"], [f"Signer #1 {expected}"]):
            raise ValueError(f"Unexpected signing certificate: {apk.name}")
        print(f"Verified package, version and certificate: {apk.name}")
    subprocess.run([sys.executable, str(ROOT / "tools/update_manifest.py"),
                    "--tag", tag, "--dist", str(dist), "--out", str(dist / "salut.json")], check=True)


def verify(dist, tag):
    adapter = Android()
    adapter.verify(dist, tag)
    (dist / "SHA256SUMS").write_text(checksums(adapter.assets(dist, tag)), encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dist", required=True, type=Path)
    parser.add_argument("--tag", required=True)
    arguments = parser.parse_args()
    verify(arguments.dist, arguments.tag)
