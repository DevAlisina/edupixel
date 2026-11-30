"""Validate signed incremental updates and fail-closed activation."""
import argparse
from contextlib import closing, contextmanager
import os
import hashlib
from pathlib import Path
import subprocess
import sqlite3
import zipfile


@contextmanager
def deny_delete(path, sharing=0x00000001 | 0x00000002):
    if os.name != "nt":
        yield
        return
    import ctypes
    from ctypes import wintypes

    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    create = kernel.CreateFileW
    create.argtypes = (wintypes.LPCWSTR, wintypes.DWORD, wintypes.DWORD,
                       wintypes.LPVOID, wintypes.DWORD, wintypes.DWORD, wintypes.HANDLE)
    create.restype = wintypes.HANDLE
    close = kernel.CloseHandle
    close.argtypes = (wintypes.HANDLE,)
    close.restype = wintypes.BOOL
    handle = create(str(path), 0x80000000, sharing,
                    None, 3, 0x80, None)
    if handle == ctypes.c_void_p(-1).value:
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        yield
    finally:
        close(handle)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("root", type=Path)
    p.add_argument("update", type=Path)
    p.add_argument("java", type=Path)
    args = p.parse_args()
    root = args.root.resolve()
    pointer = root / "current.txt"
    before = pointer.read_text()
    current = root / "versions" / before
    data = root / "EduPixel-data"
    data.mkdir(exist_ok=True)
    sentinel = data / "update-test.txt"
    sentinel.write_text("persistent data")
    db = data / "school.db"
    with closing(sqlite3.connect(db)) as conn:
        conn.execute("PRAGMA journal_mode=WAL")
        conn.execute("CREATE TABLE recovery_test (value TEXT NOT NULL)")
        conn.execute("INSERT INTO recovery_test VALUES ('preserved')")
        conn.commit()
    photos = data / "data/student-photos"
    photos.mkdir(parents=True)
    (photos / "1.jpg").write_bytes(b"photo fixture")
    def verify_data(path):
        with closing(sqlite3.connect(path / "school.db")) as conn:
            assert conn.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
            assert conn.execute("SELECT value FROM recovery_test").fetchone()[0] == "preserved"
        assert (path / "data/student-photos/1.jpg").read_bytes() == b"photo fixture"
    command = [str(args.java.resolve()), "-jar", str(current / "updater.jar"),
               str(root), "--apply"]

    def db_hash():
        with db.open("rb") as stream:
            return hashlib.file_digest(stream, "sha256").hexdigest()
    original_hash = db_hash()
    def run(file, success):
        with deny_delete(current / "updater.jar"), deny_delete(current / "runtime/bin/java.exe"):
            result = subprocess.run(command + [str(file.resolve())], capture_output=True, text=True)
        print(result.stdout, result.stderr)
        assert (result.returncode == 0) == success
        assert sentinel.read_text() == "persistent data"
        assert not list((root / "versions").glob("staging-*")), "Staging cleanup failed"
        return result.stdout

    with zipfile.ZipFile(args.update) as z:
        entries = z.namelist()
        modules = [n for n in entries if n.endswith(".zip")]
        assert len(modules) == 1, entries
        for corrupt in ("manifest.sig", modules[0]):
            bad = args.update.with_name("corrupt-" + corrupt + ".epupdate")
            with zipfile.ZipFile(bad, "w") as output:
                for name in entries:
                    payload = z.read(name)
                    if name == corrupt:
                        payload = bytes([payload[0] ^ 1]) + payload[1:]
                    output.writestr(name, payload)
            run(bad, False)
            assert pointer.read_text() == before
            bad.unlink()
        missing = args.update.with_name("missing-module.epupdate")
        with zipfile.ZipFile(missing, "w") as output:
            for name in entries:
                if name not in modules:
                    output.writestr(name, z.read(name))
        run(missing, False)
        assert pointer.read_text() == before
        missing.unlink()
    if os.name == "nt":
        lockfile = root / "session.lock"
        lockfile.touch()
        with deny_delete(lockfile, sharing=0):
            run(args.update, False)
        assert pointer.read_text() == before
        data_lock = data / ".edupixel-data.lock"
        data_lock.touch()
        with deny_delete(data_lock, sharing=0):
            run(args.update, False)
            assert pointer.read_text() == before
            assert not (data / "update-backups").exists(), "Backup started while data was locked"
    assert db_hash() == original_hash
    verify_data(data)
    assert not (root / "modules").exists(), "Redundant module cache in distribution"
    backend = current / "edupixel.jar"
    original = backend.read_bytes()
    try:
        backend.write_bytes(b"corrupt installed backend")
        run(args.update, False)
        assert pointer.read_text() == before
    finally:
        backend.write_bytes(original)
    original_db = db.read_bytes()
    try:
        db.write_bytes(b"invalid SQLite database")
        run(args.update, False)
        assert pointer.read_text() == before
    finally:
        db.write_bytes(original_db)
    verify_data(data)
    # Simulate abandoned files left by a terminated updater.
    (root / "download-123.part").write_bytes(b"partial")
    (root / "current-123.tmp").write_text("incomplete")
    abandoned = root / "versions/staging-123"
    abandoned.mkdir()
    (abandoned / "partial").write_bytes(b"partial")
    backup_staging = data / "update-backups/staging-123"
    backup_staging.mkdir(parents=True)
    (backup_staging / "school.db").write_bytes(b"partial")
    if os.name == "nt":
        with deny_delete(pointer):
            run(args.update, False)
        assert pointer.read_text() == before
        verify_data(data)
    output = run(args.update, True)
    lines = (current / "manifest.txt").read_text().splitlines()
    count = int(lines[3]) if lines[0] == "EDUPIXEL-MODULAR-3" else 7
    assert output.count("Downloaded ") == 1 and output.count("Reused ") == count - 1
    after = pointer.read_text()
    assert after != before and current.is_dir()
    assert not (root / "current-123.tmp").exists()
    assert not backup_staging.exists()
    backups = sorted((data / "update-backups").glob("backup-*"))
    assert 1 <= len(backups) <= 2
    for backup in backups:
        verify_data(backup)
        assert (backup / "versions.txt").read_text() == f"from={before}\nto={after}\n"
    assert db_hash() == original_hash, "Live database bytes changed during update"
    verify_data(data)
    assert (root / "versions" / after / "public" / "update-test.txt").read_text() == "next"
    activated = root / "versions" / after
    assert not (root / "modules").exists()
    assert not list(root.glob("download-*.part"))
    assert not list((root / "versions").glob("staging-*"))
    for name in ("desktop/libcef.dll", "edupixel.jar"):
        assert os.path.samefile(current / name, activated / name), f"Expected hard link: {name}"
    for name in ("runtime/bin/java.exe", "updater.jar", "public/login.html"):
        assert not os.path.samefile(current / name, activated / name), f"Expected independent file: {name}"
    for name in ("runtime/bin/java.exe", "updater.jar"):
        assert (current / name).read_bytes() == (activated / name).read_bytes()
    run(args.update, False)
    assert pointer.read_text() == after
    # Recovery requires an explicit compatibility confirmation and verifies the retained release.
    recovery = command[:-1] + ["--recover-previous", "--confirm-data-compatible"]
    result = subprocess.run(recovery[:-1], capture_output=True, text=True)
    assert result.returncode != 0 and pointer.read_text() == after
    previous_frontend = current / "public/login.html"
    previous_bytes = previous_frontend.read_bytes()
    try:
        previous_frontend.write_bytes(b"corrupt retained file")
        result = subprocess.run(recovery, capture_output=True, text=True)
        assert result.returncode != 0 and pointer.read_text() == after
    finally:
        previous_frontend.write_bytes(previous_bytes)
    result = subprocess.run(recovery, capture_output=True, text=True)
    print(result.stdout, result.stderr)
    assert result.returncode == 0 and pointer.read_text() == before
    verify_data(data)
    run(args.update, True)
    assert pointer.read_text() == after
    assert db_hash() == original_hash
    verify_data(data)
    print("Verified signature, corruption and replay rejection, interrupted activation and cleanup, verified school data backup, explicit recovery, and reapplication")


if __name__ == "__main__":
    main()
