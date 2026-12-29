# Wiadomości

**[English version](README.en.md)**

Darmowa aplikacja do obsługi SMS-ów i MMS-ów na Androida — pełny
zamiennik systemowej aplikacji Wiadomości. Czysta Java i framework
Androida, bez bibliotek zewnętrznych i bez Gradle. Interfejs po polsku.

- Pakiet: `pl.piotr.wiadomosci`
- Wersja: 0.15.1
- Android 8.0+ (API 26), target API 35 (Android 15)

## Funkcje

- Wysyłanie i odbieranie SMS oraz MMS (zdjęcia, wideo, wiadomości
  głosowe, pliki PDF/vCard/TXT/CSV/ZIP), MMS grupowe, dual SIM,
  limity operatora (CarrierConfig), wybór jakości MMS.
- Rozmowy w formie kart jak w przeglądarce, podpowiedzi odbiorcy
  z kontaktów i ostatnich rozmów, wyszukiwarka globalna i w rozmowie,
  separator nowych wiadomości.
- Szybka odpowiedź z powiadomienia, wysyłka z opóźnieniem i zaplanowane
  wiadomości, przypomnienia o nieodpisanej rozmowie, szybkie szablony,
  gesty przesunięcia, archiwum, blokowanie, kosz z cofaniem usuwania.
- Automatyczna kopia zapasowa SMS+MMS, opcjonalnie szyfrowana hasłem
  (AES-256-GCM), eksport rozmowy do TXT/PDF ze zdjęciami.
- Klikalne linki z automatycznym podglądem (można wyłączyć), zdjęcie
  MMS na pełny ekran.
- 7 motywów kolorystycznych i własny kolor, kolor i tło osobne dla
  rozmowy, tryb jasny/ciemny zgodny z systemem, czcionka systemowa,
  skalowanie do ustawień systemowych, układ dwukolumnowy na szerokie
  ekrany, ostre rogi bez zaokrągleń.
- Licznik nieprzeczytanych na ikonie, skróty po długim przytrzymaniu
  ikony, tryb „nie przeszkadzać” w aplikacji na noc, blokada aplikacji.

## Prywatność

Wiadomości zostają na telefonie. Aplikacja nie ma własnego serwera,
analityki ani reklam. Internet służy wyłącznie do wysyłki i pobierania
MMS przez serwer operatora (MMSC) oraz — opcjonalnie — do pobierania
podglądów linków ze stron wskazanych w wiadomościach. Szczegóły:
[PRIVACY_POLICY.md](PRIVACY_POLICY.md).

## Budowanie

Wymagania: JDK 17 oraz Android SDK z build-tools 34.0.0 i platformą
android-35.

```bash
export JAVA_HOME=/sciezka/do/jdk-17
export ANDROID_HOME=/sciezka/do/android-sdk
./build.sh           # APK debug w build/
./build-release.sh   # APK release z minifikacją R8
```

Podpis release wymaga własnego klucza podanego przez zmienne
środowiskowe `RELEASE_KEYSTORE`, `RELEASE_KS_PASS`, `RELEASE_KEY_ALIAS`
i `RELEASE_KEY_PASS`. Kluczy nigdy nie commituj do repozytorium.

Testy logiki (JVM, bez emulatora) są w katalogu `tests/`.

## Autor

Pomysłodawca: **Cewski**. Aplikacja stworzona przy pomocy
**Muse od Meta** oraz **ChatGPT**.

Instagram: [@cewski_](https://www.instagram.com/cewski_/)

## Licencja

[MIT](LICENSE) — autor może zmienić licencję przed publikacją.
