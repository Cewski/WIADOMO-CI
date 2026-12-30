package pl.piotr.wiadomosci;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Telephony;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.recyclerview.widget.RecyclerView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import android.os.Handler;
import android.os.Looper;

public class MainActivity extends Activity {

    // Moduły wydzielone z aktywności (ten sam pakiet, bez zmiany zachowania).
    final MainUi mainUi = new MainUi(this);
    final MainDetail mainDetail = new MainDetail(this);
    final MainThreadActions mainActions = new MainThreadActions(this);
    final MainListFilters mainFilters = new MainListFilters(this);
    final MainSearch mainSearch = new MainSearch(this);
    final MainSwipe mainSwipe = new MainSwipe(this);


    static class ThreadItem {
        long id;
        String address = "";
        String title = "";
        String snippet = "";
        long date;
        boolean read = true;
        boolean hasAttachment;
        int unreadCount;
        int messageCount;
        int stateMask; // ThreadStateLogic: przypięta/archiwum/wyciszona/zablokowana
    }

    final List<ThreadItem> allThreads = new ArrayList<>();
    final List<ThreadItem> shownThreads = new ArrayList<>();
    MainAdapters.ThreadAdapter adapter;
    LinearLayout bannerBox;
    TextView statusView;
    EditText searchView;
    String query = "";
    boolean showUnknown = false;
    TextView unknownButton;
    TextView pendingMmsButton;
    String appearanceSig = "";
    FrameLayout rootFrame;
    int viewMode = ThreadStateLogic.VIEW_MAIN;
    LinearLayout viewChips;
    TextView emptyView;
    TextView titleView;
    // Wyszukiwarka globalna po wszystkich rozmowach.
    RecyclerView threadList;
    RecyclerView searchList;
    TextView searchInfo;
    MainAdapters.SearchAdapter searchAdapter;
    final List<GlobalSearch.Result> searchResults = new ArrayList<>();
    String queryRaw = "";
    int searchGeneration = 0;
    final Handler searchHandler = new Handler(Looper.getMainLooper());
    final Runnable searchRunnable = mainSearch::runGlobalSearch;
    // Gest przesunięcia rozmowy w bok.
    float swipeDownX, swipeDownY;
    int swipePosition = -1;
    View swipeCard;
    View swipeBackground;
    boolean swiping = false;
    // Skrót po długim przytrzymaniu ikony (shortcuts.xml), obsłużony po
    // zbudowaniu UI i ewentualnym odblokowaniu aplikacji.
    String pendingShortcut = "";
    private ContentObserver threadObserver;
    private final Handler threadObserverHandler =
            new Handler(Looper.getMainLooper());
    private final Runnable threadReloadRunnable = () -> {
        if (bannerBox != null) {
            loadThreads();
            updatePendingMmsButton();
            UnreadBadge.refreshAsync(this);
        }
    };
    // Układ dwukolumnowy na szerokie ekrany (v0.15.0): od 840 dp
    // szerokości (tablet, składany, telefon w poziomie) lista rozmów
    // jest po lewej, a po prawej panel szczegółów wybranej rozmowy
    // z przyciskiem otwarcia. Pełna rozmowa nadal otwiera się jako
    // osobny ConversationActivity — osadzenie jej w panelu wymagałoby
    // przebudowy jej cyklu życia (karty, szkice, IME, powiadomienia),
    // więc bezpieczny zakres to lista + podgląd/wybór. Wąski ekran
    // działa bez zmian (dotknięcie od razu otwiera rozmowę).
    static final int TWO_PANE_MIN_WIDTH_DP = 840;
    static final int LIST_COLUMN_WIDTH_DP = 384;
    boolean twoPane = false;
    LinearLayout detailBox;
    long selectedThreadId = -1;
    String selectedAddress = "";
    String selectedTitle = "";
    String selectedSnippet = "";
    long selectedDate = 0;
    int selectedUnread = 0;
    int selectedMessageCount = 0;
    int selectedStateMask = 0;
    boolean selectedHasAttachment = false;
    // Wynik wyszukiwarki: otwarcie przy konkretnej wiadomości.
    long selectedFocusMsgId = -1;
    boolean selectedFocusIsMms = false;
    String selectedFocusQuery = "";
    long restoredSelectedThreadId = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            restoredSelectedThreadId =
                    savedInstanceState.getLong("selected_thread_id", -1);
        }
        pendingShortcut = shortcutFromIntent(getIntent());
        if (AppLock.gate(this, this::init)) return;
        init();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String shortcut = shortcutFromIntent(intent);
        if (shortcut.isEmpty()) return;
        if (bannerBox == null) {
            pendingShortcut = shortcut; // ekran blokady — po odblokowaniu
        } else {
            handleShortcut(shortcut);
        }
    }

    /** Akcja skrótu z intencji albo pusty napis. */
    static String shortcutFromIntent(Intent intent) {
        if (intent == null || intent.getAction() == null) return "";
        String a = intent.getAction();
        return a.startsWith("pl.piotr.wiadomosci.action.SKROT_") ? a : "";
    }

    /** Skróty statyczne: Nowa wiadomość / Kosz / Archiwum / Szukaj. */
    void handleShortcut(String action) {
        if (action == null || action.isEmpty()) return;
        if (action.endsWith("SKROT_NOWA")) {
            startActivity(new Intent(this, ComposeActivity.class));
        } else if (action.endsWith("SKROT_KOSZ")) {
            startActivity(new Intent(this, TrashActivity.class));
        } else if (action.endsWith("SKROT_ARCHIWUM")) {
            viewMode = ThreadStateLogic.VIEW_ARCHIVED;
            mainFilters.renderViewChips();
            mainSearch.applyFilter();
        } else if (action.endsWith("SKROT_SZUKAJ")) {
            if (searchView != null) {
                searchView.requestFocus();
                searchView.post(() -> {
                    android.view.inputmethod.InputMethodManager imm =
                            (android.view.inputmethod.InputMethodManager)
                                    getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(searchView,
                                android.view.inputmethod.InputMethodManager
                                        .SHOW_IMPLICIT);
                    }
                });
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putLong("selected_thread_id", selectedThreadId);
    }

    void init() {
        // Gwiazdki usunięte 30.12.2026: kasujemy ich dawny zapis,
        // żeby nie zostawał martwy plik w pamięci aplikacji.
        try {
            deleteSharedPreferences("oznaczone_wiadomosci");
        } catch (Exception ignored) {}
        appearanceSig = Prefs.appearanceSignature(this);
        mainUi.buildUi();
        // Automatyczna kopia zapasowa: harmonogram + nadrobienie zaległej.
        Backup.maybeRunIfDue(this);
        // Zaplanowane wiadomości i przypomnienia: odtwórz alarmy
        // i wyślij/pokaż zaległe (np. gdy telefon był wyłączony
        // o zaplanowanej godzinie). Osobne try/catch per sekcja.
        rescheduleInBackground();
        UnreadBadge.refreshAsync(this);
        if (!pendingShortcut.isEmpty()) {
            String shortcut = pendingShortcut;
            pendingShortcut = "";
            handleShortcut(shortcut);
        }
        if (!getSharedPreferences("ustawienia", MODE_PRIVATE)
                .getBoolean("wyjasniono_uprawnienia", false)) {
            showPrivacyInfo(true);
        } else {
            requestNeededPermissions();
        }
    }

    /**
     * Odtwarza alarmy zaplanowanych i przypomnień w tle (idempotentne;
     * claim broni przed podwójną wysyłką). Łapie m.in. cofnięcie zgody
     * na dokładne alarmy, o którym system nie wysyła broadcastu,
     * oraz force-stop. Wołane przy starcie i każdym powrocie na ekran.
     */
    void rescheduleInBackground() {
        new Thread(() -> {
            try {
                ScheduledMessages.rescheduleAll(this);
            } catch (Exception ignored) {}
            try {
                Reminders.rescheduleAll(this);
            } catch (Exception ignored) {}
            try {
                Util.runAutoCleanup(this);
            } catch (Exception ignored) {}
            try {
                // Zaległe pobrania MMS po backoffie (auto-pobieranie).
                MmsManager.retryDuePending(this);
            } catch (Exception ignored) {}
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerThreadObserver();
        rescheduleInBackground();
        if (bannerBox == null) return; // ekran blokady
        if (!Prefs.appearanceSignature(this).equals(appearanceSig)) {
            recreate();
            return;
        }
        mainUi.updateStatus();
        updatePendingMmsButton();
        loadThreads();
        UnreadBadge.refreshAsync(this);
    }

    private void registerThreadObserver() {
        if (threadObserver != null) return;
        threadObserver = new ContentObserver(threadObserverHandler) {
            @Override
            public void onChange(boolean selfChange, Uri uri) {
                threadObserverHandler.removeCallbacks(threadReloadRunnable);
                threadObserverHandler.postDelayed(threadReloadRunnable, 350);
            }
        };
        try {
            getContentResolver().registerContentObserver(
                    Telephony.Sms.CONTENT_URI, true, threadObserver);
            getContentResolver().registerContentObserver(
                    Telephony.Mms.CONTENT_URI, true, threadObserver);
            getContentResolver().registerContentObserver(
                    Uri.parse("content://mms-sms/conversations"),
                    true, threadObserver);
        } catch (Exception ignored) {}
    }

    @Override
    protected void onPause() {
        threadObserverHandler.removeCallbacks(threadReloadRunnable);
        if (threadObserver != null) {
            try {
                getContentResolver().unregisterContentObserver(threadObserver);
            } catch (Exception ignored) {}
            threadObserver = null;
        }
        super.onPause();
    }

    /** Przycisk pobrania MMS-ów oczekujących (auto-pobieranie wyłączone). */
    void updatePendingMmsButton() {
        if (pendingMmsButton == null) return;
        int count = MmsManager.pendingCount(this);
        if (count > 0) {
            pendingMmsButton.setVisibility(View.VISIBLE);
            pendingMmsButton.setText("Pobierz MMS (" + count + ")");
        } else {
            pendingMmsButton.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        AppLock.onActivityResult(requestCode, resultCode);
        // Wybór własnego zdjęcia tła rozmowy z menu długiego
        // przytrzymania / panelu szczegółów (ThreadAppearanceUi).
        ThreadAppearanceUi.onActivityResult(this, requestCode, resultCode,
                data);
    }


    // Panel szczegółów wybranej rozmowy (układ dwukolumnowy, >= 840 dp)


    // Menu długiego przytrzymania rozmowy (arkusz dolny Material)


    void showPrivacyInfo(boolean firstRun) {
        String text = "Ta aplikacja zastępuje systemowe Wiadomości, więc Android "
                + "wymaga dla niej dostępu do SMS-ów i MMS-ów:\n\n"
                + "• odczyt wiadomości — żeby pokazać listę rozmów i historię,\n"
                + "• wysyłanie SMS — żeby wysyłać Twoje wiadomości,\n"
                + "• odbiór SMS/MMS — żeby zapisywać nowe wiadomości i pokazywać powiadomienia,\n"
                + "• kontakty — tylko żeby zamiast numeru pokazać nazwę osoby,\n"
                + "• powiadomienia — żeby informować o nowych wiadomościach,\n"
                + "• mikrofon — tylko gdy sam nagrywasz wiadomość głosową; "
                + "nagranie wysyła się jako MMS do wybranego odbiorcy,\n"
                + "• aparat — bez uprawnienia do kamery: wideo nagrywa aplikacja "
                + "aparatu, a my dostajemy tylko gotowy plik do wysyłki MMS,\n"
                + "• internet — do wysyłania i pobierania MMS-ów przez "
                + "serwer MMS Twojego operatora (MMSC) oraz — jeśli włączysz " 
                + "automatyczny podgląd linków — do pobrania tytułu i obrazu strony " 
                + "z linku w wiadomości (strona zobaczy Twój adres IP; możesz to " 
                + "wyłączyć w Ustawieniach).\n\n"
                + "Wiadomości zostają na Twoim telefonie, w systemowej bazie Androida. "
                + "Aplikacja nie łączy się z żadnym serwerem twórcy, nie ma analityki "
                + "ani reklam.\n\n"
                + "Android ostrzega przy instalacji aplikacji spoza Sklepu Play, które "
                + "mają dostęp do SMS-ów — to zabezpieczenie przed szkodliwymi aplikacjami. "
                + "Decyzja o instalacji i przyznaniu uprawnień należy do Ciebie.";
        AlertDialog.Builder b = Ui.dialog(this)
                .setTitle("Dostęp do wiadomości i prywatność")
                .setMessage(text);
        if (firstRun) {
            b.setPositiveButton("Rozumiem, przyznaj uprawnienia", (d, w) -> {
                getSharedPreferences("ustawienia", MODE_PRIVATE).edit()
                        .putBoolean("wyjasniono_uprawnienia", true).apply();
                requestNeededPermissions();
            });
            b.setNegativeButton("Nie teraz", null);
        } else {
            b.setPositiveButton("Zamknij", null);
        }
        b.show();
    }

    void requestNeededPermissions() {
        List<String> need = new ArrayList<>();
        String[] perms = {
                Manifest.permission.READ_SMS,
                Manifest.permission.SEND_SMS,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.RECEIVE_MMS,
                Manifest.permission.READ_CONTACTS,
        };
        for (String p : perms) {
            if (!Util.hasPerm(this, p)) need.add(p);
        }
        if (Build.VERSION.SDK_INT >= 33
                && !Util.hasPerm(this, Manifest.permission.POST_NOTIFICATIONS)) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), 7);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        mainUi.updateStatus();
        loadThreads();
    }

    Map<Long, Integer> unreadCounts() {
        Map<Long, Integer> map = new HashMap<>();
        try {
            Cursor c = getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms.THREAD_ID},
                    Telephony.Sms.READ + "=0 AND " + Telephony.Sms.TYPE + "="
                            + Telephony.Sms.MESSAGE_TYPE_INBOX, null, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        map.put(id, (map.containsKey(id) ? map.get(id) : 0) + 1);
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        try {
            Cursor c = getContentResolver().query(Telephony.Mms.CONTENT_URI,
                    new String[]{Telephony.Mms.THREAD_ID},
                    Telephony.Mms.READ + "=0 AND "
                            + Telephony.Mms.MESSAGE_BOX + "="
                            + Telephony.Mms.MESSAGE_BOX_INBOX, null, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        map.put(id, (map.containsKey(id) ? map.get(id) : 0) + 1);
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return map;
    }

    void loadThreads() {
        new Thread(() -> {
            List<ThreadItem> result = new ArrayList<>();
            if (Util.hasPerm(this, Manifest.permission.READ_SMS)) {
                Map<String, String> canonical = Util.canonicalAddresses(this);
                Map<Long, Integer> unread = unreadCounts();
                Map<String, Integer> states = ThreadStates.loadAll(this);
                try {
                    Uri uri = Uri.parse("content://mms-sms/conversations?simple=true");
                    Cursor c = getContentResolver().query(uri,
                            new String[]{"_id", "date", "message_count", "recipient_ids",
                                    "snippet", "read", "has_attachment"},
                            null, null, "date DESC");
                    if (c != null) {
                        try {
                            while (c.moveToNext()) {
                                ThreadItem t = new ThreadItem();
                                t.id = c.getLong(0);
                                t.date = c.getLong(1);
                                t.messageCount = c.getInt(2);
                                String recipientIds = c.getString(3);
                                t.snippet = c.getString(4) == null ? "" : c.getString(4);
                                t.read = c.getInt(5) != 0;
                                t.hasAttachment = c.getInt(6) != 0;
                                t.unreadCount = unread.containsKey(t.id) ? unread.get(t.id) : 0;
                                if (t.unreadCount > 0) t.read = false;
                                t.address = Util.resolveThreadAddresses(this, t.id, recipientIds, canonical);
                                t.title = titleFor(t.address);
                                Integer mask = states.get(
                                        ThreadStateLogic.keyFor(t.address));
                                t.stateMask = mask == null ? 0 : mask;
                                result.add(t);
                            }
                        } finally { c.close(); }
                    }
                } catch (Exception ignored) {}
            }
            // Przypięte na górze, potem od najnowszej.
            java.util.Collections.sort(result, (a, b) ->
                    ThreadStateLogic.compareForList(
                            ThreadStateLogic.has(a.stateMask, ThreadStateLogic.PINNED), a.date,
                            ThreadStateLogic.has(b.stateMask, ThreadStateLogic.PINNED), b.date));
            runOnUiThread(() -> {
                allThreads.clear();
                allThreads.addAll(result);
                mainSearch.applyFilter();
            });
        }).start();
    }

    String titleFor(String addresses) {
        if (addresses == null || addresses.isEmpty()) return "Rozmowa bez numeru";
        String[] parts = addresses.split(",\\s*");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(Util.contactName(this, p.trim()));
        }
        return sb.toString();
    }


    // Gest przesunięcia rozmowy w bok (akcje konfigurowalne w ustawieniach)


}
