"""Автономные проверки редакционного пакета, без обращения в сеть."""
import json
from unittest import TestCase, main
from unittest.mock import patch
import io
import zipfile

import audit


class AuditTest(TestCase):
    @classmethod
    def setUpClass(cls):
        package = audit.ROOT / "core/guide/src/main/assets/akt-guide.json"
        cls.catalog = json.loads(package.read_text(encoding="utf8"))

    def test_source_index_matches_bundled_guide(self):
        answers = self.catalog["answers"]
        index = audit.render_report(answers, self.catalog["rooms"])
        self.assertEqual(index, (audit.ROOT / "docs/GUIDE_SOURCES.md").read_text(encoding="utf8"))
        for card in answers:
            if card["topicId"] != "app":
                self.assertIn(f'| {card["title"]} | [{card["sourceTitle"]}]({card["url"]}) |', index)

    def test_integrity(self):
        cards = self.catalog["answers"]
        audit.validate_catalog(cards)
        records = {a["id"]: a for a in cards}
        for card in cards:
            self.assertEqual(len(card["steps"]), len(set(card["actionIds"])))
            self.assertNotIn(card["id"], card["related"])
            for key in card["related"]:
                self.assertEqual(card["topicId"], records[key]["topicId"])
            if card["topicId"] == "app":
                self.assertFalse(card["url"])
                continue
            original = audit.REVIEWED[card["documentId"]]
            self.assertLessEqual(card["page"], original["pages"])
            self.assertEqual(original["checksum"], card["checksum"])
            self.assertEqual(original["url"], card["url"])
            self.assertTrue(card["checked"] <= card["expires"])
            for field in ("url", "sourceUrl"):
                self.assertTrue(card[field].startswith("https://arcotel.ru/"))
            if "yearEnd" in card:
                self.assertGreaterEqual(card["yearEnd"], card["checked"])
        for room in self.catalog["rooms"]:
            self.assertIn(room.get("documentId","objects"), audit.REVIEWED)
        self.assertEqual(len({r["number"] for r in self.catalog["rooms"]}), len(self.catalog["rooms"]))

    def test_replaced_or_missing_form(self):
        with patch.object(audit, "REVIEWED", {"form": {
            "url": "https://arcotel.ru/f.pdf", "sourceUrl": "https://arcotel.ru/s",
            "type": "pdf", "checksum": "known"}}), patch.object(audit, "fetch",
            return_value=b"<html><title>page</title></html>"), patch.object(audit, "validate", return_value="known"):
            with self.assertRaisesRegex(ValueError, "пропала ссылка"):
                audit.audit(False)

    def test_no_private_requests_or_login_page(self):
        for link in ("http://arcotel.ru/x", "https://lk.sut.ru/me", "https://arcotel.ru@localhost/login"):
            with self.assertRaises(ValueError):
                audit.fetch(link, False)
        with self.assertRaises(ValueError):
            audit.validate(b"<html><title>form</title><input type=password></html>", "html", {})

    def test_rejected_documents(self):
        for sample in (b"", b"<html>", b"%PDF-1.4"):
            with self.assertRaises(ValueError):
                audit.validate(sample, "pdf", {})
        data = io.BytesIO()
        with zipfile.ZipFile(data, "w") as z:
            z.writestr("word/document.xml", b"<document>other</document>")
        with self.assertRaises(ValueError):
            audit.validate(data.getvalue(), "docx", {})

    def test_duplicates_bad_link(self):
        cards = self.catalog["answers"]
        with self.assertRaises(ValueError):
            audit.validate_catalog(cards+cards[:1])
        with self.assertRaises(ValueError):
            audit.validate_catalog([dict(cards[0], related=["removed"])]+cards[1:])

    def test_variables_are_ignored_only_in_assets(self):
        self.assertEqual(audit.canonical(b'<script src="a.js?12345"></script>', "html"),
                         audit.canonical(b'<script src="a.js?90000"></script>', "html"))
        self.assertNotEqual(audit.canonical(b"10000", "html"), audit.canonical(b"11000", "html"))


if __name__ == "__main__":
    main()
