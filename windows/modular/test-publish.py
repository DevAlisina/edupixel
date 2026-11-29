"""Exercise signed publication and incremental bundles without contacting GitHub."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import zipfile

from package import build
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
            releases = set()

            def fake_gh(group, command, tag, *args):
                self.assertEqual(group, "release")
                if command == "download":
                    shutil.copy2(published / tag / publish.METADATA, Path(args[args.index("--dir") + 1]))
                elif command in ("create", "upload"):
                    target = published / tag
                    target.mkdir(exist_ok=True)
                    for arg in args:
                        path = Path(arg)
                        if path.is_file():
                            shutil.copy2(path, target / path.name)
                    releases.add(tag)
                else:
                    self.fail(f"Unexpected command: {command}")

            def artifacts(number):
                directory = root / f"artifacts-{number}"
                for arch in publish.ARCHES:
                    out = root / f"build-{number}-{arch}"
                    build(payload, out, arch, number * 2, key, payload / "EduPixelLauncher.exe")
                    module_dir = directory / f"edupixel-update-modules-{arch}"
                    shutil.copytree(out / "assets", module_dir)
                    shutil.copy2(out / "distribution/trust.der", module_dir)
                    for kind, file in (("setup-tested", f"EduPixel-Setup-{arch}.exe"),
                                       ("offline-update", f"EduPixel-Update-{arch}.epupdate")):
                        path = directory / f"edupixel-{kind}-{arch}" / file
                        path.parent.mkdir(parents=True)
                        path.write_text(file)
                return directory

            with patch.object(publish, "gh", side_effect=fake_gh), patch.object(
                    publish, "release_exists", side_effect=lambda tag: tag in releases):
                first = artifacts(1)
                publish.publish(first, 1, "a" * 40)
                self.assertIn("desktop-v0.1.1-beta", releases)
                (payload / "public/login.html").write_text("changed")
                second = artifacts(2)
                publish.publish(second, 2, "b" * 40)
                target = published / "desktop-v0.1.2-beta"
                for arch in publish.ARCHES:
                    patch_file = target / f"EduPixel-Patch-0.1.1-to-0.1.2-{arch}.epupdate"
                    with zipfile.ZipFile(patch_file) as z:
                        self.assertEqual(len(z.namelist()), 3)
                channel = published / publish.CHANNEL / publish.METADATA
                before = channel.read_bytes()
                publish.publish(first, 1, "a" * 40)
                self.assertEqual(channel.read_bytes(), before)
                third = artifacts(3)
                manifest = third / "edupixel-update-modules-x64/manifest-x64.txt"
                manifest.write_bytes(manifest.read_bytes() + b"tampered")
                with self.assertRaises(subprocess.CalledProcessError):
                    publish.publish(third, 3, "c" * 40)
                self.assertEqual(channel.read_bytes(), before)
                self.assertNotIn("desktop-v0.1.3-beta", releases)


if __name__ == "__main__":
    unittest.main()
