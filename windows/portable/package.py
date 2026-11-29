"""Attach a verified file tree to a Windows x86 or x64 PE."""
import argparse
import hashlib
from pathlib import Path
import shutil
import struct

MAGIC = b"EDUPIX32"

def safe_name(name):
    parts = name.split("/")
    if any(not p or p in (".", "..") or p[-1:] in (".", " ") or
           any(c in p for c in '\\:*?"<>|\x00') for p in parts):
        raise ValueError(f"Unsafe payload name: {name!r}")

def verify_pe(path, architecture):
    machine = {"x86": 0x014c, "x64": 0x8664}[architecture]
    with path.open("rb") as source:
        if source.read(2) != b"MZ":
            raise ValueError(f"Not a PE: {path}")
        source.seek(0x3C)
        offset, = struct.unpack("<I", source.read(4))
        source.seek(offset)
        if source.read(6) != b"PE\0\0" + struct.pack("<H", machine):
            raise ValueError(f"Not a Windows {architecture} PE: {path}")

def files(root):
    paths = sorted(p for p in root.rglob("*") if p.is_file())
    names = [p.relative_to(root).as_posix() for p in paths]
    if not 0 < len(names) <= 8192 or len(set(n.casefold() for n in names)) != len(names):
        raise ValueError("Invalid payload file count or duplicate paths")
    for name in names:
        safe_name(name)
    return list(zip(names, paths))

def bundle(launcher, root, output, architecture):
    verify_pe(launcher, architecture)
    verify_pe(root / "runtime/bin/java.exe", architecture)
    # The JVM must match the executable too. The Java 21 x86 runtime may use
    # either the client or server VM directory.
    jvms = list((root / "runtime/bin").rglob("jvm.dll"))
    if not jvms:
        raise ValueError("Missing JVM DLL")
    for jvm in jvms:
        verify_pe(jvm, architecture)
    if not (root / "public/index.html").is_file() or not (root / "edupixel.jar").is_file():
        raise ValueError("Missing mandatory app files")
    desktop = root / "desktop"
    if desktop.exists():
        for filename in ("EduPixelDesktop.exe", "libcef.dll", "chrome_elf.dll",
                         "icudtl.dat", "resources.pak", "locales/en-US.pak", "CEF-LICENSE.txt"):
            if not (desktop / filename).is_file():
                raise ValueError(f"Missing CEF runtime file: {filename}")
        for path in desktop.rglob("*"):
            if path.is_file() and path.suffix.lower() in (".dll", ".exe"):
                verify_pe(path, architecture)
    items = files(root)
    with output.open("wb") as target, launcher.open("rb") as source:
        shutil.copyfileobj(source, target)
        offset = target.tell()
        target.write(struct.pack("<I", len(items)))
        for name, path in items:
            encoded = name.encode("utf-16-le")
            target.write(struct.pack("<II", len(encoded) // 2, path.stat().st_size))
            target.write(encoded)
            with path.open("rb") as source:
                shutil.copyfileobj(source, target)
        target.write(struct.pack("<Q8s", offset, MAGIC))
    # Independently verify the exact packaged bytes and file order.
    with output.open("rb") as source:
        source.seek(-16, 2)
        end = source.tell()
        start, magic = struct.unpack("<Q8s", source.read(16))
        if start != offset or magic != MAGIC:
            raise ValueError("Invalid payload footer")
        source.seek(start)
        count, = struct.unpack("<I", source.read(4))
        if count != len(items):
            raise ValueError("Invalid payload file count")
        for name, path in items:
            length, size = struct.unpack("<II", source.read(8))
            actual = source.read(length * 2).decode("utf-16-le")
            remaining = size
            digest = hashlib.sha256()
            while remaining:
                block = source.read(min(remaining, 1024 * 1024))
                if not block:
                    raise ValueError("Truncated payload")
                digest.update(block)
                remaining -= len(block)
            with path.open("rb") as original:
                expected = hashlib.file_digest(original, "sha256").digest()
            if actual != name or digest.digest() != expected:
                raise ValueError(f"Payload verification failed: {name}")
        if source.tell() != end:
            raise ValueError("Unexpected payload length")
    print(f"Verified {len(items)} embedded files; {output.stat().st_size:,} bytes")

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("architecture", choices=("x86", "x64"))
    parser.add_argument("launcher", type=Path)
    parser.add_argument("root", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    bundle(args.launcher, args.root, args.output, args.architecture)

if __name__ == "__main__":
    main()
