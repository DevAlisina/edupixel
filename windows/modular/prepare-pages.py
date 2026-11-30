"""Mirror both signed desktop channels, sharing content-addressed archives."""
import argparse
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

from publish import ARCHES, CHANNEL, CHANNEL_V3, METADATA, signed_inventory, release_info
from package import digest

LIMIT = 1_000_000_000


def download(tag, names, destination):
    args = ["gh", "release", "download", tag, "--dir", str(destination)]
    for name in names:
        args.extend(["--pattern", name])
    subprocess.run(args, check=True)


def mirror(site, feed, work, channel_name, protocol):
    target = feed if protocol == 2 else feed / "v3"
    target.mkdir(exist_ok=True)
    download(channel_name, [METADATA], work)
    with zipfile.ZipFile(work / METADATA) as channel:
        expected = {f"manifest-{arch}.{ext}" for arch in ARCHES for ext in ("txt", "sig")}
        if len(channel.namelist()) != len(expected) or set(channel.namelist()) != expected:
            raise ValueError("Invalid channel metadata")
        for name in expected:
            if channel.getinfo(name).file_size > 4 * 1024 * 1024:
                raise ValueError("Oversized channel entry")
            (target / name).write_bytes(channel.read(name))
    sequences = {int((target / f"manifest-{arch}.txt").read_text().splitlines()[2]) for arch in ARCHES}
    if len(sequences) != 1:
        raise ValueError("Inconsistent channel sequence")
    sequence = sequences.pop()
    if sequence <= 0 or sequence % 2:
        raise ValueError("Invalid channel sequence")
    tag = f"desktop-v0.1.{sequence // 2}-beta"
    download(tag, ["trust.der"], work)
    trust = feed / "trust.der"
    if trust.exists():
        if trust.read_bytes() != (work / "trust.der").read_bytes():
            raise ValueError("Channel signing keys differ")
    else:
        shutil.copy2(work / "trust.der", trust)
    archives = {}
    for arch in ARCHES:
        _, modules = signed_inventory(target / f"manifest-{arch}.txt",
                                      target / f"manifest-{arch}.sig", trust, arch, protocol)
        for sha, size in modules.values():
            name = sha + ".zip"
            if name in archives and archives[name] != size:
                raise ValueError("Conflicting module sizes")
            archives[name] = size
    missing = {name: size for name, size in archives.items() if not (feed / name).exists()}
    size = sum(p.stat().st_size for p in site.rglob("*") if p.is_file())
    if size + sum(missing.values()) > LIMIT:
        raise ValueError("Release exceeds GitHub Pages size limit")
    if missing:
        download(tag, sorted(missing), feed)
    for name, size in archives.items():
        file = feed / name
        if file.stat().st_size != size or digest(file) != file.stem:
            raise ValueError(f"Invalid release module: {name}")
    shutil.copy2(work / METADATA, target / METADATA)
    return sequence


def prepare(site):
    feed = site / "feed"
    feed.mkdir()
    with tempfile.TemporaryDirectory() as temp:
        work = Path(temp)
        legacy = work / "legacy"
        legacy.mkdir()
        sequence = mirror(site, feed, legacy, CHANNEL, 2)
        if release_info(CHANNEL_V3) is not None:
            modern = work / "v3"
            modern.mkdir()
            if mirror(site, feed, modern, CHANNEL_V3, 3) <= sequence:
                raise ValueError("Protocol 3 channel does not follow bridge")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("site", type=Path)
    prepare(parser.parse_args().site)
