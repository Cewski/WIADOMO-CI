# Polityka prywatności — Wiadomości / Privacy Policy

*Szkic do opublikowania pod publicznym adresem URL (wymóg Google Play).
Przed publikacją Cewski uzupełnia poniższe dane i usuwa ten nagłówek
szkicu wraz z listą TODO — opublikowana wersja nie może zawierać
znaczników `[UZUPEŁNIJ: …]`.*

*TODO przed publikacją (tylko Cewski może podać te dane):*

- *adres e-mail twórcy: `[UZUPEŁNIJ: adres e-mail twórcy]`*
- *data wejścia w życie: `[UZUPEŁNIJ: data]`*
- *publiczny URL tej polityki: `[UZUPEŁNIJ: https://…]`*
- *nazwa twórcy widoczna w Google Play: `[UZUPEŁNIJ: nazwa twórcy]`*

---

**Data wejścia w życie:** [UZUPEŁNIJ: data]
**Twórca:** [UZUPEŁNIJ: nazwa twórcy]
**Kontakt:** [UZUPEŁNIJ: adres e-mail twórcy]

**Effective date:** [TO BE COMPLETED: date]
**Developer:** [TO BE COMPLETED: developer name]
**Contact:** [TO BE COMPLETED: developer e-mail address]

---

## Polski

**Wiadomości** to aplikacja do obsługi SMS i MMS. Jej podstawową
funkcją jest zastąpienie systemowej aplikacji Wiadomości, dlatego wymaga
dostępu do wiadomości SMS/MMS na urządzeniu.

### Jakie dane przetwarza aplikacja

- **Treść wiadomości SMS/MMS, numery telefonów i metadane rozmów** —
  odczytywane z systemowej bazy wiadomości Androida i zapisywane w niej,
  wyłącznie na Twoim urządzeniu, aby wyświetlać rozmowy oraz wysyłać
  i odbierać wiadomości.
- **Kontakty** — odczytywane wyłącznie po to, aby zamiast numeru telefonu
  pokazać nazwę osoby. Kontakty nie są nigdzie wysyłane.
- **Zdjęcia wybierane przez użytkownika** — wysyłane jako MMS do odbiorcy
  wskazanego przez użytkownika, przez sieć operatora komórkowego.
- **Nagrania głosowe** — mikrofon działa wyłącznie po dotknięciu przycisku
  nagrywania przez użytkownika; nagranie jest wysyłane jako MMS do
  wskazanego odbiorcy przez sieć operatora. Aplikacja nie nagrywa
  w tle ani nie wysyła nagrań na żaden serwer twórcy.
- **Wideo wybierane lub nagrywane przez użytkownika** — wideo z galerii
  albo nagranie z aplikacji aparatu (przez intent systemowy, **bez
  uprawnienia do kamery**; aparat zapisuje gotowy plik, a aplikacja
  dostaje tylko ten plik) jest kompresowane na urządzeniu i wysyłane
  jako MMS do wskazanego odbiorcy przez sieć operatora.
- **Ustawienia i dane lokalne funkcji** — zaplanowane wiadomości
  (treść i termin wysyłki), przypomnienia o rozmowach (numer, nazwa
  i termin), szybkie szablony, kolory i tła rozmów, zdjęcie tła
  rozmowy — globalne albo osobne dla jednej rozmowy (kopie
  pomniejszone w pamięci aplikacji; nazwa pliku zdjęcia rozmowy
  nie zawiera numeru rozmówcy), harmonogram trybu
  „nie przeszkadzać” oraz skróty na ikonie aplikacji są zapisywane
  wyłącznie na urządzeniu i nie są nigdzie wysyłane.

### Czy dane są wysyłane poza urządzenie

- Aplikacja **nie ma własnego serwera**, nie zawiera analityki ani reklam
  i nie sprzedaje ani nie udostępnia danych.
- Wysyłka SMS/MMS odbywa się przez sieć Twojego operatora komórkowego,
  tak jak w systemowej aplikacji Wiadomości.
- **Automatyczny podgląd linków** (można wyłączyć w Ustawieniach): gdy
  wiadomość zawiera link, aplikacja łączy się ze stroną wskazaną w linku,
  aby pobrać jej tytuł, opis i obraz do karty podglądu. Strona ta widzi
  adres IP urządzenia, tak jak przy otwarciu linku w przeglądarce. Treść
  wiadomości nie jest przy tym wysyłana. Podgląd jest zapisywany w pamięci
  podręcznej aplikacji na urządzeniu.
- Eksport kopii zapasowej zapisuje plik wyłącznie w miejscu wybranym
  przez użytkownika.
- **Eksport jednej rozmowy do TXT/PDF** zapisuje plik z treścią tej
  rozmowy (daty, kierunki, opisy załączników; w PDF także zdjęcia
  z wiadomości MMS osadzone jako obrazy) wyłącznie w miejscu
  wybranym przez użytkownika; plik powstaje lokalnie na urządzeniu.
  Każdy, kto ma ten plik, może odczytać rozmowę i zobaczyć jej
  zdjęcia — przechowuj go w bezpiecznym miejscu.
- **Zaplanowane wiadomości i przypomnienia** działają lokalnie
  (AlarmManager/JobScheduler); po restarcie telefonu aplikacja
  odtwarza ich alarmy. Treść zaplanowanej wiadomości jest wysyłana
  jako SMS o wybranym czasie przez sieć operatora. Tryb „nie
  przeszkadzać” jedynie wycisza powiadomienia aplikacji w wybranych
  godzinach i nie wysyła żadnych danych. Licznik nieprzeczytanych
  na ikonie i skróty po długim przytrzymaniu ikony działają lokalnie,
  bez nowych uprawnień.
- **Kosz**: usunięta rozmowa lub wiadomość trafia najpierw do kosza
  w pamięci aplikacji na urządzeniu (pełna kopia: treść, zdjęcia
  i nagrania), aby można było cofnąć usunięcie. Wpisy kosza kasują się
  automatycznie po ustawionym okresie (domyślnie 30 dni; można wybrać
  7/90 dni albo brak automatycznego czyszczenia) i można je w każdej
  chwili usunąć na stałe. Kosz nie jest nigdzie wysyłany.
- **Automatyczna kopia zapasowa** (domyślnie włączona, można wyłączyć
  w Ustawieniach): aplikacja okresowo zapisuje kopię wszystkich SMS
  i MMS do pliku JSON wyłącznie lokalnie — do folderu wybranego przez
  użytkownika albo do pamięci aplikacji. Kopia nie jest wysyłana
  w sieć ani na żaden serwer. Plik kopii zawiera treść wiadomości,
  numery telefonów oraz zdjęcia i nagrania z MMS-ów, dlatego należy
  przechowywać go w bezpiecznym miejscu; każdy, kto ma ten plik, może
  odczytać wiadomości. Starsze kopie są automatycznie usuwane
  (rotacja, domyślnie zachowywanych jest 7 kopii).

### Uprawnienia

Aplikacja prosi tylko o uprawnienia potrzebne do funkcji SMS/MMS:
odczyt, wysyłanie i odbiór SMS/MMS, kontakty (nazwy rozmówców),
powiadomienia, internet (MMS i opcjonalny podgląd linków), mikrofon
(tylko nagrywanie wiadomości głosowych na żądanie użytkownika) oraz
`READ_PHONE_STATE` — wyłącznie na ekranie wyboru karty SIM
w ustawieniach, aby pokazać listę aktywnych kart (slot i nazwę
operatora) do wysyłki SMS/MMS; o zgodę aplikacja prosi dopiero na
tym ekranie, numeru telefonu nie odczytuje, a bez zgody działa
karta systemowa — oraz `RECEIVE_BOOT_COMPLETED`
i `SCHEDULE_EXACT_ALARM` — wyłącznie do
wysyłki wiadomości zaplanowanych przez użytkownika o wybranej
godzinie i do przypomnień o rozmowach ustawionych przez użytkownika,
także po restarcie telefonu (dokładne alarmy wymagają dodatkowej
zgody w ustawieniach systemu; bez niej działa alarm niedokładny).
Aplikacja **nie ma uprawnienia do kamery** — wideo nagrywa aplikacja
aparatu przez intent systemowy. Zdjęcie tła rozmowy i eksport
rozmowy korzystają z systemowego wyboru pliku (SAF), bez uprawnienia
do galerii. Każde uprawnienie jest wyjaśnione w aplikacji przed jego
przyznaniem.

### Usuwanie danych

Wiadomości możesz usuwać w aplikacji lub w systemowej aplikacji
Wiadomości — są przechowywane w systemowej bazie Androida. Usunięcie
w aplikacji przenosi wiadomość do kosza w pamięci aplikacji; trwałe
usunięcie następuje po opróżnieniu kosza, usunięciu wpisu na stałe
albo upływie ustawionego okresu. Pliki kopii zapasowej w wybranym
folderze usuwasz samodzielnie w menedżerze plików. Pliki eksportu
rozmowy (TXT/PDF) usuwasz samodzielnie. Globalne zdjęcie tła
usuniesz w Ustawieniach → Wygląd, a zdjęcie tła jednej rozmowy
w jej menu „Tło rozmowy” (opcja usunięcia zdjęcia tej rozmowy);
zaplanowane wiadomości i przypomnienia anulujesz na ich ekranie
listy. Odinstalowanie aplikacji usuwa jej ustawienia, kosz, kopie
zapisane w pamięci aplikacji, zdjęcia tła (globalne i rozmów),
zaplanowane wiadomości, przypomnienia i pamięć podręczną podglądów
linków, ale nie usuwa kopii ani eksportów zapisanych w miejscu
wybranym przez użytkownika.

### Kontakt

W sprawach dotyczących prywatności skontaktuj się z twórcą:
[UZUPEŁNIJ: adres e-mail twórcy]

---

## English

**Wiadomości** is an SMS/MMS messaging app. Its core function is
to replace the system Messages app, which requires access to SMS/MMS
messages on the device.

### Data processed

- **SMS/MMS message content, phone numbers and conversation metadata** —
  read from and written to Android's system message database, on your
  device only, to display conversations and send/receive messages.
- **Contacts** — read only to show contact names instead of numbers.
  Contacts are never sent anywhere.
- **Photos you pick** — sent as MMS to the recipient you choose, via
  your mobile carrier's network.
- **Voice recordings** — the microphone runs only after you tap the
  record button; the recording is sent as MMS to the recipient you
  choose via your carrier's network. The app never records in the
  background or sends recordings to any developer server.
- **Video you pick or record** — video from the gallery or a recording
  from the camera app (via a system intent, **without the CAMERA
  permission**; the camera app writes the finished file and this app
  only receives that file) is compressed on the device and sent as MMS
  to the recipient you choose via your carrier's network.
- **Local feature data** — scheduled messages (text and send time),
  conversation reminders (number, name and time), quick templates,
  per-conversation colours and backgrounds, the chat background
  photo — global or separate for a single conversation (resized
  copies in the app's storage; a conversation photo's file name
  does not contain the other party's number), the do-not-disturb
  schedule
  and launcher shortcuts are stored only on the device and are never
  sent anywhere.

### Data leaving the device

- The app has **no server of its own**, no analytics and no ads, and does
  not sell or share data.
- SMS/MMS sending uses your carrier's network, as with the system
  Messages app.
- **Automatic link previews** (can be turned off in Settings): when a
  message contains a link, the app connects to the linked website to
  fetch its title, description and image for a preview card. That website
  sees the device's IP address, as when opening the link in a browser.
  Message content is not sent. Previews are cached on the device.
- Backup export writes a file only to a location you choose.
- **Exporting one conversation to TXT/PDF** writes a file with that
  conversation's content (dates, directions, attachment
  descriptions; in PDF also the photos from MMS messages embedded
  as images) only to a location you choose; the file is generated
  locally. Anyone with the file can read the conversation and see
  its photos — keep it safe.
- **Scheduled messages and reminders** run locally
  (AlarmManager/JobScheduler); after a phone restart the app restores
  their alarms. A scheduled message's text is sent as an SMS at the
  chosen time via your carrier's network. Do-not-disturb only silences
  the app's notifications during chosen hours and sends no data.
  The unread badge on the app icon and long-press shortcuts work
  locally, with no new permissions.
- **Trash**: a deleted conversation or message first moves to a trash
  folder in the app's on-device storage (a full copy: text, photos and
  recordings) so deletion can be undone. Trash entries are deleted
  automatically after a configurable period (30 days by default; 7/90
  days or never) and can be permanently deleted at any time. The trash
  is never sent anywhere.
- **Automatic backup** (on by default, can be turned off in Settings):
  the app periodically writes a backup of all SMS and MMS messages to
  a JSON file, locally only — to a folder you choose or to the app's
  own storage. The backup is not sent over the network or to any
  server. The backup file contains message content, phone numbers,
  and photos/recordings from MMS messages, so keep it somewhere safe;
  anyone with the file can read the messages. Older backups are
  deleted automatically (rotation; 7 backups kept by default).

### Permissions

The app requests only permissions needed for SMS/MMS functionality:
reading, sending and receiving SMS/MMS, contacts (conversation names),
notifications, internet (MMS and optional link previews), the
microphone (only recording voice messages at your request),
`READ_PHONE_STATE` — only on the SIM card picker screen in settings,
to list active cards (slot and carrier name) for sending SMS/MMS;
permission is requested only on that screen, your phone number is
not read, and without it the system card is used — and
`RECEIVE_BOOT_COMPLETED` plus `SCHEDULE_EXACT_ALARM` — only to send
messages you scheduled for a chosen time and to show conversation
reminders you set, including after a phone restart (exact alarms
need an additional grant in system settings; without it an inexact
alarm is used). The app has **no CAMERA permission** — video is
recorded by the camera app via a system intent. The chat background
photo and conversation export use the system file picker (SAF), with
no gallery permission. Each permission is explained in the app before
it is granted.

### Data deletion

Messages can be deleted in the app or in the system Messages app; they
are stored in Android's system database. Deleting in the app moves a
message to the in-app trash; permanent deletion happens when you empty
the trash, delete an entry permanently, or the configured period
expires. Backup files in a folder you chose are yours to delete in a
file manager. Uninstalling the app removes its settings, trash, backups
stored in the app's own storage, the chat background photo, scheduled messages, reminders
and the link-preview cache, but not backups or exports stored in a
location you chose. Conversation export files (TXT/PDF) are yours to
delete; the global background photo can be removed in
Settings → Appearance, a single conversation's background photo in
that conversation's "Chat background" menu (remove option), and
scheduled messages and reminders can be cancelled on their list
screen. Uninstalling also removes the per-conversation background
photos stored in the app's storage.

### Contact

For privacy questions, contact the developer:
[TO BE COMPLETED: developer e-mail address]
