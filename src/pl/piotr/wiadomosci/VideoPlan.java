package pl.piotr.wiadomosci;

/**
 * Plan kompresji wideo do limitu MMS — czysta logika bez Androida,
 * testowalna na JVM (tests/VideoPlanTest.java).
 *
 * Limit MMS u polskich operatorów to zwykle ok. 300 KB na całą
 * wiadomość (Orange/T-Mobile do ok. 600 KB), więc cel zależy od
 * wybranej jakości MMS (MmsQuality): Oszczędna ok. 100 KB / 15 s,
 * Wysoka ok. 280 KB / 30 s, Maksymalna ok. 580 KB / 60 s.
 * Dłuższe nagrania są przycinane — przy dłuższym czasie bitrate
 * spadłby poniżej czytelności. Rozdzielczość dobieramy do bitrate:
 * krótkie wideo może mieć 640 px (Maksymalna do 960 px), długie
 * schodzi do 256 px.
 */
public final class VideoPlan {
    private VideoPlan() {}

    /** Docelowy rozmiar części wideo MMS dla jakości Wysokiej (bajty). */
    public static final int TARGET_BYTES = 280 * 1024;
    /** Twardy limit dla jakości Wysokiej (wynik kompresji go nie przekracza). */
    public static final int MAX_BYTES = 295_000 - 1024;
    /** Maksymalna długość wideo MMS dla jakości Wysokiej; dłuższe przycinane. */
    public static final long MAX_DURATION_MS = 30000;

    /** Docelowy rozmiar części wideo dla wybranej jakości MMS. */
    public static int targetBytes(int quality) {
        return MmsQuality.targetBytes(quality);
    }

    /**
     * Twardy limit wyniku kompresji dla jakości: poniżej bramki całego
     * PDU (MmsQuality.hardLimitBytes) o zapas na nagłówki PDU/SMIL,
     * żeby przygotowane wideo nie było odrzucane dopiero przy wysyłce
     * (v0.14.1; wcześniej cel + 15 KiB przekraczał limit operatora
     * liczony dziesiętnie, np. Wysoka 295 KiB = 302 080 B &gt; 300 KB).
     * Przekroczenie przy transkodowaniu ponawia próbę z niższym bitrate.
     */
    public static int maxBytes(int quality) {
        return MmsQuality.hardLimitBytes(quality) - 1024;
    }

    /** Maksymalna długość wideo dla jakości. */
    public static long maxDurationMs(int quality) {
        return MmsQuality.videoMaxDurationMs(quality);
    }
    /** Zapas na nagłówki kontenera MP4 i PDU MMS. */
    public static final int OVERHEAD_BYTES = 12 * 1024;
    /** Bitrate dźwięku AAC po kompresji (mono, czytelna mowa). */
    public static final int AUDIO_BITRATE = 24000;
    /** Minimalny sensowny bitrate obrazu; poniżej przycinamy czas. */
    public static final int MIN_VIDEO_BITRATE = 48000;
    /** Maksymalny bitrate obrazu dla jakości Wysokiej. */
    public static final int MAX_VIDEO_BITRATE = 900000;

    /** Maksymalny bitrate obrazu dla jakości (krótkie klipy). */
    public static int maxVideoBitrate(int quality) {
        switch (MmsQuality.safe(quality)) {
            case MmsQuality.ECO: return 450000;
            case MmsQuality.MAX: return 1800000;
            default: return MAX_VIDEO_BITRATE;
        }
    }

    /** Wynik planowania kompresji jednego wideo. */
    public static final class Plan {
        public int outWidth;
        public int outHeight;
        public int videoBitrate;
        public int audioBitrate;      // 0 = bez dźwięku
        public int fps;
        public long durationMs;       // długość po przycięciu
        public boolean trimmed;       // czy przycinamy względem oryginału
        public long estimatedBytes;   // szacowany rozmiar pliku MP4
        public int quality = MmsQuality.DEFAULT; // jakość MMS planu

        /** Krótki opis po polsku, np. „320×240, 0:10, ok. 268 KB”. */
        public String describe() {
            return outWidth + "×" + outHeight + ", "
                    + formatDuration(durationMs) + ", ok. "
                    + formatSize(estimatedBytes);
        }
    }

    /**
     * Planuje kompresję wideo o podanych wymiarach (po uwzględnieniu
     * rotacji z metadanych), długości i obecności dźwięku.
     * Nieznana długość (<= 0) jest traktowana jak limit 30 s.
     */
    public static Plan plan(int width, int height, long durationMs,
                            boolean hasAudio) {
        return plan(width, height, durationMs, hasAudio, 1.0,
                MmsQuality.DEFAULT);
    }

    /** Plan kompresji dla wybranej jakości MMS. */
    public static Plan plan(int width, int height, long durationMs,
                            boolean hasAudio, int quality) {
        return plan(width, height, durationMs, hasAudio, 1.0, quality);
    }

    /**
     * Jak wyżej, ale z mnożnikiem bitrate (ponowna próba kompresji,
     * gdy pierwszy wynik przekroczył limit: scale < 1).
     */
    public static Plan plan(int width, int height, long durationMs,
                            boolean hasAudio, double scale) {
        return plan(width, height, durationMs, hasAudio, scale,
                MmsQuality.DEFAULT);
    }

    /** Jak wyżej, z jakością MMS (limit rozmiaru i długości). */
    public static Plan plan(int width, int height, long durationMs,
                            boolean hasAudio, double scale, int quality) {
        quality = MmsQuality.safe(quality);
        if (width <= 0) width = 640;
        if (height <= 0) height = 480;
        long maxMs = maxDurationMs(quality);
        long sourceMs = durationMs > 0 ? durationMs : maxMs;
        long effectiveMs = Math.min(sourceMs, maxMs);
        int audioBitrate = hasAudio ? AUDIO_BITRATE : 0;
        int videoBitrate = videoBitrateFor(effectiveMs, audioBitrate, scale,
                quality);
        // Za długie wideo przy minimalnym bitrate nie zmieści się
        // w limicie — przycinamy czas tak, aby się zmieściło.
        if (videoBitrate < MIN_VIDEO_BITRATE) {
            long budgetBits = (long) (targetBytes(quality) - OVERHEAD_BYTES) * 8;
            long totalBitrate = (long) ((MIN_VIDEO_BITRATE + audioBitrate)
                    / Math.max(0.3, Math.min(1.0, scale)));
            effectiveMs = Math.max(1000, budgetBits * 1000 / totalBitrate);
            videoBitrate = MIN_VIDEO_BITRATE;
        }
        Plan p = new Plan();
        p.quality = quality;
        p.durationMs = effectiveMs;
        p.trimmed = effectiveMs < sourceMs;
        p.audioBitrate = audioBitrate;
        p.videoBitrate = videoBitrate;
        p.fps = videoBitrate >= 160000 ? 24 : (videoBitrate >= 90000 ? 20 : 15);
        int maxDim = maxDimensionFor(videoBitrate, quality);
        int[] dims = scaledDimensions(width, height, maxDim);
        p.outWidth = dims[0];
        p.outHeight = dims[1];
        p.estimatedBytes = OVERHEAD_BYTES
                + (long) (videoBitrate + audioBitrate) * effectiveMs / 8000;
        return p;
    }

    /** Bitrate obrazu mieszczący się w budżecie dla danego czasu. */
    static int videoBitrateFor(long durationMs, int audioBitrate, double scale) {
        return videoBitrateFor(durationMs, audioBitrate, scale,
                MmsQuality.DEFAULT);
    }

    static int videoBitrateFor(long durationMs, int audioBitrate, double scale,
                               int quality) {
        long budgetBits = (long) (targetBytes(quality) - OVERHEAD_BYTES) * 8;
        long total = budgetBits * 1000 / Math.max(1, durationMs);
        long video = (long) ((total - audioBitrate)
                * Math.max(0.3, Math.min(1.0, scale)));
        int cap = maxVideoBitrate(quality);
        if (video > cap) video = cap;
        return (int) Math.max(0, video);
    }

    /** Najdłuższy bok obrazu dobrany do bitrate (czytelność > rozdzielczość). */
    static int maxDimensionFor(int videoBitrate) {
        return maxDimensionFor(videoBitrate, MmsQuality.DEFAULT);
    }

    static int maxDimensionFor(int videoBitrate, int quality) {
        if (MmsQuality.safe(quality) == MmsQuality.MAX) {
            if (videoBitrate >= 1200000) return 960;
            if (videoBitrate >= 700000) return 854;
            if (videoBitrate >= 420000) return 640;
        }
        if (videoBitrate >= 420000) return 640;
        if (videoBitrate >= 260000) return 480;
        if (videoBitrate >= 150000) return 352;
        if (videoBitrate >= 90000) return 320;
        return 256;
    }

    /**
     * Skaluje wymiary do najdłuższego boku maxDim, zachowując proporcje.
     * Wynik zawsze parzysty (wymóg kodeka H.264) i co najmniej 96 px,
     * nigdy nie powiększa oryginału.
     */
    public static int[] scaledDimensions(int width, int height, int maxDim) {
        if (width <= 0) width = maxDim;
        if (height <= 0) height = maxDim;
        double scale = Math.min(1.0,
                (double) maxDim / Math.max(width, height));
        int w = even(Math.round(width * scale));
        int h = even(Math.round(height * scale));
        return new int[]{Math.max(96, w), Math.max(96, h)};
    }

    private static int even(long v) {
        int i = (int) v;
        return i % 2 == 0 ? i : i + 1;
    }

    /**
     * Czy oryginał można wysłać bez transkodowania: mały plik MP4/H.264
     * (mime video/mp4), w limicie rozmiaru, czasu i rozdzielczości.
     */
    public static boolean canSendAsIs(long fileBytes, String mimeType,
                                      int width, int height, long durationMs) {
        return canSendAsIs(fileBytes, mimeType, width, height, durationMs,
                MmsQuality.DEFAULT);
    }

    /** Jak wyżej, dla wybranej jakości MMS. */
    public static boolean canSendAsIs(long fileBytes, String mimeType,
                                      int width, int height, long durationMs,
                                      int quality) {
        if (fileBytes <= 0 || fileBytes > targetBytes(quality)) return false;
        if (mimeType == null || !mimeType.startsWith("video/mp4")) return false;
        if (durationMs > maxDurationMs(quality)) return false;
        int maxDim = MmsQuality.safe(quality) == MmsQuality.MAX ? 1280 : 854;
        return Math.max(width, height) <= maxDim;
    }

    /** Czas w formacie m:ss (np. 0:10, 1:05). */
    public static String formatDuration(long ms) {
        long sec = Math.max(0, Math.round(ms / 1000.0));
        return (sec / 60) + ":" + (sec % 60 < 10 ? "0" : "") + (sec % 60);
    }

    /** Rozmiar po polsku: B, KB albo MB z przecinkiem dziesiętnym. */
    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return Math.round(bytes / 1024.0) + " KB";
        double mb = bytes / (1024.0 * 1024.0);
        return String.format(java.util.Locale.forLanguageTag("pl-PL"),
                "%.1f MB", mb);
    }

    /**
     * Czytelny komunikat o jakości/rozmiarze przed wysyłką, np.
     * „Wideo zostanie skompresowane do 320×240 (0:10, ok. 268 KB)…”
     */
    public static String qualityMessage(Plan p, long sourceDurationMs,
                                        long sourceBytes, boolean asIs) {
        return qualityMessage(p, sourceDurationMs, sourceBytes, asIs,
                p == null ? MmsQuality.DEFAULT : p.quality);
    }

    /** Jak wyżej, z nazwą jakości i jej limitem w komunikacie. */
    public static String qualityMessage(Plan p, long sourceDurationMs,
                                        long sourceBytes, boolean asIs,
                                        int quality) {
        if (asIs) {
            return "Wideo mieści się w limicie MMS i zostanie wysłane bez "
                    + "kompresji (" + formatDuration(sourceDurationMs)
                    + ", " + formatSize(sourceBytes) + ").";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Wideo zostanie skompresowane do ").append(p.describe())
                .append(" (jakość ").append(MmsQuality.name(quality))
                .append(", limit MMS ok. ")
                .append(Math.round((targetBytes(quality) + 20 * 1024) / 1024.0))
                .append(" KB) — jakość będzie wyraźnie niższa niż oryginału");
        if (sourceBytes > 0) {
            sb.append(" (").append(formatSize(sourceBytes)).append(")");
        }
        sb.append(".");
        if (p.trimmed) {
            sb.append(" Nagranie dłuższe niż ")
                    .append(formatDuration(maxDurationMs(quality)))
                    .append(" zostanie przycięte do pierwszych ")
                    .append(formatDuration(p.durationMs)).append(".");
        }
        return sb.toString();
    }
}
