# DogScan

Android app that shows Word, Excel, PowerPoint and PDF files the way they look on a PC, and turns photos of paper into clean, flat, evenly lit scans. Everything runs on the phone: the app has no internet permission.

- **Viewer**: docx, xlsx, pptx, their older and OpenDocument versions, pdf, csv, txt and pictures. Office files are laid out by LibreOffice, with free fonts that have the same letter widths as Calibri, Cambria, Arial, Times New Roman and Courier New. The result is very close to Microsoft Office, not identical.
- **Scanner**: finds the page, corrects the perspective, flattens curved paper, removes shadows and offers Clean, True color, Gray and B&W, or no filter at all. Printed photos keep their look; stamps and signatures can keep their color. Single, batch, book, ID card, slides and whiteboard modes, and a two-shot mode that joins a photo with flash and one without.
- **Export**: one PDF with searchable text, separate JPG or PNG images, or a ZIP.
- **Tools**: sign, watermark, merge, extract and reorder pages, lock and unlock, compress, print; convert to PDF, Word (editable text), PowerPoint (a picture for each page), images or one long image; extract text, ID photos with print sheets, a date stamp for photos, and a QR and bar code reader.
- **Dark mode**: follows the phone, or is chosen in Settings. Pages of documents stay white.

## Build

Needs JDK 17 or newer and the Android SDK with platform 37.2. Minimum Android 8.0 (API 26).

```bash
./gradlew :app:assembleRelease
```

The first build downloads LibreOffice for Android from F-Droid (about 90 MB) and checks its SHA-256. The APK holds `arm64-v8a` only; for the emulator add `-Pdogscan.abis=x86_64`.

```bash
./gradlew :scan:test :office:testDebugUnitTest :app:testDebugUnitTest
```

```bash
./gradlew :office:connectedDebugAndroidTest :app:connectedDebugAndroidTest -Pdogscan.abis=x86_64
```

The unit tests also draw the screens with sample content; add `-Proborazzi.test.record=true` to write them to `app/build/outputs/roborazzi`.

Local release builds use the debug key unless `KEYSTORE_FILE`, `KEYSTORE_PASSWORD` and `KEY_ALIAS` are set in the environment.

## Release

Raise `versionCode` and `versionName` in `app/build.gradle.kts`, merge to `main`, then open Actions > Release > Run workflow. The tag `v<versionName>` is made automatically. Pushing that tag yourself or creating a release on the GitHub Releases page works too. The `Release` workflow builds the signed APK and AAB and publishes them on GitHub Releases. It needs the secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD` and `KEY_ALIAS`.

Keep a backup of the keystore: without the same key, installed apps cannot be updated.

## Structure

- `app/` - screens (Jetpack Compose), recent files, camera, export
- `scan/` - the scan engine in plain Kotlin with OpenCV and ONNX Runtime; it can be tested on a computer
- `office/` - LibreOffice in a process of its own, so a file that crashes it does not crash the app
- `spike/` - the Python prototype the scan engine was ported from, with its measurements
- `tools/make_icons.py` - draws the logo and all icons

## Licenses

The app includes LibreOffice (MPL-2.0), OpenCV, ONNX Runtime, PdfBox-Android, the DocAligner, PP-LCNet and UVDoc models, and ML Kit text recognition. The full list is in the app under About & licenses; font licenses are in `licenses/`.
