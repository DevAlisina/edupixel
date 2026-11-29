"""Exercise an update of the actual installed application and its external data."""
import argparse
from contextlib import closing
import hashlib
from pathlib import Path
import os
import shutil
import sqlite3
import subprocess


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("root", type=Path)
    parser.add_argument("fixture", type=Path)
    parser.add_argument("trust", type=Path)
    parser.add_argument("signature", type=Path)
    args = parser.parse_args()
    root = args.root.resolve()
    assert (root / "installed.mode").is_file()
    data = Path(os.environ["LOCALAPPDATA"]) / "EduPixel" / "data"
    db = data / "school.db"
    photo = data / "data/student-photos/qa-fixture.jpg"
    photo.parent.mkdir(parents=True, exist_ok=True)
    photo.write_bytes(b"installed photo fixture")
    with closing(sqlite3.connect(db)) as conn:
        conn.execute("CREATE TABLE qa_installed_update (value TEXT NOT NULL)")
        conn.execute("INSERT INTO qa_installed_update VALUES ('preserved')")
        conn.commit()

    def verify(directory):
        with closing(sqlite3.connect(directory / "school.db")) as conn:
            assert conn.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
            assert conn.execute("SELECT value FROM qa_installed_update").fetchone()[0] == "preserved"
        assert (directory / photo.relative_to(data)).read_bytes() == b"installed photo fixture"

    before_hash = digest(db)
    pointer = root / "current.txt"
    before = pointer.read_text()
    current = root / "versions" / before
    shutil.copy2(args.trust, root / "trust.der")
    shutil.copy2(args.signature, current / "manifest.sig")
    java = current / "runtime/bin/java.exe"
    result = subprocess.run([str(java), "-jar", str(current / "updater.jar"),
                             str(root), "--apply", str(args.fixture.resolve())],
                            capture_output=True, text=True, timeout=180)
    print(result.stdout, result.stderr)
    result.check_returncode()
    after = pointer.read_text()
    assert after != before
    assert (root / "versions" / after / "public/update-test.txt").read_text() == "next"
    assert digest(db) == before_hash, "Installed database changed during update"
    verify(data)
    backups = list((data / "update-backups").glob("backup-*"))
    assert len(backups) == 1
    verify(backups[0])
    assert not (root / "EduPixel-data").exists(), "Installed data written inside program directory"
    print("Verified installed upgrade, external data, snapshot and unchanged database hash")


if __name__ == "__main__":
    main()
