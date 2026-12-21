"""Public-data-only checks for the post-signing verifier."""
import base64
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import verify_release as release


class ReleaseVerificationTests(unittest.TestCase):
    def test_exact_checksum_set(self):
        row = "a" * 64 + "  a.apk\n"
        self.assertEqual(release.checksums(row, ["a.apk"]), {"a.apk": "a" * 64})
        for altered in ("", row * 2, row + "bad", row.replace("a.apk", "../a.apk")):
            with self.subTest(altered=altered), self.assertRaises(ValueError):
                release.checksums(altered, ["a.apk"])

    def test_duplicate_json_keys(self):
        with self.assertRaises(ValueError):
            release.decode('{"version":"1","version":"2"}')

    def test_standalone_signature_must_match(self):
        envelope = {"manifest": "e30=", "signature": "QQ=="}
        package = dict(envelope, signature="Qg==", desktop="", apk="")
        with self.assertRaisesRegex(ValueError, "envelopes differ"):
            release.verify_envelope(package, envelope, b"")

    def test_mismatched_plugin(self):
        with tempfile.TemporaryDirectory() as work:
            path = Path(work) / "sample.zip"
            with zipfile.ZipFile(path, "w") as archive:
                archive.writestr("manifest.json", b"new")
            with self.assertRaisesRegex(ValueError, "differs from ZIP"):
                release.verify_plugin(path, {"manifest.json": base64.b64encode(b"old").decode()})
            with self.assertRaisesRegex(ValueError, "file list differs"):
                release.verify_plugin(path, {})

    def test_zip_metadata_must_match(self):
        with tempfile.TemporaryDirectory() as work:
            version = release.decode((release.PLUGIN / "manifest.json").read_bytes())["version"]
            path = Path(work) / f"WingShelf-Connect-v{version}.eagleplugin"
            path.write_bytes(b"altered packaging")
            with self.assertRaisesRegex(ValueError, "deterministic checkout build"):
                release.reproduce_plugin(path)

    def test_untrusted_certificate(self):
        with patch.object(release, "run", side_effect=[b"Number of signers: 1\n", b"public"]):
            with self.assertRaisesRegex(ValueError, "APK signer"):
                release.verify_apk(Path("test.apk"), Path("tools"), b"public", {})

    def test_multiple_signers(self):
        signing = (f"Number of signers: 2\nSigner #1 certificate SHA-256 digest: {release.CERTIFICATE}\n"
                   f"Signer #1 public key SHA-256 digest: {release.digest(b'public')}\n")
        with patch.object(release, "run", side_effect=[signing.encode(), b"public"]):
            with self.assertRaisesRegex(ValueError, "APK signer"):
                release.verify_apk(Path("test.apk"), Path("tools"), b"public", {})


if __name__ == "__main__":
    unittest.main()
