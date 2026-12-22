#!/bin/bash
set -e
SDK=${ANDROID_HOME:-$HOME/tools/sdk}
BT=$SDK/build-tools/34.0.0
PLAT=$SDK/platforms/android-34/android.jar
export JAVA_HOME=${JAVA_HOME:-$HOME/tools/jdk-17.0.21.1+2}
export PATH=$JAVA_HOME/bin:$PATH
cd "$(dirname "$0")"
rm -rf build gen classes
mkdir -p build gen classes build/dex
$BT/aapt2 link -o build/probe-unsigned.apk -I "$PLAT" \
    -A assets --manifest AndroidManifest.xml --java gen --auto-add-overlay \
    --min-sdk-version 24 --target-sdk-version 34
find java gen -name '*.java' > /tmp/probe-src.txt
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$PLAT" -classpath "$PLAT" -d classes @/tmp/probe-src.txt 2>&1 | grep -v '^Note:' || true
find classes -name '*.class' > /tmp/probe-classes.txt
$BT/d8 --lib "$PLAT" --min-api 24 --output build/dex $(cat /tmp/probe-classes.txt)
cp build/probe-unsigned.apk build/probe-dex.apk
(cd build/dex && zip -q -X ../probe-dex.apk classes.dex)
rm -rf build/stage && mkdir -p build/stage
for abi in arm64-v8a x86_64; do
  # only pack the ABIs that were actually built (CI builds x86_64 for the emulator)
  [ -f "jniLibs/$abi/libmushaf_core_jni.so" ] || continue
  mkdir -p "build/stage/lib/$abi"
  cp "jniLibs/$abi/libmushaf_core_jni.so" "build/stage/lib/$abi/"
done
(cd build/stage && zip -q -X -r ../probe-dex.apk lib)
unzip -l build/probe-dex.apk | grep -E "lib/.*\.so" || { echo "no native libs"; exit 1; }
$BT/zipalign -f -p 4 build/probe-dex.apk build/probe-aligned.apk
KS=$HOME/mushaf/android/key.jks
if [ ! -f "$KS" ]; then
  KS=build/probe.keystore
  [ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -alias mushaf -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass mushaf123 -keypass mushaf123 \
    -dname "CN=Mushaf Probe, O=Mushaf, C=EG" >/dev/null 2>&1
fi
$BT/apksigner sign --ks "$KS" --ks-pass pass:mushaf123 \
  --key-pass pass:mushaf123 --ks-key-alias mushaf --out build/probe.apk build/probe-aligned.apk
$BT/apksigner verify build/probe.apk && echo "SIG OK"
$BT/aapt2 dump badging build/probe.apk 2>/dev/null | head -2
ls -l build/probe.apk
