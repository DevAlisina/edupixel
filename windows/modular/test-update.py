"""Validate signed incremental updates and fail-closed activation."""
import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess
import zipfile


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
    command = [str(args.java.resolve()), "-jar", str(current / "updater.jar"),
               str(root), "--apply"]

    def run(file, success):
        result = subprocess.run(command + [str(file.resolve())], capture_output=True, text=True)
        print(result.stdout, result.stderr)
        assert (result.returncode == 0) == success
        assert sentinel.read_text() == "persistent data"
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
    output = run(args.update, True)
    assert output.count("Downloaded ") == 1 and output.count("Reused ") == 6
    after = pointer.read_text()
    assert after != before and current.is_dir()
    assert (root / "versions" / after / "public" / "update-test.txt").read_text() == "next"
    run(args.update, False)
    assert pointer.read_text() == after
    print("Verified signature, corruption rejection, incremental acquisition, atomic activation and replay rejection")


if __name__ == "__main__":
    main()
