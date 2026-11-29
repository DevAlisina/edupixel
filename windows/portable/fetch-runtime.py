"""Fetch the pinned official BellSoft JRE for each supported Windows architecture."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import tempfile
from urllib.parse import quote
from urllib.request import Request, urlopen
import zipfile

# Latest documented Windows 7-compatible LTS feature family per architecture.
# Pin monthly security versions rather than letting reruns silently change binaries.
RUNTIMES = {
    "x86": ("21.0.13.1+5", "i586", "190f3195c3bcdf7ed5b6226815fb70c3114e48fa6d9a6f1bac280156fb240419"),
    "x64": ("25.0.5.1+5", "amd64", None),
}


def release_digest(version, filename):
    """Read GitHub's SHA-256 for the exact asset in BellSoft's pinned official release."""
    endpoint = "https://api.github.com/repos/bell-sw/Liberica/releases/tags/" + quote(version, safe="")
    request = Request(endpoint, headers={"Accept": "application/vnd.github+json",
                                          "X-GitHub-Api-Version": "2022-11-28",
                                          "User-Agent": "EduPixel-CI"})
    with urlopen(request, timeout=60) as response:
        release = json.load(response)
    if release.get("tag_name") != version or release.get("draft") or release.get("prerelease"):
        raise RuntimeError("Unexpected BellSoft release")
    matches = [a for a in release["assets"] if a["name"] == filename]
    if len(matches) != 1:
        raise RuntimeError("Official JRE ZIP not found")
    digest = matches[0].get("digest") or ""
    if not re.fullmatch(r"sha256:[0-9a-f]{64}", digest):
        raise RuntimeError("Official JRE SHA-256 missing from GitHub metadata")
    return digest.split(":", 1)[1]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("architecture", choices=RUNTIMES)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    version, vendor_arch, expected = RUNTIMES[args.architecture]
    filename = f"bellsoft-jre{version}-windows-{vendor_arch}.zip"
    url = f"https://github.com/bell-sw/Liberica/releases/download/{quote(version, safe='')}/{quote(filename, safe='')}"
    expected = expected or release_digest(version, filename)
    dest = args.destination
    if dest.exists():
        raise RuntimeError(f"Destination already exists: {dest}")
    with tempfile.TemporaryDirectory() as folder:
        root = Path(folder)
        archive = root / "jre.zip"
        with urlopen(url, timeout=120) as response, archive.open("wb") as out:
            shutil.copyfileobj(response, out)
        with archive.open("rb") as source:
            actual = hashlib.file_digest(source, "sha256").hexdigest()
        if actual != expected:
            raise RuntimeError("BellSoft JRE checksum mismatch")
        unpacked = root / "unpacked"
        with zipfile.ZipFile(archive) as z:
            z.extractall(unpacked)
        candidates = [p.parent.parent for p in unpacked.rglob("java.exe") if p.parent.name == "bin"]
        if len(candidates) != 1:
            raise RuntimeError("Unexpected JRE archive layout")
        java_home = candidates[0]
        if not (java_home / "lib/modules").is_file():
            raise RuntimeError("Missing runtime modules")
        shutil.copytree(java_home, dest)
    print(f"Verified and staged Liberica JRE {version} Windows {args.architecture}; SHA-256: {actual}")


if __name__ == "__main__":
    main()
