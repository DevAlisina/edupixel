"""Mirror the current signed desktop beta assets into one static Pages deployment."""
import argparse
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

from publish import ARCHES, METADATA, signed_inventory
from package import digest

LIMIT = 1_000_000_000  # GitHub Pages published-site size limit.


def download(tag, names, destination):
    args = ["gh", "release", "download", tag, "--dir", str(destination)]
    for name in names:
        args.extend(["--pattern", name])
    subprocess.run(args, check=True)


def prepare(site):
    feed = site / "feed"
    feed.mkdir()
    with tempfile.TemporaryDirectory() as temp:
        work = Path(temp)
        download("desktop-experimental", [METADATA], work)
        with zipfile.ZipFile(work / METADATA) as channel:
            expected = {f"manifest-{arch}.{ext}" for arch in ARCHES for ext in ("txt", "sig")}
            if len(channel.namelist()) != len(expected) or set(channel.namelist()) != expected:
                raise ValueError("Invalid channel metadata")
            for name in expected:
                if channel.getinfo(name).file_size > 4 * 1024 * 1024:
                    raise ValueError("Oversized channel entry")
                (feed / name).write_bytes(channel.read(name))
        sequences = {int((feed / f"manifest-{arch}.txt").read_text().splitlines()[2]) for arch in ARCHES}
        if len(sequences) != 1:
            raise ValueError("Inconsistent channel sequence")
        sequence = sequences.pop()
        if sequence <= 0 or sequence % 2:
            raise ValueError("Invalid channel sequence")
        tag = f"desktop-v0.1.{sequence // 2}-beta"
        download(tag, ["trust.der"], feed)
        archives = {}
        for arch in ARCHES:
            _, modules = signed_inventory(feed / f"manifest-{arch}.txt",
                                          feed / f"manifest-{arch}.sig", feed / "trust.der", arch)
            for sha, size in modules.values():
                name = sha + ".zip"
                if name in archives and archives[name] != size:
                    raise ValueError("Conflicting module sizes")
                archives[name] = size
        size = sum(p.stat().st_size for p in site.rglob("*") if p.is_file())
        if size + sum(archives.values()) > LIMIT:
            raise ValueError("Release exceeds GitHub Pages size limit")
        download(tag, sorted(archives), feed)
        for name, size in archives.items():
            file = feed / name
            if file.stat().st_size != size or digest(file) != file.stem:
                raise ValueError(f"Invalid release module: {name}")
        shutil.copy2(work / METADATA, feed / METADATA)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("site", type=Path)
    prepare(parser.parse_args().site)
