package pl.piotr.wiadomosci;

import android.content.Intent;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Budowanie kategorii ustawień: lista sekcji, nagłówki kategorii i rozwijanie/zwijanie.
 *
 * Wydzielone z SettingsActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class SettingsSections {

    private final SettingsActivity host;

    SettingsSections(SettingsActivity host) {
        this.host = host;
    }

    void buildSections() {
        host.settingsRows.buildSearchField();
        LinearLayout tools = new LinearLayout(host);
        host.toolsRow = tools;
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.END);
        TextView expandAll = toolButton("Rozwiń wszystkie");
        expandAll.setOnClickListener(v -> setAllCategories(true));
        TextView collapseAll = toolButton("Zwiń wszystkie");
        collapseAll.setOnClickListener(v -> setAllCategories(false));
        tools.addView(expandAll);
        tools.addView(collapseAll);
        host.content.addView(tools);
        host.noResultsView = new TextView(host);
        host.noResultsView.setText("Nie znaleziono ustawień dla tego zapytania.\n"
                + "Spróbuj innego słowa, np. „motyw” albo „powiadomienia”.");
        Ui.styleEmptyLabel(host, host.noResultsView);
        host.noResultsView.setVisibility(View.GONE);
        LinearLayout.LayoutParams noResultsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        noResultsLp.topMargin = Util.dp(host, 12);
        host.content.addView(host.noResultsView, noResultsLp);
        // 1. Wygląd (v0.18.0: pierwsza kategoria)
        category("wyglad", host.getString(R.string.settings_cat_appearance), host.getString(R.string.settings_cat_appearance_desc), true);
        host.settingsRows.sectionHeader("Styl i motyw");
        host.settingsRows.choiceRowValues("Styl wyglądu",
                "Klasyczny: dopracowana typografia, separatory i "
                        + "delikatnie zaokrąglone dymki. Soft UI: "
                        + "beżowo-szara, miękka powierzchnia z cieniami "
                        + "(w trybie ciemnym grafitowa). Style działają "
                        + "z motywami kolorów poniżej i trybem "
                        + "jasnym/ciemnym/AMOLED; czcionka systemowa.",
                Prefs.UI_STYLE, Prefs.STYLE_CLASSIC,
                new String[]{"Klasyczny", "Soft UI"},
                new int[]{Prefs.STYLE_CLASSIC, Prefs.STYLE_SOFT},
                true);
        host.settingsAppearance.stylePreviewRow();
        host.settingsAppearance.appIconRow();
        host.settingsRows.sectionHeader("Czcionka i lista");
        host.settingsAppearance.fontWeightRow();
        host.settingsRows.choiceRow("Tryb wyświetlania", "Systemowy, jasny, ciemny albo AMOLED (czysta czerń dla ekranów OLED, oszczędza baterię) — niezależnie od ustawień telefonu. Gotowe motywy poniżej działają w każdym trybie.",
                Prefs.THEME, 0, new String[]{"Systemowy", "Jasny", "Ciemny", "AMOLED"}, true);
        host.settingsRows.choiceRow("Gęstość interfejsu",
                "Wygodny: większe odstępy. Zwarty: więcej rozmów i "
                        + "ustawień na ekranie, mniejsze odstępy "
                        + "(przyciski nadal łatwe do dotknięcia).",
                Prefs.DENSITY, AppearanceLogic.DENSITY_COMFORTABLE,
                new String[]{"Wygodny", "Zwarty"}, true);
        host.settingsAppearance.themePresetRow();
        host.settingsAppearance.colorPaletteRow();
        host.settingsRows.choiceRow("Rozmiar czcionki wiadomości", "Wielkość tekstu w dymkach rozmów.",
                Prefs.FONT, 1, new String[]{"Mała", "Średnia", "Duża"}, true);
        host.settingsRows.switchRow("Awatary na liście rozmów", "Okrągłe inicjały przy każdej rozmowie.",
                Prefs.AVATARS, true);
        host.settingsRows.sectionHeader("Tło rozmowy");
        host.settingsRows.choiceRow("Tło rozmowy — wzór",
                "Delikatny wzór albo gotowy gradient za dymkami: kwadraciki, "
                        + "zygzaki, siatka, ukośne linie, gradient błękitny, "
                        + "zielony albo beżowy. Dla pojedynczej rozmowy zmienisz go w jej "
                        + "menu (⋮ → „Tło rozmowy”). Własne zdjęcie poniżej "
                        + "zastępuje wzór, chyba że rozmowa ma własny wzór.",
                Prefs.CHAT_BG_PATTERN, ThreadAppearanceLogic.BG_NONE,
                ThreadAppearanceLogic.BG_NAMES, true);
        host.settingsRows.actionRow("Tło rozmowy — własne zdjęcie",
                ChatBackground.hasPhoto(host)
                        ? "Ustawione. Dotknij, aby wybrać inne zdjęcie. Zdjęcie "
                                + "jest kopiowane do pamięci aplikacji i nigdzie "
                                + "nie jest wysyłane."
                        : "Wybierz zdjęcie z galerii jako tło rozmów. Zostanie "
                                + "skopiowane do pamięci aplikacji (bez uprawnień "
                                + "do galerii) i nigdzie nie będzie wysyłane.",
                v -> host.settingsEditors.pickChatBgPhoto());
        if (ChatBackground.hasPhoto(host)) {
            host.settingsRows.actionRow("Usuń zdjęcie tła",
                    "Rozmowy wrócą do wzoru wybranego powyżej.",
                    v -> {
                        ChatBackground.clearPhoto(host);
                        host.recreate();
                    });
            host.settingsEditors.dimSliderRow();
        }

        // 2. Rozmowy
        category("rozmowy", host.getString(R.string.settings_cat_conversations), host.getString(R.string.settings_cat_conversations_desc), false);
        host.settingsRows.sectionHeader("Przeczytane i karty");
        host.settingsRows.switchRow("Oznaczaj jako przeczytane po otwarciu",
                "Otwarcie rozmowy usuwa oznaczenie nieprzeczytanych wiadomości. "
                        + "Wyłączone: w rozmowie z nieprzeczytanymi pojawi się "
                        + "pasek „Oznacz jako przeczytane” nad polem pisania "
                        + "(i ta sama opcja w menu ⋮), żebyś sam potwierdzał "
                        + "przeczytanie.",
                Prefs.MARK_READ, true);
        host.settingsRows.switchRow("Karty rozmów jak w przeglądarce",
                "Otwarte rozmowy pokazują się jako karty na górze ekranu rozmowy. "
                        + "Każda karta pamięta swój szkic wiadomości, a otwarte karty "
                        + "zostają po zamknięciu aplikacji. Wyłączone: jedna rozmowa naraz.",
                Prefs.TABS, true);
        host.settingsRows.sectionHeader("Gesty i usuwanie");
        host.settingsRows.choiceRow("Gest przesunięcia w prawo",
                "Przesuń rozmowę na liście w prawo, aby wykonać tę akcję. "
                        + "Po akcji pojawia się pasek „Cofnij” (usuwanie idzie przez kosz).",
                Prefs.SWIPE_RIGHT, SwipeLogic.DEFAULT_RIGHT,
                SwipeLogic.ACTION_NAMES, false);
        host.settingsRows.choiceRow("Gest przesunięcia w lewo",
                "Przesuń rozmowę na liście w lewo, aby wykonać tę akcję. "
                        + "„Brak” wyłącza gest w tę stronę. Długie przytrzymanie "
                        + "nadal otwiera menu rozmowy.",
                Prefs.SWIPE_LEFT, SwipeLogic.DEFAULT_LEFT,
                SwipeLogic.ACTION_NAMES, false);
        host.settingsRows.switchRow("Potwierdzaj usuwanie",
                "Pytaj przed usunięciem rozmowy lub wiadomości. "
                        + "Usuwanie jest w menu długiego przytrzymania rozmowy albo dymka.",
                Prefs.CONFIRM_DELETE, true);

        // 3. Powiadomienia
        category("powiadomienia", host.getString(R.string.settings_cat_notifications), host.getString(R.string.settings_cat_notifications_desc), false);
        host.settingsRows.sectionHeader("Podstawowe");
        host.settingsRows.switchRow("Powiadomienia o nowych wiadomościach",
                "Czy pokazywać powiadomienie, gdy przyjdzie SMS lub MMS.",
                Prefs.NOTIF, true);
        host.settingsRows.switchRow("Podgląd treści w powiadomieniu",
                "Wyłączone: powiadomienie pokazuje tylko „Nowa wiadomość”, bez treści. "
                        + "Powiązane z głównym ustawieniem „Podgląd wszystkich treści”.",
                Prefs.NOTIF_PREVIEW, true,
                () -> { Prefs.syncPreviewAllFromDetails(host); host.recreate(); });
        host.settingsRows.switchRow("Wibracja", "Telefon zawibruje przy nowej wiadomości.",
                Prefs.NOTIF_VIBRATE, true);
        host.settingsRows.switchRow("Dźwięk", "Domyślny dźwięk powiadomienia. Wyłączone: ciche powiadomienia.",
                Prefs.NOTIF_SOUND, true);
        host.settingsRows.switchRow("Baner na górze ekranu",
                "Włączone: nowa wiadomość wyskakuje jako baner na górze "
                        + "ekranu (także nad inną aplikacją). Wyłączone: "
                        + "powiadomienie pojawia się spokojnie na liście "
                        + "powiadomień, bez wyskakiwania — dźwięk i wibracja "
                        + "działają jak wyżej. Baner nigdy nie pokazuje się "
                        + "nad rozmową, którą właśnie masz otwartą.",
                Prefs.NOTIF_HEADS_UP, true);
        host.settingsRows.switchRow("Szybka odpowiedź z powiadomienia",
                "Powiadomienie o nowej wiadomości ma przycisk „Odpowiedz” — "
                        + "wpisujesz odpowiedź bez otwierania aplikacji, a rozmowa "
                        + "oznacza się jako przeczytana. Obok jest też zawsze "
                        + "„Oznacz jako przeczytane”. Rozmowy wyciszone i zablokowane "
                        + "nadal nie pokazują powiadomień.",
                Prefs.NOTIF_QUICK_REPLY, true);
        host.settingsRows.infoRow("Powiadomienie per rozmowa",
                "W rozmowie: ⋮ → „Powiadomienie tej rozmowy” ustawisz "
                        + "osobny tryb tylko dla tej osoby: ciche, zawsze "
                        + "alarmuj (baner i dźwięk) albo spokojne bez "
                        + "banera. Działa niezależnie od ustawień powyżej. "
                        + "Powiadomienie ma też akcje Archiwizuj, Blokuj, "
                        + "Spam oraz „Kopiuj kod”, gdy wiadomość zawiera kod.");
        host.settingsRows.sectionHeader("Przypomnienia i cisza");
        host.settingsRows.switchRow("Przypomnienia o nieodpisanej rozmowie",
                "W rozmowie (⋮) albo po długim przytrzymaniu rozmowy na "
                        + "liście ustawisz przypomnienie: za godzinę, za 3 "
                        + "godziny albo jutro rano. Powiadomienie otworzy "
                        + "rozmowę albo oznaczy ją jako przeczytaną. "
                        + "Wyłączenie usuwa aktywne przypomnienia.",
                Prefs.REMINDERS_ENABLED, true,
                () -> {
                    if (!Prefs.getBool(host, Prefs.REMINDERS_ENABLED, true)) {
                        Reminders.cancelAll(host);
                    }
                });
        host.settingsRows.actionRow("Aktywne przypomnienia",
                Reminders.count(host) == 0
                        ? "Brak aktywnych przypomnień. Lista jest na ekranie "
                                + "zaplanowanych wiadomości."
                        : "Aktywnych przypomnień: " + Reminders.count(host)
                                + ". Dotknij, aby je zobaczyć albo anulować.",
                v -> host.startActivity(new Intent(host, ScheduledActivity.class)));
        host.settingsRows.switchRow("Tryb „nie przeszkadzać” w aplikacji",
                "W wybranych godzinach aplikacja nie pokazuje powiadomień "
                        + "(wiadomości nadal przychodzą i zapisują się, a "
                        + "licznik na ikonie działa). Harmonogram może "
                        + "przechodzić przez północ, np. 22:00–07:00. "
                        + "Obecnie: " + DndLogic.describe(
                                Prefs.getBool(host, Prefs.DND_ENABLED, false),
                                Prefs.getInt(host, Prefs.DND_FROM,
                                        DndLogic.DEFAULT_FROM),
                                Prefs.getInt(host, Prefs.DND_TO,
                                        DndLogic.DEFAULT_TO))
                        + (Prefs.dndActiveNow(host) ? " — aktywny teraz." : "."),
                Prefs.DND_ENABLED, false, host::recreate);
        host.settingsEditors.dndTimeRow("Nie przeszkadzać od", Prefs.DND_FROM,
                DndLogic.DEFAULT_FROM);
        host.settingsEditors.dndTimeRow("Nie przeszkadzać do", Prefs.DND_TO, DndLogic.DEFAULT_TO);
        host.settingsRows.switchRow("Wyjątek: przypięte rozmowy",
                "Włączone: powiadomienia z przypiętych rozmów pokazują się "
                        + "także w godzinach „nie przeszkadzać”.",
                Prefs.DND_ALLOW_PINNED, false);
        host.settingsRows.infoRow("Licznik na ikonie i skróty",
                "Liczba nieprzeczytanych pokazuje się na ikonie tam, gdzie "
                        + "launcher to wspiera (na HONOR-ze liczy się z aktywnych "
                        + "powiadomień aplikacji; część launcherów wymaga "
                        + "osobnych uprawnień, których aplikacja nie prosi). "
                        + "Długie przytrzymanie ikony daje skróty: Nowa "
                        + "wiadomość, Kosz, Archiwum i Szukaj.");

        // 4. Wysyłanie i MMS (dawniej Wiadomości)
        category("wiadomosci", host.getString(R.string.settings_cat_sending), host.getString(R.string.settings_cat_sending_desc), false);
        host.settingsRows.sectionHeader("SMS");
        host.settingsRows.switchRow("Raporty doręczenia SMS",
                "W dymku zobaczysz status: wysyłanie / wysłano / doręczono. "
                        + "Zależy od operatora i telefonu odbiorcy.",
                Prefs.DELIVERY, false);
        host.settingsRows.switchRow("Licznik znaków", "Nad polem pisania: liczba znaków i części SMS.",
                Prefs.COUNTER, true);
        host.settingsRows.switchRow("Wysyłanie klawiszem Enter",
                "Enter na klawiaturze wysyła wiadomość zamiast nowej linii.",
                Prefs.ENTER_SEND, false);
        host.settingsRows.actionRow("Podpis do SMS-ów",
                host.settingsEditors.signatureSummary(),
                v -> host.settingsEditors.editSignature());
        host.settingsRows.sectionHeader("MMS");
        host.settingsRows.switchRow("Automatyczne pobieranie MMS",
                "Włączone: treść MMS pobierze się sama z serwera operatora. "
                        + "Wyłączone: dostaniesz powiadomienie „MMS do pobrania” "
                        + "i pobierzesz go przyciskiem na liście rozmów.",
                Prefs.AUTO_MMS, true);
        host.settingsRows.switchRow("Pobieranie MMS w roamingu",
                "Włączone: MMS pobierze się automatycznie także za granicą "
                        + "(może kosztować u operatora). Wyłączone: w roamingu "
                        + "MMS poczeka na liście, pobierzesz go ręcznie albo "
                        + "po powrocie do sieci macierzystej.",
                Prefs.MMS_ROAMING_AUTO, true);
        host.settingsRows.actionRow(host.getString(R.string.sim_title),
                host.settingsEditors.simSummary(),
                v -> host.settingsEditors.showSimPicker());
        host.settingsRows.sectionHeader("Linki, opóźnienie i szablony");
        host.settingsRows.linkPreviewRow();
        host.settingsRows.choiceRow("Jakość zdjęć MMS",
                "Limity MMS w Polsce: Plus i Play ok. 300 KB, T-Mobile "
                        + "300–600 KB, Orange do 600 KB w swojej sieci "
                        + "(do innej zwykle 300 KB); limit dotyczy całej "
                        + "wiadomości z nagłówkami. Oszczędna: ok. 100 KB, "
                        + "maks. 800 px. Wysoka: ok. 280 KB, maks. 1280 px "
                        + "— bezpieczna wszędzie. Maksymalna: ok. 580 KB, "
                        + "maks. 1920 px — w Orange/T-Mobile; do innych "
                        + "sieci operator może skompresować albo odrzucić, "
                        + "a aplikacja zaproponuje ponowienie w Wysokiej. "
                        + "Jakość wpływa też na wideo (15/30/60 s) "
                        + "i głosówki (1/2/4 min). Przy załączniku możesz "
                        + "ją zmienić dla jednej wiadomości.",
                Prefs.MMS_QUALITY, MmsQuality.DEFAULT,
                MmsQuality.NAMES, false);
        host.settingsRows.infoRow("Wideo MMS",
                "W rozmowie przycisk 📎 pozwala załączyć wideo z galerii "
                        + "albo nagrać je aparatem (bez uprawnienia do kamery). "
                        + "Wideo jest kompresowane do limitu wybranej jakości "
                        + "MMS (Oszczędna ok. 100 KB/15 s, Wysoka ok. 280 KB/"
                        + "30 s, Maksymalna ok. 580 KB/60 s); przed wysyłką "
                        + "zobaczysz podgląd oraz informację o jakości "
                        + "i rozmiarze.");
        host.settingsRows.choiceRow("Opóźnienie wysyłki",
                "Po dotknięciu ➤ wiadomość czeka tyle sekund i pokazuje pasek "
                        + "„Wysyłanie… Cofnij” — Cofnij przywraca treść (i załącznik) "
                        + "do pola pisania. Działa dla SMS oraz MMS ze zdjęciem/wideo.",
                Prefs.SEND_DELAY, 0, ScheduledLogic.DELAY_NAMES, false);
        host.settingsRows.actionRow("Zaplanowane wiadomości",
                host.settingsEditors.scheduledSummary(),
                v -> host.startActivity(new Intent(host, ScheduledActivity.class)));
        host.settingsRows.switchRow("Szybkie szablony nad polem pisania",
                "Pasek chipów nad polem pisania w rozmowie — dotknięcie "
                        + "wstawia tekst do wiadomości (nie wysyła jej).",
                Prefs.QUICK_TEMPLATES_SHOW, true);
        host.settingsRows.actionRow("Edytuj szybkie szablony",
                "Obecnie: " + host.settingsEditors.templatesSummary()
                        + ". Dodawanie, edycja i usuwanie szablonów.",
                v -> host.settingsEditors.showTemplatesEditor());
        host.settingsRows.switchRow("Wiadomości głosowe",
                "Przycisk mikrofonu przy polu pisania: nagrywasz głos, "
                        + "odsłuchujesz i wysyłasz jako MMS. Maksymalna "
                        + "długość zależy od jakości MMS: Oszczędna 1 min, "
                        + "Wysoka 2 min, Maksymalna 4 min. Mikrofon działa "
                        + "tylko podczas nagrywania.",
                Prefs.VOICE_MESSAGES, true);

        host.settingsRows.sectionHeader("Auto-odpowiedź");
        host.settingsRows.switchRow("Auto-odpowiedź",
                "Gdy włączona, aplikacja sama odpisze na SMS od zwykłego "
                        + "numeru treścią poniżej — np. „Jadę autem, "
                        + "oddzwonię później”. Maksymalnie raz na 6 godzin "
                        + "do tego samego nadawcy; nie odpowiada firmom, "
                        + "kodom, spamowi ani zablokowanym. Uwaga: "
                        + "auto-odpowiedź to zwykły SMS, może kosztować "
                        + "wg taryfy operatora. Domyślnie wyłączona.",
                Prefs.AUTO_REPLY, false);
        host.settingsRows.actionRow("Treść auto-odpowiedzi",
                host.settingsEditors.autoReplySummary(),
                v -> host.settingsEditors.editAutoReplyText());
        host.settingsRows.actionRow("Notatka do siebie — własny numer",
                host.settingsEditors.ownNumberSummary(),
                v -> host.settingsEditors.editOwnNumber());

        // 5. Prywatność i spam (tu też główny podgląd treści)
        category("prywatnosc", host.getString(R.string.settings_cat_privacy), host.getString(R.string.settings_cat_privacy_desc), false);
        host.settingsRows.sectionHeader("Podgląd treści");
        host.settingsRows.previewAllRow();
        host.settingsRows.switchRow("Ukrywaj podgląd na liście rozmów",
                "Zamiast treści ostatniej wiadomości lista pokaże „Wiadomość ukryta”. "
                        + "Powiązane z głównym ustawieniem „Podgląd wszystkich treści”.",
                Prefs.HIDE_PREVIEW, false,
                () -> { Prefs.syncPreviewAllFromDetails(host); host.recreate(); });
        host.settingsRows.sectionHeader("Blokada");
        host.settingsRows.switchRow("Blokada aplikacji",
                "Przy otwarciu aplikacji wymagaj odcisku palca lub PIN-u urządzenia. "
                        + "Przy włączonej blokadzie treść powiadomień jest ukryta, "
                        + "a wyłączenie blokady i eksport kopii wymagają ponownego "
                        + "potwierdzenia odciskiem/PIN-em. Blokada chroni przed osobą "
                        + "z odblokowanym telefonem w ręku; nie szyfruje bazy wiadomości.",
                Prefs.APP_LOCK, false);
        host.settingsRows.choiceRow("Blokuj ponownie po wyjściu z aplikacji",
                "Po powrocie do aplikacji po takim czasie w tle znowu wymagaj "
                        + "odcisku palca lub PIN-u. „Od razu” blokuje przy każdym "
                        + "wyjściu do innej aplikacji.",
                Prefs.APP_LOCK_TIMEOUT, Prefs.APP_LOCK_TIMEOUT_DEFAULT_INDEX,
                new String[]{"Od razu", "Po 1 minucie", "Po 5 minutach",
                        "Po 15 minutach"}, false);
        host.settingsRows.switchRow("Ukrywaj treść w niedawnych aplikacjach",
                "Przy włączonej blokadzie miniatura aplikacji w przełączniku "
                        + "zadań nie pokazuje treści rozmów, a zrzuty ekranu "
                        + "z aplikacji są zablokowane. Domyślnie włączone.",
                Prefs.APP_LOCK_HIDE_RECENTS, true,
                () -> AppLock.applyFlagSecure(host));
        host.settingsRows.sectionHeader("Pisanie i linki");
        host.settingsRows.switchRow("Klawiatura incognito",
                "Pole pisania prosi klawiaturę, aby nie uczyła się Twojego "
                        + "pisania (bez zapamiętywania słów). Działa, gdy "
                        + "klawiatura to wspiera (np. Gboard).",
                Prefs.INCOGNITO_KEYBOARD, false);
        host.settingsRows.switchRow("Ostrzeżenie o linku od nieznanego nadawcy",
                "Przy wiadomości z linkiem od numeru spoza kontaktów "
                        + "pokaże się ostrzeżenie z domeną linku. "
                        + "Pomaga wyłapać fałszywe SMS-y o paczkach i bankach.",
                Prefs.LINK_WARNING, true);
        host.settingsRows.sectionHeader("Spam i nieznane numery");
        host.settingsRows.switchRow("Filtr nieznanych numerów",
                "Rozmowy od numerów spoza kontaktów trafią pod osobny przycisk "
                        + "„Nieznane numery”. Wiadomości od firm (np. kody) zostają na liście.",
                Prefs.SPAM_FILTER, false);
        host.settingsRows.actionRow("Filtr spamu — słowa kluczowe",
                host.settingsEditors.spamKeywordsSummary(),
                v -> host.settingsEditors.editSpamKeywords());
        host.settingsRows.switchRow("Filtr spamu — nieznane numery do Spam",
                "Wiadomości od nadawców spoza kontaktów i bez wcześniejszej "
                        + "rozmowy trafią do widoku „Spam” na liście, bez "
                        + "powiadomienia. Nic nie jest kasowane — w widoku Spam "
                        + "przywrócisz rozmowę („Nie spam”, długie przytrzymanie) "
                        + "albo opróżnisz Spam do kosza. Domyślnie wyłączone; "
                        + "uwaga: kody od firm z nowych numerów też trafią do Spam.",
                Prefs.SPAM_UNKNOWN, false);

        // 6. Dane i kopia zapasowa
        category("dane", host.getString(R.string.settings_cat_data), host.getString(R.string.settings_cat_data_desc), false);
        host.settingsRows.sectionHeader("Kosz");
        host.statsView = host.settingsRows.infoRow("Statystyki", "Liczenie…");
        host.trashView = host.settingsRows.infoRow("Kosz", "Liczenie…");
        host.settingsRows.actionRow("Otwórz kosz",
                "Usunięte rozmowy i wiadomości do przywrócenia albo usunięcia na stałe.",
                v -> host.startActivity(new Intent(host, TrashActivity.class)));
        host.settingsRows.choiceRow("Przechowuj kosz przez",
                "Po tym czasie wpisy w koszu kasują się same.",
                Prefs.TRASH_DAYS, 1,
                new String[]{"7 dni", "30 dni", "90 dni", "Nigdy nie czyść"}, true);
        host.settingsRows.sectionHeader("Automatyczne porządki");
        host.settingsRows.choiceRow("Auto-usuwanie kodów jednorazowych",
                "Wiadomości z kodem (BLIK, bank, logowanie) starsze niż "
                        + "wybrany czas trafią do kosza. W rozmowie przy "
                        + "kodzie jest przycisk „Kopiuj kod”. Domyślnie "
                        + "wyłączone.",
                Prefs.OTP_AUTO_DELETE, 0,
                new String[]{"Nigdy", "Po 24 godzinach", "Po 7 dniach"},
                false);
        host.settingsRows.choiceRow("Auto-czyszczenie promocji i spamu",
                "Rozmowy promocyjne i ze widoku Spam bez nowych "
                        + "wiadomości przez wybrany czas trafią do kosza "
                        + "(z kopią, do przywrócenia). Domyślnie wyłączone.",
                Prefs.AUTO_CLEANUP, 0,
                new String[]{"Nigdy", "Po 30 dniach", "Po 90 dniach"},
                false);
        host.settingsRows.sectionHeader("Kopia zapasowa");
        host.settingsBackup.backupAutoRow();
        host.settingsRows.actionRow("Hasło kopii zapasowej",
                Backup.hasPassword(host)
                        ? "Ustawione — kopie (automatyczne, ręczne i eksport) "
                                + "są szyfrowane hasłem (AES-256-GCM). Dotknij, "
                                + "aby zmienić albo usunąć hasło. Bez hasła "
                                + "kopii nie da się odtworzyć i nie ma "
                                + "odzyskiwania hasła."
                        : "Nie ustawione — plik kopii jest jawny i czytelny "
                                + "dla każdego z dostępem do pliku. Ustaw "
                                + "hasło, żeby kopie były szyfrowane "
                                + "(AES-256-GCM); bez hasła kopii nie da się "
                                + "odtworzyć i nie ma odzyskiwania hasła.",
                v -> host.settingsBackup.showBackupPasswordDialog());
        if (!Backup.folderUri(host).isEmpty() && !Backup.hasPassword(host)) {
            host.settingsBackup.plainConsentRow();
        }
        host.settingsRows.choiceRow("Częstotliwość kopii",
                "Jak często robić automatyczną kopię zapasową.",
                Prefs.BACKUP_FREQ, 0,
                new String[]{"Codziennie", "Co tydzień"}, true);
        host.folderView = host.settingsRows.infoRow("Folder kopii", host.settingsBackup.folderSummary());
        host.settingsRows.actionRow("Wybierz folder kopii",
                Backup.hasPassword(host)
                        ? "Bez wyboru kopia trafia do pamięci aplikacji (zniknie "
                                + "po jej odinstalowaniu). W wybranym folderze "
                                + "kopia jest szyfrowana hasłem, więc przetrwa "
                                + "odinstalowanie i zmianę telefonu."
                        : "Bez wyboru kopia trafia do prywatnej pamięci aplikacji "
                                + "(zniknie po jej odinstalowaniu). Uwaga: w "
                                + "wybranym folderze plik kopii jest JAWNY "
                                + "(niezaszyfrowany) — każdy z dostępem do "
                                + "folderu (inna aplikacja, komputer po USB, "
                                + "synchronizacja chmury) odczyta wszystkie "
                                + "wiadomości. Bez hasła albo świadomej zgody "
                                + "na jawne kopie automatyczna kopia do folderu "
                                + "jest wstrzymana.",
                v -> host.settingsBackup.pickBackupFolder());
        if (!Backup.folderUri(host).isEmpty()) {
            host.settingsRows.actionRow("Usuń wybór folderu",
                    "Kopie będą znowu trafiać do pamięci aplikacji.",
                    v -> {
                        Prefs.putString(host, Prefs.BACKUP_FOLDER, "");
                        host.recreate();
                    });
        }
        host.settingsRows.choiceRow("Zachowuj kopii",
                "Starsze kopie są usuwane automatycznie (rotacja).",
                Prefs.BACKUP_KEEP, 1,
                new String[]{"3 kopie", "7 kopii", "14 kopii", "30 kopii"}, false);
        host.backupStatusView = host.settingsRows.infoRow("Ostatnia kopia", host.settingsBackup.backupStatusText());
        host.settingsRows.actionRow("Zrób kopię teraz",
                "Natychmiast zapisuje kopię wszystkich SMS-ów i MMS-ów.",
                v -> host.settingsBackup.backupNow());
        host.backupsView = host.settingsRows.infoRow("Istniejące kopie", "Liczenie…");
        host.settingsRows.actionRow("Pokaż kopie zapasowe",
                "Lista plików kopii (nazwa, data, rozmiar) z możliwością "
                        + "usunięcia pojedynczej kopii.",
                v -> host.settingsBackup.showBackupsList());
        host.settingsRows.actionRow("Usuń wszystkie kopie zapasowe",
                "Kasuje pliki kopii z pamięci aplikacji i z wybranego folderu. "
                        + "Wiadomości w telefonie zostają.",
                v -> host.settingsBackup.confirmDeleteAllBackups());
        host.settingsRows.sectionHeader("Eksport i import");
        host.settingsRows.actionRow("Eksportuj kopię do pliku",
                Backup.hasPassword(host)
                        ? "Zapisze wszystkie SMS-y i MMS-y (ze zdjęciami, "
                                + "nagraniami i wideo) do pliku zaszyfrowanego "
                                + "hasłem kopii, w wybranym przez Ciebie miejscu."
                        : "Zapisze wszystkie SMS-y i MMS-y (ze zdjęciami, "
                                + "nagraniami i wideo) do JAWNEGO pliku JSON "
                                + "w wybranym przez Ciebie miejscu. Każdy "
                                + "z dostępem do pliku odczyta wszystkie "
                                + "wiadomości — ustaw hasło kopii, żeby "
                                + "eksport był szyfrowany.",
                v -> host.settingsMaintenance.startExport());
        host.settingsRows.actionRow("Importuj kopię z pliku",
                "Wczyta SMS-y i MMS-y z pliku kopii/eksportu (też ze starego "
                        + "formatu z samymi SMS-ami; zaszyfrowana kopia poprosi "
                        + "o hasło). Działa, gdy aplikacja jest domyślna. "
                        + "Duplikaty zostaną pominięte.",
                v -> host.settingsMaintenance.startImport());

        // 7. O aplikacji (dawniej System i aplikacja)
        category("system", host.getString(R.string.settings_cat_about), host.getString(R.string.settings_cat_about_desc), false);
        host.settingsRows.sectionHeader("System");
        host.defaultStatusView = host.settingsRows.infoRow("Domyślna aplikacja SMS", "Sprawdzanie…");
        host.settingsRows.actionRow("Ustaw jako domyślną aplikację SMS",
                "Bez tego aplikacja nie odbierze i nie zapisze nowych wiadomości.",
                v -> Util.requestDefaultRole(host));
        host.settingsRows.actionRow("Uprawnienia aplikacji",
                "Otwiera ustawienia systemu z uprawnieniami tej aplikacji.",
                v -> host.settingsMaintenance.openAppSettings());
        host.batteryStatusView = host.settingsRows.infoRow("Optymalizacja baterii", "Sprawdzanie…");
        host.settingsRows.actionRow("Wyłącz optymalizację baterii dla aplikacji",
                "Ważne na HONOR-ze: bez tego system może opóźniać powiadomienia o SMS-ach.",
                v -> host.settingsMaintenance.requestBatteryExemption());
        host.settingsRows.actionRow("Dlaczego aplikacja potrzebuje dostępu do wiadomości?",
                "Wyjaśnienie uprawnień i prywatności.",
                v -> Util.showPrivacyInfo(host));
        host.settingsRows.sectionHeader("Wersja i reset");
        host.settingsRows.actionRow("O aplikacji", "Wersja " + host.settingsMaintenance.appVersion() + " · Wiadomości",
                v -> host.settingsMaintenance.showAbout());
        host.settingsRows.actionRow("Resetuj ustawienia",
                "Przywraca ustawienia do domyślnych. Wiadomości zostają, a "
                        + "ustawienia prywatności, blokady i kopii zapasowej "
                        + "(w tym hasło kopii) są zachowywane.",
                v -> host.settingsMaintenance.confirmReset());
    }

    TextView toolButton(String text) {
        TextView b = new TextView(host);
        b.setText(text);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Ui.accentText(host));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Util.dp(host, 48));
        b.setPadding(Util.dp(host, 12), Util.dp(host, 6),
                Util.dp(host, 12), Util.dp(host, 6));
        b.setFocusable(true);
        b.setBackground(Ui.cardRipple(host, Ui.surfaceVariant(host), 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Util.dp(host, 6);
        b.setLayoutParams(lp);
        return b;
    }

    /** Kategoria ustawień rozwijana/zwijana spod nazwy; stan zapamiętywany. */
    void category(String key, String title, String description,
                          boolean defaultExpanded) {
        boolean expanded = Prefs.getBool(host, "kategoria_" + key, defaultExpanded);
        LinearLayout headerRow = new LinearLayout(host);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setMinimumHeight(Util.dp(host, 60));
        headerRow.setBackground(Ui.cardRipple(host, Ui.primaryContainer(host), 20));
        Ui.applyShadow(host, headerRow, Ui.cardElevationDp(host));
        headerRow.setFocusable(true);
        headerRow.setPadding(Util.dp(host, 14), Util.dp(host, 10),
                Util.dp(host, 14), Util.dp(host, 10));
        LinearLayout texts = new LinearLayout(host);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(host);
        t.setText(title);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Ui.onPrimaryContainer(host));
        texts.addView(t);
        TextView d = new TextView(host);
        d.setText(description);
        d.setTextSize(13);
        d.setLineSpacing(0, 1.2f);
        d.setPadding(0, Util.dp(host, 2), 0, 0);
        d.setTextColor(Ui.onPrimaryContainer(host));
        texts.addView(d);
        headerRow.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView arrow = new TextView(host);
        arrow.setText(expanded ? "▾" : "▸");
        arrow.setTextSize(20);
        arrow.setTextColor(Ui.onPrimaryContainer(host));
        arrow.setGravity(Gravity.CENTER);
        arrow.setMinWidth(Util.dp(host, 36));
        arrow.setMinHeight(Util.dp(host, 36));
        headerRow.addView(arrow);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(host, 12);
        host.content.addView(headerRow, lp);

        LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(expanded ? View.VISIBLE : View.GONE);
        host.content.addView(body);
        host.categoryBodies.add(body);
        host.categoryArrows.add(arrow);
        host.categoryKeys.add(key);
        host.categoryHeaders.add(headerRow);
        host.categoryTitles.add(title + " " + description);
        headerRow.setContentDescription("Kategoria " + title + ", "
                + (expanded ? "rozwinięta" : "zwinięta") + ". Kliknij, aby "
                + (expanded ? "zwinąć" : "rozwinąć") + ".");
        headerRow.setOnClickListener(v -> {
            boolean now = body.getVisibility() != View.VISIBLE;
            body.setVisibility(now ? View.VISIBLE : View.GONE);
            arrow.setText(now ? "▾" : "▸");
            Prefs.putBool(host, "kategoria_" + key, now);
            headerRow.setContentDescription("Kategoria " + title + ", "
                    + (now ? "rozwinięta" : "zwinięta") + ". Kliknij, aby "
                    + (now ? "zwinąć" : "rozwinąć") + ".");
        });
        host.currentCategory = body;
    }

    void setAllCategories(boolean expanded) {
        for (int i = 0; i < host.categoryBodies.size(); i++) {
            host.categoryBodies.get(i).setVisibility(expanded ? View.VISIBLE : View.GONE);
            host.categoryArrows.get(i).setText(expanded ? "▾" : "▸");
            Prefs.putBool(host, "kategoria_" + host.categoryKeys.get(i), expanded);
        }
    }
}
