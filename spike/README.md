# DogScan technical spike

Goal: make sure the hardest parts of the app can be built before writing the Android app.
Run on 30 December 2026 on a 4-core Linux computer, **not on a phone**.

| Part | Result |
|---|---|
| Scan: crop, rotate, flatten, remove shadows, export | Passed |
| Two shots (without flash + with flash) | Passed on simulated photos, not yet tested with real photos |
| PDF | Not tested here (uses Android components) |
| Word (DOCX) | Similar, but **not exactly the same** as Microsoft Word |
| Excel, PowerPoint | Open and look reasonable, no comparison with Microsoft Office yet |

## Scan engine (`scan/`)

Order: `PageFinder` → `straighten` → `Upright` → `Flattener` → `level_lines` → `even_light` → `look` → export.
It only uses OpenCV functions that are also available on Android, plus three small models (total 43 MB before shrinking).

Text reading accuracy (OCR), 29 phone photos from 13 SmartDoc2015-OCR documents. Shadows and glare are **simulated** on top of the real photos:

| Condition | Mean | Worst | Uneven |
|---|---|---|---|
| Real photo, cropped only | 99.9% | 99.5% | 5.7 |
| Real photo, DogScan engine (Clean) | 99.9% | 99.4% | 1.2 |
| Shadowed, cropped only | 32.1% | 3.7% | 54.3 |
| Shadowed, DogScan engine (Clean) | 99.9% | 99.6% | 2.4 |
| Shadowed, DogScan engine (B&W) | 99.9% | 99.2% | 2.4 |
| Shadowed, DocShadow AI model | 99.9% | 99.6% | 5.8 |
| Flash glare, cropped only | 95.0% | 84.7% | 20.0 |
| Two shots combined | 99.9% | 99.6% | 0.0 |

"Uneven" = spread of paper brightness across the whole page, 0 = perfectly even.

Time: about 1.1 seconds per 8–13 MP photo on this computer. Almost half of that is the step that keeps stamp colours, which has not been optimised yet.

Real phone photos from the user (10 photos, not stored in the repository):

- Page found correctly in 8 of 10 photos. In the other 2 the paper runs out of the frame, so the crop is too wide; the text is still readable. Classic edge detection without a model was correct in only 4 of 10.
- Page orientation was correct in all 156 trials (39 photos × 4 directions).

Decisions:

- **DocShadow AI (120 MB) is not used.** Its reading accuracy is the same, but it takes 1.4 seconds per page, still leaves shadows on real photos, and adds 115 MB.
- Pale stamps and signatures were sometimes lost in the Clean and B&W filters; they are now kept (`_keep_colour`).

Still lacking:

- Very wavy paper still leaves a tilt of about 1° on some lines.
- A finger holding the paper is still visible in the result.
- Ink that has already faded cannot be brought back.

## Office documents (`office/`)

Reference set: 11 DOCX files whose PDFs were made by Microsoft Word (7 PBB documents, 4 Microsoft specifications).
Figures = share of lines that break at exactly the same word as in Word.

| | PBB (Times New Roman) | Microsoft (Verdana) |
|---|---|---|
| LibreOffice 24.2, DejaVu only, no font package | 5% | 77% |
| LibreOffice 24.2 + font package (`fonts.conf`) | **85%** | **78%** |
| LibreOffice 26.8 + font package | 80% | 77% |

- The font package must be included; without it, documents come out messy.
- Small shifts add up: short documents usually have the same page count or differ by 1; long documents differ by 1–4 pages (24.2).
- Newer LibreOffice versions are not automatically more similar.
- ONLYOFFICE was tried briefly: it is also not exactly the same, and its license is AGPL or paid.

So the promise "exactly like the PC" can only be kept for PDF.
Decision (30 December 2026): use LibreOffice on the phone. The app promises "very similar to the PC", not identical.

## Running

```sh
pip install -r requirements.txt          # also needs: tesseract, libreoffice
cd scan
sh get_models.sh models && python export_uvdoc_grid.py models/UVDoc.onnx models/uvdoc_grid.onnx
python scan.py models out photo1.jpg photo2.jpg --look clean     # clean, color, gray, bw
python get_test_photos.py test_photos && mkdir -p out && python benchmark.py models test_photos out
```

## Component licenses

DocAligner Apache-2.0 · PP-LCNet_x1_0_doc_ori Apache-2.0 · UVDoc MIT · OpenCV Apache-2.0 · LibreOffice MPL-2.0 ·
SmartDoc2015-OCR CC BY 4.0 (for testing only)
