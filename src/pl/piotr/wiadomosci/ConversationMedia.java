package pl.piotr.wiadomosci;

import android.os.Handler;
import android.os.Looper;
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
import android.widget.ProgressBar;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.media.MediaMetadataRetriever;
import android.Manifest;
import android.content.pm.PackageManager;
import java.io.File;
import java.nio.file.Files;

import android.widget.FrameLayout;

/**
 * Media w rozmowie: nagrywanie i odsłuch wiadomości głosowych,
 * odtwarzacze audio/wideo w dymkach oraz odczyt głosowy (TTS).
 * Trzyma stan nagrywania i odtwarzania (jeden odtwarzacz naraz).
 *
 * Wydzielone z ConversationActivity (refaktoryzacja bez zmiany
 * zachowania): metody przeniesione w całości, hostem jest ekran
 * rozmowy przekazany w konstruktorze jako {@code a}.
 */
final class ConversationMedia {

    private final ConversationActivity a;

    ConversationMedia(ConversationActivity activity) {
        this.a = activity;
    }

    int voiceQuality = MmsQuality.DEFAULT;
    private android.speech.tts.TextToSpeech tts;
    LinearLayout voiceBox;
    private MediaRecorder recorder;
    File voiceFile;
    private long voiceStartedAt;
    private long voiceDurationMs;
    boolean voiceRecording;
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

    /** Odczyt głosowy wiadomości (TTS systemowy, polski jeśli dostępny). */
    void speakMessage(final String text) {
        if (text == null || text.trim().isEmpty()) return;
        if (tts != null) {
            tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH,
                    null, "wiadomosc");
            return;
        }
        tts = new android.speech.tts.TextToSpeech(a, status -> {
            if (status == android.speech.tts.TextToSpeech.SUCCESS && tts != null) {
                tts.setLanguage(new java.util.Locale("pl", "PL"));
                tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH,
                        null, "wiadomosc");
            } else {
                Toast.makeText(a, "Brak syntezatora mowy na telefonie.",
                        Toast.LENGTH_LONG).show();
            }
        });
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

    void onMicClicked() {
        if (voiceRecording) return;
        if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            startRecording();
            return;
        }
        Ui.dialog(a)
                .setTitle("Wiadomość głosowa")
                .setMessage("Aby nagrać wiadomość głosową, aplikacja potrzebuje "
                        + "dostępu do mikrofonu. Nagrywanie działa tylko po "
                        + "dotknięciu przycisku mikrofonu, a nagranie wyślesz "
                        + "sam jako MMS do wybranego odbiorcy.")
                .setPositiveButton("Zezwól", (d, w) -> a.requestPermissions(
                        new String[]{Manifest.permission.RECORD_AUDIO},
                        a.REQ_RECORD_AUDIO))
                .setNegativeButton("Anuluj", null)
                .show();
    }

    void startRecording() {
        stopPlayback();
        voiceQuality = Prefs.mmsQuality(a);
        try {
            voiceFile = new File(a.getCacheDir(),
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
            Toast.makeText(a, "Nie udało się rozpocząć nagrywania: "
                    + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private TextView voiceButton(String label, String desc, View.OnClickListener click) {
        TextView b = new TextView(a);
        b.setText(label);
        b.setTextSize(15);
        b.setTextColor(Ui.accentText(a));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Util.dp(a, 48));
        b.setPadding(Util.dp(a, 12), Util.dp(a, 8),
                Util.dp(a, 12), Util.dp(a, 8));
        b.setContentDescription(desc);
        b.setOnClickListener(click);
        return b;
    }

    private void showRecordingBar(long elapsedMs) {
        if (voiceBox == null) return;
        voiceBox.removeAllViews();
        voiceBox.setVisibility(View.VISIBLE);
        TextView label = new TextView(a);
        label.setText("🔴 Nagrywanie… " + formatDuration(elapsedMs) + " / "
                + formatDuration(MmsQuality.voiceMaxDurationMs(voiceQuality))
                + " (jakość " + MmsQuality.name(voiceQuality) + ")");
        label.setTextSize(15);
        label.setTextColor(Ui.text(a));
        voiceBox.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        voiceBox.addView(voiceButton("⏹ Stop", "Zatrzymaj nagrywanie",
                v -> stopRecording()));
        voiceBox.addView(voiceButton("✕ Anuluj", "Anuluj nagrywanie",
                v -> cancelRecording()));
        Ui.applyFont(a, voiceBox);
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
            Toast.makeText(a, "Nagranie było za krótkie.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        releaseRecorder();
        if (voiceFile == null || !voiceFile.exists() || voiceFile.length() == 0) {
            hideVoiceBox();
            Toast.makeText(a, "Nagranie nie powiodło się.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        showVoicePreview();
    }

    void cancelRecording() {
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

    void showVoicePreview() {
        voiceBox.removeAllViews();
        voiceBox.setVisibility(View.VISIBLE);
        TextView label = new TextView(a);
        label.setText("🎤 Wiadomość głosowa " + formatDuration(voiceDurationMs));
        label.setTextSize(15);
        label.setTextColor(Ui.text(a));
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
        Ui.applyFont(a, voiceBox);
    }

    private void sendVoiceMms() {
        if (a.address.isEmpty()) {
            Toast.makeText(a, "Brak numeru odbiorcy.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (voiceFile == null || !voiceFile.exists()) return;
        stopPlayback();
        a.stickToBottom = true;
        File file = voiceFile;
        voiceFile = null;
        hideVoiceBox();
        a.startSend(a.input.getText().toString().trim(), null, null, null, file);
    }

    void sendVoiceMmsNow(final String body, final File file,
                                 final String addr, final int quality) {
        Toast.makeText(a, "Wysyłanie wiadomości głosowej…",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                byte[] amr = Files.readAllBytes(file.toPath());
                MmsManager.sendAudioMms(a, addr, body, amr, quality);
                a.runOnUiThread(() -> {
                    try { file.delete(); } catch (Exception ignored) {}
                    a.clearInputIfMatches(body);
                    if (a.scroll != null) {
                        a.scroll.postDelayed(a::loadMessages, 800);
                    }
                });
            } catch (Exception e) {
                a.runOnUiThread(() -> Toast.makeText(a,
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
    View videoPlayerView(final Uri video) {
        FrameLayout box = new FrameLayout(a);
        box.setBackground(Ui.rounded(a, Color.BLACK, 16));
        int width = Util.dp(a, 260);
        int height = Util.dp(a, 160);
        final android.widget.VideoView videoView =
                new android.widget.VideoView(a);
        videoView.setVisibility(View.GONE);
        box.addView(videoView, new FrameLayout.LayoutParams(width, height));
        final ImageView thumb = new ImageView(a);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        String cacheKey = video + "@video";
        Bitmap cached = a.THUMB_CACHE.get(cacheKey);
        if (cached == null) {
            cached = VideoTranscoder.thumbnail(a, video, width);
            if (cached != null) a.THUMB_CACHE.put(cacheKey, cached);
        }
        if (cached != null) thumb.setImageBitmap(cached);
        thumb.setContentDescription("Miniatura wideo MMS");
        box.addView(thumb, new FrameLayout.LayoutParams(width, height));
        final TextView play = new TextView(a);
        play.setText("▶");
        play.setTextSize(24);
        play.setTextColor(Color.WHITE);
        play.setGravity(Gravity.CENTER);
        play.setBackground(Ui.oval(Color.argb(150, 0, 0, 0)));
        play.setMinWidth(Util.dp(a, 56));
        play.setMinHeight(Util.dp(a, 56));
        play.setContentDescription("Odtwórz wideo MMS");
        box.addView(play, new FrameLayout.LayoutParams(
                Util.dp(a, 56), Util.dp(a, 56), Gravity.CENTER));
        long dur = VideoTranscoder.durationMs(a, video);
        TextView time = new TextView(a);
        time.setText("🎬 " + (dur > 0 ? VideoPlan.formatDuration(dur) : "Wideo"));
        time.setTextSize(12.5f);
        time.setTextColor(Color.WHITE);
        time.setBackground(Ui.rounded(a, Color.argb(150, 0, 0, 0), 10));
        time.setPadding(Util.dp(a, 8), Util.dp(a, 3),
                Util.dp(a, 8), Util.dp(a, 3));
        FrameLayout.LayoutParams timeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        timeLp.setMargins(Util.dp(a, 8), 0, 0, Util.dp(a, 8));
        box.addView(time, timeLp);
        TextView fullscreen = new TextView(a);
        fullscreen.setText("⛶");
        fullscreen.setTextSize(20);
        fullscreen.setTextColor(Color.WHITE);
        fullscreen.setGravity(Gravity.CENTER);
        fullscreen.setBackground(Ui.oval(Color.argb(150, 0, 0, 0)));
        fullscreen.setMinWidth(Util.dp(a, 48));
        fullscreen.setMinHeight(Util.dp(a, 48));
        fullscreen.setContentDescription("Odtwórz wideo na pełnym ekranie");
        FrameLayout.LayoutParams fsLp = new FrameLayout.LayoutParams(
                Util.dp(a, 48), Util.dp(a, 48),
                Gravity.BOTTOM | Gravity.END);
        fsLp.setMargins(0, 0, Util.dp(a, 8), Util.dp(a, 8));
        box.addView(fullscreen, fsLp);
        play.setOnClickListener(v ->
                toggleVideoPlayback(video, videoView, thumb, play));
        thumb.setOnClickListener(v ->
                toggleVideoPlayback(video, videoView, thumb, play));
        videoView.setOnClickListener(v ->
                toggleVideoPlayback(video, videoView, thumb, play));
        fullscreen.setOnClickListener(v -> {
            stopVideoPlayback();
            VideoUi.showFullscreen(a, video, "Wideo MMS");
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height);
        lp.bottomMargin = Util.dp(a, 4);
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
                Toast.makeText(a,
                        "Nie udało się odtworzyć wideo MMS. Format może być "
                                + "nieobsługiwany przez telefon.",
                        Toast.LENGTH_LONG).show();
                stopVideoPlayback();
                return true;
            });
            videoView.requestFocus();
        } catch (Exception e) {
            Toast.makeText(a, "Nie udało się odtworzyć wideo MMS: "
                    + e.getMessage(), Toast.LENGTH_LONG).show();
            stopVideoPlayback();
        }
    }

    void stopVideoPlayback() {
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
    View audioPlayerRow(final Uri audio) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Util.dp(a, 48));
        final TextView play = new TextView(a);
        play.setText("▶");
        play.setTextSize(20);
        play.setTextColor(Ui.accentText(a));
        play.setGravity(Gravity.CENTER);
        play.setMinWidth(Util.dp(a, 48));
        play.setMinHeight(Util.dp(a, 48));
        play.setContentDescription("Odtwórz wiadomość głosową");
        final ProgressBar bar = new ProgressBar(a, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(0);
        Ui.squareProgressBar(a, bar);
        final TextView time = new TextView(a);
        long dur = audioDurationMs(audio);
        time.setText(dur > 0 ? formatDuration(dur) : "🎤");
        time.setTextSize(13);
        time.setTextColor(Ui.muted(a));
        time.setPadding(Util.dp(a, 8), 0, 0, 0);
        play.setOnClickListener(v -> togglePlayback(audio, play, bar, time));
        row.addView(play);
        row.addView(bar, new LinearLayout.LayoutParams(
                Util.dp(a, 130), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(time);
        return row;
    }

    private long audioDurationMs(Uri audio) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(a, audio);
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
                    button.setContentDescription("Odtwórz wiadomość głosową");
                    voiceHandler.removeCallbacks(playTick);
                } else {
                    player.start();
                    button.setText(bar != null ? "⏸" : "⏸ Pauza");
                    button.setContentDescription("Wstrzymaj wiadomość głosową");
                    voiceHandler.post(playTick);
                }
            } catch (Exception ignored) {}
            return;
        }
        stopPlayback();
        try {
            player = new MediaPlayer();
            player.setDataSource(a, uri);
            playingUri = uri;
            playingButton = button;
            playingBar = bar;
            playingTime = time;
            player.setOnCompletionListener(mp -> stopPlayback());
            player.setOnErrorListener((mp, what, extra) -> {
                Toast.makeText(a, "Nie udało się odtworzyć nagrania.",
                        Toast.LENGTH_SHORT).show();
                stopPlayback();
                return true;
            });
            player.prepare();
            player.start();
            button.setText(bar != null ? "⏸" : "⏸ Pauza");
            button.setContentDescription("Wstrzymaj wiadomość głosową");
            voiceHandler.removeCallbacks(playTick);
            voiceHandler.post(playTick);
        } catch (Exception e) {
            Toast.makeText(a, "Nie udało się odtworzyć nagrania: "
                    + e.getMessage(), Toast.LENGTH_LONG).show();
            stopPlayback();
        }
    }

    void stopPlayback() {
        voiceHandler.removeCallbacks(playTick);
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
        if (playingButton != null) {
            playingButton.setText(playingBar != null ? "▶" : "▶ Odsłuchaj");
            playingButton.setContentDescription("Odtwórz wiadomość głosową");
        }
        if (playingBar != null) playingBar.setProgress(0);
        playingUri = null;
        playingButton = null;
        playingBar = null;
        playingTime = null;
    }
}
