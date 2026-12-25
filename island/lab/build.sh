#!/bin/bash
# Bangun island-lab.apk tanpa Gradle. Butuh ANDROID_HOME (platform + build-tools) dan JDK 17+.
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:?}"
BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
JAR="$(ls -d "$SDK"/platforms/android-*/android.jar | sort -V | tail -1)"
rm -rf build && mkdir -p build/classes build/dex
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/raw.apk -I "$JAR" --manifest AndroidManifest.xml --java build/gen --min-sdk-version 28 --target-sdk-version 35 --version-code 1 --version-name 1.0 build/res.zip
javac -nowarn -Xlint:-options --release 17 -cp "$JAR" -d build/classes $(find build/gen src -name '*.java')
"$BT/d8" --release --lib "$JAR" --min-api 28 --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q ../raw.apk classes.dex)
"$BT/zipalign" -f -p 4 build/raw.apk build/aligned.apk
"$BT/apksigner" sign --ks ../../app/debug.keystore --ks-pass pass:android --key-pass pass:android --out build/island-lab.apk build/aligned.apk
"$BT/apksigner" verify build/island-lab.apk && ls -la build/island-lab.apk
