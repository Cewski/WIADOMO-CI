package pl.piotr.wiadomosci;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;

/**
 * Wspólne elementy UI wideo MMS: wybór z galerii (Photo Picker),
 * nagrywanie kamerą przez intent systemowy (bez uprawnienia CAMERA —
 * nagrywa aplikacja aparatu, my dostajemy gotowy plik), miniatura
 * i odtwarzacz pełnoekranowy.
 */
public final class VideoUi {
    private VideoUi() {}

    /** Intent wyboru zdjęcia (Photo Picker od Androida 13). */
    public static Intent pickImageIntent() {
        Intent i;
        if (Build.VERSION.SDK_INT >= 33) {
            i = new Intent(MediaStore.ACTION_PICK_IMAGES);
            i.setType("image/*");
        } else {
            i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
        }
        return i;
    }

    /** Intent wyboru wideo z galerii (Photo Picker / wybór pliku). */
    public static Intent pickVideoIntent() {
        Intent i;
        if (Build.VERSION.SDK_INT >= 33) {
            i = new Intent(MediaStore.ACTION_PICK_IMAGES);
            i.setType("video/*");
        } else {
            i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("video/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
        }
        return i;
    }

    /** Plik, do którego aplikacja aparatu zapisze nagranie. */
    public static File cameraOutputFile(Context ctx) {
        return new File(MmsFileProvider.mmsDir(ctx),
                "kamera_" + System.currentTimeMillis() + ".mp4");
    }

    /**
     * Intent nagrywania wideo aplikacją aparatu. Bez uprawnienia
     * CAMERA: aparat nagrywa do naszego pliku przez MmsFileProvider
     * (dostęp tylko dla aplikacji aparatu, przez grant w intencie).
     * Jakość niska i limit 30 s — i tak kompresujemy do limitu MMS.
     */
    public static Intent recordVideoIntent(Context ctx, File output) {
        Uri uri = MmsFileProvider.uriForFile(output);
        Intent i = new Intent(MediaStore.ACTION_VIDEO_CAPTURE);
        i.putExtra(MediaStore.EXTRA_OUTPUT, uri);
        i.putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 0);
        i.putExtra(MediaStore.EXTRA_DURATION_LIMIT,
                (int) (VideoPlan.MAX_DURATION_MS / 1000));
        i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newUri(ctx.getContentResolver(),
                "Nagranie wideo MMS", uri));
        return i;
    }

    /** Miniatura wideo (kadr) o zadanej szerokości; może być null. */
    public static ImageView thumbnailView(Context ctx, Uri uri, int widthDp,
                                          int heightDp) {
        ImageView iv = new ImageView(ctx);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(Color.BLACK);
        Bitmap thumb = VideoTranscoder.thumbnail(ctx, uri,
                Util.dp(ctx, widthDp));
        if (thumb != null) iv.setImageBitmap(thumb);
        iv.setLayoutParams(new ViewGroup.LayoutParams(
                Util.dp(ctx, widthDp), Util.dp(ctx, heightDp)));
        iv.setContentDescription("Miniatura wideo");
        return iv;
    }

    /** Odtwarzacz wideo na pełny ekran z kontrolkami systemowymi. */
    public static void showFullscreen(final Activity activity, final Uri uri,
                                      String title) {
        FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(Color.BLACK);
        final VideoView video = new VideoView(activity);
        video.setContentDescription(title == null || title.isEmpty()
                ? "Wideo MMS" : title);
        root.addView(video, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        TextView close = new TextView(activity);
        close.setText("✕");
        close.setTextSize(22);
        close.setTextColor(Color.WHITE);
        close.setGravity(Gravity.CENTER);
        close.setMinWidth(Util.dp(activity, 48));
        close.setMinHeight(Util.dp(activity, 48));
        close.setContentDescription("Zamknij odtwarzacz wideo");
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(
                Util.dp(activity, 48), Util.dp(activity, 48),
                Gravity.TOP | Gravity.END);
        closeLp.setMargins(0, Util.dp(activity, 24), Util.dp(activity, 12), 0);
        root.addView(close, closeLp);

        final AlertDialog dialog = Ui.dialog(activity)
                .setView(root)
                .create();
        close.setOnClickListener(v -> dialog.dismiss());
        dialog.setOnDismissListener(d -> {
            try { video.stopPlayback(); } catch (Exception ignored) {}
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(Color.BLACK));
        }
        try {
            MediaController controller = new MediaController(activity);
            controller.setAnchorView(video);
            video.setMediaController(controller);
            video.setVideoURI(uri);
            video.setOnPreparedListener(mp -> {
                video.start();
                controller.show(3000);
            });
            video.setOnErrorListener((mp, what, extra) -> {
                Toast.makeText(activity,
                        "Nie udało się odtworzyć wideo. Format może być "
                                + "nieobsługiwany przez telefon.",
                        Toast.LENGTH_LONG).show();
                return true;
            });
            video.requestFocus();
        } catch (Exception e) {
            Toast.makeText(activity, "Nie udało się otworzyć wideo: "
                    + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
