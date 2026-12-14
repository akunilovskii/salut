"""Trusted release targets. Register instances in release_train, never load code from release data.

Build into an empty directory. After any isolated signing step, verify the payload
and generate sidecars. Publication uses the same ordered file list for checksums
and uploads. Both targets use stable vX.Y.Z tags and a JSON versionName.
"""
from abc import ABC, abstractmethod
import hashlib
import json
from pathlib import Path
import re
from zipfile import ZipFile, ZipInfo


def checksums(paths):
    lines = []
    for path in paths:
        with path.open("rb") as stream:
            lines.append(f"{hashlib.file_digest(stream, 'sha256').hexdigest()}  {path.name}\n")
    return "".join(lines)


class ReleaseAdapter(ABC):
    name: str
    identity = Path("release.json")
    metadata = ("CHANGELOG*.md",)

    def next_version(self, identity):
        major, minor, _ = identity["versionName"].split(".")
        return f"{major}.{int(minor) + 1}.0"

    def version_files(self, updated, previous, read):
        """Generate identical edits from either working files or a PR base revision."""
        return {self.identity: json.dumps(updated, indent=2) + "\n"}

    @abstractmethod
    def build(self, source, dist, tag):
        """Package unsigned inputs without credentials."""

    @abstractmethod
    def assets(self, dist, tag):
        """Exact publication payload, excluding shared SHA256SUMS."""

    @abstractmethod
    def verify(self, dist, tag):
        """Validate build outputs and produce any platform metadata."""


class StaticAssets(ReleaseAdapter):
    """Package regular files under public/ as a reproducible, named ZIP."""

    def __init__(self, name):
        if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_-]*", name):
            raise ValueError("Invalid artifact name")
        self.name = name

    def assets(self, dist, tag):
        return [dist / f"{self.name}-{tag}.zip"]

    def build(self, source, dist, tag):
        root = source / "public"
        if root.is_symlink() or not root.is_dir():
            raise ValueError("Expected a public directory")
        with ZipFile(self.assets(dist, tag)[0], "x") as archive:
            for path in sorted(root.rglob("*")):
                if path.is_symlink():
                    raise ValueError("Static assets cannot be links")
                if path.is_file():
                    archive.writestr(ZipInfo(path.relative_to(root).as_posix()), path.read_bytes())
            if not archive.namelist():
                raise ValueError("Empty static assets")

    def verify(self, dist, tag):
        with ZipFile(self.assets(dist, tag)[0]) as archive:
            names = archive.namelist()
            if (not names or len(set(names)) != len(names) or archive.testzip() or
                    any(Path(n).is_absolute() or ".." in Path(n).parts or "\\" in n for n in names)):
                raise ValueError("Invalid static archive")
