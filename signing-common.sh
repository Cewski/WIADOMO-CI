# Wspólna logika podpisu dla build.sh, build-release.sh
# i skryptów legacy (źródło: source). Gradle (build.gradle.kts)
# czyta tę samą konfigurację samodzielnie.
#
# Podpis release pochodzi WYŁĄCZNIE z klucza Cewskiego spoza repozytorium:
#   1. zmienne środowiskowe: RELEASE_KEYSTORE, RELEASE_KEY_ALIAS,
#      RELEASE_KS_PASS, RELEASE_KEY_PASS, albo
#   2. plik konfiguracyjny poza repo (domyślnie
#      ~/.config/wiadomosci/release.properties, ścieżkę można nadpisać
#      zmienną WIADOMOSCI_RELEASE_PROPERTIES) z kluczami:
#          keystore=/sciezka/do/klucza.jks
#          keyAlias=nazwa-aliasu
#      Plik NIE może zawierać haseł — wpisy z hasłami są ignorowane
#      z ostrzeżeniem. Hasła podaje się tylko przez zmienne środowiskowe
#      albo interaktywnie (prompt bez echa) i nigdy nie trafiają do repo
#      ani do listy argumentów procesu (apksigner dostaje je przez env:).
#
# Po wywołaniu resolve_release_signing:
#   SIGN_MODE=release  — skonfigurowano keystore+alias (pliki istnieją),
#   SIGN_MODE=none     — brak konfiguracji; wywołujący decyduje o fallbacku
#                        (build.sh: debug z ostrzeżeniem,
#                         build-release.sh: niepodpisany APK z ostrzeżeniem;
#                         tak samo skrypty legacy).
# Błędna konfiguracja (np. wskazany keystore nie istnieje) kończy build
# błędem — nigdy cichym przejściem na podpis debug.

# Wersja aplikacji: nadpisywalna zmienną VERSION, domyślnie versionName
# z AndroidManifest.xml (jedno źródło prawdy; nazwa APK idzie za manifestem).
wiadomosci_version() {
    if [ -n "${VERSION:-}" ]; then
        printf '%s\n' "$VERSION"
    else
        sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' \
            AndroidManifest.xml | head -1
    fi
}

resolve_release_signing() {
    SIGN_MODE=none
    local props="${WIADOMOSCI_RELEASE_PROPERTIES:-$HOME/.config/wiadomosci/release.properties}"
    local file_keystore="" file_alias=""
    if [ -f "$props" ]; then
        local line key value
        while IFS= read -r line || [ -n "$line" ]; do
            # Pomijamy komentarze i puste linie; plik parsujemy ręcznie,
            # nigdy przez source (to nie jest skrypt).
            case "$line" in ''|'#'*|';'*) continue ;; esac
            key="${line%%=*}"
            value="${line#*=}"
            key="$(printf '%s' "$key" | tr -d ' \t\r')"
            value="$(printf '%s' "$value" | sed 's/^[ \t]*//; s/[ \t\r]*$//')"
            case "$key" in
                keystore|storeFile) file_keystore="$value" ;;
                keyAlias|alias)     file_alias="$value" ;;
                *pass*|*Pass*|*password*|*Password*)
                    echo "OSTRZEŻENIE: $props zawiera wpis '$key' — hasła" \
                         "w pliku konfiguracyjnym są ignorowane." \
                         "Podaj hasła przez zmienne środowiskowe" \
                         "RELEASE_KS_PASS / RELEASE_KEY_PASS albo" \
                         "interaktywnie. Usuń hasło z pliku." >&2
                    ;;
                *)
                    echo "OSTRZEŻENIE: nieznany klucz '$key' w $props" \
                         "(dozwolone: keystore, keyAlias) — ignoruję." >&2
                    ;;
            esac
        done < "$props"
    fi
    # Zmienne środowiskowe mają pierwszeństwo przed plikiem.
    RELEASE_KEYSTORE="${RELEASE_KEYSTORE:-$file_keystore}"
    RELEASE_KEY_ALIAS="${RELEASE_KEY_ALIAS:-$file_alias}"
    # Rozwinięcie ~/ na początku ścieżki z pliku konfiguracyjnego.
    case "$RELEASE_KEYSTORE" in
        '~/'*) RELEASE_KEYSTORE="$HOME/${RELEASE_KEYSTORE#'~/'}" ;;
    esac
    export RELEASE_KEYSTORE RELEASE_KEY_ALIAS
    if [ -z "$RELEASE_KEYSTORE" ] && [ -z "$RELEASE_KEY_ALIAS" ]; then
        return 0
    fi
    if [ -z "$RELEASE_KEYSTORE" ] || [ -z "$RELEASE_KEY_ALIAS" ]; then
        echo "BŁĄD: niepełna konfiguracja podpisu release — potrzebne są" \
             "i keystore, i alias (RELEASE_KEYSTORE + RELEASE_KEY_ALIAS" \
             "albo keystore + keyAlias w $props)." >&2
        return 1
    fi
    if [ ! -f "$RELEASE_KEYSTORE" ]; then
        echo "BŁĄD: keystore release nie istnieje: $RELEASE_KEYSTORE" >&2
        return 1
    fi
    SIGN_MODE=release
}

# Hasła: ze środowiska, a w terminalu interaktywnym — prompt bez echa.
# Zwraca błąd, gdy haseł brak i nie ma jak o nie zapytać.
ensure_release_passwords() {
    if [ -z "${RELEASE_KS_PASS:-}" ] && [ -t 0 ]; then
        read -rsp "Hasło keystore release: " RELEASE_KS_PASS; echo
    fi
    if [ -z "${RELEASE_KEY_PASS:-}" ] && [ -t 0 ]; then
        read -rsp "Hasło klucza ($RELEASE_KEY_ALIAS): " RELEASE_KEY_PASS; echo
    fi
    if [ -z "${RELEASE_KS_PASS:-}" ] || [ -z "${RELEASE_KEY_PASS:-}" ]; then
        echo "BŁĄD: brak haseł podpisu release. Ustaw RELEASE_KS_PASS i" \
             "RELEASE_KEY_PASS w środowisku albo uruchom build" \
             "interaktywnie w terminalu. Haseł nie zapisujemy w repo" \
             "ani w pliku konfiguracyjnym." >&2
        return 1
    fi
    export RELEASE_KS_PASS RELEASE_KEY_PASS
}

# Podpis release: schematy v2 + v3 (minSdk 26 nie potrzebuje v1/JAR;
# v4 wyłączony, żeby nie powstawał plik .idsig).
# Hasła przez env: — nie widać ich w argumentach procesu.
# $1 = APK wejściowy (po zipalign), $2 = APK wyjściowy.
sign_apk_release() {
    "$BT/apksigner" sign \
        --ks "$RELEASE_KEYSTORE" \
        --ks-key-alias "$RELEASE_KEY_ALIAS" \
        --ks-pass env:RELEASE_KS_PASS \
        --key-pass env:RELEASE_KEY_PASS \
        --v1-signing-enabled false \
        --v2-signing-enabled true \
        --v3-signing-enabled true \
        --v4-signing-enabled false \
        --out "$2" "$1"
}

# Podpis debug (tylko do testów na telefonie Cewskiego; NIE do publikacji
# ani jako aktualizacja wersji podpisanej kluczem release).
# $1 = ścieżka debug.keystore, $2 = APK wejściowy, $3 = APK wyjściowy.
sign_apk_debug() {
    if [ ! -f "$1" ]; then
        echo "== generowanie klucza debug =="
        "$JAVA_HOME/bin/keytool" -genkeypair -v \
            -keystore "$1" -storepass android -keypass android \
            -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
            -dname "CN=Android Debug,O=Android,C=US" >/dev/null
    fi
    "$BT/apksigner" sign \
        --ks "$1" \
        --ks-pass pass:android --key-pass pass:android \
        --v1-signing-enabled false \
        --v2-signing-enabled true \
        --v3-signing-enabled true \
        --v4-signing-enabled false \
        --out "$3" "$2"
}
