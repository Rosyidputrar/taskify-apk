#!/bin/bash
set -euo pipefail
export JAVA_HOME=$HOME/workspace/tools/jdk-21.0.13.1+2
export PATH=$JAVA_HOME/bin:$PATH
SDK=$HOME/workspace/tools/android-sdk
AAPT2=$SDK/android-15/aapt2
D8=$SDK/android-15/d8
ZIPALIGN=$SDK/android-15/zipalign
APKSIGNER=$SDK/android-15/apksigner
ANDROID_JAR=$SDK/android-35/android.jar
KOTLINC=$HOME/workspace/tools/kotlinc/bin/kotlinc
STDLIB=$HOME/workspace/tools/kotlinc/lib/kotlin-stdlib.jar
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/res build/classes build/dex
$AAPT2 compile --dir res -o build/res.zip
$AAPT2 link -o build/unsigned.apk -I "$ANDROID_JAR" --manifest AndroidManifest.xml \
  --java build/gen --min-sdk-version 26 --target-sdk-version 35 \
  --version-code 2 --version-name 1.1 build/res.zip
$KOTLINC -classpath "$ANDROID_JAR" -d build/classes \
  build/gen/id/rosyid/islandtest/R.java \
  src/id/rosyid/islandtest/Focus.kt \
  src/id/rosyid/islandtest/IslandService.kt \
  src/id/rosyid/islandtest/MainActivity.kt
$D8 --lib "$ANDROID_JAR" --min-api 26 --output build/dex \
  $(find build/classes -name '*.class') "$STDLIB"
cd build && zip -q unsigned.apk -j dex/classes.dex && cd ..
$ZIPALIGN -f -p 4 build/unsigned.apk build/aligned.apk
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Island Test,O=Rosyid,C=ID" >/dev/null 2>&1
fi
$APKSIGNER sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --out island-test.apk build/aligned.apk
$APKSIGNER verify --verbose island-test.apk | head -5
ls -la island-test.apk
sha256sum island-test.apk
