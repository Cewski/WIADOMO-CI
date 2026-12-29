package pl.piotr.wiadomosci;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pobieranie podglądu linku (metadane Open Graph + obraz) z cache
 * w pamięci i na dysku (cacheDir). Działa asynchronicznie, z timeoutami,
 * limitem rozmiaru, ręczną obsługą przekierowań i blokadą adresów
 * prywatnych (SSRF). Żądanie idzie wyłącznie do hosta z linku;
 * treść wiadomości nie jest nigdzie wysyłana.
 *
 * Zgoda (S6): bez zapisanego ustawienia podgląd jest wyłączony, a przy
 * pierwszym linku pytamy użytkownika o zgodę (pobranie ujawnia stronie
 * adres IP i fakt otwarcia rozmowy). Zapisany wybór jest respektowany.
 * Uwaga o SSRF (S7): host jest sprawdzany przed pobraniem i przy każdym
 * przekierowaniu, ale HttpURLConnection rozwiązuje DNS ponownie przy
 * połączeniu, więc teoretyczny DNS rebinding (TOCTOU) pozostaje
 * resztkowym ryzykiem tej architektury.
 */
public final class LinkPreview {
    private LinkPreview() {}

    public interface Callback {
        void onResult(LinkMeta.Meta meta, Bitmap image);
    }

    private static final int TIMEOUT_MS = 5000;
    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_HTML_BYTES = 512 * 1024;
    private static final int MAX_IMAGE_BYTES = 1024 * 1024;
    private static final long CACHE_TTL_MS = 7L * 24 * 3600 * 1000;
    private static final String USER_AGENT = "Wiadomosci/0.15 (Android; podglad linku)";

    private static final ExecutorService EXEC = Executors.newFixedThreadPool(3);
    private static final Map<String, Object[]> MEMORY = new ConcurrentHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static boolean consentDialogShowing = false;

    /** Pobiera podgląd; wynik (także pusty przy błędzie) wraca na wątku UI. */
    public static void load(Context ctx, String url, Callback cb) {
        if (url == null || url.isEmpty()) {
            MAIN.post(() -> cb.onResult(null, null));
            return;
        }
        if (!Prefs.linkPreviewEnabled(ctx)) {
            // Brak zgody: nic nie pobieramy. Przy pierwszym użyciu
            // (brak zapisanego ustawienia) pytamy o zgodę raz.
            if (!Prefs.linkPreviewDecided(ctx)
                    && ctx instanceof android.app.Activity) {
                askConsent((android.app.Activity) ctx, url, cb);
            } else {
                MAIN.post(() -> cb.onResult(null, null));
            }
            return;
        }
        Object[] hit = MEMORY.get(url);
        if (hit != null) {
            LinkMeta.Meta meta = (LinkMeta.Meta) hit[0];
            Bitmap bmp = (Bitmap) hit[1];
            MAIN.post(() -> cb.onResult(meta, bmp));
            return;
        }
        final Context app = ctx.getApplicationContext();
        EXEC.execute(() -> {
            LinkMeta.Meta meta = null;
            Bitmap bmp = null;
            try {
                Object[] disk = readDiskCache(app, url);
                if (disk != null) {
                    meta = (LinkMeta.Meta) disk[0];
                    bmp = (Bitmap) disk[1];
                } else {
                    meta = fetchMeta(url);
                    if (meta != null && meta.hasContent()) {
                        if (!meta.imageUrl.isEmpty()) bmp = fetchImage(meta.imageUrl);
                        writeDiskCache(app, url, meta, bmp);
                    }
                }
            } catch (Exception ignored) {
                // Brak podglądu to nie błąd użytkownika — zostaje klikalny link.
            }
            if (meta != null && meta.hasContent()) {
                MEMORY.put(url, new Object[]{meta, bmp});
            }
            final LinkMeta.Meta fMeta = meta;
            final Bitmap fBmp = bmp;
            MAIN.post(() -> cb.onResult(
                    fMeta != null && fMeta.hasContent() ? fMeta : null, fBmp));
        });
    }

    // ---------- pobieranie ----------

    private static LinkMeta.Meta fetchMeta(String url) {
        String current = url;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!isFetchable(current)) return null;
            HttpURLConnection conn = null;
            try {
                conn = open(current);
                conn.setRequestProperty("Accept", "text/html,application/xhtml+xml");
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.isEmpty()) return null;
                    current = LinkMeta.resolveUrl(current, loc);
                    if (current.isEmpty()) return null;
                    continue;
                }
                if (code != 200) return null;
                String type = conn.getContentType();
                if (type != null && !type.toLowerCase().contains("html")
                        && !type.toLowerCase().contains("text/plain")) {
                    return null;
                }
                byte[] body = readLimited(conn.getInputStream(), MAX_HTML_BYTES);
                if (body == null) return null;
                String html = new String(body, charsetOf(type, body));
                LinkMeta.Meta meta = LinkMeta.parseHtml(html, current);
                meta.url = url; // karta otwiera oryginalny link z wiadomości
                return meta;
            } catch (Exception e) {
                return null;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    private static Bitmap fetchImage(String imageUrl) {
        String current = imageUrl;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!isFetchable(current)) return null;
            HttpURLConnection conn = null;
            try {
                conn = open(current);
                conn.setRequestProperty("Accept", "image/*");
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.isEmpty()) return null;
                    current = LinkMeta.resolveUrl(current, loc);
                    if (current.isEmpty()) return null;
                    continue;
                }
                if (code != 200) return null;
                String type = conn.getContentType();
                if (type != null && !type.toLowerCase().startsWith("image/")) return null;
                byte[] body = readLimited(conn.getInputStream(), MAX_IMAGE_BYTES);
                if (body == null) return null;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = 2;
                return BitmapFactory.decodeByteArray(body, 0, body.length, opts);
            } catch (Exception e) {
                return null;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(TIMEOUT_MS);
        conn.setReadTimeout(TIMEOUT_MS);
        conn.setInstanceFollowRedirects(false); // przekierowania obsługujemy sami (SSRF)
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Accept-Language", "pl,en;q=0.8");
        return conn;
    }

    /** Tylko http/https i tylko publiczne hosty (ochrona przed SSRF). */
    private static boolean isFetchable(String url) {
        try {
            URL u = new URL(url);
            String scheme = u.getProtocol();
            if (!"http".equals(scheme) && !"https".equals(scheme)) return false;
            int port = u.getPort();
            if (port != -1 && port != 80 && port != 443) return false;
            return !LinkMeta.isBlockedHost(u.getHost());
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] readLimited(InputStream in, int max) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > max) return out.toByteArray(); // wystarczy nagłówek strony
            }
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            try { in.close(); } catch (Exception ignored) {}
        }
    }

    private static Charset charsetOf(String contentType, byte[] body) {
        if (contentType != null) {
            Matcher m = Pattern.compile("(?i)charset=([\\w.-]+)").matcher(contentType);
            if (m.find()) {
                try { return Charset.forName(m.group(1)); } catch (Exception ignored) {}
            }
        }
        // Meta charset w pierwszych bajtach HTML.
        String head = new String(body, 0, Math.min(body.length, 4096),
                StandardCharsets.ISO_8859_1);
        Matcher m = Pattern.compile("(?i)<meta[^>]+charset=[\"']?([\\w.-]+)").matcher(head);
        if (m.find()) {
            try { return Charset.forName(m.group(1)); } catch (Exception ignored) {}
        }
        return StandardCharsets.UTF_8;
    }

    // ---------- cache dyskowy (cacheDir/linkpreview) ----------

    private static File cacheDir(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "linkpreview");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static String key(String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(url.hashCode());
        }
    }

    private static Object[] readDiskCache(Context ctx, String url) {
        try {
            File metaFile = new File(cacheDir(ctx), key(url) + ".meta");
            if (!metaFile.exists()
                    || System.currentTimeMillis() - metaFile.lastModified() > CACHE_TTL_MS) {
                return null;
            }
            String text;
            try (FileInputStream in = new FileInputStream(metaFile)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                text = new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
            String[] lines = text.split("\n", -1);
            if (lines.length < 5) return null;
            LinkMeta.Meta meta = new LinkMeta.Meta();
            meta.url = lines[0];
            meta.domain = lines[1];
            meta.title = lines[2];
            meta.description = lines[3];
            meta.imageUrl = lines[4];
            Bitmap bmp = null;
            File imgFile = new File(cacheDir(ctx), key(url) + ".img");
            if (imgFile.exists()) bmp = BitmapFactory.decodeFile(imgFile.getAbsolutePath());
            return new Object[]{meta, bmp};
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeDiskCache(Context ctx, String url, LinkMeta.Meta meta, Bitmap bmp) {
        try {
            File metaFile = new File(cacheDir(ctx), key(url) + ".meta");
            String text = meta.url + "\n" + meta.domain + "\n" + meta.title + "\n"
                    + meta.description + "\n" + meta.imageUrl;
            try (FileOutputStream out = new FileOutputStream(metaFile)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            }
            if (bmp != null) {
                File imgFile = new File(cacheDir(ctx), key(url) + ".img");
                try (FileOutputStream out = new FileOutputStream(imgFile)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 80, out);
                }
            }
        } catch (Exception ignored) {}
    }

    /** Jednorazowe pytanie o zgodę na podgląd linków (S6). */
    private static void askConsent(android.app.Activity activity,
                                   String url, Callback cb) {
        MAIN.post(() -> {
            if (consentDialogShowing || activity.isFinishing()
                    || activity.isDestroyed()) {
                cb.onResult(null, null);
                return;
            }
            if (Prefs.linkPreviewDecided(activity)) {
                if (Prefs.linkPreviewEnabled(activity)) {
                    load(activity, url, cb);
                } else {
                    cb.onResult(null, null);
                }
                return;
            }
            consentDialogShowing = true;
            Ui.dialog(activity)
                    .setTitle("Podgląd linków")
                    .setMessage("W rozmowie jest link. Aplikacja może"
                            + " pobrać podgląd strony (tytuł, opis, obraz),"
                            + " łącząc się bezpośrednio ze stroną z linku."
                            + " Ujawnia to tej stronie Twój adres IP i fakt"
                            + " otwarcia rozmowy — przy linkach od"
                            + " nieznanych nadawców może to potwierdzić,"
                            + " że numer jest aktywny.\n\n"
                            + "Włączyć automatyczny podgląd linków?"
                            + " Zmienisz to w Ustawieniach → Wiadomości.")
                    .setPositiveButton("Włącz podgląd", (d, w) -> {
                        Prefs.putBool(activity, Prefs.LINK_PREVIEW, true);
                        load(activity, url, cb);
                    })
                    .setNegativeButton("Nie włączaj", (d, w) -> {
                        Prefs.putBool(activity, Prefs.LINK_PREVIEW, false);
                        cb.onResult(null, null);
                    })
                    .setOnDismissListener(d -> consentDialogShowing = false)
                    .show();
        });
    }
}
