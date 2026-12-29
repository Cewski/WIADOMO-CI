# Współpraca / Contributing

Dziękujemy za zainteresowanie aplikacją Wiadomości! / Thanks for your
interest in the Wiadomości app!

## Zgłaszanie błędów / Reporting bugs

- Opisz, co się dzieje, na jakim telefonie i wersji Androida oraz
  w której wersji aplikacji. / Describe what happens, your phone,
  Android version and app version.
- **Nie wklejaj prawdziwych numerów telefonów, treści prywatnych
  rozmów ani zrzutów ekranu z danymi osobistymi.** / **Never paste real
  phone numbers, private message content or screenshots with personal
  data.**

## Zmiany w kodzie / Code changes

- Projekt to czysta Java + framework Androida, bez bibliotek
  zewnętrznych i bez Gradle. Nowe zależności wymagają wcześniejszej
  zgody autora. / Pure Java + Android framework, no external libraries,
  no Gradle. New dependencies need the author's prior approval.
- Budowanie: JDK 17 + Android SDK (build-tools 34.0.0, android-35),
  potem `./build.sh`. / Build with JDK 17 + Android SDK, then
  `./build.sh`.
- Logikę możliwą do przetestowania na JVM dodawaj wraz z testami
  w katalogu `tests/` i upewnij się, że wszystkie testy przechodzą. /
  Add JVM tests in `tests/` for testable logic and make sure all tests
  pass.
- Nie commituj kluczy podpisu, haseł ani danych osobistych; w testach
  używaj wyłącznie fikcyjnych numerów (np. 600 100 200). / Never commit
  signing keys, passwords or personal data; use fictional numbers in
  tests only.
- Interfejs aplikacji jest po polsku; teksty dla użytkownika pisz po
  polsku. / The UI is in Polish; write user-facing strings in Polish.

## Licencja / License

Wkładając kod, zgadzasz się na jego udostępnienie na licencji projektu
(patrz [LICENSE](LICENSE)). / By contributing, you agree to license your
contribution under the project license (see [LICENSE](LICENSE)).
