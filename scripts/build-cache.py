"""Record and verify exact build-output inventory and original compilation commit."""
import argparse
import hashlib
import json
import os
from pathlib import Path

def inventory(root):
    if not root.is_dir():
        raise SystemExit(f"Missing build output directory: {root}")
    result = {}
    for path in sorted(root.rglob("*")):
        if path.is_symlink():
            raise SystemExit(f"Unexpected symlink in build output: {path}")
        if path.is_file():
            with path.open("rb") as source:
                result[path.relative_to(root).as_posix()] = hashlib.file_digest(source, "sha256").hexdigest()
    if not result:
        raise SystemExit(f"Empty build output: {root}")
    return result

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=("record", "verify"))
    parser.add_argument("directory", type=Path)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("key")
    args = parser.parse_args()
    files = inventory(args.directory)
    if args.mode == "record":
        args.manifest.parent.mkdir(parents=True, exist_ok=True)
        args.manifest.write_text(json.dumps({
            "build_key": args.key, "built_from_commit": os.environ["GITHUB_SHA"],
            "sha256": files,
        }, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    else:
        data = json.loads(args.manifest.read_text(encoding="utf-8"))
        if data.get("build_key") != args.key or data.get("sha256") != files:
            raise SystemExit("Cached build output fingerprint or checksum mismatch")
        commit = data.get("built_from_commit", "")
        if len(commit) != 40 or any(c not in "0123456789abcdef" for c in commit):
            raise SystemExit("Invalid build provenance")
        print(f"Verified cached output compiled at {commit}")

if __name__ == "__main__":
    main()
