# Wiadomości (Messages)

**[Wersja polska](README.md)**

A free SMS/MMS app for Android — a full replacement for the system
Messages app. Pure Java and the Android framework, no external
libraries and no Gradle. User interface in Polish.

- Package: `pl.piotr.wiadomosci`
- Version: 0.15.1
- Android 8.0+ (API 26), target API 35 (Android 15)

## Features

- Send and receive SMS and MMS (photos, video, voice messages,
  PDF/vCard/TXT/CSV/ZIP attachments), group MMS, dual SIM, carrier
  limits (CarrierConfig), selectable MMS quality.
- Browser-style conversation tabs, recipient suggestions from contacts
  and recent conversations, global and in-conversation search,
  new-message separator.
- Quick reply from notifications, delayed and scheduled sending,
  unanswered-conversation reminders, quick templates, swipe gestures,
  archive, blocking, trash with undo.
- Automatic SMS+MMS backup, optionally password-encrypted
  (AES-256-GCM), conversation export to TXT/PDF with photos.
- Clickable links with automatic previews (can be disabled),
  full-screen MMS photos.
- 7 colour themes plus a custom colour, per-conversation colour and
  background, system light/dark mode, system font, system scaling,
  two-column layout on wide screens, sharp corners.
- Unread badge, long-press app shortcuts, in-app night do-not-disturb,
  app lock.

## Privacy

Messages stay on the phone. The app has no server of its own, no
analytics and no ads. Internet access is used only to send and receive
MMS through the carrier's server (MMSC) and, optionally, to fetch link
previews from pages linked in messages. Details:
[PRIVACY_POLICY.md](PRIVACY_POLICY.md).

## Building

Requirements: JDK 17 and the Android SDK with build-tools 34.0.0 and
the android-35 platform.

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./build.sh           # debug APK in build/
./build-release.sh   # release APK with R8 minification
```

Release signing requires your own key provided via the
`RELEASE_KEYSTORE`, `RELEASE_KS_PASS`, `RELEASE_KEY_ALIAS` and
`RELEASE_KEY_PASS` environment variables. Never commit keys to the
repository.

Logic tests (JVM, no emulator) live in `tests/`.

## Author

Created by **Cewski** (idea and product decisions), built with the help
of **Muse by Meta** and **ChatGPT**.

Instagram: [@cewski_](https://www.instagram.com/cewski_/)

## License

[MIT](LICENSE) — the author may change the license before publishing.
