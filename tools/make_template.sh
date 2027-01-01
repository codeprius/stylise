#!/bin/sh
# Builds web/template.apk: a blank watch face whose files the app swaps out on the phone.
set -e; cd "$(dirname "$0")/.."; mkdir -p build
python3 tools/make_slots.py
aapt2 compile --dir template/res -o build/t.zip
aapt2 link -o build/t.apk -I "${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}" --manifest template/AndroidManifest.xml --min-sdk-version 36 --target-sdk-version 36 --version-code 1 --version-name 1.0 build/t.zip
python3 - <<'P'
import zipfile
a=zipfile.ZipFile("build/t.apk"); b=zipfile.ZipFile("web/template.apk","w",zipfile.ZIP_STORED)
for i in a.infolist(): b.writestr(zipfile.ZipInfo(i.filename,(1980,1,1,0,0,0)),a.read(i.filename))
P
