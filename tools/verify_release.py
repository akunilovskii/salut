"""Validate signed release APKs before generating the public update feed."""
import argparse
import hashlib
import json
import os
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def sdk_command(name, *arguments):
    sdk = pathlib.Path(os.environ["ANDROID_HOME"])
    suffix = ".bat" if name == "apksigner" and os.name == "nt" else ".exe" if os.name == "nt" else ""
    tool = sdk / "build-tools" / "37.0.0" / (name + suffix)
    command = [str(tool), *map(str, arguments)]
    if suffix == ".bat":
        command = ["cmd.exe", "/d", "/c", *command]
    return subprocess.check_output(command, text=True, encoding="utf-8", errors="replace")


def verify(dist, tag):
    identity = json.loads((ROOT / "personal/release.json").read_text(encoding="utf-8"))
    version = identity["versionName"]
    if tag != "v" + version:
        raise ValueError("Tag does not match personal/release.json")
    apks = [dist / f"Salut_{version}_{abi}.apk"
            for abi in ("arm64-v8a", "armeabi-v7a", "x86", "universal")]
    if set(dist.glob("*.apk")) != set(apks) or not all(apk.is_file() for apk in apks):
        raise ValueError("Release must contain exactly the four expected APKs")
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
        digests = re.findall(r"^Signer #\d+ certificate SHA-256 digest: (.*)$", signatures, re.M)
        if [value.lower() for value in digests] != [identity["certificateSha256"]]:
            raise ValueError(f"Unexpected signing certificate: {apk.name}")
        print(f"Verified package, version and certificate: {apk.name}")
    subprocess.run([sys.executable, str(ROOT / "tools/update_manifest.py"),
                    "--tag", tag, "--dist", str(dist), "--out", str(dist / "salut.json")], check=True)
    checksums = [f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path.name}"
                 for path in [*apks, dist / "salut.json"]]
    (dist / "SHA256SUMS").write_text("\n".join(checksums) + "\n", encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dist", required=True, type=pathlib.Path)
    parser.add_argument("--tag", required=True)
    arguments = parser.parse_args()
    verify(arguments.dist, arguments.tag)
