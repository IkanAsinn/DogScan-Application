"""How close is LibreOffice's page layout to Microsoft Word's own PDF of the same DOCX?

usage: compare.py OUT.json NAME=word.pdf,ours.pdf [...]
"""
import json
import statistics as st
import sys
from difflib import SequenceMatcher

import pymupdf as fitz


def words(page):
    return [(w[4], w[0], w[1]) for w in page.get_text("words")]


def lines(doc):
    """Every printed line as (page, text). Words are grouped by baseline, so table cells join up."""
    out = []
    for n, page in enumerate(doc):
        rows = {}
        for w in page.get_text("words"):
            rows.setdefault(round(w[3] / 3), []).append((w[0], w[4]))
        out += [(n, "".join(t for _, t in sorted(r))) for _, r in sorted(rows.items())]
    return out


def same_lines(A, B):
    """Share of Word's lines that also exist, broken at the same words; and of those on the same page."""
    p, q = [l for l in lines(A) if len(l[1]) > 12], [l for l in lines(B) if len(l[1]) > 12]
    s = SequenceMatcher(None, [l[1] for l in p], [l[1] for l in q], autojunk=False)
    m = [(p[b.a + k][0], q[b.b + k][0]) for b in s.get_matching_blocks() for k in range(b.size)]
    return round(len(m) / len(p), 3), round(sum(x == y for x, y in m) / len(p), 3)


def compare(a, b):
    A, B = fitz.open(a), fitz.open(b)
    n, off, near, total = min(len(A), len(B)), [], 0, 0
    for i in range(n):
        p, q = words(A[i]), words(B[i])
        s = SequenceMatcher(None, [w[0] for w in p], [w[0] for w in q], autojunk=False)
        total += len(p)
        for m in s.get_matching_blocks():
            for k in range(m.size):
                d = max(abs(p[m.a + k][1] - q[m.b + k][1]), abs(p[m.a + k][2] - q[m.b + k][2]))
                off.append(d)
                near += d < 2.84  # 1 mm
    sl, sp = same_lines(A, B)
    return dict(pages_word=len(A), pages_ours=len(B), same_lines=sl, same_lines_same_page=sp,
                words_within_1mm=round(near / max(1, total), 3), median_shift_mm=round(st.median(off) * .3528, 2) if off else None)


if __name__ == "__main__":
    r = {}
    for x in sys.argv[2:]:
        n, f = x.split("=")
        r[n] = compare(*f.split(","))
        print(n.ljust(26), r[n])
    json.dump(r, open(sys.argv[1], "w"), indent=1)
