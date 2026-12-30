package pl.piotr.wiadomosci;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import android.widget.FrameLayout;

/**
 * Załączniki MMS rozmowy: menu załączania, wybór zdjęcia/wideo/pliku,
 * aparat, dyktowanie, jakość MMS tej wiadomości i pasek podglądu
 * załącznika. Trzyma własny stan oczekującego załącznika; ekran
 * rozmowy (host) czyta go przy wysyłce przez pole {@code attachments}.
 *
 * Wydzielone z ConversationActivity (refaktoryzacja bez zmiany
 * zachowania): metody przeniesione w całości, hostem jest ekran
 * rozmowy przekazany w konstruktorze jako {@code a}.
 */
final class ConversationAttachments {

    private final ConversationActivity a;

    ConversationAttachments(ConversationActivity activity) {
        this.a = activity;
    }

    LinearLayout attachPreviewBox;
    Uri pendingImage;
    Uri pendingVideo;
    Uri pendingFile;
    VideoTranscoder.Info pendingVideoInfo;
    // Jakość MMS tej jednej wiadomości (start: ustawienie globalne).
    int pendingQuality = MmsQuality.DEFAULT;
    long pendingImageEstimate = -1; // bajty po kompresji, -1 = liczenie
    boolean pendingAnimatedOriginal = false;
    boolean pendingAnimatedTooLarge = false;
    java.io.File cameraVideoFile;
    java.io.File cameraPhotoFile;

    void showAttachMenu() {
        String[] options = {"Zrób zdjęcie aparatem", "Zdjęcie z galerii",
                "Wideo z galerii", "Nagraj wideo kamerą",
                "Plik (PDF, vCard, TXT, CSV, ZIP)", "Dyktuj wiadomość"};
        Ui.dialog(a)
                .setTitle("Załącz do MMS")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) takePhoto();
                    else if (which == 1) pickImage();
                    else if (which == 2) pickVideo();
                    else if (which == 3) recordVideo();
                    else if (which == 4) pickFile();
                    else dictate();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void pickImage() {
        // Photo Picker systemowy (Android 13+), bez uprawnienia do zdjęć;
        // na starszych wersjach klasyczny wybór pliku.
        try {
            a.startActivityForResult(Intent.createChooser(
                    VideoUi.pickImageIntent(), "Wybierz zdjęcie MMS"),
                    a.REQ_PICK_IMAGE);
        } catch (Exception e) {
            Toast.makeText(a, "Nie udało się otworzyć wyboru zdjęcia.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Szybki aparat (v0.22.0): zdjęcie aplikacją aparatu, bez CAMERA. */
    private void takePhoto() {
        cameraPhotoFile = new java.io.File(MmsFileProvider.mmsDir(a),
                "aparat_" + System.currentTimeMillis() + ".jpg");
        try {
            Uri uri = MmsFileProvider.uriForFile(cameraPhotoFile);
            Intent i = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(android.content.ClipData.newUri(
                    a.getContentResolver(), "Zdjęcie MMS", uri));
            a.startActivityForResult(i, a.REQ_CAMERA_PHOTO);
        } catch (Exception e) {
            cameraPhotoFile = null;
            Toast.makeText(a, "Nie udało się otworzyć aparatu.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Dyktowanie (v0.22.0): systemowe rozpoznawanie mowy, bez RECORD_AUDIO. */
    private void dictate() {
        try {
            Intent i = new Intent(
                    android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "pl-PL");
            i.putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT,
                    "Dyktuj wiadomość");
            a.startActivityForResult(i, a.REQ_DICTATE);
        } catch (Exception e) {
            Toast.makeText(a,
                    "Na tym telefonie nie ma systemowego dyktowania.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void pickVideo() {
        try {
            a.startActivityForResult(Intent.createChooser(
                    VideoUi.pickVideoIntent(), "Wybierz wideo MMS"),
                    a.REQ_PICK_VIDEO);
        } catch (Exception e) {
            // Photo Picker bez wideo na tym telefonie: klasyczny wybór pliku.
            try {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("video/*");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                a.startActivityForResult(Intent.createChooser(i,
                        "Wybierz wideo MMS"), a.REQ_PICK_VIDEO);
            } catch (Exception e2) {
                Toast.makeText(a, "Nie udało się otworzyć wyboru wideo.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void recordVideo() {
        // Nagrywa aplikacja aparatu (intent), bez uprawnienia CAMERA.
        cameraVideoFile = VideoUi.cameraOutputFile(a);
        try {
            a.startActivityForResult(
                    VideoUi.recordVideoIntent(a, cameraVideoFile),
                    a.REQ_RECORD_VIDEO);
        } catch (Exception e) {
            cameraVideoFile = null;
            Toast.makeText(a,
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
            a.startActivityForResult(Intent.createChooser(i,
                    "Wybierz plik MMS"), a.REQ_PICK_FILE);
        } catch (Exception e) {
            Toast.makeText(a, "Nie udało się otworzyć wyboru pliku.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Załącza zdjęcie: podgląd + szacowany rozmiar po kompresji. */
    void attachImage(final Uri uri) {
        pendingImage = uri;
        pendingVideo = null;
        pendingFile = null;
        pendingVideoInfo = null;
        pendingQuality = Prefs.mmsQuality(a);
        pendingImageEstimate = -1;
        showAttachPreview();
        estimatePendingImage();
    }

    /** Liczy w tle rozmiar zdjęcia po kompresji w wybranej jakości. */
    void estimatePendingImage() {
        final Uri uri = pendingImage;
        final int quality = pendingQuality;
        if (uri == null) return;
        pendingImageEstimate = -1;
        new Thread(() -> {
            long size;
            boolean animatedOriginal = false;
            boolean animatedTooLarge = false;
            try {
                long animatedSize = MmsManager.animatedSize(a, uri);
                int budget = MmsQuality.mediaBudgetBytes(quality,
                        (a.input == null ? "" : a.input.getText().toString()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
                if (animatedSize > 0 && animatedSize <= budget) {
                    size = animatedSize;
                    animatedOriginal = true;
                } else {
                    animatedTooLarge = animatedSize > budget;
                    size = MmsManager.compressImage(a, uri, quality,
                            a.input == null ? "" : a.input.getText().toString()).length;
                }
            } catch (Exception e) {
                size = -2;
            }
            final boolean readyAnimatedOriginal = animatedOriginal;
            final boolean readyAnimatedTooLarge = animatedTooLarge;
            final long result = size;
            a.runOnUiThread(() -> {
                if (!uri.equals(pendingImage) || quality != pendingQuality) return;
                pendingImageEstimate = result;
                pendingAnimatedOriginal = readyAnimatedOriginal;
                pendingAnimatedTooLarge = readyAnimatedTooLarge;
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
        Ui.dialog(a)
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
                        VideoTranscoder.probe(a, uri, quality);
                a.runOnUiThread(() -> {
                    if (!uri.equals(pendingVideo)
                            || quality != pendingQuality) return;
                    pendingVideoInfo = info;
                    showAttachPreview();
                });
            } catch (Exception e) {
                a.runOnUiThread(() -> Toast.makeText(a, e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /** Załącza wideo: podgląd + sprawdzenie metadanych i planu kompresji. */
    void attachVideo(final Uri uri) {
        pendingVideo = uri;
        pendingImage = null;
        pendingFile = null;
        pendingVideoInfo = null;
        pendingQuality = Prefs.mmsQuality(a);
        showAttachPreview();
        new Thread(() -> {
            try {
                VideoTranscoder.Info info =
                        VideoTranscoder.probe(a, uri, pendingQuality);
                a.runOnUiThread(() -> {
                    if (!uri.equals(pendingVideo)) return;
                    pendingVideoInfo = info;
                    showAttachPreview();
                });
            } catch (Exception e) {
                a.runOnUiThread(() -> {
                    if (!uri.equals(pendingVideo)) return;
                    pendingVideo = null;
                    pendingVideoInfo = null;
                    showAttachPreview();
                    Toast.makeText(a, e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    void clearAttachment() {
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

    void showAttachPreview() {
        a.updateSendButtonState();
        if (attachPreviewBox == null) return;
        attachPreviewBox.removeAllViews();
        attachPreviewBox.setBackground(Ui.cardBg(a, Ui.surface(a), 20));
        attachPreviewBox.setPadding(Util.dp(a, 12), Util.dp(a, 8),
                Util.dp(a, 8), Util.dp(a, 8));
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        previewLp.setMargins(Util.dp(a, 12), Util.dp(a, 6),
                Util.dp(a, 12), Util.dp(a, 2));
        attachPreviewBox.setLayoutParams(previewLp);
        if (pendingImage == null && pendingVideo == null && pendingFile == null) {
            attachPreviewBox.setVisibility(View.GONE);
            return;
        }
        attachPreviewBox.setVisibility(View.VISIBLE);
        if (pendingVideo != null) {
            final Uri video = pendingVideo;
            FrameLayout thumbBox = new FrameLayout(a);
            ImageView iv = VideoUi.thumbnailView(a, video, 96, 64);
            iv.setContentDescription("Podgląd załączonego wideo. "
                    + "Kliknij, aby odtworzyć na pełnym ekranie.");
            thumbBox.addView(iv);
            TextView play = new TextView(a);
            play.setText("▶");
            play.setTextSize(20);
            play.setTextColor(Color.WHITE);
            play.setGravity(Gravity.CENTER);
            play.setBackground(Ui.oval(a, Color.argb(140, 0, 0, 0)));
            play.setMinWidth(Util.dp(a, 48));
            play.setMinHeight(Util.dp(a, 48));
            play.setContentDescription("Odtwórz załączone wideo");
            thumbBox.addView(play, new FrameLayout.LayoutParams(
                    Util.dp(a, 48), Util.dp(a, 48), Gravity.CENTER));
            thumbBox.setContentDescription(
                    "Odtwórz załączone wideo na pełnym ekranie");
            thumbBox.setOnClickListener(v ->
                    VideoUi.showFullscreen(a, video, "Załączone wideo MMS"));
            attachPreviewBox.addView(thumbBox);
            TextView label = new TextView(a);
            label.setText(pendingVideoInfo == null
                    ? "Wideo MMS (jakość " + MmsQuality.name(pendingQuality)
                            + ") — sprawdzanie rozmiaru i jakości…"
                    : pendingVideoInfo.message);
            label.setTextSize(13.5f);
            label.setLineSpacing(0, 1.2f);
            label.setPadding(Util.dp(a, 10), 0, Util.dp(a, 4), 0);
            label.setTextColor(Ui.text(a));
            attachPreviewBox.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else if (pendingFile != null) {
            TextView label = new TextView(a);
            String mime = a.getContentResolver().getType(pendingFile);
            label.setText("Plik MMS ("
                    + AttachmentLogic.displayLabel(mime, null)
                    + "), jakość " + MmsQuality.name(pendingQuality));
            label.setTextSize(13.5f);
            label.setLineSpacing(0, 1.2f);
            label.setPadding(Util.dp(a, 4), 0, Util.dp(a, 4), 0);
            label.setTextColor(Ui.text(a));
            attachPreviewBox.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else {
            AnimatedImages.AnimImageView iv =
                    new AnimatedImages.AnimImageView(a);
            iv.setAdjustViewBounds(true);
            iv.setMaxHeight(Util.dp(a, 110));
            iv.setMinimumWidth(Util.dp(a, 110));
            iv.setMinimumHeight(Util.dp(a, 80));
            String mime = a.getContentResolver().getType(pendingImage);
            AnimatedImages.loadPreview(iv, pendingImage, mime,
                    Util.dp(a, 200),
                    () -> a.decodeSampled(pendingImage, Util.dp(a, 200)));
            iv.setContentDescription(AnimatedImages.maybeAnimatedMime(mime)
                    ? "Podgląd załączonej animacji MMS"
                    : "Podgląd załączonego zdjęcia MMS");
            attachPreviewBox.addView(iv);
            TextView label = new TextView(a);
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
            label.setPadding(Util.dp(a, 10), 0, Util.dp(a, 4), 0);
            label.setTextColor(Ui.text(a));
            attachPreviewBox.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        TextView qualityButton = new TextView(a);
        qualityButton.setText("Jakość: " + MmsQuality.name(pendingQuality) + " ▾");
        qualityButton.setTextSize(13.5f);
        qualityButton.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        qualityButton.setBackground(Ui.ripple(a, Ui.surface(a), 14));
        qualityButton.setFocusable(true);
        qualityButton.setTextColor(Ui.accentText(a));
        qualityButton.setGravity(Gravity.CENTER);
        qualityButton.setMinWidth(Util.dp(a, 48));
        qualityButton.setMinHeight(Util.dp(a, 48));
        qualityButton.setPadding(Util.dp(a, 8), Util.dp(a, 6),
                Util.dp(a, 8), Util.dp(a, 6));
        qualityButton.setContentDescription(
                "Zmień jakość MMS tej wiadomości, obecnie "
                        + MmsQuality.name(pendingQuality));
        qualityButton.setOnClickListener(v -> showPendingQualityDialog());
        attachPreviewBox.addView(qualityButton);
        TextView remove = new TextView(a);
        remove.setText("✕ Usuń");
        remove.setTextSize(13.5f);
        remove.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        remove.setBackground(Ui.ripple(a, Ui.surface(a), 14));
        remove.setFocusable(true);
        remove.setTextColor(Ui.accentText(a));
        remove.setGravity(Gravity.CENTER);
        remove.setMinWidth(Util.dp(a, 48));
        remove.setMinHeight(Util.dp(a, 48));
        remove.setPadding(Util.dp(a, 8), Util.dp(a, 6),
                Util.dp(a, 8), Util.dp(a, 6));
        remove.setContentDescription(pendingVideo != null
                ? "Usuń załączone wideo" : "Usuń załączone zdjęcie");
        remove.setOnClickListener(v -> clearAttachment());
        attachPreviewBox.addView(remove);
        Ui.applyFont(a, attachPreviewBox);
    }
}
