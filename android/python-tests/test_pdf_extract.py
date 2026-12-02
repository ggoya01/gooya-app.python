# -*- coding: utf-8 -*-
"""
آزمایش‌های مستقل ماژول استخراج PDF (بدون اندروید).

اجرا:
    pip install pypdf reportlab arabic-reshaper python-bidi
    cd android/python-tests && python -m unittest -v
"""
import json
import os
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "app", "src", "main", "python"))
FONT = os.path.join(HERE, "..", "app", "src", "main", "res", "font", "vazirmatn_regular.ttf")

import pdf_extract  # noqa: E402

from reportlab.lib.utils import ImageReader  # noqa: E402
from reportlab.pdfbase import pdfmetrics  # noqa: E402
from reportlab.pdfbase.ttfonts import TTFont  # noqa: E402
from reportlab.pdfgen import canvas  # noqa: E402


def make_pdf(path, pages, font="Helvetica", size=14):
    c = canvas.Canvas(path)
    for lines in pages:
        c.setFont(font, size)
        y = 800
        for line in lines:
            c.drawString(60, y, line)
            y -= 24
        c.showPage()
    c.save()


class ExtractTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.out = os.path.join(self.tmp, "out.txt")

    def run_extract(self, pdf, cancel=None, progress=None):
        res = json.loads(pdf_extract.extract_to_file(pdf, self.out, cancel, progress))
        return res

    def read_out(self):
        with open(self.out, encoding="utf-8") as f:
            return f.read()

    # --- حالت‌های موفق -----------------------------------------------------

    def test_pages_in_order_and_real_progress(self):
        pdf = os.path.join(self.tmp, "a.pdf")
        make_pdf(pdf, [["page one alpha"], ["page two beta"], ["page three gamma"], ["page four delta"]])
        seen = []
        res = self.run_extract(pdf, progress=lambda d, t: seen.append((d, t)))
        self.assertEqual(res["status"], "ok")
        self.assertEqual(res["pages"], 4)
        text = self.read_out()
        self.assertLess(text.index("alpha"), text.index("beta"))
        self.assertLess(text.index("beta"), text.index("gamma"))
        self.assertLess(text.index("gamma"), text.index("delta"))
        self.assertEqual(res["words"], len(text.split()))
        # پیشرفت واقعی: 0 تا 4، صعودی، و فقط در پایان به کل می‌رسد
        self.assertEqual(seen, [(0, 4), (1, 4), (2, 4), (3, 4), (4, 4)])

    def test_images_are_ignored(self):
        from PIL import Image
        img = os.path.join(self.tmp, "i.png")
        Image.new("RGB", (40, 40), (200, 10, 10)).save(img)
        pdf = os.path.join(self.tmp, "img.pdf")
        c = canvas.Canvas(pdf)
        c.drawString(60, 800, "only this text")
        c.drawImage(ImageReader(img), 60, 600, 100, 100)
        c.showPage()
        c.save()
        res = self.run_extract(pdf)
        self.assertEqual(res["status"], "ok")
        self.assertEqual(self.read_out().strip(), "only this text")

    def test_persian_pdf_comes_out_in_reading_order(self):
        # PDFهای واقعی فارسی متن را به ترتیب دیداری و با شکل‌های نمایشی حروف ذخیره می‌کنند
        import arabic_reshaper
        from bidi.algorithm import get_display
        pdfmetrics.registerFont(TTFont("Vazir", FONT))
        original = "گویا متن فارسی را می خواند. شماره 123 و ABC هم هست."
        visual = get_display(arabic_reshaper.reshape(original))
        pdf = os.path.join(self.tmp, "fa_visual.pdf")
        make_pdf(pdf, [[visual]], font="Vazir")
        res = self.run_extract(pdf)
        self.assertEqual(res["status"], "ok")
        got = self.read_out()
        self.assertEqual(got.split(), original.split(), "got: %r" % got)

    def test_empty_password_encrypted_pdf_opens(self):
        from pypdf import PdfReader, PdfWriter
        src = os.path.join(self.tmp, "p.pdf")
        make_pdf(src, [["secret but open"]])
        w = PdfWriter(clone_from=PdfReader(src))
        w.encrypt(user_password="", owner_password="owner", algorithm="RC4-128")
        enc = os.path.join(self.tmp, "enc_open.pdf")
        with open(enc, "wb") as f:
            w.write(f)
        res = self.run_extract(enc)
        self.assertEqual(res["status"], "ok")
        self.assertIn("secret but open", self.read_out())

    # --- لغو ---------------------------------------------------------------

    def test_cancel_stops_before_next_page(self):
        pdf = os.path.join(self.tmp, "c.pdf")
        make_pdf(pdf, [["p%d text" % i] for i in range(1, 9)])

        class Flag:
            value = False
            def is_set(self):
                return self.value

        flag = Flag()

        def progress(done, total):
            if done == 3:
                flag.value = True

        res = self.run_extract(pdf, cancel=flag, progress=progress)
        self.assertEqual(res["status"], "cancelled")
        self.assertEqual(res["pages"], 3)

    # --- خطاها -------------------------------------------------------------

    def test_password_protected_pdf(self):
        from pypdf import PdfReader, PdfWriter
        src = os.path.join(self.tmp, "p2.pdf")
        make_pdf(src, [["locked"]])
        w = PdfWriter(clone_from=PdfReader(src))
        w.encrypt(user_password="pw", owner_password="pw", algorithm="RC4-128")
        enc = os.path.join(self.tmp, "enc_locked.pdf")
        with open(enc, "wb") as f:
            w.write(f)
        self.assertEqual(self.run_extract(enc)["status"], "encrypted")

    def test_image_only_pdf_has_no_text(self):
        from PIL import Image
        img = os.path.join(self.tmp, "scan.png")
        Image.new("RGB", (200, 200), (255, 255, 255)).save(img)
        pdf = os.path.join(self.tmp, "scan.pdf")
        c = canvas.Canvas(pdf)
        c.drawImage(ImageReader(img), 50, 50, 400, 400)
        c.showPage()
        c.save()
        self.assertEqual(self.run_extract(pdf)["status"], "no_text")

    def test_corrupt_and_empty_files(self):
        bad = os.path.join(self.tmp, "bad.pdf")
        with open(bad, "wb") as f:
            f.write(os.urandom(2048))
        self.assertEqual(self.run_extract(bad)["status"], "corrupt")
        empty = os.path.join(self.tmp, "empty.pdf")
        open(empty, "wb").close()
        self.assertEqual(self.run_extract(empty)["status"], "corrupt")

    def test_missing_file(self):
        self.assertEqual(self.run_extract(os.path.join(self.tmp, "nope.pdf"))["status"], "error")

    # --- پاک‌سازی متن -------------------------------------------------------

    def test_clean_text(self):
        self.assertEqual(pdf_extract.clean_text("\u200eكتاب\u200f  يك"), "کتاب  یک")
        self.assertEqual(pdf_extract.clean_text("می\u200cخواهم"), "می\u200cخواهم")  # نیم‌فاصله می‌ماند
        self.assertEqual(pdf_extract.clean_text("a\n\n\n\n\nb"), "a\n\nb")


if __name__ == "__main__":
    unittest.main()
