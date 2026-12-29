#!/usr/bin/env bash
# Budowanie APK bez Gradle: aapt2 + javac + d8 + zipalign + apksigner.
set -euo pipefail
cd "$(dirname "$0")"

# Wymaga JDK 17 (JAVA_HOME) i Android SDK (ANDROID_HOME lub ANDROID_SDK_ROOT)
# z build-tools 36.0.0 i platformą android-36. Lokalne tools/ też działa.
if [ -z "${JAVA_HOME:-}" ] && ls -d tools/jdk-17* >/dev/null 2>&1; then
  export JAVA_HOME="$PWD/$(ls -d tools/jdk-17* | head -1)"
fi
export PATH="${JAVA_HOME:+$JAVA_HOME/bin:}$PATH"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$PWD/tools/android-sdk}}"
BT="$SDK/build-tools/36.0.0"
ANDROID_JAR="$SDK/platforms/android-36/android.jar"
OUT="$PWD/build"
rm -rf "$OUT/classes" "$OUT/gen" "$OUT/res.zip" "$OUT/app-unsigned.apk" \
       "$OUT/app-aligned.apk" "$OUT/classes.dex"
mkdir -p "$OUT/classes" "$OUT/gen"

echo "== aapt2 compile =="
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"

echo "== aapt2 link =="
"$BT/aapt2" link -o "$OUT/app-unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --java "$OUT/gen" \
  --min-sdk-version 26 --target-sdk-version 36 \
  "$OUT/res.zip"

echo "== javac =="
find src "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 \
  -classpath "$ANDROID_JAR" \
  -d "$OUT/classes" @"$OUT/sources.txt"

echo "== d8 =="
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$OUT" \
  $(find "$OUT/classes" -name '*.class')

echo "== pakowanie dex =="
cd "$OUT"
zip -q app-unsigned.apk classes.dex
cd ..

echo "== zipalign =="
"$BT/zipalign" -f 4 "$OUT/app-unsigned.apk" "$OUT/app-aligned.apk"

if [ ! -f "$OUT/debug.keystore" ]; then
  echo "== generowanie klucza debug =="
  "$JAVA_HOME/bin/keytool" -genkeypair -v \
    -keystore "$OUT/debug.keystore" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null
fi

echo "== apksigner =="
"$BT/apksigner" sign --ks "$OUT/debug.keystore" \
  --ks-pass pass:android --key-pass pass:android \
  --out "$OUT/Wiadomosci-v0.15.2.apk" "$OUT/app-aligned.apk"

echo "== weryfikacja =="
"$BT/apksigner" verify --verbose "$OUT/Wiadomosci-v0.15.2.apk"
"$BT/aapt2" dump badging "$OUT/Wiadomosci-v0.15.2.apk" | head -30
ls -lh "$OUT/Wiadomosci-v0.15.2.apk"
