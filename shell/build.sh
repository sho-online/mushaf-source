#!/bin/bash
# Compiles the Kotlin shell against the real Android SDK. Assets are not needed
# for a compile check, so this runs without the 372 MB page tree.
set -e
SDK=${ANDROID_HOME:-$HOME/tools/sdk}
BT=$SDK/build-tools/34.0.0
PLAT=$SDK/platforms/android-34/android.jar
export JAVA_HOME=${JAVA_HOME:-$HOME/tools/jdk-17.0.21.1+2}
export PATH=$JAVA_HOME/bin:$PATH
KOTLINC=${KOTLINC:-$HOME/tools/kotlinc/bin/kotlinc}
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/{flats,gen,rclasses,classes,dex}
echo "--- aapt2"
"$BT/aapt2" compile --dir src/main/res -o build/flats
"$BT/aapt2" link -o build/shell-unsigned.apk -I "$PLAT" --manifest src/main/AndroidManifest.xml \
  --min-sdk-version 24 --target-sdk-version 34 --java build/gen \
  --custom-package com.mushaf.reader $(find build/flats -name '*.flat')
echo "--- R + bridge java"
javac -source 8 -target 8 -nowarn -classpath "$PLAT" -d build/rclasses $(find build/gen -name 'R.java')
javac -source 8 -target 8 -nowarn -encoding UTF-8 -classpath "$PLAT" -d build/rclasses \
  $(find src/main/java/com/mushaf/reader/core -name '*.java')
javac -source 8 -target 8 -nowarn -classpath "$PLAT" -d build/rclasses \
  $(find src/main/java/fi/harism/curl -name '*.java')
echo "--- kotlinc (the real check)"
"$KOTLINC" -J-Xmx3g src/main/java/com/mushaf/reader/*.kt src/main/java/com/k2fsa/sherpa/onnx/*.kt \
  -classpath "$PLAT:build/rclasses" -jvm-target 1.8 -nowarn -d build/classes
echo "--- d8"
"$BT/d8" --release --lib "$PLAT" --min-api 24 --output build/dex \
  $(find build/classes -name '*.class') $(find build/rclasses -name '*.class') "$(dirname "$KOTLINC")/../lib/kotlin-stdlib.jar"
(cd build/dex && zip -q -X ../shell-unsigned.apk classes.dex)
echo "OK: shell compiled"
