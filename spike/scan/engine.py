"""DogScan scan engine, technical spike.

Only uses OpenCV calls that also exist in OpenCV for Android, plus one ONNX model
(page flattening), so every step can be ported to Kotlin/C++ one to one.
Images are BGR uint8 arrays.
"""
import io
import zipfile

import cv2
import numpy as np

A4 = 297 / 210


# ---------- 1. find the page ----------
def _order(q):
    q = np.asarray(q, np.float32).reshape(4, 2)
    s, d = q.sum(1), q[:, 1] - q[:, 0]
    return np.array([q[s.argmin()], q[d.argmin()], q[s.argmax()], q[d.argmax()]], np.float32)


def _angles_ok(q, lo=50, hi=130):
    for i in range(4):
        a, b = q[i - 1] - q[i], q[(i + 1) % 4] - q[i]
        c = np.dot(a, b) / (np.linalg.norm(a) * np.linalg.norm(b) + 1e-6)
        if not lo < np.degrees(np.arccos(np.clip(c, -1, 1))) < hi:
            return False
    return True


def _border_contrast(lab, q, inside_photo_only=False):
    """How different the strip just inside the quad is from the strip just outside, worst side first."""
    c = q.mean(0)
    h, w = lab.shape[:2]
    sides = []
    for i in range(4):
        t = np.linspace(0.08, 0.92, 40)[:, None]
        p = q[i] * (1 - t) + q[(i + 1) % 4] * t
        n = c - p.mean(0)
        e = q[(i + 1) % 4] - q[i]
        n = n - e * np.dot(n, e) / (np.dot(e, e) + 1e-6)
        n /= np.linalg.norm(n) + 1e-6

        o = p - n * 6
        if inside_photo_only and np.mean((o[:, 0] < 0) | (o[:, 1] < 0) | (o[:, 0] >= w) | (o[:, 1] >= h)) > 0.5:
            sides.append(12.0)  # page runs out of the photo here: no edge to check
            continue

        def take(off):
            r = np.round(p + n * off).astype(int)
            return lab[np.clip(r[:, 1], 0, h - 1), np.clip(r[:, 0], 0, w - 1)].astype(np.float32)

        sides.append(np.median(np.linalg.norm(take(6) - take(-6), axis=1)))
    return np.sort(sides)


def find_page(img, long_side=640):
    """Classic edge search, no model. Only the fallback: it lost the page in 6 of 10 real photos."""
    s = long_side / max(img.shape[:2])
    small = cv2.resize(img, None, fx=s, fy=s, interpolation=cv2.INTER_AREA)
    blur = cv2.bilateralFilter(small, 9, 40, 9)
    lab = cv2.cvtColor(blur, cv2.COLOR_BGR2LAB)
    area = small.shape[0] * small.shape[1]
    masks = []
    k = cv2.getStructuringElement(cv2.MORPH_RECT, (5, 5))
    # closing removes the text, so text lines do not add edges
    page_only = cv2.morphologyEx(lab, cv2.MORPH_CLOSE, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (11, 11)))
    for ch in cv2.split(page_only):
        med = np.median(ch)
        for lo, hi in ((10, 30), (30, 80), (int(0.5 * med), int(1.2 * med))):
            masks.append(cv2.dilate(cv2.Canny(ch, lo, hi), k))
        _, t = cv2.threshold(ch, 0, 255, cv2.THRESH_BINARY | cv2.THRESH_OTSU)
        masks += [cv2.morphologyEx(t, cv2.MORPH_OPEN, k), cv2.morphologyEx(255 - t, cv2.MORPH_OPEN, k)]
    best, best_score = None, 0.0
    for m in masks:
        for c in cv2.findContours(m, cv2.RETR_LIST, cv2.CHAIN_APPROX_SIMPLE)[0]:
            if cv2.contourArea(c) < 0.08 * area:
                continue
            hull = cv2.convexHull(c)
            for eps in (0.02, 0.035, 0.05):
                q = cv2.approxPolyDP(hull, eps * cv2.arcLength(hull, True), True)
                if len(q) == 4:
                    break
            if len(q) != 4:
                continue
            q = _order(q)
            a = cv2.contourArea(q)
            if a < 0.08 * area or a > 0.98 * area or not _angles_ok(q):
                continue
            sides = _border_contrast(lab, q)
            fit = min(a, cv2.contourArea(hull)) / max(a, cv2.contourArea(hull))
            score = (sides[0] + 0.5 * sides[1]) * np.sqrt(a / area) * fit ** 4
            if score > best_score:
                best, best_score = q, score
    if best is None:
        return None, 0.0
    return _refine(lab, best) / s, float(best_score)


class PageFinder:
    """DocAligner LCNet100 (Apache-2.0, 4.8 MB) predicts the 4 corners as heatmaps.

    The photo gets a black frame first, so corners at or beyond the photo border still work.
    Several frame sizes are tried and the answer that agrees best with the real paper edges wins.
    """

    def __init__(self, path, threads=4, frames=(0.0, 0.06, 0.12, 0.2)):
        import onnxruntime as ort
        o = ort.SessionOptions()
        o.intra_op_num_threads = threads
        self.s = ort.InferenceSession(path, o, providers=["CPUExecutionProvider"])
        self.frames = frames

    def _corners(self, small, frame):
        p = int(max(small.shape[:2]) * frame)
        x = cv2.copyMakeBorder(small, p, p, p, p, cv2.BORDER_CONSTANT, value=(0, 0, 0))
        h, w = x.shape[:2]
        x = cv2.resize(x, (256, 256), interpolation=cv2.INTER_AREA).transpose(2, 0, 1)[None]
        q, peaks = [], []
        for m in self.s.run(None, {"img": x.astype(np.float32) / 255})[0][0]:
            iy, ix = np.unravel_index(m.argmax(), m.shape)
            y0, x0 = max(0, iy - 4), max(0, ix - 4)
            z = m[y0:iy + 5, x0:ix + 5]
            z = np.where(z > 0.4 * m.max(), z, 0)
            yy, xx = np.mgrid[y0:y0 + z.shape[0], x0:x0 + z.shape[1]]
            t = z.sum() + 1e-9
            q.append((((xx * z).sum() / t + 0.5) * w / m.shape[1] - p, ((yy * z).sum() / t + 0.5) * h / m.shape[0] - p))
            peaks.append(m.max())
        return np.float32(q), float(min(peaks))

    def __call__(self, img, long_side=640):
        """Return (4 corners tl,tr,br,bl in full-size pixels, confidence 0..1), or (None, 0)."""
        s = long_side / max(img.shape[:2])
        small = cv2.resize(img, None, fx=s, fy=s, interpolation=cv2.INTER_AREA)
        lab = cv2.cvtColor(cv2.bilateralFilter(small, 9, 40, 9), cv2.COLOR_BGR2LAB)
        area = small.shape[0] * small.shape[1]
        best, best_score, conf = None, 0.0, 0.0
        for f in self.frames:
            q, peak = self._corners(small, f)
            if peak < 0.3 or not cv2.isContourConvex(q.reshape(-1, 1, 2)) or not _angles_ok(q, 40, 140):
                continue
            if cv2.contourArea(q) < 0.05 * area:
                continue
            sides = _border_contrast(lab, q, inside_photo_only=True)
            score = peak * (4 + min(sides[0], 25) + 0.5 * min(sides[1], 25))
            if score > best_score:
                best, best_score, conf = q, score, peak
        if best is None:
            q, sc = find_page(img, long_side)
            return (q, 0.2) if sc > 15 else (None, 0.0)
        return _refine(lab, best, reach=5) / s, conf


def _refine(lab, q, reach=9):
    """Fit a line to the strongest edge along each side, then intersect the lines."""
    h, w = lab.shape[:2]
    lines = []
    for i in range(4):
        a, b = q[i], q[(i + 1) % 4]
        e = (b - a) / (np.linalg.norm(b - a) + 1e-6)
        n = np.array([-e[1], e[0]])
        pts = []
        for t in np.linspace(0.06, 0.94, 60):
            p = a * (1 - t) + b * t
            r = np.round(p + n * np.arange(-reach, reach + 1)[:, None]).astype(int)
            v = lab[np.clip(r[:, 1], 0, h - 1), np.clip(r[:, 0], 0, w - 1)].astype(np.float32)
            g = np.linalg.norm(v[2:] - v[:-2], axis=1)
            if g.max() > 6:
                pts.append(p + n * (g.argmax() - reach + 1))
        if len(pts) < 20:
            lines.append((a, e))
            continue
        vx, vy, x, y = cv2.fitLine(np.float32(pts), cv2.DIST_HUBER, 0, 0.01, 0.01).ravel()
        lines.append((np.array([x, y]), np.array([vx, vy])))
    out = []
    for i in range(4):
        (p, d), (r, e) = lines[i - 1], lines[i]
        m = np.array([d, -e]).T
        if abs(np.linalg.det(m)) < 1e-3:
            return q
        out.append(p + d * np.linalg.solve(m, r - p)[0])
    out = np.float32(out)
    return out if np.linalg.norm(out - q, axis=1).max() < 2.5 * reach else q


def straighten(img, quad, margin=0.0):
    """Perspective correction. margin > 0 keeps some background, for curved pages."""
    q = quad.astype(np.float32)
    if margin:
        c = q.mean(0)
        q = c + (q - c) * (1 + 2 * margin)
    w = int(max(np.linalg.norm(q[1] - q[0]), np.linalg.norm(q[2] - q[3])))
    h = int(max(np.linalg.norm(q[3] - q[0]), np.linalg.norm(q[2] - q[1])))
    if 1.2 < h / w < 1.65:  # near A4: snap to it, a tilted photo squeezes the page
        h = int(max(h, w * A4)); w = int(h / A4)
    elif 1.2 < w / h < 1.65:
        w = int(max(w, h * A4)); h = int(w / A4)
    m = cv2.getPerspectiveTransform(np.float32(q), np.float32([[0, 0], [w, 0], [w, h], [0, h]]))
    return cv2.warpPerspective(img, m, (w, h), flags=cv2.INTER_CUBIC, borderMode=cv2.BORDER_REPLICATE)


class Upright:
    """PP-LCNet_x1_0_doc_ori (Apache-2.0, 6.8 MB): is the page turned by 0, 90, 180 or 270 degrees?"""

    def __init__(self, path, threads=4):
        import onnxruntime as ort
        o = ort.SessionOptions()
        o.intra_op_num_threads = threads
        self.s = ort.InferenceSession(path, o, providers=["CPUExecutionProvider"])

    def __call__(self, page):
        """Return (upright page, clockwise turn that was found, confidence)."""
        r = 256 / min(page.shape[:2])
        x = cv2.resize(page, None, fx=r, fy=r, interpolation=cv2.INTER_AREA)
        y0, x0 = (x.shape[0] - 224) // 2, (x.shape[1] - 224) // 2
        x = x[y0:y0 + 224, x0:x0 + 224].astype(np.float32) / 255
        x = ((x - np.float32([.485, .456, .406])) / np.float32([.229, .224, .225])).transpose(2, 0, 1)[None]
        p = self.s.run(None, {self.s.get_inputs()[0].name: x})[0][0]
        k = int(p.argmax())
        turn = [None, cv2.ROTATE_90_COUNTERCLOCKWISE, cv2.ROTATE_180, cv2.ROTATE_90_CLOCKWISE][k]
        return (page if k == 0 else cv2.rotate(page, turn)), k * 90, float(p[k])


# ---------- 2. flatten curved paper ----------
class Flattener:
    """UVDoc (MIT). The model predicts a coarse grid; the warp itself runs on the full-size photo."""

    def __init__(self, path, threads=4):
        import onnxruntime as ort
        o = ort.SessionOptions()
        o.intra_op_num_threads = threads
        self.s = ort.InferenceSession(path, o, providers=["CPUExecutionProvider"])

    def grid(self, img):
        x = cv2.cvtColor(cv2.resize(img, (488, 712), interpolation=cv2.INTER_AREA), cv2.COLOR_BGR2RGB)
        x = x.astype(np.float32).transpose(2, 0, 1)[None] / 255
        return self.s.run(None, {"image": x})[0][0]  # 2 x gh x gw, in -1..1

    def __call__(self, img):
        g = self.grid(img)
        h, w = img.shape[:2]
        mx = (cv2.resize(g[0], (w, h), interpolation=cv2.INTER_LINEAR) + 1) * (w - 1) / 2
        my = (cv2.resize(g[1], (w, h), interpolation=cv2.INTER_LINEAR) + 1) * (h - 1) / 2
        return cv2.remap(img, mx, my, cv2.INTER_CUBIC, borderMode=cv2.BORDER_REPLICATE)


def _ink_mask(gray):
    k = cv2.getStructuringElement(cv2.MORPH_RECT, (25, 25))
    hat = cv2.morphologyEx(cv2.GaussianBlur(gray, (3, 3), 0), cv2.MORPH_BLACKHAT, k)
    t = max(18, cv2.threshold(hat, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)[0] * 0.8)
    return (hat > t).astype(np.uint8)


def level_lines(img, long_side=1400):
    """Second flattening pass: measure how text lines and rules still slope, then level them.

    Every run of text gives a slope at its position. A smooth surface D(x, y) is fitted so that
    dD/dx matches those slopes, and the picture is shifted vertically by D.
    Returns (image, mean slope found in degrees).
    """
    s = min(1.0, long_side / max(img.shape[:2]))
    g = cv2.cvtColor(cv2.resize(img, None, fx=s, fy=s, interpolation=cv2.INTER_AREA), cv2.COLOR_BGR2GRAY)
    h, w = g.shape
    ink = _ink_mask(g)
    ink[:int(h * .01)] = ink[-int(h * .01):] = 0
    runs = cv2.morphologyEx(ink, cv2.MORPH_CLOSE, np.ones((1, max(9, w // 40)), np.uint8))
    runs = cv2.morphologyEx(runs, cv2.MORPH_OPEN, np.ones((1, max(5, w // 90)), np.uint8))
    n, lab, st, _ = cv2.connectedComponentsWithStats(runs, connectivity=8)
    X, Y, S, W = [], [], [], []
    for i in range(1, n):
        x, y, bw, bh, _ = st[i]
        if bw < w * 0.07 or bh > h * 0.05 or bh > bw * 0.5:
            continue
        part = lab[y:y + bh, x:x + bw] == i
        col = np.flatnonzero(part.any(0))
        mid = (part.argmax(0) + bh - 1 - part[::-1].argmax(0))[col] / 2
        piece = max(int(w * 0.07), bw // 3)
        for a in range(0, bw - piece + 1, piece):
            m = (col >= a) & (col < a + piece)
            if m.sum() < piece * 0.6:
                continue
            vx, vy, _, _ = cv2.fitLine(np.float32(np.c_[col[m], mid[m]]), cv2.DIST_HUBER, 0, .01, .01).ravel()
            if abs(vy / vx) < 0.15:
                X.append((x + a + piece / 2) / w * 2 - 1); Y.append((y + mid[m].mean()) / h * 2 - 1)
                S.append(vy / vx); W.append(piece)
    if len(S) < 12:
        return img, 0.0
    X, Y, S, W = map(np.float64, (X, Y, S, W))
    W /= W.mean()
    terms = [(i, j) for i in (1, 2, 3) for j in range(5 if i < 3 else 3)]
    A = np.stack([i * X ** (i - 1) * Y ** j for i, j in terms], 1)
    target = S * w / 2  # slope in units of D per normalised x
    ridge = np.diag([0.02 * len(S) * (0.2 + i + j) for i, j in terms])
    r = np.ones(len(S))
    for _ in range(12):  # robust: pictures and slanted handwriting must not pull the surface
        q = W * r
        c = np.linalg.solve(A.T @ (A * q[:, None]) + ridge, A.T @ (q * target))
        e = np.abs(A @ c - target)
        r = 1 / (1 + (e / (1.5 * np.median(e) + 1e-6)) ** 2)
    before, after = np.average(np.abs(target), weights=W * r), np.average(e, weights=W * r)
    if after > 0.85 * before:
        return img, 0.0
    H0, W0 = img.shape[:2]
    gx, gy = np.meshgrid(np.linspace(-1, 1, 65), np.linspace(-1, 1, 65))
    D = sum(ci * gx ** i * gy ** j for ci, (i, j) in zip(c, terms))
    D = cv2.resize((D / s).astype(np.float32), (W0, H0), interpolation=cv2.INTER_CUBIC)
    mx, my = np.meshgrid(np.arange(W0, dtype=np.float32), np.arange(H0, dtype=np.float32))
    out = cv2.remap(img, mx, my + D, cv2.INTER_CUBIC, borderMode=cv2.BORDER_REPLICATE)
    return out, float(np.degrees(before / (w / 2)))


# ---------- 3. even lighting ----------
def paper_light(img, long_side=700):
    """Estimate the light falling on blank paper, per colour channel, ignoring ink."""
    s = min(1.0, long_side / max(img.shape[:2]))
    small = cv2.resize(img, None, fx=s, fy=s, interpolation=cv2.INTER_AREA)
    k = max(9, int(max(small.shape[:2]) * 0.022) | 1)
    el = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (k, k))
    light = cv2.morphologyEx(small, cv2.MORPH_CLOSE, el)  # fills dark strokes with nearby paper
    light = cv2.medianBlur(light, k)
    light = cv2.GaussianBlur(light, (0, 0), k * 0.25)
    return cv2.resize(light, (img.shape[1], img.shape[0]), interpolation=cv2.INTER_CUBIC)


def even_light(img, strength=1.0, white=250):
    """Divide by the light. strength 0..1 is the slider in the app."""
    light = np.maximum(paper_light(img), 12).astype(np.float32)
    out = img.astype(np.float32) / light
    out = np.clip(out, 0, 1.15) * white
    if strength < 1:
        out = out * strength + img.astype(np.float32) * (1 - strength)
    return np.clip(out, 0, 255).astype(np.uint8)


def _curve(img, black, white, gamma=1.0):
    x = np.clip((np.arange(256, dtype=np.float32) - black) / (white - black), 0, 1) ** gamma
    return cv2.LUT(img, (x * 255).astype(np.uint8))


# ---------- 4. filters ----------
def _colour_area(page, long_side=700):
    """0..1 map of stamps, signatures and other coloured ink, also pale ones.

    Works on the picture before the light is evened (evening it per channel takes colour out of a pale
    stamp). Black ink on tinted paper has the paper's tint times its darkness; anything else is coloured.
    """
    s = min(1.0, long_side / max(page.shape[:2]))
    x = cv2.resize(page, None, fx=s, fy=s, interpolation=cv2.INTER_AREA)
    light = np.maximum(paper_light(x).astype(np.float32).mean(2, keepdims=True), 12)
    x = cv2.GaussianBlur(x.astype(np.float32) / light, (0, 0), 1.2)
    lum = x.mean(2, keepdims=True)
    c = x - lum
    q = cv2.resize(c, None, fx=.25, fy=.25, interpolation=cv2.INTER_AREA)
    k = max(5, int(min(q.shape[:2]) * 0.5) | 1)
    u = np.clip(q * 400 + 128, 0, 255).astype(np.uint8)  # wide median = tint of the bare paper around here
    tint = np.dstack([cv2.medianBlur(u[..., i], k) for i in range(3)]).astype(np.float32)
    tint = (cv2.resize(cv2.GaussianBlur(tint, (0, 0), k / 6), (c.shape[1], c.shape[0])) - 128) / 400
    d = c - tint * lum
    d = np.linalg.norm(cv2.GaussianBlur(d, (0, 0), 3.5), axis=2)
    m = np.clip((d - np.median(d) - 0.012) / 0.010, 0, 1)
    m = cv2.dilate(m, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (35, 35)))
    return cv2.resize(cv2.GaussianBlur(m, (0, 0), 4), (page.shape[1], page.shape[0]), interpolation=cv2.INTER_LINEAR)


def _keep_colour(even, out, page):
    """Pale stamps and coloured ink must survive the whitening, in their own colour."""
    m = _colour_area(page)[..., None]
    e = cv2.GaussianBlur(even, (0, 0), 0.8).astype(np.float32)
    ink = 252 - np.maximum(246 - e, 0) * 1.6  # same picture, more ink, paper still white
    grey = ink.mean(2, keepdims=True)
    ink = np.clip(grey + (ink - grey) * 1.8, 0, 255)
    text = _curve(even, 35, 232, 1.1)  # black text next to a stamp stays black
    return np.clip(out * (1 - m) + np.minimum(text, ink) * m, 0, 255).astype(np.uint8)


def look(even, name="clean", page=None):
    """page = the flattened picture before even_light; pass it to keep pale stamps."""
    if name == "color":
        return _curve(even, 10, 246)
    if name == "clean":
        out = _curve(cv2.bilateralFilter(even, 5, 18, 3), 35, 232, 1.1)
        return out if page is None else _keep_colour(even, out, page)
    gray = cv2.cvtColor(even, cv2.COLOR_BGR2GRAY)
    if name == "gray":
        return cv2.cvtColor(_curve(gray, 20, 238), cv2.COLOR_GRAY2BGR)
    if name == "bw":
        g = cv2.GaussianBlur(gray, (0, 0), 0.8)
        bs = max(31, int(max(gray.shape) * 0.02) | 1)
        bw = cv2.adaptiveThreshold(g, 255, cv2.ADAPTIVE_THRESH_GAUSSIAN_C, cv2.THRESH_BINARY, bs, 18)
        out = cv2.cvtColor(bw, cv2.COLOR_GRAY2BGR)
        return out if page is None else _keep_colour(even, out, page)
    raise ValueError(name)


# ---------- 5. two shots: flash off + flash on ----------
def merge_two_shots(off, on):
    """Take each area from the shot where it is readable: glare comes out of `on`, shadow out of `off`."""
    s = 1000 / max(off.shape[:2])
    ga = cv2.cvtColor(cv2.resize(off, None, fx=s, fy=s, interpolation=cv2.INTER_AREA), cv2.COLOR_BGR2GRAY)
    gb = cv2.cvtColor(cv2.resize(on, None, fx=s, fy=s, interpolation=cv2.INTER_AREA), cv2.COLOR_BGR2GRAY)
    norm = lambda g: cv2.createCLAHE(3, (8, 8)).apply(g)
    sift = cv2.SIFT_create(4000)
    ka, da = sift.detectAndCompute(norm(ga), None)
    kb, db = sift.detectAndCompute(norm(gb), cv2.inRange(gb, 0, 245))
    pa, pb = np.float32([k.pt for k in ka]), np.float32([k.pt for k in kb])
    src, dst = [], []
    # shots are under a second apart, so a letter can only match a letter that is close by
    for i, (m, n) in enumerate(p for p in cv2.BFMatcher().knnMatch(db, da, k=2) if len(p) == 2):
        if m.distance < 0.8 * n.distance and np.linalg.norm(pb[m.queryIdx] - pa[m.trainIdx]) < 0.12 * max(ga.shape):
            src.append(pb[m.queryIdx]); dst.append(pa[m.trainIdx])
    if len(src) < 25:
        raise ValueError("shots do not match, ask the user to retake")
    H, inl = cv2.findHomography(np.float32(src), np.float32(dst), cv2.USAC_MAGSAC, 2.0, maxIters=5000, confidence=0.999)
    gh, gw = ga.shape
    c = np.float32([[[0, 0]], [[gw, 0]], [[gw, gh]], [[0, gh]]])
    if H is None or inl.sum() < 25 or np.abs(cv2.perspectiveTransform(c, H) - c).max() > 0.15 * max(gh, gw):
        raise ValueError("shots do not line up, ask the user to retake")
    S = np.diag([s, s, 1.0])
    H = np.linalg.inv(S) @ H @ S
    h, w = off.shape[:2]
    on = cv2.warpPerspective(on, H, (w, h), flags=cv2.INTER_CUBIC, borderMode=cv2.BORDER_REPLICATE)
    lum = cv2.cvtColor(on, cv2.COLOR_BGR2GRAY)
    glare = (cv2.GaussianBlur(lum, (0, 0), w * 0.004) > 246).astype(np.uint8)
    k = int(w * 0.03) | 1
    glare = cv2.dilate(glare, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (k, k)))
    m = cv2.GaussianBlur(glare.astype(np.float32), (0, 0), w * 0.008)[..., None]
    a, b = even_light(off).astype(np.float32), even_light(on).astype(np.float32)
    return np.clip(a * m + b * (1 - m), 0, 255).astype(np.uint8), float(glare.mean()), int(inl.sum())


# ---------- 6. export ----------
def to_pdf(pages, dpi=None, quality=85):
    """One PDF, one page per image, A4."""
    import img2pdf
    data = [cv2.imencode(".jpg", p, [cv2.IMWRITE_JPEG_QUALITY, quality])[1].tobytes() for p in pages]
    a4 = (img2pdf.mm_to_pt(210), img2pdf.mm_to_pt(297))
    return img2pdf.convert(data, layout_fun=img2pdf.get_layout_fun(a4))


def to_images(pages, ext=".jpg", quality=90):
    a = [cv2.IMWRITE_JPEG_QUALITY, quality] if ext == ".jpg" else []
    return [(f"page-{i:03d}{ext}", cv2.imencode(ext, p, a)[1].tobytes()) for i, p in enumerate(pages, 1)]


def to_zip(pages, ext=".jpg"):
    b = io.BytesIO()
    with zipfile.ZipFile(b, "w", zipfile.ZIP_STORED) as z:
        for n, d in to_images(pages, ext):
            z.writestr(n, d)
    return b.getvalue()
