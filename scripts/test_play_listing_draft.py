"""P2 source-only bilingual PDF Unifier Store copy: fail-closed checks."""
import json
from pathlib import Path
import re
import xml.etree.ElementTree as ET
from tempfile import TemporaryDirectory
from unittest.mock import patch
from zipfile import ZipFile
from verify_unsigned_qa_bundle import verify
import unittest

ROOT = Path(__file__).resolve().parents[1]

class PdfUnifierPlayListingTests(unittest.TestCase):
    def test_manifest_stays_unverified(self):
        data = json.loads((ROOT / "release-kit/manifest.json").read_text(encoding="utf-8"))
        self.assertEqual(data["documents"]["store_listing"], "release-kit/PLAY_LISTING_DRAFT.md")
        self.assertEqual(data["app"]["application_id"], "com.aistudio.pdfunifier.bkmwzq")
        self.assertIsNone(data["links"]["privacy_policy"])
        self.assertIsNone(data["links"]["support"])
        for gate, payload in data["gates"].items():
            if gate in ("account_deletion", "billing_verification", "fgs_declaration"):
                self.assertEqual(payload["status"], "NOT_APPLICABLE")
            else:
                self.assertEqual(payload["status"], "NOT_VERIFIED", gate)
            self.assertEqual(payload["evidence"], [], gate)

    def test_localized_copy_and_privacy_boundaries(self):
        text = (ROOT / "release-kit/PLAY_LISTING_DRAFT.md").read_text(encoding="utf-8")
        for language, title, short in (("Italiano", "Titolo", "Descrizione breve"), ("English", "Title", "Short description")):
            section = text.split("## " + language + "\n", 1)[1].split("\n## ", 1)[0]
            a = re.search(r"^- " + title + r": (.+)$", section, re.MULTILINE)
            b = re.search(r"^- " + short + r": (.+)$", section, re.MULTILINE)
            self.assertIsNotNone(a)
            self.assertIsNotNone(b)
            self.assertLessEqual(len(a.group(1)), 30)
            self.assertLessEqual(len(b.group(1)), 80)
        for token in ("SOURCE_ONLY_STORE_LISTING_DRAFT", "Firebase AI", "Google Mobile Ads", "NOT_VERIFIED", "NOT APPROVED"):
            self.assertIn(token, text)
        self.assertNotIn("100% offline", text)


    def test_in_app_disclosure_covers_all_locales_without_offline_promise(self):
        resources = ROOT / "app/src/main/res"
        locales = {
            "values", "values-ar", "values-de", "values-es", "values-fr",
            "values-hi", "values-it", "values-ja", "values-pt", "values-ru",
            "values-zh",
        }
        disclosures = {}
        for file in resources.glob("values*/strings.xml"):
            node = ET.parse(file).find("./string[@name='info_message']")
            if node is not None:
                disclosures[file.parent.name] = node.text or ""
        self.assertEqual(set(disclosures), locales)
        for locale, disclosure in disclosures.items():
            with self.subTest(locale=locale):
                self.assertIn("Google Mobile Ads", disclosure)
                self.assertIn("Android", disclosure)
                self.assertIn("PDFBox-Android", disclosure)
                self.assertNotIn("100%", disclosure)

class UnsignedQaBundleChecks(unittest.TestCase):
    def make_inputs(self, root, extra=None, target="36", mapping="r8 test evidence"):
        bundle = root / "fixture.aab"
        with ZipFile(bundle, "w") as archive:
            for name in ("base/manifest/AndroidManifest.xml", "BundleConfig.pb", "base/dex/classes.dex"):
                archive.writestr(name, "synthetic fixture")
            if extra:
                archive.writestr(extra, "test marker")
        manifest = root / "merged_manifests/release/task/AndroidManifest.xml"
        manifest.parent.mkdir(parents=True, exist_ok=True)
        manifest.write_text(
            '<manifest xmlns:android="http://schemas.android.com/apk/res/android" '
            'package="com.aistudio.pdfunifier.bkmwzq"><uses-sdk android:targetSdkVersion="' + target + '"/></manifest>',
            encoding="utf-8",
        )
        output = root / "mapping.txt"
        output.write_text(mapping, encoding="utf-8")
        return bundle, root, output

    def test_receipt_is_never_play_ready(self):
        with TemporaryDirectory() as td, patch("verify_unsigned_qa_bundle.subprocess.check_output", return_value="source\n"):
            result = verify(*self.make_inputs(Path(td)))
        self.assertEqual(result["authority"], "UNSIGNED_QA_NOT_FOR_PLAY")
        self.assertFalse(result["production_ready"])

    def test_refuses_signed_bad_sdk_and_missing_r8(self):
        for args in ({"extra": "META-INF/upload.rsa"}, {"target": "35"}, {"mapping": ""}):
            with self.subTest(**args), TemporaryDirectory() as td:
                with self.assertRaises(ValueError):
                    verify(*self.make_inputs(Path(td), **args))


if __name__ == "__main__":
    unittest.main()
