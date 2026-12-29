package pl.piotr.wiadomosci;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.database.Cursor;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.UnderlineSpan;
import android.provider.Telephony;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ProgressBar;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.media.MediaMetadataRetriever;
import android.Manifest;
import android.content.pm.PackageManager;
import java.io.File;
import java.nio.file.Files;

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
        String text = "";
        List<Uri> images = new ArrayList<>();
        List<Uri> audios = new ArrayList<>();
        List<Uri> videos = new ArrayList<>();
        boolean isMms;
        boolean read = true;
    }

    private long threadId;
    private String address = "";
    private LinearLayout messagesBox;
    private ScrollView scroll;
    private EditText input;
    private TextView titleView;
    private TextView subView;
    private TextView avatarView;
    private TextView counterView;
    private LinearLayout attachPreviewBox;
    private Uri pendingImage;
    private Uri pendingVideo;
    private Uri pendingFile;
    private VideoTranscoder.Info pendingVideoInfo;
    // Jakość MMS tej jednej wiadomości (start: ustawienie globalne).
    private int pendingQuality = MmsQuality.DEFAULT;
    private long pendingImageEstimate = -1; // bajty po kompresji, -1 = liczenie
    private int voiceQuality = MmsQuality.DEFAULT;
    private java.io.File cameraVideoFile;
    private boolean initialized = false;
    private Bundle savedState;
    // Karty rozmów jak w przeglądarce
    private final List<Tabs.Tab> tabs = new ArrayList<>();
    private int activeTab = 0;
    private boolean tabsEnabled = true;
    private LinearLayout tabsBar;
    private HorizontalScrollView tabsScroll;
    private final Map<String, Integer> unreadByTab = new HashMap<>();
    private static final int REQ_PICK_IMAGE = 601;
    private static final int REQ_RECORD_AUDIO = 602;
    private static final int REQ_PICK_VIDEO = 603;
    private static final int REQ_RECORD_VIDEO = 604;
    private static final int REQ_EXPORT_TXT = 605;
    private static final int REQ_EXPORT_PDF = 606;
    private static final int REQ_PICK_FILE = 608;
    // Wygląd tej rozmowy (kolor + tło), szablony i eksport (v0.13.0).
    private LinearLayout headerView;
    private TextView backView;
    private TextView searchIconView;
    private TextView menuIconView;
    private TextView sendButton;
    private ChatBackground.BackgroundView chatBgView;
    private HorizontalScrollView templatesScroll;
    private LinearLayout templatesBar;
    private int convColor = ThreadAppearanceLogic.COLOR_DEFAULT;
    private boolean openExportPending = false;
    // Przewijanie: rozmowa otwiera się na najnowszej wiadomości i trzyma
    // dół tylko, dopóki użytkownik sam nie przewinie w górę.
    private boolean stickToBottom = true;
    private long renderedThreadId = Long.MIN_VALUE;
    // Anty-szarpanie: co najwyżej jeden zaplanowany skok na dół naraz,
    // a identyczne odświeżenia (obserwator bazy) nie budują listy od nowa.
    private boolean jumpScheduled = false;
    private String lastRenderSignature = "";
    private final Handler loadHandler = new Handler(Looper.getMainLooper());
    private final Runnable loadRunnable = this::loadMessages;
    private TextView scrollDownButton;
    private FrameLayout scrollFrame;
    private static final LruCache<String, Bitmap> THUMB_CACHE =
            new LruCache<String, Bitmap>(8 * 1024 * 1024) {
                @Override protected int sizeOf(String key, Bitmap bmp) {
                    return bmp.getByteCount();
                }
            };
    // Wiadomości głosowe
    private LinearLayout voiceBox;
    private MediaRecorder recorder;
    private File voiceFile;
    private long voiceStartedAt;
    private long voiceDurationMs;
    private boolean voiceRecording;
    private final Handler voiceHandler = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private Uri playingUri;
    private TextView playingButton;
    private ProgressBar playingBar;
    private TextView playingTime;
    private final Runnable voiceTick = new Runnable() {
        @Override public void run() {
            if (voiceRecording) {
                long elapsed = System.currentTimeMillis() - voiceStartedAt;
                showRecordingBar(elapsed);
                if (elapsed >= MmsQuality.voiceMaxDurationMs(voiceQuality)) stopRecording();
                else voiceHandler.postDelayed(this, 250);
            }
        }
    };
    // Odtwarzacz wideo w dymku (jeden naraz).
    private android.widget.VideoView playingVideoView;
    private TextView playingVideoButton;
    private ImageView playingVideoThumb;
    private Uri playingVideoUri;
    private final Runnable playTick = new Runnable() {
        @Override public void run() {
            if (player != null && playingBar != null) {
                try {
                    int dur = Math.max(1, player.getDuration());
                    int pos = player.getCurrentPosition();
                    playingBar.setProgress((int) (1000L * pos / dur));
                    if (playingTime != null) {
                        playingTime.setText(formatDuration(pos) + " / "
                                + formatDuration(dur));
                    }
                } catch (Exception ignored) {}
                voiceHandler.postDelayed(this, 200);
            }
        }
    };
    private ContentObserver messageObserver;
    // Separator „Nowe wiadomości”: przechwycony przy wejściu w rozmowę,
    // zanim wiadomości zostaną oznaczone jako przeczytane. Klucz: threadId,
    // wartość: {klucz wiadomości (SMS id / MMS -id), liczba nowych}.
    private final Map<Long, long[]> newSeparatorByThread = new HashMap<>();
    private long captureSeparatorForThread = Long.MIN_VALUE;
    private View separatorView;
    private TextView newMessagesButton;
    // Wyszukiwarka w rozmowie
    private LinearLayout searchBar;
    private EditText searchInput;
    private TextView searchCounter;
    private TextView searchPrev;
    private TextView searchNext;
    private boolean searchOpen = false;
    private String searchQuery = "";
    private List<ThreadSearch.Hit> searchHits = new ArrayList<>();
    private int activeHit = -1;
    private int scrollBeforeSearch = 0;
    private boolean searchJumpPending = false;
    private List<Msg> currentMsgs = new ArrayList<>();
    private final List<View> msgRows = new ArrayList<>();
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private final Runnable searchRunnable = this::applySearchQuery;
    // Paginacja długich rozmów: renderujemy tylko okno [windowStart, windowEnd)
    // z pełnej listy currentMsgs (wyszukiwarka widzi całą historię).
    private int windowStart = 0;
    private int windowEnd = 0;
    private boolean windowInitialized = false;
    private int[] windowBeforeSearch = null;
    private boolean userScrolled = false;
    private long lastExpandAt = 0;
    // Skok do wiadomości z wyszukiwarki globalnej (podświetlenie bez paska szukania).
    private long pendingFocusMsgId = -1;
    private boolean pendingFocusIsMms = false;
    private String pendingFocusQuery = "";
    private boolean focusHighlight = false;
    // Wysyłka z opóźnieniem: pasek „Wysyłanie… Cofnij”.
    private LinearLayout sendBar;
    private TextView sendBarLabel;
    private final Handler sendHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingSendRunnable;
    private String pendingSendBody = "";
    private Uri pendingSendImage;
    private Uri pendingSendVideo;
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
        if (pendingImage != null) out.putString("pending_image", pendingImage.toString());
        if (pendingVideo != null) out.putString("pending_video", pendingVideo.toString());
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Odśwież statusy doręczenia po powrocie na ekran.
        if (initialized) {
            buildTemplatesBar();
            applyConversationAppearance(false);
            loadMessages();
            refreshUnreadBadges();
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
        if (messageObserver != null) {
            try { getContentResolver().unregisterContentObserver(messageObserver); }
            catch (Exception ignored) {}
            messageObserver = null;
        }
        loadHandler.removeCallbacks(loadRunnable);
        flushPendingSend();
        stopPlayback();
        stopVideoPlayback();
        if (voiceRecording) cancelRecording();
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveCurrentDraft();
        stopPlayback();
        stopVideoPlayback();
        if (voiceRecording) cancelRecording();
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
        if (openExportPending) {
            openExportPending = false;
            showExportMenu();
        }
    }

    /** Wiadomość do pokazania z wyszukiwarki globalnej (jeśli podana). */
    private void captureFocusExtras(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra("open_export", false)) {
            openExportPending = true;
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
            attachImage(data.getData());
        }
        if (requestCode == REQ_PICK_VIDEO && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            attachVideo(data.getData());
        }
        if (requestCode == REQ_PICK_FILE && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            pendingFile = data.getData();
            pendingImage = null;
            pendingVideo = null;
            pendingVideoInfo = null;
            pendingQuality = Prefs.mmsQuality(this);
            showAttachPreview();
        }
        if ((requestCode == REQ_EXPORT_TXT || requestCode == REQ_EXPORT_PDF)
                && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            exportConversationTo(data.getData(),
                    requestCode == REQ_EXPORT_PDF);
        }
        if (requestCode == REQ_RECORD_VIDEO) {
            if (resultCode == RESULT_OK && cameraVideoFile != null
                    && cameraVideoFile.exists() && cameraVideoFile.length() > 0) {
                attachVideo(Uri.fromFile(cameraVideoFile));
            } else {
                if (cameraVideoFile != null) cameraVideoFile.delete();
                cameraVideoFile = null;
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
                startRecording();
            } else {
                Toast.makeText(this,
                        "Bez dostępu do mikrofonu nie da się nagrać wiadomości "
                                + "głosowej. Reszta aplikacji działa normalnie.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    /** Menu załącznika MMS: zdjęcie, wideo z galerii albo nagranie kamerą. */
    private void showAttachMenu() {
        String[] options = {"📷 Zdjęcie z galerii", "🎬 Wideo z galerii",
                "📹 Nagraj wideo kamerą", "📎 Plik (PDF, vCard, TXT, CSV, ZIP)"};
        Ui.dialog(this)
                .setTitle("Załącz do MMS")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) pickImage();
                    else if (which == 1) pickVideo();
                    else if (which == 2) recordVideo();
                    else pickFile();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void pickImage() {
        // Photo Picker systemowy (Android 13+), bez uprawnienia do zdjęć;
        // na starszych wersjach klasyczny wybór pliku.
        try {
            startActivityForResult(Intent.createChooser(
                    VideoUi.pickImageIntent(), "Wybierz zdjęcie MMS"),
                    REQ_PICK_IMAGE);
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się otworzyć wyboru zdjęcia.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void pickVideo() {
        try {
            startActivityForResult(Intent.createChooser(
                    VideoUi.pickVideoIntent(), "Wybierz wideo MMS"),
                    REQ_PICK_VIDEO);
        } catch (Exception e) {
            // Photo Picker bez wideo na tym telefonie: klasyczny wybór pliku.
            try {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("video/*");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(Intent.createChooser(i,
                        "Wybierz wideo MMS"), REQ_PICK_VIDEO);
            } catch (Exception e2) {
                Toast.makeText(this, "Nie udało się otworzyć wyboru wideo.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void recordVideo() {
        // Nagrywa aplikacja aparatu (intent), bez uprawnienia CAMERA.
        cameraVideoFile = VideoUi.cameraOutputFile(this);
        try {
            startActivityForResult(
                    VideoUi.recordVideoIntent(this, cameraVideoFile),
                    REQ_RECORD_VIDEO);
        } catch (Exception e) {
            cameraVideoFile = null;
            Toast.makeText(this,
                    "Nie udało się otworzyć aparatu do nagrania wideo.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void pickFile() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                    "application/pdf", "text/x-vcard", "text/vcard",
                    "text/plain", "text/csv", "application/zip"});
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(i,
                    "Wybierz plik MMS"), REQ_PICK_FILE);
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się otworzyć wyboru pliku.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Załącza zdjęcie: podgląd + szacowany rozmiar po kompresji. */
    private void attachImage(final Uri uri) {
        pendingImage = uri;
        pendingVideo = null;
        pendingFile = null;
        pendingVideoInfo = null;
        pendingQuality = Prefs.mmsQuality(this);
        pendingImageEstimate = -1;
        showAttachPreview();
        estimatePendingImage();
    }

    /** Liczy w tle rozmiar zdjęcia po kompresji w wybranej jakości. */
    private void estimatePendingImage() {
        final Uri uri = pendingImage;
        final int quality = pendingQuality;
        if (uri == null) return;
        pendingImageEstimate = -1;
        new Thread(() -> {
            long size;
            try {
                size = MmsManager.compressImage(this, uri, quality,
                        input == null ? "" : input.getText().toString()).length;
            } catch (Exception e) {
                size = -2;
            }
            final long result = size;
            runOnUiThread(() -> {
                if (!uri.equals(pendingImage) || quality != pendingQuality) return;
                pendingImageEstimate = result;
                showAttachPreview();
            });
        }).start();
    }

    /** Szybka zmiana jakości MMS tylko dla tej jednej wiadomości. */
    private void showPendingQualityDialog() {
        String[] options = new String[MmsQuality.NAMES.length];
        for (int i = 0; i < options.length; i++) {
            options[i] = MmsQuality.DESCRIPTIONS[i];
        }
        Ui.dialog(this)
                .setTitle("Jakość MMS tej wiadomości")
                .setSingleChoiceItems(options, pendingQuality,
                        (dialog, which) -> {
                            dialog.dismiss();
                            if (which == pendingQuality) return;
                            pendingQuality = which;
                            if (pendingImage != null) {
                                pendingImageEstimate = -1;
                                showAttachPreview();
                                estimatePendingImage();
                            } else if (pendingVideo != null) {
                                reattachVideoWithQuality();
                            } else {
                                showAttachPreview();
                            }
                        })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    /** Ponowny plan kompresji wideo po zmianie jakości tej wiadomości. */
    private void reattachVideoWithQuality() {
        final Uri uri = pendingVideo;
        final int quality = pendingQuality;
        pendingVideoInfo = null;
        showAttachPreview();
        new Thread(() -> {
            try {
                VideoTranscoder.Info info =
                        VideoTranscoder.probe(this, uri, quality);
                runOnUiThread(() -> {
                    if (!uri.equals(pendingVideo)
                            || quality != pendingQuality) return;
                    pendingVideoInfo = info;
                    showAttachPreview();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /** Załącza wideo: podgląd + sprawdzenie metadanych i planu kompresji. */
    private void attachVideo(final Uri uri) {
        pendingVideo = uri;
        pendingImage = null;
        pendingFile = null;
        pendingVideoInfo = null;
        pendingQuality = Prefs.mmsQuality(this);
        showAttachPreview();
        new Thread(() -> {
            try {
                VideoTranscoder.Info info =
                        VideoTranscoder.probe(this, uri, pendingQuality);
                runOnUiThread(() -> {
                    if (!uri.equals(pendingVideo)) return;
                    pendingVideoInfo = info;
                    showAttachPreview();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (!uri.equals(pendingVideo)) return;
                    pendingVideo = null;
                    pendingVideoInfo = null;
                    showAttachPreview();
                    Toast.makeText(this, e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void clearAttachment() {
        pendingImage = null;
        pendingVideo = null;
        pendingFile = null;
        pendingVideoInfo = null;
        pendingImageEstimate = -1;
        if (cameraVideoFile != null) {
            cameraVideoFile.delete();
            cameraVideoFile = null;
        }
        showAttachPreview();
    }

    private void showAttachPreview() {
        if (attachPreviewBox == null) return;
        attachPreviewBox.removeAllViews();
        if (pendingImage == null && pendingVideo == null && pendingFile == null) {
            attachPreviewBox.setVisibility(View.GONE);
            return;
        }
        attachPreviewBox.setVisibility(View.VISIBLE);
        if (pendingVideo != null) {
            final Uri video = pendingVideo;
            FrameLayout thumbBox = new FrameLayout(this);
            ImageView iv = VideoUi.thumbnailView(this, video, 96, 64);
            iv.setContentDescription("Podgląd załączonego wideo. "
                    + "Kliknij, aby odtworzyć na pełnym ekranie.");
            thumbBox.addView(iv);
            TextView play = new TextView(this);
            play.setText("▶");
            play.setTextSize(20);
            play.setTextColor(Color.WHITE);
            play.setGravity(Gravity.CENTER);
            play.setBackground(Ui.oval(Color.argb(140, 0, 0, 0)));
            play.setMinWidth(Util.dp(this, 48));
            play.setMinHeight(Util.dp(this, 48));
            play.setContentDescription("Odtwórz załączone wideo");
            thumbBox.addView(play, new FrameLayout.LayoutParams(
                    Util.dp(this, 48), Util.dp(this, 48), Gravity.CENTER));
            thumbBox.setOnClickListener(v ->
                    VideoUi.showFullscreen(this, video, "Załączone wideo MMS"));
            attachPreviewBox.addView(thumbBox);
            TextView label = new TextView(this);
            label.setText(pendingVideoInfo == null
                    ? "  🎬 Wideo MMS (jakość " + MmsQuality.name(pendingQuality)
                            + ") — sprawdzanie rozmiaru i jakości…  "
                    : "  🎬 " + pendingVideoInfo.message + "  ");
            label.setTextSize(13);
            label.setTextColor(Ui.text(this));
            attachPreviewBox.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else if (pendingFile != null) {
            TextView label = new TextView(this);
            String mime = getContentResolver().getType(pendingFile);
            label.setText("  📎 Plik MMS ("
                    + AttachmentLogic.displayLabel(mime, null)
                    + "), jakość " + MmsQuality.name(pendingQuality) + "  ");
            label.setTextSize(13);
            label.setTextColor(Ui.text(this));
            attachPreviewBox.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else {
            ImageView iv = new ImageView(this);
            iv.setAdjustViewBounds(true);
            iv.setMaxHeight(Util.dp(this, 110));
            Bitmap bmp = decodeSampled(pendingImage, Util.dp(this, 200));
            if (bmp != null) iv.setImageBitmap(bmp);
            iv.setContentDescription("Podgląd załączonego zdjęcia MMS");
            attachPreviewBox.addView(iv);
            TextView label = new TextView(this);
            label.setText("  📷 Zdjęcie MMS, jakość "
                    + MmsQuality.name(pendingQuality) + " — "
                    + (pendingImageEstimate > 0
                            ? "ok. " + VideoPlan.formatSize(pendingImageEstimate)
                                    + " po kompresji"
                            : pendingImageEstimate == -2
                                    ? "nie udało się oszacować rozmiaru"
                                    : "szacowanie rozmiaru…")
                    + "  ");
            label.setTextSize(13);
            label.setTextColor(Ui.text(this));
            attachPreviewBox.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        TextView qualityButton = new TextView(this);
        qualityButton.setText("Jakość: " + MmsQuality.name(pendingQuality) + " ▾");
        qualityButton.setTextSize(13);
        qualityButton.setTextColor(Ui.accentText(this));
        qualityButton.setGravity(Gravity.CENTER);
        qualityButton.setMinWidth(Util.dp(this, 48));
        qualityButton.setMinHeight(Util.dp(this, 48));
        qualityButton.setPadding(Util.dp(this, 8), Util.dp(this, 6),
                Util.dp(this, 8), Util.dp(this, 6));
        qualityButton.setContentDescription(
                "Zmień jakość MMS tej wiadomości, obecnie "
                        + MmsQuality.name(pendingQuality));
        qualityButton.setOnClickListener(v -> showPendingQualityDialog());
        attachPreviewBox.addView(qualityButton);
        TextView remove = new TextView(this);
        remove.setText("✕ Usuń");
        remove.setTextSize(13);
        remove.setTextColor(Ui.accentText(this));
        remove.setGravity(Gravity.CENTER);
        remove.setMinWidth(Util.dp(this, 48));
        remove.setMinHeight(Util.dp(this, 48));
        remove.setPadding(Util.dp(this, 8), Util.dp(this, 6),
                Util.dp(this, 8), Util.dp(this, 6));
        remove.setContentDescription(pendingVideo != null
                ? "Usuń załączone wideo" : "Usuń załączone zdjęcie");
        remove.setOnClickListener(v -> clearAttachment());
        attachPreviewBox.addView(remove);
        Ui.applyFont(this, attachPreviewBox);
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

        avatarView = Ui.avatar(this, title, 36);
        header.addView(avatarView);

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
        searchIcon.setOnClickListener(v -> openSearch());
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
        menuIcon.setOnClickListener(v -> showConversationMenu());
        header.addView(menuIcon);
        root.addView(header);

        // Pasek wyszukiwania w rozmowie (ukryty do dotknięcia lupy).
        searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackgroundColor(Ui.surfaceVariant(this));
        searchBar.setPadding(Util.dp(this, 8), Util.dp(this, 4),
                Util.dp(this, 4), Util.dp(this, 4));
        searchBar.setVisibility(View.GONE);
        searchInput = new EditText(this);
        searchInput.setHint("Szukaj w rozmowie…");
        searchInput.setSingleLine(true);
        searchInput.setTextSize(16);
        searchInput.setTextColor(Ui.text(this));
        searchInput.setHintTextColor(Ui.muted(this));
        searchInput.setBackground(Ui.rounded(this, Ui.surface(this), 28));
        searchInput.setPadding(Util.dp(this, 12), Util.dp(this, 8),
                Util.dp(this, 12), Util.dp(this, 8));
        searchInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            moveHit(1);
            return true;
        });
        searchInput.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                searchHandler.removeCallbacks(searchRunnable);
                searchHandler.postDelayed(searchRunnable, 200);
            }
        });
        searchBar.addView(searchInput, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        searchCounter = new TextView(this);
        searchCounter.setTextSize(13);
        searchCounter.setTextColor(Ui.muted(this));
        searchCounter.setGravity(Gravity.CENTER);
        searchCounter.setPadding(Util.dp(this, 6), 0, Util.dp(this, 2), 0);
        searchBar.addView(searchCounter);
        searchPrev = searchBarButton("↑", "Poprzedni wynik", v -> moveHit(-1));
        searchBar.addView(searchPrev);
        searchNext = searchBarButton("↓", "Następny wynik", v -> moveHit(1));
        searchBar.addView(searchNext);
        searchBar.addView(searchBarButton("✕", "Zamknij wyszukiwarkę",
                v -> closeSearch(true)));
        root.addView(searchBar);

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

        scroll = new ScrollView(this);
        // Płynne przewijanie ręczne, bez wymuszania: trzymamy dół tylko,
        // gdy użytkownik jest dokładnie na dole (tolerancja 2 dp).
        scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            stickToBottom = isExactlyAtBottom();
            updateScrollDownButton();
            updateNewMessagesButton();
            maybeExpandWindow(y);
        });
        scroll.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) {
                userScrolled = true;
            }
            return false; // nie blokujemy przewijania
        });
        messagesBox = new LinearLayout(this);
        // Brak reakcji na każdą zmianę wysokości: miniatury mają stały
        // rozmiar, a podgląd linku rezerwuje miejsce, więc treść nie
        // rośnie po otwarciu i nie ma czego dosuwać w pętli.
        messagesBox.setOrientation(LinearLayout.VERTICAL);
        int sidePad = contentSidePadding();
        messagesBox.setPadding(sidePad, Util.dp(this, 6), sidePad, Util.dp(this, 6));
        scroll.addView(messagesBox);
        scrollFrame = new FrameLayout(this);
        // Tło rozmowy (wzór albo własne zdjęcie) pod wiadomościami.
        chatBgView = new ChatBackground.BackgroundView(this);
        scrollFrame.addView(chatBgView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        scroll.setBackgroundColor(Color.TRANSPARENT);
        messagesBox.setBackgroundColor(Color.TRANSPARENT);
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

        attachPreviewBox = new LinearLayout(this);
        attachPreviewBox.setOrientation(LinearLayout.HORIZONTAL);
        attachPreviewBox.setGravity(Gravity.CENTER_VERTICAL);
        attachPreviewBox.setPadding(Util.dp(this, 10), Util.dp(this, 4),
                Util.dp(this, 10), Util.dp(this, 2));
        attachPreviewBox.setVisibility(View.GONE);
        root.addView(attachPreviewBox);

        voiceBox = new LinearLayout(this);
        voiceBox.setOrientation(LinearLayout.HORIZONTAL);
        voiceBox.setGravity(Gravity.CENTER_VERTICAL);
        voiceBox.setPadding(Util.dp(this, 10), Util.dp(this, 4),
                Util.dp(this, 10), Util.dp(this, 2));
        voiceBox.setVisibility(View.GONE);
        root.addView(voiceBox);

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
        templatesBar = new LinearLayout(this);
        templatesBar.setOrientation(LinearLayout.HORIZONTAL);
        templatesBar.setGravity(Gravity.CENTER_VERTICAL);
        templatesBar.setPadding(Util.dp(this, 8), Util.dp(this, 4),
                Util.dp(this, 8), Util.dp(this, 2));
        templatesScroll = new HorizontalScrollView(this);
        templatesScroll.setHorizontalScrollBarEnabled(false);
        templatesScroll.addView(templatesBar);
        root.addView(templatesScroll);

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
        input.setHint("Napisz wiadomość…");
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
            mic.setOnClickListener(v -> onMicClicked());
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
        attach.setOnClickListener(v -> showAttachMenu());
        pill.addView(attach);
        composer.addView(pill, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView send = Ui.circleButton(this, "➤", 48, Ui.accent(this), Ui.onAccent(this), 19);
        sendButton = send;
        send.setContentDescription("Wyślij wiadomość. Długie przytrzymanie: "
                + "zaplanuj wysyłkę na później");
        send.setOnClickListener(v -> sendCurrent());
        send.setOnLongClickListener(v -> {
            showScheduleMenu();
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
                counterView.setText(Util.counterText(s.toString()));
                Tabs.Tab t = currentTab();
                if (t != null) Tabs.saveDraft(ConversationActivity.this, t, s.toString());
            }
        });
        counterView.setText(Util.counterText(""));

        // Wysyłanie klawiszem Enter (ustawienie).
        if (Prefs.getBool(this, Prefs.ENTER_SEND, false)) {
            input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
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
        }

        Ui.applySystemBars(this);
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    () -> {
                        if (searchOpen) closeSearch(true);
                        else if (focusHighlight) clearFocusHighlight();
                        else finish();
                    });
        }
        Ui.applyWindowInsets(root, header, composer);
        Ui.applyFont(this, root);
        buildTemplatesBar();
        activateTab(activeTab, false);
        if (openExportPending) {
            openExportPending = false;
            root.post(this::showExportMenu);
        }
        Bundle saved = savedState;
        if (saved != null) {
            String img = saved.getString("pending_image");
            if (img != null) {
                attachImage(Uri.parse(img));
            }
            String vid = saved.getString("pending_video");
            if (vid != null) {
                attachVideo(Uri.parse(vid));
            }
        }
    }

    /** Przełącza aktywną kartę, zachowując szkic poprzedniej. */
    private void activateTab(int index, boolean saveDraftFirst) {
        if (tabs.isEmpty()) return;
        stopPlayback();
        closeSearch(false);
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
        TextView fresh = Ui.avatar(this, tab.title, 36);
        avatarView.setText(fresh.getText());
        avatarView.setBackground(fresh.getBackground());
        subView.setText(!address.isEmpty() && !address.equals(tab.title) ? address : "");
        // Szkic tej karty (załącznik nie przechodzi między kartami)
        pendingImage = null;
        pendingVideo = null;
        pendingVideoInfo = null;
        pendingImageEstimate = -1;
        stopVideoPlayback();
        showAttachPreview();
        input.setText(Tabs.draft(this, tab));
        input.setSelection(input.getText().length());
        counterView.setText(Util.counterText(input.getText().toString()));
        if (tabsEnabled) Tabs.save(this, tabs, activeTab);
        applyConversationAppearance(false);
        renderTabsBar();
        resolveAddressIfNeeded(tab);
        // Separator nowych wiadomości przechwytujemy z pierwszego
        // załadowania, zanim oznaczymy rozmowę jako przeczytaną.
        captureSeparatorForThread = threadId;
        loadMessages();
        refreshUnreadBadges();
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
                        TextView f = Ui.avatar(ConversationActivity.this, name, 36);
                        avatarView.setText(f.getText());
                        avatarView.setBackground(f.getBackground());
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
            chip.addView(Ui.avatar(this, tab.title, 28));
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
                            Telephony.Sms.THREAD_ID + "=? AND " + Telephony.Sms.READ + "=0",
                            new String[]{String.valueOf(tab.threadId)}, null);
                    if (c != null) {
                        try { if (c.moveToFirst()) n += c.getInt(0); }
                        finally { c.close(); }
                    }
                } catch (Exception ignored) {}
                try {
                    Cursor c = getContentResolver().query(Telephony.Mms.CONTENT_URI,
                            new String[]{"COUNT(*)"},
                            Telephony.Mms.THREAD_ID + "=? AND " + Telephony.Mms.READ + "=0",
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

    private void showConversationMenu() {
        int scheduled = ScheduledMessages.count(this);
        int reminders = Reminders.count(this);
        String title = titleView == null ? "Rozmowa"
                : titleView.getText().toString();
        String[] items = {
                "🕐 Zaplanuj wiadomość…",
                "Zaplanowane wiadomości" + (scheduled > 0 ? " (" + scheduled + ")" : ""),
                "🔔 Przypomnij o tej rozmowie…",
                "Przypomnienia" + (reminders > 0 ? " (" + reminders + ")" : ""),
                "🎨 Kolor rozmowy…",
                "🖼️ Tło rozmowy…",
                "👥 MMS grupowy…",
                "📄 Eksportuj rozmowę (TXT/PDF)…",
                "🔍 Szukaj w rozmowie",
        };
        Ui.dialog(this)
                .setTitle(title)
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: scheduleCurrentMessage(); break;
                        case 1:
                            startActivity(new Intent(this, ScheduledActivity.class));
                            break;
                        case 2:
                            Reminders.showPicker(this, threadId, address, title, null);
                            break;
                        case 3:
                            startActivity(new Intent(this, ScheduledActivity.class));
                            break;
                        case 4:
                            ThreadAppearanceUi.showColorPicker(this, address, title,
                                    () -> applyConversationAppearance(true));
                            break;
                        case 5:
                            ThreadAppearanceUi.showBackgroundPicker(this, address, title,
                                    () -> applyConversationAppearance(false));
                            break;
                        case 6: showGroupMmsDialog(); break;
                        case 7: showExportMenu(); break;
                        default: openSearch();
                    }
                })
                .show();
    }

    // ------------------------------------------------------------------
    // Szybkie szablony, wygląd rozmowy i eksport (v0.13.0)
    // ------------------------------------------------------------------

    /** Buduje pasek chipów szybkich szablonów nad polem pisania. */
    private void buildTemplatesBar() {
        if (templatesBar == null || templatesScroll == null) return;
        templatesBar.removeAllViews();
        boolean show = Prefs.getBool(this, Prefs.QUICK_TEMPLATES_SHOW, true);
        java.util.List<String> templates = Prefs.quickTemplates(this);
        templatesScroll.setVisibility(show && !templates.isEmpty()
                ? View.VISIBLE : View.GONE);
        if (!show) return;
        // Chip zawija długi tekst na kilka linii (v0.15.0), zamiast
        // rozciągać się w jedną linię poza ekran: maksymalna szerokość
        // to 3/4 ekranu (min. 140 dp, maks. 260 dp), bez ucinania.
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int chipMaxWidth = Math.max(Util.dp(this, 140),
                Math.min(Util.dp(this, 260), screenWidth * 3 / 4));
        for (String template : templates) {
            final String tpl = template;
            TextView chip = new TextView(this);
            chip.setText(tpl);
            chip.setTextSize(14.5f);
            chip.setTextColor(Ui.accentTextFor(this, convColor));
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(false);
            chip.setMaxLines(Integer.MAX_VALUE);
            chip.setEllipsize(null);
            chip.setMaxWidth(chipMaxWidth);
            chip.setMinWidth(Util.dp(this, 48));
            chip.setMinHeight(Util.dp(this, 48));
            chip.setPadding(Util.dp(this, 12), Util.dp(this, 6),
                    Util.dp(this, 12), Util.dp(this, 6));
            chip.setBackground(Ui.ripple(this, Ui.surfaceVariant(this), 24));
            chip.setContentDescription("Wstaw szablon: " + tpl);
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(v -> insertTemplate(tpl));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Util.dp(this, 6);
            templatesBar.addView(chip, lp);
        }
        Ui.applyFont(this, templatesBar);
    }

    /** Wstawia szablon w miejscu kursora pola pisania. */
    private void insertTemplate(String template) {
        if (input == null) return;
        String existing = input.getText().toString();
        int cursor = input.getSelectionStart();
        if (cursor < 0) cursor = existing.length();
        Object[] result = QuickTemplates.insertAt(existing, template, cursor);
        input.setText((String) result[0]);
        int newCursor = Math.min((Integer) result[1], input.getText().length());
        input.setSelection(newCursor);
        input.requestFocus();
    }

    /**
     * Stosuje kolor i tło bieżącej rozmowy: pasek górny, dymki
     * wychodzące (przy rerender), przycisk wysyłki, akcenty i tło
     * (wzór per rozmowa wygrywa z globalnym zdjęciem/wzorem).
     */
    private void applyConversationAppearance(boolean rerender) {
        ThreadAppearanceLogic.Appearance appearance =
                ThreadAppearance.forAddress(this, address);
        convColor = appearance.color;
        int topBar = Ui.topBarFor(this, convColor);
        int onTopBar = Ui.accentTextFor(this, convColor);
        if (headerView != null) headerView.setBackgroundColor(topBar);
        if (tabsScroll != null) tabsScroll.setBackgroundColor(topBar);
        if (backView != null) backView.setTextColor(onTopBar);
        if (searchIconView != null) searchIconView.setTextColor(onTopBar);
        if (menuIconView != null) menuIconView.setTextColor(onTopBar);
        if (titleView != null) titleView.setTextColor(onTopBar);
        if (subView != null) subView.setTextColor(onTopBar);
        if (sendButton != null) {
            int accent = Ui.accentFor(this, convColor);
            sendButton.setBackground(Ui.ripple(this, accent, 25));
            sendButton.setTextColor(Palette.onAccent(accent));
        }
        if (scrollDownButton != null) {
            scrollDownButton.setBackground(Ui.ripple(this, topBar, 24));
            scrollDownButton.setTextColor(onTopBar);
        }
        if (newMessagesButton != null) {
            newMessagesButton.setBackground(Ui.ripple(this, topBar, 24));
            newMessagesButton.setTextColor(onTopBar);
        }
        if (chatBgView != null) {
            int globalPattern = Prefs.getInt(this, Prefs.CHAT_BG_PATTERN,
                    ThreadAppearanceLogic.BG_NONE);
            ThreadAppearanceLogic.Resolution resolution =
                    ThreadAppearanceLogic.resolve(appearance, globalPattern,
                            ChatBackground.hasPhoto(this),
                            ChatBackground.hasThreadPhoto(this, address));
            int pattern = resolution.pattern;
            boolean usePhoto = resolution.source
                    != ThreadAppearanceLogic.SOURCE_PATTERN;
            int dim = Prefs.getInt(this, Prefs.CHAT_BG_DIM, 55);
            if (usePhoto) {
                android.graphics.Bitmap bmp = resolution.source
                        == ThreadAppearanceLogic.SOURCE_THREAD_PHOTO
                        ? ChatBackground.threadPhotoBitmap(this, address)
                        : ChatBackground.photoBitmap(this);
                if (bmp != null) {
                    chatBgView.configure(pattern, Ui.chatBg(this),
                            Ui.accentFor(this, convColor), bmp, dim);
                } else {
                    // Dekodowanie zdjęcia w tle, potem odświeżenie tła.
                    chatBgView.configure(pattern, Ui.chatBg(this),
                            Ui.accentFor(this, convColor), null, dim);
                    final String addr = address;
                    new Thread(() -> {
                        if (resolution.source
                                == ThreadAppearanceLogic.SOURCE_THREAD_PHOTO) {
                            ChatBackground.threadPhotoBitmap(this, addr);
                        } else {
                            ChatBackground.photoBitmap(this);
                        }
                        runOnUiThread(() -> {
                            if (addr.equals(address)) {
                                applyConversationAppearance(false);
                            }
                        });
                    }).start();
                }
            } else {
                chatBgView.configure(pattern, Ui.chatBg(this),
                        Ui.accentFor(this, convColor), null, dim);
            }
        }
        buildTemplatesBar();
        if (rerender && !currentMsgs.isEmpty()) {
            lastRenderSignature = "";
            render(currentMsgs, threadId);
        }
    }

    /** Menu eksportu rozmowy: TXT albo PDF, miejsce wybiera użytkownik. */
    private void showExportMenu() {
        if (threadId <= 0) {
            Toast.makeText(this,
                    "Ta rozmowa nie ma jeszcze wiadomości do eksportu.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Ui.dialog(this)
                .setTitle("Eksportuj rozmowę")
                .setMessage("Plik z datami i kierunkami wiadomości "
                        + "(Ja / Rozmówca); w PDF zdjęcia MMS są osadzane, "
                        + "pozostałe załączniki opisane tekstowo. "
                        + "Wybierzesz miejsce zapisu. Plik zawiera "
                        + "treść rozmowy — przechowuj go bezpiecznie.")
                .setItems(new String[]{"Plik tekstowy (TXT)", "Dokument PDF"},
                        (d, which) -> startExport(which == 1))
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void startExport(boolean pdf) {
        String title = titleView == null ? address
                : titleView.getText().toString();
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(pdf ? "application/pdf" : "text/plain");
        i.putExtra(Intent.EXTRA_TITLE, ConversationExport.fileName(
                title, pdf ? "pdf" : "txt", System.currentTimeMillis()));
        try {
            startActivityForResult(i, pdf ? REQ_EXPORT_PDF : REQ_EXPORT_TXT);
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się otworzyć wyboru miejsca zapisu.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Zapisuje eksport do wybranego pliku w tle. */
    private void exportConversationTo(final Uri uri, final boolean pdf) {
        final long tid = threadId;
        final String addr = address;
        final String title = titleView == null ? addr
                : titleView.getText().toString();
        Toast.makeText(this, "Eksportowanie rozmowy…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String message;
            try {
                java.util.List<ConversationExport.Entry> entries =
                        ExportConversation.loadEntries(this, tid);
                try (java.io.OutputStream out =
                             getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new Exception("brak strumienia zapisu");
                    if (pdf) {
                        ExportConversation.writePdf(this, out, title, addr, entries,
                                System.currentTimeMillis());
                    } else {
                        ExportConversation.writeTxt(out, title, addr, entries,
                                System.currentTimeMillis());
                    }
                }
                message = "Wyeksportowano rozmowę (" + entries.size()
                        + " wiadomości) do pliku " + (pdf ? "PDF." : "TXT.");
            } catch (Exception e) {
                message = "Nie udało się wyeksportować rozmowy: "
                        + e.getMessage();
            }
            final String msg = message;
            runOnUiThread(() -> Toast.makeText(this, msg,
                    Toast.LENGTH_LONG).show());
        }).start();
    }

    /** Menu długiego przytrzymania przycisku wysyłki. */
    private void showScheduleMenu() {
        String[] items = {
                "Wyślij teraz",
                "🕐 Zaplanuj wysyłkę…",
                "Zaplanowane wiadomości",
        };
        Ui.dialog(this)
                .setTitle("Wysyłka wiadomości")
                .setItems(items, (d, which) -> {
                    if (which == 0) sendCurrent();
                    else if (which == 1) scheduleCurrentMessage();
                    else startActivity(new Intent(this, ScheduledActivity.class));
                })
                .show();
    }

    /**
     * Planuje bieżącą treść pola pisania jako SMS na wybraną datę i godzinę.
     * MMS z załącznikiem nie jest planowany (komunikat z opcją wysyłki teraz).
     */
    private void scheduleCurrentMessage() {
        final String body = input.getText().toString().trim();
        if (address.isEmpty()) {
            Toast.makeText(this, "Brak numeru odbiorcy.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (pendingImage != null || pendingVideo != null) {
            Ui.dialog(this)
                    .setTitle("Zaplanować można tylko SMS")
                    .setMessage("Wiadomości MMS ze zdjęciem lub wideo nie da się "
                            + "zaplanować. Możesz wysłać załącznik teraz, albo "
                            + "usunąć go i zaplanować sam tekst jako SMS.")
                    .setPositiveButton("Wyślij teraz", (d, w) -> sendCurrent())
                    .setNegativeButton("Anuluj", null)
                    .show();
            return;
        }
        if (body.isEmpty()) {
            Toast.makeText(this,
                    "Wpisz treść wiadomości, a potem zaplanuj jej wysyłkę.",
                    Toast.LENGTH_LONG).show();
            input.requestFocus();
            return;
        }
        final String addr = address;
        final String title = titleView == null ? addr
                : titleView.getText().toString();
        ScheduledActivity.pickDateTime(this, 0, when -> {
            String error = ScheduledLogic.validate(
                    addr, body, when, System.currentTimeMillis());
            if (error != null) {
                Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                return;
            }
            ScheduledMessages.add(this, addr, title, body, when);
            input.setText("");
            Toast.makeText(this,
                    "Zaplanowano wysyłkę na " + Util.formatDateTime(when)
                            + ". Listę znajdziesz w ⋮ → Zaplanowane wiadomości.",
                    Toast.LENGTH_LONG).show();
        });
    }

    private void sendCurrent() {
        stickToBottom = true;
        String body = input.getText().toString().trim();
        if (address.isEmpty()) {
            Toast.makeText(this, "Brak numeru odbiorcy.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (pendingVideo != null) {
            confirmSendVideoMms(body);
            return;
        }
        if (pendingImage != null) {
            startSend(body, pendingImage, null, null);
            return;
        }
        if (pendingFile != null) {
            sendGenericFileMms(body, pendingFile, address, pendingQuality);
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
    private void startSend(final String body, final Uri image, final Uri video,
                           final VideoTranscoder.Info videoInfo) {
        startSend(body, image, video, videoInfo, null);
    }

    private void startSend(final String body, final Uri image, final Uri video,
                           final VideoTranscoder.Info videoInfo,
                           final File voiceFileToSend) {
        flushPendingSend(); // poprzednia wiadomość nie może zginąć
        int delaySec = ScheduledLogic.delaySeconds(
                Prefs.getInt(this, Prefs.SEND_DELAY, 0));
        final String addr = address;
        final int quality = voiceFileToSend != null ? voiceQuality
                : pendingQuality;
        if (delaySec <= 0) {
            doSend(body, image, video, videoInfo, addr, voiceFileToSend,
                    quality);
            return;
        }
        pendingSendBody = body;
        pendingSendImage = image;
        pendingSendVideo = video;
        pendingSendVideoInfo = videoInfo;
        pendingSendAddress = addr;
        pendingSendTitle = titleView == null ? addr
                : titleView.getText().toString();
        pendingSendVoiceFile = voiceFileToSend;
        pendingSendQuality = quality;
        // Treść znika z pola pisania (jak po wysyłce), ale Cofnij ją wraca.
        input.setText("");
        pendingImage = null;
        pendingVideo = null;
        pendingVideoInfo = null;
        pendingImageEstimate = -1;
        showAttachPreview();
        pendingSendRunnable = () -> {
            String b = pendingSendBody;
            Uri img = pendingSendImage;
            Uri vid = pendingSendVideo;
            VideoTranscoder.Info info = pendingSendVideoInfo;
            String a = pendingSendAddress;
            File voice = pendingSendVoiceFile;
            int q = pendingSendQuality;
            clearPendingSend();
            doSend(b, img, vid, info, a, voice, q);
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
        int quality = pendingSendQuality;
        clearPendingSend();
        if (addr.equals(address)) {
            input.setText(body);
            input.setSelection(input.getText().length());
            pendingImage = image;
            pendingVideo = video;
            pendingVideoInfo = info;
            pendingQuality = quality;
            if (image != null) estimatePendingImage();
            showAttachPreview();
            if (voice != null) {
                voiceFile = voice;
                showVoicePreview();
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
                            + (image != null || video != null || voice != null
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
    private void clearInputIfMatches(String body) {
        if (input != null && input.getText().toString().trim().equals(body)) {
            input.setText("");
        }
    }

    /** Właściwa wysyłka SMS / MMS ze zdjęciem / MMS z wideo. */
    private void doSend(String body, Uri image, Uri video,
                        VideoTranscoder.Info videoInfo, String addr,
                        File voiceFileToSend, int quality) {
        if (voiceFileToSend != null) {
            sendVoiceMmsNow(body, voiceFileToSend, addr, quality);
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
            clearInputIfMatches(body);
            if (!Util.isDefaultSmsApp(this)) {
                Toast.makeText(this,
                        "Wysyłanie… Uwaga: aplikacja nie jest domyślna, więc wiadomość może nie zapisać się w historii.",
                        Toast.LENGTH_LONG).show();
            }
            // Krótka pauza, żeby provider zdążył zapisać wiadomość.
            if (messagesBox != null) messagesBox.postDelayed(this::loadMessages, 600);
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
                    if (file.equals(pendingFile)) {
                        pendingFile = null;
                        showAttachPreview();
                    }
                    clearInputIfMatches(body);
                    if (messagesBox != null) {
                        messagesBox.postDelayed(this::loadMessages, 800);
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
    private void showGroupMmsDialog() {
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
                                if (messagesBox != null) {
                                    messagesBox.postDelayed(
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
                    if (image.equals(pendingImage)) {
                        pendingImage = null;
                        showAttachPreview();
                    }
                    clearInputIfMatches(body);
                    if (messagesBox != null) {
                        messagesBox.postDelayed(this::loadMessages, 800);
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
        if (pendingVideoInfo == null) {
            Toast.makeText(this,
                    "Chwila — jeszcze sprawdzam rozmiar i jakość wideo.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final Uri video = pendingVideo;
        final VideoTranscoder.Info info = pendingVideoInfo;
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
                    if (video.equals(pendingVideo)) {
                        clearAttachment();
                    } else if (cameraVideoFile != null
                            && video.equals(Uri.fromFile(cameraVideoFile))) {
                        cameraVideoFile.delete();
                        cameraVideoFile = null;
                    }
                    clearInputIfMatches(body);
                    if (messagesBox != null) {
                        messagesBox.postDelayed(this::loadMessages, 800);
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

    private void markRead() { markRead(threadId); }

    private void markRead(final long tid) {
        if (tid <= 0) return;
        new Thread(() -> {
            try {
                ContentValues v = new ContentValues();
                v.put("read", 1);
                v.put("seen", 1);
                getContentResolver().update(Telephony.Sms.CONTENT_URI, v,
                        Telephony.Sms.THREAD_ID + "=? AND " + Telephony.Sms.READ + "=0",
                        new String[]{String.valueOf(tid)});
            } catch (Exception ignored) {}
            try {
                ContentValues v = new ContentValues();
                v.put("read", 1);
                v.put("seen", 1);
                getContentResolver().update(Telephony.Mms.CONTENT_URI, v,
                        Telephony.Mms.THREAD_ID + "=? AND " + Telephony.Mms.READ + "=0",
                        new String[]{String.valueOf(tid)});
            } catch (Exception ignored) {}
            UnreadBadge.refreshAsync(this);
        }).start();
    }

    private void loadMessages() {
        final long tid = threadId;
        new Thread(() -> {
            List<Msg> msgs = new ArrayList<>();
            if (tid > 0) {
                loadSms(msgs, tid);
                loadMms(msgs, tid);
            }
            Collections.sort(msgs, (a, b) -> Long.compare(a.date, b.date));
            runOnUiThread(() -> {
                if (tid != threadId) return;
                applyPendingFocus(msgs);
                if (captureSeparatorForThread == tid) {
                    captureSeparatorForThread = Long.MIN_VALUE;
                    captureSeparator(tid, msgs);
                    render(msgs, tid);
                    if (Prefs.getBool(this, Prefs.MARK_READ, true)) {
                        markRead(tid);
                        loadHandler.postDelayed(this::refreshUnreadBadges, 700);
                    }
                } else {
                    render(msgs, tid);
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
                    "Nie znaleziono tej wiadomości (mogła zostać usunięta).",
                    Toast.LENGTH_LONG).show();
            return;
        }
        int[] window = Pagination.windowForIndex(msgs.size(), index);
        windowStart = window[0];
        windowEnd = window[1];
        windowInitialized = true;
        stickToBottom = false;
        userScrolled = true;
        searchQuery = pendingFocusQuery;
        focusHighlight = !searchQuery.trim().isEmpty();
        currentMsgs = msgs;
        recomputeHits(false);
        // Aktywne trafienie = pierwsze w wskazanej wiadomości.
        for (int i = 0; i < searchHits.size(); i++) {
            if (searchHits.get(i).msgIndex == index) {
                activeHit = i;
                break;
            }
        }
        searchJumpPending = true;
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
        int oldHeight = messagesBox.getHeight();
        int oldY = scroll.getScrollY();
        int[] window = Pagination.expandOlder(
                windowStart, windowEnd, currentMsgs.size());
        windowStart = window[0];
        windowEnd = window[1];
        lastExpandAt = System.currentTimeMillis();
        render(currentMsgs, threadId);
        // Po dołożeniu starszych dymków na górze widok zostaje przy
        // tej samej wiadomości (przesunięcie o przyrost wysokości).
        scroll.post(() -> {
            int delta = messagesBox.getHeight() - oldHeight;
            scroll.scrollTo(0, Math.max(0, oldY + delta));
            updateScrollDownButton();
            updateNewMessagesButton();
        });
    }

    /** Doczytuje partię nowszych wiadomości (po skoku do starej). */
    private void expandNewer() {
        if (!Pagination.hasNewer(windowEnd, currentMsgs.size())) return;
        int oldY = scroll.getScrollY();
        int[] window = Pagination.expandNewer(
                windowStart, windowEnd, currentMsgs.size());
        windowStart = window[0];
        windowEnd = window[1];
        lastExpandAt = System.currentTimeMillis();
        render(currentMsgs, threadId);
        scroll.post(() -> {
            scroll.scrollTo(0, oldY);
            updateScrollDownButton();
            updateNewMessagesButton();
        });
    }

    /**
     * Automatyczne doczytywanie partii przy przewijaniu do krawędzi okna.
     * Tylko po geście użytkownika (nie przy starcie na dole rozmowy)
     * i z krótką przerwą między partiami, żeby nie szarpało widokiem.
     */
    private void maybeExpandWindow(int scrollY) {
        if (!userScrolled || !windowInitialized || currentMsgs.isEmpty()) return;
        if (System.currentTimeMillis() - lastExpandAt < 350) return;
        if (scrollY < Util.dp(this, 180) && Pagination.hasOlder(windowStart)) {
            expandOlder();
            return;
        }
        int content = messagesBox.getHeight();
        int view = scroll.getHeight();
        if (Pagination.hasNewer(windowEnd, currentMsgs.size())
                && scrollY + view > content - Util.dp(this, 180)) {
            expandNewer();
        }
    }

    /** Czy widok jest dokładnie na dole (tolerancja 2 dp na zaokrąglenia). */
    private boolean isExactlyAtBottom() {
        if (scroll == null || messagesBox == null) return true;
        int content = messagesBox.getHeight();
        int view = scroll.getHeight() - scroll.getPaddingTop()
                - scroll.getPaddingBottom();
        return scroll.getScrollY() + view >= content - Util.dp(this, 2);
    }

    private void updateScrollDownButton() {
        if (scrollDownButton == null) return;
        boolean show = Pagination.hasNewer(windowEnd, currentMsgs.size())
                || (!isExactlyAtBottom()
                        && messagesBox.getHeight()
                                > scroll.getHeight() + Util.dp(this, 200));
        scrollDownButton.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /**
     * Jeden natychmiastowy (nieanimowany) skok na sam dół i spokój.
     * Kolejne wywołania, gdy skok już czeka albo widok jest na dole,
     * nic nie robią — koniec z wymuszaniem przewijania.
     */
    private void jumpToBottom() {
        if (scroll == null || messagesBox == null || jumpScheduled) return;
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
            int y = Math.max(0, messagesBox.getHeight() - scroll.getHeight());
            if (scroll.getScrollY() != y) scroll.scrollTo(0, y);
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
                        m.outgoing = type == Telephony.Sms.MESSAGE_TYPE_SENT
                                || type == Telephony.Sms.MESSAGE_TYPE_OUTBOX
                                || type == Telephony.Sms.MESSAGE_TYPE_QUEUED;
                        m.read = c.getInt(4) != 0;
                        out.add(m);
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
    }

    private void loadMms(List<Msg> out, long tid) {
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
                        m.outgoing = box == Telephony.Mms.MESSAGE_BOX_SENT
                                || box == Telephony.Mms.MESSAGE_BOX_OUTBOX
                                || box == Telephony.Mms.MESSAGE_BOX_FAILED;
                        m.read = c.getInt(4) != 0;
                        String subject = c.getString(3);
                        StringBuilder text = new StringBuilder();
                        if (subject != null && !subject.trim().isEmpty()) {
                            text.append(subject.trim());
                        }
                        loadMmsParts(id, m, text);
                        m.text = text.toString();
                        if (m.text.isEmpty() && m.images.isEmpty()
                                && m.audios.isEmpty() && m.videos.isEmpty()) {
                            m.text = "(wiadomość MMS)";
                        }
                        out.add(m);
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
    }

    private void loadMmsParts(long mmsId, Msg m, StringBuilder text) {
        try {
            Cursor c = getContentResolver().query(Uri.parse("content://mms/part"),
                    new String[]{"_id", "ct", "text"},
                    "mid=?", new String[]{String.valueOf(mmsId)}, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        long partId = c.getLong(0);
                        String ct = c.getString(1) == null ? "" : c.getString(1);
                        Uri partUri = Uri.parse("content://mms/part/" + partId);
                        if (ct.startsWith("video/")) {
                            m.videos.add(partUri);
                        } else if (ct.startsWith("audio/")) {
                            m.audios.add(partUri);
                        } else if (ct.startsWith("image/")) {
                            m.images.add(partUri);
                        } else if ("application/octet-stream".equals(ct)
                                || ct.isEmpty()) {
                            // Operator czasem gubi typ — rozpoznaj po sygnaturze.
                            String sniffed = sniffPart(partUri);
                            if (sniffed != null && sniffed.startsWith("video/")) {
                                m.videos.add(partUri);
                            } else if (sniffed != null && sniffed.startsWith("audio/")) {
                                m.audios.add(partUri);
                            } else if (sniffed != null && sniffed.startsWith("image/")) {
                                m.images.add(partUri);
                            }
                        } else if (ct.equals("text/plain")) {
                            String t = c.getString(2);
                            if (t != null && !t.trim().isEmpty()) {
                                if (text.length() > 0) text.append("\n");
                                text.append(t.trim());
                            }
                        }
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
    }

    /** Rozpoznaje typ części MMS po pierwszych bajtach (zdjęcie/wideo/dźwięk). */
    private String sniffPart(Uri uri) {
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

    private void render(List<Msg> msgs, long tid) {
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
        if (searchOpen || focusHighlight) recomputeHits(false);
        // Identyczna treść (np. obserwator po oznaczeniu przeczytane):
        // nie buduj listy od nowa — to była jedna z przyczyn zacięć.
        StringBuilder sig = new StringBuilder();
        sig.append(tid).append(':').append(msgs.size());
        long[] sepSig = newSeparatorByThread.get(tid);
        sig.append(":sep=").append(sepSig == null ? 0 : sepSig[0]).append('/').append(sepSig == null ? 0 : sepSig[1]);
        sig.append(":q=").append(searchOpen || focusHighlight ? searchQuery : "")
                .append('/').append(activeHit).append('/').append(searchHits.size());
        sig.append(":win=").append(windowStart).append('-').append(windowEnd);
        sig.append(":color=").append(convColor);
        for (int wi = windowStart; wi < windowEnd && wi < msgs.size(); wi++) {
            Msg m = msgs.get(wi);
            sig.append('|').append(m.isMms ? -m.id : m.id).append(',').append(m.date)
                    .append(',').append(m.text.hashCode())
                    .append(',').append(m.images.size()).append(',').append(m.audios.size())
                    .append(',').append(m.videos.size());
            if (m.outgoing && m.id > 0) {
                sig.append(',').append(DeliveryReceiver.getState(
                        this, m.isMms ? -m.id : m.id));
            }
        }
        if (sig.toString().equals(lastRenderSignature) && tid == renderedThreadId) {
            if (searchJumpPending && activeHit >= 0
                    && activeHit < searchHits.size()) {
                searchJumpPending = false;
                scrollToMsgRow(searchHits.get(activeHit).msgIndex);
            }
            return;
        }
        lastRenderSignature = sig.toString();
        boolean forceBottom = tid != renderedThreadId;
        renderedThreadId = tid;
        boolean wasAtBottom = stickToBottom;
        int savedY = scroll.getScrollY();
        stopPlayback();
        stopVideoPlayback();
        messagesBox.removeAllViews();
        msgRows.clear();
        separatorView = null;
        if (msgs.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Brak wiadomości w tej rozmowie.");
            empty.setTextColor(Ui.muted(this));
            empty.setGravity(Gravity.CENTER);
            messagesBox.addView(empty);
            if (forceBottom || wasAtBottom) jumpToBottom();
            return;
        }
        if (Pagination.hasOlder(windowStart)) {
            int older = Pagination.olderCount(windowStart);
            messagesBox.addView(pageButton(
                    "↑ Pokaż starsze wiadomości (" + older + ")",
                    "Pokaż starsze wiadomości. Poza widokiem jest jeszcze "
                            + older + " wiadomości.",
                    this::expandOlder));
        }
        String lastDay = "";
        long[] sepInfo = newSeparatorByThread.get(tid);
        for (int msgIndex = windowStart; msgIndex < windowEnd; msgIndex++) {
            Msg m = msgs.get(msgIndex);
            String day = Util.formatDayLabel(m.date);
            if (!day.equals(lastDay)) {
                lastDay = day;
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
                messagesBox.addView(sepRow);
            }
            if (sepInfo != null && (m.isMms ? -m.id : m.id) == sepInfo[0]) {
                separatorView = newMessagesSeparator((int) sepInfo[1]);
                messagesBox.addView(separatorView);
            }

            LinearLayout bubble = new LinearLayout(this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setPadding(Util.dp(this, 11), Util.dp(this, 7),
                    Util.dp(this, 9), Util.dp(this, 4));
            // Dymki prostokątne z ostrymi rogami (v0.14.2).
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setColor(m.outgoing ? Ui.bubbleOutFor(this, convColor) : Ui.bubbleIn(this));
            bg.setCornerRadius(0);
            bubble.setBackground(bg);
            bubble.setElevation(Util.dp(this, 1));
            final Msg msgRef = m;
            bubble.setOnLongClickListener(v -> {
                showMessageMenu(msgRef);
                return true;
            });

            boolean shownImage = false;
            for (Uri img : m.images) {
                Bitmap bmp = decodeSampled(img, Util.dp(this, 260));
                if (bmp == null) continue;
                shownImage = true;
                ImageView iv = new ImageView(this);
                iv.setAdjustViewBounds(true);
                iv.setMaxWidth(Util.dp(this, 260));
                iv.setImageBitmap(bmp);
                // Stały rozmiar miniatury: wysokość dymka nie zmienia się
                // po layoucie, więc widok nie musi niczego dosuwać.
                int iw = Math.min(Util.dp(this, 260), bmp.getWidth());
                int ih = bmp.getWidth() > 0
                        ? Math.max(1, bmp.getHeight() * iw / bmp.getWidth()) : iw;
                final Uri imageUri = img;
                iv.setContentDescription("Zdjęcie MMS. Dotknij, aby zobaczyć "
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
                    showMessageMenu(msgRef);
                    return true;
                });
                bubble.addView(iv, new LinearLayout.LayoutParams(iw, ih));
            }
            for (Uri audio : m.audios) {
                bubble.addView(audioPlayerRow(audio));
            }
            for (Uri video : m.videos) {
                bubble.addView(videoPlayerView(video));
            }
            if (m.isMms && !m.outgoing && !shownImage && m.audios.isEmpty()
                    && m.videos.isEmpty()
                    && "(wiadomość MMS)".equals(m.text)) {
                if (MmsManager.hasPendingFrom(this, address)) {
                    TextView download = new TextView(this);
                    download.setText("📷  Pobierz MMS");
                    download.setTextSize(15);
                    download.setTextColor(Palette.onAccent(Ui.accentFor(this, convColor)));
                    download.setGravity(Gravity.CENTER);
                    download.setMinHeight(Util.dp(this, 48));
                    download.setPadding(Util.dp(this, 14), Util.dp(this, 8),
                            Util.dp(this, 14), Util.dp(this, 8));
                    download.setBackground(Ui.rounded(this, Ui.accentFor(this, convColor), 20));
                    download.setContentDescription("Pobierz MMS");
                    download.setOnClickListener(v -> {
                        int started = MmsManager.downloadPendingFrom(this, address);
                        Toast.makeText(this, started > 0
                                        ? "Pobieranie MMS rozpoczęte…"
                                        : MmsManager.isDownloadingFrom(this, address)
                                                ? "Pobieranie MMS już trwa…"
                                                : "Nie udało się rozpocząć pobierania MMS.",
                                Toast.LENGTH_LONG).show();
                        messagesBox.postDelayed(this::loadMessages, 1500);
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
                tv.setText(linkify(m.text, msgIndex));
                tv.setMovementMethod(LinkMovementMethod.getInstance());
                tv.setHighlightColor(android.graphics.Color.TRANSPARENT);
                tv.setTextSize(Prefs.messageTextSize(this));
                tv.setTextColor(Ui.text(this));
                // Duże ekrany / składane: dymek nie rozciąga się na całą
                // szerokość; przy dużej czcionce systemowej jest szerszy.
                int widthDp = getResources().getConfiguration().screenWidthDp;
                tv.setMaxWidth(Util.dp(this, ScalingLogic.bubbleMaxWidthDp(
                        widthDp, Ui.fontScale(this))));
                tv.setOnLongClickListener(v -> {
                    showMessageMenu(msgRef);
                    return true;
                });
                bubble.addView(tv);
                addLinkPreview(bubble, m);
            }
            TextView time = new TextView(this);
            String status = "";
            if (m.outgoing && m.id > 0) {
                // Stany MMS zapisujemy pod ujemnym id, by nie kolidowały z SMS.
                status = DeliveryReceiver.label(DeliveryReceiver.getState(
                        this, m.isMms ? -m.id : m.id));
            }
            time.setText(Util.formatTime(m.date) + (m.isMms ? " · MMS" : "") + status);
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
            messagesBox.addView(row);
            msgRows.add(row);
        }
        if (Pagination.hasNewer(windowEnd, msgs.size())) {
            int newer = Pagination.newerCount(windowEnd, msgs.size());
            messagesBox.addView(pageButton(
                    "↓ Pokaż nowsze wiadomości (" + newer + ")",
                    "Pokaż nowsze wiadomości. Poza widokiem jest jeszcze "
                            + newer + " wiadomości.",
                    this::expandNewer));
        }
        Ui.applyFont(this, messagesBox);
        if (searchJumpPending && activeHit >= 0 && activeHit < searchHits.size()) {
            searchJumpPending = false;
            final int hitMsg = searchHits.get(activeHit).msgIndex;
            scroll.post(() -> scrollToMsgRow(hitMsg));
        } else if (forceBottom || wasAtBottom) {
            stickToBottom = true;
            jumpToBottom();
        } else {
            // Użytkownik czyta historię — zachowaj pozycję po odświeżeniu.
            scroll.post(() -> {
                scroll.scrollTo(0, savedY);
                updateScrollDownButton();
                updateNewMessagesButton();
            });
        }
        scroll.post(this::updateNewMessagesButton);
    }



    // ------------------------------------------------------------------
    // Separator „Nowe wiadomości” i wyszukiwarka w rozmowie
    // ------------------------------------------------------------------

    /** Zapisuje separator dla wątku na podstawie nieprzeczytanych przy wejściu. */
    private void captureSeparator(long tid, List<Msg> msgs) {
        boolean[] outgoing = new boolean[msgs.size()];
        boolean[] read = new boolean[msgs.size()];
        for (int i = 0; i < msgs.size(); i++) {
            outgoing[i] = msgs.get(i).outgoing;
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
        label.setText(ThreadSearch.separatorLabel(count));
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
    private void updateNewMessagesButton() {
        if (newMessagesButton == null) return;
        boolean show = separatorView != null && separatorView.isAttachedToWindow()
                && separatorView.getBottom() < scroll.getScrollY() + Util.dp(this, 8);
        newMessagesButton.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void scrollToSeparator() {
        if (separatorView == null) return;
        stickToBottom = false;
        int y = Math.max(0, separatorView.getTop() - Util.dp(this, 72));
        scroll.scrollTo(0, y);
        updateScrollDownButton();
        updateNewMessagesButton();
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
        if (rowIndex < 0 || rowIndex >= msgRows.size()) return;
        View row = msgRows.get(rowIndex);
        int y = Math.max(0, row.getTop() - Util.dp(this, 96));
        int maxY = Math.max(0, messagesBox.getHeight() - scroll.getHeight());
        scroll.scrollTo(0, Math.min(y, maxY));
        stickToBottom = isExactlyAtBottom();
        updateScrollDownButton();
        updateNewMessagesButton();
    }

    private TextView searchBarButton(String label, String desc,
                                     View.OnClickListener click) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(18);
        b.setTextColor(Ui.accentText(this));
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(Util.dp(this, 48));
        b.setMinHeight(Util.dp(this, 48));
        b.setContentDescription(desc);
        b.setOnClickListener(click);
        return b;
    }

    private void openSearch() {
        if (searchBar == null) return;
        if (!searchOpen) {
            searchOpen = true;
            focusHighlight = false;
            scrollBeforeSearch = scroll.getScrollY();
            windowBeforeSearch = new int[]{windowStart, windowEnd};
            searchBar.setVisibility(View.VISIBLE);
        }
        searchInput.requestFocus();
        searchInput.setSelection(searchInput.getText().length());
        InputMethodManager imm = (InputMethodManager)
                getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
        }
        updateSearchCounter();
    }

    /**
     * Zamyka wyszukiwarkę. restorePosition=true wraca do pozycji sprzed
     * wyszukiwania; false (przełączenie karty) tylko czyści stan.
     */
    private void closeSearch(boolean restorePosition) {
        searchHandler.removeCallbacks(searchRunnable);
        boolean wasOpen = searchOpen;
        searchOpen = false;
        searchQuery = "";
        searchHits = new ArrayList<>();
        activeHit = -1;
        searchJumpPending = false;
        if (searchBar != null) searchBar.setVisibility(View.GONE);
        if (searchInput != null && searchInput.getText().length() > 0) {
            // Bez wywoływania wyszukiwania przy czyszczeniu pola.
            searchInput.setText("");
        }
        if (!wasOpen) return;
        InputMethodManager imm = (InputMethodManager)
                getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && searchInput != null) {
            imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        }
        if (restorePosition) {
            if (windowBeforeSearch != null) {
                windowStart = windowBeforeSearch[0];
                windowEnd = windowBeforeSearch[1];
                windowBeforeSearch = null;
            }
            render(currentMsgs, threadId);
            scroll.post(() -> {
                scroll.scrollTo(0, scrollBeforeSearch);
                stickToBottom = isExactlyAtBottom();
                updateScrollDownButton();
                updateNewMessagesButton();
            });
        }
    }

    /** Po zmianie zapytania (debounce): trafienia, aktywne i skok do niego. */
    private void applySearchQuery() {
        if (!searchOpen || searchInput == null) return;
        searchQuery = searchInput.getText().toString();
        recomputeHits(true);
        updateSearchCounter();
        if (activeHit >= 0 && activeHit < searchHits.size()) {
            // Trafienie może być w niezaładowanej partii historii —
            // okno przesuwa się tak, aby je objąć.
            int[] window = Pagination.ensureVisible(windowStart, windowEnd,
                    currentMsgs.size(), searchHits.get(activeHit).msgIndex);
            windowStart = window[0];
            windowEnd = window[1];
            searchJumpPending = true;
        }
        render(currentMsgs, threadId);
    }

    /**
     * Przelicza trafienia dla bieżącego zapytania. pickNearest=true wybiera
     * trafienie najbliższe bieżącej pozycji widoku; inaczej zachowuje
     * aktywny indeks w granicach listy (odświeżenie rozmowy).
     */
    private void recomputeHits(boolean pickNearest) {
        List<String> texts = new ArrayList<>();
        for (Msg m : currentMsgs) texts.add(m.text);
        searchHits = ThreadSearch.findAll(texts, searchQuery);
        if (searchHits.isEmpty()) {
            activeHit = -1;
            return;
        }
        if (pickNearest) {
            int y = scroll.getScrollY();
            int chosen = 0;
            for (int i = 0; i < searchHits.size(); i++) {
                int idx = searchHits.get(i).msgIndex - windowStart;
                if (idx >= 0 && idx < msgRows.size()
                        && msgRows.get(idx).getBottom() >= y) {
                    chosen = i;
                    break;
                }
                chosen = 0; // wszystkie nad widokiem — zacznij od pierwszego
            }
            activeHit = chosen;
        } else if (activeHit >= searchHits.size()) {
            activeHit = searchHits.size() - 1;
        } else if (activeHit < 0) {
            activeHit = 0;
        }
    }

    private void updateSearchCounter() {
        if (searchCounter == null) return;
        boolean hasQuery = !searchQuery.trim().isEmpty();
        searchCounter.setText(ThreadSearch.counterLabel(
                activeHit, searchHits.size(), hasQuery));
        searchCounter.setContentDescription(hasQuery
                ? (searchHits.isEmpty() ? "Brak wyników wyszukiwania"
                        : "Wynik " + (activeHit + 1) + " z " + searchHits.size())
                : "");
        float alpha = searchHits.isEmpty() ? 0.35f : 1f;
        if (searchPrev != null) searchPrev.setAlpha(alpha);
        if (searchNext != null) searchNext.setAlpha(alpha);
    }

    /** Poprzedni/następny wynik, cyklicznie, ze skokiem do trafienia. */
    private void moveHit(int direction) {
        if (!searchOpen) return;
        // Zapytanie mogło zmienić się przed upływem debounce.
        String q = searchInput == null ? "" : searchInput.getText().toString();
        if (!q.equals(searchQuery)) {
            searchHandler.removeCallbacks(searchRunnable);
            searchQuery = q;
            recomputeHits(true);
        }
        if (searchHits.isEmpty()) {
            updateSearchCounter();
            return;
        }
        activeHit = direction >= 0
                ? ThreadSearch.nextIndex(activeHit, searchHits.size())
                : ThreadSearch.prevIndex(activeHit, searchHits.size());
        updateSearchCounter();
        if (activeHit >= 0 && activeHit < searchHits.size()) {
            int[] window = Pagination.ensureVisible(windowStart, windowEnd,
                    currentMsgs.size(), searchHits.get(activeHit).msgIndex);
            windowStart = window[0];
            windowEnd = window[1];
        }
        searchJumpPending = true;
        render(currentMsgs, threadId);
    }

    @Override
    public void onBackPressed() {
        if (searchOpen) {
            closeSearch(true);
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
        searchQuery = "";
        searchHits = new ArrayList<>();
        activeHit = -1;
        render(currentMsgs, threadId);
    }

    /** Klikalne linki, e-maile i numery telefonu w treści dymka. */
    private CharSequence linkify(String text, int msgIndex) {
        SpannableString span = new SpannableString(text);
        // Podświetlenie trafień wyszukiwarki (aktywne mocniej).
        if ((searchOpen || focusHighlight) && !searchQuery.trim().isEmpty()) {
            for (int i = 0; i < searchHits.size(); i++) {
                ThreadSearch.Hit h = searchHits.get(i);
                if (h.msgIndex != msgIndex) continue;
                int start = Math.max(0, Math.min(h.start, text.length()));
                int end = Math.max(start, Math.min(h.end, text.length()));
                if (end <= start) continue;
                boolean active = i == activeHit;
                span.setSpan(new BackgroundColorSpan(active
                                ? Color.rgb(255, 170, 60) : Color.rgb(255, 235, 150)),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                span.setSpan(new ForegroundColorSpan(Color.rgb(27, 42, 36)),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        for (LinkMeta.Found f : LinkMeta.findLinks(text)) {
            final String href = f.href;
            ClickableSpan click = new ClickableSpan() {
                @Override
                public void onClick(View widget) {
                    openHref(href);
                }
                @Override
                public void updateDrawState(android.text.TextPaint ds) {
                    ds.setColor(Ui.linkColor(ConversationActivity.this));
                    ds.setUnderlineText(true);
                }
            };
            span.setSpan(click, f.start, f.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            span.setSpan(new UnderlineSpan(), f.start, f.end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return span;
    }

    private void openHref(String href) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(href));
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się otworzyć linku.", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Karta automatycznego podglądu pierwszego linku WWW w wiadomości.
     * Pobierana asynchronicznie z cache; brak metadanych = brak karty.
     */
    private void addLinkPreview(LinearLayout bubble, Msg m) {
        if (!Prefs.linkPreviewEnabled(this)) return;
        final String url = LinkMeta.firstWebUrl(m.text);
        if (url == null) return;
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(this, Ui.surfaceVariant(this), 16));
        card.setPadding(Util.dp(this, 8), Util.dp(this, 6),
                Util.dp(this, 8), Util.dp(this, 6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 4);
        // Rezerwujemy miejsce od razu (stała wysokość), żeby pojawienie
        // się podglądu nie zmieniało wysokości rozmowy.
        card.setVisibility(View.INVISIBLE);
        lp.height = Util.dp(this, 120);
        card.setContentDescription("Podgląd linku " + LinkMeta.domainOf(url)
                + ". Kliknij, aby otworzyć.");
        card.setOnClickListener(v -> openHref(url));
        card.setOnLongClickListener(v -> {
            showMessageMenu(m);
            return true;
        });
        bubble.addView(card, lp);
        LinkPreview.load(this, url, (meta, image) -> {
            if (!card.isAttachedToWindow()) return;
            if (meta == null) { card.setVisibility(View.GONE); return; }
            card.removeAllViews();
            if (image != null) {
                ImageView iv = new ImageView(this);
                iv.setAdjustViewBounds(true);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setMaxHeight(Util.dp(this, 160));
                iv.setImageBitmap(image);
                card.addView(iv);
            }
            if (!meta.title.isEmpty()) {
                TextView t = new TextView(this);
                t.setText(meta.title);
                t.setTextSize(Prefs.messageTextSize(this) - 1);
                t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                t.setTextColor(Ui.text(this));
                t.setMaxLines(2);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                t.setPadding(0, Util.dp(this, 4), 0, 0);
                card.addView(t);
            }
            if (!meta.description.isEmpty()) {
                TextView d = new TextView(this);
                d.setText(meta.description);
                d.setTextSize(Prefs.messageTextSize(this) - 2.5f);
                d.setTextColor(Ui.muted(this));
                d.setMaxLines(2);
                d.setEllipsize(android.text.TextUtils.TruncateAt.END);
                card.addView(d);
            }
            TextView domain = new TextView(this);
            domain.setText("🔗 " + meta.domain);
            domain.setTextSize(12);
            domain.setTextColor(Ui.accentText(this));
            domain.setPadding(0, Util.dp(this, 3), 0, 0);
            card.addView(domain);
            Ui.applyFont(this, card);
            card.setVisibility(View.VISIBLE);
            // Bez dosuwania: miejsce było zarezerwowane, wysokość stała.
        });
    }

    /** Menu długiego przytrzymania: kopiowanie linku/wiadomości i usuwanie. */
    private void showMessageMenu(Msg m) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        for (LinkMeta.Found f : LinkMeta.findLinks(m.text)) {
            if (f.href.startsWith("http")) {
                final String href = f.href;
                labels.add("Kopiuj link (" + LinkMeta.domainOf(href) + ")");
                actions.add(() -> copyToClipboard("Link", href));
            }
        }
        if (!m.text.isEmpty()) {
            labels.add("Kopiuj wiadomość");
            actions.add(() -> copyToClipboard("Wiadomość", m.text));
        }
        labels.add("Usuń wiadomość");
        actions.add(() -> confirmDeleteMessage(m));
        Ui.dialog(this)
                .setItems(labels.toArray(new String[0]),
                        (d, which) -> actions.get(which).run())
                .show();
    }

    private void copyToClipboard(String label, String text) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText(label, text));
            Toast.makeText(this, "Skopiowano.", Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {}
    }

    private void confirmDeleteMessage(Msg m) {
        if (!Util.isDefaultSmsApp(this)) {
            Toast.makeText(this,
                    "Usuwanie wiadomości działa, gdy aplikacja jest domyślną aplikacją SMS.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Runnable delete = () -> new Thread(() -> {
            // Najpierw pełna kopia do kosza — bez niej nie usuwamy.
            BackupFormat.TrashEntry entry = new BackupFormat.TrashEntry();
            entry.kind = "wiadomosc";
            entry.title = titleView != null ? titleView.getText().toString() : address;
            entry.address = address;
            MessageStore.captureMessage(this, m.isMms, m.id, entry.sms, entry.mms);
            String trashId = entry.total() > 0 ? Trash.save(this, entry) : null;
            if (entry.total() > 0 && trashId == null) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Nie udało się zapisać kopii do kosza — wiadomość nie została usunięta.",
                        Toast.LENGTH_LONG).show());
                return;
            }
            try {
                Uri uri = m.isMms
                        ? Uri.parse("content://mms/" + m.id)
                        : Uri.parse("content://sms/" + m.id);
                getContentResolver().delete(uri, null, null);
            } catch (Exception ignored) {}
            runOnUiThread(() -> {
                loadMessages();
                if (trashId != null) {
                    Ui.showUndoBar(this, scrollFrame, "Usunięto wiadomość",
                            () -> undoTrash(trashId));
                } else {
                    Toast.makeText(this, "Wiadomość usunięta.", Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
        if (Prefs.getBool(this, Prefs.CONFIRM_DELETE, true)) {
            int days = Prefs.trashDays(this);
            Ui.dialog(this)
                    .setTitle("Usunąć wiadomość?")
                    .setMessage("Wiadomość trafi do kosza"
                            + (days > 0 ? " na " + days + " dni" : "")
                            + ". Będziesz mógł cofnąć usunięcie od razu albo "
                            + "przywrócić ją później z kosza.")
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
                                : "Przywrócono wiadomość.",
                        Toast.LENGTH_SHORT).show();
                loadMessages();
            });
        }).start();
    }

    // ------------------------------------------------------------------
    // Wiadomości głosowe (nagrywanie, odsłuch, wysyłka jako MMS)
    // Format AMR-NB: ~1,5 KB/s, więc 2 minuty mieszczą się w limicie MMS,
    // a nagranie odtworzy praktycznie każda aplikacja Wiadomości.
    // ------------------------------------------------------------------

    private static String formatDuration(long ms) {
        long sec = Math.max(0, ms / 1000);
        return (sec / 60) + ":" + String.format("%02d", sec % 60);
    }

    private void onMicClicked() {
        if (voiceRecording) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            startRecording();
            return;
        }
        Ui.dialog(this)
                .setTitle("Wiadomość głosowa")
                .setMessage("Aby nagrać wiadomość głosową, aplikacja potrzebuje "
                        + "dostępu do mikrofonu. Nagrywanie działa tylko po "
                        + "dotknięciu przycisku mikrofonu, a nagranie wyślesz "
                        + "sam jako MMS do wybranego odbiorcy.")
                .setPositiveButton("Zezwól", (d, w) -> requestPermissions(
                        new String[]{Manifest.permission.RECORD_AUDIO},
                        REQ_RECORD_AUDIO))
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void startRecording() {
        stopPlayback();
        voiceQuality = Prefs.mmsQuality(this);
        try {
            voiceFile = new File(getCacheDir(),
                    "glos_" + System.currentTimeMillis() + ".amr");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.AMR_NB);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB);
            recorder.setAudioSamplingRate(8000);
            recorder.setAudioEncodingBitRate(12200);
            recorder.setMaxDuration((int) MmsQuality.voiceMaxDurationMs(voiceQuality));
            recorder.setMaxFileSize(MmsQuality.voiceMaxFileBytes(voiceQuality));
            recorder.setOutputFile(voiceFile.getAbsolutePath());
            recorder.setOnInfoListener((mr, what, extra) -> {
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED
                        || what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) {
                    stopRecording();
                }
            });
            recorder.prepare();
            recorder.start();
            voiceRecording = true;
            voiceStartedAt = System.currentTimeMillis();
            showRecordingBar(0);
            voiceHandler.removeCallbacks(voiceTick);
            voiceHandler.postDelayed(voiceTick, 250);
        } catch (Exception e) {
            voiceRecording = false;
            releaseRecorder();
            Toast.makeText(this, "Nie udało się rozpocząć nagrywania: "
                    + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private TextView voiceButton(String label, String desc, View.OnClickListener click) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(15);
        b.setTextColor(Ui.accentText(this));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Util.dp(this, 48));
        b.setPadding(Util.dp(this, 12), Util.dp(this, 8),
                Util.dp(this, 12), Util.dp(this, 8));
        b.setContentDescription(desc);
        b.setOnClickListener(click);
        return b;
    }

    private void showRecordingBar(long elapsedMs) {
        if (voiceBox == null) return;
        voiceBox.removeAllViews();
        voiceBox.setVisibility(View.VISIBLE);
        TextView label = new TextView(this);
        label.setText("🔴 Nagrywanie… " + formatDuration(elapsedMs) + " / "
                + formatDuration(MmsQuality.voiceMaxDurationMs(voiceQuality))
                + " (jakość " + MmsQuality.name(voiceQuality) + ")");
        label.setTextSize(15);
        label.setTextColor(Ui.text(this));
        voiceBox.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        voiceBox.addView(voiceButton("⏹ Stop", "Zatrzymaj nagrywanie",
                v -> stopRecording()));
        voiceBox.addView(voiceButton("✕ Anuluj", "Anuluj nagrywanie",
                v -> cancelRecording()));
        Ui.applyFont(this, voiceBox);
    }

    private void releaseRecorder() {
        if (recorder != null) {
            try { recorder.release(); } catch (Exception ignored) {}
            recorder = null;
        }
    }

    private void stopRecording() {
        if (!voiceRecording) return;
        voiceRecording = false;
        voiceHandler.removeCallbacks(voiceTick);
        voiceDurationMs = System.currentTimeMillis() - voiceStartedAt;
        try {
            recorder.stop();
        } catch (Exception e) {
            // Za krótkie nagranie — MediaRecorder zgłasza błąd przy stop().
            releaseRecorder();
            deleteVoiceFile();
            hideVoiceBox();
            Toast.makeText(this, "Nagranie było za krótkie.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        releaseRecorder();
        if (voiceFile == null || !voiceFile.exists() || voiceFile.length() == 0) {
            hideVoiceBox();
            Toast.makeText(this, "Nagranie nie powiodło się.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        showVoicePreview();
    }

    private void cancelRecording() {
        if (voiceRecording) {
            voiceRecording = false;
            voiceHandler.removeCallbacks(voiceTick);
            try { recorder.stop(); } catch (Exception ignored) {}
            releaseRecorder();
        }
        stopPlayback();
        deleteVoiceFile();
        hideVoiceBox();
    }

    private void deleteVoiceFile() {
        if (voiceFile != null) {
            try { voiceFile.delete(); } catch (Exception ignored) {}
            voiceFile = null;
        }
    }

    private void hideVoiceBox() {
        if (voiceBox != null) {
            voiceBox.removeAllViews();
            voiceBox.setVisibility(View.GONE);
        }
    }

    private void showVoicePreview() {
        voiceBox.removeAllViews();
        voiceBox.setVisibility(View.VISIBLE);
        TextView label = new TextView(this);
        label.setText("🎤 Wiadomość głosowa " + formatDuration(voiceDurationMs));
        label.setTextSize(15);
        label.setTextColor(Ui.text(this));
        voiceBox.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView play = voiceButton("▶ Odsłuchaj", "Odsłuchaj nagranie", null);
        play.setOnClickListener(v -> togglePlayback(
                Uri.fromFile(voiceFile), play, null, null));
        voiceBox.addView(play);
        voiceBox.addView(voiceButton("➤ Wyślij", "Wyślij wiadomość głosową",
                v -> sendVoiceMms()));
        voiceBox.addView(voiceButton("✕ Usuń", "Usuń nagranie",
                v -> cancelRecording()));
        Ui.applyFont(this, voiceBox);
    }

    private void sendVoiceMms() {
        if (address.isEmpty()) {
            Toast.makeText(this, "Brak numeru odbiorcy.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (voiceFile == null || !voiceFile.exists()) return;
        stopPlayback();
        stickToBottom = true;
        File file = voiceFile;
        voiceFile = null;
        hideVoiceBox();
        startSend(input.getText().toString().trim(), null, null, null, file);
    }

    private void sendVoiceMmsNow(final String body, final File file,
                                 final String addr, final int quality) {
        Toast.makeText(this, "Wysyłanie wiadomości głosowej…",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                byte[] amr = Files.readAllBytes(file.toPath());
                MmsManager.sendAudioMms(this, addr, body, amr, quality);
                runOnUiThread(() -> {
                    try { file.delete(); } catch (Exception ignored) {}
                    clearInputIfMatches(body);
                    if (messagesBox != null) {
                        messagesBox.postDelayed(this::loadMessages, 800);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Nie udało się wysłać wiadomości głosowej: "
                                + e.getMessage()
                                + ". Sprawdź dane mobilne i ustawienia APN/MMS.",
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /**
     * Odtwarzacz wideo w dymku: miniatura (kadr), przycisk ▶/⏸,
     * czas nagrania i przycisk pełnego ekranu. Stały rozmiar 260x160 dp,
     * żeby wysokość dymka nie zmieniała się po layoucie.
     */
    private View videoPlayerView(final Uri video) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(Ui.rounded(this, Color.BLACK, 16));
        int width = Util.dp(this, 260);
        int height = Util.dp(this, 160);
        final android.widget.VideoView videoView =
                new android.widget.VideoView(this);
        videoView.setVisibility(View.GONE);
        box.addView(videoView, new FrameLayout.LayoutParams(width, height));
        final ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        String cacheKey = video + "@video";
        Bitmap cached = THUMB_CACHE.get(cacheKey);
        if (cached == null) {
            cached = VideoTranscoder.thumbnail(this, video, width);
            if (cached != null) THUMB_CACHE.put(cacheKey, cached);
        }
        if (cached != null) thumb.setImageBitmap(cached);
        thumb.setContentDescription("Miniatura wideo MMS");
        box.addView(thumb, new FrameLayout.LayoutParams(width, height));
        final TextView play = new TextView(this);
        play.setText("▶");
        play.setTextSize(24);
        play.setTextColor(Color.WHITE);
        play.setGravity(Gravity.CENTER);
        play.setBackground(Ui.oval(Color.argb(150, 0, 0, 0)));
        play.setMinWidth(Util.dp(this, 56));
        play.setMinHeight(Util.dp(this, 56));
        play.setContentDescription("Odtwórz wideo MMS");
        box.addView(play, new FrameLayout.LayoutParams(
                Util.dp(this, 56), Util.dp(this, 56), Gravity.CENTER));
        long dur = VideoTranscoder.durationMs(this, video);
        TextView time = new TextView(this);
        time.setText("🎬 " + (dur > 0 ? VideoPlan.formatDuration(dur) : "Wideo"));
        time.setTextSize(12.5f);
        time.setTextColor(Color.WHITE);
        time.setBackground(Ui.rounded(this, Color.argb(150, 0, 0, 0), 10));
        time.setPadding(Util.dp(this, 8), Util.dp(this, 3),
                Util.dp(this, 8), Util.dp(this, 3));
        FrameLayout.LayoutParams timeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        timeLp.setMargins(Util.dp(this, 8), 0, 0, Util.dp(this, 8));
        box.addView(time, timeLp);
        TextView fullscreen = new TextView(this);
        fullscreen.setText("⛶");
        fullscreen.setTextSize(20);
        fullscreen.setTextColor(Color.WHITE);
        fullscreen.setGravity(Gravity.CENTER);
        fullscreen.setBackground(Ui.oval(Color.argb(150, 0, 0, 0)));
        fullscreen.setMinWidth(Util.dp(this, 48));
        fullscreen.setMinHeight(Util.dp(this, 48));
        fullscreen.setContentDescription("Odtwórz wideo na pełnym ekranie");
        FrameLayout.LayoutParams fsLp = new FrameLayout.LayoutParams(
                Util.dp(this, 48), Util.dp(this, 48),
                Gravity.BOTTOM | Gravity.END);
        fsLp.setMargins(0, 0, Util.dp(this, 8), Util.dp(this, 8));
        box.addView(fullscreen, fsLp);
        play.setOnClickListener(v ->
                toggleVideoPlayback(video, videoView, thumb, play));
        thumb.setOnClickListener(v ->
                toggleVideoPlayback(video, videoView, thumb, play));
        videoView.setOnClickListener(v ->
                toggleVideoPlayback(video, videoView, thumb, play));
        fullscreen.setOnClickListener(v -> {
            stopVideoPlayback();
            VideoUi.showFullscreen(this, video, "Wideo MMS");
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height);
        lp.bottomMargin = Util.dp(this, 4);
        box.setLayoutParams(lp);
        return box;
    }

    private void toggleVideoPlayback(Uri video,
                                     android.widget.VideoView videoView,
                                     ImageView thumb, TextView play) {
        if (playingVideoView == videoView && video.equals(playingVideoUri)) {
            try {
                if (videoView.isPlaying()) {
                    videoView.pause();
                    play.setText("▶");
                    play.setContentDescription("Odtwórz wideo MMS");
                } else {
                    videoView.start();
                    play.setText("⏸");
                    play.setContentDescription("Wstrzymaj wideo MMS");
                }
            } catch (Exception ignored) {}
            return;
        }
        stopVideoPlayback();
        stopPlayback();
        playingVideoView = videoView;
        playingVideoButton = play;
        playingVideoThumb = thumb;
        playingVideoUri = video;
        thumb.setVisibility(View.GONE);
        videoView.setVisibility(View.VISIBLE);
        play.setText("⏸");
        play.setContentDescription("Wstrzymaj wideo MMS");
        try {
            videoView.setVideoURI(video);
            videoView.setOnPreparedListener(mp -> videoView.start());
            videoView.setOnCompletionListener(mp -> stopVideoPlayback());
            videoView.setOnErrorListener((mp, what, extra) -> {
                Toast.makeText(this,
                        "Nie udało się odtworzyć wideo MMS. Format może być "
                                + "nieobsługiwany przez telefon.",
                        Toast.LENGTH_LONG).show();
                stopVideoPlayback();
                return true;
            });
            videoView.requestFocus();
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się odtworzyć wideo MMS: "
                    + e.getMessage(), Toast.LENGTH_LONG).show();
            stopVideoPlayback();
        }
    }

    private void stopVideoPlayback() {
        if (playingVideoView != null) {
            try { playingVideoView.stopPlayback(); } catch (Exception ignored) {}
            playingVideoView.setVisibility(View.GONE);
        }
        if (playingVideoThumb != null) {
            playingVideoThumb.setVisibility(View.VISIBLE);
        }
        if (playingVideoButton != null) {
            playingVideoButton.setText("▶");
            playingVideoButton.setContentDescription("Odtwórz wideo MMS");
        }
        playingVideoView = null;
        playingVideoButton = null;
        playingVideoThumb = null;
        playingVideoUri = null;
    }

    /** Wiersz odtwarzacza nagrania w dymku: ▶/⏸, pasek postępu i czas. */
    private View audioPlayerRow(final Uri audio) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Util.dp(this, 48));
        final TextView play = new TextView(this);
        play.setText("▶");
        play.setTextSize(20);
        play.setTextColor(Ui.accentText(this));
        play.setGravity(Gravity.CENTER);
        play.setMinWidth(Util.dp(this, 48));
        play.setMinHeight(Util.dp(this, 48));
        play.setContentDescription("Odtwórz wiadomość głosową");
        final ProgressBar bar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(0);
        Ui.squareProgressBar(this, bar);
        final TextView time = new TextView(this);
        long dur = audioDurationMs(audio);
        time.setText(dur > 0 ? formatDuration(dur) : "🎤");
        time.setTextSize(13);
        time.setTextColor(Ui.muted(this));
        time.setPadding(Util.dp(this, 8), 0, 0, 0);
        play.setOnClickListener(v -> togglePlayback(audio, play, bar, time));
        row.addView(play);
        row.addView(bar, new LinearLayout.LayoutParams(
                Util.dp(this, 130), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(time);
        return row;
    }

    private long audioDurationMs(Uri audio) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(this, audio);
            String d = r.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d == null ? -1 : Long.parseLong(d);
        } catch (Exception e) {
            return -1;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }

    private void togglePlayback(Uri uri, TextView button,
                                ProgressBar bar, TextView time) {
        if (player != null && uri.equals(playingUri)) {
            try {
                if (player.isPlaying()) {
                    player.pause();
                    button.setText(button.getText().toString()
                            .startsWith("▶") ? button.getText() : "▶");
                    if (bar != null) button.setText("▶");
                    else button.setText("▶ Odsłuchaj");
                    voiceHandler.removeCallbacks(playTick);
                } else {
                    player.start();
                    button.setText(bar != null ? "⏸" : "⏸ Pauza");
                    voiceHandler.post(playTick);
                }
            } catch (Exception ignored) {}
            return;
        }
        stopPlayback();
        try {
            player = new MediaPlayer();
            player.setDataSource(this, uri);
            playingUri = uri;
            playingButton = button;
            playingBar = bar;
            playingTime = time;
            player.setOnCompletionListener(mp -> stopPlayback());
            player.setOnErrorListener((mp, what, extra) -> {
                Toast.makeText(this, "Nie udało się odtworzyć nagrania.",
                        Toast.LENGTH_SHORT).show();
                stopPlayback();
                return true;
            });
            player.prepare();
            player.start();
            button.setText(bar != null ? "⏸" : "⏸ Pauza");
            voiceHandler.removeCallbacks(playTick);
            voiceHandler.post(playTick);
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się odtworzyć nagrania: "
                    + e.getMessage(), Toast.LENGTH_LONG).show();
            stopPlayback();
        }
    }

    private void stopPlayback() {
        voiceHandler.removeCallbacks(playTick);
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
        if (playingButton != null) {
            playingButton.setText(playingBar != null ? "▶" : "▶ Odsłuchaj");
        }
        if (playingBar != null) playingBar.setProgress(0);
        playingUri = null;
        playingButton = null;
        playingBar = null;
        playingTime = null;
    }

    private Bitmap decodeSampled(Uri uri, int maxWidth) {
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
            while (bounds.outWidth / (sample * 2) >= maxWidth && sample < 16) sample *= 2;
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
