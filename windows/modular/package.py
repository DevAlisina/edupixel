"""Build deterministic, signed Windows distribution modules."""
import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess
import zipfile

MODULES = ("launcher", "backend", "frontend", "desktop-host", "chromium", "runtime", "updater")


def archive(path, files, source):
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        for file in sorted(files):
            info = zipfile.ZipInfo(file.relative_to(source).as_posix(), (1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            with file.open("rb") as stream, z.open(info, "w") as output:
                shutil.copyfileobj(stream, output)


def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def build(source, out, arch, sequence, key, bootstrap, previous=None):
    out.mkdir(parents=True, exist_ok=True)
    assets = out / "assets"
    assets.mkdir()
    groups = {
        "launcher": [source / "EduPixelLauncher.exe"],
        "backend": [source / "edupixel.jar"],
        "frontend": list((source / "public").rglob("*")),
        "desktop-host": [source / "desktop" / "EduPixelDesktop.exe"],
        "chromium": [p for p in (source / "desktop").rglob("*")
                     if p != source / "desktop" / "EduPixelDesktop.exe"],
        "runtime": list((source / "runtime").rglob("*")),
        "updater": [source / "updater.jar"],
    }
    lines = ["EDUPIXEL-MODULAR-2", arch, str(sequence)]
    inventory = []
    archives = []
    for name in MODULES:
        files = [p for p in groups[name] if p.is_file()]
        if not files:
            raise ValueError(f"Empty module: {name}")
        temp = assets / (name + ".zip")
        archive(temp, files, source)
        sha = digest(temp)
        dest = assets / (sha + ".zip")
        temp.rename(dest)
        lines.append(f"{name} {sha} {dest.stat().st_size}")
        for file in sorted(files):
            relative = file.relative_to(source).as_posix()
            if any(c in relative for c in "\t\r\n"):
                raise ValueError(f"Invalid inventory path: {relative}")
            inventory.append(f"{name}\t{digest(file)}\t{file.stat().st_size}\t{relative}")
        archives.append(dest)
    manifest = assets / f"manifest-{arch}.txt"
    signature = assets / f"manifest-{arch}.sig"
    manifest.write_bytes(("\n".join(lines + inventory) + "\n").encode("utf-8"))
    subprocess.run(["openssl", "pkeyutl", "-sign", "-rawin", "-inkey", str(key),
                    "-in", str(manifest), "-out", str(signature)], check=True)
    old = set()
    if previous:
        old = {line.split()[1] for line in previous.read_text(encoding="utf-8").splitlines()[3:3 + len(MODULES)]}
    if previous:
        with zipfile.ZipFile(out / f"EduPixel-Update-{arch}.epupdate", "w") as z:
            z.write(manifest, "manifest.txt")
            z.write(signature, "manifest.sig")
            for file in archives:
                if file.stem not in old:
                    z.write(file, file.name)
        return
    root = out / "distribution"
    release = root / "versions" / digest(manifest)
    release.mkdir(parents=True)
    for name in MODULES:
        for file in groups[name]:
            if file.is_file():
                target = release / file.relative_to(source)
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(file, target)
    shutil.copy2(manifest, release / "manifest.txt")
    shutil.copy2(signature, release / "manifest.sig")
    (root / "current.txt").write_bytes(digest(manifest).encode("ascii"))
    shutil.copy2(bootstrap, root / "EduPixel.exe")
    subprocess.run(["openssl", "pkey", "-in", str(key), "-pubout", "-outform", "DER",
                    "-out", str(root / "trust.der")], check=True)



def main():
    p = argparse.ArgumentParser()
    p.add_argument("source", type=Path)
    p.add_argument("out", type=Path)
    p.add_argument("arch", choices=("x86", "x64"))
    p.add_argument("sequence", type=int)
    p.add_argument("key", type=Path)
    p.add_argument("bootstrap", type=Path)
    p.add_argument("--previous", type=Path)
    a = p.parse_args()
    build(a.source, a.out, a.arch, a.sequence, a.key, a.bootstrap, a.previous)


if __name__ == "__main__":
    main()
