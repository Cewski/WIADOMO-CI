# Messages (Wiadomości)

**[Wersja polska](README.md)**

A free SMS and MMS app for Android — a full replacement for the system
Messages app. No ads, no in-app purchases, free forever.

- Version: **0.32.0**
- Android 8.0+ (API 26), target API 36 (Android 16), optimized for
  mid-range and high-end phones running Android 15+
- Build: Gradle + AndroidX, RecyclerView, Jetpack Compose (selected
  screens), Java and Kotlin

## Features

- Send and receive SMS and MMS (photos, animated GIF/WebP, video, voice
  messages, PDF/vCard/TXT/CSV/ZIP files), group MMS, dual SIM with card
  selection, carrier limits, MMS quality choice.
- Browser-style conversation tabs, recipient suggestions, global and
  in-conversation search, new-messages separator, contact avatars.
- Notifications with quick reply and actions, per-conversation settings,
  optional heads-up banner, unread badge.
- Delayed sending (up to 30 s) and scheduled messages, unanswered
  reminders, quick templates, swipe gestures, archive, blocking, trash
  with undo.
- Spam filter (keywords, unknown numbers) with a Spam view, OTP code
  card with copy button, warnings about links from unknown senders,
  clickable links with a small preview (HTTPS only, optional).
- Automatic SMS+MMS backup, optionally password-encrypted (AES-256-GCM),
  conversation export to TXT/PDF with photos.
- Quoted replies, partial text copy, iOS reactions on bubbles,
  auto-reply, text-to-speech and dictation, note to self, incognito
  keyboard.

## Appearance

- Two styles: **Classic** and **Soft UI**, live style preview, Compact /
  Comfortable density, AMOLED mode.
- 12 color themes plus a custom color — **no pink and no purple**;
  per-conversation color and background (patterns, gradients, photo).
- Selectable app icon: blue or amber.
- System light/dark theme, system font only, scaling with system
  settings, two-column layout on wide screens.

## Privacy

Messages stay on the phone. The app has no server, analytics or ads.
Internet access is used only for MMS via the carrier's MMSC and,
optionally, for link previews. Details:
[PRIVACY_POLICY.md](PRIVACY_POLICY.md).

## Building

Requirements: JDK 17 and the Android SDK.

```bash
./gradlew assembleDebug
./gradlew jvmTests
```

Release signing: your own keystore outside the repository, configured
per `release.properties.example`; passwords only from environment
variables.

## Authors

Originator: **Cewski**. Created with the help of Muse by Meta and
ChatGPT. Instagram: [@cewski_](https://www.instagram.com/cewski_/)

## License

MIT — see [LICENSE](LICENSE).
