"""Assemble a complete offline update from the signed release assets."""
import argparse
from pathlib import Path
import zipfile

from package import MODULES, digest


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("assets", type=Path)
    parser.add_argument("arch", choices=("x86", "x64"))
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    manifest = args.assets / f"manifest-{args.arch}.txt"
    signature = args.assets / f"manifest-{args.arch}.sig"
    lines = manifest.read_text(encoding="utf-8").splitlines()
    if lines[:2] != ["EDUPIXEL-MODULAR-2", args.arch]:
        raise ValueError("Unexpected manifest")
    with zipfile.ZipFile(args.output, "w") as z:
        z.write(manifest, "manifest.txt")
        z.write(signature, "manifest.sig")
        for name, line in zip(MODULES, lines[3:3 + len(MODULES)], strict=True):
            module, sha, size = line.split()
            if module != name:
                raise ValueError("Unexpected module")
            path = args.assets / (sha + ".zip")
            if path.stat().st_size != int(size) or digest(path) != sha:
                raise ValueError(f"Invalid module: {module}")
            z.write(path, path.name)


if __name__ == "__main__":
    main()
