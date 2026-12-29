package pl.piotr.wiadomosci;

import android.content.Context;
import android.content.SharedPreferences;

/** Ustawienia aplikacji zapisywane w SharedPreferences i stosowane w całej aplikacji. */
public final class Prefs {
    private Prefs() {}

    public static final String FILE = "ustawienia";

    // Wygląd
    public static final String THEME = "motyw";            // 0 system, 1 jasny, 2 ciemny
    public static final String GREEN = "odcien_zieleni";   // indeks koloru w Ui.COLOR_NAMES (0-2 zielenie, dalej tęcza)
    public static final String THEME_PRESET = "gotowy_motyw"; // indeks w Palette.THEME_NAMES albo -1 = Własny kolor
    public static final String FONT = "rozmiar_czcionki";  // 0 mała, 1 średnia, 2 duża
    /** Migracja wyglądu v0.14.4 wykonana (usunięte czcionki i motywy). */
    public static final String APPEARANCE_V144 = "wyglad_v144";
    public static final String AVATARS = "awatary_lista";
    // Powiadomienia
    public static final String NOTIF = "powiadomienia";
    public static final String NOTIF_PREVIEW = "powiadomienia_podglad";
    public static final String NOTIF_VIBRATE = "powiadomienia_wibracja";
    public static final String NOTIF_SOUND = "powiadomienia_dzwiek";
    public static final String NOTIF_QUICK_REPLY = "powiadomienia_szybka_odpowiedz";
    // Wiadomości
    public static final String DELIVERY = "raporty_doreczenia";
    public static final String COUNTER = "licznik_znakow";
    public static final String ENTER_SEND = "enter_wysyla";
    public static final String SIGNATURE = "podpis";
    public static final String AUTO_MMS = "auto_pobieranie_mms";
    public static final String LINK_PREVIEW = "podglad_linkow";
    public static final String VOICE_MESSAGES = "wiadomosci_glosowe";
    public static final String SEND_DELAY = "opoznienie_wysylki"; // indeks w ScheduledLogic.DELAY_SECONDS
    public static final String MMS_QUALITY = "jakosc_mms"; // indeks MmsQuality (0 oszczędna, 1 wysoka, 2 maksymalna)
    // Dual SIM i roaming (v0.15.0)
    /** Wybrana karta SIM do SMS/MMS: subId albo -1 = systemowa. */
    public static final String SIM_SUB_ID = "karta_sim_sub_id";
    /** Zgoda na automatyczne pobieranie MMS w roamingu. */
    public static final String MMS_ROAMING_AUTO = "mms_pobieranie_roaming";
    // Rozmowy
    public static final String MARK_READ = "oznaczaj_przeczytane";
    public static final String CONFIRM_DELETE = "potwierdzaj_usuwanie";
    public static final String TABS = "karty_rozmow";
    public static final String SWIPE_LEFT = "gest_w_lewo";   // akcja SwipeLogic
    public static final String SWIPE_RIGHT = "gest_w_prawo"; // akcja SwipeLogic
    // Kosz i kopia zapasowa
    public static final String TRASH_DAYS = "kosz_okres";       // indeks w BackupFormat.TRASH_DAYS_OPTIONS
    public static final String BACKUP_AUTO = "kopia_automatyczna";
    public static final String BACKUP_FREQ = "kopia_czestotliwosc"; // 0 codziennie, 1 co tydzień
    public static final String BACKUP_FOLDER = "kopia_folder_uri";
    public static final String BACKUP_KEEP = "kopia_ile_zachowac";  // indeks w Backup.KEEP_OPTIONS
    public static final String BACKUP_LAST = "kopia_ostatnia";
    public static final String BACKUP_ERROR = "kopia_blad";
    /** Liczba wiadomości w ostatniej udanej kopii (ochrona rotacji, H6). */
    public static final String BACKUP_LAST_COUNT = "kopia_ostatnia_liczba";
    /**
     * Hasło kopii opakowane kluczem Android Keystore (Backup) — nigdy
     * jawnie. Obecność wpisu oznacza ustawione hasło szyfrowania kopii.
     */
    public static final String BACKUP_PWD_WRAPPED = "kopia_haslo_opakowane";
    /**
     * Świadoma zgoda na jawne (niezaszyfrowane) kopie w wybranym
     * folderze SAF. Bez hasła i bez tej zgody automatyczna kopia do
     * folderu jest wstrzymana (W2).
     */
    public static final String BACKUP_PLAIN_OK = "kopia_jawna_potwierdzona";
    // Prywatność
    public static final String PREVIEW_ALL = "podglad_wszystkich_tresci";
    public static final String HIDE_PREVIEW = "ukrywaj_podglad_lista";
    public static final String APP_LOCK = "blokada_aplikacji";
    /** Indeks w APP_LOCK_TIMEOUT_MINUTES (0 = od razu po wyjściu do tła). */
    public static final String APP_LOCK_TIMEOUT = "blokada_timeout";
    /** FLAG_SECURE: ukrywaj treść w niedawnych aplikacjach i na zrzutach. */
    public static final String APP_LOCK_HIDE_RECENTS = "blokada_ukrywaj_niedawne";
    public static final String SPAM_FILTER = "filtr_nieznanych";
    // Przypomnienia, szablony, tło rozmowy, tryb „nie przeszkadzać” (v0.13.0)
    public static final String REMINDERS_ENABLED = "przypomnienia_wlaczone";
    public static final String QUICK_TEMPLATES_SHOW = "szybkie_szablony_pokazuj";
    public static final String QUICK_TEMPLATES_LIST = "szybkie_szablony_lista";
    public static final String CHAT_BG_PATTERN = "tlo_rozmowy_wzor"; // ThreadAppearanceLogic.BG_*
    public static final String CHAT_BG_PHOTO = "tlo_rozmowy_zdjecie"; // wersja pliku tła (0 = brak)
    public static final String CHAT_BG_DIM = "tlo_rozmowy_przyciemnienie"; // 0..80 (%)
    public static final String DND_ENABLED = "nie_przeszkadzac";
    public static final String DND_FROM = "nie_przeszkadzac_od"; // minuty doby
    public static final String DND_TO = "nie_przeszkadzac_do";   // minuty doby
    public static final String DND_ALLOW_PINNED = "nie_przeszkadzac_przypiete";

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static int getInt(Context c, String key, int def) { return sp(c).getInt(key, def); }
    public static boolean getBool(Context c, String key, boolean def) { return sp(c).getBoolean(key, def); }
    public static String getString(Context c, String key, String def) { return sp(c).getString(key, def); }

    public static void putInt(Context c, String key, int v) { sp(c).edit().putInt(key, v).apply(); }
    public static void putBool(Context c, String key, boolean v) { sp(c).edit().putBoolean(key, v).apply(); }
    public static void putString(Context c, String key, String v) { sp(c).edit().putString(key, v).apply(); }

    /** Czy ustawienie zostało kiedykolwiek zapisane (≠ wartość domyślna). */
    public static boolean has(Context c, String key) { return sp(c).contains(key); }

    public static int theme(Context c) { return getInt(c, THEME, 0); }
    public static int green(Context c) { return getInt(c, GREEN, 0); }
    public static boolean avatars(Context c) { return getBool(c, AVATARS, true); }

    /** Rozmiar czcionki wiadomości w sp wg ustawienia. */
    public static float messageTextSize(Context c) {
        switch (getInt(c, FONT, 1)) {
            case 0: return 14f;
            case 2: return 18.5f;
            default: return 16f;
        }
    }

    /**
     * Główne ustawienie „Podgląd wszystkich treści”.
     * Steruje podglądem na liście rozmów oraz treścią powiadomień
     * (też na ekranie blokady). Szczegółowe przełączniki są z nim
     * synchronizowane: główny = podgląd powiadomień WŁ. i ukrywanie
     * podglądu na liście WYŁ.
     */
    public static boolean previewAll(Context c) {
        if (sp(c).contains(PREVIEW_ALL)) return getBool(c, PREVIEW_ALL, true);
        // Migracja z v0.3.0: wyliczamy z dotychczasowych ustawień szczegółowych.
        return getBool(c, NOTIF_PREVIEW, true) && !getBool(c, HIDE_PREVIEW, false);
    }

    /** Ustawia główny przełącznik i synchronizuje ustawienia szczegółowe. */
    public static void setPreviewAll(Context c, boolean value) {
        sp(c).edit()
                .putBoolean(PREVIEW_ALL, value)
                .putBoolean(NOTIF_PREVIEW, value)
                .putBoolean(HIDE_PREVIEW, !value)
                .apply();
    }

    /** Po zmianie ustawienia szczegółowego przelicza główny przełącznik. */
    public static void syncPreviewAllFromDetails(Context c) {
        boolean value = getBool(c, NOTIF_PREVIEW, true)
                && !getBool(c, HIDE_PREVIEW, false);
        putBool(c, PREVIEW_ALL, value);
    }

    /**
     * Czy treść ma być widoczna w powiadomieniu (główne + szczegółowe).
     * Przy włączonej blokadzie aplikacji podgląd jest zawsze ukryty
     * (W1) — inaczej blokada nie chroniłaby nowych wiadomości.
     */
    public static boolean notifPreviewVisible(Context c) {
        if (getBool(c, APP_LOCK, false)) return false;
        return previewAll(c) && getBool(c, NOTIF_PREVIEW, true);
    }

    /** Czy automatyczny podgląd linków jest włączony (S6). */
    public static boolean linkPreviewEnabled(Context c) {
        // Brak zapisanego ustawienia = brak zgody: podgląd wyłączony,
        // a przy pierwszym linku aplikacja pyta o zgodę (LinkPreview).
        // Zapisany wybór użytkownika (też „włączone”) zostaje bez zmian.
        return has(c, LINK_PREVIEW) && getBool(c, LINK_PREVIEW, false);
    }

    /** Czy użytkownik już zdecydował o podglądzie linków. */
    public static boolean linkPreviewDecided(Context c) {
        return has(c, LINK_PREVIEW);
    }

    /** Opcje timeoutu blokady w minutach; indeks zapisywany w APP_LOCK_TIMEOUT. */
    public static final int[] APP_LOCK_TIMEOUT_MINUTES = {0, 1, 5, 15};
    public static final int APP_LOCK_TIMEOUT_DEFAULT_INDEX = 2; // 5 minut

    /** Timeout blokady w minutach (0 = blokuj od razu po wyjściu do tła). */
    public static int appLockTimeoutMinutes(Context c) {
        int idx = getInt(c, APP_LOCK_TIMEOUT, APP_LOCK_TIMEOUT_DEFAULT_INDEX);
        if (idx < 0 || idx >= APP_LOCK_TIMEOUT_MINUTES.length) {
            idx = APP_LOCK_TIMEOUT_DEFAULT_INDEX;
        }
        return APP_LOCK_TIMEOUT_MINUTES[idx];
    }

    /**
     * Czy ukrywać treść w niedawnych aplikacjach (FLAG_SECURE).
     * Domyślnie włączone; działa tylko przy włączonej blokadzie.
     */
    public static boolean hideRecents(Context c) {
        return getBool(c, APP_LOCK_HIDE_RECENTS, true);
    }

    /** Czy podgląd na liście rozmów ma być ukryty (główne lub szczegółowe). */
    public static boolean listPreviewHidden(Context c) {
        return !previewAll(c) || getBool(c, HIDE_PREVIEW, false);
    }

    /**
     * Jednorazowa migracja wyglądu przy aktualizacji do v0.14.4:
     * kasuje zapisany wybór czcionki (czcionka jest teraz zawsze
     * systemowa, bez wyboru) i migruje zapisany gotowy motyw
     * z listy 14 motywów na 7 (usunięte motywy na Spokojną zieleń,
     * Bursztyn i grafit na nowy indeks). Bezpieczna przy każdym
     * wywołaniu — po migracji ustawia flagę APPEARANCE_V144.
     */
    public static synchronized void migrateAppearanceV144(Context c) {
        SharedPreferences s = sp(c);
        if (s.getBoolean(APPEARANCE_V144, false)) return;
        SharedPreferences.Editor e = s.edit()
                .remove("rodzaj_czcionki")
                .remove("rodzaj_czcionki_v2")
                .putBoolean(APPEARANCE_V144, true);
        if (s.contains(THEME_PRESET)) {
            e.putInt(THEME_PRESET, Palette.migrateLegacyTheme(
                    s.getInt(THEME_PRESET, Palette.CUSTOM_THEME)));
        }
        e.apply();
    }

    /** Jakość załączników MMS (zdjęcia, wideo, głosówki); domyślnie Wysoka. */
    public static int mmsQuality(Context c) {
        return MmsQuality.safe(getInt(c, MMS_QUALITY, MmsQuality.DEFAULT));
    }

    /**
     * Wybrana karta SIM (subskrypcja) do wysyłki SMS i MMS.
     * Domyślnie -1, czyli karta systemowa — zachowanie jak przed
     * v0.15.0. Nieprawidłowa zapisana wartość też daje -1.
     * Sam wybór nie wymaga READ_PHONE_STATE; lista kart do wyboru
     * może go wymagać i wtedy UI pokazuje tylko opcję systemową
     * (Util.availableSubscriptions).
     */
    public static int simSubscriptionId(Context c) {
        return SimLogic.normalizeChosenSubId(
                getInt(c, SIM_SUB_ID, SimLogic.DEFAULT_SUB_ID));
    }

    /** Zapisuje wybór karty SIM (-1 albo nieprawidłowy = systemowa). */
    public static void setSimSubscriptionId(Context c, int subId) {
        putInt(c, SIM_SUB_ID, SimLogic.normalizeChosenSubId(subId));
    }

    /**
     * Czy MMS wolno pobierać automatycznie w roamingu. Domyślnie
     * TAK, bo tak działała aplikacja przed v0.15.0 (auto-pobieranie
     * nie sprawdzało roamingu) — aktualizacja nie może po cichu
     * przestać pobierać MMS. Użytkownik może to wyłączyć
     * w ustawieniach; wtedy MMS w roamingu czeka na liście
     * oczekujących z powiadomieniem, a ręczne „Pobierz MMS”
     * działa zawsze. Działa tylko razem z AUTO_MMS.
     */
    public static boolean mmsRoamingAutoDownload(Context c) {
        return getBool(c, MMS_ROAMING_AUTO, true);
    }

    public static void setMmsRoamingAutoDownload(Context c, boolean value) {
        putBool(c, MMS_ROAMING_AUTO, value);
    }

    /**
     * Gotowy motyw (Palette.THEME_NAMES) albo Palette.CUSTOM_THEME (-1),
     * gdy działa sam wybór koloru. Domyślnie -1, więc po aktualizacji
     * dotychczasowy wygląd i wybór koloru zostają bez zmian.
     */
    public static int themePreset(Context c) {
        migrateAppearanceV144(c);
        return Palette.safeTheme(getInt(c, THEME_PRESET, Palette.CUSTOM_THEME));
    }

    /** Indeks wybranego koloru aplikacji (zachowuje dawny wybór zieleni 0-2). */
    public static int colorIndex(Context c) {
        int v = green(c);
        return (v < 0 || v >= Ui.COLOR_NAMES.length) ? 0 : v;
    }

    /** Sygnatura wyglądu — zmiana wymusza odświeżenie ekranu. */
    public static String appearanceSignature(Context c) {
        return theme(c) + "|" + themePreset(c) + "|" + green(c) + "|" + getInt(c, FONT, 1) + "|"
                + Ui.systemWeightAdjustment(c) + "|" + avatars(c) + "|" + previewAll(c) + "|"
                + getBool(c, HIDE_PREVIEW, false) + "|"
                + getBool(c, SPAM_FILTER, false) + "|"
                + getInt(c, CHAT_BG_PATTERN, 0) + "|"
                + getInt(c, CHAT_BG_DIM, 55) + "|"
                + sp(c).getLong(CHAT_BG_PHOTO, 0);
    }

    /** Szybkie szablony: brak zapisu = domyślne, pusty zapis = brak. */
    public static java.util.List<String> quickTemplates(Context c) {
        if (!sp(c).contains(QUICK_TEMPLATES_LIST)) {
            return QuickTemplates.defaults();
        }
        return QuickTemplates.decode(getString(c, QUICK_TEMPLATES_LIST, ""));
    }

    public static void setQuickTemplates(Context c,
                                         java.util.List<String> templates) {
        putString(c, QUICK_TEMPLATES_LIST, QuickTemplates.encode(templates));
    }

    /** Czy tryb „nie przeszkadzać” jest aktywny w tej chwili. */
    public static boolean dndActiveNow(Context c) {
        return DndLogic.isActive(getBool(c, DND_ENABLED, false),
                getInt(c, DND_FROM, DndLogic.DEFAULT_FROM),
                getInt(c, DND_TO, DndLogic.DEFAULT_TO),
                DndLogic.minutesOfDay(System.currentTimeMillis()));
    }

    /**
     * Czy wyciszyć powiadomienie aplikacji dla rozmowy o podanym adresie
     * (harmonogram DND + opcjonalny wyjątek dla przypiętych rozmów).
     * Pusty adres (powiadomienie informacyjne) nie ma wyjątku.
     */
    public static boolean dndSilences(Context c, String address) {
        boolean pinned = address != null && !address.trim().isEmpty()
                && ThreadStateLogic.has(ThreadStates.maskFor(c, address),
                        ThreadStateLogic.PINNED);
        return DndLogic.shouldSilence(getBool(c, DND_ENABLED, false),
                getInt(c, DND_FROM, DndLogic.DEFAULT_FROM),
                getInt(c, DND_TO, DndLogic.DEFAULT_TO),
                DndLogic.minutesOfDay(System.currentTimeMillis()),
                pinned, getBool(c, DND_ALLOW_PINNED, false));
    }

    /** Okres przechowywania kosza w dniach (0 = nigdy nie czyść). */
    public static int trashDays(Context c) {
        int idx = getInt(c, TRASH_DAYS, 1);
        if (idx < 0 || idx >= BackupFormat.TRASH_DAYS_OPTIONS.length) idx = 1;
        return BackupFormat.TRASH_DAYS_OPTIONS[idx];
    }

    /**
     * Reset ustawień do domyślnych. Zachowuje flagę wyjaśnienia
     * uprawnień, ustawienia kopii zapasowej i kosza oraz ustawienia
     * prywatności i blokady (S8) — reset wyglądu nie może po cichu
     * wyłączać blokady, przywracać podglądów treści ani kasować
     * hasła kopii.
     */
    public static void reset(Context c) {
        SharedPreferences s = sp(c);
        String[] keepBool = {
                "wyjasniono_uprawnienia",
                BACKUP_AUTO, BACKUP_PLAIN_OK,
                PREVIEW_ALL, NOTIF_PREVIEW, HIDE_PREVIEW,
                NOTIF_QUICK_REPLY, LINK_PREVIEW, AUTO_MMS, MMS_ROAMING_AUTO,
                APP_LOCK, APP_LOCK_HIDE_RECENTS, SPAM_FILTER,
                DND_ENABLED, DND_ALLOW_PINNED,
        };
        String[] keepInt = {
                SIM_SUB_ID,
                BACKUP_FREQ, BACKUP_KEEP, TRASH_DAYS,
                APP_LOCK_TIMEOUT, DND_FROM, DND_TO,
        };
        String[] keepString = {BACKUP_FOLDER, BACKUP_ERROR, BACKUP_PWD_WRAPPED};
        String[] keepLong = {BACKUP_LAST, BACKUP_LAST_COUNT};
        java.util.Map<String, Object> saved = new java.util.HashMap<>();
        for (String k : keepBool) {
            if (s.contains(k)) saved.put(k, s.getBoolean(k, false));
        }
        for (String k : keepInt) {
            if (s.contains(k)) saved.put(k, s.getInt(k, 0));
        }
        for (String k : keepString) {
            if (s.contains(k)) saved.put(k, s.getString(k, ""));
        }
        for (String k : keepLong) {
            if (s.contains(k)) saved.put(k, s.getLong(k, 0));
        }
        SharedPreferences.Editor e = s.edit().clear();
        for (java.util.Map.Entry<String, Object> entry : saved.entrySet()) {
            Object v = entry.getValue();
            if (v instanceof Boolean) e.putBoolean(entry.getKey(), (Boolean) v);
            else if (v instanceof Integer) e.putInt(entry.getKey(), (Integer) v);
            else if (v instanceof Long) e.putLong(entry.getKey(), (Long) v);
            else if (v instanceof String) e.putString(entry.getKey(), (String) v);
        }
        e.apply();
    }
}
