"""Fetch the pinned official BellSoft JRE for each supported Windows architecture."""
import argparse
import hashlib
from pathlib import Path
import shutil
import tempfile
from urllib.parse import quote
from urllib.request import urlopen
import zipfile

# Latest documented Windows 7-compatible LTS feature family per architecture.
# Pin monthly security versions rather than letting reruns silently change binaries.
RUNTIMES = {
    "x86": ("21.0.13.1+5", "i586", "190f3195c3bcdf7ed5b6226815fb70c3114e48fa6d9a6f1bac280156fb240419"),
    "x64": ("25.0.5.1+5", "amd64", "9119ca5e732c182ce6448a5d8748bfa8f91e1165e4edf6ceb926b01f9ad5d9dd"),
}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("architecture", choices=RUNTIMES)
    parser.add_argument("destination", type=Path)
    parser.add_argument("--archive-cache", type=Path, help="Optional reusable ZIP path; always verify vendor SHA-256")
    args = parser.parse_args()
    version, vendor_arch, expected = RUNTIMES[args.architecture]
    filename = f"bellsoft-jre{version}-windows-{vendor_arch}.zip"
    url = f"https://github.com/bell-sw/Liberica/releases/download/{quote(version, safe='')}/{quote(filename, safe='')}"
    dest = args.destination
    if dest.exists():
        raise RuntimeError(f"Destination already exists: {dest}")
    with tempfile.TemporaryDirectory() as folder:
        root = Path(folder)
        archive = args.archive_cache or root / "jre.zip"
        if not archive.is_file():
            archive.parent.mkdir(parents=True, exist_ok=True)
            download = root / "download.zip"
            with urlopen(url, timeout=120) as response, download.open("wb") as out:
                shutil.copyfileobj(response, out)
            with download.open("rb") as source:
                if hashlib.file_digest(source, "sha256").hexdigest() != expected:
                    raise RuntimeError("BellSoft JRE checksum mismatch")
            shutil.copyfile(download, archive)
        with archive.open("rb") as source:
            actual = hashlib.file_digest(source, "sha256").hexdigest()
        if actual != expected:
            raise RuntimeError("BellSoft JRE checksum mismatch")
        unpacked = root / "unpacked"
        with zipfile.ZipFile(archive) as z:
            z.extractall(unpacked)
        candidates = [p.parent.parent for p in unpacked.rglob("java.exe") if p.parent.name == "bin"]
        if len(candidates) != 1:
            raise RuntimeError("Unexpected JRE archive layout")
        java_home = candidates[0]
        if not (java_home / "lib/modules").is_file():
            raise RuntimeError("Missing runtime modules")
        shutil.copytree(java_home, dest)
    print(f"Verified and staged Liberica JRE {version} Windows {args.architecture}; SHA-256: {actual}")


if __name__ == "__main__":
    main()
