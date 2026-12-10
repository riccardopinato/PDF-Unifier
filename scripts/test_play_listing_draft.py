"""P2 source-only bilingual PDF Unifier Store copy: fail-closed checks."""
import json
from pathlib import Path
import re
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

if __name__ == "__main__":
    unittest.main()
