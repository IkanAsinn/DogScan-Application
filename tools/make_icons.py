#!/usr/bin/env python3
"""Writes the app's icons and logo as Android vector drawables. usage: tools/make_icons.py"""
import pathlib

RES = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/res"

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


def vector(name, body, size, view, folder="drawable"):
    (RES / folder).mkdir(parents=True, exist_ok=True)
    (RES / folder / f"{name}.xml").write_text(
        f'<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="{size}dp" android:height="{size}dp"\n'
        f'    android:viewportWidth="{view}" android:viewportHeight="{view}">\n{body}</vector>\n')


def dog(scale, dx, dy, colour="#FF000000"):
    return (f'    <group android:scaleX="{scale}" android:scaleY="{scale}" android:translateX="{dx}" android:translateY="{dy}">\n'
            f'        <path android:fillColor="{colour}" android:fillType="evenOdd" android:pathData="{DOG}" />\n    </group>\n')


for line in pathlib.Path(__file__).with_name("icons.txt").read_text().splitlines():
    if not line.startswith("#"):
        name, _, data = line.split(" ", 2)
        vector(f"ic_{name}", f'    <group android:translateY="960">\n        <path android:fillColor="#FF000000" android:pathData="{data}" />\n'
               "    </group>\n", 24, 960)
vector("logo_mark", dog(1, 10, 16), 48, 416)
# Launcher icon: 108 dp canvas, launchers may crop to the middle 66 dp circle.
s = 62 / 512
corners = "".join(f'        <path android:pathData="{c}" android:strokeColor="#FF000000" android:strokeWidth="16" android:strokeLineCap="round" />\n' for c in CORNERS)
front = f'    <group android:scaleX="{s:.4f}" android:scaleY="{s:.4f}" android:translateX="23" android:translateY="23">\n{corners}'
front += dog(.88, 82, 84).replace("    <", "        <") + "    </group>\n"
vector("ic_launcher_foreground", front, 108, 108)
vector("ic_splash", dog(.36, 72, 72, "@color/ink"), 288, 288)
(RES / "mipmap-anydpi-v26").mkdir(exist_ok=True)
for n in ("ic_launcher", "ic_launcher_round"):
    (RES / f"mipmap-anydpi-v26/{n}.xml").write_text(
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n    <background android:drawable="@color/white" />\n'
        '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n    <monochrome android:drawable="@drawable/ic_launcher_foreground" />\n</adaptive-icon>\n')
