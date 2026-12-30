# Wiadomości

**[English version](README.en.md)**

Darmowa aplikacja do obsługi SMS-ów i MMS-ów na Androida — pełny
zamiennik systemowej aplikacji Wiadomości. Bez reklam i mikropłatności,
darmowa i taka zostanie — do końca.

- Wersja: **0.32.0**
- Android 8.0+ (API 26), target API 36 (Android 16), zoptymalizowana
  pod telefony średniej i wysokiej półki z Androidem 15+
- Budowanie: Gradle + AndroidX, RecyclerView, Jetpack Compose
  (wybrane ekrany), Java i Kotlin

## Funkcje

- Wysyłanie i odbieranie SMS oraz MMS (zdjęcia, animowane GIF/WebP,
  wideo, wiadomości głosowe, pliki PDF/vCard/TXT/CSV/ZIP), MMS grupowe,
  dual SIM z wyborem karty, limity operatora, wybór jakości MMS.
- Rozmowy w formie kart jak w przeglądarce, podpowiedzi odbiorcy,
  wyszukiwarka globalna i w rozmowie, separator nowych wiadomości,
  awatary kontaktów.
- Powiadomienia z szybką odpowiedzią i akcjami, ustawienia per rozmowa,
  baner heads-up do włączenia/wyłączenia, licznik na ikonie.
- Wysyłka z opóźnieniem (do 30 s) i zaplanowane wiadomości,
  przypomnienia o nieodpisanej rozmowie, szybkie szablony, gesty,
  archiwum, blokowanie, kosz z cofaniem usuwania.
- Filtr spamu (słowa kluczowe, nieznane numery) z widokiem „Spam”,
  karta kodu OTP z kopiowaniem, ostrzeżenia o linkach od nieznanych
  nadawców, klikalne linki z małym podglądem (tylko HTTPS, opcjonalny).
- Automatyczna kopia zapasowa SMS+MMS, opcjonalnie szyfrowana hasłem
  (AES-256-GCM), eksport rozmowy do TXT/PDF ze zdjęciami.
- Cytowane odpowiedzi, kopiowanie fragmentu, reakcje iOS na dymku,
  auto-odpowiedź, czytanie na głos i dyktowanie, notatka do siebie,
  klawiatura incognito.

## Wygląd

- Dwa style: **Klasyczny** i **Soft UI**, podgląd stylu na żywo,
  gęstość interfejsu Zwarty/Wygodny, tryb AMOLED.
- 12 motywów kolorystycznych i własny kolor — **bez różu i fioletu**;
  kolor, tło (wzory, gradienty, zdjęcie) osobne dla rozmowy.
- Ikona aplikacji do wyboru: niebieska albo bursztynowa.
- Tryb jasny/ciemny zgodny z systemem, wyłącznie czcionka systemowa,
  skalowanie do ustawień systemowych, układ dwukolumnowy na szerokie
  ekrany.

## Prywatność

Wiadomości zostają na telefonie. Aplikacja nie ma własnego serwera,
analityki ani reklam. Internet służy wyłącznie do wysyłki i pobierania
MMS przez serwer operatora (MMSC) oraz — opcjonalnie — do pobierania
podglądów linków. Szczegóły: [PRIVACY_POLICY.md](PRIVACY_POLICY.md).

## Budowanie

Wymagania: JDK 17 i Android SDK.

```bash
./gradlew assembleDebug
./gradlew jvmTests
```

Podpis release: własny keystore poza repozytorium, konfiguracja według
`release.properties.example`; hasła wyłącznie ze zmiennych środowiska.

## Twórcy

Pomysłodawca: **Cewski**. Stworzona przy pomocy Muse od Meta oraz
ChatGPT. Instagram: [@cewski_](https://www.instagram.com/cewski_/)

## Licencja

MIT — zobacz [LICENSE](LICENSE).
