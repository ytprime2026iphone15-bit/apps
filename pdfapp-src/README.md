# قارئ PDF — source for the com.mohamed.pdf app

Android PDF viewer/annotator with a camera document scanner. Pure framework code
(no AndroidX, no Gradle): a plain `javac` + `aapt2` + `d8` + `apksigner` build.

Package `com.mohamed.pdf`. Current published build: **versionCode 6, versionName 1.5**
(sha256 `8e882f2929863611…`, signing cert `76dbcbdb68f3…`).

v1.5 is a page-turn hardening release with no visual change: a turned page never keeps
drawing the previous page's bitmap, every page is drawn twice (a ~1000 px copy in a few
dozen ms, then the sharp copy), a dropped render is retried instead of leaving a blank
sheet, neighbours are prefetched on a second render thread, and the prev/next buttons
follow the visible page in scroll mode.

## Layout

    src/com/mohamed/pdf/    all Java sources
      MainActivity          home screen: open a file, recents, "امسح مستند بالكاميرا"
      PdfActivity           viewer: annotation tools, undo, export, page/scroll modes
      PdfSession            PdfRenderer wrapper, single render thread, LRU page cache
      PdfPageView           single page mode: zoom, pan, pen/mark/text/erase
      PdfScrollView         continuous vertical scroll mode, lazy page loading
      ScanActivity          camera -> crop -> page assembly -> PDF
      CropView              four corner handles, live quad preview
      QuadCrop              homography crop + paper whitening (pure math, testable)
      Exporter              writes the annotated copy of the PDF
      Annotation, Recents, PdfApplication
    res/                    layouts, drawables, strings (Arabic UI), theme
    AndroidManifest.xml     versionCode/versionName live here
    build.sh                build + sign
    harness/                desktop tests that run the real crop/save math

## Toolchain a clean machine needs

| Piece | Version used | Override env var |
| --- | --- | --- |
| JDK | 17 (`javac`, `keytool`) | `JAVA_HOME` |
| Android build-tools | 34.0.0 (`aapt2`, `d8`, `zipalign`, `apksigner`) | `BT` |
| Android platform jar | API 35 `android.jar` | `AJ` |
| pdfbox-android | `classes.jar` + its `assets/` dir | `PB`, `PBA` |

The defaults point at `/tmp/sdk/...` paths from the machine that built v1.4; set the
env vars (or the defaults) to wherever the SDK lives. `aapt2 link` needs `-A` pointed
at the pdfbox assets, which is why `PBA` exists.

## Build and sign

    export KSPASS_FILE=/path/to/vault-file      # holds: <keystore password>|<base64 of pdf.jks>
    ./build.sh                                  # -> out/pdf.apk

The keystore itself is **not** in this repo (it must never be). `build.sh` recreates
`pdf.jks` from the base64 half of `KSPASS_FILE` when the file is missing, then signs.
The vault login is named "Android signing key: pdf" and its password field has the
`<password>|<base64 jks>` shape.

## Publishing to the store

From a clone of this repo's parent directory (the app store repo):

    python3 store-src/publish.py out/pdf.apk \
      --name "قارئ PDF" --desc "..." --notes "..." \
      --repo <clone> --base-url https://raw.githubusercontent.com/ytprime2026iphone15-bit/apps/main
    git add -A && git commit -m "..." && git push

Store rules: same package name and same signing key forever, `versionCode` must
always rise, and the store pins the certificate. A build signed with another key
will not install over an older one.

## Tests

`harness/` holds desktop tests that compile the *real* math classes against a tiny
`android.graphics.Bitmap` shim, so they test shipping code rather than a copy:

    javac -d /tmp/t harness/shim/android/graphics/Bitmap.java \
          src/com/mohamed/pdf/QuadCrop.java harness/ScanTest.java
    java -cp /tmp/t ScanTest

`ScanTest` checks the perspective crop (identity, rectangle, skewed-photo round trip,
paper whitening) and prints timings. `GeoTest` does the same for the export geometry
(rotations and crop box).
