"""Publish tested beta binaries and a coherent architecture-specific update feed."""
import argparse
from pathlib import Path
import subprocess
import tempfile
import zipfile

from package import MODULES, digest

ARCHES = ("x86", "x64")
CHANNEL = "desktop-experimental"
METADATA = "channel.epmeta"


def gh(*args):
    subprocess.run(["gh", *args], check=True)


def release_exists(tag):
    result = subprocess.run(["gh", "release", "view", tag, "--json", "tagName"],
                            capture_output=True, text=True)
    if result.returncode == 0:
        return True
    if "release not found" in result.stderr.lower():
        return False
    raise RuntimeError(result.stderr.strip())


def signed_inventory(manifest, signature, trust, arch):
    subprocess.run(["openssl", "pkeyutl", "-verify", "-pubin", "-keyform", "DER",
                    "-inkey", str(trust), "-rawin", "-in", str(manifest),
                    "-sigfile", str(signature)], check=True)
    lines = manifest.read_text(encoding="utf-8").splitlines()
    if lines[:2] != ["EDUPIXEL-MODULAR-2", arch]:
        raise ValueError("Unexpected architecture or manifest format")
    sequence = int(lines[2])
    if sequence <= 0 or sequence % 2:
        raise ValueError("Invalid beta sequence")
    modules = {}
    for expected, line in zip(MODULES, lines[3:3 + len(MODULES)], strict=True):
        name, sha, size = line.split()
        if name != expected or len(sha) != 64 or any(c not in "0123456789abcdef" for c in sha):
            raise ValueError("Invalid module inventory")
        modules[name] = (sha, int(size))
    return sequence, modules


def make_patch(output, manifest, signature, modules, previous, assets):
    with zipfile.ZipFile(output, "w") as bundle:
        bundle.write(manifest, "manifest.txt")
        bundle.write(signature, "manifest.sig")
        for name, (sha, _) in modules.items():
            if previous.get(name, ("", 0))[0] != sha:
                archive = assets / (sha + ".zip")
                bundle.write(archive, archive.name)


def publish(root, number, commit):
    version = f"0.1.{number}-beta"
    tag = f"desktop-v{version}"
    with tempfile.TemporaryDirectory() as temporary:
        work = Path(temporary)
        trust = root / "edupixel-update-modules-x64" / "trust.der"
        assets = {}
        channel = work / METADATA
        previous = {}
        if release_exists(CHANNEL):
            gh("release", "download", CHANNEL, "--pattern", METADATA, "--dir", str(work))
            with zipfile.ZipFile(channel) as bundle:
                for arch in ARCHES:
                    manifest = work / f"old-{arch}.txt"
                    signature = work / f"old-{arch}.sig"
                    manifest.write_bytes(bundle.read(f"manifest-{arch}.txt"))
                    signature.write_bytes(bundle.read(f"manifest-{arch}.sig"))
                    previous[arch] = signed_inventory(manifest, signature, trust, arch)
            if previous["x86"][0] != previous["x64"][0]:
                raise ValueError("Inconsistent previous channel")
            if previous["x64"][0] >= number * 2:
                print("Channel already contains this or a newer beta.")
                return

        def add(path):
            if not path.is_file():
                raise FileNotFoundError(path)
            if path.name in assets and digest(path) != digest(assets[path.name]):
                raise ValueError(f"Conflicting release asset: {path.name}")
            assets[path.name] = path

        with zipfile.ZipFile(channel, "w") as metadata:
            for arch in ARCHES:
                directory = root / f"edupixel-update-modules-{arch}"
                if (directory / "trust.der").read_bytes() != trust.read_bytes():
                    raise ValueError("Architecture signing keys differ")
                manifest = directory / f"manifest-{arch}.txt"
                signature = directory / f"manifest-{arch}.sig"
                sequence, modules = signed_inventory(manifest, signature, trust, arch)
                if sequence != number * 2:
                    raise ValueError("Unexpected release sequence")
                for sha, size in modules.values():
                    path = directory / (sha + ".zip")
                    if path.stat().st_size != size or digest(path) != sha:
                        raise ValueError(f"Invalid release module: {sha}")
                    add(path)
                metadata.write(manifest, manifest.name)
                metadata.write(signature, signature.name)
                add(manifest)
                add(signature)
                add(root / f"edupixel-setup-tested-{arch}" / f"EduPixel-Setup-{arch}.exe")
                add(root / f"edupixel-offline-update-{arch}" / f"EduPixel-Update-{arch}.epupdate")
                if arch in previous:
                    old_sequence, old_modules = previous[arch]
                    patch = work / f"EduPixel-Patch-0.1.{old_sequence // 2}-to-0.1.{number}-{arch}.epupdate"
                    make_patch(patch, manifest, signature, modules, old_modules, directory)
                    add(patch)
        add(trust)
        add(channel)
        if release_exists(tag):
            raise RuntimeError(f"Release {tag} already exists; refusing to replace versioned assets")
        gh("release", "create", tag, "--target", commit, "--prerelease", "--latest=false",
           "--title", f"EduPixel Windows {version}",
           "--notes", "Experimental Windows beta. Installers and full offline updates are available for x86 and x64. Incremental patches, when available, target the previous beta. Windows 7 testing remains required.",
           *[str(path) for path in assets.values()])
        if release_exists(CHANNEL):
            gh("release", "upload", CHANNEL, str(channel), "--clobber")
        else:
            gh("release", "create", CHANNEL, str(channel), "--target", commit,
               "--prerelease", "--latest=false", "--title", "EduPixel desktop beta update channel",
               "--notes", "Machine-readable update metadata. Download installers from versioned beta releases.")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("artifacts", type=Path)
    parser.add_argument("number", type=int)
    parser.add_argument("commit")
    args = parser.parse_args()
    publish(args.artifacts, args.number, args.commit)


if __name__ == "__main__":
    main()
