"""Verify a real signed beta-to-beta upgrade, without modifying release assets."""
import argparse
from contextlib import closing
import hashlib
import os
from pathlib import Path
import re
import sqlite3
import subprocess
import sys
import tempfile
import zipfile


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def run(command, expected=(0,), *, timeout=240):
    result = subprocess.run([str(part) for part in command], timeout=timeout,
                            capture_output=True, text=True, errors="replace")
    print(result.stdout, result.stderr, flush=True)
    if result.returncode not in expected:
        raise RuntimeError(f"Unexpected exit {result.returncode}: {command[0]}")
    return result.stdout


def bundle_id(path, arch, version):
    with zipfile.ZipFile(path) as bundle:
        manifest = bundle.read("manifest.txt")
        lines = manifest.decode("utf-8").splitlines()
        assert lines[:3] == ["EDUPIXEL-MODULAR-2", arch, str(2 * version)]
        return hashlib.sha256(manifest).hexdigest()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("installer", type=Path)
    parser.add_argument("patch", type=Path)
    parser.add_argument("full", type=Path)
    parser.add_argument("arch", choices=("x86", "x64"))
    parser.add_argument("from_version", type=int)
    parser.add_argument("to_version", type=int)
    args = parser.parse_args()
    assert args.to_version > args.from_version
    installer, patch, full = (p.resolve() for p in (args.installer, args.patch, args.full))
    target_id = bundle_id(patch, args.arch, args.to_version)
    assert bundle_id(full, args.arch, args.to_version) == target_id
    local = Path(os.environ["LOCALAPPDATA"])
    data = local / "EduPixel" / "data"
    if (local / "EduPixel").exists() or (local / "EduPixel-experimental-data").exists():
        raise RuntimeError("Release QA requires a clean disposable Windows account")
    smoke = Path(__file__).resolve().parents[2] / "portable/smoke.py"

    with tempfile.TemporaryDirectory(prefix="EduPixel release QA ") as directory:
        root = Path(directory) / "installed"
        silent = ["/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART"]
        run([installer, *silent, f"/DIR={root}"])
        uninstaller = root / "unins000.exe"
        assert uninstaller.is_file()
        try:
            assert (root / "installed.mode").is_file()
            pointer = root / "current.txt"
            before = pointer.read_text()
            assert re.fullmatch("[0-9a-f]{64}", before)
            base = root / "versions" / before
            old_manifest = base / "manifest.txt"
            assert digest(old_manifest) == before
            assert old_manifest.read_text().splitlines()[:3] == [
                "EDUPIXEL-MODULAR-2", args.arch, str(2 * args.from_version)]
            trust_hash = digest(root / "trust.der")
            bootstrap_hash = digest(root / "EduPixel.exe")

            def updater(*options, expected=(0,)):
                current = root / "versions" / pointer.read_text()
                return run([current / "runtime/bin/java.exe", "-jar",
                            current / "updater.jar", root, *options], expected)

            def check_immutable():
                assert digest(root / "trust.der") == trust_hash
                assert digest(root / "EduPixel.exe") == bootstrap_hash

            run([sys.executable, smoke, root, "--modular", "--desktop", "--installed"])
            db = data / "school.db"
            photo = data / "data/student-photos/release-qa.jpg"
            photo.parent.mkdir(parents=True, exist_ok=True)
            photo.write_bytes(b"release QA photo")
            with closing(sqlite3.connect(db)) as conn:
                conn.execute("CREATE TABLE release_qa (value TEXT NOT NULL)")
                conn.execute("INSERT INTO release_qa VALUES ('preserved')")
                conn.commit()

            def verify(directory):
                with closing(sqlite3.connect(directory / "school.db")) as conn:
                    assert conn.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
                    assert conn.execute("SELECT value FROM release_qa").fetchone() == ("preserved",)
                assert (directory / photo.relative_to(data)).read_bytes() == b"release QA photo"

            original = digest(db)
            updater("--check-only", expected=(10,))
            assert pointer.read_text() == before and digest(db) == original
            # Run the installed updater against its actual signed online feed.
            classes = Path(directory) / "qa-classes"
            classes.mkdir()
            installed_updater = base / "updater.jar"
            run(["javac", "--release", "21", "-cp", installed_updater, "-d", classes,
                 Path(__file__).with_name("OnlineUpgrade.java")])
            output = run([base / "runtime/bin/java.exe", "-cp",
                          os.pathsep.join((str(classes), str(installed_updater))),
                          "OnlineUpgrade", root], timeout=600)
            planned = int(re.search(r"^Online planned module bytes: ([0-9]+)$", output, re.M)[1])
            sequence = int(re.search(r"^Online target sequence: ([0-9]+)$", output, re.M)[1])
            online_id = re.search(r"^Online target manifest: ([0-9a-f]{64})$", output, re.M)[1]
            downloaded = sum(int(size) for size in re.findall(
                r"^Downloaded [a-z-]+ \(([0-9]+) bytes\)$", output, re.M))
            assert downloaded == planned > 0, "Actual online module bytes did not match the plan"
            assert sequence > 2 * args.from_version and sequence % 2 == 0
            assert pointer.read_text() == online_id and digest(db) == original
            online_manifest = root / "versions" / online_id / "manifest.txt"
            assert digest(online_manifest) == online_id
            assert online_manifest.read_text().splitlines()[:3] == [
                "EDUPIXEL-MODULAR-2", args.arch, str(sequence)]
            check_immutable()
            verify(data)
            backups = list((data / "update-backups").glob("backup-*"))
            assert backups
            for backup in backups:
                verify(backup)
            run([sys.executable, smoke, root, "--modular", "--desktop", "--installed"])
            verify(data)
            original = digest(db)
            updater("--recover-previous", "--confirm-data-compatible")
            assert pointer.read_text() == before and digest(db) == original
            verify(data)
            print(f"Verified real online upgrade to 0.1.{sequence // 2}-beta "
                  f"({downloaded} module bytes), data retention and recovery.")

            updater("--apply", patch)
            assert pointer.read_text() == target_id and digest(db) == original
            check_immutable()
            verify(data)
            for backup in (data / "update-backups").glob("backup-*"):
                verify(backup)
            assert list((data / "update-backups").glob("backup-*"))
            run([sys.executable, smoke, root, "--modular", "--desktop", "--installed"])
            verify(data)
            original = digest(db)
            updater("--recover-previous", "--confirm-data-compatible")
            assert pointer.read_text() == before and digest(db) == original
            # Unlink first so a retained hard link cannot alter the other release.
            backend = base / "edupixel.jar"
            backend.unlink()
            backend.write_bytes(b"damaged backend")
            updater("--apply", full)
            assert pointer.read_text() == target_id and digest(db) == original
            repaired = root / "versions" / target_id
            backend_entry = next(line.split("\t") for line in
                                 (repaired / "manifest.txt").read_text().splitlines()[10:]
                                 if line.endswith("\tedupixel.jar"))
            assert digest(repaired / "edupixel.jar") == backend_entry[1]
            assert digest(repaired / "edupixel.jar") != digest(backend)
            check_immutable()
            verify(data)
            updater("--check-only", expected=(0, 10))
            assert pointer.read_text() == target_id
            run([sys.executable, smoke, root, "--modular", "--desktop", "--installed"])
            verify(data)
            final_db_hash = digest(db)
            final_photo_hash = digest(photo)
        finally:
            if uninstaller.is_file():
                run([uninstaller, *silent])
        assert not (root / "versions").exists()
        verify(data)
        assert digest(db) == final_db_hash and digest(photo) == final_photo_hash
        print("Verified published installer, signed online module download, real patch, recovery, full offline repair and uninstall data retention.")


if __name__ == "__main__":
    main()
