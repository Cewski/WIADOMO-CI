#!/usr/bin/env bash
# LEGACY (v0.23.0 i wcześniej): build release z R8 bez Gradle.
# Od v0.24.0 (AndroidX/RecyclerView/Compose) nie zbuduje
# bieżących źródeł. Bieżący build: ./build-release-legacy.sh
# Build release z minifikacją R8 (bez Gradle).
# Podpis release TYLKO kluczem Cewskiego spoza repo — ta sama konfiguracja
# co w build.sh (signing-common.sh): zmienne środowiskowe
# RELEASE_KEYSTORE/RELEASE_KEY_ALIAS/RELEASE_KS_PASS/RELEASE_KEY_PASS
# albo plik ~/.config/wiadomosci/release.properties (keystore+keyAlias;
# hasła tylko ze środowiska albo interaktywnie, nigdy z pliku ani repo).
# Podpis schematami v2+v3. Bez konfiguracji klucza powstaje niepodpisany
# APK (do weryfikacji minifikacji), którego NIE da się opublikować ani
# zainstalować jako aktualizacji wersji debug.
# Nazwa pliku zawiera wersję z AndroidManifest.xml (zmienna VERSION
# nadpisuje): Wiadomosci-release.apk.
# Do Google Play docelowo potrzebny jest AAB (Android App Bundle) — patrz GOOGLE_PLAY.md.
set -euo pipefail
cd "$(dirname "$0")"
# shellcheck source=signing-common.sh
. ./signing-common.sh
JDK_DIR=$(ls -d tools/jdk-17* | head -1)
export JAVA_HOME="$PWD/$JDK_DIR"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="$PWD/tools/android-sdk"
BT="$SDK/build-tools/36.0.0"
ANDROID_JAR="$SDK/platforms/android-36/android.jar"
OUT="$PWD/build/release"
VERSION="$(wiadomosci_version)"
if [ -z "$VERSION" ]; then
  echo "BŁĄD: nie udało się odczytać versionName z AndroidManifest.xml" >&2
  exit 1
fi
# Konfigurację podpisu sprawdzamy od razu (fail fast, prompt o hasła
# przed długą kompilacją), a nie dopiero przy apksigner.
resolve_release_signing
if [ "$SIGN_MODE" = "release" ]; then
  ensure_release_passwords
fi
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
if [ "$SIGN_MODE" = "release" ]; then
  APK="$OUT/Wiadomosci-release.apk"
  echo "Podpis RELEASE kluczem: $RELEASE_KEYSTORE (alias: $RELEASE_KEY_ALIAS), schematy v2+v3."
  sign_apk_release "$OUT/app-aligned.apk" "$APK"
  "$BT/apksigner" verify --verbose "$APK"
  ls -lh "$APK"
else
  APK="$OUT/Wiadomosci-release-unsigned.apk"
  cp "$OUT/app-aligned.apk" "$APK"
  echo "!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!"
  echo "!! UWAGA: brak konfiguracji klucza release — powstał tylko   !!"
  echo "!! NIEPODPISANY APK z minifikacją (nie do publikacji).       !!"
  echo "!! Aby podpisać kluczem Cewskiego, ustaw RELEASE_KEYSTORE /     !!"
  echo "!! RELEASE_KEY_ALIAS (+ hasła RELEASE_KS_PASS /              !!"
  echo "!! RELEASE_KEY_PASS) albo utwórz poza repo                   !!"
  echo "!! ~/.config/wiadomosci/release.properties.                  !!"
  echo "!! Szczegóły: signing-common.sh                              !!"
  echo "!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!"
  ls -lh "$APK"
fi
