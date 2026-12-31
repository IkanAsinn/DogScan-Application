#!/usr/bin/env python3
"""Writes the app's icons and logo as Android vector drawables. usage: tools/make_icons.py"""
import pathlib

RES = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/res"

# 24 x 24 outline icons: SVG paths, "C cx cy r" for circles, "R x y w h r" for rounded rectangles.
ICONS = {
    "search": ["C 11 11 7", "m20 20-4-4"], "back": ["M15 5l-7 7 7 7"],
    "more": ["C 12 5 1", "C 12 12 1", "C 12 19 1"],
    "scan": ["M4 8V5a1 1 0 0 1 1-1h3M16 4h3a1 1 0 0 1 1 1v3M20 16v3a1 1 0 0 1-1 1h-3M8 20H5a1 1 0 0 1-1-1v-3M7 12h10"],
    "home": ["M4 11l8-7 8 7v8a1 1 0 0 1-1 1h-4v-6H9v6H5a1 1 0 0 1-1-1z"],
    "grid": ["R 4 4 6 6 1", "R 14 4 6 6 1", "R 4 14 6 6 1", "R 14 14 6 6 1"],
    "folder": ["M3 7a1 1 0 0 1 1-1h5l2 2h9a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1z"],
    "chevron_right": ["M9 5l7 7-7 7"], "chevron_up": ["M5 15l7-7 7 7"], "chevron_down": ["M5 9l7 7 7-7"],
    "share": ["M12 15V4M8 8l4-4 4 4M5 13v6a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-6"],
    "text": ["M5 6h14M5 11h14M5 16h9"], "list": ["M9 6h11M9 12h11M9 18h11M4 6h.01M4 12h.01M4 18h.01"],
    "pen": ["M4 20l1-4L16 5l3 3L8 19z"], "fit": ["M4 9V4h5M20 15v5h-5M4 4l6 6M20 20l-6-6"],
    "flash": ["M13 3L6 13h5l-1 8 7-10h-5z"], "flash_off": ["M13 3L6 13h5l-1 8 7-10h-5zM3 3l18 18"],
    "close": ["M6 6l12 12M18 6L6 18"], "check": ["M5 12l5 5L20 7"],
    "image": ["R 4 5 16 14 1", "M4 16l5-5 4 4 2-2 5 5"],
    "rotate": ["M20 12a8 8 0 1 1-3-6.2M20 3v5h-5"], "auto": ["M12 4l2 6 6 2-6 2-2 6-2-6-6-2 6-2z"],
    "play": ["M7 5l12 7-12 7z"], "compare": ["M9 7l-5 5 5 5M15 7l5 5-5 5"], "plus": ["M12 5v14M5 12h14"],
    "lock": ["R 5 11 14 9 1", "M8 11V8a4 4 0 0 1 8 0v3"],
    "trash": ["M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v5M14 11v5"],
    "file": ["M6 3h8l5 5v12a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM14 3v5h5"],
    "freeze": ["R 4 4 16 16 1", "M4 9.5h16M9.5 4v16"], "info": ["C 12 12 8", "M12 11v5M12 8h.01"],
    # Tools
    "tools": ["R 4 4 7 7 2", "R 4 14 7 6 2", "R 14 14 6 6 2", "M17 3.5l3.5 3.5L17 10.5 13.5 7z"],
    "settings": ["M4 7h9M17 7h3M4 17h3M11 17h9", "C 15 7 2", "C 9 17 2"],
    "id_card": ["R 3 5 18 14 2", "C 8.5 11 2", "M5.5 16c.5-1.5 1.6-2 3-2s2.5.5 3 2M14 10h4M14 14h4"],
    "book": ["M12 6.500C10 5 7 4.5 4 5v13c3-.5 6 0 8 1.5 2-1.5 5-2 8-1.500V5c-3-.5-6 0-8 1.500zM12 6.500V19.5"],
    "slides": ["M3 4h18M5 4v11h14V4M12 15v3M8 21l4-3 4 3M10.5 7.500l4 2-4 2z"],
    "whiteboard": ["R 3 4 18 12 1", "M8 20l2-4M16 20l-2-4M7 12c1.5-4 3-4 4 -1.500s2.5 1.5 5-2"],
    "id_photo": ["R 5 3 14 18 1.5", "C 12 10 2.5", "M7.5 17.500c.6-2.3 2.3-3.3 4.5-3.300s3.9 1 4.5 3.3"],
    "clock": ["C 12 12 8", "M12 7.500V12l3 2"],
    "camera": ["M4 8h3l2-3h6l2 3h3a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1z", "C 12 13 3.5"],
    "import_file": ["M12 3H6a1 1 0 0 0-1 1v16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-6M19 4l-7 7M12 6v5h5"],
    "to_pdf": ["M6 3h8l5 5v12a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM14 3v5h5M9 14h6M12.5 11.500L15 14l-2.5 2.5"],
    "to_word": ["M6 3h8l5 5v12a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM14 3v5h5M8.5 12l1.5 5 2-4 2 4 1.5-5"],
    "to_slides": ["M6 3h8l5 5v12a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM14 3v5h5M10 18v-6h2.500a1.8 1.8 0 0 1 0 3.600H10"],
    "images": ["R 3 7 14 13 1", "M7 4h13a1 1 0 0 1 1 1v11M3 17l4-4 3 3 2-2 5 4"],
    "long_image": ["R 7 2.5 10 19 1", "M7 9h10M7 15h10M10 6h4M10 12h4M10 18h4"],
    "sign": ["M4 20h16M5 16c3-1 5-5 6-9 .5-2.5 2.5-3 2.5-.5 0 3-3 7-4 9.5 2-2.5 3.5-3.5 4-2s1 1.5 2 .5 1.5-.5 3.5 0"],
    "stamp": ["M5 21h14M5 14h14v3.500H5zM10 14c0-3-1.5-4-1.5-6.500a3.5 3.5 0 0 1 7 0C15.5 10 14 11 14 14"],
    "merge": ["M4 4h6v5H4zM14 4h6v5h-6zM7 9v3h10V9M12 12v3M8 15h8v5H8z"],
    "extract": ["M9 3H6a1 1 0 0 0-1 1v16a1 1 0 0 0 1 1h6M9 3l0 0h6l4 4v5M15 3v4h4M15 18h6M18.5 15.500L21 18l-2.5 2.5"],
    "reorder": ["M8 4v16M4.5 16.500L8 20l3.5-3.500M16 20V4M12.5 7.500L16 4l3.5 3.5"],
    "compress": ["M5 3h14v5H5zM5 16h14v5H5zM12 9v6M9.5 10.500L12 13l2.5-2.5"],
    "print": ["M7 8V3h10v5M7 17H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1h16a1 1 0 0 1 1 1v7a1 1 0 0 1-1 1h-3M7 14h10v7H7z"],
    "qr": ["R 4 4 6 6 1", "R 14 4 6 6 1", "R 4 14 6 6 1", "M14 14h2v2M20 14v2h-2v4h-4v-2M20 20h.01"],
    "eraser": ["M8.5 20l-5-5a1 1 0 0 1 0-1.400L13 4l7 7-9 9zM8 9l7 7M11 20h9"],
    "copy": ["R 8 8 12 12 1", "M16 8V5a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h3"],
    "unlock": ["R 5 11 14 9 1", "M8 11V8a4 4 0 0 1 7.5-2"],
}
# Doberman head facing left, 400 x 400.
HEAD = ("M34 158 C36 148 48 144 60 146 L148 127 C159 123 165 113 177 104 C189 96 202 91 216 89 "
        "C218 62 228 34 246 10 C250 20 253 30 255 40 C264 20 278 2 296 -12 C302 22 304 58 300 96 "
        "C318 120 332 150 341 184 C352 226 358 268 364 312 C368 344 374 372 384 396 C330 372 262 366 184 388 "
        "C200 358 208 330 206 304 C204 284 196 270 180 260 C158 256 126 252 98 244 C80 239 64 234 58 224 C54 216 54 208 56 202 "
        "C44 200 38 194 38 186 C32 178 30 168 34 158 Z")
CUTS = ["M158 143 C168 130 184 124 202 126 C198 138 186 146 172 146 C166 146 161 145 158 143 Z",
        "M174 115 C180 109 191 106 200 108 C196 114 184 118 174 115 Z",
        "M40 161 C45 155 54 155 57 159 C53 166 45 167 40 161 Z",
        "M56 202 C82 206 108 206 132 207 C152 208 168 212 180 224 C185 214 184 204 178 194 C194 206 196 224 184 238 C172 222 154 216 132 215 C104 214 78 213 56 202 Z",
        "M286 84 C272 78 266 66 270 50 C274 34 281 20 289 10 C293 34 293 60 286 84 Z",
        "M238 126 C262 156 262 208 224 246 C237 208 242 170 238 126 Z",
        "M294 130 C318 166 332 212 337 252 C316 220 301 176 294 130 Z",
        "M207 306 C262 306 312 290 350 252 L352 262 C314 300 264 316 208 316 Z",
        "M206 334 C266 334 320 316 356 280 L358 290 C322 326 268 344 204 344 Z"]
CORNERS = ["M44 118V76a32 32 0 0 1 32-32h42", "M394 44h42a32 32 0 0 1 32 32v42",
           "M468 394v42a32 32 0 0 1-32 32h-42", "M118 468H76a32 32 0 0 1-32-32v-42"]
DOG = " ".join([HEAD, *CUTS])


def path(shape):
    n = [float(v) for v in shape.split()[1:]] if shape[:2] in ("C ", "R ") else []
    if shape.startswith("C "):
        x, y, r = n
        return f"M{x - r:g} {y:g}a{r:g} {r:g} 0 1 0 {2 * r:g} 0a{r:g} {r:g} 0 1 0 {-2 * r:g} 0z"
    if shape.startswith("R "):
        x, y, w, h, r = n
        a = f"a{r:g} {r:g} 0 0 1"
        return (f"M{x + r:g} {y:g}h{w - 2 * r:g}{a} {r:g} {r:g}v{h - 2 * r:g}{a} {-r:g} {r:g}"
                f"h{2 * r - w:g}{a} {-r:g} {-r:g}v{2 * r - h:g}{a} {r:g} {-r:g}z")
    return shape


def vector(name, body, size, view, folder="drawable"):
    (RES / folder).mkdir(parents=True, exist_ok=True)
    (RES / folder / f"{name}.xml").write_text(
        f'<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="{size}dp" android:height="{size}dp"\n'
        f'    android:viewportWidth="{view}" android:viewportHeight="{view}">\n{body}</vector>\n')


def dog(scale, dx, dy, colour="#FF000000"):
    return (f'    <group android:scaleX="{scale}" android:scaleY="{scale}" android:translateX="{dx}" android:translateY="{dy}">\n'
            f'        <path android:fillColor="{colour}" android:fillType="evenOdd" android:pathData="{DOG}" />\n    </group>\n')


for name, shapes in ICONS.items():
    vector(f"ic_{name}", "".join(
        f'    <path android:pathData="{path(s)}" android:strokeColor="#FF000000" android:strokeWidth="1.8"\n'
        f'        android:strokeLineCap="round" android:strokeLineJoin="round" />\n' for s in shapes), 24, 24)
vector("logo_mark", dog(1, 10, 16), 48, 416)
# Launcher icon: 108 dp canvas, launchers may crop to the middle 66 dp circle.
s = 62 / 512
corners = "".join(f'        <path android:pathData="{c}" android:strokeColor="#FF000000" android:strokeWidth="16" android:strokeLineCap="round" />\n' for c in CORNERS)
front = f'    <group android:scaleX="{s:.4f}" android:scaleY="{s:.4f}" android:translateX="23" android:translateY="23">\n{corners}'
front += dog(.88, 82, 84).replace("    <", "        <") + "    </group>\n"
vector("ic_launcher_foreground", front, 108, 108)
vector("ic_splash", dog(.36, 72, 72), 288, 288)
(RES / "mipmap-anydpi-v26").mkdir(exist_ok=True)
for n in ("ic_launcher", "ic_launcher_round"):
    (RES / f"mipmap-anydpi-v26/{n}.xml").write_text(
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n    <background android:drawable="@color/white" />\n'
        '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n    <monochrome android:drawable="@drawable/ic_launcher_foreground" />\n</adaptive-icon>\n')
