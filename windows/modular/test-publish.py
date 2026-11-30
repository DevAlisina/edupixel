"""Exercise signed publication and interruption recovery without contacting GitHub."""
from pathlib import Path
import os
from importlib.util import spec_from_file_location, module_from_spec
import re
import shutil
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import zipfile

from package import build, digest
import publish


class PublicationTest(unittest.TestCase):
    def test_beta_lifecycle(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            key = root / "key.pem"
            subprocess.run(["openssl", "genpkey", "-algorithm", "ED25519", "-out", str(key)], check=True)
            payload = root / "payload"
            for name in ("EduPixelLauncher.exe", "edupixel.jar", "public/login.html",
                         "desktop/EduPixelDesktop.exe", "desktop/libcef.dll", "runtime/bin/java.exe", "updater.jar"):
                path = payload / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(name)
            published = root / "published"
            published.mkdir()
            releases = {}
            fail_channel = None
            preexisting_tags = {}
            writes = []

            def fake_gh(group, command, tag, *args):
                nonlocal fail_channel
                self.assertEqual(group, "release")
                if command == "download":
                    shutil.copy2(published / tag / publish.METADATA, Path(args[args.index("--dir") + 1]))
                elif command in ("create", "upload"):
                    target = published / tag
                    if command == "create":
                        self.assertNotIn(tag, releases, "Attempt to recreate a versioned release")
                    if tag in (publish.CHANNEL, publish.CHANNEL_V3) and fail_channel:
                        failure = fail_channel
                        fail_channel = None
                        if failure == "after-delete":
                            (target / publish.METADATA).unlink()
                        raise RuntimeError("Interrupted channel publication")
                    target.mkdir(exist_ok=True)
                    for arg in args:
                        path = Path(arg)
                        if path.is_file():
                            shutil.copy2(path, target / path.name)
                    if command == "create":
                        releases[tag] = args[args.index("--target") + 1]
                    writes.append((command, tag))
                else:
                    self.fail(f"Unexpected command: {command}")

            def release_info(tag):
                if tag not in releases:
                    return None
                return {
                    "tag_name": tag, "draft": False, "prerelease": True,
                    "assets": [{"name": path.name, "state": "uploaded",
                                "size": path.stat().st_size, "digest": "sha256:" + digest(path)}
                               for path in (published / tag).iterdir()],
                }

            def tag_target(tag, missing_ok=False):
                commit = releases.get(tag, preexisting_tags.get(tag))
                if commit is None and missing_ok:
                    return None
                return {"type": "commit", "sha": commit}

            def latest_beta_number():
                numbers = [int(match.group(1)) for tag in releases
                           if (match := re.fullmatch(r"desktop-v0\.1\.([0-9]+)-beta", tag))]
                return max(numbers, default=0)

            def artifacts(number, protocol=2):
                directory = root / f"artifacts-{number}"
                for arch in publish.ARCHES:
                    out = root / f"build-{number}-{arch}"
                    build(payload, out, arch, number * 2, key, payload / "EduPixelLauncher.exe", protocol=protocol)
                    module_dir = directory / f"edupixel-update-modules-{arch}"
                    shutil.copytree(out / "assets", module_dir)
                    shutil.copy2(out / "distribution/trust.der", module_dir)
                    for kind, file in (("setup-tested", f"EduPixel-Setup-{arch}.exe"),
                                       ("offline-update", f"EduPixel-Update-{arch}.epupdate")):
                        path = directory / f"edupixel-{kind}-{arch}" / file
                        path.parent.mkdir(parents=True)
                        path.write_text(file)
                return directory

            def snapshot(tag):
                return {path.name: digest(path) for path in (published / tag).iterdir()}

            with patch.object(publish, "gh", side_effect=fake_gh), patch.object(
                    publish, "release_info", side_effect=release_info), patch.object(
                    publish, "tag_target", side_effect=tag_target), patch.object(
                    publish, "latest_beta_number", side_effect=latest_beta_number):
                # The first version can finish if initial channel creation was interrupted.
                first = artifacts(1)
                fail_channel = "before-upload"
                with self.assertRaisesRegex(RuntimeError, "Interrupted channel publication"):
                    publish.publish(first, 1, "a" * 40)
                first_assets = snapshot("desktop-v0.1.1-beta")
                self.assertNotIn(publish.CHANNEL, releases)
                for path in first.rglob("*"):
                    if path.is_file():
                        os.utime(path, (1700000000, 1700000000))
                publish.publish(first, 1, "a" * 40)
                self.assertEqual(snapshot("desktop-v0.1.1-beta"), first_assets)
                channel = published / publish.CHANNEL / publish.METADATA

                # Failure with the previous channel still present: resume the same tag.
                (payload / "public/login.html").write_text("changed")
                second = artifacts(2)
                before = channel.read_bytes()
                fail_channel = "before-upload"
                with self.assertRaisesRegex(RuntimeError, "Interrupted channel publication"):
                    publish.publish(second, 2, "b" * 40)
                self.assertEqual(channel.read_bytes(), before)
                second_assets = snapshot("desktop-v0.1.2-beta")
                with self.assertRaisesRegex(ValueError, "different commit"):
                    publish.publish(second, 2, "c" * 40)
                target = published / "desktop-v0.1.2-beta"
                setup = target / "EduPixel-Setup-x64.exe"
                original = setup.read_bytes()
                setup.write_bytes(b"mismatch")
                with self.assertRaisesRegex(ValueError, "different bytes"):
                    publish.publish(second, 2, "b" * 40)
                self.assertEqual(channel.read_bytes(), before)
                setup.write_bytes(original)
                publish.publish(second, 2, "b" * 40)
                self.assertEqual(snapshot("desktop-v0.1.2-beta"), second_assets)
                for arch in publish.ARCHES:
                    patch_file = target / f"EduPixel-Patch-0.1.1-to-0.1.2-{arch}.epupdate"
                    with zipfile.ZipFile(patch_file) as z:
                        self.assertEqual(len(z.namelist()), 3)

                # The previous channel asset was deleted before the new upload failed.
                (payload / "public/login.html").write_text("changed again")
                third = artifacts(3)
                fail_channel = "after-delete"
                with self.assertRaisesRegex(RuntimeError, "Interrupted channel publication"):
                    publish.publish(third, 3, "c" * 40)
                third_assets = snapshot("desktop-v0.1.3-beta")
                self.assertFalse(channel.exists())
                with self.assertRaisesRegex(ValueError, "newest beta"):
                    publish.publish(second, 2, "b" * 40)
                publish.publish(third, 3, "c" * 40)
                self.assertEqual(snapshot("desktop-v0.1.3-beta"), third_assets)
                self.assertEqual(channel.read_bytes(),
                                 (published / "desktop-v0.1.3-beta" / publish.METADATA).read_bytes())

                # Monotonic no-op when an old run or a completed run is retried.
                before = channel.read_bytes()
                before_writes = list(writes)
                publish.publish(first, 1, "a" * 40)
                publish.publish(third, 3, "c" * 40)
                self.assertEqual(channel.read_bytes(), before)
                self.assertEqual(writes, before_writes)
                fourth = artifacts(4)
                preexisting_tags["desktop-v0.1.4-beta"] = "e" * 40
                with self.assertRaisesRegex(ValueError, "different commit"):
                    publish.publish(fourth, 4, "d" * 40)
                self.assertEqual(channel.read_bytes(), before)
                self.assertNotIn("desktop-v0.1.4-beta", releases)
                manifest = fourth / "edupixel-update-modules-x64/manifest-x64.txt"
                manifest.write_bytes(manifest.read_bytes() + b"tampered")
                with self.assertRaises(subprocess.CalledProcessError):
                    publish.publish(fourth, 4, "d" * 40)
                self.assertEqual(channel.read_bytes(), before)
                self.assertNotIn("desktop-v0.1.4-beta", releases)
                self.assertEqual([tag for command, tag in writes if command == "create"
                                  and tag != publish.CHANNEL],
                                 [f"desktop-v0.1.{n}-beta" for n in (1, 2, 3)])

                # Protocol 3 must start from the tested bridge and never alter its channel.
                (payload / "lib").mkdir()
                (payload / "lib/sqlite.jar").write_bytes(b"dependency")
                (payload / "edupixel.jar").write_bytes(b"thin backend")
                modern = artifacts(5, 3)
                before = channel.read_bytes()
                with self.assertRaisesRegex(ValueError, "migration bridge"):
                    publish.publish(modern, 5, "f" * 40, 3)
                with patch.object(publish, "BRIDGE_COMMIT", "c" * 40):
                    fail_channel = "before-upload"
                    with self.assertRaisesRegex(RuntimeError, "Interrupted channel publication"):
                        publish.publish(modern, 5, "f" * 40, 3)
                    modern_assets = snapshot("desktop-v0.1.5-beta")
                    publish.publish(modern, 5, "f" * 40, 3)
                    self.assertEqual(modern_assets, snapshot("desktop-v0.1.5-beta"))
                    self.assertEqual(channel.read_bytes(), before)
                    modern_channel = published / publish.CHANNEL_V3 / publish.METADATA
                    with zipfile.ZipFile(modern_channel) as z:
                        self.assertTrue(z.read("manifest-x64.txt").startswith(b"EDUPIXEL-MODULAR-3"))
                    for arch in publish.ARCHES:
                        with zipfile.ZipFile(published / "desktop-v0.1.5-beta" /
                                             f"EduPixel-Patch-0.1.3-to-0.1.5-{arch}.epupdate") as z:
                            self.assertEqual(len(z.namelist()), 4)
                    (payload / "public/login.html").write_text("v3 next")
                    publish.publish(artifacts(6, 3), 6, "a" * 40, 3)
                    self.assertEqual(channel.read_bytes(), before)
                    with self.assertRaisesRegex(ValueError, "frozen"):
                        publish.publish(first, 1, "a" * 40)
                # Pages must serve both signed feeds from a single archive pool.
                spec = spec_from_file_location("prepare_pages", Path(__file__).with_name("prepare-pages.py"))
                pages = module_from_spec(spec)
                spec.loader.exec_module(pages)
                site = root / "site"
                site.mkdir()
                downloads = []
                def download(tag, names, destination):
                    for name in names:
                        shutil.copy2(published / tag / name, destination / name)
                        downloads.append(name)
                with patch.object(pages, "download", side_effect=download), patch.object(
                        pages, "release_info", side_effect=release_info):
                    pages.prepare(site)
                self.assertTrue((site / "feed/manifest-x64.txt").read_bytes().startswith(b"EDUPIXEL-MODULAR-2"))
                self.assertTrue((site / "feed/v3/manifest-x64.txt").read_bytes().startswith(b"EDUPIXEL-MODULAR-3"))
                archives = [name for name in downloads if name.endswith(".zip")]
                self.assertEqual(len(archives), len(set(archives)))
                self.assertEqual(len(archives), len(list((site / "feed").glob("*.zip"))))
                print("Verified frozen legacy channel and independent protocol 3 publication")
                print("Verified publication resume, lost channel recovery, immutable assets, commit identity and monotonicity")


if __name__ == "__main__":
    unittest.main()
