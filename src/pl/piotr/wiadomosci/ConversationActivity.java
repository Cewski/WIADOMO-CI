package pl.piotr.wiadomosci;

import android.app.Activity;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.database.Cursor;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.method.LinkMovementMethod;
import android.provider.Telephony;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import android.widget.TextView;
import android.widget.Toast;
import android.content.pm.PackageManager;
import java.io.File;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import android.view.inputmethod.InputMethodManager;
import android.widget.HorizontalScrollView;
import android.widget.FrameLayout;
import android.util.LruCache;

public class ConversationActivity extends Activity {

    static class Msg {
        long id;
        long date;
        boolean outgoing;
        /** Tylko prawdziwa skrzynka odbiorcza (nie draft/failed). */
        boolean incoming;
        String text = "";
        List<Uri> images = new ArrayList<>();
        List<String> imageMimes = new ArrayList<>();
        List<Uri> audios = new ArrayList<>();
        List<Uri> videos = new ArrayList<>();
        List<FilePart> files = new ArrayList<>();
        boolean isMms;
        boolean read = true;
    }

    /** Załącznik generyczny MMS (PDF/ZIP/vCard/CSV/TXT). */
    static class FilePart {
        final Uri uri;
        final String mime;
        final String name;
        FilePart(Uri uri, String mime, String name) {
            this.uri = uri;
            this.mime = mime == null ? "" : mime;
            this.name = name == null ? "" : name;
        }
    }

    // Moduły wydzielone z tej klasy (refaktoryzacja bez zmiany
    // zachowania): każdy trzyma własny stan, a ekran rozmowy jest
    // dla nich hostem (dostęp pakietowy do wspólnych pól i metod).
    final ConversationAttachments attachments =
            new ConversationAttachments(this);
    final ConversationMenus menus = new ConversationMenus(this);
    final ConversationBubbles bubbles = new ConversationBubbles(this);
    final ConversationMedia media = new ConversationMedia(this);
    final ConversationSearch search = new ConversationSearch(this);

    long threadId;
    String address = "";
    // Historia rozmowy: RecyclerView (v0.24.0, wcześniej
    // ScrollView + LinearLayout z wszystkimi dymkami naraz).
    // Wiersze (przyciski paginacji, separatory dni, separator
    // „Nowe wiadomości”, dymki) buduje adapter na żądanie;
    // okno paginacji i logika przewijania bez zmian.
    RecyclerView scroll;
    LinearLayoutManager layoutManager;
    ConversationAdapter messagesAdapter;
    final List<Row> rows = new ArrayList<>();
    // Pozycja wiersza separatora „Nowe wiadomości” albo -1.
    int separatorItemPos = -1;
    // Pozycje wierszy wiadomości z okna [windowStart, windowEnd).
    final List<Integer> msgItemPositions = new ArrayList<>();
    // render() ma nie ruszać przewijania (expandOlder/expandNewer
    // same odtwarzają kotwicę widoku po dołożeniu partii).
    private boolean suppressRenderScroll = false;

    static class Row {
        static final int EMPTY = 0;
        static final int PAGE_OLDER = 1;
        static final int DAY = 2;
        static final int SEPARATOR = 3;
        static final int MSG = 4;
        static final int PAGE_NEWER = 5;

        final int type;
        final int msgIndex;
        final String day;
        final int count;
        final long stableId;

        Row(int type, int msgIndex, String day, int count, long stableId) {
            this.type = type;
            this.msgIndex = msgIndex;
            this.day = day;
            this.count = count;
            this.stableId = stableId;
        }
    }
    EditText input;
    TextView titleView;
    TextView subView;
    private android.widget.FrameLayout avatarBox;
    private TextView counterView;
    // Pasek ręcznego oznaczania przeczytanych (v0.17.0).
    private LinearLayout markReadBar;
    private TextView markReadLabel;
    int unreadIncomingCount = 0;
    private boolean initialized = false;
    // Czy ekran rozmowy jest na pierwszym planie (rejestr widocznej
    // rozmowy w Util + oznaczanie przeczytanych tylko przy widoku).
    private boolean resumed = false;
    private Bundle savedState;
    // Karty rozmów jak w przeglądarce
    private final List<Tabs.Tab> tabs = new ArrayList<>();
    private int activeTab = 0;
    private boolean tabsEnabled = true;
    private LinearLayout tabsBar;
    HorizontalScrollView tabsScroll;
    private final Map<String, Integer> unreadByTab = new HashMap<>();
    static final int REQ_PICK_IMAGE = 601;
    static final int REQ_RECORD_AUDIO = 602;
    static final int REQ_PICK_VIDEO = 603;
    static final int REQ_RECORD_VIDEO = 604;
    static final int REQ_EXPORT_TXT = 605;
    static final int REQ_EXPORT_PDF = 606;
    static final int REQ_PICK_FILE = 608;
    static final int REQ_CAMERA_PHOTO = 609;
    static final int REQ_DICTATE = 610;
    // Wygląd tej rozmowy (kolor + tło), szablony i eksport (v0.13.0).
    LinearLayout headerView;
    TextView backView;
    TextView searchIconView;
    TextView menuIconView;
    TextView sendButton;
    ChatBackground.BackgroundView chatBgView;
    // Przewijanie: rozmowa otwiera się na najnowszej wiadomości i trzyma
    // dół tylko, dopóki użytkownik sam nie przewinie w górę.
    boolean stickToBottom = true;
    private long renderedThreadId = Long.MIN_VALUE;
    // Anty-szarpanie: co najwyżej jeden zaplanowany skok na dół naraz,
    // a identyczne odświeżenia (obserwator bazy) nie budują listy od nowa.
    private boolean jumpScheduled = false;
    String lastRenderSignature = "";
    // Koalescencja ładowań (v0.30.0): w długiej rozmowie pełne
    // przeładowanie jest drogie, a obserwator bazy + statusy +
    // onResume potrafiły odpalić kilka równolegle (starsze mogło
    // skończyć po nowszym i nadpisać widok). Teraz jedno ładowanie
    // naraz; kolejne zgłoszenia w trakcie = jedno ponowienie po nim.
    private boolean loadInFlight = false;
    private boolean loadPending = false;
    private final Handler loadHandler = new Handler(Looper.getMainLooper());
    private final Runnable loadRunnable = this::loadMessages;
    TextView scrollDownButton;
    FrameLayout scrollFrame;
    static final LruCache<String, Bitmap> THUMB_CACHE =
            new LruCache<String, Bitmap>(8 * 1024 * 1024) {
                @Override protected int sizeOf(String key, Bitmap bmp) {
                    return bmp.getByteCount();
                }
            };
    private ContentObserver messageObserver;
    // Separator „Nowe wiadomości”: przechwycony przy wejściu w rozmowę,
    // zanim wiadomości zostaną oznaczone jako przeczytane. Klucz: threadId,
    // wartość: {klucz wiadomości (SMS id / MMS -id), liczba nowych}.
    private final Map<Long, long[]> newSeparatorByThread = new HashMap<>();
    private long captureSeparatorForThread = Long.MIN_VALUE;
    TextView newMessagesButton;
    List<Msg> currentMsgs = new ArrayList<>();
    // Paginacja długich rozmów: renderujemy tylko okno [windowStart, windowEnd)
    // z pełnej listy currentMsgs (wyszukiwarka widzi całą historię).
    int windowStart = 0;
    int windowEnd = 0;
    private boolean windowInitialized = false;
    int[] windowBeforeSearch = null;
    private boolean userScrolled = false;
    private long lastExpandAt = 0;
    // Skok do wiadomości z wyszukiwarki globalnej (podświetlenie bez paska szukania).
    private long pendingFocusMsgId = -1;
    private boolean pendingFocusIsMms = false;
    private String pendingFocusQuery = "";
    boolean focusHighlight = false;
    // Wysyłka z opóźnieniem: pasek „Wysyłanie… Cofnij”.
    private LinearLayout sendBar;
    private TextView sendBarLabel;
    private final Handler sendHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingSendRunnable;
    private String pendingSendBody = "";
    private Uri pendingSendImage;
    private Uri pendingSendVideo;
    private Uri pendingSendFile;
    private VideoTranscoder.Info pendingSendVideoInfo;
    private String pendingSendAddress = "";
    private String pendingSendTitle = "";
    private File pendingSendVoiceFile;
    private int pendingSendQuality = MmsQuality.DEFAULT;
    private long pendingSendDeadline = 0;
    private final Runnable sendTick = new Runnable() {
        @Override public void run() {
            if (pendingSendRunnable == null) return;
            long left = pendingSendDeadline - System.currentTimeMillis();
            if (sendBarLabel != null) {
                sendBarLabel.setText("Wysyłanie za "
                        + Math.max(1, (left + 999) / 1000) + " s…");
            }
            if (left > 0) sendHandler.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        savedState = savedInstanceState;
        if (AppLock.gate(this, this::init)) return;
        init();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (input != null) out.putString("draft", input.getText().toString());
        if (attachments.pendingImage != null)
            out.putString("pending_image", attachments.pendingImage.toString());
        if (attachments.pendingVideo != null)
            out.putString("pending_video", attachments.pendingVideo.toString());
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (initialized) {
            // Rozmowa na ekranie: odbiorniki nie pokażą banera nad nią,
            // a zaległe powiadomienie tej rozmowy znika od razu.
            Util.setVisibleConversation(threadId, address);
            Util.cancelNotification(this, threadId, address);
        }
        // Odśwież statusy doręczenia po powrocie na ekran.
        if (initialized) {
            menus.buildTemplatesBar();
            menus.applyConversationAppearance(false);
            loadMessages();
            refreshUnreadBadges();
            focusComposer();
            UnreadBadge.refreshAsync(this);
            // Nowa wiadomość (np. pobrany MMS) odświeża otwartą rozmowę.
            if (messageObserver == null) {
                messageObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
                    @Override public void onChange(boolean selfChange) {
                        // Seria zmian w bazie (zapis, oznaczenie przeczytane,
                        // status) = jedno odświeżenie, nie kilka pod rząd.
                        if (!initialized) return;
                        loadHandler.removeCallbacks(loadRunnable);
                        loadHandler.postDelayed(loadRunnable, 350);
                    }
                };
                try {
                    getContentResolver().registerContentObserver(
                            Telephony.Mms.CONTENT_URI, true, messageObserver);
                    getContentResolver().registerContentObserver(
                            Telephony.Sms.CONTENT_URI, true, messageObserver);
                } catch (Exception ignored) {}
            }
        }
    }

    @Override
    protected void onDestroy() {
        Util.clearVisibleConversation(threadId, address);
        if (messageObserver != null) {
            try { getContentResolver().unregisterContentObserver(messageObserver); }
            catch (Exception ignored) {}
            messageObserver = null;
        }
        loadHandler.removeCallbacks(loadRunnable);
        flushPendingSend();
        media.stopPlayback();
        media.stopVideoPlayback();
        if (media.voiceRecording) media.cancelRecording();
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        Util.clearVisibleConversation(threadId, address);
        saveCurrentDraft();
        media.stopPlayback();
        media.stopVideoPlayback();
        if (media.voiceRecording) media.cancelRecording();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        captureFocusExtras(intent);
        if (!initialized) return;
        Tabs.Tab incoming = tabFromIntent(intent);
        if (incoming == null) return;
        if (!tabsEnabled) {
            tabs.clear();
            tabs.add(incoming);
            activateTab(0, true);
            return;
        }
        int idx = findTab(incoming);
        if (idx < 0) {
            tabs.add(incoming);
            idx = tabs.size() - 1;
        } else {
            // Uzupełnij dane istniejącej karty (np. thread_id po wysyłce).
            Tabs.Tab existing = tabs.get(idx);
            if (existing.threadId <= 0 && incoming.threadId > 0) {
                existing.threadId = incoming.threadId;
            }
            if (existing.address.isEmpty()) existing.address = incoming.address;
            if (!incoming.title.isEmpty()
                    && !incoming.title.equals(incoming.address)) {
                existing.title = incoming.title;
            }
        }
        activateTab(idx, true);
        if (menus.openExportPending) {
            menus.openExportPending = false;
            menus.showExportMenu();
        }
    }

    /** Wiadomość do pokazania z wyszukiwarki globalnej (jeśli podana). */
    private void captureFocusExtras(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra("open_export", false)) {
            menus.openExportPending = true;
        }
        long msgId = intent.getLongExtra("focus_msg_id", -1);
        if (msgId > 0) {
            pendingFocusMsgId = msgId;
            pendingFocusIsMms = intent.getBooleanExtra("focus_is_mms", false);
            String q = intent.getStringExtra("focus_query");
            pendingFocusQuery = q == null ? "" : q;
        }
    }

    private Tabs.Tab tabFromIntent(Intent intent) {
        if (intent == null) return null;
        long tid = intent.getLongExtra("thread_id", -1);
        String addr = intent.getStringExtra("address");
        if (addr == null) addr = "";
        addr = addr.split(",")[0].trim();
        String title = intent.getStringExtra("title");
        if (title == null || title.isEmpty()) title = Util.contactName(this, addr);
        if (tid <= 0 && addr.isEmpty()) return null;
        return new Tabs.Tab(tid, addr, title);
    }

    private int findTab(Tabs.Tab needle) {
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).sameAs(needle)) return i;
        }
        return -1;
    }

    private Tabs.Tab currentTab() {
        if (tabs.isEmpty() || activeTab < 0 || activeTab >= tabs.size()) return null;
        return tabs.get(activeTab);
    }

    private void saveCurrentDraft() {
        if (!initialized || input == null) return;
        Tabs.Tab t = currentTab();
        if (t != null) Tabs.saveDraft(this, t, input.getText().toString());
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        AppLock.onActivityResult(requestCode, resultCode);
        ThreadAppearanceUi.onActivityResult(this, requestCode, resultCode, data);
        if (requestCode == REQ_PICK_IMAGE && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            attachments.attachImage(data.getData());
        }
        if (requestCode == REQ_PICK_VIDEO && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            attachments.attachVideo(data.getData());
        }
        if (requestCode == REQ_PICK_FILE && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            attachments.pendingFile = data.getData();
            attachments.pendingImage = null;
            attachments.pendingVideo = null;
            attachments.pendingVideoInfo = null;
            attachments.pendingQuality = Prefs.mmsQuality(this);
            attachments.showAttachPreview();
        }
        if ((requestCode == REQ_EXPORT_TXT || requestCode == REQ_EXPORT_PDF)
                && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            menus.exportConversationTo(data.getData(),
                    requestCode == REQ_EXPORT_PDF);
        }
        if (requestCode == REQ_CAMERA_PHOTO) {
            if (resultCode == RESULT_OK && attachments.cameraPhotoFile != null
                    && attachments.cameraPhotoFile.exists() && attachments.cameraPhotoFile.length() > 0) {
                attachments.attachImage(Uri.fromFile(attachments.cameraPhotoFile));
            } else {
                if (attachments.cameraPhotoFile != null) attachments.cameraPhotoFile.delete();
                attachments.cameraPhotoFile = null;
                if (resultCode == RESULT_OK) {
                    Toast.makeText(this, "Aparat nie zapisał zdjęcia.",
                            Toast.LENGTH_LONG).show();
                }
            }
        }
        if (requestCode == REQ_DICTATE && resultCode == RESULT_OK
                && data != null) {
            java.util.ArrayList<String> heard = data.getStringArrayListExtra(
                    android.speech.RecognizerIntent.EXTRA_RESULTS);
            if (heard != null && !heard.isEmpty() && input != null) {
                String cur = input.getText().toString();
                String add = heard.get(0);
                input.setText(cur.isEmpty() ? add : cur + " " + add);
                input.setSelection(input.getText().length());
                input.requestFocus();
            }
        }
        if (requestCode == REQ_RECORD_VIDEO) {
            if (resultCode == RESULT_OK && attachments.cameraVideoFile != null
                    && attachments.cameraVideoFile.exists() && attachments.cameraVideoFile.length() > 0) {
                attachments.attachVideo(Uri.fromFile(attachments.cameraVideoFile));
            } else {
                if (attachments.cameraVideoFile != null) attachments.cameraVideoFile.delete();
                attachments.cameraVideoFile = null;
                if (resultCode == RESULT_OK) {
                    Toast.makeText(this,
                            "Aparat nie zapisał nagrania wideo.",
                            Toast.LENGTH_LONG).show();
                }
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_RECORD_AUDIO) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                media.startRecording();
            } else {
                Toast.makeText(this,
                        "Bez dostępu do mikrofonu nie da się nagrać wiadomości "
                                + "głosowej. Reszta aplikacji działa normalnie.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    /** Menu załącznika MMS: zdjęcie, wideo z galerii albo nagranie kamerą. */

    /** Wyszarzony przycisk wysyłania przy pustym polu bez załącznika. */
    void updateSendButtonState() {
        if (sendButton == null || input == null) return;
        boolean hasContent = !input.getText().toString().trim().isEmpty()
                || attachments.pendingImage != null || attachments.pendingVideo != null
                || attachments.pendingFile != null;
        sendButton.setAlpha(hasContent ? 1f : 0.45f);
        sendButton.setEnabled(hasContent);
        input.setHint(attachments.pendingImage != null || attachments.pendingVideo != null
                || attachments.pendingFile != null
                ? R.string.hint_message_mms : R.string.hint_message_sms);
    }

    /** Fokus i klawiatura przy otwarciu rozmowy (jak Google Messages). */
    void focusComposer() {
        if (input == null) return;
        input.requestFocus();
        input.post(() -> {
            try {
                InputMethodManager imm = (InputMethodManager)
                        getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(input,
                            InputMethodManager.SHOW_IMPLICIT);
                }
            } catch (Exception ignored) {}
        });
    }

    private void init() {
        initialized = true;
        tabsEnabled = Prefs.getBool(this, Prefs.TABS, true);
        captureFocusExtras(getIntent());
        Tabs.Tab incoming = tabFromIntent(getIntent());
        tabs.clear();
        if (tabsEnabled) {
            tabs.addAll(Tabs.load(this));
        }
        if (incoming != null) {
            int idx = findTab(incoming);
            if (idx < 0) {
                tabs.add(incoming);
                activeTab = tabs.size() - 1;
            } else {
                Tabs.Tab existing = tabs.get(idx);
                if (existing.threadId <= 0 && incoming.threadId > 0) {
                    existing.threadId = incoming.threadId;
                }
                if (existing.address.isEmpty()) existing.address = incoming.address;
                activeTab = idx;
            }
        } else if (!tabs.isEmpty()) {
            activeTab = Tabs.loadActive(this, tabs.size());
        }
        if (tabs.isEmpty()) {
            tabs.add(new Tabs.Tab(-1, "", "Rozmowa"));
            activeTab = 0;
        }
        Tabs.Tab active = tabs.get(activeTab);
        threadId = active.threadId;
        address = active.address;
        String title = active.title;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.chatBg(this));

        // Pasek rozmówcy w spokojnej zieleni: strzałka wstecz, awatar, nazwa i numer.
        LinearLayout header = new LinearLayout(this);
        headerView = header;
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.topBar(this));
        header.setPadding(Util.dp(this, 4), Util.dp(this, 6),
                Util.dp(this, 10), Util.dp(this, 6));

        TextView back = new TextView(this);
        backView = back;
        back.setText("←");
        back.setTextSize(22);
        back.setTextColor(Ui.onTopBar(this));
        back.setMinWidth(Util.dp(this, 48));
        back.setMinHeight(Util.dp(this, 48));
        back.setGravity(Gravity.CENTER);
        back.setGravity(Gravity.CENTER);
        back.setPadding(Util.dp(this, 8), Util.dp(this, 2), Util.dp(this, 8), Util.dp(this, 2));
        back.setContentDescription("Wróć do listy rozmów");
        back.setOnClickListener(v -> finish());
        header.addView(back);

        avatarBox = new android.widget.FrameLayout(this);
        avatarBox.addView(Avatars.view(this, title, address, 36));
        header.addView(avatarBox);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titlesLp.leftMargin = Util.dp(this, 8);

        titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextSize(17);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setTextColor(Ui.onTopBar(this));
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(titleView);

        subView = new TextView(this);
        subView.setTextSize(12.5f);
        subView.setTextColor(Ui.onTopBar(this));
        if (!address.isEmpty() && !address.equals(title)) subView.setText(address);
        titles.addView(subView);
        header.addView(titles, titlesLp);
        TextView searchIcon = new TextView(this);
        searchIconView = searchIcon;
        searchIcon.setText("⌕");
        searchIcon.setTextColor(Ui.onTopBar(this));
        searchIcon.setTextSize(19);
        searchIcon.setGravity(Gravity.CENTER);
        searchIcon.setMinWidth(Util.dp(this, 48));
        searchIcon.setMinHeight(Util.dp(this, 48));
        searchIcon.setContentDescription("Szukaj w rozmowie");
        searchIcon.setOnClickListener(v -> search.openSearch());
        header.addView(searchIcon);
        TextView menuIcon = new TextView(this);
        menuIconView = menuIcon;
        menuIcon.setText("⋮");
        menuIcon.setTextColor(Ui.onTopBar(this));
        menuIcon.setTextSize(22);
        menuIcon.setGravity(Gravity.CENTER);
        menuIcon.setMinWidth(Util.dp(this, 48));
        menuIcon.setMinHeight(Util.dp(this, 48));
        menuIcon.setContentDescription("Menu rozmowy: zaplanuj wiadomość, "
                + "przypomnienie, kolor i tło rozmowy, eksport, szukaj");
        menuIcon.setOnClickListener(v -> menus.showConversationMenu());
        header.addView(menuIcon);
        root.addView(header);

        // Pasek wyszukiwania w rozmowie (ukryty do dotknięcia lupy).
        search.searchBar = new LinearLayout(this);
        search.searchBar.setOrientation(LinearLayout.HORIZONTAL);
        search.searchBar.setGravity(Gravity.CENTER_VERTICAL);
        search.searchBar.setBackgroundColor(Ui.surfaceVariant(this));
        search.searchBar.setPadding(Util.dp(this, 8), Util.dp(this, 4),
                Util.dp(this, 4), Util.dp(this, 4));
        search.searchBar.setVisibility(View.GONE);
        search.searchInput = new EditText(this);
        search.searchInput.setHint("Szukaj w rozmowie…");
        search.searchInput.setSingleLine(true);
        search.searchInput.setTextSize(16);
        search.searchInput.setTextColor(Ui.text(this));
        search.searchInput.setHintTextColor(Ui.muted(this));
        search.searchInput.setBackground(Ui.rounded(this, Ui.surface(this), 28));
        search.searchInput.setPadding(Util.dp(this, 12), Util.dp(this, 8),
                Util.dp(this, 12), Util.dp(this, 8));
        search.searchInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.searchInput.setOnEditorActionListener((v, actionId, event) -> {
            search.moveHit(1);
            return true;
        });
        search.searchInput.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                search.searchHandler.removeCallbacks(search.searchRunnable);
                search.searchHandler.postDelayed(search.searchRunnable, 200);
            }
        });
        search.searchBar.addView(search.searchInput, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        search.searchCounter = new TextView(this);
        search.searchCounter.setTextSize(13);
        search.searchCounter.setTextColor(Ui.muted(this));
        search.searchCounter.setGravity(Gravity.CENTER);
        search.searchCounter.setPadding(Util.dp(this, 6), 0, Util.dp(this, 2), 0);
        search.searchBar.addView(search.searchCounter);
        search.searchPrev = search.searchBarButton("↑", "Poprzedni wynik", v -> search.moveHit(-1));
        search.searchBar.addView(search.searchPrev);
        search.searchNext = search.searchBarButton("↓", "Następny wynik", v -> search.moveHit(1));
        search.searchBar.addView(search.searchNext);
        search.searchBar.addView(search.searchBarButton("✕", "Zamknij wyszukiwarkę",
                v -> search.closeSearch(true)));
        root.addView(search.searchBar);

        // Pasek kart rozmów jak w przeglądarce (przewijany poziomo).
        tabsBar = new LinearLayout(this);
        tabsBar.setOrientation(LinearLayout.HORIZONTAL);
        tabsBar.setGravity(Gravity.CENTER_VERTICAL);
        tabsBar.setPadding(Util.dp(this, 6), Util.dp(this, 4),
                Util.dp(this, 6), Util.dp(this, 4));
        tabsScroll = new HorizontalScrollView(this);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        tabsScroll.setBackgroundColor(Ui.topBar(this));
        tabsScroll.addView(tabsBar);
        tabsScroll.setVisibility(tabsEnabled ? View.VISIBLE : View.GONE);
        root.addView(tabsScroll);

        scroll = new RecyclerView(this);
        layoutManager = new LinearLayoutManager(this);
        scroll.setLayoutManager(layoutManager);
        // Bez animatora elementów: odświeżenia i skoki natychmiastowe,
        // jak w dawnym ScrollView (bez animowanego szarpania).
        scroll.setItemAnimator(null);
        // Dłuższa rozmowa: większy cache widoków dymków = mniej
        // przebudów przy szybkim przewijaniu w obie strony.
        scroll.setItemViewCacheSize(24);
        scroll.getRecycledViewPool().setMaxRecycledViews(Row.MSG, 24);
        messagesAdapter = new ConversationAdapter();
        scroll.setAdapter(messagesAdapter);
        int sidePad = contentSidePadding();
        scroll.setPadding(sidePad, Util.dp(this, 6), sidePad, Util.dp(this, 6));
        scroll.setClipToPadding(false);
        // Płynne przewijanie ręczne, bez wymuszania: trzymamy dół tylko,
        // gdy użytkownik jest dokładnie na dole.
        scroll.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView rv, int dx, int dy) {
                stickToBottom = isExactlyAtBottom();
                updateScrollDownButton();
                updateNewMessagesButton();
                maybeExpandWindow();
            }
        });
        scroll.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) {
                userScrolled = true;
            }
            return false; // nie blokujemy przewijania
        });
        scrollFrame = new FrameLayout(this);
        // Tło rozmowy (wzór albo własne zdjęcie) pod wiadomościami.
        chatBgView = new ChatBackground.BackgroundView(this);
        scrollFrame.addView(chatBgView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        scroll.setBackgroundColor(Color.TRANSPARENT);
        scrollFrame.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        scrollDownButton = new TextView(this);
        scrollDownButton.setText("↓");
        scrollDownButton.setTextSize(20);
        scrollDownButton.setTextColor(Color.WHITE);
        scrollDownButton.setGravity(Gravity.CENTER);
        scrollDownButton.setBackground(Ui.ripple(this, Ui.primaryContainer(this), 24));
        scrollDownButton.setTextColor(Ui.onPrimaryContainer(this));
        scrollDownButton.setContentDescription("Przewiń do najnowszej wiadomości");
        scrollDownButton.setVisibility(View.GONE);
        scrollDownButton.setOnClickListener(v -> {
            stickToBottom = true;
            jumpToBottom();
        });
        FrameLayout.LayoutParams btnLp = new FrameLayout.LayoutParams(
                Util.dp(this, 48), Util.dp(this, 48));
        btnLp.gravity = Gravity.BOTTOM | Gravity.END;
        btnLp.setMargins(0, 0, Util.dp(this, 14), Util.dp(this, 14));
        scrollFrame.addView(scrollDownButton, btnLp);
        newMessagesButton = new TextView(this);
        newMessagesButton.setText("Nowe ↑");
        newMessagesButton.setTextSize(14);
        newMessagesButton.setTypeface(Typeface.DEFAULT_BOLD);
        newMessagesButton.setTextColor(Color.WHITE);
        newMessagesButton.setGravity(Gravity.CENTER);
        newMessagesButton.setMinHeight(Util.dp(this, 48));
        newMessagesButton.setPadding(Util.dp(this, 14), Util.dp(this, 8),
                Util.dp(this, 14), Util.dp(this, 8));
        newMessagesButton.setBackground(Ui.ripple(this, Ui.primaryContainer(this), 24));
        newMessagesButton.setTextColor(Ui.onPrimaryContainer(this));
        newMessagesButton.setContentDescription(
                "Przewiń do separatora nowych wiadomości");
        newMessagesButton.setVisibility(View.GONE);
        newMessagesButton.setOnClickListener(v -> scrollToSeparator());
        FrameLayout.LayoutParams newLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Util.dp(this, 48));
        newLp.gravity = Gravity.BOTTOM | Gravity.START;
        newLp.setMargins(Util.dp(this, 14), 0, 0, Util.dp(this, 14));
        scrollFrame.addView(newMessagesButton, newLp);
        root.addView(scrollFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        attachments.attachPreviewBox = new LinearLayout(this);
        attachments.attachPreviewBox.setOrientation(LinearLayout.HORIZONTAL);
        attachments.attachPreviewBox.setGravity(Gravity.CENTER_VERTICAL);
        attachments.attachPreviewBox.setPadding(Util.dp(this, 10), Util.dp(this, 4),
                Util.dp(this, 10), Util.dp(this, 2));
        attachments.attachPreviewBox.setVisibility(View.GONE);
        root.addView(attachments.attachPreviewBox);

        media.voiceBox = new LinearLayout(this);
        media.voiceBox.setOrientation(LinearLayout.HORIZONTAL);
        media.voiceBox.setGravity(Gravity.CENTER_VERTICAL);
        media.voiceBox.setPadding(Util.dp(this, 10), Util.dp(this, 4),
                Util.dp(this, 10), Util.dp(this, 2));
        media.voiceBox.setVisibility(View.GONE);
        root.addView(media.voiceBox);

        // Pasek „Wysyłanie za N s… Cofnij” (wysyłka z opóźnieniem).
        sendBar = new LinearLayout(this);
        sendBar.setOrientation(LinearLayout.HORIZONTAL);
        sendBar.setGravity(Gravity.CENTER_VERTICAL);
        sendBar.setBackground(Ui.rounded(this, Ui.primaryContainer(this), 20));
        sendBar.setPadding(Util.dp(this, 12), Util.dp(this, 2),
                Util.dp(this, 6), Util.dp(this, 2));
        sendBar.setVisibility(View.GONE);
        sendBarLabel = new TextView(this);
        sendBarLabel.setText("Wysyłanie…");
        sendBarLabel.setTextSize(14.5f);
        sendBarLabel.setTextColor(Ui.onPrimaryContainer(this));
        sendBar.addView(sendBarLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView undoSend = new TextView(this);
        undoSend.setText("Cofnij");
        undoSend.setTextSize(15);
        undoSend.setTypeface(Typeface.DEFAULT_BOLD);
        undoSend.setTextColor(Ui.onPrimaryContainer(this));
        undoSend.setGravity(Gravity.CENTER);
        undoSend.setMinWidth(Util.dp(this, 72));
        undoSend.setMinHeight(Util.dp(this, 48));
        undoSend.setContentDescription("Cofnij wysyłkę i przywróć treść do pola pisania");
        undoSend.setOnClickListener(v -> undoPendingSend());
        sendBar.addView(undoSend);
        LinearLayout.LayoutParams sendBarLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        sendBarLp.setMargins(Util.dp(this, 10), Util.dp(this, 4),
                Util.dp(this, 10), 0);
        root.addView(sendBar, sendBarLp);

        // Szybkie szablony: pasek chipów nad polem pisania (v0.13.0).
        menus.templatesBar = new LinearLayout(this);
        menus.templatesBar.setOrientation(LinearLayout.HORIZONTAL);
        menus.templatesBar.setGravity(Gravity.CENTER_VERTICAL);
        menus.templatesBar.setPadding(Util.dp(this, 8), Util.dp(this, 4),
                Util.dp(this, 8), Util.dp(this, 2));
        menus.templatesScroll = new HorizontalScrollView(this);
        menus.templatesScroll.setHorizontalScrollBarEnabled(false);
        menus.templatesScroll.addView(menus.templatesBar);
        root.addView(menus.templatesScroll);

        // Pasek ręcznego oznaczania przeczytanych (v0.17.0): tylko gdy
        // automatyczne oznaczanie jest wyłączone i są nieprzeczytane.
        markReadBar = new LinearLayout(this);
        markReadBar.setOrientation(LinearLayout.HORIZONTAL);
        markReadBar.setGravity(Gravity.CENTER_VERTICAL);
        markReadBar.setBackground(Ui.rounded(this, Ui.primaryContainer(this), 20));
        markReadBar.setPadding(Util.dp(this, 12), Util.dp(this, 2),
                Util.dp(this, 6), Util.dp(this, 2));
        markReadBar.setVisibility(View.GONE);
        markReadLabel = new TextView(this);
        markReadLabel.setTextSize(14.5f);
        markReadLabel.setTextColor(Ui.onPrimaryContainer(this));
        markReadBar.addView(markReadLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView markReadButton = new TextView(this);
        markReadButton.setText("Oznacz jako przeczytane");
        markReadButton.setTextSize(15);
        markReadButton.setTypeface(Typeface.DEFAULT_BOLD);
        markReadButton.setTextColor(Ui.onPrimaryContainer(this));
        markReadButton.setGravity(Gravity.CENTER);
        markReadButton.setMinHeight(Util.dp(this, 48));
        markReadButton.setPadding(Util.dp(this, 10), 0, Util.dp(this, 10), 0);
        markReadButton.setContentDescription(
                "Oznacz wszystkie wiadomości w tej rozmowie jako przeczytane");
        markReadButton.setOnClickListener(v -> markReadManually());
        markReadBar.addView(markReadButton);
        LinearLayout.LayoutParams markReadLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        markReadLp.setMargins(Util.dp(this, 10), Util.dp(this, 4),
                Util.dp(this, 10), 0);
        root.addView(markReadBar, markReadLp);

        // Licznik znaków NAD polem pisania (v0.15.0): tuż nad composerem,
        // pod paskiem szybkich szablonów, wyrównany do prawej.
        counterView = new TextView(this);
        counterView.setTextSize(12);
        counterView.setTextColor(Ui.muted(this));
        counterView.setGravity(Gravity.END);
        counterView.setPadding(Util.dp(this, 12), Util.dp(this, 2),
                Util.dp(this, 12), 0);
        counterView.setVisibility(Prefs.getBool(this, Prefs.COUNTER, true)
                ? View.VISIBLE : View.GONE);
        root.addView(counterView);

        // Pole pisania: prostokątny pasek z załącznikiem + kwadratowy przycisk wysyłki.
        LinearLayout composer = new LinearLayout(this);
        composer.setOrientation(LinearLayout.HORIZONTAL);
        composer.setGravity(Gravity.BOTTOM);
        int composerSide = Math.max(Util.dp(this, 8), contentSidePadding() - Util.dp(this, 2));
        composer.setPadding(composerSide, Util.dp(this, 4), composerSide, Util.dp(this, 6));

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.BOTTOM);
        pill.setBackground(Ui.rounded(this, Ui.surface(this), 28));
        pill.setElevation(Util.dp(this, 2));
        pill.setPadding(Util.dp(this, 4), Util.dp(this, 1), Util.dp(this, 4), Util.dp(this, 1));

        input = new EditText(this);
        // Pole pisania jak AOSP/Google Messages (v0.22.0): klawiatura
        // wie, że to wiadomość — wielka litera na początku zdania,
        // autokorekta i podpowiedzi wg ustawień użytkownika.
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | android.text.InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setHint(R.string.hint_message_sms);
        input.setMaxLines(4);
        input.setTextSize(16);
        input.setTextColor(Ui.text(this));
        input.setHintTextColor(Ui.muted(this));
        input.setBackground(null);
        input.setPadding(Util.dp(this, 10), Util.dp(this, 8), Util.dp(this, 2), Util.dp(this, 8));
        pill.addView(input, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (Prefs.getBool(this, Prefs.VOICE_MESSAGES, true)) {
            TextView mic = new TextView(this);
            mic.setText("🎤");
            mic.setTextSize(19);
            mic.setGravity(Gravity.CENTER);
            mic.setMinWidth(Util.dp(this, 48));
            mic.setMinHeight(Util.dp(this, 48));
            mic.setContentDescription("Nagraj wiadomość głosową");
            mic.setOnClickListener(v -> media.onMicClicked());
            pill.addView(mic);
        }
        TextView attach = new TextView(this);
        attach.setText("📎");
        attach.setTextSize(19);
        attach.setGravity(Gravity.CENTER);
        attach.setPadding(Util.dp(this, 8), Util.dp(this, 8), Util.dp(this, 8), Util.dp(this, 8));
        attach.setMinWidth(Util.dp(this, 48));
        attach.setMinHeight(Util.dp(this, 48));
        attach.setContentDescription("Załącz zdjęcie lub wideo MMS");
        attach.setOnClickListener(v -> attachments.showAttachMenu());
        pill.addView(attach);
        composer.addView(pill, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView send = Ui.circleButton(this, "➤", 48, Ui.accent(this), Ui.onAccent(this), 19);
        sendButton = send;
        send.setContentDescription("Wyślij wiadomość. Długie przytrzymanie: "
                + "zaplanuj wysyłkę na później");
        send.setOnClickListener(v -> sendCurrent());
        send.setOnLongClickListener(v -> {
            menus.showScheduleMenu();
            return true;
        });
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(
                Util.dp(this, 48), Util.dp(this, 48));
        sendLp.leftMargin = Util.dp(this, 6);
        composer.addView(send, sendLp);
        root.addView(composer);

        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                counterView.setText(Util.counterText(s.toString(), Prefs.getString(ConversationActivity.this, Prefs.SIGNATURE, "")));
                Tabs.Tab t = currentTab();
                if (t != null) Tabs.saveDraft(ConversationActivity.this, t, s.toString());
                updateSendButtonState();
            }
        });
        counterView.setText(Util.counterText("", Prefs.getString(this, Prefs.SIGNATURE, "")));

        // Wysyłanie klawiszem Enter (ustawienie) + brak trybu
        // pełnoekranowego edycji + opcjonalna klawiatura incognito.
        int imeOpts = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI;
        if (Prefs.getBool(this, Prefs.INCOGNITO_KEYBOARD, false)) {
            imeOpts |= android.view.inputmethod.EditorInfo
                    .IME_FLAG_NO_PERSONALIZED_LEARNING;
        }
        if (Prefs.getBool(this, Prefs.ENTER_SEND, false)) {
            input.setImeOptions(imeOpts
                    | android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
            input.setOnEditorActionListener((v, actionId, event) -> {
                sendCurrent();
                return true;
            });
            input.setOnKeyListener((v, keyCode, event) -> {
                if (keyCode == android.view.KeyEvent.KEYCODE_ENTER
                        && event.getAction() == android.view.KeyEvent.ACTION_DOWN
                        && !event.isShiftPressed()) {
                    sendCurrent();
                    return true;
                }
                return false;
            });
        } else {
            input.setImeOptions(imeOpts
                    | android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION);
        }
        updateSendButtonState();

        Ui.applySystemBars(this);
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    () -> {
                        if (search.searchOpen) search.closeSearch(true);
                        else if (focusHighlight) clearFocusHighlight();
                        else finish();
                    });
        }
        Ui.applyWindowInsets(root, header, composer);
        Ui.applyFont(this, root);
        menus.buildTemplatesBar();
        activateTab(activeTab, false);
        if (menus.openExportPending) {
            menus.openExportPending = false;
            root.post(menus::showExportMenu);
        }
        Bundle saved = savedState;
        if (saved != null) {
            String img = saved.getString("pending_image");
            if (img != null) {
                attachments.attachImage(Uri.parse(img));
            }
            String vid = saved.getString("pending_video");
            if (vid != null) {
                attachments.attachVideo(Uri.parse(vid));
            }
        }
    }

    /** Przełącza aktywną kartę, zachowując szkic poprzedniej. */
    /** Awatar nagłówka: zdjęcie kontaktu albo kolorowy inicjał. */
    private void refreshHeaderAvatar(String title, String addr) {
        if (avatarBox == null) return;
        avatarBox.removeAllViews();
        avatarBox.addView(Avatars.view(this, title, addr, 36));
    }

    private void activateTab(int index, boolean saveDraftFirst) {
        if (tabs.isEmpty()) return;
        media.stopPlayback();
        search.closeSearch(false);
        focusHighlight = false;
        windowInitialized = false;
        userScrolled = false;
        stickToBottom = pendingFocusMsgId <= 0; // karta otwiera się na najnowszej (chyba że skok z wyszukiwarki)
        if (saveDraftFirst) saveCurrentDraft();
        activeTab = Math.max(0, Math.min(index, tabs.size() - 1));
        Tabs.Tab tab = tabs.get(activeTab);
        threadId = tab.threadId;
        address = tab.address;
        if (threadId <= 0 && !address.isEmpty()) {
            try {
                threadId = Telephony.Threads.getOrCreateThreadId(this, address);
                tab.threadId = threadId;
            } catch (Exception ignored) {}
        }
        // Nagłówek rozmówcy
        titleView.setText(tab.title);
        refreshHeaderAvatar(tab.title, tab.address);
        subView.setText(!address.isEmpty() && !address.equals(tab.title) ? address : "");
        // Szkic tej karty (załącznik nie przechodzi między kartami)
        attachments.pendingImage = null;
        attachments.pendingVideo = null;
        attachments.pendingFile = null;
        attachments.pendingVideoInfo = null;
        attachments.pendingImageEstimate = -1;
        media.stopVideoPlayback();
        attachments.showAttachPreview();
        input.setText(Tabs.draft(this, tab));
        input.setSelection(input.getText().length());
        counterView.setText(Util.counterText(input.getText().toString(), Prefs.getString(this, Prefs.SIGNATURE, "")));
        if (tabsEnabled) Tabs.save(this, tabs, activeTab);
        menus.applyConversationAppearance(false);
        renderTabsBar();
        resolveAddressIfNeeded(tab);
        if (resumed) {
            Util.setVisibleConversation(threadId, address);
            Util.cancelNotification(this, threadId, address);
        }
        // Separator nowych wiadomości przechwytujemy z pierwszego
        // załadowania, zanim oznaczymy rozmowę jako przeczytaną.
        captureSeparatorForThread = threadId;
        loadMessages();
        refreshUnreadBadges();
        updateSendButtonState();
        if (resumed) focusComposer();
    }

    private void resolveAddressIfNeeded(final Tabs.Tab tab) {
        if (!(tab.address.isEmpty() || "Nieznany nadawca".equals(tab.title)
                || "Rozmowa bez numeru".equals(tab.title)) || tab.threadId <= 0) {
            return;
        }
        final long tid = tab.threadId;
        new Thread(() -> {
            String resolved = Util.resolveThreadAddresses(
                    this, tid, null, Util.canonicalAddresses(this));
            if (!resolved.isEmpty()) {
                String first = resolved.split(",")[0].trim();
                String name = Util.contactName(this, first);
                runOnUiThread(() -> {
                    tab.address = first;
                    tab.title = name;
                    if (currentTab() == tab) {
                        address = first;
                        titleView.setText(name);
                        refreshHeaderAvatar(name, first);
                        subView.setText(first.equals(name) ? "" : first);
                    }
                    if (tabsEnabled) Tabs.save(this, tabs, activeTab);
                    renderTabsBar();
                });
            }
        }).start();
    }

    /** Buduje pasek kart: nazwa, badge nieprzeczytanych, ✕ oraz przycisk +. */
    private void renderTabsBar() {
        if (tabsBar == null) return;
        tabsBar.removeAllViews();
        if (!tabsEnabled) {
            tabsScroll.setVisibility(View.GONE);
            return;
        }
        tabsScroll.setVisibility(View.VISIBLE);
        for (int i = 0; i < tabs.size(); i++) {
            final int index = i;
            Tabs.Tab tab = tabs.get(i);
            boolean active = i == activeTab;
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setMinimumHeight(Util.dp(this, 48));
            chip.setBackground(Ui.ripple(this,
                    active ? Ui.primaryContainer(this) : Ui.surfaceVariant(this), 24));
            chip.setPadding(Util.dp(this, 6), Util.dp(this, 4),
                    Util.dp(this, 4), Util.dp(this, 4));
            chip.setContentDescription("Karta rozmowy " + tab.title
                    + (active ? ", aktywna" : "") + ". Kliknij, aby przełączyć.");
            chip.addView(Avatars.view(this, tab.title, tab.address, 28));
            TextView name = new TextView(this);
            String label = tab.title;
            if (label.length() > 16) label = label.substring(0, 15) + "…";
            name.setText("  " + label);
            name.setTextSize(14);
            name.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            name.setTextColor(active ? Ui.onPrimaryContainer(this) : Ui.text(this));
            name.setSingleLine(true);
            chip.addView(name);
            Integer unread = unreadByTab.get(tab.key());
            if (!active && unread != null && unread > 0) {
                TextView badge = new TextView(this);
                badge.setText(" " + unread + " ");
                badge.setTextSize(11);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setTextColor(Ui.onAccent(this));
                badge.setGravity(Gravity.CENTER);
                badge.setBackground(Ui.oval(Ui.accent(this)));
                int badgeDp = ScalingLogic.textElementDp(22, Ui.fontScale(this));
                badge.setMinWidth(Util.dp(this, badgeDp));
                badge.setMinHeight(Util.dp(this, badgeDp));
                LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                badgeLp.leftMargin = Util.dp(this, 6);
                chip.addView(badge, badgeLp);
                chip.setContentDescription("Karta rozmowy " + tab.title + ", "
                        + unread + " nieprzeczytanych. Kliknij, aby przełączyć.");
            }
            TextView close = new TextView(this);
            close.setText("✕");
            close.setTextSize(14);
            close.setTextColor(active ? Ui.onPrimaryContainer(this) : Ui.muted(this));
            close.setGravity(Gravity.CENTER);
            close.setMinWidth(Util.dp(this, 48));
            close.setMinHeight(Util.dp(this, 48));
            close.setContentDescription("Zamknij kartę " + tab.title);
            close.setOnClickListener(v -> closeTab(index));
            chip.addView(close);
            chip.setOnClickListener(v -> {
                if (index != activeTab) activateTab(index, true);
            });
            chip.setOnLongClickListener(v -> {
                showTabMenu(index);
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Util.dp(this, 6);
            tabsBar.addView(chip, lp);
        }
        TextView add = new TextView(this);
        add.setText("+");
        add.setTextSize(22);
        add.setTextColor(Color.WHITE);
        add.setGravity(Gravity.CENTER);
        add.setMinWidth(Util.dp(this, 48));
        add.setMinHeight(Util.dp(this, 48));
        add.setBackground(Ui.oval(Ui.accent(this)));
        add.setContentDescription("Dodaj kartę: wybierz rozmowę z listy");
        add.setOnClickListener(v -> {
            saveCurrentDraft();
            Intent i = new Intent(this, MainActivity.class);
            i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(i);
        });
        tabsBar.addView(add);
        Ui.applyFont(this, tabsBar);
        // Przewiń tak, by aktywna karta była widoczna.
        tabsScroll.post(() -> {
            if (activeTab < tabsBar.getChildCount()) {
                View child = tabsBar.getChildAt(activeTab);
                tabsScroll.smoothScrollTo(Math.max(0, child.getLeft() - Util.dp(this, 16)), 0);
            }
        });
    }

    private void closeTab(int index) {
        if (index < 0 || index >= tabs.size()) return;
        boolean wasActive = index == activeTab;
        if (wasActive) saveCurrentDraft();
        tabs.remove(index);
        if (tabs.isEmpty()) {
            Tabs.save(this, tabs, 0);
            finish();
            return;
        }
        int next = wasActive
                ? Math.min(index, tabs.size() - 1)
                : (index < activeTab ? activeTab - 1 : activeTab);
        activateTab(next, false);
    }

    private void showTabMenu(final int index) {
        Tabs.Tab tab = tabs.get(index);
        Ui.dialog(this)
                .setTitle(tab.title)
                .setItems(new String[]{"Zamknij kartę", "Zamknij pozostałe karty"},
                        (d, which) -> {
                            if (which == 0) {
                                closeTab(index);
                            } else {
                                saveCurrentDraft();
                                Tabs.Tab keep = tabs.get(index);
                                tabs.clear();
                                tabs.add(keep);
                                activateTab(0, false);
                            }
                        })
                .show();
    }

    /** Liczy nieprzeczytane dla kart w tle i odświeża badge. */
    private void refreshUnreadBadges() {
        if (!tabsEnabled || tabs.isEmpty()) return;
        final List<Tabs.Tab> snapshot = new ArrayList<>(tabs);
        new Thread(() -> {
            Map<String, Integer> counts = new HashMap<>();
            for (Tabs.Tab tab : snapshot) {
                if (tab.threadId <= 0) continue;
                int n = 0;
                try {
                    Cursor c = getContentResolver().query(Telephony.Sms.CONTENT_URI,
                            new String[]{"COUNT(*)"},
                            Telephony.Sms.THREAD_ID + "=? AND " + Telephony.Sms.READ + "=0 AND " + Telephony.Sms.TYPE + "=" + Telephony.Sms.MESSAGE_TYPE_INBOX,
                            new String[]{String.valueOf(tab.threadId)}, null);
                    if (c != null) {
                        try { if (c.moveToFirst()) n += c.getInt(0); }
                        finally { c.close(); }
                    }
                } catch (Exception ignored) {}
                try {
                    Cursor c = getContentResolver().query(Telephony.Mms.CONTENT_URI,
                            new String[]{"COUNT(*)"},
                            Telephony.Mms.THREAD_ID + "=? AND " + Telephony.Mms.READ + "=0 AND " + Telephony.Mms.MESSAGE_BOX + "=" + Telephony.Mms.MESSAGE_BOX_INBOX,
                            new String[]{String.valueOf(tab.threadId)}, null);
                    if (c != null) {
                        try { if (c.moveToFirst()) n += c.getInt(0); }
                        finally { c.close(); }
                    }
                } catch (Exception ignored) {}
                counts.put(tab.key(), n);
            }
            runOnUiThread(() -> {
                unreadByTab.clear();
                unreadByTab.putAll(counts);
                renderTabsBar();
            });
        }).start();
    }

    /** Maks. szerokość treści na dużych ekranach: margines boczny w px. */
    private int contentSidePadding() {
        int widthDp = getResources().getConfiguration().screenWidthDp;
        return Util.dp(this, ScalingLogic.contentSidePaddingDp(widthDp, 10));
    }

    void sendCurrent() {
        stickToBottom = true;
        String body = input.getText().toString().trim();
        if (address.isEmpty()) {
            Toast.makeText(this, "Brak numeru odbiorcy.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (attachments.pendingVideo != null) {
            confirmSendVideoMms(body);
            return;
        }
        if (attachments.pendingImage != null) {
            startSend(body, attachments.pendingImage, null, null);
            return;
        }
        if (attachments.pendingFile != null) {
            startSend(body, null, null, null, null, attachments.pendingFile);
            return;
        }
        if (body.isEmpty()) return;
        startSend(body, null, null, null);
    }

    /**
     * Wysyłka z ewentualnym opóźnieniem z ustawień (0/3/5/10 s).
     * Przy opóźnieniu pokazuje pasek „Wysyłanie za N s… Cofnij”;
     * Cofnij przywraca treść i załącznik do pola pisania.
     */
    void startSend(final String body, final Uri image, final Uri video,
                           final VideoTranscoder.Info videoInfo) {
        startSend(body, image, video, videoInfo, null);
    }

    void startSend(final String body, final Uri image, final Uri video,
                           final VideoTranscoder.Info videoInfo,
                           final File voiceFileToSend) {
        startSend(body, image, video, videoInfo, voiceFileToSend, null);
    }

    void startSend(final String body, final Uri image, final Uri video,
                           final VideoTranscoder.Info videoInfo,
                           final File voiceFileToSend, final Uri genericFile) {
        flushPendingSend(); // poprzednia wiadomość nie może zginąć
        int delaySec = ScheduledLogic.delaySeconds(
                Prefs.getInt(this, Prefs.SEND_DELAY, 0));
        final String addr = address;
        final int quality = voiceFileToSend != null ? media.voiceQuality
                : attachments.pendingQuality;
        if (delaySec <= 0) {
            doSend(body, image, video, videoInfo, addr, voiceFileToSend,
                    quality, genericFile);
            return;
        }
        pendingSendBody = body;
        pendingSendImage = image;
        pendingSendVideo = video;
        pendingSendVideoInfo = videoInfo;
        pendingSendFile = genericFile;
        pendingSendAddress = addr;
        pendingSendTitle = titleView == null ? addr
                : titleView.getText().toString();
        pendingSendVoiceFile = voiceFileToSend;
        pendingSendQuality = quality;
        // Treść znika z pola pisania (jak po wysyłce), ale Cofnij ją wraca.
        input.setText("");
        attachments.pendingImage = null;
        attachments.pendingVideo = null;
        attachments.pendingFile = null;
        attachments.pendingVideoInfo = null;
        attachments.pendingImageEstimate = -1;
        attachments.showAttachPreview();
        pendingSendRunnable = () -> {
            String b = pendingSendBody;
            Uri img = pendingSendImage;
            Uri vid = pendingSendVideo;
            VideoTranscoder.Info info = pendingSendVideoInfo;
            String a = pendingSendAddress;
            File voice = pendingSendVoiceFile;
            Uri file = pendingSendFile;
            int q = pendingSendQuality;
            clearPendingSend();
            doSend(b, img, vid, info, a, voice, q, file);
        };
        pendingSendDeadline = System.currentTimeMillis() + delaySec * 1000L;
        if (sendBar != null) {
            sendBar.setVisibility(View.VISIBLE);
            sendBar.setAlpha(0f);
            sendBar.animate().alpha(1f).setDuration(180).start();
        }
        sendTick.run();
        sendHandler.postDelayed(pendingSendRunnable, delaySec * 1000L);
    }

    private void clearPendingSend() {
        sendHandler.removeCallbacks(sendTick);
        pendingSendRunnable = null;
        pendingSendBody = "";
        pendingSendImage = null;
        pendingSendVideo = null;
        pendingSendVideoInfo = null;
        pendingSendFile = null;
        pendingSendAddress = "";
        pendingSendTitle = "";
        pendingSendVoiceFile = null;
        pendingSendQuality = MmsQuality.DEFAULT;
        if (sendBar != null) sendBar.setVisibility(View.GONE);
    }

    /** Cofnij na pasku opóźnienia: treść i załącznik wracają do pisania. */
    private void undoPendingSend() {
        if (pendingSendRunnable == null) return;
        sendHandler.removeCallbacks(pendingSendRunnable);
        String body = pendingSendBody;
        Uri image = pendingSendImage;
        Uri video = pendingSendVideo;
        VideoTranscoder.Info info = pendingSendVideoInfo;
        String addr = pendingSendAddress;
        String title = pendingSendTitle;
        File voice = pendingSendVoiceFile;
        Uri file = pendingSendFile;
        int quality = pendingSendQuality;
        clearPendingSend();
        if (addr.equals(address)) {
            input.setText(body);
            input.setSelection(input.getText().length());
            attachments.pendingImage = image;
            attachments.pendingVideo = video;
            attachments.pendingFile = file;
            attachments.pendingVideoInfo = info;
            attachments.pendingQuality = quality;
            if (image != null) attachments.estimatePendingImage();
            attachments.showAttachPreview();
            if (voice != null) {
                media.voiceFile = voice;
                media.showVoicePreview();
            }
            input.requestFocus();
            Toast.makeText(this, "Cofnięto wysyłkę.", Toast.LENGTH_SHORT).show();
        } else {
            // Inna karta jest aktywna: szkic wraca do swojej karty,
            // załącznika nie da się przenieść między kartami.
            for (Tabs.Tab tab : tabs) {
                if (addr.equals(tab.address)) {
                    Tabs.saveDraft(this, tab, body);
                    break;
                }
            }
            Toast.makeText(this,
                    "Cofnięto wysyłkę. Szkic wrócił do karty „" + title + "”"
                            + (image != null || video != null || voice != null || file != null
                                    ? " (załącznik trzeba dodać jeszcze raz)." : "."),
                    Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Natychmiastowa wysyłka oczekującej wiadomości (nowa wysyłka,
     * zamykanie ekranu) — opóźnienie nie może zgubić wiadomości.
     */
    private void flushPendingSend() {
        if (pendingSendRunnable == null) return;
        sendHandler.removeCallbacks(pendingSendRunnable);
        Runnable r = pendingSendRunnable;
        r.run();
    }

    /** Czyści pole pisania tylko, gdy nadal jest w nim wysłana treść. */
    void clearInputIfMatches(String body) {
        if (input != null && input.getText().toString().trim().equals(body)) {
            input.setText("");
        }
    }

    /** Właściwa wysyłka SMS / MMS ze zdjęciem / MMS z wideo. */
    private void doSend(String body, Uri image, Uri video,
                        VideoTranscoder.Info videoInfo, String addr,
                        File voiceFileToSend, int quality, Uri genericFile) {
        if (genericFile != null) {
            sendGenericFileMms(body, genericFile, addr, quality);
            return;
        }
        if (voiceFileToSend != null) {
            media.sendVoiceMmsNow(body, voiceFileToSend, addr, quality);
            return;
        }
        if (video != null) {
            sendVideoMms(body, video, videoInfo, addr, quality);
            return;
        }
        if (image != null) {
            sendImageMms(body, image, addr, quality);
            return;
        }
        try {
            Util.sendSms(this, addr, body);
            // Odpowiedź z otwartej rozmowy oznacza ją jako przeczytaną
            // (przy włączonym ustawieniu oznaczania po otwarciu).
            markRead(threadId);
            clearInputIfMatches(body);
            if (!Util.isDefaultSmsApp(this)) {
                Toast.makeText(this,
                        "Wysyłanie… Uwaga: aplikacja nie jest domyślna, więc wiadomość może nie zapisać się w historii.",
                        Toast.LENGTH_LONG).show();
            }
            // Krótka pauza, żeby provider zdążył zapisać wiadomość.
            if (scroll != null) scroll.postDelayed(this::loadMessages, 600);
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się wysłać: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void sendGenericFileMms(String body, final Uri file,
                                    final String addr, final int quality) {
        Toast.makeText(this, "Wysyłanie MMS z plikiem…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                MmsManager.sendGenericAttachmentMms(this, addr, body, file,
                        null, null, quality);
                runOnUiThread(() -> {
                    if (file.equals(attachments.pendingFile)) {
                        attachments.pendingFile = null;
                        attachments.showAttachPreview();
                    }
                    clearInputIfMatches(body);
                    if (scroll != null) {
                        scroll.postDelayed(this::loadMessages, 800);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Nie udało się wysłać pliku MMS: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /** MMS grupowy: adresaci po przecinku, treść z pola pisania. */
    void showGroupMmsDialog() {
        android.widget.EditText edit = new android.widget.EditText(this);
        edit.setHint("Numery po przecinku, np. 512345678, 600700800");
        edit.setText(address);
        edit.setSelection(edit.getText().length());
        Ui.dialog(this)
                .setTitle("MMS grupowy")
                .setMessage("Wiadomość z pola pisania trafi jako MMS do "
                        + "wszystkich adresatów (maks. "
                        + MmsPdu.MAX_GROUP_RECIPIENTS + "). Załączone "
                        + "zdjęcie/plik nie jest dołączane w trybie grupowym.")
                .setView(edit)
                .setPositiveButton("Wyślij MMS grupowy", (d, w) -> {
                    java.util.List<String> addrs = new java.util.ArrayList<>();
                    for (String part : edit.getText().toString().split("[,;]")) {
                        String a = part.trim();
                        if (!a.isEmpty()) addrs.add(a);
                    }
                    String body = input == null ? ""
                            : input.getText().toString().trim();
                    if (addrs.size() < 2) {
                        Toast.makeText(this,
                                "Podaj co najmniej dwóch adresatów.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (body.isEmpty()) {
                        Toast.makeText(this,
                                "Wpisz najpierw treść w polu pisania.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    Toast.makeText(this, "Wysyłanie MMS grupowego…",
                            Toast.LENGTH_SHORT).show();
                    new Thread(() -> {
                        try {
                            MmsManager.sendGroupMms(this, addrs, body,
                                    new java.util.ArrayList<>());
                            runOnUiThread(() -> {
                                clearInputIfMatches(body);
                                if (scroll != null) {
                                    scroll.postDelayed(
                                            this::loadMessages, 800);
                                }
                            });
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this,
                                    "Nie udało się wysłać MMS grupowego: "
                                            + e.getMessage(),
                                    Toast.LENGTH_LONG).show());
                        }
                    }).start();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void sendImageMms(String body, final Uri image, final String addr,
                              final int quality) {
        Toast.makeText(this, "Wysyłanie MMS…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                MmsManager.sendImageMms(this, addr, body, image, quality);
                runOnUiThread(() -> {
                    if (image.equals(attachments.pendingImage)) {
                        attachments.pendingImage = null;
                        attachments.showAttachPreview();
                    }
                    clearInputIfMatches(body);
                    if (scroll != null) {
                        scroll.postDelayed(this::loadMessages, 800);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> offerRetryInHighDialog(
                        "Nie udało się wysłać MMS: " + e.getMessage()
                                + ". Sprawdź dane mobilne i ustawienia APN/MMS u operatora.",
                        quality,
                        () -> sendImageMms(body, image, addr,
                                MmsQuality.HIGH)));
            }
        }).start();
    }

    /**
     * Błąd wysyłki w jakości Maksymalnej: proponuje ponowienie w Wysokiej
     * (bez automatycznej drugiej wysyłki). Dla innych jakości zwykły komunikat.
     */
    private void offerRetryInHighDialog(String message, int quality,
                                        Runnable retryInHigh) {
        if (!MmsQuality.shouldOfferRetryInHigh(quality) || isFinishing()) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            return;
        }
        Ui.dialog(this)
                .setTitle("Nie udało się wysłać MMS")
                .setMessage(message + "\n\nJakość Maksymalna (ok. 580 KB) "
                        + "mogła przekroczyć limit operatora. Wysłać ponownie "
                        + "w jakości Wysokiej (ok. 280 KB)?")
                .setPositiveButton("Wyślij w jakości Wysokiej",
                        (d, w) -> retryInHigh.run())
                .setNegativeButton("Nie wysyłaj", null)
                .show();
    }

    /**
     * Przed wysyłką wideo pokazujemy czytelny komunikat o kompresji
     * i rozmiarze (limit MMS ok. 300 KB), dopiero potem kompresujemy.
     */
    private void confirmSendVideoMms(final String body) {
        if (attachments.pendingVideoInfo == null) {
            Toast.makeText(this,
                    "Chwila — jeszcze sprawdzam rozmiar i jakość wideo.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final Uri video = attachments.pendingVideo;
        final VideoTranscoder.Info info = attachments.pendingVideoInfo;
        Ui.dialog(this)
                .setTitle("Wysłać wideo MMS?")
                .setMessage(info.message
                        + "\n\nWysyłka MMS zależy od operatora i może być "
                        + "płatna jak zwykły MMS.")
                .setPositiveButton("Wyślij", (d, w) -> startSend(body, null, video, info))
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void sendVideoMms(final String body, final Uri video,
                              final VideoTranscoder.Info info, final String addr,
                              final int quality) {
        if (video == null || info == null) return;
        Toast.makeText(this, info.asIs
                        ? "Wysyłanie MMS z wideo…"
                        : "Kompresowanie wideo do limitu MMS…",
                Toast.LENGTH_LONG).show();
        new Thread(() -> {
            VideoTranscoder.Prepared prepared = null;
            try {
                prepared = VideoTranscoder.prepare(this, video, info);
                final VideoTranscoder.Prepared ready = prepared;
                runOnUiThread(() -> Toast.makeText(this,
                        "Wysyłanie MMS z wideo (" + ready.description + ")…",
                        Toast.LENGTH_SHORT).show());
                MmsManager.sendVideoFileMms(this, addr, body, prepared.file, quality, video);
                runOnUiThread(() -> {
                    if (video.equals(attachments.pendingVideo)) {
                        attachments.clearAttachment();
                    } else if (attachments.cameraVideoFile != null
                            && video.equals(Uri.fromFile(attachments.cameraVideoFile))) {
                        attachments.cameraVideoFile.delete();
                        attachments.cameraVideoFile = null;
                    }
                    clearInputIfMatches(body);
                    if (scroll != null) {
                        scroll.postDelayed(this::loadMessages, 800);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Nie udało się wysłać wideo MMS: " + e.getMessage()
                                + " Sprawdź dane mobilne i ustawienia APN/MMS "
                                + "u operatora.",
                        Toast.LENGTH_LONG).show());
            } finally {
                if (prepared != null && prepared.file != null) {
                    prepared.file.delete();
                }
            }
        }).start();
    }

    /** Ponowienie wideo w jakości Wysokiej po błędzie Maksymalnej. */
    private void retryVideoInHigh(final String body, final Uri video,
                                  final String addr) {
        new Thread(() -> {
            try {
                VideoTranscoder.Info info =
                        VideoTranscoder.probe(this, video, MmsQuality.HIGH);
                runOnUiThread(() ->
                        sendVideoMms(body, video, info, addr, MmsQuality.HIGH));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Nie udało się przygotować wideo: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /** Pasek ręcznego oznaczania: widoczny tylko przy wyłączonym automacie. */
    private void updateMarkReadBar() {
        if (markReadBar == null) return;
        boolean show = !Prefs.getBool(this, Prefs.MARK_READ, true)
                && unreadIncomingCount > 0;
        markReadBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show && markReadLabel != null) {
            markReadLabel.setText(getString(
                    R.string.conv_unread_mark_read, unreadIncomingCount));
        }
    }

    /** Ręczne oznaczenie przeczytanych (niezależne od przełącznika automatu). */
    void markReadManually() {
        final long tid = threadId;
        if (tid <= 0) return;
        final String addr = address;
        unreadIncomingCount = 0;
        updateMarkReadBar();
        new Thread(() -> {
            Util.markThreadRead(this, tid, addr);
            loadHandler.postDelayed(() -> {
                refreshUnreadBadges();
                loadMessages();
            }, 300);
        }).start();
        Toast.makeText(this, "Oznaczono jako przeczytane.",
                Toast.LENGTH_SHORT).show();
    }

    /**
     * Oznacza rozmowę jako przeczytaną wspólną funkcją Util
     * (SMS+MMS, INBOX, read+seen, kasowanie powiadomienia, badge).
     * Respektuje przełącznik „Oznaczaj jako przeczytane po otwarciu”.
     */
    private void markRead(final long tid) {
        if (tid <= 0) return;
        if (!Prefs.getBool(this, Prefs.MARK_READ, true)) return;
        final String addr = tid == threadId ? address : "";
        new Thread(() -> {
            Util.markThreadRead(this, tid, addr);
            loadHandler.postDelayed(this::refreshUnreadBadges, 300);
        }).start();
    }

    void loadMessages() {
        if (loadInFlight) {
            loadPending = true;
            return;
        }
        loadInFlight = true;
        final long tid = threadId;
        new Thread(() -> {
            List<Msg> msgs = new ArrayList<>();
            if (tid > 0) {
                loadSms(msgs, tid);
                loadMms(msgs, tid);
            }
            Collections.sort(msgs, (a, b) -> {
                int byDate = Long.compare(a.date, b.date);
                if (byDate != 0) return byDate;
                int byType = Boolean.compare(a.isMms, b.isMms);
                return byType != 0 ? byType : Long.compare(a.id, b.id);
            });
            runOnUiThread(() -> {
                loadInFlight = false;
                if (tid != threadId) {
                    // Przełączono kartę w trakcie: załaduj bieżącą.
                    loadPending = false;
                    loadMessages();
                    return;
                }
                applyPendingFocus(msgs);
                // Separator „Nowe wiadomości” przechwytujemy raz przy
                // wejściu, PRZED oznaczeniem — ale oznaczenie nie
                // zależy od separatora: każde załadowanie widocznej
                // rozmowy (też wiadomość, która doszła przy otwartej
                // rozmowie, i powrót przez onResume) oznacza ją jako
                // przeczytaną. Wcześniej warunek separatora zostawiał
                // takie wiadomości jako nieprzeczytane.
                boolean entering = captureSeparatorForThread == tid;
                if (entering) {
                    captureSeparatorForThread = Long.MIN_VALUE;
                    captureSeparator(tid, msgs);
                }
                render(msgs, tid);
                // Oznaczamy przy wejściu oraz gdy są nieprzeczytane
                // przychodzące — bez tego update providera budziłby
                // observer w kółko (oznaczenie -> odświeżenie -> …).
                int unread = 0;
                for (Msg m : msgs) {
                    if (m.incoming && !m.read) unread++;
                }
                boolean hasUnreadIncoming = unread > 0;
                unreadIncomingCount = unread;
                updateMarkReadBar();
                if (resumed && (entering || hasUnreadIncoming)) {
                    markRead(tid);
                }
                if (loadPending) {
                    loadPending = false;
                    loadMessages();
                }
            });
        }).start();
    }

    /**
     * Skok z wyszukiwarki globalnej: okno paginacji obejmuje wskazaną
     * wiadomość, trafienie zapytania jest podświetlone, a widok
     * przewija się do niej (searchJumpPending w render()).
     */
    private void applyPendingFocus(List<Msg> msgs) {
        if (pendingFocusMsgId <= 0) return;
        int index = -1;
        for (int i = 0; i < msgs.size(); i++) {
            Msg m = msgs.get(i);
            if (m.id == pendingFocusMsgId && m.isMms == pendingFocusIsMms) {
                index = i;
                break;
            }
        }
        pendingFocusMsgId = -1;
        if (index < 0) {
            Toast.makeText(this,
                    getString(R.string.conv_message_not_found),
                    Toast.LENGTH_LONG).show();
            return;
        }
        int[] window = Pagination.windowForIndex(msgs.size(), index);
        windowStart = window[0];
        windowEnd = window[1];
        windowInitialized = true;
        stickToBottom = false;
        userScrolled = true;
        search.searchQuery = pendingFocusQuery;
        focusHighlight = !search.searchQuery.trim().isEmpty();
        currentMsgs = msgs;
        search.recomputeHits(false);
        // Aktywne trafienie = pierwsze w wskazanej wiadomości.
        for (int i = 0; i < search.searchHits.size(); i++) {
            if (search.searchHits.get(i).msgIndex == index) {
                search.activeHit = i;
                break;
            }
        }
        search.searchJumpPending = true;
        pendingFocusQuery = "";
        // Podświetlenie znika przy przełączeniu karty albo klawiszu wstecz.
    }

    /** Przycisk doczytania partii starszych/nowszych wiadomości. */
    private View pageButton(String label, String desc, Runnable action) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Ui.onPrimaryContainer(this));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Util.dp(this, 48));
        b.setPadding(Util.dp(this, 14), Util.dp(this, 8),
                Util.dp(this, 14), Util.dp(this, 8));
        b.setBackground(Ui.ripple(this, Ui.primaryContainer(this), 24));
        b.setContentDescription(desc);
        b.setOnClickListener(v -> action.run());
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, Util.dp(this, 6), 0, Util.dp(this, 6));
        row.addView(b);
        return row;
    }

    /** Doczytuje partię starszych wiadomości, zachowując pozycję widoku. */
    private void expandOlder() {
        if (!Pagination.hasOlder(windowStart)) return;
        int[] anchor = captureAnchor();
        int oldCount = rows.size();
        int[] window = Pagination.expandOlder(
                windowStart, windowEnd, currentMsgs.size());
        windowStart = window[0];
        windowEnd = window[1];
        lastExpandAt = System.currentTimeMillis();
        suppressRenderScroll = true;
        render(currentMsgs, threadId);
        // Po dołożeniu starszych dymków na górze widok zostaje przy
        // tej samej wiadomości (kotwica przesunięta o liczbę
        // dołożonych wierszy: dymki + separatory dni).
        int shift = rows.size() - oldCount;
        scroll.post(() -> {
            restoreAnchor(anchor[0] + shift, anchor[1]);
            updateScrollDownButton();
            updateNewMessagesButton();
        });
    }

    /** Doczytuje partię nowszych wiadomości (po skoku do starej). */
    private void expandNewer() {
        if (!Pagination.hasNewer(windowEnd, currentMsgs.size())) return;
        int[] anchor = captureAnchor();
        int[] window = Pagination.expandNewer(
                windowStart, windowEnd, currentMsgs.size());
        windowStart = window[0];
        windowEnd = window[1];
        lastExpandAt = System.currentTimeMillis();
        suppressRenderScroll = true;
        render(currentMsgs, threadId);
        scroll.post(() -> {
            restoreAnchor(anchor[0], anchor[1]);
            updateScrollDownButton();
            updateNewMessagesButton();
        });
    }

    /**
     * Automatyczne doczytywanie partii przy przewijaniu do krawędzi okna.
     * Tylko po geście użytkownika (nie przy starcie na dole rozmowy)
     * i z krótką przerwą między partiami, żeby nie szarpało widokiem.
     */
    private void maybeExpandWindow() {
        if (!userScrolled || !windowInitialized || currentMsgs.isEmpty()
                || layoutManager == null) return;
        if (System.currentTimeMillis() - lastExpandAt < 350) {
            // Szybki fling: sprawdź jeszcze raz po przerwie, inaczej
            // widok mógł zostać na przycisku „starsze”.
            scroll.postDelayed(this::maybeExpandWindow, 360);
            return;
        }
        int first = layoutManager.findFirstVisibleItemPosition();
        int last = layoutManager.findLastVisibleItemPosition();
        if (first >= 0 && first <= 1 && Pagination.hasOlder(windowStart)) {
            expandOlder();
            return;
        }
        if (last >= rows.size() - 2
                && Pagination.hasNewer(windowEnd, currentMsgs.size())) {
            expandNewer();
        }
    }

    /** Kotwica widoku: {pozycja pierwszego widocznego wiersza, przesunięcie}. */
    int[] captureAnchor() {
        if (layoutManager == null || scroll == null) return new int[]{-1, 0};
        int pos = layoutManager.findFirstVisibleItemPosition();
        if (pos < 0) return new int[]{-1, 0};
        View child = layoutManager.findViewByPosition(pos);
        int offset = child == null ? 0 : child.getTop() - scroll.getPaddingTop();
        return new int[]{pos, offset};
    }

    /** Przywraca kotwicę widoku (pozycja + przesunięcie od góry listy). */
    void restoreAnchor(int pos, int offset) {
        if (layoutManager == null || rows.isEmpty()) return;
        int clamped = Math.max(0, Math.min(pos, rows.size() - 1));
        layoutManager.scrollToPositionWithOffset(clamped, offset);
    }

    /** Indeks pierwszej widocznej wiadomości (dla wyszukiwarki) albo koniec. */
    int firstVisibleMsgIndex() {
        if (layoutManager == null) return currentMsgs.size();
        int first = layoutManager.findFirstVisibleItemPosition();
        for (int i = Math.max(0, first); i < rows.size(); i++) {
            if (rows.get(i).type == Row.MSG) return rows.get(i).msgIndex;
        }
        return currentMsgs.size();
    }

    /** Czy widok jest dokładnie na dole (nie da się przewinąć dalej). */
    boolean isExactlyAtBottom() {
        if (scroll == null || rows.isEmpty()) return true;
        return !scroll.canScrollVertically(1);
    }

    void updateScrollDownButton() {
        if (scrollDownButton == null || scroll == null) return;
        boolean show = Pagination.hasNewer(windowEnd, currentMsgs.size())
                || (!isExactlyAtBottom()
                        && scroll.computeVerticalScrollRange()
                                > scroll.getHeight() + Util.dp(this, 200));
        scrollDownButton.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /**
     * Jeden natychmiastowy (nieanimowany) skok na sam dół i spokój.
     * Kolejne wywołania, gdy skok już czeka albo widok jest na dole,
     * nic nie robią — koniec z wymuszaniem przewijania.
     */
    private void jumpToBottom() {
        if (scroll == null || jumpScheduled) return;
        // Po skoku do starej wiadomości okno może nie sięgać końca —
        // przycisk ↓ wraca do najnowszej partii rozmowy.
        if (windowInitialized
                && Pagination.hasNewer(windowEnd, currentMsgs.size())) {
            int[] window = Pagination.initialWindow(currentMsgs.size());
            windowStart = window[0];
            windowEnd = window[1];
            stickToBottom = true;
            render(currentMsgs, threadId);
        }
        jumpScheduled = true;
        scroll.post(() -> {
            jumpScheduled = false;
            if (!rows.isEmpty()) {
                // LinearLayoutManager dociska ostatni wiersz do dołu.
                scroll.scrollToPosition(rows.size() - 1);
            }
            stickToBottom = true;
            updateScrollDownButton();
        });
    }

    private void loadSms(List<Msg> out, long tid) {
        try {
            Cursor c = getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms._ID, Telephony.Sms.BODY, Telephony.Sms.DATE,
                            Telephony.Sms.TYPE, Telephony.Sms.READ},
                    Telephony.Sms.THREAD_ID + "=?",
                    new String[]{String.valueOf(tid)},
                    Telephony.Sms.DATE + " ASC");
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        Msg m = new Msg();
                        m.id = c.getLong(0);
                        m.text = c.getString(1) == null ? "" : c.getString(1);
                        m.date = c.getLong(2);
                        int type = c.getInt(3);
                        m.incoming = type == Telephony.Sms.MESSAGE_TYPE_INBOX;
                        m.outgoing = type == Telephony.Sms.MESSAGE_TYPE_SENT
                                || type == Telephony.Sms.MESSAGE_TYPE_OUTBOX
                                || type == Telephony.Sms.MESSAGE_TYPE_QUEUED
                                || type == Telephony.Sms.MESSAGE_TYPE_FAILED
                                || type == Telephony.Sms.MESSAGE_TYPE_DRAFT;
                        m.read = c.getInt(4) != 0;
                        out.add(m);
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
    }

    private void loadMms(List<Msg> out, long tid) {
        List<Msg> mmsMsgs = new ArrayList<>();
        Map<Long, StringBuilder> texts = new HashMap<>();
        try {
            Cursor c = getContentResolver().query(Telephony.Mms.CONTENT_URI,
                    new String[]{Telephony.Mms._ID, Telephony.Mms.DATE,
                            Telephony.Mms.MESSAGE_BOX, Telephony.Mms.SUBJECT,
                            Telephony.Mms.READ},
                    Telephony.Mms.THREAD_ID + "=?",
                    new String[]{String.valueOf(tid)},
                    Telephony.Mms.DATE + " ASC");
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        Msg m = new Msg();
                        m.id = id;
                        m.isMms = true;
                        m.date = c.getLong(1) * 1000L; // MMS: sekundy
                        int box = c.getInt(2);
                        m.incoming = box == Telephony.Mms.MESSAGE_BOX_INBOX;
                        m.outgoing = box == Telephony.Mms.MESSAGE_BOX_SENT
                                || box == Telephony.Mms.MESSAGE_BOX_OUTBOX
                                || box == Telephony.Mms.MESSAGE_BOX_FAILED
                                || box == 3; // MESSAGE_BOX_DRAFT (brak stałej w SDK)
                        m.read = c.getInt(4) != 0;
                        String subject = c.getString(3);
                        StringBuilder text = new StringBuilder();
                        if (subject != null && !subject.trim().isEmpty()) {
                            text.append(subject.trim());
                        }
                        texts.put(id, text);
                        mmsMsgs.add(m);
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        // Części MMS hurtem (v0.30.0): wcześniej jedno zapytanie
        // content://mms/part NA KAŻDĄ wiadomość MMS (N+1) — w długiej
        // rozmowie ze zdjęciami to setki zapytań przy każdym
        // odświeżeniu. Teraz partie po 400 id; gdy provider odrzuci
        // zapytanie zbiorcze, wracamy do pobierania per wiadomość.
        if (!mmsMsgs.isEmpty()
                && !loadMmsPartsBatch(mmsMsgs, texts)) {
            for (Msg m : mmsMsgs) {
                loadMmsParts(m.id, m, texts.get(m.id));
            }
        }
        for (Msg m : mmsMsgs) {
            StringBuilder text = texts.get(m.id);
            m.text = text == null ? "" : text.toString();
            if (m.text.isEmpty() && m.images.isEmpty()
                    && m.audios.isEmpty() && m.videos.isEmpty()
                    && m.files.isEmpty()) {
                m.text = "(wiadomość MMS)";
            }
            out.add(m);
        }
    }

    /**
     * Części wszystkich MMS rozmowy w zapytaniach zbiorczych.
     * Zwraca false, gdy provider nie obsługuje takiego zapytania
     * (wywołujący pobiera wtedy per wiadomość jak dotąd).
     */
    private boolean loadMmsPartsBatch(List<Msg> mmsMsgs,
                                      Map<Long, StringBuilder> texts) {
        Map<Long, Msg> byId = new HashMap<>();
        for (Msg m : mmsMsgs) byId.put(m.id, m);
        int applied = 0;
        final int chunkSize = 400;
        for (int from = 0; from < mmsMsgs.size(); from += chunkSize) {
            int to = Math.min(mmsMsgs.size(), from + chunkSize);
            StringBuilder selection = new StringBuilder("mid IN (");
            String[] args = new String[to - from];
            for (int i = from; i < to; i++) {
                if (i > from) selection.append(',');
                selection.append('?');
                args[i - from] = String.valueOf(mmsMsgs.get(i).id);
            }
            selection.append(')');
            Cursor c;
            try {
                c = getContentResolver().query(Uri.parse("content://mms/part"),
                        new String[]{"_id", "mid", "ct", "text", "name"},
                        selection.toString(), args, "_id ASC");
            } catch (Exception e) {
                return false;
            }
            if (c == null) return false;
            try {
                while (c.moveToNext()) {
                    long partId = c.getLong(0);
                    long mid = c.getLong(1);
                    Msg m = byId.get(mid);
                    if (m == null) continue;
                    String ct = c.getString(2) == null ? "" : c.getString(2);
                    applyMmsPart(m, partId, ct, c.getString(3),
                            texts.get(mid), c.getString(4));
                    applied++;
                }
            } catch (Exception e) {
                // Po częściowym zastosowaniu fallback dublowałby
                // części — wtedy zostaje to, co udało się pobrać.
                return applied > 0;
            } finally { c.close(); }
        }
        return true;
    }

    /** Jedna część MMS do wiadomości (wspólne dla trybu zbiorczego i per wiadomość). */
    private void applyMmsPart(Msg m, long partId, String ct, String partText,
                              StringBuilder text, String partName) {
        Uri partUri = Uri.parse("content://mms/part/" + partId);
        String type = ct == null ? "" : ct.trim().toLowerCase(java.util.Locale.ROOT);
        if (type.startsWith("video/")) {
            m.videos.add(partUri);
        } else if (type.startsWith("audio/")) {
            m.audios.add(partUri);
        } else if (type.startsWith("image/")) {
            m.images.add(partUri);
            m.imageMimes.add(type);
        } else if ("text/plain".equals(type)) {
            if (partText != null && !partText.trim().isEmpty()
                    && text != null) {
                if (text.length() > 0) text.append("\n");
                text.append(partText.trim());
            }
        } else if (AttachmentLogic.isGeneric(type)
                && !"application/smil".equals(type)) {
            // Załącznik generyczny (v0.32.0): widoczny chip w dymku
            // zamiast pustego „(wiadomość MMS)”.
            String mime = type;
            if ("application/octet-stream".equals(mime) || mime.isEmpty()) {
                String sniffed = sniffPart(partUri);
                if (sniffed != null && sniffed.startsWith("video/")) {
                    m.videos.add(partUri);
                    return;
                }
                if (sniffed != null && sniffed.startsWith("audio/")) {
                    m.audios.add(partUri);
                    return;
                }
                if (sniffed != null && sniffed.startsWith("image/")) {
                    m.images.add(partUri);
                    m.imageMimes.add(sniffed);
                    return;
                }
                mime = sniffed == null ? mime : sniffed;
            }
            m.files.add(new FilePart(partUri, mime, partName));
        } else if ("application/octet-stream".equals(type) || type.isEmpty()) {
            String sniffed = sniffPart(partUri);
            if (sniffed != null && sniffed.startsWith("video/")) {
                m.videos.add(partUri);
            } else if (sniffed != null && sniffed.startsWith("audio/")) {
                m.audios.add(partUri);
            } else if (sniffed != null && sniffed.startsWith("image/")) {
                m.images.add(partUri);
                m.imageMimes.add(sniffed);
            } else if (sniffed != null) {
                m.files.add(new FilePart(partUri, sniffed, partName));
            }
        }
    }

    private void loadMmsParts(long mmsId, Msg m, StringBuilder text) {
        try {
            Cursor c = getContentResolver().query(Uri.parse("content://mms/part"),
                    new String[]{"_id", "ct", "text", "name"},
                    "mid=?", new String[]{String.valueOf(mmsId)}, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        long partId = c.getLong(0);
                        String ct = c.getString(1) == null ? "" : c.getString(1);
                        applyMmsPart(m, partId, ct, c.getString(2), text, c.getString(3));
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
    }

    private static final Map<String, String> SNIFF_CACHE =
            java.util.Collections.synchronizedMap(new HashMap<>());

    /** Rozpoznaje typ części MMS po pierwszych bajtach (zdjęcie/wideo/dźwięk). */
    private String sniffPart(Uri uri) {
        String key = String.valueOf(uri);
        if (SNIFF_CACHE.containsKey(key)) return SNIFF_CACHE.get(key);
        String result = sniffPartUncached(uri);
        if (SNIFF_CACHE.size() > 2000) SNIFF_CACHE.clear();
        SNIFF_CACHE.put(key, result);
        return result;
    }

    private String sniffPartUncached(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            byte[] head = new byte[16];
            int n = in.read(head);
            if (n <= 0) return null;
            byte[] d = new byte[n];
            System.arraycopy(head, 0, d, 0, n);
            return MmsPdu.sniffMediaType(d, null);
        } catch (Exception e) {
            return null;
        }
    }

    void render(List<Msg> msgs, long tid) {
        // Okno paginacji: start na ostatniej partii; gdy okno sięgało
        // końca, nowa wiadomość dokleja się do okna. Renderujemy tylko
        // okno — pełna lista zostaje dla wyszukiwarki i separatora.
        if (!windowInitialized) {
            int[] window = Pagination.initialWindow(msgs.size());
            windowStart = window[0];
            windowEnd = window[1];
            windowInitialized = true;
        } else {
            if (windowEnd >= currentMsgs.size()) windowEnd = msgs.size();
            int[] window = Pagination.clampWindow(windowStart, windowEnd, msgs.size());
            windowStart = window[0];
            windowEnd = window[1];
        }
        currentMsgs = msgs;
        if (search.searchOpen || focusHighlight) search.recomputeHits(false);
        // Identyczna treść (np. obserwator po oznaczeniu przeczytane):
        // nie buduj listy od nowa — to była jedna z przyczyn zacięć.
        StringBuilder sig = new StringBuilder();
        sig.append(tid).append(':').append(msgs.size());
        long[] sepSig = newSeparatorByThread.get(tid);
        sig.append(":sep=").append(sepSig == null ? 0 : sepSig[0]).append('/').append(sepSig == null ? 0 : sepSig[1]);
        sig.append(":q=").append(search.searchOpen || focusHighlight ? search.searchQuery : "")
                .append('/').append(search.activeHit).append('/').append(search.searchHits.size());
        sig.append(":win=").append(windowStart).append('-').append(windowEnd);
        sig.append(":color=").append(menus.convColor);
        for (int wi = windowStart; wi < windowEnd && wi < msgs.size(); wi++) {
            Msg m = msgs.get(wi);
            sig.append('|').append(m.isMms ? -m.id : m.id).append(',').append(m.date)
                    .append(',').append(m.text.hashCode())
                    .append(',').append(m.images.size()).append(',').append(m.audios.size())
                    .append(',').append(m.videos.size())
                    .append(',').append(m.files.size())
                    .append(',').append(m.read ? 1 : 0)
                    .append(',').append(m.outgoing ? 1 : 0)
                    .append(',').append(m.incoming ? 1 : 0);
            if (m.outgoing && m.id > 0) {
                sig.append(',').append(DeliveryReceiver.getState(
                        this, m.isMms ? -m.id : m.id));
            }
        }
        if (sig.toString().equals(lastRenderSignature) && tid == renderedThreadId) {
            if (search.searchJumpPending && search.activeHit >= 0
                    && search.activeHit < search.searchHits.size()) {
                search.searchJumpPending = false;
                scrollToMsgRow(search.searchHits.get(search.activeHit).msgIndex);
            }
            return;
        }
        lastRenderSignature = sig.toString();
        boolean forceBottom = tid != renderedThreadId;
        renderedThreadId = tid;
        boolean wasAtBottom = stickToBottom;
        int[] anchor = captureAnchor();
        media.stopPlayback();
        media.stopVideoPlayback();
        // Budujemy listę wierszy okna paginacji; widoki dymków
        // tworzy adapter dopiero dla widocznych pozycji.
        rows.clear();
        msgItemPositions.clear();
        separatorItemPos = -1;
        if (msgs.isEmpty()) {
            rows.add(new Row(Row.EMPTY, -1, "", 0, -9000000004L));
        } else {
            if (Pagination.hasOlder(windowStart)) {
                rows.add(new Row(Row.PAGE_OLDER, -1, "",
                        Pagination.olderCount(windowStart), -9000000001L));
            }
            String lastDay = "";
            long[] sepInfo = newSeparatorByThread.get(tid);
            for (int msgIndex = windowStart; msgIndex < windowEnd; msgIndex++) {
                Msg m = msgs.get(msgIndex);
                String day = Util.formatDayLabel(m.date);
                if (!day.equals(lastDay)) {
                    lastDay = day;
                    rows.add(new Row(Row.DAY, -1, day, 0,
                            -8000000000L - (m.date / 86400000L)));
                }
                if (sepInfo != null && (m.isMms ? -m.id : m.id) == sepInfo[0]) {
                    separatorItemPos = rows.size();
                    rows.add(new Row(Row.SEPARATOR, -1, "",
                            (int) sepInfo[1], -9000000003L));
                }
                msgItemPositions.add(rows.size());
                rows.add(new Row(Row.MSG, msgIndex, "", 0,
                        m.isMms ? -2L * m.id - 1 : 2L * m.id));
            }
            if (Pagination.hasNewer(windowEnd, msgs.size())) {
                rows.add(new Row(Row.PAGE_NEWER, -1, "",
                        Pagination.newerCount(windowEnd, msgs.size()), -9000000002L));
            }
        }
        if (messagesAdapter != null) messagesAdapter.notifyDataSetChanged();
        if (suppressRenderScroll) {
            // expandOlder/expandNewer same odtwarzają kotwicę.
            suppressRenderScroll = false;
        } else if (search.searchJumpPending && search.activeHit >= 0
                && search.activeHit < search.searchHits.size()) {
            search.searchJumpPending = false;
            final int hitMsg = search.searchHits.get(search.activeHit).msgIndex;
            scroll.post(() -> scrollToMsgRow(hitMsg));
        } else if (forceBottom || wasAtBottom) {
            stickToBottom = true;
            jumpToBottom();
        } else if (anchor[0] >= 0) {
            // Użytkownik czyta historię — zachowaj pozycję po odświeżeniu.
            scroll.post(() -> {
                restoreAnchor(anchor[0], anchor[1]);
                updateScrollDownButton();
                updateNewMessagesButton();
            });
        }
        scroll.post(this::updateNewMessagesButton);
    }

    /** Separator dnia (etykieta daty nad pierwszą wiadomością dnia). */
    private View daySeparator(String day) {
        TextView sep = new TextView(this);
        sep.setText(day);
        sep.setTextSize(12);
        sep.setTextColor(Ui.muted(this));
        sep.setGravity(Gravity.CENTER);
        sep.setBackground(Ui.rounded(this, Ui.surfaceVariant(this), 16));
        sep.setPadding(Util.dp(this, 10), Util.dp(this, 2),
                Util.dp(this, 10), Util.dp(this, 2));
        LinearLayout sepRow = new LinearLayout(this);
        sepRow.setGravity(Gravity.CENTER);
        sepRow.setPadding(0, Util.dp(this, 8), 0, Util.dp(this, 4));
        sepRow.addView(sep);
        return sepRow;
    }

    /** Adapter RecyclerView historii rozmowy (wiersze z listy rows). */
    private class ConversationAdapter
            extends RecyclerView.Adapter<RowHolder> {
        ConversationAdapter() {
            setHasStableIds(true);
        }

        @Override public int getItemCount() { return rows.size(); }

        @Override public long getItemId(int pos) { return rows.get(pos).stableId; }

        @Override public int getItemViewType(int pos) { return rows.get(pos).type; }

        @Override public RowHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            return new RowHolder();
        }

        @Override public void onBindViewHolder(RowHolder holder, int pos) {
            Row row = rows.get(pos);
            View view;
            switch (row.type) {
                case Row.PAGE_OLDER:
                    view = pageButton(
                            getString(R.string.conv_older_messages, row.count),
                            "Pokaż starsze wiadomości. Poza widokiem jest jeszcze "
                                    + row.count + " wiadomości.",
                            ConversationActivity.this::expandOlder);
                    break;
                case Row.PAGE_NEWER:
                    view = pageButton(
                            getString(R.string.conv_newer_messages, row.count),
                            "Pokaż nowsze wiadomości. Poza widokiem jest jeszcze "
                                    + row.count + " wiadomości.",
                            ConversationActivity.this::expandNewer);
                    break;
                case Row.DAY:
                    view = daySeparator(row.day);
                    break;
                case Row.SEPARATOR:
                    view = newMessagesSeparator(row.count);
                    break;
                case Row.MSG:
                    view = buildMessageRow(row.msgIndex);
                    break;
                case Row.EMPTY:
                default: {
                    TextView empty = new TextView(ConversationActivity.this);
                    empty.setText("Brak wiadomości w tej rozmowie.");
                    empty.setTextColor(Ui.muted(ConversationActivity.this));
                    empty.setGravity(Gravity.CENTER);
                    view = empty;
                    break;
                }
            }
            Ui.applyFont(ConversationActivity.this, view);
            // Animacja pojawienia się tylko najnowszego dymka
            // (v0.31.0) — przewijanie historii bez animacji.
            if (row.type == Row.MSG && pos == rows.size() - 1
                    && System.currentTimeMillis()
                            - currentMsgs.get(row.msgIndex).date < 15000) {
                Ui.animateBubble(view);
            }
            holder.box.removeAllViews();
            holder.box.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private class RowHolder extends RecyclerView.ViewHolder {
        final FrameLayout box;

        RowHolder() {
            super(new FrameLayout(ConversationActivity.this));
            box = (FrameLayout) itemView;
            box.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    /**
     * Wiersz jednej wiadomości (dymek z mediami, tekstem i godziną).
     * Kod przeniesiony bez zmian z dawnego render() opartego
     * o ScrollView; budowany przez adapter dla widocznych pozycji.
     */
    private View buildMessageRow(int msgIndex) {
        Msg m = currentMsgs.get(msgIndex);
        LinearLayout bubble = new LinearLayout(this);
        bubble.setOrientation(LinearLayout.VERTICAL);
        boolean styled = Ui.style(this) != Prefs.STYLE_CLASSIC;
        bubble.setPadding(Util.dp(this, styled ? 13 : 11),
                Ui.pad(this, styled ? 9 : 8),
                Util.dp(this, styled ? 11 : 10), Ui.pad(this, 5));
        // Dymki wg stylu: klasyczny delikatne zaokrąglenie,
        // Soft UI miękkie.
        bubble.setBackground(Ui.bubbleBg(this,
                m.outgoing ? Ui.bubbleOutFor(this, menus.convColor) : Ui.bubbleIn(this)));
        Ui.applyShadow(this, bubble, Ui.elevationDp(this));
        final Msg msgRef = m;
        bubble.setOnLongClickListener(v -> {
            bubbles.showMessageMenu(msgRef);
            return true;
        });

        boolean shownImage = !m.images.isEmpty();
        for (int imgIndex = 0; imgIndex < m.images.size(); imgIndex++) {
            final Uri imageUri = m.images.get(imgIndex);
            final String imageMime = imgIndex < m.imageMimes.size()
                    ? m.imageMimes.get(imgIndex) : "";
            final boolean maybeAnimated =
                    AnimatedImages.maybeAnimatedMime(imageMime);
            FrameLayout imageBox = new FrameLayout(this);
            AnimatedImages.AnimImageView iv =
                    new AnimatedImages.AnimImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.rounded(this, Ui.surfaceVariant(this), 12));
            iv.setTag(imageUri.toString());
            iv.setContentDescription(maybeAnimated
                    ? "Animowany obraz MMS. Dotknij, aby zobaczyć "
                            + "na pełnym ekranie, udostępnić albo zapisać."
                    : "Zdjęcie MMS. Dotknij, aby zobaczyć "
                            + "na pełnym ekranie, udostępnić albo zapisać do galerii.");
            iv.setOnClickListener(v -> {
                Intent intent = new Intent(this, PhotoViewerActivity.class);
                intent.putExtra("image_uri", imageUri.toString());
                intent.putExtra("title", titleView == null
                        ? "Zdjęcie MMS"
                        : "Zdjęcie MMS · " + titleView.getText().toString());
                startActivity(intent);
            });
            iv.setOnLongClickListener(v -> {
                bubbles.showMessageMenu(msgRef);
                return true;
            });
            int iw = Util.dp(this, 260);
            int ih = Util.dp(this, 180);
            imageBox.addView(iv, new FrameLayout.LayoutParams(iw, ih));
            if (maybeAnimated) {
                TextView badge = new TextView(this);
                badge.setText("image/webp".equals(imageMime) ? "WEBP" : "GIF");
                badge.setTextSize(11);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setTextColor(android.graphics.Color.WHITE);
                badge.setGravity(Gravity.CENTER);
                badge.setPadding(Util.dp(this, 7), Util.dp(this, 2),
                        Util.dp(this, 7), Util.dp(this, 2));
                badge.setBackground(Ui.rounded(this,
                        android.graphics.Color.argb(170, 0, 0, 0), 10));
                FrameLayout.LayoutParams badgeLp =
                        new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                Gravity.BOTTOM | Gravity.START);
                badgeLp.setMargins(Util.dp(this, 8), 0, 0, Util.dp(this, 8));
                imageBox.addView(badge, badgeLp);
            }
            bubble.addView(imageBox, new LinearLayout.LayoutParams(iw, ih));
            // Dekodowanie poza wątkiem UI (v0.32.0): przewijanie
            // historii ze zdjęciami/GIF-ami nie szarpie, a placeholder
            // ma stały rozmiar, więc dymek nie zmienia wysokości.
            final int maxPx = Util.dp(this, 260);
            new Thread(() -> {
                android.graphics.drawable.Drawable drawable = null;
                Bitmap bmp = null;
                if (maybeAnimated && Ui.animationsEnabled(this)) {
                    drawable = AnimatedImages.decode(this, imageUri, maxPx);
                    if (drawable != null
                            && !AnimatedImages.isAnimatedDrawable(drawable)) {
                        drawable = null;
                    }
                }
                if (drawable == null) {
                    bmp = decodeSampled(imageUri, maxPx);
                }
                final android.graphics.drawable.Drawable readyDrawable = drawable;
                final Bitmap readyBmp = bmp;
                runOnUiThread(() -> {
                    if (!imageUri.toString().equals(iv.getTag())) return;
                    if (readyDrawable != null) {
                        iv.setImageDrawable(readyDrawable);
                    } else if (readyBmp != null) {
                        iv.setImageBitmap(readyBmp);
                    }
                });
            }).start();
        }
        for (FilePart file : m.files) {
            bubble.addView(fileChip(file, msgRef));
        }
        for (Uri audio : m.audios) {
            bubble.addView(media.audioPlayerRow(audio));
        }
        for (Uri video : m.videos) {
            bubble.addView(media.videoPlayerView(video));
        }
        if (m.isMms && m.incoming && !shownImage && m.audios.isEmpty()
                && m.videos.isEmpty() && m.files.isEmpty()
                && "(wiadomość MMS)".equals(m.text)) {
            if (MmsManager.hasPendingFrom(this, address)) {
                TextView download = new TextView(this);
                download.setText("📷  Pobierz MMS");
                download.setTextSize(15);
                download.setTextColor(Palette.onAccent(Ui.accentFor(this, menus.convColor)));
                download.setGravity(Gravity.CENTER);
                download.setMinHeight(Util.dp(this, 48));
                download.setPadding(Util.dp(this, 14), Util.dp(this, 8),
                        Util.dp(this, 14), Util.dp(this, 8));
                download.setBackground(Ui.rounded(this, Ui.accentFor(this, menus.convColor), 20));
                download.setContentDescription("Pobierz MMS");
                download.setOnClickListener(v -> {
                    int started = MmsManager.downloadPendingFrom(this, address);
                    Toast.makeText(this, started > 0
                                    ? "Pobieranie MMS rozpoczęte…"
                                    : MmsManager.isDownloadingFrom(this, address)
                                            ? "Pobieranie MMS już trwa…"
                                            : "Nie udało się rozpocząć pobierania MMS.",
                            Toast.LENGTH_LONG).show();
                    scroll.postDelayed(this::loadMessages, 1500);
                });
                bubble.addView(download);
            } else {
                TextView hint = new TextView(this);
                hint.setText("MMS bez pobranej treści. Jeśli właśnie przyszedł, "
                        + "poczekaj chwilę — rozmowa odświeży się sama.");
                hint.setTextSize(13);
                hint.setTextColor(Ui.muted(this));
                bubble.addView(hint);
            }
        }
        if (!m.text.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText(bubbles.linkify(m.text, msgIndex));
            // Najpierw zaznaczalność, potem własna obsługa kliknięć:
            // odwrotna kolejność nadpisywała klikanie linków.
            tv.setTextIsSelectable(true);
            tv.setMovementMethod(new ConversationBubbles.BubbleMovementMethod());
            tv.setHighlightColor(android.graphics.Color.TRANSPARENT);
            tv.setTextSize(Prefs.messageTextSize(this));
            tv.setTextColor(Ui.text(this));
            // Duże ekrany / składane: dymek nie rozciąga się na całą
            // szerokość; przy dużej czcionce systemowej jest szerszy.
            int widthDp = getResources().getConfiguration().screenWidthDp;
            tv.setMaxWidth(Util.dp(this, ScalingLogic.bubbleMaxWidthDp(
                    widthDp, Ui.fontScale(this))));
            tv.setOnLongClickListener(v -> {
                bubbles.showMessageMenu(msgRef);
                return true;
            });
            bubble.addView(tv);
            bubbles.addLinkPreview(bubble, m);
            bubbles.addBubbleExtras(bubble, m);
        }
        TextView time = new TextView(this);
        String status = "";
        if (m.outgoing && m.id > 0) {
            // Stany MMS zapisujemy pod ujemnym id, by nie kolidowały z SMS.
            status = DeliveryReceiver.label(this,
                    DeliveryReceiver.getEffectiveState(
                            this, m.isMms ? -m.id : m.id, m.date));
        }
        time.setText(Util.formatTime(m.date)
                + (m.isMms ? " · MMS" : "") + status);
        time.setTextSize(11);
        time.setTextColor(Ui.muted(this));
        time.setGravity(Gravity.END);
        bubble.addView(time);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(m.outgoing ? Gravity.END : Gravity.START);
        row.setPadding(Util.dp(this, m.outgoing ? 48 : 0), Util.dp(this, 1),
                Util.dp(this, m.outgoing ? 0 : 48), Util.dp(this, 1));
        row.addView(bubble, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    // ------------------------------------------------------------------
    // Separator „Nowe wiadomości” i wyszukiwarka w rozmowie
    // ------------------------------------------------------------------

    /** Zapisuje separator dla wątku na podstawie nieprzeczytanych przy wejściu. */
    private void captureSeparator(long tid, List<Msg> msgs) {
        boolean[] outgoing = new boolean[msgs.size()];
        boolean[] read = new boolean[msgs.size()];
        for (int i = 0; i < msgs.size(); i++) {
            outgoing[i] = !msgs.get(i).incoming;
            read[i] = msgs.get(i).read;
        }
        int first = ThreadSearch.firstUnreadIncoming(outgoing, read);
        if (first < 0) {
            newSeparatorByThread.remove(tid);
        } else {
            Msg m = msgs.get(first);
            newSeparatorByThread.put(tid, new long[]{
                    m.isMms ? -m.id : m.id,
                    ThreadSearch.countUnreadIncoming(outgoing, read)});
        }
    }

    /** Linia z etykietą „Nowe wiadomości · N” w kolorze akcentu. */
    private View newMessagesSeparator(int count) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Util.dp(this, 8), 0, Util.dp(this, 6));
        row.setContentDescription(ThreadSearch.separatorLabel(count)
                + ". Poniżej są wiadomości, których jeszcze nie czytałeś.");
        View lineL = new View(this);
        lineL.setBackgroundColor(Ui.accent(this));
        row.addView(lineL, new LinearLayout.LayoutParams(0, Util.dp(this, 2), 1f));
        TextView label = new TextView(this);
        label.setText(getString(R.string.conv_new_messages, count));
        label.setTextSize(12.5f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextColor(Ui.onAccent(this));
        label.setGravity(Gravity.CENTER);
        label.setBackground(Ui.rounded(this, Ui.accent(this), 14));
        label.setPadding(Util.dp(this, 10), Util.dp(this, 3),
                Util.dp(this, 10), Util.dp(this, 3));
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.leftMargin = Util.dp(this, 8);
        labelLp.rightMargin = Util.dp(this, 8);
        row.addView(label, labelLp);
        View lineR = new View(this);
        lineR.setBackgroundColor(Ui.accent(this));
        row.addView(lineR, new LinearLayout.LayoutParams(0, Util.dp(this, 2), 1f));
        return row;
    }

    /** Przycisk „Nowe ↑” widać tylko, gdy separator jest nad widokiem. */
    void updateNewMessagesButton() {
        if (newMessagesButton == null || layoutManager == null) return;
        boolean show = false;
        if (separatorItemPos >= 0) {
            int first = layoutManager.findFirstVisibleItemPosition();
            if (separatorItemPos < first) {
                show = true;
            } else if (separatorItemPos == first) {
                View child = layoutManager.findViewByPosition(first);
                show = child != null
                        && child.getBottom() < Util.dp(this, 8);
            }
        }
        newMessagesButton.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void scrollToSeparator() {
        if (separatorItemPos < 0 || layoutManager == null) return;
        stickToBottom = false;
        layoutManager.scrollToPositionWithOffset(
                separatorItemPos, Util.dp(this, 72));
        scroll.post(() -> {
            updateScrollDownButton();
            updateNewMessagesButton();
        });
    }

    /** Natychmiastowy skok do wiersza wiadomości (bez animowanego szarpania). */
    private void scrollToMsgRow(int msgIndex) {
        if (msgIndex < 0 || msgIndex >= currentMsgs.size()) return;
        if (msgIndex < windowStart || msgIndex >= windowEnd) {
            // Trafienie poza oknem paginacji: przesuń okno i spróbuj ponownie.
            int[] window = Pagination.ensureVisible(
                    windowStart, windowEnd, currentMsgs.size(), msgIndex);
            windowStart = window[0];
            windowEnd = window[1];
            render(currentMsgs, threadId);
            scroll.post(() -> scrollToMsgRow(msgIndex));
            return;
        }
        int rowIndex = msgIndex - windowStart;
        if (rowIndex < 0 || rowIndex >= msgItemPositions.size()) return;
        layoutManager.scrollToPositionWithOffset(
                msgItemPositions.get(rowIndex), Util.dp(this, 96));
        scroll.post(() -> {
            stickToBottom = isExactlyAtBottom();
            updateScrollDownButton();
            updateNewMessagesButton();
        });
    }

    @Override
    public void onBackPressed() {
        if (search.searchOpen) {
            search.closeSearch(true);
            return;
        }
        if (focusHighlight) {
            clearFocusHighlight();
            return;
        }
        super.onBackPressed();
    }

    private void clearFocusHighlight() {
        focusHighlight = false;
        search.searchQuery = "";
        search.searchHits = new ArrayList<>();
        search.activeHit = -1;
        render(currentMsgs, threadId);
    }

    /** Chip załącznika generycznego MMS: otwiera plik inną aplikacją. */
    private View fileChip(final FilePart file, final Msg msgRef) {
        TextView chip = new TextView(this);
        String label = AttachmentLogic.displayLabel(file.mime, file.name);
        chip.setText("📎  " + label
                + (file.name.isEmpty() ? "" : "\n" + file.name));
        chip.setTextSize(14);
        chip.setTextColor(Ui.text(this));
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setMinHeight(Util.dp(this, 52));
        chip.setPadding(Util.dp(this, 14), Util.dp(this, 8),
                Util.dp(this, 14), Util.dp(this, 8));
        chip.setBackground(Ui.ripple(this, Ui.surfaceVariant(this), 14));
        chip.setContentDescription("Załącznik MMS: " + label
                + ". Dotknij, aby otworzyć.");
        chip.setOnClickListener(v -> openFilePart(file));
        chip.setOnLongClickListener(v -> {
            bubbles.showMessageMenu(msgRef);
            return true;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 4);
        chip.setLayoutParams(lp);
        return chip;
    }

    /** Kopiuje część MMS do cache i otwiera ją z grantem URI. */
    private void openFilePart(final FilePart file) {
        new Thread(() -> {
            try {
                String ext = AttachmentLogic.extensionForMime(file.mime);
                String name = AttachmentLogic.sanitizeFileName(
                        file.name, file.mime);
                if (name == null || name.isEmpty()) {
                    name = "zalacznik" + (ext.isEmpty() ? "" : "." + ext);
                }
                java.io.File outFile = new java.io.File(
                        MmsFileProvider.mmsDir(this), name);
                try (InputStream in = getContentResolver()
                        .openInputStream(file.uri);
                     java.io.OutputStream out =
                             new java.io.FileOutputStream(outFile)) {
                    if (in == null) throw new Exception("brak pliku");
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                Uri shareUri = MmsFileProvider.uriForFile(outFile);
                runOnUiThread(() -> {
                    Intent view = new Intent(Intent.ACTION_VIEW);
                    view.setDataAndType(shareUri,
                            file.mime.isEmpty() ? "*/*" : file.mime);
                    view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    view.setClipData(android.content.ClipData.newUri(
                            getContentResolver(), "Załącznik MMS", shareUri));
                    try {
                        startActivity(Intent.createChooser(view,
                                "Otwórz załącznik"));
                    } catch (Exception e) {
                        Toast.makeText(this,
                                "Brak aplikacji do otwarcia tego pliku.",
                                Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Nie udało się otworzyć załącznika.",
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    Bitmap decodeSampled(Uri uri, int maxWidth) {
        String cacheKey = uri + "@" + maxWidth;
        Bitmap cached = THUMB_CACHE.get(cacheKey);
        if (cached != null && !cached.isRecycled()) return cached;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) return null;
            BitmapFactory.decodeStream(in, null, bounds);
            in.close();
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxWidth && sample < 32) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            in = getContentResolver().openInputStream(uri);
            if (in == null) return null;
            Bitmap bmp = BitmapFactory.decodeStream(in, null, opts);
            in.close();
            if (bmp != null) THUMB_CACHE.put(cacheKey, bmp);
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }
}
