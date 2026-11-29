"""Regression coverage for content-addressed incremental build archives."""
from pathlib import Path
import subprocess
import tempfile
from unittest.mock import patch
import zipfile

import package


def main():
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        source = root / "payload"
        for name in ("EduPixelLauncher.exe", "edupixel.jar", "public/login.html",
                     "desktop/EduPixelDesktop.exe", "desktop/libcef.dll",
                     "runtime/bin/java.exe", "updater.jar"):
            file = source / name
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_bytes(name.encode())
        bootstrap = root / "EduPixel.exe"
        bootstrap.write_bytes(b"bootstrap")
        key = root / "key.pem"
        subprocess.run(["openssl", "genpkey", "-algorithm", "ED25519", "-out", str(key)],
                       check=True)
        base = root / "base"
        package.build(source, base, "x64", 2, key, bootstrap)
        previous = base / "assets/manifest-x64.txt"
        initial = previous.read_text().splitlines()
        (source / "public/update-test.txt").write_bytes(b"next")
        fixture = root / "fixture"
        with patch.object(package, "archive", wraps=package.archive) as archive:
            package.build(source, fixture, "x64", 3, key, bootstrap, previous)
            assert archive.call_count == 1
        with zipfile.ZipFile(fixture / "EduPixel-Update-x64.epupdate") as bundle:
            manifest = bundle.read("manifest.txt").decode().splitlines()
            assert manifest[2] == "3"
            changed = [line for i, line in enumerate(manifest[3:10], 3)
                       if line != initial[i]]
            assert len(changed) == 1 and changed[0].startswith("frontend ")
            assert set(bundle.namelist()) == {"manifest.txt", "manifest.sig",
                                              changed[0].split()[1] + ".zip"}
        # Missing or corrupt archived bytes must never count as a cache hit.
        sha = initial[3].split()[1]
        damaged = previous.parent / (sha + ".zip")
        original = damaged.read_bytes()
        damaged.write_bytes(bytes([original[0] ^ 1]) + original[1:])
        with patch.object(package, "archive", wraps=package.archive) as archive:
            package.build(source, root / "fallback", "x64", 3, key, bootstrap, previous)
            assert archive.call_count == 2
        print("Verified six unchanged module archives reused and corrupt archive rebuilt")


if __name__ == "__main__":
    main()
