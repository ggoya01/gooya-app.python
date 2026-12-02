# -*- coding: utf-8 -*-
"""
استخراج متن از فایل PDF برای اپلیکیشن گویا.

این ماژول هیچ وابستگی‌ای به رابط کاربری اندروید ندارد و جدا از برنامه هم قابل آزمایش است:

    python pdf_extract.py input.pdf output.txt

طرز کار:
  * فایل صفحه‌به‌صفحه خوانده می‌شود و متن هر صفحه بلافاصله در یک فایل موقت (out_path) نوشته می‌شود؛
    پس حافظه با بزرگ شدن PDF بزرگ نمی‌شود و متنِ ناقص هرگز به‌جای دیگری نمی‌رود.
  * پس از هر صفحه، پیشرفت واقعی (تعداد صفحه‌های پردازش‌شده) گزارش می‌شود.
  * پیش از هر صفحه، پرچم لغو بررسی می‌شود.
  * خروجی تابع اصلی یک رشتهٔ JSON است تا مرز پایتون/جاوا ساده و بی‌خطر بماند.

وضعیت‌های ممکن (status):
  ok         استخراج کامل شد
  cancelled  کاربر لغو کرد
  encrypted  فایل رمزگذاری‌شده/محافظت‌شده است و باز نشد
  no_text    فایل متن قابل‌استخراج ندارد (مثلاً اسکن‌شده است)
  corrupt    فایل خراب یا ناقص است
  memory     حافظه کافی نبود
  error      خطای دیگر (صفحه‌ای پردازش نشد، کتابخانه خطا داد و ...)
"""

import json
import os
import re
import sys
import traceback
import unicodedata


class _Cancelled(Exception):
    """برای خروج امن از حلقهٔ صفحه‌ها هنگام لغو."""


# ---------------------------------------------------------------------------
# پاک‌سازی ملایم نویسه‌های فارسی/عربی (بدون بازنویسی یا خلاصه‌سازی)
# ---------------------------------------------------------------------------

# نویسه‌های کنترلی جهت‌نما و نویسه‌های نامرئی بی‌فایده. (نیم‌فاصله U+200C حفظ می‌شود چون در فارسی معنا دارد)
_INVISIBLE = dict.fromkeys(
    [0x0000, 0x00AD, 0x200B, 0x200D, 0x200E, 0x200F,
     0x202A, 0x202B, 0x202C, 0x202D, 0x202E,
     0x2066, 0x2067, 0x2068, 0x2069, 0xFEFF],
    None,
)

# حروف عربی → معادل فارسی (برای هماهنگی با واژه‌نامه و تلفظ)
_ARABIC_TO_PERSIAN = {
    0x064A: "\u06CC",  # ي → ی
    0x0649: "\u06CC",  # ى → ی
    0x0643: "\u06A9",  # ك → ک
}

# ---------------------------------------------------------------------------
# ترتیب خواندن راست‌به‌چپ
#
# مشکل: pypdf در حالت عادی وقتی جهت متن وسط یک خط عوض شود (فارسی ↔ عدد/لاتین) بخشی از متن را
# بی‌صدا دور می‌ریزد و ترتیب تکه‌های یک خط را هم درست نمی‌کند.
# راه‌حل: برای صفحه‌هایی که حروف راست‌به‌چپ دارند، خروجی حالت عادی را کنار می‌گذاریم و از
# «تکه‌های متن» (visitor_text) استفاده می‌کنیم؛ این تکه‌ها کامل‌اند (چیزی حذف نمی‌شود)، حروف
# داخل هر تکهٔ راست‌به‌چپ از قبل به ترتیب منطقی‌اند و لیگاتورها (مثل «لا») سالم می‌مانند.
# ما فقط تکه‌های هر خط را بر پایهٔ مختصات افقی به ترتیب خواندن می‌چینیم.
# ---------------------------------------------------------------------------

_RTL_ANY = re.compile("[\u0590-\u08FF\uFB1D-\uFDFF\uFE70-\uFEFF]")
_RTL_LETTER = re.compile("[\u0590-\u05FF\u0600-\u065F\u066E-\u06EF\u06FA-\u08FF\uFB1D-\uFDFF\uFE70-\uFEFF]")
_LATIN_LETTER = re.compile("[A-Za-z\u00C0-\u024F]")
# عددهای فارسی/عربی را pypdf (چون در بازهٔ راست‌به‌چپ‌اند) وارونه می‌کند؛ اینجا درستشان می‌کنیم
_NUMBER_TOKEN = re.compile("[\u0660-\u0669\u06F0-\u06F9](?:[\u0660-\u0669\u06F0-\u06F9/.:,\u066B\u066C\\-]*[\u0660-\u0669\u06F0-\u06F9])?")


def _mult(a, b):
    return [
        a[0] * b[0] + a[1] * b[2], a[0] * b[1] + a[1] * b[3],
        a[2] * b[0] + a[3] * b[2], a[2] * b[1] + a[3] * b[3],
        a[4] * b[0] + a[5] * b[2] + b[4], a[4] * b[1] + a[5] * b[3] + b[5],
    ]


def _fix_numbers(text):
    return _NUMBER_TOKEN.sub(lambda m: m.group(0)[::-1], text)


_WS = " \t\u00A0"


def _clusters(text):
    """رشته را به خوشه‌های «نویسهٔ پایه + نشانه‌های ترکیبی» می‌شکند (برای وارونه‌کردن امن)."""
    out = []
    for ch in text:
        if out and unicodedata.category(ch) == "Mn":
            out[-1] += ch
        else:
            out.append(ch)
    return out


_LATIN_OR_DIGIT = re.compile("[A-Za-z0-9\u00C0-\u024F]")


def _space_between_scripts(parts, nxt):
    """بین حرف فارسی و حرف/عدد لاتین چسبیده، فاصله می‌گذارد (برای خواندن بهتر؛ متنی حذف نمی‌شود)."""
    if not parts or not nxt:
        return
    prev = "".join(parts[-2:])
    prev = "".join(c for c in prev if unicodedata.category(c) != "Mn")
    if not prev:
        return
    a, b = prev[-1], nxt[0]
    if (_RTL_LETTER.match(a) and _LATIN_OR_DIGIT.match(b)) or (_LATIN_OR_DIGIT.match(a) and _RTL_LETTER.match(b)):
        parts.append(" ")


def _join_fragments(frags, rtl):
    """
    frags: فهرست (x, seq, text) از یک خط. تکه‌ها را به ترتیب خواندن می‌چیند.

    نکتهٔ مهم دربارهٔ فاصله‌ها: pypdf فاصله‌ها را همیشه به «انتهای راستِ» تکهٔ قبلی می‌چسباند.
    در تکهٔ راست‌به‌چپ این فاصله اول رشته است، ولی در تکهٔ چپ‌به‌راست آخر رشته؛ پس هنگام چیدن
    در جهت خواندن، فاصله‌ها را به سمت درست برمی‌گردانیم.
    """
    frags = sorted(frags, key=lambda f: (f[0], f[1]))  # دیداری: چپ ← راست
    if rtl:
        frags.reverse()
    parts = []
    for _, _, text in frags:
        text = _fix_numbers(text)
        rtl_type = bool(_RTL_ANY.search(text))
        core = text.strip(_WS)
        lead = len(text) > len(text.lstrip(_WS))
        trail = len(text) > len(text.rstrip(_WS))
        if not core:
            parts.append(" ")
            continue
        if rtl and not rtl_type:
            if not re.search(r"\w", core):
                # فقط علامت‌ها (مثل « یا .) که در خط راست‌به‌چپ باید وارونه شوند
                text = "".join(reversed(_clusters(text)))
            elif trail and not lead:
                text = " " + core
        elif not rtl and rtl_type and lead and not trail:
            text = core + " "
        _space_between_scripts(parts, text)
        parts.append(text)
    return re.sub(r"[ \t\u00A0]+", " ", "".join(parts)).strip()


def _assemble_lines(fragments):
    """fragments: فهرست (x, text) به ترتیب جریان محتوا؛ '\n' پایان خط است."""
    lines, current, seq = [], [], 0
    for x, text in fragments:
        parts = text.split("\n")
        for i, part in enumerate(parts):
            if part:
                current.append((x, seq, part))
                seq += 1
            if i < len(parts) - 1:  # پایان خط
                lines.append(current)
                current = []
    if current:
        lines.append(current)

    result = []
    for frags in lines:
        joined_stream = "".join(t for _, _, t in frags)
        if not _RTL_ANY.search(joined_stream):
            result.append(joined_stream.strip())
            continue
        r_count = len(_RTL_LETTER.findall(joined_stream))
        l_count = len(_LATIN_LETTER.findall(joined_stream))
        rtl = r_count >= l_count
        result.append(_join_fragments(frags, rtl))
    return "\n".join(result)


def extract_page_text(page):
    """
    متن یک صفحه. صفحه‌های بدون حروف راست‌به‌چپ همان خروجی عادی pypdf را می‌گیرند؛
    صفحه‌های دارای حروف راست‌به‌چپ از تکه‌های کامل و ترتیب‌دهی خودمان استفاده می‌کنند.
    """
    fragments = []
    has_rtl = [False]

    def visitor(text, cm, tm, font_dict, font_size):
        if not text:
            return
        if not has_rtl[0] and _RTL_ANY.search(text):
            has_rtl[0] = True
        try:
            x = _mult(tm, cm)[4]
        except Exception:
            x = 0.0
        fragments.append((x, text))

    plain = page.extract_text(visitor_text=visitor) or ""
    if not has_rtl[0] and not _RTL_ANY.search(plain):
        return plain
    return _assemble_lines(fragments)


def clean_text(text):
    """پاک‌سازی ملایم یک صفحه. فقط ظاهرِ نویسه‌ها اصلاح می‌شود، نه محتوا."""
    if not text:
        return ""
    text = text.translate(_INVISIBLE)
    # ترتیب خواندن راست‌به‌چپ را خود pypdf بازمی‌گرداند؛ اینجا فقط شکل نویسه‌ها را یکدست می‌کنیم.
    # NFKC: شکل‌های نمایشی (ﺑ ﺒ ﻻ ...) را به حروف پایهٔ یونیکد تبدیل می‌کند
    text = unicodedata.normalize("NFKC", text)
    text = text.translate(_ARABIC_TO_PERSIAN)
    # فاصله‌های انتهای خط و خطوط خالی پیاپی (بیش از دو خط) را مرتب می‌کنیم
    text = "\n".join(l.rstrip() for l in text.split("\n"))
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip()


# ---------------------------------------------------------------------------
# استخراج
# ---------------------------------------------------------------------------

def _result(status, pages=0, words=0, message=""):
    return json.dumps(
        {"status": status, "pages": pages, "words": words, "message": message},
        ensure_ascii=False,
    )


def _check_cancel(cancel):
    # cancel می‌تواند AtomicBoolean جاوا (متد get) یا هر شیء دارای is_set / تابع بدون آرگومان باشد
    if cancel is None:
        return
    flag = False
    if hasattr(cancel, "get"):
        flag = bool(cancel.get())
    elif hasattr(cancel, "is_set"):
        flag = bool(cancel.is_set())
    elif callable(cancel):
        flag = bool(cancel())
    if flag:
        raise _Cancelled()


def _report(progress, done, total):
    if progress is None:
        return
    if hasattr(progress, "onPage"):
        progress.onPage(done, total)  # شیء جاوا
    elif callable(progress):
        progress(done, total)


def extract_to_file(in_path, out_path, cancel=None, progress=None):
    """
    متن تمام صفحه‌های in_path را به ترتیب در out_path (UTF-8) می‌نویسد.

    cancel   پرچم لغو (برای مثال java.util.concurrent.atomic.AtomicBoolean)
    progress شیئی با متد onPage(done, total) یا تابعی با همین دو آرگومان
    برمی‌گرداند: رشتهٔ JSON با کلیدهای status, pages, words, message
    """
    pages_done = 0
    words = 0
    try:
        # وارد کردن تنبل؛ تا ماژول بدون کتابخانه هم قابل بارگذاری باشد
        from pypdf import PdfReader
        from pypdf import errors as pdf_errors

        _check_cancel(cancel)
        with open(in_path, "rb") as src:
            reader = PdfReader(src, strict=False)

            if reader.is_encrypted:
                # بسیاری از فایل‌های «محافظت‌شده» رمز کاربر خالی دارند
                try:
                    ok = reader.decrypt("")
                except Exception as e:  # مثلاً AES بدون کتابخانهٔ رمزنگاری
                    _log("decrypt failed: %r" % (e,))
                    return _result("encrypted")
                if not ok:
                    return _result("encrypted")

            total = len(reader.pages)
            if total == 0:
                return _result("corrupt", message="no pages")
            _report(progress, 0, total)

            has_text = False
            with open(out_path, "w", encoding="utf-8", newline="\n") as out:
                for index in range(total):
                    _check_cancel(cancel)
                    try:
                        raw = extract_page_text(reader.pages[index])
                    except _Cancelled:
                        raise
                    except MemoryError:
                        raise
                    except Exception as e:
                        # استخراج ناقص هرگز موفقیت حساب نمی‌شود
                        _log("page %d failed: %r" % (index + 1, e))
                        return _result("error", pages_done, words, "page %d" % (index + 1))

                    page_text = clean_text(raw)
                    if page_text:
                        if has_text:
                            out.write("\n\n")
                        out.write(page_text)
                        has_text = True
                        words += len(page_text.split())

                    pages_done = index + 1
                    _report(progress, pages_done, total)

            _check_cancel(cancel)
            if not has_text:
                return _result("no_text", pages_done)
            return _result("ok", pages_done, words)

    except _Cancelled:
        return _result("cancelled", pages_done, words)
    except MemoryError:
        return _result("memory", pages_done, words)
    except Exception as e:
        _log(traceback.format_exc())
        return _result(_classify(e), pages_done, words, type(e).__name__)


def _classify(e):
    name = type(e).__name__
    if name in ("FileNotDecryptedError", "DependencyError", "WrongPasswordError"):
        return "encrypted"
    if name in ("PdfReadError", "PdfStreamError", "EmptyFileError", "ParseError"):
        return "corrupt"
    return "error"


def _log(msg):
    try:
        sys.stderr.write("[pdf_extract] " + msg + "\n")
    except Exception:
        pass


# ---------------------------------------------------------------------------
# اجرای مستقل برای آزمایش
# ---------------------------------------------------------------------------

if __name__ == "__main__":
    if len(sys.argv) != 3:
        print("usage: python pdf_extract.py input.pdf output.txt")
        sys.exit(2)

    def _print_progress(done, total):
        print("progress %d/%d (%d%%)" % (done, total, done * 100 // total if total else 0))

    print(extract_to_file(sys.argv[1], sys.argv[2], None, _print_progress))
