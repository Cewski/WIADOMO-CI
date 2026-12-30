package pl.piotr.wiadomosci;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.InputStream;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Awatary kontaktów (v0.31.0): zdjęcie z kontaktów, gdy istnieje,
 * w przeciwnym razie kolorowy inicjał (Ui.avatar). Zdjęcia są
 * ładowane w tle i cache'owane (miniatury kontaktów), więc lista
 * rozmów nie blokuje się na dekodowaniu; do czasu wczytania widać
 * inicjał. Brak zdjęcia / brak uprawnienia READ_CONTACTS (jest
 * w manifeście od dawna) = sam inicjał, bez błędów.
 */
final class Avatars {
    private Avatars() {}

    private static final int CACHE_MAX = 64;
    private static final Map<String, Bitmap> cache =
            new LinkedHashMap<String, Bitmap>(32, 0.75f, true);
    private static final ExecutorService loader =
            Executors.newFixedThreadPool(2);
    private static final Handler main = new Handler(Looper.getMainLooper());

    /**
     * Widok awatara: inicjał od razu, zdjęcie kontaktu podmienia go
     * po wczytaniu w tle. address może być pusty (wtedy sam inicjał).
     */
    static View view(Context c, String title, String address, int sizeDp) {
        TextView initial = Ui.avatar(c, title, sizeDp);
        if (address == null || address.trim().isEmpty()) return initial;
        FrameLayout box = new FrameLayout(c);
        int size = Util.dp(c, ScalingLogic.textElementDp(sizeDp, Ui.fontScale(c)));
        box.setLayoutParams(new android.widget.LinearLayout.LayoutParams(size, size));
        box.addView(initial, new FrameLayout.LayoutParams(size, size));
        ImageView photo = new ImageView(c);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.setVisibility(View.GONE);
        photo.setContentDescription("Zdjęcie kontaktu: " + title);
        // Przycięcie do kształtu awatara wg stylu (koło/kwadrat).
        photo.setClipToOutline(true);
        photo.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view,
                                             android.graphics.Outline outline) {
                if (Ui.style(view.getContext()) == Prefs.STYLE_CLASSIC) {
                    outline.setRect(0, 0, view.getWidth(), view.getHeight());
                } else {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            }
        });
        box.addView(photo, new FrameLayout.LayoutParams(size, size));
        String key = address.trim();
        box.setTag(key);
        Bitmap hit;
        synchronized (Avatars.class) { hit = cache.get(key); }
        if (hit != null && !hit.isRecycled()) {
            photo.setImageBitmap(hit);
            photo.setVisibility(View.VISIBLE);
            return box;
        }
        final Context app = c.getApplicationContext();
        loader.execute(() -> {
            Bitmap bmp = load(app, key);
            if (bmp == null) return;
            synchronized (Avatars.class) {
                cache.put(key, bmp);
                while (cache.size() > CACHE_MAX) {
                    Iterator<String> it = cache.keySet().iterator();
                    if (!it.hasNext()) break;
                    it.next();
                    it.remove();
                }
            }
            main.post(() -> {
                // Wiersz mógł zostać przebudowany dla innej rozmowy.
                if (!key.equals(box.getTag())) return;
                photo.setImageBitmap(bmp);
                photo.setVisibility(View.VISIBLE);
            });
        });
        return box;
    }

    private static Bitmap load(Context ctx, String address) {
        try {
            Uri uri = Util.contactPhotoUri(ctx, address);
            if (uri == null) return null;
            try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                if (in == null) return null;
                return BitmapFactory.decodeStream(in);
            }
        } catch (Exception e) {
            return null;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }
}
