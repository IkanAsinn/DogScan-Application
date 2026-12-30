"""Whole pipeline: many photos in, one PDF + separate images + ZIP out.

usage: scan.py MODELS_DIR OUT_DIR photo1.jpg photo2.jpg ... [--look clean|color|gray|bw]
"""
import os
import sys
import time

import cv2

import engine as E


def load(models):
    return (E.PageFinder(f"{models}/docaligner-lcnet100.onnx"), E.Upright(f"{models}/doc_ori.onnx"),
            E.Flattener(f"{models}/uvdoc_grid.onnx"))


def scan(img, tools, look="clean"):
    find, up, flat = tools
    quad, conf = find(img)
    page = img if quad is None else E.straighten(img, quad, 0.06)
    page, turn, sure = up(page)
    page, slope = E.level_lines(flat(page))
    return E.look(E.even_light(page), look, page), dict(page_found=quad is not None, confidence=round(conf, 2), turned=turn, levelled=round(slope, 2)), quad


if __name__ == "__main__":
    a = sys.argv[1:]
    look = "clean"
    if "--look" in a:
        i = a.index("--look"); look = a[i + 1]; del a[i:i + 2]
    tools, out, pages = load(a[0]), a[1], []
    os.makedirs(out, exist_ok=True)
    for f in a[2:]:
        t = time.time()
        p, info, _ = scan(cv2.imread(f), tools, look)
        pages.append(p)
        print(os.path.basename(f).ljust(18), f"{time.time() - t:.2f}s", info)
    open(f"{out}/scan.pdf", "wb").write(E.to_pdf(pages))
    open(f"{out}/scan-images.zip", "wb").write(E.to_zip(pages))
    for n, d in E.to_images(pages):
        open(f"{out}/{n}", "wb").write(d)
