"""Assemble a complete offline update from the signed release assets."""
import argparse
from pathlib import Path
import zipfile

from package import manifest_modules, digest


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("assets", type=Path)
    parser.add_argument("arch", choices=("x86", "x64"))
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    manifest = args.assets / f"manifest-{args.arch}.txt"
    signature = args.assets / f"manifest-{args.arch}.sig"
    lines = manifest.read_text(encoding="utf-8").splitlines()
    modules, _ = manifest_modules(lines, args.arch)
    with zipfile.ZipFile(args.output, "w") as z:
        z.write(manifest, "manifest.txt")
        z.write(signature, "manifest.sig")
        for module, (sha, size) in modules.items():
            path = args.assets / (sha + ".zip")
            if path.stat().st_size != int(size) or digest(path) != sha:
                raise ValueError(f"Invalid module: {module}")
            z.write(path, path.name)


if __name__ == "__main__":
    main()
