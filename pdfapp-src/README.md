# قارئ PDF — source for the com.mohamed.pdf app

Android PDF viewer/annotator with a camera document scanner. Pure framework code
(no AndroidX, no Gradle): a plain `javac` + `aapt2` + `d8` + `apksigner` build.

Package `com.mohamed.pdf`. Current published build: **versionCode 8, versionName 1.7**
(signing cert `76dbcbdb68f3…`).

v1.7 adds two annotation tools: a whiteout box (`Annotation.WHITE`, drag a box, it is filled
paper white in the export) and image insertion (`Annotation.IMAGE`, pick a picture, drag the
box it goes into, proportions kept). Both are ordinary annotations, so undo, erase and the
saved annotation file work on them, and both are drawn by the vector and raster export paths.
Inserted pictures are copied to `getFilesDir()/imgs`, not the cache, so a saved annotation
still finds its picture later.

v1.6 adds a read-only viewer for .docx, .xlsx and plain text (`Office.java` + `TextDocActivity`),
so the app opens more than PDFs. `Office` is plain JDK + SAX, no Android types, and
`harness/OfficeTest.java` builds a small docx/xlsx with java.util.zip and checks what comes back:

    javac -d /tmp/ot src/com/mohamed/pdf/Office.java harness/OfficeTest.java && java -cp /tmp/ot OfficeTest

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

## Rebuilding the toolchain on a fresh machine

The build box is disposable, so this is how to get the four pieces back (all public):

    mkdir -p /tmp/sdk /tmp/dl && cd /tmp/dl
    curl -sSL -o jdk17.tar.gz "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse"
    mkdir -p /tmp/sdk/jdk && tar xzf jdk17.tar.gz -C /tmp/sdk/jdk --strip-components=1
    curl -sSL -o bt34.zip "https://dl.google.com/android/repository/build-tools_r34-linux.zip"
    unzip -q bt34.zip -d /tmp/sdk/bt                        # -> /tmp/sdk/bt/android-14
    curl -sSL -o plat.zip "https://dl.google.com/android/repository/platform-35_r01.zip"
    unzip -q plat.zip -d /tmp/sdk/plat                      # -> /tmp/sdk/plat/android-35/android.jar
    curl -sSL -o pdfbox.aar "https://repo1.maven.org/maven2/com/tom-roush/pdfbox-android/2.0.27.0/pdfbox-android-2.0.27.0.aar"
    unzip -q pdfbox.aar classes.jar 'assets/*' -d /tmp/sdk/pdfbox

`store-src/publish.py` has build-tools hardcoded at `/tmp/b/sdk/build-tools/34.0.0`, so
symlink it before publishing:

    mkdir -p /tmp/b/sdk/build-tools && ln -sfn /tmp/sdk/bt/android-14 /tmp/b/sdk/build-tools/34.0.0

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
