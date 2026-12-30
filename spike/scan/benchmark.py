"""OCR benchmark on SmartDoc2015-OCR phone photos (CC BY 4.0), whose exact page text is known.

usage: benchmark.py MODELS_DIR PHOTOS_DIR OUT_DIR [ONLY]
ONLY = text a row name must contain, e.g. "engine", to measure fewer rows.
PHOTOS_DIR holds <id>.jpg and meta.json [{id, document, text}].
Shadow and glare are SIMULATED on top of the real photos; everything else is as shot.
"""
import concurrent.futures as cf
import json
import os
import sys
import time

os.environ["OMP_THREAD_LIMIT"] = "1"
import cv2
import numpy as np
import pytesseract
from rapidfuzz.distance import Levenshtein

import engine as E


def ocr(img):
    return pytesseract.image_to_string(img, config="--psm 3")


def accuracy(got, want):
    got, want = " ".join(got.split()), " ".join(want.split())
    return max(0.0, 1 - Levenshtein.distance(got, want) / len(want))


def add_shadow(img, rng, depth=0.38):
    """Head-and-shoulders shadow with a soft edge, light left in the shadow = depth."""
    h, w = img.shape[:2]
    m = np.zeros((h // 8, w // 8), np.float32)
    H, W = m.shape
    cx = int(W * rng.uniform(.35, .65))
    cv2.circle(m, (cx, int(H * .42)), int(W * .17), 1, -1)
    cv2.ellipse(m, (cx, int(H * 1.0)), (int(W * .42), int(H * .42)), 0, 180, 360, 1, -1)
    m = cv2.GaussianBlur(m, (0, 0), W * rng.uniform(.01, .04))
    m = cv2.resize(m, (w, h), interpolation=cv2.INTER_CUBIC)[..., None]
    tint = np.float32([1.06, 1.0, 0.94])  # shadows are slightly blue
    noise = rng.normal(0, 2.0, (h, w, 1)).astype(np.float32)
    return np.clip(img * (1 - m * (1 - depth * tint)) + noise * m, 0, 255).astype(np.uint8)


def add_flash(img, rng):
    """Same page, hand moved a little, flash falloff plus a burnt-out hot spot."""
    h, w = img.shape[:2]
    src = np.float32([[0, 0], [w, 0], [w, h], [0, h]])
    H = cv2.getPerspectiveTransform(src, src + rng.uniform(-.012, .012, (4, 2)).astype(np.float32) * w)
    x = cv2.warpPerspective(img, H, (w, h), borderMode=cv2.BORDER_REPLICATE).astype(np.float32)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    d = np.hypot(xx - w * rng.uniform(.4, .6), yy - h * rng.uniform(.4, .6)) / w
    return np.clip(x * (1.25 - .45 * d)[..., None] + (420 * np.exp(-(d / .085) ** 2))[..., None], 0, 255).astype(np.uint8)


def evenness(img):
    """Spread (std) of paper brightness over the page, 0..255. Lower is more even."""
    g = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    h, w = g.shape
    g = g[int(h * .04):int(h * .96), int(w * .04):int(w * .96)]
    c = [np.percentile(t, 80) for r in np.array_split(g, 24) for t in np.array_split(r, 18, 1)]
    return float(np.std(c))


def ai_shadow(session, img, long_side=1024):
    r = long_side / max(img.shape[:2])
    h, w = [int(round(v * r / 32)) * 32 for v in img.shape[:2]]
    x = cv2.resize(img, (w, h), interpolation=cv2.INTER_AREA)[..., ::-1].astype(np.float32) / 255
    y = session.run(None, {"image": x.transpose(2, 0, 1)[None]})[0][0].transpose(1, 2, 0)
    gain = cv2.blur(y + .02, (5, 5)) / cv2.blur(x + .02, (5, 5))  # apply as light only, keeps full-size text
    gain = cv2.resize(gain[..., ::-1], (img.shape[1], img.shape[0]), interpolation=cv2.INTER_CUBIC)
    return np.clip(img * gain, 0, 255).astype(np.uint8)


def main(models, photos, out, only=""):
    find = E.PageFinder(f"{models}/docaligner-lcnet100.onnx")
    flat = E.Flattener(f"{models}/uvdoc_grid.onnx")
    up = E.Upright(f"{models}/doc_ori.onnx")
    ai = None
    if os.path.exists(f"{models}/docshadow.onnx"):  # DocShadow-SD7K (MIT, 120 MB), only for comparison
        import onnxruntime as ort
        ai = ort.InferenceSession(f"{models}/docshadow.onnx", providers=["CPUExecutionProvider"])
    meta = json.load(open(f"{photos}/meta.json"))
    jobs, ms, view = {}, {}, []

    def timed(name, f, *a):
        t = time.time(); r = f(*a); ms.setdefault(name, []).append((time.time() - t) * 1e3)
        return r

    def scan(img, tag, key):
        q, conf = timed("find page", find, img)
        if q is None:
            return None
        c = timed("straighten", E.straighten, img, q, 0.06)
        _, turn, _ = timed("upright", up, c)
        rot = lambda a: np.ascontiguousarray(np.rot90(a, turn // 90))
        c = rot(c)
        jobs[key, tag + " / crop only"] = rot(E.straighten(img, q))
        c = timed("flatten", flat, c)
        c, _ = timed("level lines", E.level_lines, c)
        jobs[key, tag + " / crop + flatten"] = c
        e = timed("even light", E.even_light, c)
        jobs[key, tag + " / engine, True color"] = E.look(e, "color")
        jobs[key, tag + " / engine, Clean"] = timed("filter Clean", E.look, e, "clean", c)
        jobs[key, tag + " / engine, B&W"] = timed("filter B&W", E.look, e, "bw", c)
        if ai and "shadow" in tag:
            jobs[key, tag + " / DocShadow AI instead"] = timed("DocShadow AI", ai_shadow, ai, c)
        return q, rot

    for i, m in enumerate(meta):
        rng = np.random.default_rng(i)
        img = cv2.imread(f"{photos}/{m['id']}.jpg")
        got = scan(img, "real photo", i)
        sh = add_shadow(img, rng)
        scan(sh, "simulated shadow", i)
        if got is not None:
            q, rot = got
            off = rot(E.straighten(sh, q))
            on = add_flash(rot(E.straighten(img, q)), rng)
            jobs[i, "two shots / flash off, crop only"] = off
            jobs[i, "two shots / flash on, crop only"] = on
            try:
                mrg, _, _ = timed("merge two shots", E.merge_two_shots, off, on)
                jobs[i, "two shots / merged"] = E.look(mrg, "clean")
            except ValueError as x:
                print("merge failed", m["id"], x)
            if i < 4:
                t = lambda a: cv2.resize(a, (420, 594), interpolation=cv2.INTER_AREA)
                v = cv2.resize(sh, (420, int(sh.shape[0] * 420 / sh.shape[1])), interpolation=cv2.INTER_AREA)[:594]
                v = cv2.copyMakeBorder(v, 0, 594 - v.shape[0], 0, 0, cv2.BORDER_CONSTANT)
                view.append(np.hstack([v, t(jobs[i, "simulated shadow / engine, Clean"]), t(on), t(jobs.get((i, "two shots / merged"), on))]))
    cv2.imwrite(f"{out}/benchmark.jpg", np.vstack(view), [1, 88])
    jobs = {k: v for k, v in jobs.items() if only in k[1]}
    with cf.ThreadPoolExecutor(os.cpu_count()) as ex:
        text = dict(zip(jobs, ex.map(ocr, jobs.values())))
    names = list(dict.fromkeys(k[1] for k in jobs))
    res = dict(photos=len(meta), documents=len({m["document"] for m in meta}), rows={}, ms={})
    for n in names:
        a = [accuracy(text[k], meta[k[0]]["text"]) for k in jobs if k[1] == n]
        ev = [evenness(jobs[k]) for k in jobs if k[1] == n]
        res["rows"][n] = dict(n=len(a), mean=round(float(np.mean(a)), 4), median=round(float(np.median(a)), 4),
                              worst=round(min(a), 4), unevenness=round(float(np.mean(ev)), 1),
                              each=[round(x, 3) for x in a])
        print(f"{n:40s} n={len(a):2d} mean {np.mean(a):6.1%} median {np.median(a):6.1%} worst {min(a):6.1%} uneven {np.mean(ev):5.1f}")
    for n, v in ms.items():
        res["ms"][n] = round(float(np.median(v)))
    print(res["ms"])
    json.dump(res, open(f"{out}/benchmark.json", "w"), indent=1)


if __name__ == "__main__":
    main(*sys.argv[1:5])
