package pl.piotr.wiadomosci;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.View;
import android.widget.ImageView;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import android.database.Cursor;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.widget.ScrollView;

public class ComposeActivity extends Activity {

    private EditText numberView;
    private EditText bodyView;
    private LinearLayout attachPreviewBox;
    private Uri pendingImage;
    private Uri pendingVideo;
    private VideoTranscoder.Info pendingVideoInfo;
    private int pendingQuality = MmsQuality.DEFAULT;
    private long pendingImageEstimate = -1;
    private boolean pendingAnimatedOriginal = false;
    private boolean pendingAnimatedTooLarge = false;
    private java.io.File cameraVideoFile;
    private Button sendButton;
    private LinearLayout chipBox;
    private LinearLayout pickerBox;
    private LinearLayout composeBox;
    private TextView titleView;
    /** false = lista wyboru odbiorcy, true = pisanie do wybranego. */
    private boolean composing = false;
    /** Odbiorca z intencji (sms:/udostępnienie): wstecz wychodzi z ekranu. */
    private boolean presetRecipient = false;
    private LinearLayout suggestionsBox;
    private ScrollView suggestionsScroll;
    private TextView suggestionsLabel;
    private List<RecipientSearch.Candidate> candidates = new ArrayList<>();
    private RecipientSearch.Candidate selected;
    private boolean settingNumberProgrammatically = false;
    private boolean candidatesLoaded = false;
    private final Handler debounce = new Handler(Looper.getMainLooper());
    private Runnable pendingSuggest;
    private static final int REQ_PICK_IMAGE = 602;
    private static final int REQ_CONTACTS = 603;
    private static final int REQ_PICK_VIDEO = 604;
    private static final int REQ_RECORD_VIDEO = 605;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (AppLock.gate(this, this::init)) return;
        init();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        AppLock.onActivityResult(requestCode, resultCode);
        if (requestCode == REQ_PICK_IMAGE && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            attachImage(data.getData());
        }
        if (requestCode == REQ_PICK_VIDEO && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            attachVideo(data.getData());
        }
        if (requestCode == REQ_RECORD_VIDEO) {
            if (resultCode == RESULT_OK && cameraVideoFile != null
                    && cameraVideoFile.exists() && cameraVideoFile.length() > 0) {
                attachVideo(Uri.fromFile(cameraVideoFile));
            } else {
                if (cameraVideoFile != null) cameraVideoFile.delete();
                cameraVideoFile = null;
                if (resultCode == RESULT_OK) {
                    Toast.makeText(this, "Aparat nie zapisał nagrania wideo.",
                            Toast.LENGTH_LONG).show();
                }
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CONTACTS) {
            candidatesLoaded = false;
            loadCandidates();
        }
    }

    /** Menu załącznika MMS: zdjęcie, wideo z galerii albo nagranie kamerą. */
    private void showAttachMenu() {
        String[] options = {"Zdjęcie z galerii", "Wideo z galerii",
                "Nagraj wideo kamerą"};
        Ui.dialog(this)
                .setTitle("Załącz do MMS")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) pickImage();
                    else if (which == 1) pickVideo();
                    else recordVideo();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void pickImage() {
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

    private void attachImage(final Uri uri) {
        pendingImage = uri;
        pendingVideo = null;
        pendingVideoInfo = null;
        pendingQuality = Prefs.mmsQuality(this);
        pendingImageEstimate = -1;
        showAttachPreview();
        estimatePendingImage();
    }

    private void estimatePendingImage() {
        final Uri uri = pendingImage;
        final int quality = pendingQuality;
        if (uri == null) return;
        pendingImageEstimate = -1;
        new Thread(() -> {
            long size;
            boolean animatedOriginal = false;
            boolean animatedTooLarge = false;
            try {
                long animatedSize = MmsManager.animatedSize(this, uri);
                int budget = MmsQuality.mediaBudgetBytes(quality,
                        (bodyView == null ? ""
                                : bodyView.getText().toString()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
                if (animatedSize > 0 && animatedSize <= budget) {
                    size = animatedSize;
                    animatedOriginal = true;
                } else {
                    animatedTooLarge = animatedSize > budget;
                    size = MmsManager.compressImage(this, uri, quality,
                            bodyView == null ? ""
                                : bodyView.getText().toString()).length;
                }
            } catch (Exception e) {
                size = -2;
            }
            final boolean readyAnimatedOriginal = animatedOriginal;
            final boolean readyAnimatedTooLarge = animatedTooLarge;
            final long result = size;
            runOnUiThread(() -> {
                if (!uri.equals(pendingImage) || quality != pendingQuality) return;
                pendingImageEstimate = result;
                pendingAnimatedOriginal = readyAnimatedOriginal;
                pendingAnimatedTooLarge = readyAnimatedTooLarge;
                showAttachPreview();
            });
        }).start();
    }

    private void showPendingQualityDialog() {
        Ui.dialog(this)
                .setTitle("Jakość MMS tej wiadomości")
                .setSingleChoiceItems(MmsQuality.DESCRIPTIONS, pendingQuality,
                        (dialog, which) -> {
                            dialog.dismiss();
                            if (which == pendingQuality) return;
                            pendingQuality = which;
                            if (pendingImage != null) {
                                pendingImageEstimate = -1;
                                showAttachPreview();
                                estimatePendingImage();
                            } else if (pendingVideo != null) {
                                final Uri uri = pendingVideo;
                                final int quality = pendingQuality;
                                pendingVideoInfo = null;
                                showAttachPreview();
                                new Thread(() -> {
                                    try {
                                        VideoTranscoder.Info info =
                                                VideoTranscoder.probe(
                                                        this, uri, quality);
                                        runOnUiThread(() -> {
                                            if (!uri.equals(pendingVideo)
                                                    || quality != pendingQuality) return;
                                            pendingVideoInfo = info;
                                            showAttachPreview();
                                        });
                                    } catch (Exception e) {
                                        runOnUiThread(() -> Toast.makeText(
                                                this, e.getMessage(),
                                                Toast.LENGTH_LONG).show());
                                    }
                                }).start();
                            } else {
                                showAttachPreview();
                            }
                        })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void attachVideo(final Uri uri) {
        pendingVideo = uri;
        pendingImage = null;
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
        attachPreviewBox.setBackground(Ui.cardBg(this, Ui.surface(this), 20));
        attachPreviewBox.setPadding(Util.dp(this, 12), Util.dp(this, 8),
                Util.dp(this, 8), Util.dp(this, 8));
        if (sendButton != null) {
            sendButton.setText(pendingVideo != null ? "Wyślij MMS z wideo"
                    : pendingImage != null ? "Wyślij MMS ze zdjęciem"
                    : "Wyślij SMS");
        }
        if (pendingImage == null && pendingVideo == null) {
            attachPreviewBox.setVisibility(View.GONE);
            return;
        }
        attachPreviewBox.setVisibility(View.VISIBLE);
        if (pendingVideo != null) {
            final Uri video = pendingVideo;
            android.widget.FrameLayout thumbBox =
                    new android.widget.FrameLayout(this);
            ImageView iv = VideoUi.thumbnailView(this, video, 96, 64);
            iv.setContentDescription("Podgląd załączonego wideo. "
                    + "Kliknij, aby odtworzyć na pełnym ekranie.");
            thumbBox.addView(iv);
            TextView play = new TextView(this);
            play.setText("▶");
            play.setTextSize(20);
            play.setTextColor(Color.WHITE);
            play.setGravity(Gravity.CENTER);
            play.setBackground(Ui.oval(this, Color.argb(140, 0, 0, 0)));
            play.setMinWidth(Util.dp(this, 48));
            play.setMinHeight(Util.dp(this, 48));
            play.setContentDescription("Odtwórz załączone wideo");
            thumbBox.addView(play, new android.widget.FrameLayout.LayoutParams(
                    Util.dp(this, 48), Util.dp(this, 48), Gravity.CENTER));
            thumbBox.setOnClickListener(v ->
                    VideoUi.showFullscreen(this, video, "Załączone wideo MMS"));
            attachPreviewBox.addView(thumbBox);
            TextView label = new TextView(this);
            label.setText(pendingVideoInfo == null
                    ? "Wideo MMS (jakość " + MmsQuality.name(pendingQuality)
                            + ") — sprawdzanie rozmiaru i jakości…"
                    : pendingVideoInfo.message);
            label.setTextSize(13.5f);
            label.setLineSpacing(0, 1.2f);
            label.setPadding(Util.dp(this, 10), 0, Util.dp(this, 4), 0);
            label.setTextColor(Ui.text(this));
            attachPreviewBox.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else {
            AnimatedImages.AnimImageView iv =
                    new AnimatedImages.AnimImageView(this);
            iv.setAdjustViewBounds(true);
            iv.setMaxHeight(Util.dp(this, 140));
            iv.setMinimumWidth(Util.dp(this, 110));
            iv.setMinimumHeight(Util.dp(this, 80));
            String pendingMime = getContentResolver().getType(pendingImage);
            if (AnimatedImages.maybeAnimatedMime(pendingMime)) {
                AnimatedImages.loadPreview(iv, pendingImage, pendingMime,
                        Util.dp(this, 220), null);
            }
            // Podgląd dekodujemy z ograniczeniem wymiarów (bounds +
            // próbkowanie do ok. 512 px): pełna rozdzielczość zdjęcia
            // 200 MP na wątku UI groziła OOM przy każdym odświeżeniu
            // podglądu (audyt A13, v0.14.1).
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                try (InputStream in = getContentResolver()
                        .openInputStream(pendingImage)) {
                    if (in != null) BitmapFactory.decodeStream(in, null, bounds);
                }
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = MmsQuality.sampleSize(
                            bounds.outWidth, bounds.outHeight, 512);
                    try (InputStream in = getContentResolver()
                            .openInputStream(pendingImage)) {
                        if (in != null) {
                            Bitmap bmp = BitmapFactory.decodeStream(in, null, opts);
                            if (bmp != null) iv.setImageBitmap(bmp);
                        }
                    }
                }
            } catch (Exception ignored) {}
            iv.setContentDescription(AnimatedImages.maybeAnimatedMime(pendingMime) ? "Podgląd załączonej animacji MMS" : "Podgląd załączonego zdjęcia MMS");
            attachPreviewBox.addView(iv);
            TextView label = new TextView(this);
            label.setText((pendingAnimatedOriginal ? "Animacja MMS (oryginał), jakość "
                    : pendingAnimatedTooLarge ? "Animacja za duża na MMS — pójdzie statyczne zdjęcie, jakość "
                    : "Zdjęcie MMS, jakość ")
                    + MmsQuality.name(pendingQuality) + " — "
                    + (pendingImageEstimate > 0
                            ? "ok. " + VideoPlan.formatSize(pendingImageEstimate)
                                    + " po kompresji"
                            : pendingImageEstimate == -2
                                    ? "nie udało się oszacować rozmiaru"
                                    : "szacowanie rozmiaru…"));
            label.setTextSize(13.5f);
            label.setLineSpacing(0, 1.2f);
            label.setPadding(Util.dp(this, 10), 0, Util.dp(this, 4), 0);
            label.setTextColor(Ui.text(this));
            attachPreviewBox.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        TextView qualityButton = new TextView(this);
        qualityButton.setText("Jakość: " + MmsQuality.name(pendingQuality) + " ▾");
        qualityButton.setTextSize(13.5f);
        qualityButton.setTypeface(Typeface.DEFAULT_BOLD);
        qualityButton.setBackground(Ui.ripple(this, Ui.surface(this), 14));
        qualityButton.setFocusable(true);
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
        remove.setTextSize(13.5f);
        remove.setTypeface(Typeface.DEFAULT_BOLD);
        remove.setBackground(Ui.ripple(this, Ui.surface(this), 14));
        remove.setFocusable(true);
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
        back.setBackground(Ui.ripple(this, Ui.topBar(this), 24));
        back.setFocusable(true);
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back);
        titleView = new TextView(this);
        titleView.setText(R.string.title_new_message);
        titleView.setTextSize(Ui.titleSize(this, 20));
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setLetterSpacing(-0.01f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setTextColor(Ui.onTopBar(this));
        header.addView(titleView);
        root.addView(header);

        // ---- Krok 1 (v0.14.3): wybór odbiorcy z listy ----
        // Wyszukiwarka na górze, pod nią ostatnie rozmowy i kontakty
        // telefonu do kliknięcia; ręczny numer też z wyszukiwarki.
        pickerBox = new LinearLayout(this);
        pickerBox.setOrientation(LinearLayout.VERTICAL);
        pickerBox.setPadding(Util.dp(this, 16), Util.dp(this, 12),
                Util.dp(this, 16), Util.dp(this, 8));

        numberView = new EditText(this);
        numberView.setHint("Szukaj: numer lub nazwa kontaktu");
        numberView.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PERSON_NAME);
        numberView.setSingleLine(true);
        numberView.setImeOptions(
                android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        numberView.setContentDescription(
                "Szukaj odbiorcy: wpisz numer telefonu lub nazwę kontaktu");
        numberView.setTextSize(16);
        numberView.setMinHeight(Util.dp(this, 52));
        numberView.setTextColor(Ui.text(this));
        numberView.setHintTextColor(Ui.muted(this));
        numberView.setBackground(Ui.fieldBg(this));
        numberView.setPadding(Util.dp(this, 16), Util.dp(this, 12),
                Util.dp(this, 16), Util.dp(this, 12));
        pickerBox.addView(numberView);

        suggestionsLabel = new TextView(this);
        suggestionsLabel.setTextSize(13);
        suggestionsLabel.setTextColor(Ui.muted(this));
        suggestionsLabel.setPadding(Util.dp(this, 4), Util.dp(this, 10),
                Util.dp(this, 4), Util.dp(this, 4));
        suggestionsLabel.setVisibility(View.GONE);
        pickerBox.addView(suggestionsLabel);

        suggestionsBox = new LinearLayout(this);
        suggestionsBox.setOrientation(LinearLayout.VERTICAL);
        suggestionsScroll = new ScrollView(this);
        suggestionsScroll.addView(suggestionsBox);
        pickerBox.addView(suggestionsScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(pickerBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        numberView.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                if (!settingNumberProgrammatically) scheduleSuggestions();
            }
        });
        numberView.setOnEditorActionListener((v, actionId, event) -> {
            String query = numberView.getText().toString().trim();
            String manual = RecipientSearch.manualNumber(query);
            if (manual != null) {
                selectRecipient(new RecipientSearch.Candidate(
                        manual, manual, false, 0, false));
                return true;
            }
            List<RecipientSearch.Candidate> list =
                    RecipientSearch.suggest(candidates, query, 1);
            if (!list.isEmpty()) {
                selectRecipient(list.get(0));
                return true;
            }
            return false;
        });

        // ---- Krok 2: pisanie do wybranego odbiorcy (chip na górze) ----
        composeBox = new LinearLayout(this);
        composeBox.setOrientation(LinearLayout.VERTICAL);
        composeBox.setPadding(Util.dp(this, 16), Util.dp(this, 12),
                Util.dp(this, 16), Util.dp(this, 12));
        composeBox.setVisibility(View.GONE);

        chipBox = new LinearLayout(this);
        chipBox.setOrientation(LinearLayout.HORIZONTAL);
        chipBox.setGravity(Gravity.CENTER_VERTICAL);
        chipBox.setVisibility(View.GONE);
        composeBox.addView(chipBox);

        // Licznik znaków nad polem pisania (v0.15.0).
        TextView counter = new TextView(this);
        counter.setTextSize(12.5f);
        counter.setTextColor(Ui.muted(this));
        counter.setGravity(Gravity.END);
        counter.setPadding(0, Util.dp(this, 4), Util.dp(this, 2), Util.dp(this, 2));
        counter.setVisibility(Prefs.getBool(this, Prefs.COUNTER, true)
                ? android.view.View.VISIBLE : android.view.View.GONE);
        counter.setText(Util.counterText("", Prefs.getString(this, Prefs.SIGNATURE, "")));
        composeBox.addView(counter);

        bodyView = new EditText(this);
        bodyView.setHint(R.string.hint_message_sms);
        Ui.styleMessageInput(this, bodyView);
        bodyView.setMinLines(4);
        bodyView.setGravity(Gravity.TOP);
        bodyView.setTextSize(16);
        bodyView.setLineSpacing(0, 1.2f);
        bodyView.setTextColor(Ui.text(this));
        bodyView.setHintTextColor(Ui.muted(this));
        bodyView.setBackground(Ui.inputBg(this));
        bodyView.setPadding(Util.dp(this, 16), Util.dp(this, 12),
                Util.dp(this, 16), Util.dp(this, 12));
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bodyLp.topMargin = Util.dp(this, 2);
        composeBox.addView(bodyView, bodyLp);

        attachPreviewBox = new LinearLayout(this);
        attachPreviewBox.setOrientation(LinearLayout.HORIZONTAL);
        attachPreviewBox.setGravity(Gravity.CENTER_VERTICAL);
        attachPreviewBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        previewLp.topMargin = Util.dp(this, 8);
        composeBox.addView(attachPreviewBox, previewLp);

        Button attach = new Button(this);
        attach.setText("Załącz zdjęcie lub wideo (MMS)");
        attach.setTextSize(15);
        attach.setAllCaps(false);
        attach.setMinHeight(Util.dp(this, 52));
        attach.setContentDescription("Załącz zdjęcie lub wideo MMS");
        attach.setTextColor(Ui.accentText(this));
        attach.setBackground(Ui.cardRipple(this, Ui.surfaceVariant(this), 24));
        attach.setOnClickListener(v -> showAttachMenu());
        LinearLayout.LayoutParams attachLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        attachLp.topMargin = Util.dp(this, 8);
        composeBox.addView(attach, attachLp);

        Button schedule = new Button(this);
        schedule.setText("Zaplanuj wysyłkę SMS…");
        schedule.setTextSize(15);
        schedule.setAllCaps(false);
        schedule.setMinHeight(Util.dp(this, 52));
        schedule.setContentDescription("Zaplanuj wysyłkę wiadomości SMS na później");
        schedule.setTextColor(Ui.accentText(this));
        schedule.setBackground(Ui.cardRipple(this, Ui.surfaceVariant(this), 24));
        schedule.setOnClickListener(v -> scheduleMessage());
        LinearLayout.LayoutParams scheduleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scheduleLp.topMargin = Util.dp(this, 8);
        composeBox.addView(schedule, scheduleLp);

        Button send = new Button(this);
        sendButton = send;
        send.setText("Wyślij SMS");
        send.setTextSize(15);
        send.setTypeface(Typeface.DEFAULT_BOLD);
        send.setAllCaps(false);
        send.setMinHeight(Util.dp(this, 52));
        send.setTextColor(Ui.onAccent(this));
        send.setBackground(Ui.ripple(this, Ui.accent(this), 24));
        send.setOnClickListener(v -> send());
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sendLp.topMargin = Util.dp(this, 8);
        bodyView.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                counter.setText(Util.counterText(s.toString(), Prefs.getString(ComposeActivity.this, Prefs.SIGNATURE, "")));
            }
        });
        if (Prefs.getBool(this, Prefs.ENTER_SEND, false)) {
            bodyView.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
            bodyView.setOnEditorActionListener((v, actionId, event) -> {
                send();
                return true;
            });
        }
        composeBox.addView(send, sendLp);
        root.addView(composeBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Ui.applySystemBars(this);
        setContentView(root);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            // Gest wstecz (predictive back): jak przycisk wstecz.
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    this::handleBack);
        }
        // Dolny inset (pasek nawigacji / klawiatura) na korzeniu:
        // działa dla obu kroków (lista i pisanie).
        Ui.applyWindowInsets(root, header, root);
        Ui.applyFont(this, root);
        handleIntent(getIntent());
        loadCandidates();
        if (!composing) scheduleSuggestions();
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    private void handleBack() {
        // Z pisania wracamy do listy wyboru odbiorcy (szkic i załącznik
        // zostają), chyba że odbiorca przyszedł z intencji (sms:).
        if (composing && !presetRecipient) {
            showPicker();
            return;
        }
        finish();
    }

    /** Krok 1: lista ostatnich rozmów i kontaktów z wyszukiwarką. */
    private void showPicker() {
        composing = false;
        presetRecipient = false;
        selected = null;
        chipBox.setVisibility(View.GONE);
        settingNumberProgrammatically = true;
        numberView.setText("");
        settingNumberProgrammatically = false;
        titleView.setText(R.string.title_new_message);
        composeBox.setVisibility(View.GONE);
        pickerBox.setVisibility(View.VISIBLE);
        scheduleSuggestions();
    }

    /** Krok 2: pisanie do wybranego odbiorcy. */
    private void showCompose() {
        composing = true;
        pickerBox.setVisibility(View.GONE);
        composeBox.setVisibility(View.VISIBLE);
        bodyView.requestFocus();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        if (data != null) {
            String ssp = data.getSchemeSpecificPart();
            if (ssp != null) {
                String number = Uri.decode(ssp).split("[?;]")[0].trim();
                if (!number.isEmpty()) {
                    // Odbiorca z intencji (sms:/smsto:): od razu pisanie
                    // z chipem, bez listy wyboru.
                    presetRecipient = true;
                    selectRecipient(new RecipientSearch.Candidate(
                            Util.contactName(this, number), number,
                            false, 0, false));
                }
            }
        }
        Uri stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (stream != null) {
            String type = intent.getType();
            if (type == null) {
                try { type = getContentResolver().getType(stream); }
                catch (Exception ignored) {}
            }
            if (type != null && type.startsWith("video/")) {
                attachVideo(stream);
            } else {
                attachImage(stream);
            }
        }
        String body = intent.getStringExtra("sms_body");
        if (body == null) body = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (body != null) bodyView.setText(body);
    }

    // ---------- lista wyboru odbiorcy ----------

    private void loadCandidates() {
        new Thread(() -> {
            List<RecipientSearch.Candidate> all = new ArrayList<>();
            // Historia rozmów: adresaci wątków z datą ostatniej wiadomości.
            try {
                java.util.Map<String, String> canonical = Util.canonicalAddresses(this);
                Cursor c = getContentResolver().query(Telephony.Threads.CONTENT_URI,
                        new String[]{Telephony.Threads._ID, "recipient_ids",
                                Telephony.Threads.DATE},
                        null, null, Telephony.Threads.DATE + " DESC");
                if (c != null) {
                    try {
                        int count = 0;
                        while (c.moveToNext() && count < 200) {
                            count++;
                            long tid = c.getLong(0);
                            String rids = c.getString(1);
                            long date = c.getLong(2);
                            String addresses = Util.resolveThreadAddresses(
                                    this, tid, rids, canonical);
                            for (String addr : addresses.split(",")) {
                                String a = addr.trim();
                                if (a.isEmpty()) continue;
                                all.add(new RecipientSearch.Candidate(
                                        Util.contactName(this, a), a, true, date, false));
                            }
                        }
                    } finally { c.close(); }
                }
            } catch (Exception ignored) {}
            // Kontakty telefonu (jeśli jest uprawnienie).
            if (Util.hasPerm(this, android.Manifest.permission.READ_CONTACTS)) {
                try {
                    Cursor c = getContentResolver().query(
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                            new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                                    ContactsContract.CommonDataKinds.Phone.NUMBER},
                            null, null,
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
                    if (c != null) {
                        try {
                            int count = 0;
                            while (c.moveToNext() && count < 3000) {
                                count++;
                                String name = c.getString(0);
                                String number = c.getString(1);
                                if (number == null || number.trim().isEmpty()) continue;
                                all.add(new RecipientSearch.Candidate(
                                        name, number, false, 0, true));
                            }
                        } finally { c.close(); }
                    }
                } catch (Exception ignored) {}
            }
            final List<RecipientSearch.Candidate> merged = RecipientSearch.merge(all);
            runOnUiThread(() -> {
                candidates = merged;
                candidatesLoaded = true;
                scheduleSuggestions();
            });
        }).start();
    }

    private void scheduleSuggestions() {
        if (pendingSuggest != null) debounce.removeCallbacks(pendingSuggest);
        pendingSuggest = this::showSuggestions;
        debounce.postDelayed(pendingSuggest, 150);
    }

    /**
     * Lista wyboru odbiorcy (krok 1): puste zapytanie = ostatnie rozmowy
     * + kontakty alfabetycznie; zapytanie = dopasowania po nazwie/numerze
     * oraz wiersz ręcznego numeru. Renderowanie z limitami (30/100/50),
     * dane ładowane w tle — UI nie jest blokowane.
     */
    private void showSuggestions() {
        if (suggestionsBox == null || isFinishing() || composing) return;
        String query = numberView.getText().toString().trim();
        suggestionsBox.removeAllViews();
        if (!candidatesLoaded) {
            suggestionsLabel.setText(
                    "Ładowanie ostatnich rozmów i kontaktów…");
            suggestionsLabel.setVisibility(View.VISIBLE);
        } else {
            suggestionsLabel.setVisibility(View.GONE);
        }
        boolean noContacts = !Util.hasPerm(this,
                android.Manifest.permission.READ_CONTACTS);
        if (query.isEmpty()) {
            List<RecipientSearch.Candidate> recents =
                    RecipientSearch.recentList(candidates, 30);
            if (!recents.isEmpty()) {
                suggestionsBox.addView(sectionHeader("Ostatnie rozmowy"));
                for (RecipientSearch.Candidate cand : recents) {
                    suggestionsBox.addView(suggestionRow(cand));
                }
            }
            List<RecipientSearch.Candidate> contacts =
                    RecipientSearch.contactList(candidates, 100);
            if (!contacts.isEmpty()) {
                suggestionsBox.addView(sectionHeader("Kontakty"));
                for (RecipientSearch.Candidate cand : contacts) {
                    suggestionsBox.addView(suggestionRow(cand));
                }
                int total = RecipientSearch.contactCount(candidates);
                if (total > contacts.size()) {
                    suggestionsBox.addView(infoRow(
                            "Pokazano pierwsze " + contacts.size() + " z "
                                    + total + " kontaktów — wpisz nazwę lub "
                                    + "numer, aby zawęzić listę.", null));
                }
            }
            if (candidatesLoaded && recents.isEmpty() && contacts.isEmpty()) {
                suggestionsBox.addView(infoRow(noContacts
                        ? "Brak ostatnich rozmów. Wpisz numer powyżej, aby "
                                + "napisać do nowej osoby."
                        : "Brak ostatnich rozmów i kontaktów. Wpisz numer "
                                + "powyżej, aby napisać do nowej osoby.", null));
            }
        } else {
            List<RecipientSearch.Candidate> list =
                    RecipientSearch.suggest(candidates, query, 50);
            String manual = RecipientSearch.manualNumber(query);
            boolean manualKnown = false;
            if (manual != null) {
                String key = RecipientSearch.numberKey(manual);
                for (RecipientSearch.Candidate cand : list) {
                    if (RecipientSearch.numberKey(cand.number).equals(key)) {
                        manualKnown = true;
                        break;
                    }
                }
            }
            if (manual != null && !manualKnown) {
                suggestionsBox.addView(manualRow(manual));
            }
            if (!list.isEmpty()) {
                suggestionsBox.addView(sectionHeader("Proponowani odbiorcy"));
                for (RecipientSearch.Candidate cand : list) {
                    suggestionsBox.addView(suggestionRow(cand));
                }
            } else if (manual == null && candidatesLoaded) {
                suggestionsBox.addView(infoRow(
                        "Brak propozycji dla „" + query + "”. Wpisz cały "
                                + "numer telefonu, aby napisać do nowej osoby.",
                        null));
            }
        }
        if (noContacts) {
            suggestionsBox.addView(infoRow(
                    "Bez dostępu do kontaktów lista pokazuje tylko "
                            + "ostatnie rozmowy. Kliknij, aby zezwolić na "
                            + "kontakty i widzieć też książkę telefoniczną.",
                    v -> requestPermissions(
                            new String[]{
                                    android.Manifest.permission.READ_CONTACTS},
                            REQ_CONTACTS)));
        }
        Ui.applyFont(this, suggestionsBox);
    }

    private View sectionHeader(String text) {
        TextView header = new TextView(this);
        header.setText(text);
        Ui.styleSectionLabel(this, header);
        return header;
    }

    private View infoRow(String text, View.OnClickListener onClick) {
        TextView info = new TextView(this);
        info.setText(text);
        info.setTextSize(13.5f);
        info.setTextColor(Ui.muted(this));
        info.setLineSpacing(0, 1.25f);
        info.setPadding(Util.dp(this, 16), Util.dp(this, 12),
                Util.dp(this, 16), Util.dp(this, 12));
        info.setMinHeight(Util.dp(this, 52));
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.setBackground(onClick != null
                ? Ui.cardRipple(this, Ui.surface(this), 20)
                : Ui.cardBg(this, Ui.surface(this), 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 8);
        info.setLayoutParams(lp);
        if (onClick != null) {
            info.setContentDescription("Zezwól na dostęp do kontaktów");
            info.setFocusable(true);
            info.setOnClickListener(onClick);
        }
        return info;
    }

    /** Wiersz ręcznego numeru z wyszukiwarki. */
    private View manualRow(final String number) {
        View row = suggestionRow(new RecipientSearch.Candidate(
                "Napisz do numeru", number, false, 0, false));
        row.setContentDescription("Napisz do numeru " + number);
        row.setOnClickListener(v -> selectRecipient(
                new RecipientSearch.Candidate(number, number,
                        false, 0, false)));
        return row;
    }

    private View suggestionRow(final RecipientSearch.Candidate cand) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.cardRipple(this, Ui.surface(this), 20));
        Ui.applyShadow(this, row, Ui.cardElevationDp(this));
        row.setFocusable(true);
        row.setPadding(Util.dp(this, 12), Ui.pad(this, 8),
                Util.dp(this, 12), Ui.pad(this, 8));
        row.setMinimumHeight(Math.max(Util.dp(this, 48), Ui.pad(this, 60)));
        row.setContentDescription("Wybierz odbiorcę " + cand.name + ", " + cand.number
                + (cand.recent ? ", ostatnia rozmowa" : ""));
        row.addView(Avatars.view(this, cand.name, cand.number, 40));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = Util.dp(this, 12);
        TextView name = new TextView(this);
        name.setText(cand.name);
        name.setTextSize(16);
        name.setTextColor(Ui.text(this));
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView sub = new TextView(this);
        if (cand.name.equals(cand.number)) {
            sub.setText(cand.recent ? "ostatnia rozmowa" : "numer telefonu");
        } else {
            sub.setText(cand.number
                    + (cand.recent ? "  ·  ostatnia rozmowa" : ""));
        }
        sub.setTextSize(13);
        sub.setPadding(0, Util.dp(this, 1), 0, 0);
        sub.setTextColor(cand.recent ? Ui.accentText(this) : Ui.muted(this));
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(sub);
        row.addView(texts, textsLp);
        row.setOnClickListener(v -> selectRecipient(cand));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 4);
        row.setLayoutParams(lp);
        return row;
    }

    /** Wybór odbiorcy z listy: chip + przejście do pisania. */
    private void selectRecipient(RecipientSearch.Candidate cand) {
        selected = cand;
        settingNumberProgrammatically = true;
        numberView.setText(cand.number);
        settingNumberProgrammatically = false;
        chipBox.removeAllViews();
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setBackground(Ui.cardBg(this, Ui.primaryContainer(this), 24));
        chip.setPadding(Util.dp(this, 8), Util.dp(this, 6),
                Util.dp(this, 4), Util.dp(this, 6));
        chip.addView(Avatars.view(this, cand.name, cand.number, 32));
        TextView label = new TextView(this);
        label.setText(cand.name.equals(cand.number)
                ? "  " + cand.number + "  "
                : "  " + cand.name + "  ·  " + cand.number + "  ");
        label.setTextSize(14.5f);
        label.setTextColor(Ui.onPrimaryContainer(this));
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView remove = new TextView(this);
        remove.setText("✕");
        remove.setTextSize(16);
        remove.setTextColor(Ui.accentText(this));
        remove.setGravity(Gravity.CENTER);
        remove.setMinWidth(Util.dp(this, 48));
        remove.setMinHeight(Util.dp(this, 48));
        remove.setContentDescription(
                "Zmień odbiorcę (obecnie " + cand.name + ")");
        remove.setBackground(Ui.ripple(this, Ui.primaryContainer(this), 24));
        remove.setFocusable(true);
        remove.setOnClickListener(v -> showPicker());
        chip.addView(remove);
        chipBox.addView(chip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        chipBox.setVisibility(View.VISIBLE);
        Ui.applyFont(this, chipBox);
        showCompose();
    }

    private void sendVideoMms(final String number, final String body) {
        sendVideoMms(number, body, pendingQuality, pendingVideoInfo);
    }

    private void sendVideoMms(final String number, final String body,
                              final int quality,
                              final VideoTranscoder.Info info) {
        final Uri video = pendingVideo;
        if (video == null || info == null) return;
        Toast.makeText(this, info.asIs
                        ? "Wysyłanie MMS z wideo…"
                        : "Kompresowanie wideo do limitu MMS…",
                Toast.LENGTH_LONG).show();
        new Thread(() -> {
            VideoTranscoder.Prepared prepared = null;
            try {
                prepared = VideoTranscoder.prepare(this, video, info);
                MmsManager.sendVideoFileMms(this, number, body, prepared.file, quality, video);
                runOnUiThread(() -> {
                    clearAttachment();
                    Intent i = new Intent(this, ConversationActivity.class);
                    i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    i.putExtra("thread_id", -1L);
                    i.putExtra("address", number);
                    i.putExtra("title", selected != null ? selected.name
                            : Util.contactName(this, number));
                    startActivity(i);
                    finish();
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

    /** Planuje SMS do wpisanego odbiorcy na wybraną datę i godzinę. */
    private void scheduleMessage() {
        String number = selected != null ? selected.number
                : numberView.getText().toString().trim();
        String body = bodyView.getText().toString().trim();
        if (number.isEmpty()
                || (selected == null && !RecipientSearch.looksLikeNumber(number))) {
            Toast.makeText(this,
                    "Wybierz odbiorcę z listy albo wpisz numer telefonu.",
                    Toast.LENGTH_LONG).show();
            scheduleSuggestions();
            return;
        }
        if (pendingImage != null || pendingVideo != null) {
            Ui.dialog(this)
                    .setTitle("Zaplanować można tylko SMS")
                    .setMessage("Wiadomości MMS ze zdjęciem lub wideo nie da się "
                            + "zaplanować. Wyślij załącznik teraz albo usuń go "
                            + "i zaplanuj sam tekst jako SMS.")
                    .setPositiveButton("Wyślij teraz", (d, w) -> send())
                    .setNegativeButton("Anuluj", null)
                    .show();
            return;
        }
        if (body.isEmpty()) {
            Toast.makeText(this, "Wpisz treść wiadomości.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final String title = selected != null ? selected.name
                : Util.contactName(this, number);
        ScheduledActivity.pickDateTime(this, 0, when -> {
            String error = ScheduledLogic.validate(
                    number, body, when, System.currentTimeMillis());
            if (error != null) {
                Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                return;
            }
            ScheduledMessages.add(this, number, title, body, when);
            Toast.makeText(this,
                    "Zaplanowano wysyłkę do " + title + " na "
                            + Util.formatDateTime(when) + ".",
                    Toast.LENGTH_LONG).show();
            finish();
        });
    }

    private void sendImageMms(final String number, final String body,
                              final Uri image, final int quality) {
        Toast.makeText(this, "Wysyłanie MMS…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                MmsManager.sendImageMms(this, number, body, image, quality);
                runOnUiThread(() -> {
                    Intent i = new Intent(this, ConversationActivity.class);
                    i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    i.putExtra("thread_id", -1L);
                    i.putExtra("address", number);
                    i.putExtra("title", selected != null ? selected.name
                            : Util.contactName(this, number));
                    startActivity(i);
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> offerRetryInHighDialog(
                        "Nie udało się wysłać MMS: " + e.getMessage()
                                + ". Sprawdź dane mobilne i ustawienia APN/MMS u operatora.",
                        quality,
                        () -> sendImageMms(number, body, image,
                                MmsQuality.HIGH)));
            }
        }).start();
    }

    /** Błąd jakości Maksymalnej: propozycja ponowienia w Wysokiej. */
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

    private void send() {
        String number = selected != null ? selected.number
                : numberView.getText().toString().trim();
        String body = bodyView.getText().toString().trim();
        if (number.isEmpty()) {
            Toast.makeText(this, "Wybierz odbiorcę z listy albo wpisz numer telefonu.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (selected == null && !RecipientSearch.looksLikeNumber(number)) {
            Toast.makeText(this,
                    "Wybierz odbiorcę z listy albo wpisz cały numer telefonu.",
                    Toast.LENGTH_LONG).show();
            scheduleSuggestions();
            return;
        }
        if (body.isEmpty() && pendingImage == null && pendingVideo == null) {
            Toast.makeText(this,
                    "Wpisz treść wiadomości albo załącz zdjęcie lub wideo.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (pendingVideo != null) {
            if (pendingVideoInfo == null) {
                Toast.makeText(this,
                        "Chwila — jeszcze sprawdzam rozmiar i jakość wideo.",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            Ui.dialog(this)
                    .setTitle("Wysłać wideo MMS?")
                    .setMessage(pendingVideoInfo.message
                            + "\n\nWysyłka MMS zależy od operatora i może "
                            + "być płatna jak zwykły MMS.")
                    .setPositiveButton("Wyślij",
                            (d, w) -> sendVideoMms(number, body))
                    .setNegativeButton("Anuluj", null)
                    .show();
            return;
        }
        if (pendingImage != null) {
            sendImageMms(number, body, pendingImage, pendingQuality);
            return;
        }
        try {
            Util.sendSms(this, number, body);
            Toast.makeText(this, "Wysyłanie SMS do " + number + "…", Toast.LENGTH_SHORT).show();
            Intent i = new Intent(this, ConversationActivity.class);
            i.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            i.putExtra("thread_id", -1L);
            i.putExtra("address", number);
            i.putExtra("title", selected != null ? selected.name
                        : Util.contactName(this, number));
            startActivity(i);
            finish();
        } catch (Exception e) {
            Toast.makeText(this, "Nie udało się wysłać: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
