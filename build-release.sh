#!/usr/bin/env bash
# Build release z minifikacją R8 (bez Gradle).
# Podpis release TYLKO z kluczem twórcy podanym przez zmienne środowiskowe:
#   RELEASE_KEYSTORE=/sciezka/klucz.jks RELEASE_KS_PASS=... RELEASE_KEY_ALIAS=... RELEASE_KEY_PASS=...
# Bez nich powstaje niepodpisany APK (do weryfikacji minifikacji), którego
# NIE da się opublikować ani zainstalować jako aktualizacji wersji debug.
# Do Google Play docelowo potrzebny jest AAB (Android App Bundle) — patrz GOOGLE_PLAY.md.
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
OUT="$PWD/build/release"
rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/gen"

"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/app-unsigned.apk" -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml --java "$OUT/gen" \
  --min-sdk-version 26 --target-sdk-version 36 "$OUT/res.zip"
find src "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac --release 8 -encoding UTF-8 -classpath "$ANDROID_JAR" \
  -d "$OUT/classes" @"$OUT/sources.txt"
# R8: minifikacja + optymalizacja, wynik od razu jako classes.dex
"$JAVA_HOME/bin/java" -cp "$BT/lib/d8.jar" com.android.tools.r8.R8 \
  --release --min-api 26 --lib "$ANDROID_JAR" \
  --pg-conf proguard-rules.pro --output "$OUT" \
  $(find "$OUT/classes" -name '*.class')
cd "$OUT" && zip -q app-unsigned.apk classes.dex && cd ..
"$BT/zipalign" -f 4 "$OUT/app-unsigned.apk" "$OUT/app-aligned.apk"
if [ -n "${RELEASE_KEYSTORE:-}" ]; then
  "$BT/apksigner" sign --ks "$RELEASE_KEYSTORE" \
    --ks-pass "pass:${RELEASE_KS_PASS:?}" \
    --ks-key-alias "${RELEASE_KEY_ALIAS:?}" \
    --key-pass "pass:${RELEASE_KEY_PASS:?}" \
    --out "$OUT/Wiadomosci-release.apk" "$OUT/app-aligned.apk"
  "$BT/apksigner" verify --verbose "$OUT/Wiadomosci-release.apk"
  ls -lh "$OUT/Wiadomosci-release.apk"
else
  cp "$OUT/app-aligned.apk" "$OUT/Wiadomosci-release-unsigned.apk"
  echo "UWAGA: brak RELEASE_KEYSTORE — powstał tylko niepodpisany APK z minifikacją:"
  ls -lh "$OUT/Wiadomosci-release-unsigned.apk"
fi
