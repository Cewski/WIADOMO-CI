package pl.piotr.wiadomosci;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;

/**
 * Kompresja wideo do limitu MMS wg wybranej jakości (MmsQuality:
 * Oszczędna ok. 100 KB/15 s, Wysoka ok. 280 KB/30 s, Maksymalna
 * ok. 580 KB/60 s) przez MediaCodec + MediaMuxer: obraz transkodowany
 * do H.264 o niższej rozdzielczości i bitrate wg planu VideoPlan,
 * dźwięk do AAC mono 24 kb/s, dłuższe nagrania przycinane. Mały plik
 * MP4 mieszczący się w limicie wysyłamy bez transkodowania, ale po
 * remuksie usuwającym metadane kontenera (w tym lokalizację GPS,
 * czas i urządzenie — v0.14.1, audyt A12); gdy remuks się nie uda,
 * wideo jest transkodowane zamiast wysyłane z metadanymi.
 *
 * Bezpieczny fallback: gdy transkodowanie się nie uda (nietypowy
 * kodek, błąd enkodera), prepare() rzuca wyjątek z czytelnym polskim
 * komunikatem, a oryginał nie jest wysyłany po cichu w za dużym
 * rozmiarze. Wywoływać poza wątkiem UI.
 */
public final class VideoTranscoder {
    private VideoTranscoder() {}

    /** Informacje o wybranym wideo i planie jego kompresji. */
    public static final class Info {
        public long bytes = -1;
        public long durationMs = 0;
        public int width = 0;      // po uwzględnieniu rotacji
        public int height = 0;
        public int rotation = 0;
        public String mime = "";
        public boolean hasAudio = false;
        public boolean asIs = false;
        public int quality = MmsQuality.DEFAULT;
        public VideoPlan.Plan plan;
        public String message = "";
    }

    /** Gotowy plik wideo do wysłania jako część MMS. */
    public static final class Prepared {
        public File file;
        public long bytes;
        public int width;
        public int height;
        public long durationMs;
        public boolean trimmed;
        public boolean transcoded;
        public boolean audioKept;
        public boolean audioDropped;
        public String description = "";
    }

    /** Czyta metadane wideo i planuje kompresję wg jakości z ustawień. */
    public static Info probe(Context ctx, Uri uri) throws Exception {
        return probe(ctx, uri, Prefs.mmsQuality(ctx));
    }

    /** Czyta metadane wideo i planuje kompresję dla wybranej jakości. */
    public static Info probe(Context ctx, Uri uri, int quality) throws Exception {
        Info info = new Info();
        info.quality = MmsQuality.safe(quality);
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(ctx, uri);
            info.durationMs = parseLong(r.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION));
            int w = (int) parseLong(r.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h = (int) parseLong(r.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            info.rotation = (int) parseLong(r.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
            String mime = r.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
            info.mime = mime == null ? "" : mime;
            if (info.rotation == 90 || info.rotation == 270) {
                info.width = h;
                info.height = w;
            } else {
                info.width = w;
                info.height = h;
            }
        } catch (Exception e) {
            throw new Exception("Wybrany plik nie jest wideo albo nie da się "
                    + "go odczytać.");
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
        // Ścieżki: czy jest dźwięk i jaki kodek obrazu.
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(ctx, uri, null);
            boolean hasVideo = false;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                String mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                if (mime.startsWith("video/")) {
                    hasVideo = true;
                    if (info.mime.isEmpty() || info.mime.startsWith("video/")) {
                        // Do decyzji „bez kompresji” liczy się kontener,
                        // ale kodek inny niż H.264 i tak transkodujemy.
                        if (!MediaFormat.MIMETYPE_VIDEO_AVC.equals(mime)) {
                            info.mime = mime;
                        }
                    }
                } else if (mime.startsWith("audio/")) {
                    info.hasAudio = true;
                }
            }
            if (!hasVideo) {
                throw new Exception("Wybrany plik nie zawiera obrazu wideo.");
            }
        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().contains("nie zawiera")) {
                throw e;
            }
            // Brak dostępu do ścieżek nie przekreśla próby transkodowania.
        } finally {
            ex.release();
        }
        info.bytes = fileSize(ctx, uri);
        if (info.mime.isEmpty()) {
            String type = ctx.getContentResolver().getType(uri);
            info.mime = type == null ? "" : type;
        }
        info.plan = VideoPlan.plan(info.width, info.height,
                info.durationMs, info.hasAudio, info.quality);
        info.asIs = VideoPlan.canSendAsIs(info.bytes, info.mime,
                info.width, info.height, info.durationMs, info.quality);
        info.message = VideoPlan.qualityMessage(info.plan, info.durationMs,
                Math.max(0, info.bytes), info.asIs, info.quality);
        return info;
    }

    private static long parseLong(String s) {
        try { return s == null ? 0 : Long.parseLong(s); }
        catch (Exception e) { return 0; }
    }

    private static long fileSize(Context ctx, Uri uri) {
        try (ParcelFileDescriptor fd =
                     ctx.getContentResolver().openFileDescriptor(uri, "r")) {
            if (fd != null && fd.getStatSize() > 0) return fd.getStatSize();
        } catch (Exception ignored) {}
        try (android.database.Cursor c = ctx.getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.SIZE},
                null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } catch (Exception ignored) {}
        return -1;
    }

    /** Miniatura (kadr) wideo do podglądu; null, gdy się nie uda. */
    public static Bitmap thumbnail(Context ctx, Uri uri, int maxWidthPx) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(ctx, uri);
            Bitmap frame = r.getFrameAtTime(0,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame == null) return null;
            if (frame.getWidth() > maxWidthPx && frame.getWidth() > 0) {
                int h = Math.max(1,
                        frame.getHeight() * maxWidthPx / frame.getWidth());
                Bitmap scaled = Bitmap.createScaledBitmap(
                        frame, maxWidthPx, h, true);
                if (scaled != frame) frame.recycle();
                return scaled;
            }
            return frame;
        } catch (Exception e) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }

    /** Długość wideo w ms albo -1. */
    public static long durationMs(Context ctx, Uri uri) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(ctx, uri);
            long d = parseLong(r.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION));
            return d > 0 ? d : -1;
        } catch (Exception e) {
            return -1;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }

    /**
     * Przygotowuje plik wideo do wysyłki: kopię oryginału (gdy mieści
     * się w limicie) albo transkodowany MP4. Przy przekroczeniu limitu
     * ponawia kompresję z niższym bitrate.
     */
    public static Prepared prepare(Context ctx, Uri uri, Info info)
            throws Exception {
        File dir = new File(ctx.getCacheDir(), "wideo");
        if (!dir.exists()) dir.mkdirs();
        String stamp = Long.toString(System.currentTimeMillis(), 36);
        if (info.asIs) {
            File out = new File(dir, "wideo_" + stamp + ".mp4");
            try {
                // Bez transkodowania, ale z usuniętymi metadanymi
                // kontenera (GPS/czas/urządzenie): remuks ścieżek do
                // nowego MP4. Kopiowanie bajt w bajt zostawiałoby
                // atomy lokalizacji oryginału (audyt A12).
                remuxStripMetadata(ctx, uri, out, info.rotation);
                if (out.length() == 0
                        || out.length() > VideoPlan.maxBytes(info.quality)) {
                    throw new Exception("Wideo po usunięciu metadanych "
                            + "przekracza limit MMS.");
                }
                Prepared p = new Prepared();
                p.file = out;
                p.bytes = out.length();
                p.width = info.width;
                p.height = info.height;
                p.durationMs = info.durationMs;
                p.transcoded = false;
                p.audioKept = info.hasAudio;
                p.description = info.width + "×" + info.height + ", "
                        + VideoPlan.formatDuration(info.durationMs) + ", "
                        + VideoPlan.formatSize(p.bytes)
                        + " (bez kompresji, bez metadanych)";
                return p;
            } catch (Exception e) {
                // Remuks się nie udał: transkodujemy jak zwykle poniżej,
                // zamiast wysyłać oryginał z metadanymi albo rezygnować.
                out.delete();
            }
        }
        double[] scales = {1.0, 0.75, 0.55};
        Exception lastError = null;
        for (double scale : scales) {
            VideoPlan.Plan plan = VideoPlan.plan(info.width, info.height,
                    info.durationMs, info.hasAudio, scale, info.quality);
            File out = new File(dir, "wideo_" + stamp + "_"
                    + (int) (scale * 100) + ".mp4");
            try {
                Prepared p = transcode(ctx, uri, info, plan, out);
                if (p.bytes <= VideoPlan.maxBytes(info.quality)) return p;
                out.delete();
                lastError = new Exception("Skompresowane wideo nadal jest "
                        + "za duże na MMS (" + VideoPlan.formatSize(p.bytes)
                        + ").");
            } catch (Exception e) {
                out.delete();
                lastError = e;
                // Błąd kodeka nie naprawi się niższym bitrate — przerywamy,
                // chyba że to przekroczenie rozmiaru.
                if (e.getMessage() == null
                        || !e.getMessage().contains("za duże")) {
                    break;
                }
            }
        }
        throw new Exception("Nie udało się skompresować wideo do limitu MMS. "
                + (lastError == null ? "" : lastError.getMessage() + " ")
                + "Spróbuj krótszego nagrania albo wyślij zdjęcie.");
    }

    /**
     * Remuks oryginału do nowego MP4 bez metadanych kontenera: kopiujemy
     * tylko próbki ścieżek obrazu i dźwięku przez MediaMuxer, który nie
     * przenosi lokalizacji/czasu/urządzenia z oryginału. Orientację
     * zachowujemy jako wskazówkę muxera. Znaczniki czasu normalizujemy
     * do zera wspólnym przesunięciem, żeby A/V się nie rozjechało.
     */
    private static void remuxStripMetadata(Context ctx, Uri uri, File out,
                                           int rotation) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaMuxer muxer = null;
        try {
            extractor.setDataSource(ctx, uri, null);
            int videoTrack = -1;
            int audioTrack = -1;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                String mime = extractor.getTrackFormat(i)
                        .getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                if (mime.startsWith("video/") && videoTrack < 0) videoTrack = i;
                else if (mime.startsWith("audio/") && audioTrack < 0) audioTrack = i;
            }
            if (videoTrack < 0) throw new Exception("Brak ścieżki wideo.");
            extractor.selectTrack(videoTrack);
            if (audioTrack >= 0) extractor.selectTrack(audioTrack);
            muxer = new MediaMuxer(out.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outVideo = muxer.addTrack(extractor.getTrackFormat(videoTrack));
            int outAudio = audioTrack >= 0
                    ? muxer.addTrack(extractor.getTrackFormat(audioTrack)) : -1;
            if (rotation == 90 || rotation == 180 || rotation == 270) {
                muxer.setOrientationHint(rotation);
            }
            muxer.start();
            ByteBuffer buffer = ByteBuffer.allocate(2 * 1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long firstPts = -1;
            boolean wrote = false;
            while (true) {
                int track = extractor.getSampleTrackIndex();
                if (track < 0) break;
                long pts = extractor.getSampleTime();
                if (firstPts < 0) firstPts = Math.max(0, pts);
                buffer.clear();
                int size = extractor.readSampleData(buffer, 0);
                if (size < 0) break;
                info.offset = 0;
                info.size = size;
                info.presentationTimeUs = Math.max(0, pts - firstPts);
                info.flags = (extractor.getSampleFlags()
                        & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                muxer.writeSampleData(track == videoTrack ? outVideo : outAudio,
                        buffer, info);
                wrote = true;
                if (!extractor.advance()) break;
            }
            if (!wrote) throw new Exception("Puste wideo po remuksie.");
        } finally {
            if (muxer != null) {
                try { muxer.stop(); } catch (Exception ignored) {}
                muxer.release();
            }
            extractor.release();
        }
    }

    /** Transkoduje obraz (i dźwięk, jeśli jest) oraz łączy ścieżki w MP4. */
    private static Prepared transcode(Context ctx, Uri uri, Info info,
                                      VideoPlan.Plan plan, File out)
            throws Exception {
        File videoTemp = new File(out.getParentFile(),
                out.getName() + ".video.mp4");
        File audioTemp = new File(out.getParentFile(),
                out.getName() + ".audio.mp4");
        boolean audioKept = false;
        boolean audioDropped = false;
        try {
            transcodeVideoTrack(ctx, uri, plan, info.rotation, videoTemp);
            if (info.hasAudio && plan.audioBitrate > 0) {
                try {
                    transcodeAudioTrack(ctx, uri, plan, audioTemp);
                    audioKept = audioTemp.length() > 0;
                } catch (Exception e) {
                    // Dźwięk, którego nie da się przekodować, pomijamy —
                    // wideo bez dźwięku jest lepsze niż brak wysyłki,
                    // a użytkownik zobaczy to w opisie przed wysyłką.
                    audioDropped = true;
                    audioTemp.delete();
                }
            }
            if (audioKept) {
                remux(videoTemp, audioTemp, out);
            } else if (!videoTemp.renameTo(out)) {
                copyFile(videoTemp, out);
            }
        } finally {
            videoTemp.delete();
            audioTemp.delete();
        }
        if (out.length() == 0) {
            throw new Exception("Kompresja wideo dała pusty plik.");
        }
        Prepared p = new Prepared();
        p.file = out;
        p.bytes = out.length();
        p.width = plan.outWidth;
        p.height = plan.outHeight;
        p.durationMs = plan.durationMs;
        p.trimmed = plan.trimmed;
        p.transcoded = true;
        p.audioKept = audioKept;
        p.audioDropped = audioDropped;
        p.description = plan.outWidth + "×" + plan.outHeight + ", "
                + VideoPlan.formatDuration(plan.durationMs) + ", "
                + VideoPlan.formatSize(p.bytes)
                + (plan.trimmed ? " (przycięte)" : "")
                + (audioDropped ? ", bez dźwięku" : "");
        return p;
    }

    private static void copyFile(File from, File to) throws Exception {
        try (InputStream in = new java.io.FileInputStream(from);
             OutputStream os = new FileOutputStream(to)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
    }

    // ------------------------------------------------------------------
    // Ścieżka obrazu: dekoder -> skalowanie/rotacja YUV -> enkoder H.264
    // ------------------------------------------------------------------

    private static void transcodeVideoTrack(Context ctx, Uri uri,
                                            VideoPlan.Plan plan, int rotation,
                                            File out) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        MediaCodec encoder = null;
        MediaMuxer muxer = null;
        try {
            extractor.setDataSource(ctx, uri, null);
            int track = -1;
            MediaFormat sourceFormat = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    track = i;
                    sourceFormat = f;
                    break;
                }
            }
            if (track < 0 || sourceFormat == null) {
                throw new Exception("Brak ścieżki wideo w pliku.");
            }
            extractor.selectTrack(track);
            String mime = sourceFormat.getString(MediaFormat.KEY_MIME);
            decoder = MediaCodec.createDecoderByType(mime);
            decoder.configure(sourceFormat, null, null, 0);
            decoder.start();

            encoder = createVideoEncoder(plan);
            encoder.start();

            muxer = new MediaMuxer(out.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int muxerTrack = -1;
            boolean muxerStarted = false;

            long trimUs = plan.durationMs * 1000L;
            long frameIntervalUs = 1000000L / Math.max(1, plan.fps);
            long lastQueuedPts = -frameIntervalUs;
            boolean inputDone = false;
            boolean decoderDone = false;
            boolean encoderEosQueued = false;
            boolean encoderDone = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long deadline = System.currentTimeMillis() + 180000;

            while (!encoderDone) {
                if (System.currentTimeMillis() > deadline) {
                    throw new Exception("Kompresja wideo trwała za długo.");
                }
                // 1) Zasil dekoder próbkami ze źródła (do limitu czasu).
                if (!inputDone) {
                    int inIndex = decoder.dequeueInputBuffer(10000);
                    if (inIndex >= 0) {
                        ByteBuffer in = decoder.getInputBuffer(inIndex);
                        long pts = extractor.getSampleTime();
                        if (pts < 0 || pts > trimUs) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            int size = extractor.readSampleData(in, 0);
                            if (size < 0) {
                                decoder.queueInputBuffer(inIndex, 0, 0, 0,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputDone = true;
                            } else {
                                decoder.queueInputBuffer(inIndex, 0, size, pts, 0);
                                extractor.advance();
                            }
                        }
                    }
                }
                // 2) Odbierz klatkę z dekodera i przekaż enkoderowi.
                if (!decoderDone) {
                    int outIndex = decoder.dequeueOutputBuffer(info, 10000);
                    if (outIndex >= 0) {
                        boolean eos = (info.flags
                                & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        if (info.size > 0 && info.presentationTimeUs <= trimUs
                                && info.presentationTimeUs
                                        >= lastQueuedPts + frameIntervalUs * 3 / 4) {
                            queueFrame(decoder, outIndex, encoder, plan,
                                    rotation, info.presentationTimeUs);
                            lastQueuedPts = info.presentationTimeUs;
                        }
                        decoder.releaseOutputBuffer(outIndex, false);
                        if (eos) decoderDone = true;
                    }
                }
                // 2b) Po końcu dekodera wyślij EOS do enkodera
                // (ponawiamy, aż enkoder zwolni bufor wejściowy).
                if (decoderDone && !encoderEosQueued) {
                    int encIn = encoder.dequeueInputBuffer(10000);
                    if (encIn >= 0) {
                        encoder.queueInputBuffer(encIn, 0, 0,
                                Math.max(0, lastQueuedPts),
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        encoderEosQueued = true;
                    }
                }
                // 3) Odbierz skompresowane dane enkodera do muxera.
                int encOut = encoder.dequeueOutputBuffer(info, 10000);
                if (encOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (!muxerStarted) {
                        muxerTrack = muxer.addTrack(encoder.getOutputFormat());
                        muxer.start();
                        muxerStarted = true;
                    }
                } else if (encOut >= 0) {
                    ByteBuffer data = encoder.getOutputBuffer(encOut);
                    if (muxerStarted && info.size > 0 && data != null) {
                        data.position(info.offset);
                        data.limit(info.offset + info.size);
                        muxer.writeSampleData(muxerTrack, data, info);
                    }
                    boolean eos = (info.flags
                            & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    encoder.releaseOutputBuffer(encOut, false);
                    if (eos) encoderDone = true;
                }
            }
            if (!muxerStarted) {
                throw new Exception("Enkoder wideo nie wyprodukował danych.");
            }
        } catch (Exception e) {
            if (e.getMessage() != null && (e.getMessage().contains("ścieżki")
                    || e.getMessage().contains("za długo")
                    || e.getMessage().contains("Enkoder"))) {
                throw e;
            }
            throw new Exception("Nie udało się przekodować obrazu wideo ("
                    + e.getClass().getSimpleName() + ").");
        } finally {
            if (muxer != null) {
                try { muxer.stop(); } catch (Exception ignored) {}
                muxer.release();
            }
            if (encoder != null) {
                try { encoder.stop(); } catch (Exception ignored) {}
                encoder.release();
            }
            if (decoder != null) {
                try { decoder.stop(); } catch (Exception ignored) {}
                decoder.release();
            }
            extractor.release();
        }
    }

    private static MediaCodec createVideoEncoder(VideoPlan.Plan plan)
            throws Exception {
        int colorFormat = chooseEncoderColorFormat();
        // Próbujemy od najlepszej konfiguracji do najprostszej.
        for (int attempt = 0; attempt < 3; attempt++) {
            MediaFormat format = MediaFormat.createVideoFormat(
                    MediaFormat.MIMETYPE_VIDEO_AVC, plan.outWidth, plan.outHeight);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat);
            format.setInteger(MediaFormat.KEY_BIT_RATE, plan.videoBitrate);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, plan.fps);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
            if (attempt == 0) {
                format.setInteger(MediaFormat.KEY_BITRATE_MODE,
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR);
                format.setInteger(MediaFormat.KEY_PROFILE,
                        MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
                format.setInteger(MediaFormat.KEY_LEVEL,
                        MediaCodecInfo.CodecProfileLevel.AVCLevel31);
            } else if (attempt == 1) {
                format.setInteger(MediaFormat.KEY_BITRATE_MODE,
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR);
            }
            MediaCodec encoder = MediaCodec.createEncoderByType(
                    MediaFormat.MIMETYPE_VIDEO_AVC);
            try {
                encoder.configure(format, null, null,
                        MediaCodec.CONFIGURE_FLAG_ENCODE);
                return encoder;
            } catch (Exception e) {
                encoder.release();
                if (attempt == 2) throw e;
            }
        }
        throw new Exception("Brak enkodera H.264 w telefonie.");
    }

    private static int chooseEncoderColorFormat() {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (!info.isEncoder()) continue;
                for (String type : info.getSupportedTypes()) {
                    if (!MediaFormat.MIMETYPE_VIDEO_AVC.equalsIgnoreCase(type)) {
                        continue;
                    }
                    int[] formats = info.getCapabilitiesForType(type)
                            .colorFormats;
                    int fallback = -1;
                    for (int f : formats) {
                        if (f == MediaCodecInfo.CodecCapabilities
                                .COLOR_FormatYUV420Flexible) {
                            return f;
                        }
                        if (f == MediaCodecInfo.CodecCapabilities
                                .COLOR_FormatYUV420SemiPlanar
                                || f == MediaCodecInfo.CodecCapabilities
                                        .COLOR_FormatYUV420Planar) {
                            fallback = f;
                        }
                    }
                    if (fallback > 0) return fallback;
                }
            }
        } catch (Exception ignored) {}
        return MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible;
    }

    /** Skaluje/obraca jedną klatkę i kolejkuje ją do enkodera. */
    private static void queueFrame(MediaCodec decoder, int decoderIndex,
                                   MediaCodec encoder, VideoPlan.Plan plan,
                                   int rotation, long ptsUs) throws Exception {
        Image src = decoder.getOutputImage(decoderIndex);
        if (src == null) {
            throw new Exception("Dekoder nie udostępnił klatki wideo.");
        }
        Frame frame = readFrame(src);
        int encIndex = encoder.dequeueInputBuffer(50000);
        if (encIndex < 0) return; // enkoder zajęty: pomijamy klatkę
        Image dst = encoder.getInputImage(encIndex);
        if (dst == null) {
            encoder.queueInputBuffer(encIndex, 0, 0, ptsUs, 0);
            return;
        }
        writeFrame(frame, dst, plan.outWidth, plan.outHeight, rotation);
        int size = plan.outWidth * plan.outHeight * 3 / 2;
        encoder.queueInputBuffer(encIndex, 0, size, ptsUs, 0);
    }

    /** Klatka YUV420 w pamięci (płaszczyzny Y, U, V o wymiarach źródła). */
    private static final class Frame {
        int width;
        int height;
        byte[] y;
        byte[] u;
        byte[] v;
    }

    private static Frame readFrame(Image image) {
        Rect crop = image.getCropRect();
        int w = crop.width() > 0 ? crop.width() : image.getWidth();
        int h = crop.height() > 0 ? crop.height() : image.getHeight();
        Frame frame = new Frame();
        frame.width = w;
        frame.height = h;
        frame.y = readPlane(image.getPlanes()[0], crop.left, crop.top, w, h);
        int cw = Math.max(1, w / 2);
        int ch = Math.max(1, h / 2);
        frame.u = readPlane(image.getPlanes()[1],
                crop.left / 2, crop.top / 2, cw, ch);
        frame.v = readPlane(image.getPlanes()[2],
                crop.left / 2, crop.top / 2, cw, ch);
        return frame;
    }

    private static byte[] readPlane(Image.Plane plane, int left, int top,
                                    int w, int h) {
        ByteBuffer buffer = plane.getBuffer();
        int base = buffer.position();
        int rowStride = plane.getRowStride();
        int pixelStride = plane.getPixelStride();
        byte[] out = new byte[w * h];
        for (int y = 0; y < h; y++) {
            int row = base + (top + y) * rowStride + left * pixelStride;
            if (pixelStride == 1) {
                int len = row < buffer.limit()
                        ? Math.min(w, buffer.limit() - row) : 0;
                if (len > 0) {
                    ByteBuffer dup = buffer.duplicate();
                    dup.position(row);
                    dup.get(out, y * w, len);
                }
            } else {
                for (int x = 0; x < w; x++) {
                    int idx = row + x * pixelStride;
                    out[y * w + x] = idx < buffer.limit() ? buffer.get(idx) : 0;
                }
            }
        }
        return out;
    }

    private static void writeFrame(Frame src, Image dst, int dstW, int dstH,
                                   int rotation) {
        Image.Plane[] planes = dst.getPlanes();
        // Jasność (Y).
        for (int y = 0; y < dstH; y++) {
            for (int x = 0; x < dstW; x++) {
                int[] c = sourceCoords(x, y, dstW, dstH,
                        src.width, src.height, rotation);
                putSample(planes[0], x, y, src.y[c[1] * src.width + c[0]]);
            }
        }
        // Kolor (U, V) w połowie rozdzielczości.
        int dstCw = Math.max(1, dstW / 2);
        int dstCh = Math.max(1, dstH / 2);
        int srcCw = Math.max(1, src.width / 2);
        int srcCh = Math.max(1, src.height / 2);
        for (int y = 0; y < dstCh; y++) {
            for (int x = 0; x < dstCw; x++) {
                int[] c = sourceCoords(x, y, dstCw, dstCh,
                        srcCw, srcCh, rotation);
                int idx = c[1] * srcCw + c[0];
                putSample(planes[1], x, y, src.u[idx]);
                putSample(planes[2], x, y, src.v[idx]);
            }
        }
    }

    private static void putSample(Image.Plane plane, int x, int y, byte value) {
        ByteBuffer buffer = plane.getBuffer();
        int idx = buffer.position() + y * plane.getRowStride()
                + x * plane.getPixelStride();
        if (idx >= 0 && idx < buffer.capacity()) {
            buffer.put(idx, value);
        }
    }

    /**
     * Współrzędne w zakodowanej klatce dla piksela wynikowego
     * (po obrocie o rotation stopni zgodnie z ruchem wskazówek zegara
     * i przeskalowaniu). Najbliższy sąsiad wystarcza przy MMS.
     */
    static int[] sourceCoords(int dx, int dy, int dstW, int dstH,
                              int srcW, int srcH, int rotation) {
        double u = dstW <= 1 ? 0 : (double) dx / (dstW - 1);
        double v = dstH <= 1 ? 0 : (double) dy / (dstH - 1);
        double su;
        double sv;
        switch (((rotation % 360) + 360) % 360) {
            case 90:  su = v;       sv = 1.0 - u; break;
            case 180: su = 1.0 - u; sv = 1.0 - v; break;
            case 270: su = 1.0 - v; sv = u;       break;
            default:  su = u;       sv = v;       break;
        }
        int cx = (int) Math.round(su * (srcW - 1));
        int cy = (int) Math.round(sv * (srcH - 1));
        cx = Math.max(0, Math.min(srcW - 1, cx));
        cy = Math.max(0, Math.min(srcH - 1, cy));
        return new int[]{cx, cy};
    }

    // ------------------------------------------------------------------
    // Ścieżka dźwięku: dekoder -> PCM mono -> enkoder AAC
    // ------------------------------------------------------------------

    private static void transcodeAudioTrack(Context ctx, Uri uri,
                                            VideoPlan.Plan plan, File out)
            throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        try {
            extractor.setDataSource(ctx, uri, null);
            int track = -1;
            MediaFormat sourceFormat = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    sourceFormat = f;
                    break;
                }
            }
            if (track < 0 || sourceFormat == null) {
                throw new Exception("Brak ścieżki dźwięku.");
            }
            extractor.selectTrack(track);
            decoder = MediaCodec.createDecoderByType(
                    sourceFormat.getString(MediaFormat.KEY_MIME));
            decoder.configure(sourceFormat, null, null, 0);
            decoder.start();

            // Faza 1: dekodowanie do PCM mono 16-bit (maks. 30 s, kilka MB).
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();
            int sampleRate = sourceFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? sourceFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int channels = sourceFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? sourceFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 1;
            long trimUs = plan.durationMs * 1000L;
            boolean inputDone = false;
            boolean outputDone = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long deadline = System.currentTimeMillis() + 120000;
            while (!outputDone) {
                if (System.currentTimeMillis() > deadline) {
                    throw new Exception("Dekodowanie dźwięku trwało za długo.");
                }
                if (!inputDone) {
                    int inIndex = decoder.dequeueInputBuffer(10000);
                    if (inIndex >= 0) {
                        ByteBuffer in = decoder.getInputBuffer(inIndex);
                        long pts = extractor.getSampleTime();
                        if (pts < 0 || pts > trimUs) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            int size = extractor.readSampleData(in, 0);
                            if (size < 0) {
                                decoder.queueInputBuffer(inIndex, 0, 0, 0,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputDone = true;
                            } else {
                                decoder.queueInputBuffer(inIndex, 0, size, pts, 0);
                                extractor.advance();
                            }
                        }
                    }
                }
                int outIndex = decoder.dequeueOutputBuffer(info, 10000);
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = decoder.getOutputFormat();
                    if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    }
                    if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    }
                } else if (outIndex >= 0) {
                    ByteBuffer data = decoder.getOutputBuffer(outIndex);
                    if (data != null && info.size > 0) {
                        data.position(info.offset);
                        data.limit(info.offset + info.size);
                        appendMono(pcm, data, Math.max(1, channels));
                    }
                    boolean eos = (info.flags
                            & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    decoder.releaseOutputBuffer(outIndex, false);
                    if (eos) outputDone = true;
                }
            }
            if (pcm.size() == 0) throw new Exception("Pusty dźwięk.");
            encodeAac(pcm.toByteArray(), sampleRate, plan, out);
        } finally {
            if (decoder != null) {
                try { decoder.stop(); } catch (Exception ignored) {}
                decoder.release();
            }
            extractor.release();
        }
    }

    /** Dokleja PCM 16-bit jako mono (średnia kanałów L/R). */
    private static void appendMono(ByteArrayOutputStream out, ByteBuffer data,
                                   int channels) {
        // PCM z MediaCodec jest w kolejności bajtów urządzenia
        // (little-endian), a ByteBuffer domyślnie jest big-endian.
        data.order(java.nio.ByteOrder.nativeOrder());
        int frameBytes = 2 * channels;
        while (data.remaining() >= frameBytes) {
            int sum = 0;
            int used = Math.min(channels, 2);
            for (int ch = 0; ch < channels; ch++) {
                int sample = data.getShort();
                if (ch < used) sum += sample;
            }
            int mono = sum / used;
            out.write(mono & 0xFF);
            out.write((mono >> 8) & 0xFF);
        }
    }

    private static void encodeAac(byte[] pcm, int sampleRate,
                                  VideoPlan.Plan plan, File out)
            throws Exception {
        MediaFormat format = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE, plan.audioBitrate);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        MediaCodec encoder = MediaCodec.createEncoderByType(
                MediaFormat.MIMETYPE_AUDIO_AAC);
        MediaMuxer muxer = null;
        try {
            encoder.configure(format, null, null,
                    MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();
            muxer = new MediaMuxer(out.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int muxerTrack = -1;
            boolean muxerStarted = false;
            int offset = 0;
            long samplesWritten = 0;
            boolean inputDone = false;
            boolean outputDone = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long deadline = System.currentTimeMillis() + 120000;
            while (!outputDone) {
                if (System.currentTimeMillis() > deadline) {
                    throw new Exception("Kodowanie dźwięku trwało za długo.");
                }
                if (!inputDone) {
                    int inIndex = encoder.dequeueInputBuffer(10000);
                    if (inIndex >= 0) {
                        ByteBuffer in = encoder.getInputBuffer(inIndex);
                        int capacity = in.capacity();
                        int chunk = Math.min(capacity, pcm.length - offset);
                        // Całe próbki 16-bit, maks. jedna ramka AAC (1024).
                        chunk = Math.min(chunk, 2048);
                        if (chunk <= 0) {
                            long pts = samplesWritten * 1000000L / sampleRate;
                            encoder.queueInputBuffer(inIndex, 0, 0, pts,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            in.clear();
                            in.put(pcm, offset, chunk);
                            long pts = samplesWritten * 1000000L / sampleRate;
                            encoder.queueInputBuffer(inIndex, 0, chunk, pts, 0);
                            offset += chunk;
                            samplesWritten += chunk / 2;
                        }
                    }
                }
                int outIndex = encoder.dequeueOutputBuffer(info, 10000);
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (!muxerStarted) {
                        muxerTrack = muxer.addTrack(encoder.getOutputFormat());
                        muxer.start();
                        muxerStarted = true;
                    }
                } else if (outIndex >= 0) {
                    ByteBuffer data = encoder.getOutputBuffer(outIndex);
                    if (muxerStarted && info.size > 0 && data != null) {
                        data.position(info.offset);
                        data.limit(info.offset + info.size);
                        muxer.writeSampleData(muxerTrack, data, info);
                    }
                    boolean eos = (info.flags
                            & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    encoder.releaseOutputBuffer(outIndex, false);
                    if (eos) outputDone = true;
                }
            }
            if (!muxerStarted) throw new Exception("Enkoder AAC bez danych.");
        } finally {
            if (muxer != null) {
                try { muxer.stop(); } catch (Exception ignored) {}
                muxer.release();
            }
            try { encoder.stop(); } catch (Exception ignored) {}
            encoder.release();
        }
    }

    // ------------------------------------------------------------------
    // Łączenie ścieżek obrazu i dźwięku w jeden MP4 (remux)
    // ------------------------------------------------------------------

    private static void remux(File videoFile, File audioFile, File out)
            throws Exception {
        MediaExtractor videoEx = new MediaExtractor();
        MediaExtractor audioEx = new MediaExtractor();
        MediaMuxer muxer = null;
        try {
            videoEx.setDataSource(videoFile.getAbsolutePath());
            audioEx.setDataSource(audioFile.getAbsolutePath());
            int videoTrack = selectTrack(videoEx, "video/");
            int audioTrack = selectTrack(audioEx, "audio/");
            muxer = new MediaMuxer(out.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outVideo = muxer.addTrack(videoEx.getTrackFormat(videoTrack));
            int outAudio = muxer.addTrack(audioEx.getTrackFormat(audioTrack));
            muxer.start();
            ByteBuffer buffer = ByteBuffer.allocate(2 * 1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean videoDone = false;
            boolean audioDone = false;
            while (!videoDone || !audioDone) {
                long videoPts = videoDone ? Long.MAX_VALUE
                        : videoEx.getSampleTime();
                long audioPts = audioDone ? Long.MAX_VALUE
                        : audioEx.getSampleTime();
                if (videoPts < 0) videoDone = true;
                if (audioPts < 0) audioDone = true;
                if (videoDone && audioDone) break;
                if (!videoDone && (audioDone || videoPts <= audioPts)) {
                    writeSample(videoEx, muxer, outVideo, buffer, info);
                    if (!videoEx.advance()) videoDone = true;
                } else if (!audioDone) {
                    writeSample(audioEx, muxer, outAudio, buffer, info);
                    if (!audioEx.advance()) audioDone = true;
                }
            }
        } finally {
            if (muxer != null) {
                try { muxer.stop(); } catch (Exception ignored) {}
                muxer.release();
            }
            videoEx.release();
            audioEx.release();
        }
    }

    private static int selectTrack(MediaExtractor extractor, String prefix)
            throws Exception {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            String mime = extractor.getTrackFormat(i)
                    .getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(prefix)) {
                extractor.selectTrack(i);
                return i;
            }
        }
        throw new Exception("Brak ścieżki " + prefix + " przy łączeniu wideo.");
    }

    private static void writeSample(MediaExtractor extractor, MediaMuxer muxer,
                                    int track, ByteBuffer buffer,
                                    MediaCodec.BufferInfo info) {
        buffer.clear();
        int size = extractor.readSampleData(buffer, 0);
        if (size < 0) return;
        info.offset = 0;
        info.size = size;
        info.presentationTimeUs = Math.max(0, extractor.getSampleTime());
        info.flags = (extractor.getSampleFlags()
                & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
        muxer.writeSampleData(track, buffer, info);
    }
}
