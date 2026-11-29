"""Fetch the exact archived CEF distribution, verify its vendor checksum, unpack."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import tarfile
from urllib.parse import quote
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parent
LOCK = json.loads((ROOT / "dependencies/cef.lock.json").read_text())

def digest(path, algorithm):
    with path.open("rb") as source:
        return hashlib.file_digest(source, algorithm).hexdigest()

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("arch", choices=LOCK["architectures"])
    parser.add_argument("archive", type=Path)
    parser.add_argument("destination", type=Path)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--verify-only", action="store_true")
    mode.add_argument("--extract-verified", metavar="SHA256")
    args = parser.parse_args()
    stem = f'cef_binary_{LOCK["cef"]}+chromium-{LOCK["chromium"]}_{LOCK["architectures"][args.arch]}_{LOCK["distribution"]}'
    filename = stem + ".tar.bz2"
    url = LOCK["base_url"] + "/" + quote(filename, safe="")
    if args.extract_verified:
        if not re.fullmatch(r"[0-9a-f]{64}", args.extract_verified):
            raise ValueError("Invalid verified archive SHA-256")
        if digest(args.archive, "sha256") != args.extract_verified:
            raise RuntimeError("Verified archive changed before extraction")
    else:
        # The official historical distributor publishes SHA-1 sidecars, not
        # SHA-256 pins. Retrieve over HTTPS and verify even on cache hits.
        with urlopen(url + ".sha1", timeout=60) as response:
            checksum = response.read(4096).decode("ascii").strip().split()[0].lower()
        if not re.fullmatch(r"[0-9a-f]{40}", checksum):
            raise RuntimeError("Invalid vendor SHA-1 sidecar")
        archive = args.archive
        archive.parent.mkdir(parents=True, exist_ok=True)
        if not archive.is_file():
            partial = archive.with_suffix(".partial")
            try:
                with urlopen(url, timeout=180) as response, partial.open("wb") as out:
                    shutil.copyfileobj(response, out)
                if digest(partial, "sha1") != checksum:
                    raise RuntimeError("CEF download checksum mismatch")
                partial.replace(archive)
            finally:
                partial.unlink(missing_ok=True)
        if digest(archive, "sha1") != checksum:
            raise RuntimeError("CEF archive checksum mismatch")
        sha256 = digest(archive, "sha256")
        print(f"Verified {filename}, SHA-1={checksum}, SHA-256={sha256}")
    if args.verify_only:
        return
    archive = args.archive
    args.destination.mkdir(parents=True, exist_ok=False)
    with tarfile.open(archive, "r:bz2") as tar:
        tar.extractall(args.destination, filter="data")
    root = args.destination / stem
    for name in ("cmake/FindCEF.cmake", "Release/libcef.dll", "Release/cef_sandbox.lib",
                 "Resources/icudtl.dat", "LICENSE.txt"):
        if not (root / name).is_file():
            raise RuntimeError(f"Missing expected CEF file: {name}")
    print(root.resolve())

if __name__ == "__main__":
    main()
