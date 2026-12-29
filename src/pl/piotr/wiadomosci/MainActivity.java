package pl.piotr.wiadomosci;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Telephony;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;

public class MainActivity extends Activity {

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

    private final List<ThreadItem> allThreads = new ArrayList<>();
    private final List<ThreadItem> shownThreads = new ArrayList<>();
    private ThreadAdapter adapter;
    private LinearLayout bannerBox;
    private TextView statusView;
    private EditText searchView;
    private String query = "";
    private boolean showUnknown = false;
    private TextView unknownButton;
    private TextView pendingMmsButton;
    private String appearanceSig = "";
    private FrameLayout rootFrame;
    private int viewMode = ThreadStateLogic.VIEW_MAIN;
    private LinearLayout viewChips;
    private TextView emptyView;
    private TextView titleView;
    // Wyszukiwarka globalna po wszystkich rozmowach.
    private ListView threadList;
    private ListView searchList;
    private TextView searchInfo;
    private SearchAdapter searchAdapter;
    private final List<GlobalSearch.Result> searchResults = new ArrayList<>();
    private String queryRaw = "";
    private int searchGeneration = 0;
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private final Runnable searchRunnable = this::runGlobalSearch;
    // Gest przesunięcia rozmowy w bok.
    private float swipeDownX, swipeDownY;
    private int swipePosition = -1;
    private View swipeCard;
    private View swipeBackground;
    private boolean swiping = false;
    // Skrót po długim przytrzymaniu ikony (shortcuts.xml), obsłużony po
    // zbudowaniu UI i ewentualnym odblokowaniu aplikacji.
    private String pendingShortcut = "";
    // Układ dwukolumnowy na szerokie ekrany (v0.15.0): od 840 dp
    // szerokości (tablet, składany, telefon w poziomie) lista rozmów
    // jest po lewej, a po prawej panel szczegółów wybranej rozmowy
    // z przyciskiem otwarcia. Pełna rozmowa nadal otwiera się jako
    // osobny ConversationActivity — osadzenie jej w panelu wymagałoby
    // przebudowy jej cyklu życia (karty, szkice, IME, powiadomienia),
    // więc bezpieczny zakres to lista + podgląd/wybór. Wąski ekran
    // działa bez zmian (dotknięcie od razu otwiera rozmowę).
    static final int TWO_PANE_MIN_WIDTH_DP = 840;
    private static final int LIST_COLUMN_WIDTH_DP = 384;
    private boolean twoPane = false;
    private LinearLayout detailBox;
    private long selectedThreadId = -1;
    private String selectedAddress = "";
    private String selectedTitle = "";
    private String selectedSnippet = "";
    private long selectedDate = 0;
    private int selectedUnread = 0;
    private int selectedMessageCount = 0;
    private int selectedStateMask = 0;
    private boolean selectedHasAttachment = false;
    // Wynik wyszukiwarki: otwarcie przy konkretnej wiadomości.
    private long selectedFocusMsgId = -1;
    private boolean selectedFocusIsMms = false;
    private String selectedFocusQuery = "";
    private long restoredSelectedThreadId = -1;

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
    private static String shortcutFromIntent(Intent intent) {
        if (intent == null || intent.getAction() == null) return "";
        String a = intent.getAction();
        return a.startsWith("pl.piotr.wiadomosci.action.SKROT_") ? a : "";
    }

    /** Skróty statyczne: Nowa wiadomość / Kosz / Archiwum / Szukaj. */
    private void handleShortcut(String action) {
        if (action == null || action.isEmpty()) return;
        if (action.endsWith("SKROT_NOWA")) {
            startActivity(new Intent(this, ComposeActivity.class));
        } else if (action.endsWith("SKROT_KOSZ")) {
            startActivity(new Intent(this, TrashActivity.class));
        } else if (action.endsWith("SKROT_ARCHIWUM")) {
            viewMode = ThreadStateLogic.VIEW_ARCHIVED;
            renderViewChips();
            applyFilter();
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

    private void init() {
        appearanceSig = Prefs.appearanceSignature(this);
        buildUi();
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
    private void rescheduleInBackground() {
        new Thread(() -> {
            try {
                ScheduledMessages.rescheduleAll(this);
            } catch (Exception ignored) {}
            try {
                Reminders.rescheduleAll(this);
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
        rescheduleInBackground();
        if (bannerBox == null) return; // ekran blokady
        if (!Prefs.appearanceSignature(this).equals(appearanceSig)) {
            recreate();
            return;
        }
        updateStatus();
        updatePendingMmsButton();
        loadThreads();
        UnreadBadge.refreshAsync(this);
    }

    /** Przycisk pobrania MMS-ów oczekujących (auto-pobieranie wyłączone). */
    private void updatePendingMmsButton() {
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

    private void buildUi() {
        // Szerokość bieżącego okna (też w multi-window): zmiana
        // rozmiaru/obrót odtwarza aktywność, więc układ dobiera się
        // od nowa, a wybrana rozmowa wraca z savedInstanceState.
        twoPane = getResources().getConfiguration().screenWidthDp
                >= TWO_PANE_MIN_WIDTH_DP;
        FrameLayout frame = new FrameLayout(this);
        rootFrame = frame;
        frame.setBackgroundColor(Ui.bg(this));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        // Górny pasek tonalny (Material 3 top app bar).
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.topBar(this));
        header.setPadding(Util.dp(this, 18), Util.dp(this, 16),
                Util.dp(this, 10), Util.dp(this, 14));

        TextView title = new TextView(this);
        titleView = title;
        title.setText("Wiadomości");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.onTopBar(this));
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        android.widget.FrameLayout trashBox = new android.widget.FrameLayout(this);
        trashBox.setMinimumWidth(Util.dp(this, 48));
        trashBox.setMinimumHeight(Util.dp(this, 48));
        trashBox.setContentDescription("Kosz usuniętych rozmów");
        trashBox.setBackground(Ui.ripple(this, Ui.topBar(this), 24));
        trashBox.setOnClickListener(v ->
                startActivity(new Intent(this, TrashActivity.class)));
        View trashIcon = Ui.icon(this, Ui.ICON_TRASH, Ui.onTopBar(this), 24);
        trashBox.addView(trashIcon, new android.widget.FrameLayout.LayoutParams(
                Util.dp(this, 24), Util.dp(this, 24), Gravity.CENTER));
        header.addView(trashBox);

        android.widget.FrameLayout infoBox = new android.widget.FrameLayout(this);
        infoBox.setMinimumWidth(Util.dp(this, 48));
        infoBox.setMinimumHeight(Util.dp(this, 48));
        infoBox.setContentDescription("Ustawienia");
        infoBox.setBackground(Ui.ripple(this, Ui.topBar(this), 24));
        infoBox.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        View gear = Ui.gearIcon(this, 27, Ui.onTopBar(this));
        android.widget.FrameLayout.LayoutParams gearLp =
                new android.widget.FrameLayout.LayoutParams(
                        Util.dp(this, 27), Util.dp(this, 27), Gravity.CENTER);
        infoBox.addView(gear, gearLp);
        header.addView(infoBox);
        root.addView(header);

        // Baner tylko, gdy aplikacja naprawdę nie jest domyślna.
        bannerBox = new LinearLayout(this);
        bannerBox.setOrientation(LinearLayout.VERTICAL);
        bannerBox.setPadding(Util.dp(this, 16), Util.dp(this, 10),
                Util.dp(this, 16), Util.dp(this, 4));
        statusView = new TextView(this);
        statusView.setTextSize(14);
        statusView.setTextColor(Ui.text(this));
        bannerBox.addView(statusView);
        Button defaultButton = new Button(this);
        defaultButton.setText("Ustaw jako domyślną aplikację SMS");
        defaultButton.setTextColor(Ui.onAccent(this));
        defaultButton.setBackground(Ui.rounded(this, Ui.accent(this), 24));
        defaultButton.setOnClickListener(v -> requestDefaultRole());
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = Util.dp(this, 8);
        bannerBox.addView(defaultButton, btnLp);
        root.addView(bannerBox);

        // Wyszukiwarka jako prostokątne pole z ostrymi rogami.
        searchView = new EditText(this);
        searchView.setHint("Szukaj rozmów i wiadomości…");
        searchView.setSingleLine(true);
        searchView.setTextSize(15);
        searchView.setTextColor(Ui.text(this));
        searchView.setHintTextColor(Ui.muted(this));
        searchView.setBackground(Ui.rounded(this, Ui.surfaceVariant(this), 28));
        searchView.setPadding(Util.dp(this, 16), Util.dp(this, 10),
                Util.dp(this, 16), Util.dp(this, 10));
        searchView.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                queryRaw = s.toString().trim();
                query = queryRaw.toLowerCase();
                applyFilter();
            }
        });
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.setMargins(Util.dp(this, 14), Util.dp(this, 10),
                Util.dp(this, 14), Util.dp(this, 6));
        root.addView(searchView, searchLp);

        // Chipy widoków: Rozmowy / Zarchiwizowane / Zablokowane.
        viewChips = new LinearLayout(this);
        viewChips.setOrientation(LinearLayout.HORIZONTAL);
        viewChips.setPadding(Util.dp(this, 14), Util.dp(this, 4),
                Util.dp(this, 14), Util.dp(this, 4));
        root.addView(viewChips);

        unknownButton = new TextView(this);
        unknownButton.setTextSize(14);
        unknownButton.setTypeface(Typeface.DEFAULT_BOLD);
        unknownButton.setTextColor(Ui.accentText(this));
        unknownButton.setGravity(Gravity.CENTER);
        unknownButton.setBackground(Ui.ripple(this, Ui.surfaceVariant(this), 20));
        unknownButton.setPadding(Util.dp(this, 14), Util.dp(this, 9),
                Util.dp(this, 14), Util.dp(this, 9));
        unknownButton.setVisibility(View.GONE);
        unknownButton.setOnClickListener(v -> {
            showUnknown = !showUnknown;
            applyFilter();
        });
        LinearLayout.LayoutParams unknownLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        unknownLp.setMargins(Util.dp(this, 14), Util.dp(this, 4),
                Util.dp(this, 14), Util.dp(this, 4));
        root.addView(unknownButton, unknownLp);

        pendingMmsButton = new TextView(this);
        pendingMmsButton.setTextSize(14);
        pendingMmsButton.setTypeface(Typeface.DEFAULT_BOLD);
        pendingMmsButton.setTextColor(Ui.onAccent(this));
        pendingMmsButton.setGravity(Gravity.CENTER);
        pendingMmsButton.setBackground(Ui.ripple(this, Ui.accent(this), 20));
        pendingMmsButton.setPadding(Util.dp(this, 14), Util.dp(this, 10),
                Util.dp(this, 14), Util.dp(this, 10));
        pendingMmsButton.setVisibility(View.GONE);
        pendingMmsButton.setOnClickListener(v -> {
            int started = MmsManager.downloadAllPending(this);
            if (started > 0) {
                Toast.makeText(this, "Pobieranie MMS rozpoczęte…", Toast.LENGTH_SHORT).show();
            }
            updatePendingMmsButton();
        });
        LinearLayout.LayoutParams pendingLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pendingLp.setMargins(Util.dp(this, 14), Util.dp(this, 4),
                Util.dp(this, 14), Util.dp(this, 4));
        root.addView(pendingMmsButton, pendingLp);

        // Informacja o wynikach wyszukiwarki globalnej.
        searchInfo = new TextView(this);
        searchInfo.setTextSize(13);
        searchInfo.setTextColor(Ui.muted(this));
        searchInfo.setPadding(Util.dp(this, 18), Util.dp(this, 6),
                Util.dp(this, 18), Util.dp(this, 2));
        searchInfo.setVisibility(View.GONE);
        root.addView(searchInfo);

        int listSide = twoPane ? Util.dp(this, 6) : listSidePadding();
        ListView list = new ListView(this);
        threadList = list;
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setSelector(Ui.ripple(this, Ui.bg(this), 0));
        list.setPadding(listSide, 0, listSide, Util.dp(this, 88));
        list.setClipToPadding(false);
        list.setOnTouchListener(this::onThreadListTouch);
        adapter = new ThreadAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= shownThreads.size()) return;
            ThreadItem t = shownThreads.get(position);
            if (twoPane && t.id != selectedThreadId) {
                selectThread(t, -1, false, "");
            } else {
                openThread(t.id, t.address, t.title, -1, false, "");
            }
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            ThreadItem t = shownThreads.get(position);
            showThreadMenu(t);
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Lista wyników wyszukiwarki globalnej (zamiast listy rozmów).
        searchList = new ListView(this);
        searchList.setDivider(null);
        searchList.setDividerHeight(0);
        searchList.setSelector(Ui.ripple(this, Ui.bg(this), 0));
        searchList.setPadding(listSide, 0, listSide, Util.dp(this, 88));
        searchList.setClipToPadding(false);
        searchAdapter = new SearchAdapter();
        searchList.setAdapter(searchAdapter);
        searchList.setVisibility(View.GONE);
        searchList.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= searchResults.size()) return;
            GlobalSearch.Result r = searchResults.get(position);
            boolean sameSelection = twoPane
                    && r.threadId == selectedThreadId
                    && r.msgId == selectedFocusMsgId;
            if (twoPane && !sameSelection) {
                ThreadItem found = null;
                for (ThreadItem t : allThreads) {
                    if (t.id == r.threadId) { found = t; break; }
                }
                if (found != null) {
                    selectThread(found, r.msgId, r.isMms, queryRaw);
                } else {
                    // Rozmowa spoza wczytanej listy (np. zablokowana
                    // w innym widoku): panel z danych wyniku.
                    selectThreadSnapshot(r.threadId, r.address, r.title,
                            r.snippet, r.date, 0, 0, 0, r.isMms,
                            r.msgId, r.isMms, queryRaw);
                }
            } else {
                openThread(r.threadId, r.address, r.title,
                        r.msgId, r.isMms, queryRaw);
            }
        });
        searchList.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= searchResults.size()) return false;
            long tid = searchResults.get(position).threadId;
            for (ThreadItem t : allThreads) {
                if (t.id == tid) {
                    showThreadMenu(t);
                    return true;
                }
            }
            return false;
        });
        root.addView(searchList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        emptyView = new TextView(this);
        emptyView.setTextSize(15);
        emptyView.setTextColor(Ui.muted(this));
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(Util.dp(this, 32), Util.dp(this, 24),
                Util.dp(this, 32), Util.dp(this, 24));
        emptyView.setVisibility(View.GONE);
        root.addView(emptyView);
        if (twoPane) {
            LinearLayout columns = new LinearLayout(this);
            columns.setOrientation(LinearLayout.HORIZONTAL);
            columns.addView(root, new LinearLayout.LayoutParams(
                    Util.dp(this, LIST_COLUMN_WIDTH_DP),
                    ViewGroup.LayoutParams.MATCH_PARENT));
            View divider = new View(this);
            divider.setBackgroundColor(Ui.divider(this));
            columns.addView(divider, new LinearLayout.LayoutParams(
                    Math.max(1, Util.dp(this, 1)),
                    ViewGroup.LayoutParams.MATCH_PARENT));
            detailBox = new LinearLayout(this);
            detailBox.setOrientation(LinearLayout.VERTICAL);
            detailBox.setPadding(Util.dp(this, 20), Util.dp(this, 16),
                    Util.dp(this, 20), Util.dp(this, 16));
            // Przewijanie: szeroki, ale niski ekran (telefon w poziomie)
            // nie może uciąć przycisków panelu.
            android.widget.ScrollView detailScroll =
                    new android.widget.ScrollView(this);
            detailScroll.setBackgroundColor(Ui.surface(this));
            detailScroll.setFillViewport(true);
            detailScroll.addView(detailBox,
                    new android.widget.ScrollView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
            columns.addView(detailScroll, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            frame.addView(columns);
            renderDetailPanel();
        } else {
            frame.addView(root);
        }

        // FAB: tonalny kwadrat z ostrymi rogami.
        TextView fab = Ui.circleButton(this, "✎", 58,
                Ui.primaryContainer(this), Ui.onPrimaryContainer(this), 24);
        fab.setBackground(Ui.ripple(this, Ui.primaryContainer(this), 18));
        fab.setContentDescription("Nowa wiadomość");
        fab.setElevation(Util.dp(this, 6));
        fab.setOnClickListener(v -> startActivity(new Intent(this, ComposeActivity.class)));
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(
                Util.dp(this, 58), Util.dp(this, 58),
                Gravity.BOTTOM | (twoPane ? Gravity.START : Gravity.END));
        if (twoPane) {
            fabLp.setMargins(Util.dp(this,
                    LIST_COLUMN_WIDTH_DP - 58 - 18), 0, 0, Util.dp(this, 20));
        } else {
            fabLp.setMargins(0, 0, Util.dp(this, 18), Util.dp(this, 20));
        }
        frame.addView(fab, fabLp);

        Ui.applySystemBars(this);
        setContentView(frame);
        Ui.applyWindowInsets(frame, header, root);
        // FAB nad paskiem nawigacji (edge-to-edge, Android 15).
        frame.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout());
                top = bars.top;
                bottom = bars.bottom;
            }
            header.setPadding(header.getPaddingLeft(), Util.dp(this, 16) + top,
                    header.getPaddingRight(), header.getPaddingBottom());
            if (detailBox != null) {
                detailBox.setPadding(detailBox.getPaddingLeft(),
                        Util.dp(this, 16) + top, detailBox.getPaddingRight(),
                        Util.dp(this, 16) + bottom);
            }
            fabLp.bottomMargin = Util.dp(this, 20) + bottom;
            fab.setLayoutParams(fabLp);
            return insets;
        });
        frame.requestApplyInsets();
        Ui.applyFont(this, frame);
        updatePendingMmsButton();
    }

    // ------------------------------------------------------------------
    // Panel szczegółów wybranej rozmowy (układ dwukolumnowy, >= 840 dp)
    // ------------------------------------------------------------------

    /** Otwiera pełną rozmowę (osobny ekran) — jak na wąskim ekranie. */
    private void openThread(long threadId, String address, String title,
                            long focusMsgId, boolean focusIsMms,
                            String focusQuery) {
        Intent i = new Intent(this, ConversationActivity.class);
        i.putExtra("thread_id", threadId);
        i.putExtra("address", address);
        i.putExtra("title", title);
        if (focusMsgId > 0) {
            i.putExtra("focus_msg_id", focusMsgId);
            i.putExtra("focus_is_mms", focusIsMms);
            i.putExtra("focus_query", focusQuery == null ? "" : focusQuery);
        }
        startActivity(i);
    }

    private void selectThread(ThreadItem t, long focusMsgId,
                              boolean focusIsMms, String focusQuery) {
        selectThreadSnapshot(t.id, t.address, t.title, t.snippet, t.date,
                Math.max(t.unreadCount, t.read ? 0 : 1), t.messageCount,
                t.stateMask, t.hasAttachment,
                focusMsgId, focusIsMms, focusQuery);
    }

    private void selectThreadSnapshot(long threadId, String address,
                                      String title, String snippet,
                                      long date, int unread, int messageCount,
                                      int stateMask, boolean hasAttachment,
                                      long focusMsgId, boolean focusIsMms,
                                      String focusQuery) {
        selectedThreadId = threadId;
        selectedAddress = address == null ? "" : address;
        selectedTitle = title == null ? "" : title;
        selectedSnippet = snippet == null ? "" : snippet;
        selectedDate = date;
        selectedUnread = unread;
        selectedMessageCount = messageCount;
        selectedStateMask = stateMask;
        selectedHasAttachment = hasAttachment;
        selectedFocusMsgId = focusMsgId;
        selectedFocusIsMms = focusIsMms;
        selectedFocusQuery = focusQuery == null ? "" : focusQuery;
        if (adapter != null) adapter.notifyDataSetChanged();
        renderDetailPanel();
    }

    /**
     * Po przeładowaniu listy odświeża panel z aktualnych danych
     * wybranej rozmowy (np. po powrocie z rozmowy: przeczytane,
     * nowy snippet) albo odtwarza wybór sprzed obrotu ekranu.
     * Wybrana rozmowa, która zniknęła z listy (usunięta), czyści panel.
     */
    private void refreshDetailFromThreads() {
        if (!twoPane || detailBox == null) return;
        long wanted = selectedThreadId > 0 ? selectedThreadId
                : restoredSelectedThreadId;
        if (wanted <= 0) return;
        for (ThreadItem t : allThreads) {
            if (t.id == wanted) {
                if (selectedThreadId == wanted
                        && selectedSnippet.equals(t.snippet)
                        && selectedDate == t.date
                        && selectedUnread == Math.max(t.unreadCount,
                                t.read ? 0 : 1)
                        && selectedMessageCount == t.messageCount
                        && selectedStateMask == t.stateMask
                        && selectedTitle.equals(t.title)
                        && selectedAddress.equals(t.address)) {
                    return; // panel już pokazuje aktualne dane
                }
                boolean sameFocus = selectedThreadId == wanted;
                selectThread(t, sameFocus ? selectedFocusMsgId : -1,
                        sameFocus && selectedFocusIsMms,
                        sameFocus ? selectedFocusQuery : "");
                restoredSelectedThreadId = -1;
                return;
            }
        }
        if (selectedThreadId > 0 && !allThreads.isEmpty()) {
            selectedThreadId = -1;
            selectedFocusMsgId = -1;
            if (adapter != null) adapter.notifyDataSetChanged();
            renderDetailPanel();
        }
    }

    /** Buduje zawartość panelu: placeholder albo szczegóły rozmowy. */
    private void renderDetailPanel() {
        if (detailBox == null) return;
        detailBox.removeAllViews();
        if (selectedThreadId <= 0) {
            TextView heading = detailText("Wybierz rozmowę", 20, true,
                    Ui.text(this));
            detailBox.addView(heading);
            TextView hint = detailText("Dotknij rozmowę na liście po lewej, "
                    + "aby zobaczyć jej szczegóły. Pełna rozmowa otwiera "
                    + "się na osobnym ekranie przyciskiem „Otwórz rozmowę” "
                    + "albo ponownym dotknięciem rozmowy na liście.",
                    14.5f, false, Ui.muted(this));
            LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            hintLp.topMargin = Util.dp(this, 8);
            detailBox.addView(hint, hintLp);
            Ui.applyFont(this, detailBox);
            return;
        }

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        if (Prefs.avatars(this)) {
            head.addView(Ui.avatar(this, selectedTitle, 52));
        }
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView name = detailText(selectedTitle, 20, true, Ui.text(this));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(name);
        if (!selectedAddress.isEmpty()
                && !selectedAddress.equals(selectedTitle)) {
            titles.addView(detailText(selectedAddress, 14, false,
                    Ui.muted(this)));
        }
        LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titlesLp.leftMargin = Util.dp(this, 12);
        head.addView(titles, titlesLp);
        detailBox.addView(head);

        // Podgląd ostatniej wiadomości (z poszanowaniem ukrywania treści).
        String snippet = Prefs.listPreviewHidden(this)
                ? "Wiadomość ukryta"
                : selectedSnippet.isEmpty() && selectedHasAttachment
                        ? "Załącznik MMS" : selectedSnippet;
        if (!snippet.isEmpty()) {
            TextView preview = detailText(snippet, 15, false, Ui.text(this));
            preview.setMaxLines(6);
            preview.setEllipsize(TextUtils.TruncateAt.END);
            preview.setBackground(Ui.rounded(this, Ui.surfaceVariant(this), 0));
            preview.setPadding(Util.dp(this, 14), Util.dp(this, 12),
                    Util.dp(this, 14), Util.dp(this, 12));
            preview.setContentDescription("Ostatnia wiadomość: " + snippet);
            LinearLayout.LayoutParams previewLp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            previewLp.topMargin = Util.dp(this, 16);
            detailBox.addView(preview, previewLp);
        }

        StringBuilder meta = new StringBuilder();
        if (selectedDate > 0) {
            meta.append("Ostatnia wiadomość: ")
                    .append(Util.formatDateTime(selectedDate));
        }
        if (selectedMessageCount > 0) {
            if (meta.length() > 0) meta.append('\n');
            meta.append("Wiadomości w rozmowie: ")
                    .append(selectedMessageCount);
        }
        if (selectedUnread > 0) {
            if (meta.length() > 0) meta.append('\n');
            meta.append("Nieprzeczytane: ").append(selectedUnread);
        }
        String state = threadStateLabel(selectedStateMask);
        if (!state.isEmpty()) {
            if (meta.length() > 0) meta.append('\n');
            meta.append("Stan: ").append(state);
        }
        ThreadAppearanceLogic.Appearance appearance =
                ThreadAppearance.forAddress(this, selectedAddress);
        if (meta.length() > 0) meta.append('\n');
        meta.append("Kolor rozmowy: ")
                .append(ThreadAppearanceLogic.colorName(appearance.color));
        meta.append("\nTło rozmowy: ").append(
                ThreadAppearanceLogic.backgroundLabel(appearance,
                        ChatBackground.hasThreadPhoto(this, selectedAddress)));
        TextView metaView = detailText(meta.toString(), 14, false,
                Ui.muted(this));
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = Util.dp(this, 14);
        detailBox.addView(metaView, metaLp);

        final long threadId = selectedThreadId;
        final String address = selectedAddress;
        final String title = selectedTitle;
        detailBox.addView(detailButton("Otwórz rozmowę", true, v ->
                openThread(threadId, address, title, selectedFocusMsgId,
                        selectedFocusIsMms, selectedFocusQuery)));
        detailBox.addView(detailButton("Kolor rozmowy…", false, v ->
                ThreadAppearanceUi.showColorPicker(this, address, title,
                        this::renderDetailPanel)));
        detailBox.addView(detailButton("Tło rozmowy…", false, v ->
                ThreadAppearanceUi.showBackgroundPicker(this, address,
                        title, this::renderDetailPanel)));

        TextView hint = detailText("Pełna rozmowa otwiera się na osobnym "
                + "ekranie; panel pokazuje tylko podgląd wybranej rozmowy.",
                12.5f, false, Ui.muted(this));
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = Util.dp(this, 12);
        detailBox.addView(hint, hintLp);
        Ui.applyFont(this, detailBox);
    }

    private TextView detailText(String text, float sizeSp, boolean bold,
                                int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    /** Przycisk panelu: ostre rogi, zwarty, cel dotykowy 48 dp. */
    private TextView detailButton(String label, boolean primary,
                                  View.OnClickListener listener) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextSize(15);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(Util.dp(this, 48));
        button.setPadding(Util.dp(this, 16), Util.dp(this, 10),
                Util.dp(this, 16), Util.dp(this, 10));
        button.setTextColor(primary ? Ui.onAccent(this) : Ui.text(this));
        button.setBackground(Ui.ripple(this,
                primary ? Ui.accent(this) : Ui.surfaceVariant(this), 0));
        button.setContentDescription(label);
        button.setClickable(true);
        button.setFocusable(true);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 10);
        button.setLayoutParams(lp);
        return button;
    }

    private static String threadStateLabel(int mask) {
        StringBuilder sb = new StringBuilder();
        if (ThreadStateLogic.has(mask, ThreadStateLogic.PINNED)) {
            sb.append("przypięta");
        }
        if (ThreadStateLogic.has(mask, ThreadStateLogic.ARCHIVED)) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("zarchiwizowana");
        }
        if (ThreadStateLogic.has(mask, ThreadStateLogic.MUTED)) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("wyciszona");
        }
        if (ThreadStateLogic.has(mask, ThreadStateLogic.BLOCKED)) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("zablokowana");
        }
        return sb.toString();
    }

    private void updateStatus() {
        boolean isDefault = Util.isDefaultSmsApp(this);
        boolean noContacts = !Util.hasPerm(this, Manifest.permission.READ_CONTACTS);
        if (isDefault && !noContacts) {
            bannerBox.setVisibility(View.GONE);
            return;
        }
        bannerBox.setVisibility(View.VISIBLE);
        StringBuilder sb = new StringBuilder();
        if (!isDefault) {
            sb.append("Ta aplikacja nie jest jeszcze domyślną aplikacją SMS. "
                    + "Bez tego nie będzie odbierać i zapisywać nowych wiadomości.");
        }
        if (noContacts) {
            if (sb.length() > 0) sb.append("\n");
            sb.append("Bez dostępu do kontaktów zamiast nazw osób będą pokazywane numery telefonów.");
        }
        statusView.setText(sb.toString());
        // Przycisk ustawiania domyślnej tylko, gdy naprawdę nie jest domyślna.
        bannerBox.getChildAt(1).setVisibility(isDefault ? View.GONE : View.VISIBLE);
    }

    private void requestDefaultRole() {
        Util.requestDefaultRole(this);
    }


    // ------------------------------------------------------------------
    // Menu długiego przytrzymania rozmowy (arkusz dolny Material)
    // ------------------------------------------------------------------

    private void showThreadMenu(ThreadItem t) {
        boolean unread = !t.read || t.unreadCount > 0;
        boolean pinned = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.PINNED);
        boolean archived = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.ARCHIVED);
        boolean muted = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.MUTED);
        boolean blocked = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.BLOCKED);

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(Util.dp(this, 12), Util.dp(this, 10),
                Util.dp(this, 12), Util.dp(this, 18));

        // Uchwyt arkusza.
        View handle = new View(this);
        handle.setBackground(Ui.rounded(this, Ui.outline(this), 2));
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(
                Util.dp(this, 36), Util.dp(this, 4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = Util.dp(this, 12);
        sheet.addView(handle, handleLp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Util.dp(this, 8), 0, Util.dp(this, 8), Util.dp(this, 10));
        head.addView(Ui.avatar(this, t.title, 46));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(t.title);
        name.setTextSize(18);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(Ui.text(this));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(name);
        if (!t.address.isEmpty() && !t.address.equals(t.title)) {
            TextView addr = new TextView(this);
            addr.setText(t.address);
            addr.setTextSize(13.5f);
            addr.setTextColor(Ui.muted(this));
            titles.addView(addr);
        }
        LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titlesLp.leftMargin = Util.dp(this, 12);
        head.addView(titles, titlesLp);
        sheet.addView(head);

        final AlertDialog[] holder = new AlertDialog[1];
        addMenuItem(sheet, holder, Ui.ICON_OPEN, "Otwórz rozmowę", false, () -> {
            Intent i = new Intent(this, ConversationActivity.class);
            i.putExtra("thread_id", t.id);
            i.putExtra("address", t.address);
            i.putExtra("title", t.title);
            startActivity(i);
        });
        addMenuItem(sheet, holder, unread ? Ui.ICON_READ : Ui.ICON_UNREAD,
                unread ? "Oznacz jako przeczytane" : "Oznacz jako nieprzeczytane",
                false, () -> setThreadRead(t, unread));
        addMenuItem(sheet, holder, Ui.ICON_PIN,
                pinned ? "Odepnij" : "Przypnij na górze", false,
                () -> toggleState(t, ThreadStateLogic.PINNED,
                        pinned ? "Odpięto rozmowę." : "Przypięto rozmowę na górze listy."));
        addMenuItem(sheet, holder, archived ? Ui.ICON_UNARCHIVE : Ui.ICON_ARCHIVE,
                archived ? "Przywróć z archiwum" : "Archiwizuj", false,
                () -> toggleState(t, ThreadStateLogic.ARCHIVED,
                        archived ? "Przywrócono rozmowę z archiwum."
                                : "Zarchiwizowano rozmowę. Nowa wiadomość przywróci ją na listę."));
        addMenuItem(sheet, holder, muted ? Ui.ICON_BELL : Ui.ICON_MUTE,
                muted ? "Wyłącz wyciszenie" : "Wycisz powiadomienia", false,
                () -> toggleState(t, ThreadStateLogic.MUTED,
                        muted ? "Włączono powiadomienia dla rozmowy."
                                : "Wyciszono rozmowę — bez powiadomień i dźwięku."));
        addMenuItem(sheet, holder, Ui.ICON_BLOCK,
                blocked ? "Odblokuj numer" : "Zablokuj numer", false,
                () -> {
                    if (blocked) {
                        toggleState(t, ThreadStateLogic.BLOCKED,
                                "Odblokowano numer — rozmowa wraca na listę.");
                    } else {
                        confirmBlock(t);
                    }
                });
        addMenuItem(sheet, holder, Ui.ICON_BELL, "Przypomnij o tej rozmowie…",
                false, () -> Reminders.showPicker(this, t.id, t.address,
                        t.title, null));
        addMenuItem(sheet, holder, Ui.ICON_INFO, "Kolor rozmowy…", false,
                () -> ThreadAppearanceUi.showColorPicker(this, t.address,
                        t.title, this::renderDetailPanel));
        addMenuItem(sheet, holder, Ui.ICON_INFO, "Tło rozmowy…", false,
                () -> ThreadAppearanceUi.showBackgroundPicker(this, t.address,
                        t.title, this::renderDetailPanel));
        addMenuItem(sheet, holder, Ui.ICON_OPEN, "Eksportuj rozmowę (TXT/PDF)…",
                false, () -> {
                    Intent i = new Intent(this, ConversationActivity.class);
                    i.putExtra("thread_id", t.id);
                    i.putExtra("address", t.address);
                    i.putExtra("title", t.title);
                    i.putExtra("open_export", true);
                    startActivity(i);
                });
        addMenuItem(sheet, holder, Ui.ICON_INFO, "Szczegóły rozmowy", false,
                () -> showThreadDetails(t));
        addMenuItem(sheet, holder, Ui.ICON_TRASH, "Usuń rozmowę", true,
                () -> confirmDeleteThread(t));

        Ui.applyFont(this, sheet);
        holder[0] = Ui.bottomSheet(this, sheet);
    }

    private void addMenuItem(LinearLayout sheet, AlertDialog[] holder, int iconKind,
                             String label, boolean danger, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Util.dp(this, 56));
        row.setPadding(Util.dp(this, 12), Util.dp(this, 8),
                Util.dp(this, 12), Util.dp(this, 8));
        row.setBackground(Ui.ripple(this, Ui.surface(this), 16));
        row.setContentDescription(label);
        row.setClickable(true);
        row.setFocusable(true);
        int color = danger ? Color.rgb(186, 26, 26) : Ui.accentText(this);
        if (danger && Util.isDark(this)) color = Color.rgb(255, 180, 171);
        row.addView(Ui.icon(this, iconKind, color, 24));
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextSize(16);
        text.setTextColor(danger ? color : Ui.text(this));
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.leftMargin = Util.dp(this, 16);
        row.addView(text, textLp);
        row.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            action.run();
        });
        sheet.addView(row);
    }

    /** Przełącza flagę stanu rozmowy (przypięcie/archiwum/wyciszenie/blokada). */
    private void toggleState(ThreadItem t, int flag, String toast) {
        boolean on = !ThreadStateLogic.has(t.stateMask, flag);
        t.stateMask = ThreadStates.setFlag(this, t.address, flag, on);
        Toast.makeText(this, toast, Toast.LENGTH_SHORT).show();
        loadThreads();
    }

    private void confirmBlock(ThreadItem t) {
        Ui.dialog(this)
                .setTitle("Zablokować numer?")
                .setMessage("Rozmowa z „" + t.title + "” zniknie z głównej listy "
                        + "i trafi do widoku „Zablokowane”, a nowe wiadomości "
                        + "nie pokażą powiadomienia. Wiadomości nie są kasowane — "
                        + "możesz je czytać w widoku „Zablokowane” i odblokować "
                        + "numer w każdej chwili (długie przytrzymanie).")
                .setPositiveButton("Zablokuj", (d, w) -> toggleState(t,
                        ThreadStateLogic.BLOCKED,
                        "Zablokowano numer. Rozmowa jest w widoku „Zablokowane”."))
                .setNegativeButton("Anuluj", null)
                .show();
    }

    /** Oznacza rozmowę jako przeczytaną albo ostatnią wiadomość jako nieprzeczytaną. */
    private void setThreadRead(ThreadItem t, boolean markRead) {
        if (!Util.isDefaultSmsApp(this)) {
            Toast.makeText(this,
                    "Ta funkcja działa, gdy aplikacja jest domyślną aplikacją SMS.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            try {
                if (markRead) {
                    android.content.ContentValues v = new android.content.ContentValues();
                    v.put(Telephony.Sms.READ, 1);
                    v.put(Telephony.Sms.SEEN, 1);
                    getContentResolver().update(Telephony.Sms.CONTENT_URI, v,
                            Telephony.Sms.THREAD_ID + "=?",
                            new String[]{String.valueOf(t.id)});
                    android.content.ContentValues mv = new android.content.ContentValues();
                    mv.put(Telephony.Mms.READ, 1);
                    mv.put(Telephony.Mms.SEEN, 1);
                    getContentResolver().update(Telephony.Mms.CONTENT_URI, mv,
                            Telephony.Mms.THREAD_ID + "=?",
                            new String[]{String.valueOf(t.id)});
                } else {
                    markLastIncomingUnread(t.id);
                }
            } catch (Exception ignored) {}
            UnreadBadge.refreshAsync(this);
            runOnUiThread(() -> {
                Toast.makeText(this, markRead
                                ? "Oznaczono jako przeczytane."
                                : "Oznaczono jako nieprzeczytane.",
                        Toast.LENGTH_SHORT).show();
                loadThreads();
            });
        }).start();
    }

    /** Ostatnia przychodząca wiadomość wątku wraca do nieprzeczytanych. */
    private void markLastIncomingUnread(long threadId) {
        long smsId = -1, smsDate = -1, mmsId = -1, mmsDate = -1;
        try {
            Cursor c = getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms._ID, Telephony.Sms.DATE},
                    Telephony.Sms.THREAD_ID + "=? AND " + Telephony.Sms.TYPE + "="
                            + Telephony.Sms.MESSAGE_TYPE_INBOX,
                    new String[]{String.valueOf(threadId)},
                    Telephony.Sms.DATE + " DESC LIMIT 1");
            if (c != null) {
                try {
                    if (c.moveToFirst()) { smsId = c.getLong(0); smsDate = c.getLong(1); }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        try {
            Cursor c = getContentResolver().query(Telephony.Mms.CONTENT_URI,
                    new String[]{Telephony.Mms._ID, Telephony.Mms.DATE},
                    Telephony.Mms.THREAD_ID + "=? AND " + Telephony.Mms.MESSAGE_BOX + "="
                            + Telephony.Mms.MESSAGE_BOX_INBOX,
                    new String[]{String.valueOf(threadId)},
                    Telephony.Mms.DATE + " DESC LIMIT 1");
            if (c != null) {
                try {
                    if (c.moveToFirst()) { mmsId = c.getLong(0); mmsDate = c.getLong(1) * 1000L; }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        android.content.ContentValues v = new android.content.ContentValues();
        if (smsId > 0 && smsDate >= mmsDate) {
            v.put(Telephony.Sms.READ, 0);
            getContentResolver().update(Telephony.Sms.CONTENT_URI, v,
                    Telephony.Sms._ID + "=?", new String[]{String.valueOf(smsId)});
        } else if (mmsId > 0) {
            v.put(Telephony.Mms.READ, 0);
            getContentResolver().update(Telephony.Mms.CONTENT_URI, v,
                    Telephony.Mms._ID + "=?", new String[]{String.valueOf(mmsId)});
        }
    }

    private void showThreadDetails(ThreadItem t) {
        new Thread(() -> {
            int sms = countThreadRows(Telephony.Sms.CONTENT_URI, t.id);
            int mms = countThreadRows(Telephony.Mms.CONTENT_URI, t.id);
            long first = Long.MAX_VALUE, last = 0;
            long[] smsRange = threadDateRange(Telephony.Sms.CONTENT_URI,
                    Telephony.Sms.DATE, t.id, 1);
            long[] mmsRange = threadDateRange(Telephony.Mms.CONTENT_URI,
                    Telephony.Mms.DATE, t.id, 1000);
            first = Math.min(smsRange[0], mmsRange[0]);
            last = Math.max(smsRange[1], mmsRange[1]);
            StringBuilder sb = new StringBuilder();
            sb.append("Numer: ").append(t.address.isEmpty() ? "brak" : t.address);
            sb.append("\nWiadomości: ").append(sms + mms)
                    .append(" (SMS: ").append(sms).append(", MMS: ").append(mms).append(")");
            if (first != Long.MAX_VALUE) {
                sb.append("\nPierwsza: ").append(Util.formatDateTime(first));
            }
            if (last > 0) sb.append("\nOstatnia: ").append(Util.formatDateTime(last));
            if (t.unreadCount > 0) sb.append("\nNieprzeczytanych: ").append(t.unreadCount);
            String states = stateSummary(t.stateMask);
            if (!states.isEmpty()) sb.append("\nStan: ").append(states);
            final String text = sb.toString();
            runOnUiThread(() -> Ui.dialog(this)
                    .setTitle(t.title)
                    .setMessage(text)
                    .setPositiveButton("Zamknij", null)
                    .show());
        }).start();
    }

    private String stateSummary(int mask) {
        StringBuilder sb = new StringBuilder();
        if (ThreadStateLogic.has(mask, ThreadStateLogic.PINNED)) sb.append("przypięta");
        if (ThreadStateLogic.has(mask, ThreadStateLogic.ARCHIVED)) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("zarchiwizowana");
        }
        if (ThreadStateLogic.has(mask, ThreadStateLogic.MUTED)) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("wyciszona");
        }
        if (ThreadStateLogic.has(mask, ThreadStateLogic.BLOCKED)) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("zablokowana");
        }
        return sb.toString();
    }

    private int countThreadRows(Uri uri, long threadId) {
        try {
            Cursor c = getContentResolver().query(uri, new String[]{"_id"},
                    Telephony.Sms.THREAD_ID + "=?",
                    new String[]{String.valueOf(threadId)}, null);
            if (c != null) {
                int n = c.getCount();
                c.close();
                return n;
            }
        } catch (Exception ignored) {}
        return 0;
    }

    /** [najstarsza, najnowsza] data wątku w ms (multiplier dla MMS w sekundach). */
    private long[] threadDateRange(Uri uri, String dateCol, long threadId, long multiplier) {
        long first = Long.MAX_VALUE, last = 0;
        try {
            Cursor c = getContentResolver().query(uri, new String[]{dateCol},
                    Telephony.Sms.THREAD_ID + "=?",
                    new String[]{String.valueOf(threadId)}, dateCol + " ASC");
            if (c != null) {
                try {
                    if (c.moveToFirst()) first = c.getLong(0) * multiplier;
                    if (c.moveToLast()) last = c.getLong(0) * multiplier;
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return new long[]{first, last};
    }

    private void confirmDeleteThread(ThreadItem t) {
        if (!Util.isDefaultSmsApp(this)) {
            Toast.makeText(this,
                    "Usuwanie rozmów działa, gdy aplikacja jest domyślną aplikacją SMS.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Runnable delete = () -> new Thread(() -> {
            // Najpierw pełna kopia do kosza — bez niej nie usuwamy.
            BackupFormat.TrashEntry entry = new BackupFormat.TrashEntry();
            entry.kind = "rozmowa";
            entry.title = t.title;
            entry.address = t.address;
            MessageStore.captureThread(this, t.id, entry.sms, entry.mms);
            String trashId = entry.total() > 0 ? Trash.save(this, entry) : null;
            if (entry.total() > 0 && trashId == null) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Nie udało się zapisać kopii do kosza — rozmowa nie została usunięta.",
                        Toast.LENGTH_LONG).show());
                return;
            }
            int removed = 0;
            try {
                removed += getContentResolver().delete(Telephony.Sms.CONTENT_URI,
                        Telephony.Sms.THREAD_ID + "=?",
                        new String[]{String.valueOf(t.id)});
            } catch (Exception ignored) {}
            try {
                removed += getContentResolver().delete(Telephony.Mms.CONTENT_URI,
                        Telephony.Mms.THREAD_ID + "=?",
                        new String[]{String.valueOf(t.id)});
            } catch (Exception ignored) {}
            final int n = removed;
            runOnUiThread(() -> {
                loadThreads();
                if (trashId != null) {
                    Ui.showUndoBar(this, rootFrame,
                            "Usunięto rozmowę (" + n + " wiadomości)",
                            () -> undoTrash(trashId));
                } else {
                    Toast.makeText(this, "Usunięto rozmowę (" + n + " wiadomości).",
                            Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
        if (Prefs.getBool(this, Prefs.CONFIRM_DELETE, true)) {
            int days = Prefs.trashDays(this);
            Ui.dialog(this)
                    .setTitle("Usunąć rozmowę?")
                    .setMessage("Rozmowa z „" + t.title + "” trafi do kosza"
                            + (days > 0 ? " na " + days + " dni" : "")
                            + ". Będziesz mógł ją cofnąć od razu albo przywrócić "
                            + "później z kosza (🗑️ na górze listy).")
                    .setPositiveButton("Usuń", (d, w) -> delete.run())
                    .setNegativeButton("Anuluj", null)
                    .show();
        } else {
            delete.run();
        }
    }

    /** Cofnięcie usunięcia z paska „Usunięto · Cofnij”. */
    private void undoTrash(String trashId) {
        new Thread(() -> {
            MessageStore.RestoreResult r = Trash.restore(this, trashId);
            runOnUiThread(() -> {
                Toast.makeText(this, r == null
                                ? "Nie udało się cofnąć usunięcia."
                                : "Przywrócono " + r.imported + " wiadomości.",
                        Toast.LENGTH_SHORT).show();
                loadThreads();
            });
        }).start();
    }

    /** Czy rozmowa jest od nieznanego numeru (brak w kontaktach, adres numeryczny). */
    private boolean isUnknownNumber(ThreadItem t) {
        if (t.address == null || t.address.isEmpty()) return false;
        if (!t.title.equals(t.address)) return false; // ma nazwę z kontaktów
        String a = t.address.replaceAll("[\\s\\-()]", "");
        return a.matches("\\+?\\d{6,}");
    }

    private void showPrivacyInfo(boolean firstRun) {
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

    private void requestNeededPermissions() {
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
        updateStatus();
        loadThreads();
    }

    private Map<Long, Integer> unreadCounts() {
        Map<Long, Integer> map = new HashMap<>();
        try {
            Cursor c = getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms.THREAD_ID},
                    Telephony.Sms.READ + "=0", null, null);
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
                    Telephony.Mms.READ + "=0", null, null);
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

    private void loadThreads() {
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
                applyFilter();
            });
        }).start();
    }

    private String titleFor(String addresses) {
        if (addresses == null || addresses.isEmpty()) return "Rozmowa bez numeru";
        String[] parts = addresses.split(",\\s*");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(Util.contactName(this, p.trim()));
        }
        return sb.toString();
    }

    private int countInView(int view) {
        int n = 0;
        for (ThreadItem t : allThreads) {
            if (ThreadStateLogic.visibleIn(t.stateMask, view)) n++;
        }
        return n;
    }

    /** Chipy widoków listy (Material): Rozmowy / Zarchiwizowane / Zablokowane. */
    private void renderViewChips() {
        if (viewChips == null) return;
        viewChips.removeAllViews();
        int archived = countInView(ThreadStateLogic.VIEW_ARCHIVED);
        int blocked = countInView(ThreadStateLogic.VIEW_BLOCKED);
        addViewChip("Rozmowy", ThreadStateLogic.VIEW_MAIN);
        if (archived > 0 || viewMode == ThreadStateLogic.VIEW_ARCHIVED) {
            addViewChip("Zarchiwizowane (" + archived + ")",
                    ThreadStateLogic.VIEW_ARCHIVED);
        }
        if (blocked > 0 || viewMode == ThreadStateLogic.VIEW_BLOCKED) {
            addViewChip("Zablokowane (" + blocked + ")",
                    ThreadStateLogic.VIEW_BLOCKED);
        }
        if (titleView != null) {
            titleView.setText(viewMode == ThreadStateLogic.VIEW_ARCHIVED
                    ? "Zarchiwizowane"
                    : viewMode == ThreadStateLogic.VIEW_BLOCKED
                            ? "Zablokowane" : "Wiadomości");
        }
        Ui.applyFont(this, viewChips);
    }

    private void addViewChip(String label, final int view) {
        boolean active = viewMode == view;
        TextView chip = new TextView(this);
        chip.setText(label);
        chip.setTextSize(14);
        chip.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        chip.setTextColor(active ? Ui.onPrimaryContainer(this) : Ui.text(this));
        chip.setGravity(Gravity.CENTER);
        chip.setMinHeight(Util.dp(this, 48));
        chip.setPadding(Util.dp(this, 16), Util.dp(this, 8),
                Util.dp(this, 16), Util.dp(this, 8));
        chip.setBackground(Ui.ripple(this,
                active ? Ui.primaryContainer(this) : Ui.surfaceVariant(this), 24));
        chip.setContentDescription(label + (active ? ", wybrany widok" : ""));
        chip.setOnClickListener(v -> {
            viewMode = view;
            applyFilter();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Util.dp(this, 8);
        viewChips.addView(chip, lp);
    }

    private void updateEmptyView() {
        if (emptyView == null) return;
        if (!shownThreads.isEmpty() || !query.isEmpty()) {
            emptyView.setVisibility(View.GONE);
            return;
        }
        emptyView.setText(viewMode == ThreadStateLogic.VIEW_ARCHIVED
                ? "Brak zarchiwizowanych rozmów.\nArchiwizujesz długim przytrzymaniem rozmowy."
                : viewMode == ThreadStateLogic.VIEW_BLOCKED
                        ? "Brak zablokowanych rozmów."
                        : "Brak rozmów.");
        emptyView.setVisibility(View.VISIBLE);
    }

    /** Margines boczny listy na dużych ekranach (maks. szerokość treści). */
    private int listSidePadding() {
        int widthDp = getResources().getConfiguration().screenWidthDp;
        return Util.dp(this, ScalingLogic.contentSidePaddingDp(widthDp, 6));
    }

    private void applyFilter() {
        renderViewChips();
        boolean searching = !queryRaw.isEmpty();
        if (searchList != null) {
            searchList.setVisibility(searching ? View.VISIBLE : View.GONE);
            threadList.setVisibility(searching ? View.GONE : View.VISIBLE);
            searchInfo.setVisibility(searching ? View.VISIBLE : View.GONE);
            if (viewChips != null) {
                viewChips.setVisibility(searching ? View.GONE : View.VISIBLE);
            }
            if (searching) {
                if (unknownButton != null) unknownButton.setVisibility(View.GONE);
                if (emptyView != null) emptyView.setVisibility(View.GONE);
                searchInfo.setText("Szukam we wszystkich rozmowach…");
                // Debounce: wyszukiwanie w tle dopiero po chwili pisania.
                searchHandler.removeCallbacks(searchRunnable);
                searchHandler.postDelayed(searchRunnable, 250);
                refreshDetailFromThreads();
                return;
            }
            searchHandler.removeCallbacks(searchRunnable);
            searchGeneration++;
            updatePendingMmsButton();
        }
        boolean spamFilter = Prefs.getBool(this, Prefs.SPAM_FILTER, false)
                && viewMode == ThreadStateLogic.VIEW_MAIN;
        int unknownCount = 0;
        if (spamFilter) {
            for (ThreadItem t : allThreads) {
                if (ThreadStateLogic.visibleIn(t.stateMask, viewMode)
                        && isUnknownNumber(t)) unknownCount++;
            }
        }
        if (unknownButton != null) {
            if (spamFilter && unknownCount > 0) {
                unknownButton.setVisibility(View.VISIBLE);
                unknownButton.setText(showUnknown
                        ? "← Pokaż wszystkie rozmowy"
                        : "Nieznane numery (" + unknownCount + ")");
            } else {
                unknownButton.setVisibility(View.GONE);
                showUnknown = false;
            }
        }
        shownThreads.clear();
        for (ThreadItem t : allThreads) {
            if (!ThreadStateLogic.visibleIn(t.stateMask, viewMode)) continue;
            if (!spamFilter || showUnknown == isUnknownNumber(t)) {
                shownThreads.add(t);
            }
        }
        adapter.notifyDataSetChanged();
        updateEmptyView();
        refreshDetailFromThreads();
    }

    /**
     * Wyszukiwarka globalna: treść SMS i tekstów MMS we wszystkich
     * rozmowach (też zarchiwizowanych i zablokowanych) oraz nazwy
     * rozmówców, bez rozróżniania wielkości liter i polskich znaków.
     * Wyniki od najnowszych, maks. GlobalSearch.MAX_RESULTS.
     * Cała praca w tle; starsze wyniki odrzuca licznik generacji.
     */
    private void runGlobalSearch() {
        final String q = queryRaw;
        if (q.isEmpty()) return;
        final int generation = ++searchGeneration;
        final List<ThreadItem> threadsSnapshot = new ArrayList<>(allThreads);
        final boolean hideBody = Prefs.listPreviewHidden(this);
        new Thread(() -> {
            Map<Long, ThreadItem> byThread = new HashMap<>();
            for (ThreadItem t : threadsSnapshot) byThread.put(t.id, t);
            List<GlobalSearch.Result> results = new ArrayList<>();
            Set<Long> threadsWithHits = new HashSet<>();
            int collectLimit = GlobalSearch.MAX_RESULTS * 4;

            // SMS-y od najnowszych; kończymy po zebraniu zapasu wyników.
            try {
                Cursor c = getContentResolver().query(Telephony.Sms.CONTENT_URI,
                        new String[]{Telephony.Sms._ID, Telephony.Sms.THREAD_ID,
                                Telephony.Sms.BODY, Telephony.Sms.DATE,
                                Telephony.Sms.TYPE, Telephony.Sms.ADDRESS},
                        null, null, Telephony.Sms.DATE + " DESC");
                if (c != null) {
                    try {
                        while (c.moveToNext() && results.size() < collectLimit) {
                            long tid = c.getLong(1);
                            ThreadItem t = byThread.get(tid);
                            String title = t != null ? t.title
                                    : Util.contactName(this, c.getString(5));
                            String address = t != null ? t.address
                                    : (c.getString(5) == null ? "" : c.getString(5));
                            int type = c.getInt(4);
                            boolean outgoing =
                                    type == Telephony.Sms.MESSAGE_TYPE_SENT
                                            || type == Telephony.Sms.MESSAGE_TYPE_OUTBOX
                                            || type == Telephony.Sms.MESSAGE_TYPE_QUEUED;
                            GlobalSearch.Result r = GlobalSearch.resultFor(
                                    tid, c.getLong(0), false, outgoing,
                                    c.getLong(3), title, address,
                                    c.getString(2), q);
                            if (r != null) {
                                results.add(r);
                                threadsWithHits.add(tid);
                            }
                        }
                    } finally { c.close(); }
                }
            } catch (Exception ignored) {}

            // Teksty MMS: najpierw hurtem z tabeli części, awaryjnie temat.
            Map<Long, String> mmsTexts = new HashMap<>();
            boolean mmsBulkOk = false;
            try {
                Cursor c = getContentResolver().query(
                        Uri.parse("content://mms/part"),
                        new String[]{"mid", "text"}, "ct=?",
                        new String[]{"text/plain"}, null);
                if (c != null) {
                    mmsBulkOk = true;
                    try {
                        while (c.moveToNext()) {
                            String text = c.getString(1);
                            if (text == null || text.trim().isEmpty()) continue;
                            long mid = c.getLong(0);
                            String prev = mmsTexts.get(mid);
                            mmsTexts.put(mid, prev == null
                                    ? text.trim() : prev + "\n" + text.trim());
                        }
                    } finally { c.close(); }
                }
            } catch (Exception ignored) {}
            try {
                Cursor c = getContentResolver().query(Telephony.Mms.CONTENT_URI,
                        new String[]{Telephony.Mms._ID, Telephony.Mms.THREAD_ID,
                                Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX,
                                Telephony.Mms.SUBJECT},
                        null, null, Telephony.Mms.DATE + " DESC");
                if (c != null) {
                    try {
                        while (c.moveToNext() && results.size() < collectLimit) {
                            long mid = c.getLong(0);
                            long tid = c.getLong(1);
                            ThreadItem t = byThread.get(tid);
                            String subject = c.getString(4);
                            String text = mmsTexts.get(mid);
                            if (text == null && !mmsBulkOk) {
                                // Producent ogranicza zapytanie hurtem —
                                // teksty pobieramy per wiadomość MMS.
                                text = mmsTextParts(mid);
                            }
                            String full = (subject == null || subject.trim().isEmpty()
                                    ? "" : subject.trim())
                                    + (text == null ? ""
                                            : ((subject == null
                                                    || subject.trim().isEmpty())
                                                    ? "" : "\n") + text);
                            if (full.isEmpty()) continue;
                            int box = c.getInt(3);
                            boolean outgoing =
                                    box == Telephony.Mms.MESSAGE_BOX_SENT
                                            || box == Telephony.Mms.MESSAGE_BOX_OUTBOX
                                            || box == Telephony.Mms.MESSAGE_BOX_FAILED;
                            GlobalSearch.Result r = GlobalSearch.resultFor(
                                    tid, mid, true, outgoing, c.getLong(2) * 1000L,
                                    t != null ? t.title : "Rozmowa MMS",
                                    t != null ? t.address : "", full, q);
                            if (r != null) {
                                results.add(r);
                                threadsWithHits.add(tid);
                            }
                        }
                    } finally { c.close(); }
                }
            } catch (Exception ignored) {}

            // Dopasowanie nazwy/numeru rozmówcy (gdy treść nie trafiła).
            for (ThreadItem t : threadsSnapshot) {
                if (threadsWithHits.contains(t.id)) continue;
                if (GlobalSearch.matches(t.title, q)
                        || GlobalSearch.matches(t.address, q)) {
                    GlobalSearch.Result r = new GlobalSearch.Result();
                    r.threadId = t.id;
                    r.msgId = -1;
                    r.date = t.date;
                    r.title = t.title;
                    r.address = t.address;
                    r.text = t.snippet;
                    int[] hit = GlobalSearch.firstHit(t.snippet, q);
                    if (hit != null) {
                        GlobalSearch.Snippet sn =
                                GlobalSearch.snippet(t.snippet, hit[0], hit[1]);
                        r.snippet = sn.text;
                        r.hlStart = sn.start;
                        r.hlEnd = sn.end;
                    } else {
                        r.snippet = t.snippet;
                    }
                    results.add(r);
                }
            }

            final List<GlobalSearch.Result> limited =
                    GlobalSearch.sortAndLimit(results);
            if (hideBody) {
                for (GlobalSearch.Result r : limited) {
                    r.snippet = "🔒 Wiadomość ukryta";
                    r.hlStart = -1;
                    r.hlEnd = -1;
                }
            }
            runOnUiThread(() -> {
                if (generation != searchGeneration || !q.equals(queryRaw)) return;
                searchResults.clear();
                searchResults.addAll(limited);
                searchAdapter.notifyDataSetChanged();
                searchInfo.setText(limited.isEmpty()
                        ? "Brak wyników dla „" + q + "” we wszystkich rozmowach."
                        : "Wyniki: " + limited.size()
                                + " (najnowsze najpierw; dotknij, aby otworzyć "
                                + "rozmowę przy wiadomości)");
            });
        }).start();
    }

    /** Tekstowe części jednej wiadomości MMS (awaryjnie w wyszukiwarce). */
    private String mmsTextParts(long mmsId) {
        StringBuilder sb = new StringBuilder();
        try {
            Cursor c = getContentResolver().query(Uri.parse("content://mms/part"),
                    new String[]{"ct", "text"}, "mid=?",
                    new String[]{String.valueOf(mmsId)}, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        if ("text/plain".equals(c.getString(0))) {
                            String t = c.getString(1);
                            if (t != null && !t.trim().isEmpty()) {
                                if (sb.length() > 0) sb.append("\n");
                                sb.append(t.trim());
                            }
                        }
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return sb.length() == 0 ? null : sb.toString();
    }

    // ------------------------------------------------------------------
    // Gest przesunięcia rozmowy w bok (akcje konfigurowalne w ustawieniach)
    // ------------------------------------------------------------------

    private int swipeLeftAction() {
        return SwipeLogic.safeAction(Prefs.getInt(
                this, Prefs.SWIPE_LEFT, SwipeLogic.DEFAULT_LEFT));
    }

    private int swipeRightAction() {
        return SwipeLogic.safeAction(Prefs.getInt(
                this, Prefs.SWIPE_RIGHT, SwipeLogic.DEFAULT_RIGHT));
    }

    /**
     * Obsługa dotyku listy: gest poziomy przejmujemy dopiero, gdy wyraźnie
     * dominuje nad pionowym — przewijanie i długie przytrzymanie działają
     * jak dotąd. Zwracamy true tylko dla przejętego gestu.
     */
    private boolean onThreadListTouch(View view, MotionEvent event) {
        int leftAction = swipeLeftAction();
        int rightAction = swipeRightAction();
        if (leftAction == SwipeLogic.NONE && rightAction == SwipeLogic.NONE) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                swipeDownX = event.getX();
                swipeDownY = event.getY();
                swiping = false;
                swipePosition = threadList.pointToPosition(
                        (int) event.getX(), (int) event.getY());
                swipeCard = null;
                swipeBackground = null;
                if (swipePosition >= 0) {
                    int childIndex = swipePosition
                            - threadList.getFirstVisiblePosition();
                    View row = threadList.getChildAt(childIndex);
                    if (row != null) {
                        swipeCard = row.findViewWithTag("swipe_card");
                        swipeBackground = row.findViewWithTag("swipe_bg");
                    }
                }
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                if (swipePosition < 0 || swipeCard == null) return false;
                float dx = event.getX() - swipeDownX;
                float dy = event.getY() - swipeDownY;
                if (!swiping) {
                    int slop = ViewConfiguration.get(this).getScaledTouchSlop();
                    int action = SwipeLogic.actionFor(dx, leftAction, rightAction);
                    if (action == SwipeLogic.NONE
                            || !SwipeLogic.isHorizontal(dx, dy, slop)) {
                        return false;
                    }
                    swiping = true;
                    // Anuluj długie przytrzymanie i kliknięcie listy.
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    threadList.onTouchEvent(cancel);
                    cancel.recycle();
                    threadList.requestDisallowInterceptTouchEvent(true);
                }
                float width = swipeCard.getWidth();
                float clamped = Math.max(-width * 0.75f,
                        Math.min(width * 0.75f, dx));
                // Gest w stronę wyłączonej akcji nie przesuwa karty.
                if (SwipeLogic.actionFor(clamped, leftAction, rightAction)
                        == SwipeLogic.NONE) {
                    clamped = 0;
                }
                swipeCard.setTranslationX(clamped);
                updateSwipeBackground(clamped, leftAction, rightAction);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!swiping) return false;
                swiping = false;
                float dx = swipeCard == null ? 0 : swipeCard.getTranslationX();
                int action = SwipeLogic.actionFor(dx, leftAction, rightAction);
                boolean trigger = event.getActionMasked() == MotionEvent.ACTION_UP
                        && action != SwipeLogic.NONE
                        && swipeCard != null
                        && SwipeLogic.shouldTrigger(dx, swipeCard.getWidth());
                final View card = swipeCard;
                final View bg = swipeBackground;
                final int position = swipePosition;
                swipeCard = null;
                swipeBackground = null;
                swipePosition = -1;
                if (card == null) return true;
                if (trigger && position >= 0 && position < shownThreads.size()) {
                    ThreadItem t = shownThreads.get(position);
                    if (action == SwipeLogic.DELETE) {
                        // Usuwanie przez kosz jak z menu (z potwierdzeniem
                        // wg ustawień) — karta wraca na miejsce.
                        animateCardBack(card, bg);
                        confirmDeleteThread(t);
                    } else if (action == SwipeLogic.READ
                            && t.read && t.unreadCount == 0) {
                        animateCardBack(card, bg);
                        Toast.makeText(this,
                                "Rozmowa jest już przeczytana.",
                                Toast.LENGTH_SHORT).show();
                    } else {
                        float target = dx > 0 ? card.getWidth() : -card.getWidth();
                        card.animate().translationX(target).setDuration(180)
                                .withEndAction(() -> {
                                    card.setTranslationX(0);
                                    if (bg != null) bg.setVisibility(View.INVISIBLE);
                                    performSwipeAction(t, action);
                                }).start();
                    }
                } else {
                    animateCardBack(card, bg);
                }
                return true;
            }
            default:
                return swiping;
        }
    }

    private void animateCardBack(View card, View bg) {
        card.animate().translationX(0).setDuration(180)
                .withEndAction(() -> {
                    if (bg != null) bg.setVisibility(View.INVISIBLE);
                }).start();
    }

    /** Tło z ikoną i etykietą akcji odsłaniane podczas gestu. */
    private void updateSwipeBackground(float dx, int leftAction, int rightAction) {
        if (swipeBackground == null || swipePosition < 0
                || swipePosition >= shownThreads.size()) return;
        if (!SwipeLogic.shouldShowBackground(dx)) {
            swipeBackground.setVisibility(View.INVISIBLE);
            return;
        }
        ThreadItem t = shownThreads.get(swipePosition);
        int action = SwipeLogic.actionFor(dx, leftAction, rightAction);
        boolean archived = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.ARCHIVED);
        boolean muted = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.MUTED);
        boolean unread = !t.read || t.unreadCount > 0;
        swipeBackground.setBackground(Ui.rounded(this,
                swipeActionColor(action), 20));
        swipeBackground.setVisibility(View.VISIBLE);
        View leftBox = swipeBackground.findViewWithTag("swipe_left");
        View rightBox = swipeBackground.findViewWithTag("swipe_right");
        // Przesunięcie w prawo odsłania lewą stronę tła i odwrotnie.
        if (leftBox != null) {
            leftBox.setVisibility(dx > 0 ? View.VISIBLE : View.INVISIBLE);
            TextView label = (TextView) leftBox.findViewWithTag("swipe_label");
            if (label != null) {
                label.setText(SwipeLogic.labelFor(action, archived, muted, unread));
            }
        }
        if (rightBox != null) {
            rightBox.setVisibility(dx < 0 ? View.VISIBLE : View.INVISIBLE);
            TextView label = (TextView) rightBox.findViewWithTag("swipe_label");
            if (label != null) {
                label.setText(SwipeLogic.labelFor(action, archived, muted, unread));
            }
        }
        // Ikony obu stron budujemy od nowa tylko przy zmianie akcji.
        refreshSwipeIcons(swipeBackground, dx > 0 ? rightAction : leftAction);
    }

    private void refreshSwipeIcons(View bg, int action) {
        for (String side : new String[]{"swipe_left", "swipe_right"}) {
            View box = bg.findViewWithTag(side);
            if (box instanceof LinearLayout) {
                LinearLayout layout = (LinearLayout) box;
                // Bieżąca akcja ikony zapisana w opisie (tag strony musi zostać).
                View current = layout.getChildCount() > 0
                        ? layout.getChildAt(0) : null;
                CharSequence shown = current == null
                        ? null : current.getContentDescription();
                if (shown != null && shown.toString().equals("akcja:" + action)) {
                    continue;
                }
                // Pierwszy element to ikona, drugi etykieta.
                if (layout.getChildCount() > 0) layout.removeViewAt(0);
                View icon = Ui.icon(this, swipeIconKind(action), Color.WHITE, 24);
                icon.setContentDescription("akcja:" + action);
                icon.setLayoutParams(new LinearLayout.LayoutParams(
                        Util.dp(this, 24), Util.dp(this, 24)));
                layout.addView(icon, 0);
            }
        }
    }

    private int swipeIconKind(int action) {
        switch (action) {
            case SwipeLogic.ARCHIVE: return Ui.ICON_ARCHIVE;
            case SwipeLogic.MUTE: return Ui.ICON_MUTE;
            case SwipeLogic.DELETE: return Ui.ICON_TRASH;
            case SwipeLogic.READ: return Ui.ICON_READ;
            default: return Ui.ICON_OPEN;
        }
    }

    private int swipeActionColor(int action) {
        boolean dark = Util.isDark(this);
        switch (action) {
            case SwipeLogic.DELETE:
                return dark ? Color.rgb(147, 0, 10) : Color.rgb(186, 26, 26);
            case SwipeLogic.MUTE:
                return dark ? Color.rgb(70, 80, 90) : Color.rgb(90, 104, 116);
            case SwipeLogic.READ:
                return dark ? Color.rgb(27, 94, 32) : Color.rgb(46, 125, 50);
            case SwipeLogic.ARCHIVE:
            default:
                return Ui.accent(this);
        }
    }

    /** Wykonuje akcję gestu; archiwum/wyciszenie/przeczytane mają „Cofnij”. */
    private void performSwipeAction(ThreadItem t, int action) {
        switch (action) {
            case SwipeLogic.ARCHIVE: {
                boolean archived = ThreadStateLogic.has(
                        t.stateMask, ThreadStateLogic.ARCHIVED);
                t.stateMask = ThreadStates.setFlag(
                        this, t.address, ThreadStateLogic.ARCHIVED, !archived);
                loadThreads();
                Ui.showUndoBar(this, rootFrame,
                        archived ? "Przywrócono z archiwum" : "Zarchiwizowano rozmowę",
                        () -> {
                            ThreadStates.setFlag(this, t.address,
                                    ThreadStateLogic.ARCHIVED, archived);
                            loadThreads();
                        });
                break;
            }
            case SwipeLogic.MUTE: {
                boolean muted = ThreadStateLogic.has(
                        t.stateMask, ThreadStateLogic.MUTED);
                t.stateMask = ThreadStates.setFlag(
                        this, t.address, ThreadStateLogic.MUTED, !muted);
                loadThreads();
                Ui.showUndoBar(this, rootFrame,
                        muted ? "Włączono powiadomienia" : "Wyciszono rozmowę",
                        () -> {
                            ThreadStates.setFlag(this, t.address,
                                    ThreadStateLogic.MUTED, muted);
                            loadThreads();
                        });
                break;
            }
            case SwipeLogic.READ:
                swipeMarkRead(t);
                break;
            default:
                break;
        }
    }

    /** Oznacza przeczytane gestem; Cofnij przywraca dokładnie te wiadomości. */
    private void swipeMarkRead(ThreadItem t) {
        if (!Util.isDefaultSmsApp(this)) {
            Toast.makeText(this,
                    "Ta funkcja działa, gdy aplikacja jest domyślną aplikacją SMS.",
                    Toast.LENGTH_LONG).show();
            loadThreads();
            return;
        }
        new Thread(() -> {
            List<Long> smsIds = unreadIds(Telephony.Sms.CONTENT_URI, t.id);
            List<Long> mmsIds = unreadIds(Telephony.Mms.CONTENT_URI, t.id);
            Util.markThreadRead(this, t.id, t.address);
            runOnUiThread(() -> {
                loadThreads();
                Ui.showUndoBar(this, rootFrame, "Oznaczono jako przeczytane",
                        () -> new Thread(() -> {
                            setReadByIds(Telephony.Sms.CONTENT_URI, smsIds, false);
                            setReadByIds(Telephony.Mms.CONTENT_URI, mmsIds, false);
                            runOnUiThread(this::loadThreads);
                        }).start());
            });
        }).start();
    }

    private List<Long> unreadIds(Uri uri, long threadId) {
        List<Long> ids = new ArrayList<>();
        try {
            Cursor c = getContentResolver().query(uri, new String[]{"_id"},
                    Telephony.Sms.THREAD_ID + "=? AND read=0",
                    new String[]{String.valueOf(threadId)}, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) ids.add(c.getLong(0));
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return ids;
    }

    private void setReadByIds(Uri uri, List<Long> ids, boolean read) {
        for (Long id : ids) {
            try {
                android.content.ContentValues v = new android.content.ContentValues();
                v.put("read", read ? 1 : 0);
                getContentResolver().update(uri, v, "_id=?",
                        new String[]{String.valueOf(id)});
            } catch (Exception ignored) {}
        }
    }

    private class ThreadAdapter extends BaseAdapter {
        public int getCount() { return shownThreads.size(); }
        public Object getItem(int pos) { return shownThreads.get(pos); }
        public long getItemId(int pos) { return shownThreads.get(pos).id; }

        public View getView(int pos, View convertView, ViewGroup parent) {
            ThreadItem t = shownThreads.get(pos);
            boolean unread = !t.read || t.unreadCount > 0;
            boolean pinned = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.PINNED);
            boolean muted = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.MUTED);
            boolean blocked = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.BLOCKED);

            // Karta: powierzchnia tonalna z ostrymi rogami.
            LinearLayout card = new LinearLayout(MainActivity.this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(Util.dp(MainActivity.this, 12), Util.dp(MainActivity.this, 12),
                    Util.dp(MainActivity.this, 14), Util.dp(MainActivity.this, 12));
            boolean selected = twoPane && t.id == selectedThreadId;
            card.setBackground(Ui.ripple(MainActivity.this,
                    selected || pinned
                            ? Ui.primaryContainer(MainActivity.this)
                            : Ui.surface(MainActivity.this), 20));
            card.setElevation(Util.dp(MainActivity.this, 1));
            StringBuilder desc = new StringBuilder("Rozmowa: ").append(t.title);
            if (selected) desc.append(", wybrana");
            if (pinned) desc.append(", przypięta");
            if (muted) desc.append(", wyciszona");
            if (blocked) desc.append(", zablokowana");
            if (unread) desc.append(", ").append(Math.max(1, t.unreadCount))
                    .append(" nieprzeczytanych");
            desc.append(". Długie przytrzymanie otwiera menu rozmowy.");
            int swipeRight = swipeRightAction();
            int swipeLeft = swipeLeftAction();
            if (swipeRight != SwipeLogic.NONE) {
                desc.append(" Przesunięcie w prawo: ")
                        .append(SwipeLogic.ACTION_NAMES[swipeRight]).append(".");
            }
            if (swipeLeft != SwipeLogic.NONE) {
                desc.append(" Przesunięcie w lewo: ")
                        .append(SwipeLogic.ACTION_NAMES[swipeLeft]).append(".");
            }
            card.setContentDescription(desc.toString());
            card.setTag("swipe_card");
            card.setTranslationX(0);

            if (Prefs.avatars(MainActivity.this)) {
                card.addView(Ui.avatar(MainActivity.this, t.title, 50));
            }

            LinearLayout middle = new LinearLayout(MainActivity.this);
            middle.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            midLp.leftMargin = Util.dp(MainActivity.this, 12);
            midLp.rightMargin = Util.dp(MainActivity.this, 8);

            LinearLayout nameRow = new LinearLayout(MainActivity.this);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = new TextView(MainActivity.this);
            name.setText(t.title);
            name.setTextSize(16.5f);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setTextColor(Ui.text(MainActivity.this));
            name.setTypeface(unread ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            nameRow.addView(name, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (pinned) nameRow.addView(stateIcon(Ui.ICON_PIN, "Przypięta"));
            if (muted) nameRow.addView(stateIcon(Ui.ICON_MUTE, "Wyciszona"));
            if (blocked) nameRow.addView(stateIcon(Ui.ICON_BLOCK, "Zablokowana"));
            middle.addView(nameRow);

            TextView snippet = new TextView(MainActivity.this);
            String snip = t.snippet;
            if (Prefs.listPreviewHidden(MainActivity.this)) {
                snip = "Wiadomość ukryta";
            } else if (snip.isEmpty() && t.hasAttachment) {
                snip = "Załącznik MMS";
            }
            snippet.setText(snip);
            snippet.setTextSize(Prefs.messageTextSize(MainActivity.this) - 2f);
            snippet.setMaxLines(2);
            snippet.setEllipsize(TextUtils.TruncateAt.END);
            snippet.setTextColor(unread ? Ui.text(MainActivity.this) : Ui.muted(MainActivity.this));
            if (unread) snippet.setTypeface(Typeface.DEFAULT_BOLD);
            middle.addView(snippet);
            card.addView(middle, midLp);

            LinearLayout right = new LinearLayout(MainActivity.this);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setGravity(Gravity.END);

            TextView date = new TextView(MainActivity.this);
            date.setText(Util.formatDate(t.date));
            date.setTextSize(12);
            date.setTextColor(unread ? Ui.accentText(MainActivity.this) : Ui.muted(MainActivity.this));
            if (unread) date.setTypeface(Typeface.DEFAULT_BOLD);
            right.addView(date);

            if (unread) {
                TextView badge = new TextView(MainActivity.this);
                badge.setText(t.unreadCount > 0 ? String.valueOf(t.unreadCount) : "•");
                badge.setTextSize(11);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setTextColor(Ui.onAccent(MainActivity.this));
                badge.setGravity(Gravity.CENTER);
                badge.setBackground(Ui.rounded(MainActivity.this, Ui.accent(MainActivity.this), 10));
                badge.setMinWidth(Util.dp(MainActivity.this,
                        ScalingLogic.textElementDp(20, Ui.fontScale(MainActivity.this))));
                badge.setPadding(Util.dp(MainActivity.this, 6), Util.dp(MainActivity.this, 1),
                        Util.dp(MainActivity.this, 6), Util.dp(MainActivity.this, 1));
                LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                badgeLp.topMargin = Util.dp(MainActivity.this, 5);
                badgeLp.gravity = Gravity.END;
                right.addView(badge, badgeLp);
            }
            card.addView(right);

            // Tło gestu (ikona + etykieta po obu stronach) pod kartą.
            FrameLayout wrapper = new FrameLayout(MainActivity.this);
            wrapper.setPadding(Util.dp(MainActivity.this, 10), Util.dp(MainActivity.this, 4),
                    Util.dp(MainActivity.this, 10), Util.dp(MainActivity.this, 4));
            FrameLayout bg = new FrameLayout(MainActivity.this);
            bg.setTag("swipe_bg");
            bg.setVisibility(View.INVISIBLE);
            bg.addView(swipeSideBox("swipe_left", Gravity.START),
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));
            bg.addView(swipeSideBox("swipe_right", Gravity.END),
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
            wrapper.addView(bg, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            wrapper.addView(card, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            Ui.applyFont(MainActivity.this, wrapper);
            return wrapper;
        }

        /** Strona tła gestu: ikona nad etykietą, wyśrodkowane w pionie. */
        private LinearLayout swipeSideBox(String tag, int gravity) {
            LinearLayout box = new LinearLayout(MainActivity.this);
            box.setTag(tag);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            box.setPadding(Util.dp(MainActivity.this, 18), Util.dp(MainActivity.this, 6),
                    Util.dp(MainActivity.this, 18), Util.dp(MainActivity.this, 6));
            box.setVisibility(View.INVISIBLE);
            View icon = Ui.icon(MainActivity.this, Ui.ICON_ARCHIVE, Color.WHITE, 24);
            icon.setLayoutParams(new LinearLayout.LayoutParams(
                    Util.dp(MainActivity.this, 24), Util.dp(MainActivity.this, 24)));
            box.addView(icon);
            TextView label = new TextView(MainActivity.this);
            label.setTag("swipe_label");
            label.setTextSize(12.5f);
            label.setTypeface(Typeface.DEFAULT_BOLD);
            label.setTextColor(Color.WHITE);
            label.setGravity(Gravity.CENTER);
            box.addView(label);
            return box;
        }

        private View stateIcon(int kind, String description) {
            View icon = Ui.icon(MainActivity.this, kind,
                    Ui.accentText(MainActivity.this), 18);
            icon.setContentDescription(description);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Util.dp(MainActivity.this, 18), Util.dp(MainActivity.this, 18));
            lp.leftMargin = Util.dp(MainActivity.this, 6);
            icon.setLayoutParams(lp);
            return icon;
        }
    }

    /** Wyniki wyszukiwarki globalnej: nazwa, data, fragment z podświetleniem. */
    private class SearchAdapter extends BaseAdapter {
        public int getCount() { return searchResults.size(); }
        public Object getItem(int pos) { return searchResults.get(pos); }
        public long getItemId(int pos) {
            GlobalSearch.Result r = searchResults.get(pos);
            return r.isMms ? -r.msgId : r.msgId;
        }

        public View getView(int pos, View convertView, ViewGroup parent) {
            GlobalSearch.Result r = searchResults.get(pos);
            LinearLayout card = new LinearLayout(MainActivity.this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(Util.dp(MainActivity.this, 12), Util.dp(MainActivity.this, 12),
                    Util.dp(MainActivity.this, 14), Util.dp(MainActivity.this, 12));
            card.setBackground(Ui.ripple(MainActivity.this,
                    Ui.surface(MainActivity.this), 20));
            card.setElevation(Util.dp(MainActivity.this, 1));
            card.setContentDescription("Wynik wyszukiwania: " + r.title
                    + ", " + Util.formatDate(r.date) + ". " + r.snippet
                    + ". Dotknij, aby otworzyć rozmowę przy tej wiadomości.");
            if (Prefs.avatars(MainActivity.this)) {
                card.addView(Ui.avatar(MainActivity.this, r.title, 50));
            }
            LinearLayout middle = new LinearLayout(MainActivity.this);
            middle.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            midLp.leftMargin = Util.dp(MainActivity.this, 12);
            midLp.rightMargin = Util.dp(MainActivity.this, 8);

            LinearLayout nameRow = new LinearLayout(MainActivity.this);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = new TextView(MainActivity.this);
            name.setText(r.title);
            name.setTextSize(16.5f);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setTextColor(Ui.text(MainActivity.this));
            nameRow.addView(name, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView date = new TextView(MainActivity.this);
            date.setText(Util.formatDate(r.date));
            date.setTextSize(12);
            date.setTextColor(Ui.muted(MainActivity.this));
            nameRow.addView(date);
            middle.addView(nameRow);

            TextView snippet = new TextView(MainActivity.this);
            String prefix = r.msgId <= 0 ? "Rozmowa · "
                    : (r.outgoing ? "Ty: " : "") + (r.isMms ? "MMS · " : "");
            String shown = prefix + r.snippet;
            SpannableString span = new SpannableString(shown);
            if (r.hlStart >= 0 && r.hlEnd > r.hlStart) {
                int start = Math.min(prefix.length() + r.hlStart, shown.length());
                int end = Math.min(prefix.length() + r.hlEnd, shown.length());
                if (end > start) {
                    span.setSpan(new BackgroundColorSpan(Color.rgb(255, 235, 150)),
                            start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    span.setSpan(new ForegroundColorSpan(Color.rgb(27, 42, 36)),
                            start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            snippet.setText(span);
            snippet.setTextSize(Prefs.messageTextSize(MainActivity.this) - 2f);
            snippet.setMaxLines(2);
            snippet.setEllipsize(TextUtils.TruncateAt.END);
            snippet.setTextColor(Ui.muted(MainActivity.this));
            middle.addView(snippet);
            card.addView(middle, midLp);

            LinearLayout wrapper = new LinearLayout(MainActivity.this);
            wrapper.setOrientation(LinearLayout.VERTICAL);
            wrapper.setPadding(Util.dp(MainActivity.this, 10), Util.dp(MainActivity.this, 4),
                    Util.dp(MainActivity.this, 10), Util.dp(MainActivity.this, 4));
            wrapper.addView(card, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            Ui.applyFont(MainActivity.this, wrapper);
            return wrapper;
        }
    }
}
