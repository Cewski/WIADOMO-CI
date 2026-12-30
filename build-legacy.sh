#!/usr/bin/env bash
# LEGACY (v0.23.0 i wcześniej): budowanie APK bez Gradle.
# Od v0.24.0 aplikacja używa AndroidX/RecyclerView/Compose,
# więc ten skrypt NIE zbuduje bieżących źródeł — służy tylko
# jako historyczne porównanie. Bieżący build: ./build.sh
# Budowanie APK bez Gradle: aapt2 + javac + d8 + zipalign + apksigner.
#
# Podpis: jeśli skonfigurowano klucz release Cewskiego (zmienne środowiskowe
# RELEASE_KEYSTORE/RELEASE_KEY_ALIAS/RELEASE_KS_PASS/RELEASE_KEY_PASS albo
# plik ~/.config/wiadomosci/release.properties z keystore+keyAlias poza
# repo — szczegóły w signing-common.sh), APK jest podpisywany tym kluczem
# (schematy v2+v3). Bez konfiguracji powstaje APK podpisany kluczem DEBUG
# z wyraźnym ostrzeżeniem — taki APK nie nadaje się do publikacji.
# Wersja w nazwie pliku: versionName z AndroidManifest.xml
# (nadpisywalna zmienną VERSION), np. Wiadomosci.apk.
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
OUT="$PWD/build"
VERSION="$(wiadomosci_version)"
if [ -z "$VERSION" ]; then
  echo "BŁĄD: nie udało się odczytać versionName z AndroidManifest.xml" >&2
  exit 1
fi
APK="$OUT/Wiadomosci.apk"
# Konfigurację podpisu sprawdzamy od razu (fail fast, prompt o hasła
# przed długą kompilacją), a nie dopiero przy apksigner.
resolve_release_signing
if [ "$SIGN_MODE" = "release" ]; then
  ensure_release_passwords
fi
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

echo "== apksigner =="
if [ "$SIGN_MODE" = "release" ]; then
  echo "Podpis RELEASE kluczem: $RELEASE_KEYSTORE (alias: $RELEASE_KEY_ALIAS), schematy v2+v3."
  sign_apk_release "$OUT/app-aligned.apk" "$APK"
else
  echo "!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!"
  echo "!! UWAGA: brak konfiguracji klucza release — APK podpisany   !!"
  echo "!! kluczem DEBUG. Nie publikuj go i nie instaluj jako        !!"
  echo "!! aktualizacji wersji release. Aby podpisać kluczem Cewskiego, !!"
  echo "!! ustaw RELEASE_KEYSTORE/RELEASE_KEY_ALIAS (+ hasła przez   !!"
  echo "!! RELEASE_KS_PASS/RELEASE_KEY_PASS) albo utwórz poza repo   !!"
  echo "!! ~/.config/wiadomosci/release.properties (keystore,        !!"
  echo "!! keyAlias). Szczegóły: signing-common.sh                   !!"
  echo "!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!"
  sign_apk_debug "$OUT/debug.keystore" "$OUT/app-aligned.apk" "$APK"
fi

echo "== weryfikacja =="
"$BT/apksigner" verify --verbose "$APK"
"$BT/aapt2" dump badging "$APK" | sed -n '1,30p'
ls -lh "$APK"
