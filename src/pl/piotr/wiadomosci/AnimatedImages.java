package pl.piotr.wiadomosci;

import android.content.Context;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.widget.ImageView;

import java.io.InputStream;

/**
 * Animowane obrazy MMS (GIF / animowany WebP) — v0.32.0.
 * Odbiór i kopie zawsze zachowywały oryginalne bajty, ale widoki
 * dekodowały tylko pierwszą klatkę przez BitmapFactory, a wysyłka
 * spłaszczała GIF do JPEG. Ten helper: rozpoznaje animację po MIME
 * i sygnaturze, dekoduje AnimatedImageDrawable (API 28+, fallback
 * statyczny na 26-27) i pilnuje start/stop wraz z widokiem.
 */
public final class AnimatedImages {
    private AnimatedImages() {}

    /** ImageView zatrzymujący animację po odłączeniu od okna. */
    public static class AnimImageView extends ImageView {
        public AnimImageView(Context c) { super(c); }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            startIfAnimated(getDrawable());
        }
        @Override protected void onDetachedFromWindow() {
            stopIfAnimated(getDrawable());
            super.onDetachedFromWindow();
        }
        @Override public void setImageDrawable(Drawable d) {
            Drawable old = getDrawable();
            if (old != d) stopIfAnimated(old);
            super.setImageDrawable(d);
            if (isAttachedToWindow()) startIfAnimated(d);
        }
    }

    public static void startIfAnimated(Drawable d) {
        if (Build.VERSION.SDK_INT >= 28
                && d instanceof AnimatedImageDrawable) {
            AnimatedImageDrawable anim = (AnimatedImageDrawable) d;
            anim.setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
            if (!anim.isRunning()) anim.start();
        }
    }

    public static void stopIfAnimated(Drawable d) {
        if (Build.VERSION.SDK_INT >= 28
                && d instanceof AnimatedImageDrawable) {
            ((AnimatedImageDrawable) d).stop();
        }
    }

    public static boolean isAnimatedDrawable(Drawable d) {
        return Build.VERSION.SDK_INT >= 28
                && d instanceof AnimatedImageDrawable;
    }

    /** MIME, który może nieść animację. */
    public static boolean maybeAnimatedMime(String mime) {
        return "image/gif".equals(mime) || "image/webp".equals(mime);
    }

    /** Sygnatura GIF87a/GIF89a. */
    public static boolean isGif(byte[] d) {
        return d != null && d.length >= 6
                && d[0] == 'G' && d[1] == 'I' && d[2] == 'F'
                && d[3] == '8' && (d[4] == '7' || d[4] == '9')
                && d[5] == 'a';
    }

    /** Sygnatura RIFF....WEBP. */
    public static boolean isWebp(byte[] d) {
        return d != null && d.length >= 12
                && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F'
                && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P';
    }

    /**
     * Czy bajty to animowany obraz: GIF z więcej niż jedną klatką
     * (separator obrazu 0x2C poza danymi kompresowanymi — liczymy
     * ostrożnie: drugi separator po pierwszym) albo WebP z chunkami
     * ANIM/ANMF. Czysta logika, testowana na JVM.
     */
    public static boolean isAnimatedBytes(byte[] d) {
        if (isGif(d)) return gifFrameCount(d) > 1;
        if (isWebp(d)) {
            return containsAscii(d, "ANIM") || containsAscii(d, "ANMF");
        }
        return false;
    }

    /** Przybliżona liczba klatek GIF (separatory obrazu 0x2C). */
    public static int gifFrameCount(byte[] d) {
        if (!isGif(d) || d.length < 14) return 0;
        int pos = 13;
        int packed = d[10] & 0xFF;
        if ((packed & 0x80) != 0) {
            pos += 3 * (1 << ((packed & 0x07) + 1));
        }
        int frames = 0;
        while (pos < d.length) {
            int marker = d[pos] & 0xFF;
            if (marker == 0x3B) break; // trailer
            if (marker == 0x2C) { // image descriptor
                frames++;
                if (pos + 10 > d.length) break;
                int ipacked = d[pos + 9] & 0xFF;
                pos += 10;
                if ((ipacked & 0x80) != 0) {
                    pos += 3 * (1 << ((ipacked & 0x07) + 1));
                }
                pos++; // LZW minimum code size
                pos = skipSubBlocks(d, pos);
            } else if (marker == 0x21) { // extension
                pos += 2;
                pos = skipSubBlocks(d, pos);
            } else {
                break;
            }
        }
        return frames;
    }

    private static int skipSubBlocks(byte[] d, int pos) {
        while (pos < d.length) {
            int size = d[pos] & 0xFF;
            pos++;
            if (size == 0) break;
            pos += size;
        }
        return pos;
    }

    private static boolean containsAscii(byte[] d, String needle) {
        if (d == null || needle == null || d.length < needle.length()) {
            return false;
        }
        outer:
        for (int i = 0; i <= d.length - needle.length(); i++) {
            for (int j = 0; j < needle.length(); j++) {
                if (d[i + j] != (byte) needle.charAt(j)) continue outer;
            }
            return true;
        }
        return false;
    }

    /** Wymiary obrazu z nagłówka (bez dekodowania pikseli) albo null. */
    public static int[] bounds(Context ctx, Uri uri) {
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            android.graphics.BitmapFactory.Options o =
                    new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeStream(in, null, o);
            if (o.outWidth > 0 && o.outHeight > 0) {
                return new int[]{o.outWidth, o.outHeight};
            }
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * Dekoduje obraz (animowany, jeśli taki jest) do maks. wymiaru.
     * Wywoływać poza wątkiem UI. Zwraca null przy błędzie / API < 28
     * dla animacji (wywołujący pokazuje statyczną miniaturę).
     */
    public static Drawable decode(Context ctx, Uri uri, int maxDimPx) {
        if (Build.VERSION.SDK_INT < 28) return null;
        try {
            ImageDecoder.Source source = ImageDecoder.createSource(
                    ctx.getContentResolver(), uri);
            return ImageDecoder.decodeDrawable(source, (decoder, info, src) -> {
                int w = info.getSize().getWidth();
                int h = info.getSize().getHeight();
                int max = Math.max(w, h);
                if (max > maxDimPx && max > 0) {
                    float scale = (float) maxDimPx / max;
                    decoder.setTargetSize(Math.max(1, Math.round(w * scale)),
                            Math.max(1, Math.round(h * scale)));
                }
            });
        } catch (Exception e) {
            return null;
        }
    }

    /** Asynchroniczny podgląd załącznika (animacja albo miniatura). */
    public static void loadPreview(final AnimImageView view, final Uri uri,
                                   final String mime, final int maxPx,
                                   final java.util.function.Supplier<android.graphics.Bitmap> fallback) {
        view.setTag(String.valueOf(uri));
        new Thread(() -> {
            Drawable drawable = null;
            if (maybeAnimatedMime(mime)
                    && Ui.animationsEnabled(view.getContext())) {
                drawable = decode(view.getContext(), uri, maxPx);
                if (drawable != null && !isAnimatedDrawable(drawable)) {
                    drawable = null;
                }
            }
            android.graphics.Bitmap bmp = drawable == null && fallback != null
                    ? fallback.get() : null;
            final Drawable readyDrawable = drawable;
            final android.graphics.Bitmap readyBmp = bmp;
            view.post(() -> {
                if (!String.valueOf(uri).equals(view.getTag())) return;
                if (readyDrawable != null) view.setImageDrawable(readyDrawable);
                else if (readyBmp != null) view.setImageBitmap(readyBmp);
            });
        }).start();
    }

    /** Pierwsze bajty pliku (do wykrycia animacji przed wysyłką). */
    public static byte[] readHead(Context ctx, Uri uri, int maxBytes) {
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            byte[] buf = new byte[maxBytes];
            int total = 0;
            int n;
            while (total < maxBytes
                    && (n = in.read(buf, total, maxBytes - total)) > 0) {
                total += n;
            }
            if (total == maxBytes) return buf;
            byte[] out = new byte[total];
            System.arraycopy(buf, 0, out, 0, total);
            return out;
        } catch (Exception e) {
            return null;
        }
    }
}
