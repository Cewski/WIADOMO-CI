package pl.piotr.wiadomosci;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.provider.Telephony;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;


import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Rozbudowany ekran Ustawień — wszystkie opcje zapisywane w SharedPreferences i stosowane od razu. */
public class SettingsActivity extends Activity {

    private LinearLayout content;
    private LinearLayout currentCategory;
    private final java.util.List<LinearLayout> categoryBodies = new ArrayList<>();
    private final java.util.List<TextView> categoryArrows = new ArrayList<>();
    private final java.util.List<String> categoryKeys = new ArrayList<>();
    private TextView statsView;
    private TextView backupStatusView;
    private TextView backupsView;
    private TextView folderView;
    private TextView trashView;
    private TextView defaultStatusView;
    private TextView batteryStatusView;

    private static final int REQ_EXPORT = 501;
    private static final int REQ_IMPORT = 502;
    private static final int REQ_FOLDER = 503;
    private static final int REQ_BG_PHOTO = 504;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (AppLock.gate(this, this::buildUi)) return;
        buildUi();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (AppLock.onActivityResult(requestCode, resultCode)) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQ_BG_PHOTO) {
            final Uri uri = data.getData();
            Toast.makeText(this, "Zapisywanie zdjęcia tła…",
                    Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                boolean ok = ChatBackground.savePhoto(this, uri);
                runOnUiThread(() -> {
                    Toast.makeText(this, ok
                                    ? "Ustawiono własne zdjęcie tła rozmowy."
                                    : "Nie udało się zapisać zdjęcia tła.",
                            Toast.LENGTH_LONG).show();
                    if (ok) recreate();
                });
            }).start();
            return;
        }
        if (requestCode == REQ_EXPORT) exportTo(data.getData());
        if (requestCode == REQ_IMPORT) importFrom(data.getData());
        if (requestCode == REQ_FOLDER) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {}
            Prefs.putString(this, Prefs.BACKUP_FOLDER, uri.toString());
            Backup.schedule(this);
            String blocked = Backup.safPlainBlockedReason(this);
            Toast.makeText(this, blocked != null
                            ? "Folder ustawiony, ale automatyczna kopia do niego "
                                    + "jest wstrzymana: plik byłby jawny "
                                    + "(niezaszyfrowany). Ustaw hasło kopii "
                                    + "albo potwierdź jawne kopie w ustawieniach."
                            : "Folder kopii zapasowej ustawiony.",
                    Toast.LENGTH_LONG).show();
            recreate();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatuses();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.bg(this));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.topBar(this));
        header.setPadding(Util.dp(this, 4), Util.dp(this, 8),
                Util.dp(this, 12), Util.dp(this, 8));
        TextView back = new TextView(this);
        back.setText("←");
        back.setTextSize(22);
        back.setTextColor(Ui.onTopBar(this));
        back.setGravity(Gravity.CENTER);
        back.setMinWidth(Util.dp(this, 48));
        back.setMinHeight(Util.dp(this, 48));
        back.setPadding(Util.dp(this, 8), Util.dp(this, 2), Util.dp(this, 10), Util.dp(this, 2));
        back.setContentDescription("Wróć");
        back.setOnClickListener(v -> finish());
        header.addView(back);
        View gear = Ui.gearIcon(this, 26, Ui.onTopBar(this));
        gear.setContentDescription("Ustawienia");
        LinearLayout.LayoutParams gearLp = new LinearLayout.LayoutParams(
                Util.dp(this, 26), Util.dp(this, 26));
        gearLp.rightMargin = Util.dp(this, 10);
        header.addView(gear, gearLp);
        TextView title = new TextView(this);
        title.setText("Ustawienia");
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.onTopBar(this));
        header.addView(title);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Util.dp(this, 12), Util.dp(this, 6),
                Util.dp(this, 12), Util.dp(this, 20));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        Ui.applySystemBars(this);
        Ui.applyWindowInsets(root, header, content);

        buildSections();
        Backup.schedule(this);
        Ui.applyFont(this, root);
        refreshStatuses();
        loadStats();
    }

    // ---------- budowanie sekcji ----------

    private void buildSections() {
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.END);
        TextView expandAll = toolButton("Rozwiń wszystkie");
        expandAll.setOnClickListener(v -> setAllCategories(true));
        TextView collapseAll = toolButton("Zwiń wszystkie");
        collapseAll.setOnClickListener(v -> setAllCategories(false));
        tools.addView(expandAll);
        tools.addView(collapseAll);
        content.addView(tools);
        // 0. Podgląd wszystkich treści — główny przełącznik prywatności
        category("podglad", "👁️  Podgląd treści", "Widoczność treści na liście i w powiadomieniach", true);
        previewAllRow();

        // 1. Wygląd
        category("wyglad", "🎨  Wygląd", "Motyw i kolory", true);
        fontWeightRow();
        choiceRow("Tryb wyświetlania", "Systemowy, jasny albo ciemny — niezależnie od ustawień telefonu. Gotowe motywy poniżej działają w obu trybach.",
                Prefs.THEME, 0, new String[]{"Systemowy", "Jasny", "Ciemny"}, true);
        themePresetRow();
        colorPaletteRow();
        choiceRow("Rozmiar czcionki wiadomości", "Wielkość tekstu w dymkach rozmów.",
                Prefs.FONT, 1, new String[]{"Mała", "Średnia", "Duża"}, true);
        switchRow("Awatary na liście rozmów", "Okrągłe inicjały przy każdej rozmowie.",
                Prefs.AVATARS, true);
        choiceRow("Tło rozmowy — wzór",
                "Delikatny wzór za dymkami: kwadraciki, zygzaki, siatka albo ukośne "
                        + "linie. Dla pojedynczej rozmowy zmienisz go w jej "
                        + "menu (⋮ → „Tło rozmowy”). Własne zdjęcie poniżej "
                        + "zastępuje wzór, chyba że rozmowa ma własny wzór.",
                Prefs.CHAT_BG_PATTERN, ThreadAppearanceLogic.BG_NONE,
                ThreadAppearanceLogic.BG_NAMES, true);
        actionRow("Tło rozmowy — własne zdjęcie",
                ChatBackground.hasPhoto(this)
                        ? "Ustawione. Dotknij, aby wybrać inne zdjęcie. Zdjęcie "
                                + "jest kopiowane do pamięci aplikacji i nigdzie "
                                + "nie jest wysyłane."
                        : "Wybierz zdjęcie z galerii jako tło rozmów. Zostanie "
                                + "skopiowane do pamięci aplikacji (bez uprawnień "
                                + "do galerii) i nigdzie nie będzie wysyłane.",
                v -> pickChatBgPhoto());
        if (ChatBackground.hasPhoto(this)) {
            actionRow("Usuń zdjęcie tła",
                    "Rozmowy wrócą do wzoru wybranego powyżej.",
                    v -> {
                        ChatBackground.clearPhoto(this);
                        recreate();
                    });
            dimSliderRow();
        }

        // 2. Powiadomienia
        category("powiadomienia", "🔔  Powiadomienia", "Dźwięk, wibracja i podgląd", false);
        switchRow("Powiadomienia o nowych wiadomościach",
                "Czy pokazywać powiadomienie, gdy przyjdzie SMS lub MMS.",
                Prefs.NOTIF, true);
        switchRow("Podgląd treści w powiadomieniu",
                "Wyłączone: powiadomienie pokazuje tylko „Nowa wiadomość”, bez treści. "
                        + "Powiązane z głównym ustawieniem „Podgląd wszystkich treści”.",
                Prefs.NOTIF_PREVIEW, true,
                () -> { Prefs.syncPreviewAllFromDetails(this); recreate(); });
        switchRow("Wibracja", "Telefon zawibruje przy nowej wiadomości.",
                Prefs.NOTIF_VIBRATE, true);
        switchRow("Dźwięk", "Domyślny dźwięk powiadomienia. Wyłączone: ciche powiadomienia.",
                Prefs.NOTIF_SOUND, true);
        switchRow("Szybka odpowiedź z powiadomienia",
                "Powiadomienie o nowej wiadomości ma przycisk „Odpowiedz” — "
                        + "wpisujesz odpowiedź bez otwierania aplikacji, a rozmowa "
                        + "oznacza się jako przeczytana. Obok jest też zawsze "
                        + "„Oznacz jako przeczytane”. Rozmowy wyciszone i zablokowane "
                        + "nadal nie pokazują powiadomień.",
                Prefs.NOTIF_QUICK_REPLY, true);
        switchRow("Przypomnienia o nieodpisanej rozmowie",
                "W rozmowie (⋮) albo po długim przytrzymaniu rozmowy na "
                        + "liście ustawisz przypomnienie: za godzinę, za 3 "
                        + "godziny albo jutro rano. Powiadomienie otworzy "
                        + "rozmowę albo oznaczy ją jako przeczytaną. "
                        + "Wyłączenie usuwa aktywne przypomnienia.",
                Prefs.REMINDERS_ENABLED, true,
                () -> {
                    if (!Prefs.getBool(this, Prefs.REMINDERS_ENABLED, true)) {
                        Reminders.cancelAll(this);
                    }
                });
        actionRow("Aktywne przypomnienia",
                Reminders.count(this) == 0
                        ? "Brak aktywnych przypomnień. Lista jest na ekranie "
                                + "zaplanowanych wiadomości."
                        : "Aktywnych przypomnień: " + Reminders.count(this)
                                + ". Dotknij, aby je zobaczyć albo anulować.",
                v -> startActivity(new Intent(this, ScheduledActivity.class)));
        switchRow("Tryb „nie przeszkadzać” w aplikacji",
                "W wybranych godzinach aplikacja nie pokazuje powiadomień "
                        + "(wiadomości nadal przychodzą i zapisują się, a "
                        + "licznik na ikonie działa). Harmonogram może "
                        + "przechodzić przez północ, np. 22:00–07:00. "
                        + "Obecnie: " + DndLogic.describe(
                                Prefs.getBool(this, Prefs.DND_ENABLED, false),
                                Prefs.getInt(this, Prefs.DND_FROM,
                                        DndLogic.DEFAULT_FROM),
                                Prefs.getInt(this, Prefs.DND_TO,
                                        DndLogic.DEFAULT_TO))
                        + (Prefs.dndActiveNow(this) ? " — aktywny teraz." : "."),
                Prefs.DND_ENABLED, false, this::recreate);
        dndTimeRow("Nie przeszkadzać od", Prefs.DND_FROM,
                DndLogic.DEFAULT_FROM);
        dndTimeRow("Nie przeszkadzać do", Prefs.DND_TO, DndLogic.DEFAULT_TO);
        switchRow("Wyjątek: przypięte rozmowy",
                "Włączone: powiadomienia z przypiętych rozmów pokazują się "
                        + "także w godzinach „nie przeszkadzać”.",
                Prefs.DND_ALLOW_PINNED, false);
        infoRow("Licznik na ikonie i skróty",
                "Liczba nieprzeczytanych pokazuje się na ikonie tam, gdzie "
                        + "launcher to wspiera (na HONOR-ze liczy się z aktywnych "
                        + "powiadomień aplikacji; część launcherów wymaga "
                        + "osobnych uprawnień, których aplikacja nie prosi). "
                        + "Długie przytrzymanie ikony daje skróty: Nowa "
                        + "wiadomość, Kosz, Archiwum i Szukaj.");

        // 3. Wiadomości
        category("wiadomosci", "✉️  Wiadomości", "Wysyłka, MMS-y i linki", false);
        switchRow("Raporty doręczenia SMS",
                "W dymku zobaczysz status: wysyłanie / wysłano / doręczono. "
                        + "Zależy od operatora i telefonu odbiorcy.",
                Prefs.DELIVERY, false);
        switchRow("Licznik znaków", "Nad polem pisania: liczba znaków i części SMS.",
                Prefs.COUNTER, true);
        switchRow("Wysyłanie klawiszem Enter",
                "Enter na klawiaturze wysyła wiadomość zamiast nowej linii.",
                Prefs.ENTER_SEND, false);
        actionRow("Podpis do SMS-ów",
                signatureSummary(),
                v -> editSignature());
        switchRow("Automatyczne pobieranie MMS",
                "Włączone: treść MMS pobierze się sama z serwera operatora. "
                        + "Wyłączone: dostaniesz powiadomienie „MMS do pobrania” "
                        + "i pobierzesz go przyciskiem na liście rozmów.",
                Prefs.AUTO_MMS, true);
        switchRow("Pobieranie MMS w roamingu",
                "Włączone: MMS pobierze się automatycznie także za granicą "
                        + "(może kosztować u operatora). Wyłączone: w roamingu "
                        + "MMS poczeka na liście, pobierzesz go ręcznie albo "
                        + "po powrocie do sieci macierzystej.",
                Prefs.MMS_ROAMING_AUTO, true);
        actionRow("Karta SIM do SMS i MMS",
                simSummary(),
                v -> showSimPicker());
        switchRow("Automatyczny podgląd linków",
                "W rozmowie pod linkiem pokaże się karta z tytułem, opisem i obrazem strony. "
                        + "Aplikacja łączy się wtedy ze stroną z linku, co ujawnia tej stronie "
                        + "Twój adres IP i fakt otwarcia rozmowy. Domyślnie wyłączone; "
                        + "przy pierwszym linku aplikacja zapyta o zgodę. Wyłączone: "
                        + "linki nadal są klikalne, ale nic nie jest pobierane.",
                Prefs.LINK_PREVIEW, false);
        choiceRow("Jakość zdjęć MMS",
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
        infoRow("Wideo MMS",
                "W rozmowie przycisk 📎 pozwala załączyć wideo z galerii "
                        + "albo nagrać je aparatem (bez uprawnienia do kamery). "
                        + "Wideo jest kompresowane do limitu wybranej jakości "
                        + "MMS (Oszczędna ok. 100 KB/15 s, Wysoka ok. 280 KB/"
                        + "30 s, Maksymalna ok. 580 KB/60 s); przed wysyłką "
                        + "zobaczysz podgląd oraz informację o jakości "
                        + "i rozmiarze.");
        choiceRow("Opóźnienie wysyłki",
                "Po dotknięciu ➤ wiadomość czeka tyle sekund i pokazuje pasek "
                        + "„Wysyłanie… Cofnij” — Cofnij przywraca treść (i załącznik) "
                        + "do pola pisania. Działa dla SMS oraz MMS ze zdjęciem/wideo.",
                Prefs.SEND_DELAY, 0, ScheduledLogic.DELAY_NAMES, false);
        actionRow("Zaplanowane wiadomości",
                scheduledSummary(),
                v -> startActivity(new Intent(this, ScheduledActivity.class)));
        switchRow("Szybkie szablony nad polem pisania",
                "Pasek chipów nad polem pisania w rozmowie — dotknięcie "
                        + "wstawia tekst do wiadomości (nie wysyła jej).",
                Prefs.QUICK_TEMPLATES_SHOW, true);
        actionRow("Edytuj szybkie szablony",
                "Obecnie: " + templatesSummary()
                        + ". Dodawanie, edycja i usuwanie szablonów.",
                v -> showTemplatesEditor());
        switchRow("Wiadomości głosowe",
                "Przycisk mikrofonu przy polu pisania: nagrywasz głos, "
                        + "odsłuchujesz i wysyłasz jako MMS. Maksymalna "
                        + "długość zależy od jakości MMS: Oszczędna 1 min, "
                        + "Wysoka 2 min, Maksymalna 4 min. Mikrofon działa "
                        + "tylko podczas nagrywania.",
                Prefs.VOICE_MESSAGES, true);

        // 4. Rozmowy
        category("rozmowy", "💬  Rozmowy", "Karty, przeczytane i usuwanie", false);
        switchRow("Oznaczaj jako przeczytane po otwarciu",
                "Otwarcie rozmowy usuwa oznaczenie nieprzeczytanych wiadomości.",
                Prefs.MARK_READ, true);
        switchRow("Karty rozmów jak w przeglądarce",
                "Otwarte rozmowy pokazują się jako karty na górze ekranu rozmowy. "
                        + "Każda karta pamięta swój szkic wiadomości, a otwarte karty "
                        + "zostają po zamknięciu aplikacji. Wyłączone: jedna rozmowa naraz.",
                Prefs.TABS, true);
        choiceRow("Gest przesunięcia w prawo",
                "Przesuń rozmowę na liście w prawo, aby wykonać tę akcję. "
                        + "Po akcji pojawia się pasek „Cofnij” (usuwanie idzie przez kosz).",
                Prefs.SWIPE_RIGHT, SwipeLogic.DEFAULT_RIGHT,
                SwipeLogic.ACTION_NAMES, false);
        choiceRow("Gest przesunięcia w lewo",
                "Przesuń rozmowę na liście w lewo, aby wykonać tę akcję. "
                        + "„Brak” wyłącza gest w tę stronę. Długie przytrzymanie "
                        + "nadal otwiera menu rozmowy.",
                Prefs.SWIPE_LEFT, SwipeLogic.DEFAULT_LEFT,
                SwipeLogic.ACTION_NAMES, false);
        switchRow("Potwierdzaj usuwanie",
                "Pytaj przed usunięciem rozmowy lub wiadomości. "
                        + "Usuwanie jest w menu długiego przytrzymania rozmowy albo dymka.",
                Prefs.CONFIRM_DELETE, true);

        // 5. Prywatność i bezpieczeństwo
        category("prywatnosc", "🔒  Prywatność i bezpieczeństwo", "Blokada i filtr numerów", false);
        switchRow("Ukrywaj podgląd na liście rozmów",
                "Zamiast treści ostatniej wiadomości lista pokaże „Wiadomość ukryta”. "
                        + "Powiązane z głównym ustawieniem „Podgląd wszystkich treści”.",
                Prefs.HIDE_PREVIEW, false,
                () -> { Prefs.syncPreviewAllFromDetails(this); recreate(); });
        switchRow("Blokada aplikacji",
                "Przy otwarciu aplikacji wymagaj odcisku palca lub PIN-u urządzenia. "
                        + "Przy włączonej blokadzie treść powiadomień jest ukryta, "
                        + "a wyłączenie blokady i eksport kopii wymagają ponownego "
                        + "potwierdzenia odciskiem/PIN-em. Blokada chroni przed osobą "
                        + "z odblokowanym telefonem w ręku; nie szyfruje bazy wiadomości.",
                Prefs.APP_LOCK, false);
        choiceRow("Blokuj ponownie po wyjściu z aplikacji",
                "Po powrocie do aplikacji po takim czasie w tle znowu wymagaj "
                        + "odcisku palca lub PIN-u. „Od razu” blokuje przy każdym "
                        + "wyjściu do innej aplikacji.",
                Prefs.APP_LOCK_TIMEOUT, Prefs.APP_LOCK_TIMEOUT_DEFAULT_INDEX,
                new String[]{"Od razu", "Po 1 minucie", "Po 5 minutach",
                        "Po 15 minutach"}, false);
        switchRow("Ukrywaj treść w niedawnych aplikacjach",
                "Przy włączonej blokadzie miniatura aplikacji w przełączniku "
                        + "zadań nie pokazuje treści rozmów, a zrzuty ekranu "
                        + "z aplikacji są zablokowane. Domyślnie włączone.",
                Prefs.APP_LOCK_HIDE_RECENTS, true,
                () -> AppLock.applyFlagSecure(this));
        switchRow("Filtr nieznanych numerów",
                "Rozmowy od numerów spoza kontaktów trafią pod osobny przycisk "
                        + "„Nieznane numery”. Wiadomości od firm (np. kody) zostają na liście.",
                Prefs.SPAM_FILTER, false);

        // 6. Dane i kopia zapasowa
        category("dane", "🗄️  Dane i kopia zapasowa", "Kosz, kopia automatyczna, eksport i import", false);
        statsView = infoRow("Statystyki", "Liczenie…");
        trashView = infoRow("Kosz", "Liczenie…");
        actionRow("Otwórz kosz",
                "Usunięte rozmowy i wiadomości do przywrócenia albo usunięcia na stałe.",
                v -> startActivity(new Intent(this, TrashActivity.class)));
        choiceRow("Przechowuj kosz przez",
                "Po tym czasie wpisy w koszu kasują się same.",
                Prefs.TRASH_DAYS, 1,
                new String[]{"7 dni", "30 dni", "90 dni", "Nigdy nie czyść"}, true);
        backupAutoRow();
        actionRow("Hasło kopii zapasowej",
                Backup.hasPassword(this)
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
                v -> showBackupPasswordDialog());
        if (!Backup.folderUri(this).isEmpty() && !Backup.hasPassword(this)) {
            plainConsentRow();
        }
        choiceRow("Częstotliwość kopii",
                "Jak często robić automatyczną kopię zapasową.",
                Prefs.BACKUP_FREQ, 0,
                new String[]{"Codziennie", "Co tydzień"}, true);
        folderView = infoRow("Folder kopii", folderSummary());
        actionRow("Wybierz folder kopii",
                Backup.hasPassword(this)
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
                v -> pickBackupFolder());
        if (!Backup.folderUri(this).isEmpty()) {
            actionRow("Usuń wybór folderu",
                    "Kopie będą znowu trafiać do pamięci aplikacji.",
                    v -> {
                        Prefs.putString(this, Prefs.BACKUP_FOLDER, "");
                        recreate();
                    });
        }
        choiceRow("Zachowuj kopii",
                "Starsze kopie są usuwane automatycznie (rotacja).",
                Prefs.BACKUP_KEEP, 1,
                new String[]{"3 kopie", "7 kopii", "14 kopii", "30 kopii"}, false);
        backupStatusView = infoRow("Ostatnia kopia", backupStatusText());
        actionRow("Zrób kopię teraz",
                "Natychmiast zapisuje kopię wszystkich SMS-ów i MMS-ów.",
                v -> backupNow());
        backupsView = infoRow("Istniejące kopie", "Liczenie…");
        actionRow("Pokaż kopie zapasowe",
                "Lista plików kopii (nazwa, data, rozmiar) z możliwością "
                        + "usunięcia pojedynczej kopii.",
                v -> showBackupsList());
        actionRow("Usuń wszystkie kopie zapasowe",
                "Kasuje pliki kopii z pamięci aplikacji i z wybranego folderu. "
                        + "Wiadomości w telefonie zostają.",
                v -> confirmDeleteAllBackups());
        actionRow("Eksportuj kopię do pliku",
                Backup.hasPassword(this)
                        ? "Zapisze wszystkie SMS-y i MMS-y (ze zdjęciami, "
                                + "nagraniami i wideo) do pliku zaszyfrowanego "
                                + "hasłem kopii, w wybranym przez Ciebie miejscu."
                        : "Zapisze wszystkie SMS-y i MMS-y (ze zdjęciami, "
                                + "nagraniami i wideo) do JAWNEGO pliku JSON "
                                + "w wybranym przez Ciebie miejscu. Każdy "
                                + "z dostępem do pliku odczyta wszystkie "
                                + "wiadomości — ustaw hasło kopii, żeby "
                                + "eksport był szyfrowany.",
                v -> startExport());
        actionRow("Importuj kopię z pliku",
                "Wczyta SMS-y i MMS-y z pliku kopii/eksportu (też ze starego "
                        + "formatu z samymi SMS-ami; zaszyfrowana kopia poprosi "
                        + "o hasło). Działa, gdy aplikacja jest domyślna. "
                        + "Duplikaty zostaną pominięte.",
                v -> startImport());

        // 7. System i aplikacja
        category("system", "📱  System i aplikacja", "Domyślna aplikacja, uprawnienia, reset", false);
        defaultStatusView = infoRow("Domyślna aplikacja SMS", "Sprawdzanie…");
        actionRow("Ustaw jako domyślną aplikację SMS",
                "Bez tego aplikacja nie odbierze i nie zapisze nowych wiadomości.",
                v -> Util.requestDefaultRole(this));
        actionRow("Uprawnienia aplikacji",
                "Otwiera ustawienia systemu z uprawnieniami tej aplikacji.",
                v -> openAppSettings());
        batteryStatusView = infoRow("Optymalizacja baterii", "Sprawdzanie…");
        actionRow("Wyłącz optymalizację baterii dla aplikacji",
                "Ważne na HONOR-ze: bez tego system może opóźniać powiadomienia o SMS-ach.",
                v -> requestBatteryExemption());
        actionRow("Dlaczego aplikacja potrzebuje dostępu do wiadomości?",
                "Wyjaśnienie uprawnień i prywatności.",
                v -> Util.showPrivacyInfo(this));
        actionRow("O aplikacji", "Wersja " + appVersion() + " · Wiadomości",
                v -> showAbout());
        actionRow("Resetuj ustawienia",
                "Przywraca ustawienia do domyślnych. Wiadomości zostają, a "
                        + "ustawienia prywatności, blokady i kopii zapasowej "
                        + "(w tym hasło kopii) są zachowywane.",
                v -> confirmReset());
    }

    // ---------- elementy UI ----------

    private TextView toolButton(String text) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Ui.accentText(this));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Util.dp(this, 48));
        b.setPadding(Util.dp(this, 10), Util.dp(this, 4),
                Util.dp(this, 10), Util.dp(this, 4));
        b.setBackground(Ui.ripple(this, Ui.surfaceVariant(this), 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Util.dp(this, 6);
        b.setLayoutParams(lp);
        return b;
    }

    /** Kategoria ustawień rozwijana/zwijana spod nazwy; stan zapamiętywany. */
    private void category(String key, String title, String description,
                          boolean defaultExpanded) {
        boolean expanded = Prefs.getBool(this, "kategoria_" + key, defaultExpanded);
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setMinimumHeight(Util.dp(this, 52));
        headerRow.setBackground(Ui.ripple(this, Ui.primaryContainer(this), 20));
        headerRow.setPadding(Util.dp(this, 12), Util.dp(this, 7),
                Util.dp(this, 12), Util.dp(this, 7));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Ui.onPrimaryContainer(this));
        texts.addView(t);
        TextView d = new TextView(this);
        d.setText(description);
        d.setTextSize(12.5f);
        d.setTextColor(Ui.onPrimaryContainer(this));
        texts.addView(d);
        headerRow.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView arrow = new TextView(this);
        arrow.setText(expanded ? "▾" : "▸");
        arrow.setTextSize(20);
        arrow.setTextColor(Ui.onPrimaryContainer(this));
        arrow.setGravity(Gravity.CENTER);
        arrow.setMinWidth(Util.dp(this, 48));
        arrow.setMinHeight(Util.dp(this, 48));
        headerRow.addView(arrow);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 10);
        content.addView(headerRow, lp);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(expanded ? View.VISIBLE : View.GONE);
        content.addView(body);
        categoryBodies.add(body);
        categoryArrows.add(arrow);
        categoryKeys.add(key);
        headerRow.setContentDescription("Kategoria " + title + ", "
                + (expanded ? "rozwinięta" : "zwinięta") + ". Kliknij, aby "
                + (expanded ? "zwinąć" : "rozwinąć") + ".");
        headerRow.setOnClickListener(v -> {
            boolean now = body.getVisibility() != View.VISIBLE;
            body.setVisibility(now ? View.VISIBLE : View.GONE);
            arrow.setText(now ? "▾" : "▸");
            Prefs.putBool(this, "kategoria_" + key, now);
            headerRow.setContentDescription("Kategoria " + title + ", "
                    + (now ? "rozwinięta" : "zwinięta") + ". Kliknij, aby "
                    + (now ? "zwinąć" : "rozwinąć") + ".");
        });
        currentCategory = body;
    }

    private void setAllCategories(boolean expanded) {
        for (int i = 0; i < categoryBodies.size(); i++) {
            categoryBodies.get(i).setVisibility(expanded ? View.VISIBLE : View.GONE);
            categoryArrows.get(i).setText(expanded ? "▾" : "▸");
            Prefs.putBool(this, "kategoria_" + categoryKeys.get(i), expanded);
        }
    }

    /** Przełącznik Material w kolorach aplikacji. */
    private void tintSwitch(Switch sw) {
        Ui.tintSwitch(this, sw);
    }

    /** Grubość czcionki — automatyczna, z ustawień systemu (bez suwaka). */
    private void fontWeightRow() {
        int adj = Ui.systemWeightAdjustment(this);
        String desc = "Aplikacja zawsze używa czcionki ustawionej w systemie "
                + "telefonu — nie ma osobnego wyboru czcionki. Wielkość "
                + "czcionki, grubość i rozmiary elementów dopasowują się "
                + "automatycznie do ustawień systemu, wielkości ekranu "
                + "i rozdzielczości (np. „Pogrubiony tekst” w Ustawieniach "
                + "systemu). "
                + (adj > 0 ? "System zgłasza pogrubienie +" + adj + "."
                        : "System nie zgłasza pogrubienia.");
        LinearLayout row = rowBase("Czcionka: systemowa", desc);
        TextView preview = new TextView(this);
        preview.setText("Aa ąęść 123");
        preview.setTextSize(16);
        preview.setTextColor(Ui.text(this));
        preview.setTypeface(Ui.font(this, false));
        preview.setPadding(Util.dp(this, 10), 0, 0, 0);
        row.addView(preview);
    }

    /**
     * Gotowe motywy jako rozwijana lista (v0.14.3): zwinięta pokazuje
     * aktywny motyw z próbkami kolorów, rozwinięta wszystkie motywy
     * z podglądem i zaznaczeniem wyboru oraz „Własny kolor”.
     * Wybór zwija listę i odświeża ekran w nowym motywie.
     */
    private void themePresetRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(Ui.rounded(this, Ui.surface(this), 20));
        row.setElevation(Util.dp(this, 1));
        row.setPadding(Util.dp(this, 12), Util.dp(this, 8),
                Util.dp(this, 12), Util.dp(this, 8));
        final int current = Prefs.themePreset(this);
        final boolean expanded = Prefs.getBool(this, "motywy_rozwiniete", false);

        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setMinimumHeight(Util.dp(this, 52));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("Gotowy motyw");
        title.setTextSize(15.5f);
        title.setTextColor(Ui.text(this));
        texts.addView(title);
        TextView summary = new TextView(this);
        summary.setText(Palette.isTheme(current)
                ? "Aktywny: " + Palette.THEME_NAMES[current] + ". "
                        + Palette.THEME_DESCRIPTIONS[current] + "."
                : "Aktywny: Własny kolor ("
                        + Ui.COLOR_NAMES[Prefs.colorIndex(this)] + ").");
        summary.setTextSize(13);
        summary.setTextColor(Ui.muted(this));
        summary.setPadding(0, Util.dp(this, 2), 0, 0);
        texts.addView(summary);
        headerRow.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headerRow.addView(themeSwatchStrip(Palette.isTheme(current)
                ? Ui.themeSwatches(this, current)
                : new int[]{Ui.swatch(this, Prefs.colorIndex(this)),
                        Ui.primaryContainer(this), Ui.bubbleOut(this),
                        Ui.bg(this)}));
        final TextView arrow = new TextView(this);
        arrow.setText(expanded ? "▾" : "▸");
        arrow.setTextSize(20);
        arrow.setTextColor(Ui.accentText(this));
        arrow.setGravity(Gravity.CENTER);
        arrow.setMinWidth(Util.dp(this, 48));
        arrow.setMinHeight(Util.dp(this, 48));
        headerRow.addView(arrow);
        row.addView(headerRow);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setVisibility(expanded ? View.VISIBLE : View.GONE);
        TextView hint = new TextView(this);
        hint.setText("Motyw zmienia akcent, pasek górny, tła i dymki "
                + "w trybie jasnym i ciemnym.");
        hint.setTextSize(13);
        hint.setTextColor(Ui.muted(this));
        hint.setPadding(0, Util.dp(this, 4), 0, 0);
        list.addView(hint);
        for (int i = 0; i < Palette.THEME_NAMES.length; i++) {
            list.addView(themeChoiceRow(i, i == current));
        }
        list.addView(themeChoiceRow(Palette.CUSTOM_THEME,
                !Palette.isTheme(current)));
        row.addView(list);

        headerRow.setContentDescription("Gotowy motyw, aktywny: "
                + (Palette.isTheme(current)
                        ? Palette.THEME_NAMES[current] : "Własny kolor")
                + ". Lista " + (expanded ? "rozwinięta" : "zwinięta")
                + ". Kliknij, aby " + (expanded ? "zwinąć" : "rozwinąć")
                + " listę motywów.");
        headerRow.setClickable(true);
        headerRow.setFocusable(true);
        headerRow.setOnClickListener(v -> {
            boolean now = list.getVisibility() != View.VISIBLE;
            list.setVisibility(now ? View.VISIBLE : View.GONE);
            arrow.setText(now ? "▾" : "▸");
            Prefs.putBool(this, "motywy_rozwiniete", now);
            headerRow.setContentDescription("Gotowy motyw, aktywny: "
                    + (Palette.isTheme(current)
                            ? Palette.THEME_NAMES[current] : "Własny kolor")
                    + ". Lista " + (now ? "rozwinięta" : "zwinięta")
                    + ". Kliknij, aby " + (now ? "zwinąć" : "rozwinąć")
                    + " listę motywów.");
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 4);
        currentCategory.addView(row, lp);
    }

    /** Pasek kwadratowych próbek kolorów motywu. */
    private View themeSwatchStrip(int[] swatches) {
        LinearLayout samples = new LinearLayout(this);
        samples.setOrientation(LinearLayout.HORIZONTAL);
        for (int color : swatches) {
            View sample = new View(this);
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setColor(color);
            bg.setCornerRadius(0);
            bg.setStroke(Util.dp(this, 1), Ui.outline(this));
            sample.setBackground(bg);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    Util.dp(this, 20), Util.dp(this, 20));
            slp.rightMargin = Util.dp(this, 3);
            samples.addView(sample, slp);
        }
        return samples;
    }

    /** Wiersz jednego motywu: próbki kolorów, nazwa, opis i znacznik wyboru. */
    private View themeChoiceRow(final int theme, boolean selected) {
        boolean custom = !Palette.isTheme(theme);
        String name = custom ? "Własny kolor" : Palette.THEME_NAMES[theme];
        String desc = custom
                ? "Sam kolor z palety poniżej: "
                        + Ui.COLOR_NAMES[Prefs.colorIndex(this)]
                : Palette.THEME_DESCRIPTIONS[theme];
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setMinimumHeight(Util.dp(this, 52));
        item.setPadding(Util.dp(this, 8), Util.dp(this, 4),
                Util.dp(this, 8), Util.dp(this, 4));
        item.setBackground(selected
                ? Ui.ripple(this, Ui.primaryContainer(this), 16)
                : Ui.ripple(this, Ui.surfaceVariant(this), 16));
        // Podgląd: akcent, pasek górny, dymek własny, tło.
        int[] swatches = custom
                ? new int[]{Ui.swatch(this, Prefs.colorIndex(this)),
                        Ui.primaryContainer(this), Ui.bubbleOut(this), Ui.bg(this)}
                : Ui.themeSwatches(this, theme);
        item.addView(themeSwatchStrip(swatches));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(Util.dp(this, 8), 0, Util.dp(this, 8), 0);
        TextView t = new TextView(this);
        t.setText(name);
        t.setTextSize(15);
        t.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setTextColor(selected ? Ui.onPrimaryContainer(this) : Ui.text(this));
        texts.addView(t);
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(12.5f);
        d.setTextColor(selected ? Ui.onPrimaryContainer(this) : Ui.muted(this));
        texts.addView(d);
        item.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView check = new TextView(this);
        check.setText(selected ? "✓" : "");
        check.setTextSize(20);
        check.setTypeface(Typeface.DEFAULT_BOLD);
        check.setTextColor(Ui.onPrimaryContainer(this));
        check.setGravity(Gravity.CENTER);
        check.setMinWidth(Util.dp(this, 48));
        check.setMinHeight(Util.dp(this, 48));
        item.addView(check);
        item.setContentDescription("Motyw " + name + ". " + desc
                + (selected ? ". Wybrany." : ". Kliknij, aby wybrać."));
        item.setClickable(true);
        item.setFocusable(true);
        item.setOnClickListener(v -> {
            Prefs.putInt(this, Prefs.THEME_PRESET, theme);
            Prefs.putBool(this, "motywy_rozwiniete", false);
            recreate();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 4);
        item.setLayoutParams(lp);
        return item;
    }

    /** Wybór koloru aplikacji — paleta kwadratowych próbek. */
    private void colorPaletteRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(Ui.rounded(this, Ui.surface(this), 20));
        row.setElevation(Util.dp(this, 1));
        row.setPadding(Util.dp(this, 12), Util.dp(this, 8),
                Util.dp(this, 12), Util.dp(this, 8));
        TextView title = new TextView(this);
        title.setText("Własny kolor");
        title.setTextSize(15.5f);
        title.setTextColor(Ui.text(this));
        row.addView(title);
        TextView summary = new TextView(this);
        boolean customActive = !Palette.isTheme(Prefs.themePreset(this));
        summary.setText(customActive
                ? "Aktywny: kolor pasków, przycisków i dymków Twoich wiadomości: "
                        + Ui.COLOR_NAMES[Prefs.colorIndex(this)] + "."
                : "Wybranie koloru przełączy wygląd z gotowego motywu na "
                        + "własny kolor: "
                        + Ui.COLOR_NAMES[Prefs.colorIndex(this)] + ".");
        summary.setTextSize(13);
        summary.setTextColor(Ui.muted(this));
        summary.setPadding(0, Util.dp(this, 2), 0, Util.dp(this, 4));
        row.addView(summary);
        int selected = customActive ? Prefs.colorIndex(this) : -1;
        LinearLayout gridRow = null;
        for (int i = 0; i < Ui.COLOR_NAMES.length; i++) {
            if (i % 5 == 0) {
                gridRow = new LinearLayout(this);
                gridRow.setOrientation(LinearLayout.HORIZONTAL);
                row.addView(gridRow);
            }
            final int idx = i;
            TextView sw = new TextView(this);
            sw.setText(i == selected ? "✓" : "");
            sw.setTextColor(Palette.onAccent(Ui.swatch(this, i)));
            sw.setTextSize(20);
            sw.setTypeface(Typeface.DEFAULT_BOLD);
            sw.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setColor(Ui.swatch(this, i));
            bg.setCornerRadius(0);
            if (i == selected) {
                bg.setStroke(Util.dp(this, 3), Ui.text(this));
            }
            sw.setBackground(bg);
            sw.setContentDescription("Kolor " + Ui.COLOR_NAMES[i]
                    + (i == selected ? ", wybrany" : ""));
            sw.setClickable(true);
            sw.setFocusable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Util.dp(this, 48), Util.dp(this, 48));
            lp.setMargins(0, Util.dp(this, 3), Util.dp(this, 6), Util.dp(this, 3));
            sw.setLayoutParams(lp);
            sw.setOnClickListener(v -> {
                Prefs.putInt(this, Prefs.GREEN, idx);
                Prefs.putInt(this, Prefs.THEME_PRESET, Palette.CUSTOM_THEME);
                recreate();
            });
            gridRow.addView(sw);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 4);
        currentCategory.addView(row, lp);
    }

    private LinearLayout rowBase(String title, String summary) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.ripple(this, Ui.surface(this), 20));
        row.setElevation(Util.dp(this, 1));
        row.setMinimumHeight(Util.dp(this, 52));
        row.setPadding(Util.dp(this, 12), Util.dp(this, 9),
                Util.dp(this, 12), Util.dp(this, 9));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setSingleLine(false);
        t.setEllipsize(null);
        t.setTextSize(15.5f);
        t.setTextColor(Ui.text(this));
        texts.addView(t);
        if (summary != null && !summary.isEmpty()) {
            TextView s = new TextView(this);
            s.setText(summary);
            s.setSingleLine(false);
            s.setEllipsize(null);
            s.setTextSize(13);
            s.setTextColor(Ui.muted(this));
            s.setPadding(0, Util.dp(this, 2), 0, 0);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 4);
        (currentCategory != null ? currentCategory : content).addView(row, lp);
        return row;
    }

    /** Główny przełącznik „Podgląd wszystkich treści” z synchronizacją szczegółów. */
    private void previewAllRow() {
        LinearLayout row = rowBase("Podgląd wszystkich treści",
                "Jeden przełącznik dla wszystkich podglądów: ostatnia wiadomość "
                        + "na liście rozmów oraz treść powiadomień, także na ekranie "
                        + "blokady. Wyłączone: na liście zobaczysz „🔒 Wiadomość ukryta”, "
                        + "a powiadomienie pokaże tylko „Nowa wiadomość”. "
                        + "Przełączenie ustawia też szczegółowe opcje podglądu poniżej.");
        Switch sw = new Switch(this);
        tintSwitch(sw);
        sw.setChecked(Prefs.previewAll(this));
        sw.setOnCheckedChangeListener((button, checked) -> {
            Prefs.setPreviewAll(this, checked);
            recreate();
        });
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        row.addView(sw);
    }

    private void switchRow(String title, String summary, String key, boolean def) {
        switchRow(title, summary, key, def, null);
    }

    /** Blokuje rekurencję przełącznika blokady przy re-autoryzacji. */
    private boolean lockToggleGuard = false;

    private void switchRow(String title, String summary, String key, boolean def,
                           Runnable afterChange) {
        LinearLayout row = rowBase(title, summary);
        Switch sw = new Switch(this);
        tintSwitch(sw);
        sw.setChecked(Prefs.getBool(this, key, def));
        sw.setOnCheckedChangeListener((button, checked) -> {
            if (Prefs.APP_LOCK.equals(key) && lockToggleGuard) return;
            if (Prefs.APP_LOCK.equals(key) && checked && !AppLock.deviceSecure(this)) {
                lockToggleGuard = true;
                button.setChecked(false);
                lockToggleGuard = false;
                Toast.makeText(this,
                        "Najpierw ustaw blokadę ekranu (PIN, wzór lub odcisk palca) "
                                + "w ustawieniach telefonu.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (Prefs.APP_LOCK.equals(key) && !checked
                    && Prefs.getBool(this, Prefs.APP_LOCK, false)) {
                // Wyłączenie blokady wymaga ponownej autoryzacji (S8):
                // sama odblokowana sesja nie wystarcza.
                lockToggleGuard = true;
                button.setChecked(true);
                lockToggleGuard = false;
                AppLock.reauthenticate(this, "Wyłącz blokadę aplikacji",
                        () -> {
                            Prefs.putBool(this, Prefs.APP_LOCK, false);
                            AppLock.applyFlagSecure(this);
                            lockToggleGuard = true;
                            sw.setChecked(false);
                            lockToggleGuard = false;
                            Toast.makeText(this, "Blokada aplikacji wyłączona.",
                                    Toast.LENGTH_SHORT).show();
                            if (afterChange != null) afterChange.run();
                        });
                return;
            }
            Prefs.putBool(this, key, checked);
            if (Prefs.APP_LOCK.equals(key) && checked) {
                AppLock.markUnlocked();
                AppLock.applyFlagSecure(this);
            }
            if (afterChange != null) afterChange.run();
        });
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        row.addView(sw);
    }

    private void choiceRow(String title, String summary, String key, int def,
                           String[] options, boolean recreateAfter) {
        LinearLayout row = rowBase(title, summary);
        TextView value = new TextView(this);
        value.setText(options[clamp(Prefs.getInt(this, key, def), options.length)]);
        value.setTextSize(14);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        value.setTextColor(Ui.accentText(this));
        value.setGravity(Gravity.END);
        value.setPadding(Util.dp(this, 10), 0, 0, 0);
        row.addView(value);
        row.setOnClickListener(v -> Ui.dialog(this)
                .setTitle(title)
                .setSingleChoiceItems(options, clamp(Prefs.getInt(this, key, def), options.length),
                        (dialog, which) -> {
                            Prefs.putInt(this, key, which);
                            dialog.dismiss();
                            if (recreateAfter) recreate();
                            else value.setText(options[which]);
                        })
                .setNegativeButton("Anuluj", null)
                .show());
    }

    private void actionRow(String title, String summary, View.OnClickListener listener) {
        LinearLayout row = rowBase(title, summary);
        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextSize(20);
        arrow.setTextColor(Ui.muted(this));
        arrow.setPadding(Util.dp(this, 10), 0, 0, 0);
        row.addView(arrow);
        row.setOnClickListener(listener);
    }

    private TextView infoRow(String title, String summary) {
        LinearLayout row = rowBase(title, summary);
        // Zwracamy TextView podsumowania, żeby dało się je aktualizować.
        LinearLayout texts = (LinearLayout) row.getChildAt(0);
        return (TextView) texts.getChildAt(1);
    }

    private int clamp(int v, int size) {
        return (v < 0 || v >= size) ? 0 : v;
    }

    // ---------- akcje ----------

    /** Wybór zdjęcia tła rozmowy (SAF, bez uprawnienia do galerii). */
    private void pickChatBgPhoto() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(i, REQ_BG_PHOTO);
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się otworzyć wyboru zdjęcia.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Suwak przyciemnienia zdjęcia tła (0–80%). */
    private void dimSliderRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(Ui.ripple(this, Ui.surface(this), 20));
        row.setElevation(Util.dp(this, 1));
        row.setPadding(Util.dp(this, 12), Util.dp(this, 9),
                Util.dp(this, 12), Util.dp(this, 9));
        int current = Prefs.getInt(this, Prefs.CHAT_BG_DIM, 55);
        TextView title = new TextView(this);
        title.setText("Przyciemnienie zdjęcia tła: " + current + "%");
        title.setTextSize(15.5f);
        title.setTextColor(Ui.text(this));
        row.addView(title);
        TextView summary = new TextView(this);
        summary.setText("Zdjęcie jest przykrywane kolorem tła rozmowy — "
                + "wyższa wartość = spokojniejsze zdjęcie i lepsza "
                + "czytelność dymków (w ciemnym trybie przyciemnia, "
                + "w jasnym rozjaśnia).");
        summary.setTextSize(13);
        summary.setTextColor(Ui.muted(this));
        summary.setPadding(0, Util.dp(this, 2), 0, Util.dp(this, 4));
        row.addView(summary);
        SeekBar seek = new SeekBar(this);
        seek.setMax(80);
        seek.setProgress(Math.max(0, Math.min(80, current)));
        seek.setMinHeight(Util.dp(this, 48));
        Ui.squareSeekBar(this, seek);
        seek.setContentDescription("Przyciemnienie zdjęcia tła w procentach");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value,
                                                    boolean fromUser) {
                title.setText("Przyciemnienie zdjęcia tła: " + value + "%");
                if (fromUser) Prefs.putInt(SettingsActivity.this,
                        Prefs.CHAT_BG_DIM, value);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        row.addView(seek);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 4);
        (currentCategory != null ? currentCategory : content).addView(row, lp);
    }

    /** Godzina początku/końca trybu „nie przeszkadzać” (dialog systemowy). */
    private void dndTimeRow(String title, final String key, int def) {
        int value = Prefs.getInt(this, key, def);
        actionRow(title, "Obecnie: " + DndLogic.format(value)
                        + ". Dotknij, aby zmienić godzinę.",
                v -> {
                    int cur = DndLogic.normalize(Prefs.getInt(this, key, def));
                    new android.app.TimePickerDialog(this,
                            (view, hour, minute) -> {
                                Prefs.putInt(this, key, hour * 60 + minute);
                                recreate();
                            }, cur / 60, cur % 60, true).show();
                });
    }

    private String simSummary() {
        int subId = Prefs.simSubscriptionId(this);
        if (subId < 0) return "Obecnie: systemowa (domyślna).";
        for (Util.SimOption o : Util.availableSubscriptions(this)) {
            if (o.subscriptionId == subId) return "Obecnie: " + o.label + ".";
        }
        return "Obecnie: wybrana karta (id " + subId + ").";
    }

    private void showSimPicker() {
        java.util.List<Util.SimOption> options =
                Util.availableSubscriptions(this);
        java.util.List<String> labels = new java.util.ArrayList<>();
        labels.add(SimLogic.DEFAULT_LABEL);
        for (Util.SimOption o : options) labels.add(o.label);
        int current = Prefs.simSubscriptionId(this);
        int checked = 0;
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).subscriptionId == current) checked = i + 1;
        }
        Ui.dialog(this)
                .setTitle("Karta SIM do SMS i MMS")
                .setMessage(options.isEmpty()
                        ? "Telefon nie udostępnia liście kart bez dodatkowego "
                                + "uprawnienia, którego aplikacja celowo nie "
                                + "wymaga. Wiadomości wysyła karta systemowa."
                        : "Wybrana karta wysyła SMS-y i MMS-y. Przy błędzie "
                                + "karty aplikacja wraca do systemowej.")
                .setSingleChoiceItems(labels.toArray(new String[0]), checked,
                        (d, which) -> {
                            Prefs.setSimSubscriptionId(this, which == 0
                                    ? -1 : options.get(which - 1).subscriptionId);
                            d.dismiss();
                            recreate();
                        })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private String templatesSummary() {
        java.util.List<String> templates = Prefs.quickTemplates(this);
        if (templates.isEmpty()) return "brak szablonów";
        StringBuilder sb = new StringBuilder();
        for (String t : templates) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("„").append(t).append("”");
        }
        return sb.toString();
    }

    /** Edytor szybkich szablonów: lista z edycją, usuwaniem i dodawaniem. */
    private void showTemplatesEditor() {
        java.util.List<String> templates = Prefs.quickTemplates(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Util.dp(this, 10), Util.dp(this, 6),
                Util.dp(this, 10), Util.dp(this, 8));
        AlertDialog[] holder = new AlertDialog[1];
        if (templates.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Brak szablonów. Dodaj pierwszy przyciskiem poniżej.");
            empty.setTextColor(Ui.muted(this));
            empty.setPadding(Util.dp(this, 8), Util.dp(this, 8),
                    Util.dp(this, 8), Util.dp(this, 8));
            list.addView(empty);
        }
        for (int i = 0; i < templates.size(); i++) {
            final int index = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Util.dp(this, 48));
            row.setPadding(Util.dp(this, 8), Util.dp(this, 3),
                    Util.dp(this, 2), Util.dp(this, 3));
            row.setBackground(Ui.ripple(this, Ui.surface(this), 16));
            TextView name = new TextView(this);
            name.setText(templates.get(i));
            // Długi szablon zawija się na kilka linii (v0.15.0),
            // nie jest ucinany; przyciski zostają po prawej.
            name.setSingleLine(false);
            name.setMaxLines(Integer.MAX_VALUE);
            name.setEllipsize(null);
            name.setTextSize(15.5f);
            name.setTextColor(Ui.text(this));
            row.addView(name, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView edit = new TextView(this);
            edit.setText("✎");
            edit.setTextSize(18);
            edit.setTextColor(Ui.accentText(this));
            edit.setGravity(Gravity.CENTER);
            edit.setMinWidth(Util.dp(this, 48));
            edit.setMinHeight(Util.dp(this, 48));
            edit.setContentDescription("Edytuj szablon: " + templates.get(i));
            edit.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                editTemplate(index);
            });
            row.addView(edit);
            TextView delete = new TextView(this);
            delete.setText("🗑");
            delete.setTextSize(17);
            delete.setGravity(Gravity.CENTER);
            delete.setMinWidth(Util.dp(this, 48));
            delete.setMinHeight(Util.dp(this, 48));
            delete.setContentDescription("Usuń szablon: " + templates.get(i));
            delete.setOnClickListener(v -> {
                Prefs.setQuickTemplates(this, QuickTemplates.removed(
                        Prefs.quickTemplates(this), index));
                if (holder[0] != null) holder[0].dismiss();
                showTemplatesEditor();
            });
            row.addView(delete);
            list.addView(row);
        }
        TextView add = new TextView(this);
        add.setText("＋ Dodaj szablon");
        add.setTextSize(15.5f);
        add.setTypeface(Typeface.DEFAULT_BOLD);
        add.setTextColor(Ui.accentText(this));
        add.setGravity(Gravity.CENTER);
        add.setMinHeight(Util.dp(this, 48));
        add.setBackground(Ui.ripple(this, Ui.surfaceVariant(this), 16));
        add.setContentDescription("Dodaj nowy szybki szablon");
        add.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            editTemplate(-1);
        });
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        addLp.topMargin = Util.dp(this, 8);
        list.addView(add, addLp);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        holder[0] = Ui.dialog(this)
                .setTitle("Szybkie szablony")
                .setView(scroll)
                .setPositiveButton("Gotowe", (d, w) -> recreate())
                .show();
        Ui.applyFont(this, list);
    }

    /** Dodawanie (index = -1) albo edycja jednego szablonu. */
    private void editTemplate(final int index) {
        java.util.List<String> templates = Prefs.quickTemplates(this);
        EditText input = new EditText(this);
        input.setTextColor(Ui.text(this));
        input.setHintTextColor(Ui.muted(this));
        input.setHint("np. Będę za 10 minut");
        if (index >= 0 && index < templates.size()) {
            input.setText(templates.get(index));
            input.setSelection(input.getText().length());
        }
        input.setSingleLine(false);
        input.setMaxLines(6);
        input.setHorizontallyScrolling(false);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setPadding(Util.dp(this, 16), Util.dp(this, 10),
                Util.dp(this, 16), Util.dp(this, 10));
        Ui.dialog(this)
                .setTitle(index < 0 ? "Nowy szablon" : "Edytuj szablon")
                .setMessage("Szablon pojawi się jako chip nad polem pisania; "
                        + "dotknięcie wstawi go do wiadomości.")
                .setView(input)
                .setPositiveButton("Zapisz", (d, w) -> {
                    String candidate = input.getText().toString();
                    java.util.List<String> current = Prefs.quickTemplates(this);
                    String error = QuickTemplates.validate(current, candidate,
                            index);
                    if (error != null) {
                        Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                        showTemplatesEditor();
                        return;
                    }
                    Prefs.setQuickTemplates(this, index < 0
                            ? QuickTemplates.added(current, candidate)
                            : QuickTemplates.updated(current, index, candidate));
                    showTemplatesEditor();
                })
                .setNegativeButton("Anuluj", (d, w) -> showTemplatesEditor())
                .show();
    }

    private String scheduledSummary() {
        int count = ScheduledMessages.count(this);
        String base = count == 0
                ? "Brak zaplanowanych. W rozmowie: ⋮ → „Zaplanuj wiadomość” "
                        + "albo długie przytrzymanie przycisku ➤. Tylko SMS; "
                        + "MMS-a z załącznikiem nie da się zaplanować."
                : "Czeka na wysyłkę: " + count + ". Dotknij, aby edytować, "
                        + "wysłać od razu albo anulować.";
        if (!ScheduledMessages.canExact(this)) {
            base += " System nie pozwala na dokładne alarmy — wysyłka może "
                    + "spóźnić się o kilka–kilkanaście minut (włączysz je "
                    + "na ekranie zaplanowanych wiadomości).";
        }
        return base;
    }

    private String signatureSummary() {
        String sig = Prefs.getString(this, Prefs.SIGNATURE, "").trim();
        return sig.isEmpty()
                ? "Tekst dodawany na końcu każdego wysyłanego SMS-a. Obecnie: brak."
                : "Obecnie: „" + sig + "”";
    }

    private void editSignature() {
        EditText input = new EditText(this);
        input.setTextColor(Ui.text(this));
        input.setHintTextColor(Ui.muted(this));
        input.setHint("np. Pozdrawiam, Jan");
        input.setText(Prefs.getString(this, Prefs.SIGNATURE, ""));
        input.setSelection(input.getText().length());
        Ui.dialog(this)
                .setTitle("Podpis do SMS-ów")
                .setMessage("Zostanie dodany na końcu każdego wysyłanego SMS-a. "
                        + "Puste pole = brak podpisu.")
                .setView(input)
                .setPositiveButton("Zapisz", (d, w) -> {
                    Prefs.putString(this, Prefs.SIGNATURE, input.getText().toString().trim());
                    recreate();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private String folderSummary() {
        String uri = Backup.folderUri(this);
        if (uri.isEmpty()) {
            return "Pamięć aplikacji (bez wybranego folderu)"
                    + (Backup.hasPassword(this)
                            ? " — kopie szyfrowane hasłem."
                            : " — kopie jawne, ale w prywatnej pamięci aplikacji.");
        }
        String state = Backup.hasPassword(this)
                ? "kopie szyfrowane hasłem"
                : Backup.plainFolderConsent(this)
                        ? "UWAGA: kopie jawne (niezaszyfrowane) za Twoją zgodą"
                        : "automatyczna kopia wstrzymana (brak hasła i zgody"
                                + " na jawne kopie)";
        return "Wybrany folder: " + Uri.decode(uri) + "\n" + state + ".";
    }

    private String backupStatusText() {
        long last = Backup.lastBackupAt(this);
        String err = Backup.lastError(this);
        String base = last > 0
                ? Util.formatDateTime(last)
                : "jeszcze nie wykonano";
        String paused = Backup.autoEnabled(this)
                ? Backup.safPlainBlockedReason(this) : null;
        if (paused != null) {
            return base + "\n⚠ " + paused;
        }
        if (err != null && !err.isEmpty()) {
            return base + "\n⚠ " + err;
        }
        return base;
    }


    /**
     * Wyraźny przełącznik automatycznej kopii. Wyłączenie zatrzymuje
     * harmonogram (JobScheduler) i nadrabianie przy otwarciu oraz pyta,
     * czy usunąć też dotychczasowe kopie.
     */
    private void backupAutoRow() {
        String paused = Backup.safPlainBlockedReason(this);
        LinearLayout row = rowBase("Automatyczna kopia zapasowa",
                "Włączone: aplikacja sama zapisuje kopię wszystkich SMS-ów "
                        + "i MMS-ów (ze zdjęciami, nagraniami i wideo) — "
                        + "tylko lokalnie, nic nie wysyła w sieć. Wyłączone: "
                        + "żadna kopia nie powstanie sama. "
                        + (Backup.hasPassword(this)
                                ? "Kopie są szyfrowane hasłem."
                                : "Bez hasła plik kopii jest jawny i zawiera "
                                        + "treść wszystkich wiadomości.")
                        + (paused != null ? "\n⚠ " + paused : ""));
        Switch sw = new Switch(this);
        tintSwitch(sw);
        sw.setContentDescription("Automatyczna kopia zapasowa");
        sw.setChecked(Backup.autoEnabled(this));
        sw.setOnCheckedChangeListener((button, checked) -> {
            Prefs.putBool(this, Prefs.BACKUP_AUTO, checked);
            Backup.schedule(this); // wyłączenie kasuje zadanie JobScheduler
            if (checked) {
                Toast.makeText(this, "Automatyczna kopia zapasowa włączona.",
                        Toast.LENGTH_SHORT).show();
            } else {
                askDeleteBackupsAfterDisable();
            }
            refreshStatuses();
        });
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        row.addView(sw);
    }

    /** Po wyłączeniu kopii: zapytaj, czy usunąć dotychczasowe pliki kopii. */
    private void askDeleteBackupsAfterDisable() {
        new Thread(() -> {
            java.util.List<Backup.BackupFile> files = Backup.listBackups(this);
            long bytes = 0;
            for (Backup.BackupFile b : files) if (b.size > 0) bytes += b.size;
            final int count = files.size();
            final long total = bytes;
            runOnUiThread(() -> {
                if (count == 0) {
                    Toast.makeText(this,
                            "Automatyczna kopia zapasowa wyłączona. Brak kopii do usunięcia.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                Ui.dialog(this)
                        .setTitle("Automatyczna kopia wyłączona")
                        .setMessage("Na telefonie jest " + count
                                + (count == 1 ? " kopia" : " kopii")
                                + " (" + Backup.formatSize(total) + "). "
                                + "Usunąć też dotychczasowe kopie? "
                                + "Wiadomości w telefonie zostaną.")
                        .setPositiveButton("Usuń kopie", (d, w) -> deleteAllBackups())
                        .setNegativeButton("Zostaw kopie", null)
                        .show();
            });
        }).start();
    }

    private void refreshBackupsInfo() {
        if (backupsView == null) return;
        new Thread(() -> {
            java.util.List<Backup.BackupFile> files = Backup.listBackups(this);
            long bytes = 0;
            for (Backup.BackupFile b : files) if (b.size > 0) bytes += b.size;
            final String text = files.isEmpty()
                    ? "Brak kopii zapasowych."
                    : files.size() + (files.size() == 1 ? " kopia" : " kopii")
                            + " · razem " + Backup.formatSize(bytes)
                            + (Backup.folderUri(this).isEmpty()
                                    ? " (pamięć aplikacji)" : " (pamięć aplikacji i wybrany folder)");
            runOnUiThread(() -> {
                if (backupsView != null) backupsView.setText(text);
            });
        }).start();
    }

    /** Lista istniejących kopii z usuwaniem pojedynczej. */
    private void showBackupsList() {
        new Thread(() -> {
            java.util.List<Backup.BackupFile> files = Backup.listBackups(this);
            runOnUiThread(() -> {
                if (files.isEmpty()) {
                    Ui.dialog(this)
                            .setTitle("Kopie zapasowe")
                            .setMessage("Brak kopii zapasowych.")
                            .setPositiveButton("Zamknij", null)
                            .show();
                    return;
                }
                LinearLayout list = new LinearLayout(this);
                list.setOrientation(LinearLayout.VERTICAL);
                list.setPadding(Util.dp(this, 10), Util.dp(this, 6),
                        Util.dp(this, 10), Util.dp(this, 6));
                final AlertDialog[] holder = new AlertDialog[1];
                for (Backup.BackupFile b : files) {
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setMinimumHeight(Util.dp(this, 52));
                    row.setPadding(Util.dp(this, 10), Util.dp(this, 6),
                            Util.dp(this, 6), Util.dp(this, 6));
                    row.setBackground(Ui.ripple(this, Ui.surface(this), 16));
                    LinearLayout texts = new LinearLayout(this);
                    texts.setOrientation(LinearLayout.VERTICAL);
                    TextView name = new TextView(this);
                    name.setText(b.name);
                    name.setTextSize(13.5f);
                    name.setTextColor(Ui.text(this));
                    texts.addView(name);
                    TextView meta = new TextView(this);
                    meta.setText((b.modified > 0
                                    ? Util.formatDateTime(b.modified) + " · " : "")
                            + Backup.formatSize(b.size) + " · "
                            + (b.inFolder ? "wybrany folder" : "pamięć aplikacji"));
                    meta.setTextSize(12.5f);
                    meta.setTextColor(Ui.muted(this));
                    texts.addView(meta);
                    row.addView(texts, new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    TextView del = new TextView(this);
                    del.setText("Usuń");
                    del.setTextSize(14);
                    del.setTypeface(Typeface.DEFAULT_BOLD);
                    del.setTextColor(Util.isDark(this)
                            ? Color.rgb(255, 183, 140) : Color.rgb(186, 26, 26));
                    del.setGravity(Gravity.CENTER);
                    del.setMinWidth(Util.dp(this, 64));
                    del.setMinHeight(Util.dp(this, 48));
                    del.setContentDescription("Usuń kopię " + b.name);
                    del.setOnClickListener(v -> confirmDeleteOneBackup(b, holder));
                    row.addView(del);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.topMargin = Util.dp(this, 4);
                    list.addView(row, lp);
                }
                ScrollView scroll = new ScrollView(this);
                scroll.addView(list);
                Ui.applyFont(this, list);
                holder[0] = Ui.dialog(this)
                        .setTitle("Kopie zapasowe (" + files.size() + ")")
                        .setView(scroll)
                        .setNegativeButton("Zamknij", null)
                        .show();
            });
        }).start();
    }

    private void confirmDeleteOneBackup(Backup.BackupFile b, AlertDialog[] holder) {
        Ui.dialog(this)
                .setTitle("Usunąć tę kopię?")
                .setMessage(b.name + "\n" + Backup.formatSize(b.size)
                        + ". Tej operacji nie da się cofnąć.")
                .setPositiveButton("Usuń", (d, w) -> new Thread(() -> {
                    boolean ok = Backup.deleteBackup(this, b);
                    if (ok && Backup.listBackups(this).isEmpty()) {
                        Prefs.sp(this).edit()
                                .putLong(Prefs.BACKUP_LAST, 0)
                                .putString(Prefs.BACKUP_ERROR, "")
                                .apply();
                    }
                    runOnUiThread(() -> {
                        Toast.makeText(this, ok
                                        ? "Usunięto kopię (" + Backup.formatSize(b.size) + ")."
                                        : "Nie udało się usunąć kopii.",
                                Toast.LENGTH_SHORT).show();
                        if (holder[0] != null) holder[0].dismiss();
                        refreshStatuses();
                        if (ok) showBackupsList();
                    });
                }).start())
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void confirmDeleteAllBackups() {
        new Thread(() -> {
            java.util.List<Backup.BackupFile> files = Backup.listBackups(this);
            long bytes = 0;
            for (Backup.BackupFile b : files) if (b.size > 0) bytes += b.size;
            final int count = files.size();
            final long total = bytes;
            runOnUiThread(() -> {
                if (count == 0) {
                    Toast.makeText(this, "Brak kopii zapasowych do usunięcia.",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                Ui.dialog(this)
                        .setTitle("Usunąć wszystkie kopie?")
                        .setMessage("Zostanie usuniętych " + count
                                + (count == 1 ? " kopia" : " kopii")
                                + " (" + Backup.formatSize(total) + ") z pamięci "
                                + "aplikacji i wybranego folderu. Wiadomości "
                                + "w telefonie zostaną. Tej operacji nie da się cofnąć.")
                        .setPositiveButton("Usuń wszystkie", (d, w) -> deleteAllBackups())
                        .setNegativeButton("Anuluj", null)
                        .show();
            });
        }).start();
    }

    private void deleteAllBackups() {
        new Thread(() -> {
            Backup.DeleteResult r = Backup.deleteAllBackups(this);
            runOnUiThread(() -> {
                String msg = "Usunięto " + r.deleted
                        + (r.deleted == 1 ? " kopię" : " kopii")
                        + ", zwolniono " + Backup.formatSize(r.freedBytes) + ".";
                if (r.failed > 0) {
                    msg += " Nie udało się usunąć: " + r.failed + ".";
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                refreshStatuses();
            });
        }).start();
    }


    /**
     * Przełącznik świadomej zgody na jawne kopie w wybranym folderze.
     * Włączenie wymaga potwierdzenia w dialogu z ostrzeżeniem.
     */
    private void plainConsentRow() {
        LinearLayout row = rowBase("Zezwalaj na jawne kopie w wybranym folderze",
                "Bez hasła kopii automatyczna kopia do wybranego folderu jest "
                        + "wstrzymana, bo plik jest jawny (niezaszyfrowany): "
                        + "każdy z dostępem do folderu odczyta wszystkie "
                        + "wiadomości. Włącz tylko, jeśli folder jest "
                        + "bezpieczny (np. szyfrowana karta albo prywatna "
                        + "chmura). Lepszy wybór: ustaw hasło kopii powyżej.");
        Switch sw = new Switch(this);
        tintSwitch(sw);
        sw.setContentDescription("Zezwalaj na jawne kopie w wybranym folderze");
        sw.setChecked(Backup.plainFolderConsent(this));
        final boolean[] guard = {false};
        sw.setOnCheckedChangeListener((button, checked) -> {
            if (guard[0]) return;
            if (!checked) {
                Prefs.putBool(this, Prefs.BACKUP_PLAIN_OK, false);
                Backup.schedule(this);
                recreate();
                return;
            }
            guard[0] = true;
            button.setChecked(false);
            guard[0] = false;
            Ui.dialog(this)
                    .setTitle("Jawne kopie w folderze?")
                    .setMessage("Plik kopii w wybranym folderze NIE będzie "
                            + "zaszyfrowany. Każdy z dostępem do folderu "
                            + "(inna aplikacja z dostępem do pamięci, "
                            + "komputer po USB, synchronizacja chmury) "
                            + "odczyta treść wszystkich SMS-ów i MMS-ów, "
                            + "w tym zdjęcia i nagrania.\n\n"
                            + "Zamiast tego możesz ustawić hasło kopii — "
                            + "wtedy plik w folderze jest zaszyfrowany.")
                    .setPositiveButton("Rozumiem, zezwalaj", (d, w) -> {
                        Prefs.putBool(this, Prefs.BACKUP_PLAIN_OK, true);
                        Backup.schedule(this);
                        recreate();
                    })
                    .setNegativeButton("Anuluj", null)
                    .show();
        });
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        row.addView(sw);
    }

    /** Ustawianie/zmiana/usuwanie hasła kopii zapasowej. */
    private void showBackupPasswordDialog() {
        if (Backup.hasPassword(this)) {
            Ui.dialog(this)
                    .setTitle("Hasło kopii zapasowej")
                    .setMessage("Hasło jest ustawione — kopie automatyczne, "
                            + "ręczne i eksport są szyfrowane (AES-256-GCM, "
                            + "klucz z hasła). Hasło nie jest przechowywane "
                            + "jawnie: do kopii w tle trzyma je opakowane "
                            + "klucz Android Keystore, więc kto ma "
                            + "odblokowany telefon, może wykonać kopię, "
                            + "ale plik kopii poza telefonem wymaga hasła. "
                            + "Bez hasła kopii nie da się odtworzyć "
                            + "i nie ma odzyskiwania hasła.")
                    .setPositiveButton("Zmień hasło", (d, w) ->
                            AppLock.reauthenticate(this, "Zmień hasło kopii",
                                    () -> askNewBackupPassword(true)))
                    .setNeutralButton("Usuń hasło",
                            (d, w) -> confirmRemoveBackupPassword())
                    .setNegativeButton("Anuluj", null)
                    .show();
        } else {
            askNewBackupPassword(false);
        }
    }

    private void askNewBackupPassword(boolean changing) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(Util.dp(this, 16), Util.dp(this, 6),
                Util.dp(this, 20), 0);
        TextView warning = new TextView(this);
        warning.setText("Kopie będą szyfrowane tym hasłem (AES-256-GCM). "
                + "Zapamiętaj je: bez hasła kopii nie da się odtworzyć "
                + "na innym telefonie i nie ma odzyskiwania hasła. "
                + "Hasło nie jest przechowywane jawnie — do automatycznych "
                + "kopii trzyma je opakowane klucz Android Keystore.");
        warning.setTextSize(13.5f);
        warning.setTextColor(Ui.muted(this));
        form.addView(warning);
        EditText first = passwordField("Nowe hasło (min. 8 znaków)");
        EditText second = passwordField("Powtórz hasło");
        form.addView(first);
        form.addView(second);
        Ui.dialog(this)
                .setTitle(changing ? "Zmień hasło kopii" : "Ustaw hasło kopii")
                .setView(form)
                .setPositiveButton("Zapisz hasło", (d, w) -> {
                    String a = first.getText().toString();
                    String b = second.getText().toString();
                    if (a.length() < 8) {
                        Toast.makeText(this,
                                "Hasło musi mieć co najmniej 8 znaków.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (!a.equals(b)) {
                        Toast.makeText(this, "Hasła się nie zgadzają.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    saveBackupPassword(a.toCharArray());
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private EditText passwordField(String hint) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setSingleLine(true);
        field.setMinHeight(Util.dp(this, 52));
        return field;
    }

    private void saveBackupPassword(char[] password) {
        new Thread(() -> {
            String error = Backup.setPassword(this, password);
            java.util.Arrays.fill(password, '\0');
            runOnUiThread(() -> {
                if (error != null) {
                    Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                    return;
                }
                Toast.makeText(this,
                        "Hasło kopii zapisane — kopie będą szyfrowane.",
                        Toast.LENGTH_LONG).show();
                Backup.schedule(this);
                recreate();
                offerDeletePlainBackups();
            });
        }).start();
    }

    private void confirmRemoveBackupPassword() {
        Ui.dialog(this)
                .setTitle("Usunąć hasło kopii?")
                .setMessage("Kolejne kopie i eksporty będą jawne "
                        + "(niezaszyfrowane). Automatyczna kopia do "
                        + "wybranego folderu zostanie wstrzymana, dopóki "
                        + "nie ustawisz hasła albo nie potwierdzisz "
                        + "jawnych kopii. Istniejące zaszyfrowane kopie "
                        + "nadal wymagają obecnego hasła przy imporcie.")
                .setPositiveButton("Usuń hasło", (d, w) ->
                        AppLock.reauthenticate(this, "Usuń hasło kopii",
                                () -> {
                                    Backup.clearPassword(this);
                                    Toast.makeText(this,
                                            "Hasło kopii usunięte.",
                                            Toast.LENGTH_SHORT).show();
                                    recreate();
                                }))
                .setNegativeButton("Anuluj", null)
                .show();
    }

    /** Po włączeniu szyfrowania: zaproponuj usunięcie jawnych kopii. */
    private void offerDeletePlainBackups() {
        new Thread(() -> {
            int plain = Backup.countPlainBackups(this);
            if (plain == 0) return;
            runOnUiThread(() -> Ui.dialog(this)
                    .setTitle("Usunąć stare jawne kopie?")
                    .setMessage("Na telefonie jest " + plain
                            + (plain == 1 ? " jawna kopia" : " jawnych kopii")
                            + " (niezaszyfrowanych). Nowe kopie będą "
                            + "szyfrowane hasłem. Usunąć stare jawne kopie, "
                            + "żeby nie leżały czytelne w folderze/pamięci "
                            + "aplikacji? Wiadomości w telefonie zostaną.")
                    .setPositiveButton("Usuń jawne kopie", (d, w) ->
                            new Thread(() -> {
                                Backup.DeleteResult r =
                                        Backup.deletePlainBackups(this);
                                runOnUiThread(() -> {
                                    Toast.makeText(this,
                                            "Usunięto jawnych kopii: "
                                                    + r.deleted
                                                    + (r.failed > 0
                                                            ? ", nie udało się: "
                                                                    + r.failed
                                                            : "")
                                                    + ".",
                                            Toast.LENGTH_LONG).show();
                                    refreshStatuses();
                                });
                            }).start())
                    .setNegativeButton("Zostaw", null)
                    .show());
        }).start();
    }

    private void pickBackupFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_FOLDER);
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się otworzyć wyboru folderu.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void backupNow() {
        String blocked = Backup.safPlainBlockedReason(this);
        if (blocked != null) {
            Ui.dialog(this)
                    .setTitle("Kopia do folderu wstrzymana")
                    .setMessage(blocked)
                    .setPositiveButton("Ustaw hasło kopii",
                            (d, w) -> showBackupPasswordDialog())
                    .setNegativeButton("Anuluj", null)
                    .show();
            return;
        }
        Toast.makeText(this, "Robię kopię zapasową…", Toast.LENGTH_SHORT).show();
        Backup.runAsync(this, result -> runOnUiThread(() -> {
            Toast.makeText(this, result, Toast.LENGTH_LONG).show();
            refreshStatuses();
        }));
    }

    private void refreshStatuses() {
        Trash.purgeExpired(this);
        if (trashView != null) {
            int n = Trash.count(this);
            trashView.setText(n == 0
                    ? "Kosz jest pusty."
                    : "W koszu: " + n + (n == 1 ? " wpis" : " wpisów")
                            + " do przywrócenia.");
        }
        if (backupStatusView != null) {
            backupStatusView.setText(backupStatusText());
        }
        refreshBackupsInfo();
        if (folderView != null) {
            folderView.setText(folderSummary());
        }
        if (defaultStatusView != null) {
            defaultStatusView.setText(Util.isDefaultSmsApp(this)
                    ? "✅ Ta aplikacja jest domyślną aplikacją SMS."
                    : "⚠ Ta aplikacja nie jest domyślną aplikacją SMS.");
        }
        if (batteryStatusView != null) {
            batteryStatusView.setText(isBatteryExempt()
                    ? "✅ Wyłączona dla tej aplikacji — powiadomienia nie będą opóźniane."
                    : "⚠ Włączona — system może opóźniać powiadomienia o SMS-ach.");
        }
    }

    private boolean isBatteryExempt() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private void requestBatteryExemption() {
        if (isBatteryExempt()) {
            Toast.makeText(this, "Optymalizacja baterii jest już wyłączona dla tej aplikacji.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception e2) {
                Toast.makeText(this, "Nie udało się otworzyć ustawień baterii.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void openAppSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się otworzyć ustawień aplikacji.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private String appVersion() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private void showAbout() {
        int pad = Util.dp(this, 24);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, Util.dp(this, 8), pad, Util.dp(this, 4));

        TextView version = aboutText("Wersja " + appVersion(), 16, Ui.text(this));
        box.addView(version);

        TextView desc = aboutText(
                "Aplikacja do obsługi SMS-ów i MMS-ów. "
                        + "Wiadomości zostają na telefonie. Internet służy wyłącznie "
                        + "do wysyłki i pobierania MMS przez serwer operatora (MMSC); "
                        + "aplikacja nie łączy się z serwerem twórcy i nie ma analityki.",
                16, Ui.text(this));
        desc.setPadding(0, Util.dp(this, 16), 0, 0);
        box.addView(desc);

        TextView credits = aboutText(
                "Stworzona przy pomocy Muse od Meta oraz ChatGPT.\n\n"
                        + "Pomysłodawca: Cewski",
                16, Ui.text(this));
        credits.setPadding(0, Util.dp(this, 16), 0, 0);
        box.addView(credits);

        TextView instagram = aboutText("Instagram: @cewski_", 16, Ui.linkColor(this));
        instagram.setPadding(0, Util.dp(this, 8), 0, Util.dp(this, 8));
        instagram.setMinHeight(Util.dp(this, 48));
        instagram.setGravity(Gravity.CENTER_VERTICAL);
        instagram.setPaintFlags(instagram.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        instagram.setContentDescription("Instagram: @cewski_, otwiera profil w przeglądarce "
                + "albo aplikacji Instagram");
        instagram.setOnClickListener(v -> {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.instagram.com/cewski_/"));
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(this, "Nie udało się otworzyć profilu Instagram.",
                        Toast.LENGTH_LONG).show();
            }
        });
        box.addView(instagram);

        // Przewijany dialog: cały tekst dostępny też przy dużej czcionce systemowej.
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);

        Ui.dialog(this)
                .setTitle("Wiadomości")
                .setView(scroll)
                .setPositiveButton("Zamknij", null)
                .show();
    }

    private TextView aboutText(String text, float sizeSp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.DEFAULT);
        tv.setLineSpacing(0, 1.15f);
        return tv;
    }

    private void confirmReset() {
        Ui.dialog(this)
                .setTitle("Resetuj ustawienia?")
                .setMessage("Ustawienia wrócą do domyślnych. Wiadomości "
                        + "i rozmowy nie zostaną usunięte, a ustawienia "
                        + "prywatności, blokady aplikacji i kopii zapasowej "
                        + "(w tym hasło kopii i wybrany folder) zostaną "
                        + "zachowane.")
                .setPositiveButton("Resetuj", (d, w) -> {
                    Prefs.reset(this);
                    ChatBackground.clearPhoto(this);
                    Toast.makeText(this, "Ustawienia zresetowane.", Toast.LENGTH_SHORT).show();
                    recreate();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    // ---------- statystyki ----------

    private void loadStats() {
        new Thread(() -> {
            int threads = countRows(Uri.parse("content://mms-sms/conversations?simple=true"));
            int sms = countRows(Telephony.Sms.CONTENT_URI);
            int mms = countRows(Telephony.Mms.CONTENT_URI);
            int unread = 0;
            try {
                Cursor c = getContentResolver().query(Telephony.Sms.CONTENT_URI,
                        new String[]{"_id"}, Telephony.Sms.READ + "=0", null, null);
                if (c != null) { unread = c.getCount(); c.close(); }
            } catch (Exception ignored) {}
            final String text = "Rozmów: " + threads + " · SMS-ów: " + sms
                    + " · MMS-ów: " + mms + " · nieprzeczytanych SMS: " + unread;
            runOnUiThread(() -> { if (statsView != null) statsView.setText(text); });
        }).start();
    }

    private int countRows(Uri uri) {
        try {
            Cursor c = getContentResolver().query(uri, new String[]{"_id"}, null, null, null);
            if (c != null) {
                int n = c.getCount();
                c.close();
                return n;
            }
        } catch (Exception ignored) {}
        return 0;
    }

    // ---------- eksport / import ----------

    private void startExport() {
        // Eksport całej historii wymaga ponownej autoryzacji przy
        // włączonej blokadzie (S8).
        AppLock.reauthenticate(this, "Eksportuj kopię zapasową", () -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "wiadomosci-piotra-kopia.json");
            try {
                startActivityForResult(i, REQ_EXPORT);
            } catch (Exception e) {
                Toast.makeText(this, "Nie udało się otworzyć wyboru pliku.",
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void startImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_IMPORT);
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się otworzyć wyboru pliku.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void exportTo(Uri uri) {
        new Thread(() -> {
            try {
                BackupFormat.Backup b = MessageStore.captureAll(this);
                if (b.total() == 0) {
                    throw new Exception("brak wiadomości do wyeksportowania");
                }
                String json = BackupFormat.writeBackup(b);
                boolean encrypted = false;
                if (Backup.hasPassword(this)) {
                    char[] password = Backup.storedPassword(this);
                    if (password == null) {
                        throw new Exception("nie udało się odczytać hasła "
                                + "kopii — ustaw hasło ponownie; eksport "
                                + "jawny nie został wykonany");
                    }
                    try {
                        json = BackupCrypto.encrypt(password, json);
                        encrypted = true;
                    } finally {
                        java.util.Arrays.fill(password, '\0');
                    }
                }
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new Exception("brak dostępu do pliku");
                    out.write(json.getBytes(StandardCharsets.UTF_8));
                }
                final boolean wasEncrypted = encrypted;
                runOnUiThread(() -> Toast.makeText(this,
                        "Wyeksportowano " + b.sms.size() + " SMS i "
                                + b.mms.size() + " MMS"
                                + (wasEncrypted
                                        ? " (plik zaszyfrowany hasłem kopii)."
                                        : " (plik JAWNY — każdy z dostępem "
                                                + "do niego odczyta wiadomości)."),
                        Toast.LENGTH_LONG).show());
            } catch (Throwable e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Eksport nie powiódł się: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void importFrom(Uri uri) {
        if (!Util.isDefaultSmsApp(this)) {
            Toast.makeText(this,
                    "Import działa, gdy aplikacja jest domyślną aplikacją SMS.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            try {
                String content;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new Exception("brak dostępu do pliku");
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    byte[] chunk = new byte[65536];
                    int total = 0;
                    int n;
                    while ((n = in.read(chunk)) > 0) {
                        total += n;
                        // Kopia z MMS-ami (zdjęcia base64) bywa duża.
                        if (total > 100 * 1024 * 1024) {
                            throw new Exception("plik jest za duży (ponad 100 MB)");
                        }
                        buf.write(chunk, 0, n);
                    }
                    content = buf.toString("UTF-8");
                }
                if (BackupCrypto.isEncrypted(content)) {
                    runOnUiThread(() -> askImportPassword(content));
                } else {
                    // Stara jawna kopia v1/v2: import z ostrzeżeniem.
                    BackupFormat.Backup backup = parseImport(content);
                    runOnUiThread(() -> confirmImport(backup, false));
                }
            } catch (Throwable e) {
                // Też StackOverflowError/OutOfMemoryError ze złośliwego
                // pliku (S4) — komunikat zamiast crasha.
                runOnUiThread(() -> Toast.makeText(this,
                        "Import nie powiódł się: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /** Parsowanie kopii z walidacją; błąd = wyjątek, zero częściowego importu. */
    private BackupFormat.Backup parseImport(String json) throws Exception {
        BackupFormat.Backup backup = BackupFormat.readBackup(json);
        if (backup.sms.isEmpty() && backup.mms.isEmpty()) {
            throw new Exception("w pliku nie ma wiadomości");
        }
        return backup;
    }

    /** Dialog hasła dla zaszyfrowanej kopii v3. */
    private void askImportPassword(String content) {
        EditText field = passwordField("Hasło kopii zapasowej");
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(Util.dp(this, 16), Util.dp(this, 6),
                Util.dp(this, 20), 0);
        form.addView(field);
        Ui.dialog(this)
                .setTitle("Kopia zaszyfrowana hasłem")
                .setMessage("Ten plik kopii jest zaszyfrowany. Podaj hasło "
                        + "ustawione przy tworzeniu kopii.")
                .setView(form)
                .setPositiveButton("Odszyfruj", (d, w) -> {
                    char[] password = field.getText().toString().toCharArray();
                    new Thread(() -> {
                        try {
                            String json = BackupCrypto.decrypt(password, content);
                            BackupFormat.Backup backup = parseImport(json);
                            runOnUiThread(() -> confirmImport(backup, true));
                        } catch (Throwable e) {
                            runOnUiThread(() -> Ui.dialog(this)
                                    .setTitle("Import nie powiódł się")
                                    .setMessage(e.getMessage()
                                            + "\n\nNic nie zostało "
                                            + "zaimportowane.")
                                    .setPositiveButton("Spróbuj ponownie",
                                            (d2, w2) -> askImportPassword(content))
                                    .setNegativeButton("Anuluj", null)
                                    .show());
                        } finally {
                            java.util.Arrays.fill(password, '\0');
                        }
                    }).start();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void confirmImport(BackupFormat.Backup backup, boolean encrypted) {
        long min = Long.MAX_VALUE, max = 0;
        for (BackupFormat.SmsMsg m : backup.sms) {
            if (m.date > 0) { min = Math.min(min, m.date); max = Math.max(max, m.date); }
        }
        for (BackupFormat.MmsMsg m : backup.mms) {
            if (m.date > 0) { min = Math.min(min, m.date); max = Math.max(max, m.date); }
        }
        String range = max > 0
                ? "\nZakres dat: " + Util.formatDateTime(min)
                        + " – " + Util.formatDateTime(max) + "."
                : "";
        String warning = encrypted
                ? ""
                : "\n\n⚠ To jawna (niezaszyfrowana) kopia w starym "
                        + "formacie. Plik mógł zostać spreparowany — "
                        + "wiadomości z importu będą wyglądać jak prawdziwe, "
                        + "także jako wysłane przez Ciebie. Importuj tylko "
                        + "własne kopie z zaufanego źródła.";
        Ui.dialog(this)
                .setTitle("Importować kopię?")
                .setMessage("Plik zawiera " + backup.sms.size() + " SMS i "
                        + backup.mms.size() + " MMS." + range
                        + "\nWiadomości już obecne w telefonie zostaną "
                        + "pominięte." + warning)
                .setPositiveButton("Importuj", (d, w) -> doImport(backup))
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void doImport(BackupFormat.Backup backup) {
        new Thread(() -> {
            try {
                MessageStore.RestoreResult r =
                        MessageStore.restore(this, backup.sms, backup.mms);
                runOnUiThread(() -> Toast.makeText(this,
                        "Zaimportowano " + r.imported + " wiadomości, pominięto "
                                + r.skipped + " (już były w telefonie).",
                        Toast.LENGTH_LONG).show());
            } catch (Throwable e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Import nie powiódł się: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    // Build.VERSION używane w Util; tu zostawiamy import dla czytelności wersji API.
    @SuppressWarnings("unused")
    private static final int API = Build.VERSION.SDK_INT;
}
