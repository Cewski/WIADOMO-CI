package pl.piotr.wiadomosci;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tło rozmowy (v0.13.0, zdjęcie per rozmowa v0.15.0): delikatne
 * wzory rysowane programowo (kwadraciki / zygzaki / siatka /
 * ukośne linie), gotowe gradienty (v0.31.0: błękitny / zielony /
 * beżowy, bez fioletu i różu) albo własne zdjęcie z przykryciem kolorem tła
 * (suwak przyciemnienia) — globalnie dla wszystkich rozmów albo
 * osobne zdjęcie tylko jednej rozmowy (ThreadAppearance).
 * Rozstrzyganie, które tło obowiązuje: ThreadAppearanceLogic.resolve
 * (własne zdjęcie rozmowy > wzór rozmowy > zdjęcie globalne >
 * wzór globalny; brak pliku zdjęcia rozmowy = fallback globalny).
 *
 * Zdjęcie jest kopiowane (pomniejszone, maks. 1600 px) do pamięci
 * aplikacji — działa bez uprawnień do galerii i przetrwa usunięcie
 * oryginału; nic nie jest wysyłane w sieć. Pliki zdjęć rozmów leżą
 * w podkatalogu tla_rozmow/, a ich nazwy to skrót klucza rozmowy
 * (ThreadAppearanceLogic.photoFileName), więc nie zdradzają numeru.
 * Dymki są nieprzezroczyste, więc czytelność tekstu nie zależy
 * od zdjęcia.
 */
public final class ChatBackground {
    private ChatBackground() {}

    private static final String PHOTO_FILE = "tlo_rozmowy.jpg";
    private static final String THREAD_PHOTO_DIR = "tla_rozmow";
    private static final int MAX_PHOTO_PX = 1600;
    // Mały cache bitmap tła (globalne + ostatnie rozmowy): klucz =
    // ścieżka + wersja pliku. Bez recycle() przy wypieraniu —
    // bitmapa może być jeszcze rysowana przez BackgroundView.
    private static final int CACHE_MAX = 4;
    private static final Map<String, Bitmap> cache =
            new LinkedHashMap<String, Bitmap>(8, 0.75f, true);

    // ------------------------------------------------------------------
    // Zdjęcie globalne (jak dotychczas)
    // ------------------------------------------------------------------

    public static File photoFile(Context ctx) {
        return new File(ctx.getFilesDir(), PHOTO_FILE);
    }

    /** Czy ustawiono globalne zdjęcie tła (i plik istnieje). */
    public static boolean hasPhoto(Context ctx) {
        return Prefs.sp(ctx).getLong(Prefs.CHAT_BG_PHOTO, 0) > 0
                && photoFile(ctx).exists();
    }

    /**
     * Kopiuje wybrane zdjęcie jako tło globalne (maks. 1600 px,
     * JPEG). Wołać w tle. Zwraca true przy powodzeniu.
     */
    public static boolean savePhoto(Context ctx, Uri uri) {
        if (!savePhotoToFile(ctx, uri, photoFile(ctx))) return false;
        Prefs.sp(ctx).edit()
                .putLong(Prefs.CHAT_BG_PHOTO, System.currentTimeMillis())
                .apply();
        return true;
    }

    /** Usuwa globalne zdjęcie tła (zdjęcia per rozmowa zostają). */
    public static void clearPhoto(Context ctx) {
        File f = photoFile(ctx);
        try { f.delete(); } catch (Exception ignored) {}
        evictCache(f);
        Prefs.sp(ctx).edit().putLong(Prefs.CHAT_BG_PHOTO, 0).apply();
    }

    /** Bitmapa tła globalnego z cache (dekodowana raz na wersję pliku). */
    public static Bitmap photoBitmap(Context ctx) {
        long version = Prefs.sp(ctx).getLong(Prefs.CHAT_BG_PHOTO, 0);
        if (version <= 0) return null;
        return bitmapForFile(photoFile(ctx), version);
    }

    // ------------------------------------------------------------------
    // Zdjęcie osobne dla jednej rozmowy (v0.15.0)
    // ------------------------------------------------------------------

    /**
     * Plik zdjęcia tła rozmowy o podanych adresach albo null, gdy
     * adresy nie dają klucza rozmowy. Samo istnienie pliku nie
     * włącza zdjęcia — o tym decyduje flaga w ThreadAppearance.
     */
    public static File threadPhotoFile(Context ctx, String addresses) {
        String name = ThreadAppearanceLogic.photoFileName(
                ThreadStateLogic.keyFor(addresses));
        if (name.isEmpty()) return null;
        return new File(new File(ctx.getFilesDir(), THREAD_PHOTO_DIR), name);
    }

    /** Czy dla tej rozmowy zapisano plik własnego zdjęcia tła. */
    public static boolean hasThreadPhoto(Context ctx, String addresses) {
        File f = threadPhotoFile(ctx, addresses);
        return f != null && f.exists() && f.length() > 0;
    }

    /**
     * Kopiuje wybrane zdjęcie jako tło tylko tej rozmowy (maks.
     * 1600 px, JPEG). Wołać w tle; flagę włącza
     * ThreadAppearance.saveOwnPhoto. Zwraca true przy powodzeniu.
     */
    public static boolean saveThreadPhoto(Context ctx, String addresses,
                                          Uri uri) {
        File target = threadPhotoFile(ctx, addresses);
        return target != null && savePhotoToFile(ctx, uri, target);
    }

    /** Usuwa plik zdjęcia tła tej rozmowy (flaga: ThreadAppearance). */
    public static void clearThreadPhoto(Context ctx, String addresses) {
        File f = threadPhotoFile(ctx, addresses);
        if (f == null) return;
        try { f.delete(); } catch (Exception ignored) {}
        evictCache(f);
    }

    /**
     * Bitmapa zdjęcia tła tej rozmowy z cache albo null, gdy pliku
     * brakuje lub nie da się go zdekodować (wołający wraca wtedy
     * do tła globalnego). Dekodowanie jest próbkowane do maks.
     * 1600 px, więc uszkodzony/duży plik nie wyczerpie pamięci.
     */
    public static Bitmap threadPhotoBitmap(Context ctx, String addresses) {
        File f = threadPhotoFile(ctx, addresses);
        if (f == null || !f.exists()) return null;
        return bitmapForFile(f, f.lastModified() ^ f.length());
    }

    // ------------------------------------------------------------------
    // Wspólne: zapis i dekodowanie z próbkowaniem
    // ------------------------------------------------------------------

    /**
     * Kopiuje zdjęcie z Uri do pliku docelowego: najpierw wymiary
     * (bounds), potem dekodowanie z próbkowaniem do maks. 1600 px
     * i zapis JPEG przez plik tymczasowy (atomowa podmiana, więc
     * błąd w połowie nie niszczy poprzedniego tła). Wołać w tle.
     */
    private static boolean savePhotoToFile(Context ctx, Uri uri,
                                           File target) {
        if (uri == null || target == null) return false;
        Bitmap bmp = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                if (in == null) return false;
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight,
                    MAX_PHOTO_PX);
            try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                if (in == null) return false;
                bmp = BitmapFactory.decodeStream(in, null, opts);
            }
            if (bmp == null) return false;
            File dir = target.getParentFile();
            if (dir != null && !dir.exists()) dir.mkdirs();
            File tmp = new File(dir, target.getName() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                if (!bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)) {
                    tmp.delete();
                    return false;
                }
            }
            if (target.exists()) target.delete();
            if (!tmp.renameTo(target)) {
                tmp.delete();
                return false;
            }
            evictCache(target);
            return true;
        } catch (Exception e) {
            return false;
        } catch (OutOfMemoryError e) {
            return false;
        } finally {
            if (bmp != null) bmp.recycle();
        }
    }

    /** Próbkowanie potęgą dwójki: dłuższy bok po dekodowaniu ~maks. maxPx. */
    static int sampleFor(int width, int height, int maxPx) {
        int sample = 1;
        int longest = Math.max(width, height);
        while (longest / (sample * 2) >= maxPx) sample *= 2;
        return sample;
    }

    private static Bitmap bitmapForFile(File file, long version) {
        String key = file.getAbsolutePath() + "@" + version;
        synchronized (ChatBackground.class) {
            Bitmap hit = cache.get(key);
            if (hit != null && !hit.isRecycled()) return hit;
        }
        Bitmap bmp = decodeSampled(file);
        if (bmp == null) return null;
        synchronized (ChatBackground.class) {
            cache.put(key, bmp);
            while (cache.size() > CACHE_MAX) {
                Iterator<String> it = cache.keySet().iterator();
                if (!it.hasNext()) break;
                it.next();
                it.remove();
            }
        }
        return bmp;
    }

    private static void evictCache(File file) {
        String prefix = file.getAbsolutePath() + "@";
        synchronized (ChatBackground.class) {
            Iterator<String> it = cache.keySet().iterator();
            while (it.hasNext()) {
                if (it.next().startsWith(prefix)) it.remove();
            }
        }
    }

    /** Dekoduje plik tła z próbkowaniem do maks. 1600 px (bez OOM). */
    private static Bitmap decodeSampled(File file) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight,
                    MAX_PHOTO_PX);
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (Exception e) {
            return null;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /** Widok tła rozmowy rysowany pod listą wiadomości. */
    public static final class BackgroundView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int pattern = ThreadAppearanceLogic.BG_NONE;
        private int baseColor = 0xFFFFFFFF;
        private int patternColor = 0x22000000;
        private Bitmap bitmap;
        private int dimPercent = 55;

        public BackgroundView(Context ctx) {
            super(ctx);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        /**
         * Ustawia tło: wzór (0..4) albo zdjęcie (bitmap != null ma
         * pierwszeństwo). Które zdjęcie/wzór obowiązuje, rozstrzyga
         * wołający przez ThreadAppearanceLogic.resolve i przekazuje
         * tu gotową bitmapę (własną rozmowy albo globalną) lub null.
         */
        public void configure(int pattern, int baseColor, int accentColor,
                              Bitmap bitmap, int dimPercent) {
            this.pattern = pattern;
            this.baseColor = baseColor;
            // Delikatny wzór: akcent z niską alfą (czytelność dymków).
            this.patternColor = (accentColor & 0x00FFFFFF) | (34 << 24);
            this.bitmap = bitmap;
            this.dimPercent = Math.max(0, Math.min(80, dimPercent));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            canvas.drawColor(baseColor);
            if (bitmap != null && !bitmap.isRecycled()) {
                drawPhoto(canvas, w, h);
                // Przykrycie kolorem tła: im wyższy suwak, tym spokojniejsze
                // zdjęcie i lepsza czytelność (w ciemnym trybie przyciemnia,
                // w jasnym rozjaśnia do koloru tła).
                int alpha = (int) Math.round(255.0 * dimPercent / 100.0);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor((baseColor & 0x00FFFFFF) | (alpha << 24));
                canvas.drawRect(0, 0, w, h, paint);
                return;
            }
            if (ThreadAppearanceLogic.isGradient(pattern)) {
                drawGradient(canvas, w, h);
                return;
            }
            float density = getResources().getDisplayMetrics().density;
            paint.setColor(patternColor);
            switch (pattern) {
                case ThreadAppearanceLogic.BG_DOTS: {
                    paint.setStyle(Paint.Style.FILL);
                    float step = 30 * density;
                    float r = 2.2f * density;
                    for (float y = step / 2; y < h + step; y += step) {
                        for (float x = step / 2; x < w + step; x += step) {
                            canvas.drawRect(x - r, y - r, x + r, y + r, paint);
                        }
                    }
                    break;
                }
                case ThreadAppearanceLogic.BG_WAVES: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1.6f * density);
                    float rowH = 38 * density;
                    float amp = 7 * density;
                    float period = 76 * density;
                    for (float baseY = rowH / 2; baseY < h + rowH; baseY += rowH) {
                        path.reset();
                        boolean up = true;
                        for (float x = 0; x <= w + period / 2; x += period / 2) {
                            float y = baseY + (up ? -amp : amp);
                            if (x == 0) path.moveTo(x, baseY);
                            path.lineTo(x + period / 4, y);
                            path.lineTo(x + period / 2, baseY);
                            up = !up;
                        }
                        canvas.drawPath(path, paint);
                    }
                    break;
                }
                case ThreadAppearanceLogic.BG_GRID: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1f * density);
                    float step = 30 * density;
                    for (float x = step; x < w; x += step) {
                        canvas.drawLine(x, 0, x, h, paint);
                    }
                    for (float y = step; y < h; y += step) {
                        canvas.drawLine(0, y, w, y, paint);
                    }
                    break;
                }
                case ThreadAppearanceLogic.BG_DIAGONAL: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(1.4f * density);
                    float step = 26 * density;
                    for (float x = -h; x < w; x += step) {
                        canvas.drawLine(x, h, x + h, 0, paint);
                    }
                    break;
                }
                default:
                    break; // BG_NONE: gładkie tło
            }
        }

        /**
         * Gotowy gradient tła (v0.31.0): delikatne przejście od
         * koloru tła do pastelowego odcienia, więc dymki zostają
         * czytelne w trybie jasnym, ciemnym i AMOLED.
         */
        private void drawGradient(Canvas canvas, int w, int h) {
            int tint;
            switch (pattern) {
                case ThreadAppearanceLogic.BG_GRADIENT_GREEN:
                    tint = android.graphics.Color.rgb(92, 184, 150);
                    break;
                case ThreadAppearanceLogic.BG_GRADIENT_BEIGE:
                    tint = android.graphics.Color.rgb(196, 168, 124);
                    break;
                case ThreadAppearanceLogic.BG_GRADIENT_BLUE:
                default:
                    tint = android.graphics.Color.rgb(96, 165, 205);
                    break;
            }
            boolean dark = Util.isDark(getContext());
            int end = Ui.blend(baseColor, tint, dark ? 0.34f : 0.30f);
            int mid = Ui.blend(baseColor, tint, dark ? 0.16f : 0.14f);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new android.graphics.LinearGradient(
                    0, 0, w * 0.35f, h,
                    new int[]{baseColor, mid, end},
                    new float[]{0f, 0.55f, 1f},
                    android.graphics.Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        }

        /** Zdjęcie na cały ekran (center-crop, bez rozciągania). */
        private void drawPhoto(Canvas canvas, int w, int h) {
            int bw = bitmap.getWidth();
            int bh = bitmap.getHeight();
            if (bw <= 0 || bh <= 0) return;
            float scale = Math.max((float) w / bw, (float) h / bh);
            float dw = bw * scale;
            float dh = bh * scale;
            RectF dst = new RectF((w - dw) / 2f, (h - dh) / 2f,
                    (w + dw) / 2f, (h + dh) / 2f);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawBitmap(bitmap, new Rect(0, 0, bw, bh), dst, paint);
        }
    }
}
