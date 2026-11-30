"""Publish tested beta binaries and a coherent architecture-specific update feed."""
import argparse
import json
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import zipfile

from package import manifest_modules, digest

ARCHES = ("x86", "x64")
CHANNEL = "desktop-experimental"
CHANNEL_V3 = "desktop-experimental-v3"
BRIDGE_COMMIT = "cf7e0f6a23aac18a26114c1d3a763185b48a1ddc"
METADATA = "channel.epmeta"
API = "repos/{owner}/{repo}"


def gh(*args):
    subprocess.run(["gh", *args], check=True)


def api(*args, missing_ok=False):
    result = subprocess.run(["gh", "api", *args], capture_output=True, text=True)
    if result.returncode == 0:
        return json.loads(result.stdout)
    if missing_ok and "HTTP 404" in result.stderr:
        return None
    raise RuntimeError(result.stderr.strip())


def release_info(tag):
    return api(f"{API}/releases/tags/{tag}", missing_ok=True)


def tag_target(tag, missing_ok=False):
    reference = api(f"{API}/git/ref/tags/{tag}", missing_ok=missing_ok)
    return reference["object"] if reference is not None else None


def latest_beta_number():
    pages = api(f"{API}/releases?per_page=100", "--paginate", "--slurp")
    numbers = []
    for release in (item for page in pages for item in page):
        match = re.fullmatch(r"desktop-v0\.1\.([1-9][0-9]*)-beta", release["tag_name"])
        if match and not release["draft"] and release["prerelease"]:
            numbers.append(int(match.group(1)))
    return max(numbers, default=0)


def signed_inventory(manifest, signature, trust, arch, protocol=None):
    subprocess.run(["openssl", "pkeyutl", "-verify", "-pubin", "-keyform", "DER",
                    "-inkey", str(trust), "-rawin", "-in", str(manifest),
                    "-sigfile", str(signature)], check=True)
    lines = manifest.read_text(encoding="utf-8").splitlines()
    modules, _ = manifest_modules(lines, arch, protocol)
    sequence = int(lines[2])
    if sequence <= 0 or sequence % 2:
        raise ValueError("Invalid beta sequence")
    return sequence, modules


def zip_asset(bundle, path, name):
    entry = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
    entry.create_system = 3
    entry.external_attr = 0o100644 << 16
    with path.open("rb") as source, bundle.open(entry, "w") as target:
        shutil.copyfileobj(source, target)


def make_patch(output, manifest, signature, modules, previous, assets):
    with zipfile.ZipFile(output, "w") as bundle:
        zip_asset(bundle, manifest, "manifest.txt")
        zip_asset(bundle, signature, "manifest.sig")
        for name, (sha, _) in modules.items():
            if previous.get(name, ("", 0))[0] != sha:
                archive = assets / (sha + ".zip")
                zip_asset(bundle, archive, archive.name)


def read_metadata(tag, trust, work, protocol=None):
    directory = work / "previous"
    directory.mkdir()
    gh("release", "download", tag, "--pattern", METADATA, "--dir", str(directory))
    previous = {}
    with zipfile.ZipFile(directory / METADATA) as bundle:
        names = {f"manifest-{arch}.{ext}" for arch in ARCHES for ext in ("txt", "sig")}
        if len(bundle.namelist()) != len(names) or set(bundle.namelist()) != names:
            raise ValueError("Invalid published channel inventory")
        for arch in ARCHES:
            manifest = directory / f"old-{arch}.txt"
            signature = directory / f"old-{arch}.sig"
            manifest.write_bytes(bundle.read(f"manifest-{arch}.txt"))
            signature.write_bytes(bundle.read(f"manifest-{arch}.sig"))
            previous[arch] = signed_inventory(manifest, signature, trust, arch, protocol)
    if previous["x86"][0] != previous["x64"][0]:
        raise ValueError("Inconsistent previous channel")
    return previous


def uploaded_metadata(release):
    return release is not None and any(
        asset["name"] == METADATA and asset["state"] == "uploaded"
        for asset in release["assets"])


def patch_base(release, number):
    matches = {}
    for asset in release["assets"]:
        name = asset["name"]
        if name.startswith("EduPixel-Patch-"):
            match = re.fullmatch(rf"EduPixel-Patch-0\.1\.([1-9][0-9]*)-to-0\.1\.{number}-(x86|x64)\.epupdate", name)
            if not match or match.group(2) in matches:
                raise ValueError("Invalid existing incremental patch inventory")
            matches[match.group(2)] = int(match.group(1))
    if not matches:
        return 0
    if set(matches) != set(ARCHES) or len(set(matches.values())) != 1:
        raise ValueError("Inconsistent existing incremental patch base")
    base = matches["x64"]
    if base >= number:
        raise ValueError("Invalid existing incremental patch base")
    return base


def verify_release(tag, release, commit, assets):
    if release is None or release["draft"] or not release["prerelease"]:
        raise ValueError(f"Release {tag} is not a published beta")
    target = tag_target(tag)
    if release["tag_name"] != tag or target["type"] != "commit" or target["sha"] != commit:
        raise ValueError(f"Release {tag} points to a different commit")
    actual = {asset["name"]: asset for asset in release["assets"]}
    if len(actual) != len(release["assets"]) or set(actual) != set(assets):
        raise ValueError(f"Release {tag} has a different asset inventory")
    for name, path in assets.items():
        asset = actual[name]
        if (asset["state"] != "uploaded" or asset["size"] != path.stat().st_size
                or asset.get("digest") != "sha256:" + digest(path)):
            raise ValueError(f"Release {tag} has different bytes: {name}")


def publish(root, number, commit, protocol=2, build_mode="full"):
    if build_mode not in ("fast", "full"):
        raise ValueError("Invalid build mode")
    channel_name = CHANNEL_V3 if protocol == 3 else CHANNEL
    if number <= 0 or not re.fullmatch(r"[0-9a-f]{40}", commit):
        raise ValueError("Invalid release identity")
    version = f"0.1.{number}-beta"
    tag = f"desktop-v{version}"
    with tempfile.TemporaryDirectory() as temporary:
        work = Path(temporary)
        trust = root / "edupixel-update-modules-x64" / "trust.der"
        assets = {}
        channel = work / METADATA
        channel_release = release_info(channel_name)
        if protocol == 3:
            legacy_work = work / "legacy"
            legacy_work.mkdir()
            legacy = read_metadata(CHANNEL, trust, legacy_work, 2)
            bridge_number = legacy["x64"][0] // 2
            bridge = tag_target(f"desktop-v0.1.{bridge_number}-beta")
            if bridge["type"] != "commit" or bridge["sha"] != BRIDGE_COMMIT:
                raise ValueError("Legacy channel is not pinned to the tested migration bridge")
            if number <= bridge_number:
                raise ValueError("Protocol 3 must follow the migration bridge")
        elif release_info(CHANNEL_V3) is not None:
            raise ValueError("Legacy channel is frozen")
        existing = release_info(tag)
        previous = {}
        if uploaded_metadata(channel_release):
            previous = read_metadata(channel_name, trust, work, protocol)
            if previous["x64"][0] >= number * 2:
                print("Channel already contains this or a newer beta.")
                return
        else:
            # The mutable channel asset may be missing after an interrupted replacement.
            latest = latest_beta_number()
            if latest > number:
                raise ValueError("Channel metadata missing; resume publication of the newest beta")
            base = patch_base(existing, number) if existing else latest
            if protocol == 3 and base < bridge_number:
                raise ValueError("Missing migration bridge patch base")
            if base:
                previous = read_metadata(f"desktop-v0.1.{base}-beta", trust, work)
                if previous["x64"][0] != base * 2:
                    raise ValueError("Published patch base does not match its tag")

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
                sequence, modules = signed_inventory(manifest, signature, trust, arch, protocol)
                if sequence != number * 2:
                    raise ValueError("Unexpected release sequence")
                for sha, size in modules.values():
                    path = directory / (sha + ".zip")
                    if path.stat().st_size != size or digest(path) != sha:
                        raise ValueError(f"Invalid release module: {sha}")
                    add(path)
                zip_asset(metadata, manifest, manifest.name)
                zip_asset(metadata, signature, signature.name)
                add(manifest)
                add(signature)
                if build_mode == "full":
                    add(root / f"edupixel-setup-tested-{arch}" / f"EduPixel-Setup-{arch}.exe")
                add(root / f"edupixel-offline-update-{arch}" / f"EduPixel-Update-{arch}.epupdate")
                if arch in previous:
                    old_sequence, old_modules = previous[arch]
                    patch = work / f"EduPixel-Patch-0.1.{old_sequence // 2}-to-0.1.{number}-{arch}.epupdate"
                    make_patch(patch, manifest, signature, modules, old_modules, directory)
                    add(patch)
        add(trust)
        add(channel)
        if existing is None:
            target = tag_target(tag, missing_ok=True)
            if target is not None and (target["type"] != "commit" or target["sha"] != commit):
                raise ValueError(f"Tag {tag} points to a different commit")
            gh("release", "create", tag, "--target", commit, "--prerelease", "--latest=false",
               "--title", f"EduPixel Windows {version}",
               "--notes", ("Experimental Windows beta. Installers and full offline updates are available for x86 and x64. " if build_mode == "full" else
                "Fast development beta without installers or full runtime validation. Full offline updates are available for x86 and x64. ") +
               "Incremental patches, when available, target the previous beta. Windows 7 testing remains required.",
               *[str(path) for path in assets.values()])
            existing = release_info(tag)
        else:
            print(f"Resuming existing beta {tag} without replacing versioned assets.")
        verify_release(tag, existing, commit, assets)
        if channel_release is not None:
            gh("release", "upload", channel_name, str(channel), "--clobber")
        else:
            gh("release", "create", channel_name, str(channel), "--target", commit,
               "--prerelease", "--latest=false", "--title", "EduPixel desktop beta update channel",
               "--notes", "Machine-readable update metadata. Download installers from versioned beta releases.")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("artifacts", type=Path)
    parser.add_argument("number", type=int)
    parser.add_argument("commit")
    parser.add_argument("--protocol", type=int, choices=(2, 3), default=2)
    parser.add_argument("--build-mode", choices=("fast", "full"), default="full")
    args = parser.parse_args()
    publish(args.artifacts, args.number, args.commit, args.protocol, args.build_mode)


if __name__ == "__main__":
    main()
