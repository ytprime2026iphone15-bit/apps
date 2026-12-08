#!/bin/bash
# Build + sign the PDF app. Output: out/pdf.apk next to this script.
#
# KSPASS_FILE must point at a file holding "<keystore password>|<base64 of pdf.jks>"
# (see README.md). Every toolchain path can be overridden with an env var.
set -e

HERE="$(cd "$(dirname "$0")" && pwd)"
export JAVA_HOME="${JAVA_HOME:-/tmp/jdkdl/jdk-17.0.21.1+2}"
export PATH="$JAVA_HOME/bin:$PATH"
BT="${BT:-/tmp/sdk/android-14}"              # Android build-tools 34.0.0: aapt2, d8, zipalign, apksigner
AJ="${AJ:-/tmp/sdk/android-35/android.jar}"  # android.jar for platform 35
PB="${PB:-/tmp/sdk/pdfbox/classes.jar}"      # pdfbox-android jar
PBA="${PBA:-/tmp/sdk/pdfbox/assets}"         # pdfbox-android assets directory
KS="${KS:-$HERE/pdf.jks}"

cd "$HERE"
rm -rf out gen cls
mkdir -p out gen cls
"$BT/aapt2" compile --dir res -o out/res.zip
"$BT/aapt2" link -I "$AJ" --manifest AndroidManifest.xml -o out/base.apk --java gen -A "$PBA" out/res.zip
javac -encoding UTF-8 -source 8 -target 8 -nowarn -cp "$AJ:$PB" -d cls $(find src gen -name '*.java')
"$BT/d8" --lib "$AJ" --min-api 29 --release --output out $(find cls -name '*.class') "$PB"
cd out
cp base.apk unsigned.apk
zip -q unsigned.apk classes.dex
"$BT/zipalign" -f 4 unsigned.apk aligned.apk
cd ..

if [ -z "$KSPASS_FILE" ]; then
  echo "set KSPASS_FILE to a file holding <password>|<base64 jks>"
  exit 1
fi
if [ ! -f "$KS" ]; then
  mkdir -p "$(dirname "$KS")"
  cut -d"|" -f2 "$KSPASS_FILE" | base64 -d > "$KS"
  echo "restored keystore to $KS from the vault blob"
fi
PW=$(cut -d"|" -f1 "$KSPASS_FILE")
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:"$PW" --key-pass pass:"$PW" --ks-key-alias k --out out/pdf.apk out/aligned.apk
"$BT/apksigner" verify --print-certs out/pdf.apk | grep -E "SHA-256 digest|certificate DN"
"$BT/aapt2" dump badging out/pdf.apk | head -3
ls -la out/pdf.apk
