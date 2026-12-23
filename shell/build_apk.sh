#!/bin/bash
# Builds the full APK. The 372 MB of page assets and the native sherpa libs are
# taken from the published APK itself (the exact bytes the user already has),
# so nothing large has to live in a repository.
set -e
SDK=${ANDROID_HOME:-$HOME/tools/sdk}
BT=$SDK/build-tools/34.0.0
PLAT=$SDK/platforms/android-34/android.jar
export JAVA_HOME=${JAVA_HOME:-$HOME/tools/jdk-17.0.21.1+2}
export PATH=$JAVA_HOME/bin:$PATH
KOTLINC=${KOTLINC:-$HOME/tools/kotlinc/bin/kotlinc}
KSTD="$(dirname "$KOTLINC")/../lib/kotlin-stdlib.jar"
SRC_APK=${1:?usage: build_apk.sh <published.apk> [out.apk]}
OUT=${2:-build/mushaf-core.apk}
VER=${VER:-400}
# Resolve paths before moving, so a relative argument works from any directory.
case "$SRC_APK" in /*) ;; *) SRC_APK="$PWD/$SRC_APK" ;; esac
case "$OUT" in /*) ;; *) OUT="$PWD/$OUT" ;; esac
cd "$(dirname "$0")"
echo "published apk: $SRC_APK"
echo "output: $OUT"
[ -f "$SRC_APK" ] || { echo "FAIL: published apk not found at $SRC_APK"; exit 1; }

rm -rf build && mkdir -p build/{flats,gen,rclasses,classes,dex,apk}
echo "--- assets and native libs from the published APK"
unzip -q -o "$SRC_APK" 'assets/*' -d build/apk
unzip -q -o "$SRC_APK" 'lib/arm64-v8a/*' -d build/apk
ls build/apk/lib/arm64-v8a | head
echo "assets files: $(find build/apk/assets -type f | wc -l)"

echo "--- the Rust core"
cp ../target/aarch64-linux-android/release/libmushaf_core_jni.so build/apk/lib/arm64-v8a/ || true
if [ ! -f build/apk/lib/arm64-v8a/libmushaf_core_jni.so ]; then
  echo "FAIL: libmushaf_core_jni.so missing (build it first)"; exit 1
fi

echo "--- aapt2"
"$BT/aapt2" compile --dir src/main/res -o build/flats
sed -E "s/android:versionCode=\"[0-9]+\"/android:versionCode=\"$VER\"/; s/android:versionName=\"[0-9]+\"/android:versionName=\"$VER\"/" \
  src/main/AndroidManifest.xml > build/AndroidManifest.xml
"$BT/aapt2" link -o build/unsigned.apk -I "$PLAT" --manifest build/AndroidManifest.xml \
  -A build/apk/assets --min-sdk-version 24 --target-sdk-version 34 --java build/gen \
  --custom-package com.mushaf.reader $(find build/flats -name '*.flat')

echo "--- java"
javac -source 8 -target 8 -nowarn -classpath "$PLAT" -d build/rclasses $(find build/gen -name 'R.java')
javac -source 8 -target 8 -nowarn -encoding UTF-8 -classpath "$PLAT" -d build/rclasses \
  $(find src/main/java/com/mushaf/reader/core -name '*.java')
javac -source 8 -target 8 -nowarn -classpath "$PLAT" -d build/rclasses \
  $(find src/main/java/fi/harism/curl -name '*.java')

echo "--- kotlinc"
"$KOTLINC" -J-Xmx4g src/main/java/com/mushaf/reader/*.kt src/main/java/com/k2fsa/sherpa/onnx/*.kt \
  -classpath "$PLAT:build/rclasses" -jvm-target 1.8 -nowarn -d build/classes

echo "--- d8"
"$BT/d8" --release --lib "$PLAT" --min-api 24 --output build/dex \
  $(find build/classes -name '*.class') $(find build/rclasses -name '*.class') "$KSTD"
(cd build/dex && zip -q -X ../unsigned.apk classes.dex)

echo "--- native libs into the apk"
(cd build/apk && zip -q -X -r ../unsigned.apk lib)

echo "--- align"
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
mkdir -p "$(dirname "$OUT")"
if [ "${SIGN:-0}" != "1" ]; then
  # Unsigned on purpose: the real release key stays on the build machine and
  # signs the APK after it comes back, so the update installs over the old one.
  cp build/aligned.apk "$OUT"
  "$BT/aapt2" dump badging "$OUT" 2>/dev/null | head -2
  unzip -l "$OUT" | grep -E 'lib/arm64-v8a/libmushaf_core_jni' | head -2
  ls -l "$OUT"; echo "DONE (unsigned) $OUT"
  exit 0
fi
if [ ! -f build/test.keystore ]; then
  keytool -genkeypair -keystore build/test.keystore -alias mushaf -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass mushaf123 -keypass mushaf123 \
    -dname "CN=Mushaf Core Test, O=Mushaf, C=EG" >/dev/null 2>&1
fi
mkdir -p "$(dirname "$OUT")"
"$BT/apksigner" sign --ks build/test.keystore --ks-pass pass:mushaf123 \
  --key-pass pass:mushaf123 --ks-key-alias mushaf --out "$OUT" build/aligned.apk
"$BT/apksigner" verify "$OUT" && echo "SIG OK"
"$BT/aapt2" dump badging "$OUT" 2>/dev/null | head -2
unzip -l "$OUT" | grep -E 'lib/arm64-v8a/(libmushaf_core_jni|libsherpa)' | head -4
ls -l "$OUT"; echo "DONE $OUT"
