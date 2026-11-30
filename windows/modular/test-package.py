"""Regression coverage for content-addressed incremental build archives."""
import argparse
from pathlib import Path
import subprocess
import tempfile
from unittest.mock import patch
import zipfile

import package


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--updater-classes", type=Path)
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        source = root / "payload"
        for name in ("EduPixelLauncher.exe", "edupixel.jar", "public/login.html",
                     "desktop/EduPixelDesktop.exe", "desktop/libcef.dll",
                     "runtime/bin/java.exe", "runtime/bin/javaw.exe", "updater.jar"):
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
        # A legacy manifest is a valid patch base for the new module layout.
        (source / "lib").mkdir()
        (source / "lib/sqlite.jar").write_bytes(b"dependency")
        (source / "edupixel.jar").write_bytes(b"thin backend")
        modern = root / "modern"
        package.build(source, modern, "x64", 4, key, bootstrap, protocol=3)
        modern_manifest = modern / "assets/manifest-x64.txt"
        declarations, inventory = package.manifest_modules(modern_manifest.read_text().splitlines(), "x64", 3)
        assert list(declarations) == list(package.MODULES) + ["dependencies"]
        assert any(line.endswith("\tlib/sqlite.jar") for line in inventory)
        assert (modern / "distribution/versions" / package.digest(modern_manifest) / "lib/sqlite.jar").is_file()
        package.build(source, root / "migration", "x64", 4, key, bootstrap, previous, protocol=3)
        with zipfile.ZipFile(root / "migration/EduPixel-Update-x64.epupdate") as bundle:
            assert {declarations[name][0] + ".zip" for name in ("backend", "dependencies", "frontend")} == {
                name for name in bundle.namelist() if name.endswith(".zip")}
        if args.updater_classes:
            distribution = base / "distribution"
            pointer = distribution / "current.txt"
            before = pointer.read_text()
            command = ["java", "-cp", str(args.updater_classes.resolve()), "Updater", str(distribution)]
            marker = distribution / "EduPixel-data/migration-test.txt"
            marker.parent.mkdir()
            marker.write_text("preserve")
            bundle = root / "migration/EduPixel-Update-x64.epupdate"
            subprocess.run(command + ["--apply", str(bundle)], check=True)
            assert pointer.read_text() == package.digest(modern_manifest)
            assert marker.read_text() == "preserve"
            assert (distribution / "versions" / pointer.read_text() / "lib/sqlite.jar").read_bytes() == b"dependency"
            # Explicit recovery may return to v2, then the same signed patch applies again.
            subprocess.run(command + ["--recover-previous", "--confirm-data-compatible"], check=True)
            assert pointer.read_text() == before
            subprocess.run(command + ["--apply", str(bundle)], check=True)
            assert pointer.read_text() == package.digest(modern_manifest)
            assert marker.read_text() == "preserve"
        print("Verified signed seven-to-eight-module migration patch")
        print("Verified six unchanged module archives reused and corrupt archive rebuilt")


if __name__ == "__main__":
    main()
