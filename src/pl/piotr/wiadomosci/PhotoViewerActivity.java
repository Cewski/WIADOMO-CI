package pl.piotr.wiadomosci;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Zdjęcie MMS na pełny ekran: zoom (pinch / podwójne dotknięcie),
 * przeciąganie, zamknięcie przyciskiem albo przeciągnięciem w dół,
 * udostępnianie oraz zapis do galerii przez MediaStore
 * (bez dodatkowych uprawnień na Androidzie 10+).
 */
public class PhotoViewerActivity extends Activity {

    private static final int REQ_SAVE_DOCUMENT = 701;

    private Uri imageUri;
    private String mimeType = "image/jpeg";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (AppLock.gate(this, this::buildUi)) return;
        buildUi();
    }

    private void buildUi() {
        String uriText = getIntent().getStringExtra("image_uri");
        imageUri = uriText == null ? null : Uri.parse(uriText);
        String title = getIntent().getStringExtra("title");
        if (title == null || title.isEmpty()) title = "Zdjęcie MMS";
        if ("image/gif".equals(mimeType)) title = title.replace("Zdjęcie", "GIF");
        mimeType = detectMime(imageUri);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        ZoomImageView zoom = new ZoomImageView(this);
        zoom.setOnSwipeDown(this::finish);
        root.addView(zoom, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Górny pasek: zamknij + tytuł.
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(Color.argb(140, 0, 0, 0));
        top.setPadding(Util.dp(this, 6), Util.dp(this, 8),
                Util.dp(this, 14), Util.dp(this, 8));
        TextView close = barButton("✕");
        close.setContentDescription("Zamknij podgląd zdjęcia");
        close.setOnClickListener(v -> finish());
        top.addView(close);
        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextSize(16);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setTextColor(Color.WHITE);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(titleView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        root.addView(top, topLp);

        // Dolny pasek: Udostępnij / Zapisz do galerii.
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER);
        bottom.setBackgroundColor(Color.argb(140, 0, 0, 0));
        bottom.setPadding(Util.dp(this, 12), Util.dp(this, 10),
                Util.dp(this, 12), Util.dp(this, 14));
        TextView share = pillButton("Udostępnij");
        share.setContentDescription("Udostępnij zdjęcie innym aplikacjom");
        share.setOnClickListener(v -> shareImage());
        bottom.addView(share);
        TextView save = pillButton("Zapisz do galerii");
        save.setContentDescription("Zapisz zdjęcie do galerii telefonu");
        save.setOnClickListener(v -> saveToGallery());
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        saveLp.leftMargin = Util.dp(this, 12);
        bottom.addView(save, saveLp);
        FrameLayout.LayoutParams bottomLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        root.addView(bottom, bottomLp);

        Ui.applySystemBars(this);
        setContentView(root);
        Ui.applyWindowInsets(root, top, bottom);
        Ui.applyFont(this, root);

        if (imageUri == null) {
            Toast.makeText(this, "Brak zdjęcia do pokazania.",
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        // Dekodowanie w tle (duże zdjęcia), podgląd maks. ok. 2048 px.
        // Animowany GIF/WebP gra na pełnym ekranie (v0.32.0), o ile
        // systemowe animacje nie są wyłączone.
        new Thread(() -> {
            android.graphics.drawable.Drawable drawable = null;
            if (AnimatedImages.maybeAnimatedMime(mimeType)
                    && Ui.animationsEnabled(this)) {
                drawable = AnimatedImages.decode(this, imageUri, 2048);
                if (drawable != null
                        && !AnimatedImages.isAnimatedDrawable(drawable)) {
                    drawable = null;
                }
            }
            Bitmap bmp = drawable == null
                    ? decodeSampled(imageUri, 2048) : null;
            final android.graphics.drawable.Drawable readyDrawable = drawable;
            runOnUiThread(() -> {
                if (readyDrawable != null) {
                    zoom.setImageDrawable(readyDrawable);
                } else if (bmp != null) {
                    zoom.setImageBitmap(bmp);
                } else {
                    Toast.makeText(this,
                            "Nie udało się wczytać zdjęcia.",
                            Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    private TextView barButton(String label) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(20);
        b.setTextColor(Color.WHITE);
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(Util.dp(this, 48));
        b.setMinHeight(Util.dp(this, 48));
        return b;
    }

    private TextView pillButton(String label) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Ui.onAccent(this));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Util.dp(this, 48));
        b.setPadding(Util.dp(this, 20), Util.dp(this, 10),
                Util.dp(this, 20), Util.dp(this, 10));
        b.setBackground(Ui.ripple(this, Ui.accent(this), 24));
        return b;
    }

    private String detectMime(Uri uri) {
        if (uri == null) return "image/jpeg";
        try {
            String type = getContentResolver().getType(uri);
            if (type != null && type.startsWith("image/")) return type;
        } catch (Exception ignored) {}
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in != null) {
                byte[] head = new byte[16];
                int n = in.read(head);
                if (n > 0) {
                    byte[] d = new byte[n];
                    System.arraycopy(head, 0, d, 0, n);
                    String sniffed = MmsPdu.sniffMediaType(d, null);
                    if (sniffed != null && sniffed.startsWith("image/")) {
                        return sniffed;
                    }
                }
            }
        } catch (Exception ignored) {}
        return "image/jpeg";
    }

    private String extensionFor(String mime) {
        if ("image/png".equals(mime)) return ".png";
        if ("image/gif".equals(mime)) return ".gif";
        if ("image/webp".equals(mime)) return ".webp";
        if ("image/bmp".equals(mime)) return ".bmp";
        return ".jpg";
    }

    private Bitmap decodeSampled(Uri uri, int maxSize) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, bounds);
            }
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2)
                    >= maxSize) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                return BitmapFactory.decodeStream(in, null, opts);
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** Kopiuje oryginalne bajty zdjęcia; zwraca liczbę bajtów albo -1. */
    private long copyBytes(Uri from, OutputStream out) {
        try (InputStream in = getContentResolver().openInputStream(from)) {
            if (in == null) return -1;
            byte[] buf = new byte[16384];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                total += n;
            }
            out.flush();
            return total;
        } catch (Exception e) {
            return -1;
        }
    }

    private void shareImage() {
        if (imageUri == null) return;
        new Thread(() -> {
            // Część MMS (content://mms/part/…) jest niedostępna dla innych
            // aplikacji, więc kopiujemy plik do cache i udostępniamy
            // przez własny provider z tymczasową zgodą na odczyt.
            File file = new File(MmsFileProvider.mmsDir(this),
                    "udostepnione_zdjecie" + extensionFor(mimeType));
            long copied;
            try (OutputStream out = new FileOutputStream(file)) {
                copied = copyBytes(imageUri, out);
            } catch (Exception e) {
                copied = -1;
            }
            final long result = copied;
            runOnUiThread(() -> {
                if (result <= 0) {
                    Toast.makeText(this, "Nie udało się przygotować zdjęcia "
                            + "do udostępnienia.", Toast.LENGTH_LONG).show();
                    return;
                }
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType(mimeType);
                Uri shareUri = MmsFileProvider.uriForFile(file);
                send.putExtra(Intent.EXTRA_STREAM, shareUri);
                send.setClipData(android.content.ClipData.newUri(
                        getContentResolver(), "Zdjęcie MMS", shareUri));
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivity(Intent.createChooser(send, "Udostępnij zdjęcie"));
                } catch (Exception e) {
                    Toast.makeText(this, "Brak aplikacji do udostępnienia zdjęcia.",
                            Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    private void saveToGallery() {
        if (imageUri == null) return;
        if (Build.VERSION.SDK_INT < 29) {
            // Starszy Android: zapis przez wybór miejsca (bez uprawnień
            // do pamięci). Na Androidzie 10+ używamy MediaStore poniżej.
            Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            create.addCategory(Intent.CATEGORY_OPENABLE);
            create.setType(mimeType);
            create.putExtra(Intent.EXTRA_TITLE,
                    "zdjecie-mms" + extensionFor(mimeType));
            try {
                startActivityForResult(create, REQ_SAVE_DOCUMENT);
            } catch (Exception e) {
                Toast.makeText(this, "Nie udało się otworzyć zapisu pliku.",
                        Toast.LENGTH_LONG).show();
            }
            return;
        }
        new Thread(() -> {
            boolean ok = saveViaMediaStore();
            runOnUiThread(() -> Toast.makeText(this, ok
                            ? "Zapisano zdjęcie do galerii (album Wiadomości)."
                            : "Nie udało się zapisać zdjęcia do galerii.",
                    Toast.LENGTH_LONG).show());
        }).start();
    }

    private boolean saveViaMediaStore() {
        String name = "zdjecie-mms-" + System.currentTimeMillis()
                + extensionFor(mimeType);
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, mimeType);
        if (Build.VERSION.SDK_INT >= 29) {
            values.put(MediaStore.Images.Media.RELATIVE_PATH,
                    "Pictures/Wiadomości");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
        }
        Uri item = null;
        try {
            item = getContentResolver().insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (item == null) return false;
            long copied;
            try (OutputStream out = getContentResolver().openOutputStream(item)) {
                if (out == null) return false;
                copied = copyBytes(imageUri, out);
            }
            if (copied <= 0) {
                getContentResolver().delete(item, null, null);
                return false;
            }
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues done = new ContentValues();
                done.put(MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(item, done, null, null);
            }
            return true;
        } catch (Exception e) {
            if (item != null) {
                try { getContentResolver().delete(item, null, null); }
                catch (Exception ignored) {}
            }
            return false;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        AppLock.onActivityResult(requestCode, resultCode);
        if (requestCode == REQ_SAVE_DOCUMENT && resultCode == RESULT_OK
                && data != null && data.getData() != null && imageUri != null) {
            final Uri target = data.getData();
            new Thread(() -> {
                long copied;
                try (OutputStream out = getContentResolver().openOutputStream(target)) {
                    copied = out == null ? -1 : copyBytes(imageUri, out);
                } catch (Exception e) {
                    copied = -1;
                }
                final boolean ok = copied > 0;
                runOnUiThread(() -> Toast.makeText(this, ok
                                ? "Zapisano zdjęcie."
                                : "Nie udało się zapisać zdjęcia.",
                        Toast.LENGTH_LONG).show());
            }).start();
        }
    }
}
