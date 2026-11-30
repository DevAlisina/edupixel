"""Build deterministic, signed Windows distribution modules."""
import argparse
import hashlib
import re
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


def manifest_modules(lines, arch, protocol=None):
    """Read declarations from either signed manifest contract."""
    if len(lines) < 6 or lines[1] != arch or lines[0] not in ("EDUPIXEL-MODULAR-2", "EDUPIXEL-MODULAR-3"):
        raise ValueError("Unexpected manifest")
    actual = int(lines[0][-1])
    if protocol is not None and actual != protocol:
        raise ValueError("Unexpected manifest protocol")
    start = 3 if actual == 2 else 4
    if actual == 3 and not re.fullmatch(r"[1-9][0-9]{0,2}", lines[3]):
        raise ValueError("Invalid module count")
    count = len(MODULES) if actual == 2 else int(lines[3])
    if not 1 <= count <= 128 or len(lines) <= start + count:
        raise ValueError("Invalid module count")
    modules = {}
    for i, line in enumerate(lines[start:start + count]):
        name, sha, size = line.split(" ")
        if (not re.fullmatch(r"[a-z][a-z0-9-]{0,47}", name) or name in modules
                or (actual == 2 and name != MODULES[i])
                or not re.fullmatch(r"[0-9a-f]{64}", sha)
                or not re.fullmatch(r"[1-9][0-9]{0,9}", size) or int(size) > 2147483648):
            raise ValueError("Invalid module declaration")
        modules[name] = (sha, int(size))
    return modules, lines[start + count:]


def build(source, out, arch, sequence, key, bootstrap, previous=None, protocol=2):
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
    names = MODULES
    if protocol == 3:
        groups["dependencies"] = list((source / "lib").glob("*.jar"))
        names = MODULES + ("dependencies",)
    elif protocol != 2:
        raise ValueError("Unsupported protocol")
    lines = [f"EDUPIXEL-MODULAR-{protocol}", arch, str(sequence)]
    if protocol == 3:
        lines.append(str(len(names)))
    inventory = []
    archives = []
    old = set()
    previous_modules = {}
    previous_inventory = {}
    if previous:
        previous_lines = previous.read_text(encoding="utf-8").splitlines()
        previous_modules, entries = manifest_modules(previous_lines, arch)
        old = {sha for sha, _ in previous_modules.values()}
        for line in entries:
            name = line.split("\t", 1)[0]
            previous_inventory.setdefault(name, []).append(line)
    for name in names:
        files = [p for p in groups[name] if p.is_file()]
        if not files:
            raise ValueError(f"Empty module: {name}")
        entries = []
        for file in sorted(files):
            relative = file.relative_to(source).as_posix()
            if any(c in relative for c in "\t\r\n"):
                raise ValueError(f"Invalid inventory path: {relative}")
            entries.append(f"{name}\t{digest(file)}\t{file.stat().st_size}\t{relative}")
        inventory.extend(entries)
        if name in previous_modules and entries == previous_inventory.get(name):
            sha, size = previous_modules[name]
            prior_archive = previous.parent / (sha + ".zip")
            if (prior_archive.is_file() and prior_archive.stat().st_size == size
                    and digest(prior_archive) == sha):
                lines.append(f"{name} {sha} {size}")
                print(f"Reused archive: {name}")
                continue
        temp = assets / (name + ".zip")
        archive(temp, files, source)
        sha = digest(temp)
        dest = assets / (sha + ".zip")
        temp.rename(dest)
        lines.append(f"{name} {sha} {dest.stat().st_size}")
        archives.append(dest)
        print(f"Built archive: {name}")
    manifest = assets / f"manifest-{arch}.txt"
    signature = assets / f"manifest-{arch}.sig"
    manifest.write_bytes(("\n".join(lines + inventory) + "\n").encode("utf-8"))
    subprocess.run(["openssl", "pkeyutl", "-sign", "-rawin", "-inkey", str(key),
                    "-in", str(manifest), "-out", str(signature)], check=True)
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
    for name in names:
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
    p.add_argument("--protocol", type=int, choices=(2, 3), default=2)
    a = p.parse_args()
    build(a.source, a.out, a.arch, a.sequence, a.key, a.bootstrap, a.previous, a.protocol)


if __name__ == "__main__":
    main()
