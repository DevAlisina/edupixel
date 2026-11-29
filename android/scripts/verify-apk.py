"""Verify the final APK actually contains this run's native library and all web files."""
from pathlib import Path
import hashlib
import sys
import zipfile

apk, payload = map(Path, sys.argv[1:])
expected = {}
for directory, prefix in (("jniLibs", "lib"), ("assets", "assets")):
    root = payload / directory
    for path in root.rglob("*"):
        if path.is_file():
            expected[f"{prefix}/{path.relative_to(root).as_posix()}"] = path
if "lib/arm64-v8a/libedupixel.so" not in expected or "assets/edupixel/public/index.html" not in expected:
    raise SystemExit("Missing required staged inputs")
with zipfile.ZipFile(apk) as archive:
    actual = {name for name in archive.namelist() if name.startswith("assets/edupixel/") and not name.endswith("/")}
    if actual != {name for name in expected if name.startswith("assets/edupixel/")}:
        raise SystemExit("APK web asset tree differs from the staged payload")
    for entry, source in expected.items():
        if hashlib.sha256(archive.read(entry)).digest() != hashlib.sha256(source.read_bytes()).digest():
            raise SystemExit(f"APK content mismatch: {entry}")
print(f"Verified {len(expected)} APK payload files against the native artifact.")
