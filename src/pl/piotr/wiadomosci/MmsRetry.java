package pl.piotr.wiadomosci;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;

/**
 * Ponowienie wysyłki MMS po niepowodzeniu jakości Maksymalnej.
 *
 * Gdy MMS w jakości Maksymalnej (ok. 580 KB) nie przejdzie u operatora,
 * aplikacja NIE wysyła go sama drugi raz. Zapisuje kopię oryginału
 * załącznika i po zgłoszeniu błędu przez system pokazuje powiadomienie
 * z akcją „Wyślij w jakości Wysokiej” (ok. 280 KB, bezpieczna dla
 * wszystkich operatorów w Polsce) oraz „Nie wysyłaj”. Dopiero dotknięcie
 * akcji przez użytkownika ponawia wysyłkę; nieudana wiadomość jest wtedy
 * usuwana z historii, żeby nie było duplikatu.
 */
public final class MmsRetry {
    private MmsRetry() {}

    public static final String ACTION_RETRY_HIGH =
            "pl.piotr.wiadomosci.MMS_RETRY_HIGH";
    public static final String ACTION_RETRY_DISMISS =
            "pl.piotr.wiadomosci.MMS_RETRY_DISMISS";

    public static final String KIND_IMAGE = "zdjecie";
    public static final String KIND_VIDEO = "wideo";
    public static final String KIND_AUDIO = "glos";

    private static final String PREFS = "mms_ponowienie";
    private static final String KEY = "lista";
    private static final long MAX_AGE_MS = 7L * 24 * 3600 * 1000;
    private static final long MAX_SOURCE_BYTES = 128L * 1024 * 1024;

    private static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "mms_ponowienie");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /**
     * Kopiuje oryginał załącznika do pamięci aplikacji i zapisuje rekord
     * ponowienia. Zwraca id rekordu albo null (np. za duży plik — wtedy
     * wysyłka idzie normalnie, tylko bez propozycji ponowienia).
     * Wywoływać poza wątkiem UI.
     */
    public static String saveSource(Context ctx, Uri source, String kind,
                                    String address, String text, int quality) {
        if (source == null) return null;
        String id = Long.toString(System.currentTimeMillis(), 36)
                + Integer.toString((int) (Math.random() * 0xffffff), 36);
        File out = new File(dir(ctx), id + ".bin");
        try (InputStream in = ctx.getContentResolver().openInputStream(source);
             OutputStream os = new FileOutputStream(out)) {
            if (in == null) return null;
            byte[] buf = new byte[65536];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_SOURCE_BYTES) {
                    out.delete();
                    return null;
                }
                os.write(buf, 0, n);
            }
        } catch (Exception e) {
            out.delete();
            return null;
        }
        if (out.length() == 0) {
            out.delete();
            return null;
        }
        return saveRecord(ctx, id, out, kind, address, text, quality)
                ? id : null;
    }

    /** Jak wyżej, dla załącznika trzymanego w pamięci (głosówka AMR). */
    public static String saveBytes(Context ctx, byte[] data, String kind,
                                   String address, String text, int quality) {
        if (data == null || data.length == 0) return null;
        String id = Long.toString(System.currentTimeMillis(), 36)
                + Integer.toString((int) (Math.random() * 0xffffff), 36);
        File out = new File(dir(ctx), id + ".bin");
        try (OutputStream os = new FileOutputStream(out)) {
            os.write(data);
        } catch (Exception e) {
            out.delete();
            return null;
        }
        return saveRecord(ctx, id, out, kind, address, text, quality)
                ? id : null;
    }

    private static synchronized boolean saveRecord(Context ctx, String id,
                                                   File file, String kind,
                                                   String address, String text,
                                                   int quality) {
        try {
            JSONArray arr = records(ctx);
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("kind", kind);
            o.put("address", address == null ? "" : address);
            o.put("text", text == null ? "" : text);
            o.put("quality", quality);
            o.put("path", file.getAbsolutePath());
            o.put("mms_id", -1);
            o.put("created", System.currentTimeMillis());
            arr.put(o);
            save(ctx, prune(arr));
            return true;
        } catch (Exception e) {
            file.delete();
            return false;
        }
    }

    /** Dopisuje id zapisanej wiadomości MMS do rekordu ponowienia. */
    public static synchronized void attachMmsId(Context ctx, String id,
                                                long mmsId) {
        if (id == null || id.isEmpty()) return;
        try {
            JSONArray arr = records(ctx);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && id.equals(o.optString("id"))) {
                    o.put("mms_id", mmsId);
                }
            }
            save(ctx, arr);
        } catch (Exception ignored) {}
    }

    private static JSONArray records(Context ctx) {
        try {
            String s = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY, "[]");
            return new JSONArray(s);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private static void save(Context ctx, JSONArray arr) {
        SharedPreferences sp =
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit().putString(KEY, arr.toString()).apply();
    }

    /** Usuwa rekordy starsze niż 7 dni razem z plikami oryginałów. */
    private static JSONArray prune(JSONArray arr) {
        JSONArray kept = new JSONArray();
        long now = System.currentTimeMillis();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (now - o.optLong("created", now) > MAX_AGE_MS) {
                deleteFile(o.optString("path", ""));
            } else {
                kept.put(o);
            }
        }
        return kept;
    }

    private static JSONObject find(Context ctx, String id) {
        if (id == null || id.isEmpty()) return null;
        JSONArray arr = records(ctx);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && id.equals(o.optString("id"))) return o;
        }
        return null;
    }

    /** Kasuje rekord i plik oryginału (sukces wysyłki albo rezygnacja). */
    public static synchronized void clear(Context ctx, String id) {
        if (id == null || id.isEmpty()) return;
        JSONArray arr = records(ctx);
        JSONArray kept = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (id.equals(o.optString("id"))) {
                deleteFile(o.optString("path", ""));
            } else {
                kept.put(o);
            }
        }
        save(ctx, kept);
    }

    private static void deleteFile(String path) {
        if (path == null || path.isEmpty()) return;
        try {
            new File(path).delete();
        } catch (Exception ignored) {}
    }

    /**
     * Po błędzie wysyłki w jakości Maksymalnej: powiadomienie z propozycją
     * ponowienia w jakości Wysokiej. Zwraca true, gdy propozycję pokazano
     * (wołający może wtedy pominąć zwykły komunikat o błędzie).
     */
    public static boolean offerRetryInHigh(Context ctx, String retryId) {
        JSONObject o = find(ctx, retryId);
        if (o == null) return false;
        if (!MmsQuality.shouldOfferRetryInHigh(o.optInt("quality", -1))) {
            clear(ctx, retryId);
            return false;
        }
        File source = new File(o.optString("path", ""));
        if (!source.exists() || source.length() == 0) {
            clear(ctx, retryId);
            return false;
        }
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return false;
        String channelId = "mms_ponowienie";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(channelId,
                    "Błędy wysyłki MMS", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("Propozycja ponowienia wysyłki MMS "
                    + "w niższej jakości po błędzie operatora.");
            nm.createNotificationChannel(ch);
        }
        String kindLabel = KIND_VIDEO.equals(o.optString("kind"))
                ? "wideo" : KIND_AUDIO.equals(o.optString("kind"))
                ? "wiadomości głosowej" : "zdjęcia";
        String text = "MMS ze " + kindLabel + " w jakości Maksymalnej "
                + "(ok. 580 KB) nie przeszedł u operatora — do innej sieci "
                + "limit to zwykle ok. 300 KB. Możesz wysłać ponownie "
                + "w jakości Wysokiej (ok. 280 KB).";
        int notifId = 0x4d4d5300 + (retryId.hashCode() & 0xffff);
        Intent retryIntent = new Intent(ctx, MmsStatusReceiver.class)
                .setAction(ACTION_RETRY_HIGH)
                // Data URI z retry_id: tożsamość PendingIntenta rozróżnia
                // równoległe propozycje ponowienia (extras się nie liczą,
                // a notifId z hasha mógłby kolidować) — audyt A2.
                .setData(Uri.parse("wiadomosci://mms/retry/" + retryId))
                .putExtra("retry_id", retryId)
                .putExtra("notif_id", notifId);
        PendingIntent retryPi = PendingIntent.getBroadcast(ctx,
                notifId, retryIntent,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Intent dismissIntent = new Intent(ctx, MmsStatusReceiver.class)
                .setAction(ACTION_RETRY_DISMISS)
                .setData(Uri.parse("wiadomosci://mms/retry-dismiss/" + retryId))
                .putExtra("retry_id", retryId)
                .putExtra("notif_id", notifId);
        PendingIntent dismissPi = PendingIntent.getBroadcast(ctx,
                notifId + 1, dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, channelId)
                : new Notification.Builder(ctx);
        b.setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Nie udało się wysłać MMS")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .addAction(new Notification.Action.Builder(
                        R.drawable.ic_notification,
                        "Wyślij w jakości Wysokiej", retryPi).build())
                .addAction(new Notification.Action.Builder(
                        R.drawable.ic_notification,
                        "Nie wysyłaj", dismissPi).build());
        try {
            nm.notify(notifId, b.build());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Akcja „Nie wysyłaj”: kasuje rekord, plik i powiadomienie. */
    public static void dismiss(Context ctx, String retryId, int notifId) {
        clear(ctx, retryId);
        cancelNotification(ctx, notifId);
    }

    private static void cancelNotification(Context ctx, int notifId) {
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && notifId != 0) nm.cancel(notifId);
        } catch (Exception ignored) {}
    }

    /**
     * Akcja „Wyślij w jakości Wysokiej”: ponawia wysyłkę z zapisanego
     * oryginału w jakości Wysokiej i usuwa nieudaną wiadomość z historii.
     * Wywoływać poza wątkiem UI.
     */
    public static void retryInHigh(Context ctx, String retryId, int notifId) {
        JSONObject o = find(ctx, retryId);
        cancelNotification(ctx, notifId);
        if (o == null) return;
        String kind = o.optString("kind", KIND_IMAGE);
        String address = o.optString("address", "");
        String text = o.optString("text", "");
        long failedMmsId = o.optLong("mms_id", -1);
        File source = new File(o.optString("path", ""));
        try {
            if (!source.exists() || source.length() == 0) {
                throw new Exception("Brak zapisanego załącznika.");
            }
            Uri uri = Uri.fromFile(source);
            if (KIND_VIDEO.equals(kind)) {
                VideoTranscoder.Info info = VideoTranscoder.probe(
                        ctx, uri, MmsQuality.HIGH);
                VideoTranscoder.Prepared prepared =
                        VideoTranscoder.prepare(ctx, uri, info);
                try {
                    MmsManager.sendVideoFileMms(ctx, address, text,
                            prepared.file, MmsQuality.HIGH, null);
                } finally {
                    if (prepared.file != null) prepared.file.delete();
                }
            } else if (KIND_AUDIO.equals(kind)) {
                byte[] amr = Files.readAllBytes(source.toPath());
                int budget = MmsQuality.mediaBudgetBytes(MmsQuality.HIGH,
                        text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
                if (amr.length > budget) {
                    // Przycięcie AMR do budżetu Wysokiej (nagłówek zostaje,
                    // odtwarzacze tolerują ucięty koniec nagrania).
                    byte[] cut = new byte[budget];
                    System.arraycopy(amr, 0, cut, 0, budget);
                    amr = cut;
                }
                MmsManager.sendAudioMms(ctx, address, text, amr,
                        MmsQuality.HIGH);
            } else {
                MmsManager.sendImageMms(ctx, address, text, uri,
                        MmsQuality.HIGH);
            }
            // Nowa wiadomość zastępuje nieudaną — bez duplikatu w historii.
            if (failedMmsId > 0) {
                try {
                    ctx.getContentResolver().delete(
                            Uri.parse("content://mms/" + failedMmsId),
                            null, null);
                } catch (Exception ignored) {}
            }
            clear(ctx, retryId);
            toast(ctx, "Wysyłanie MMS w jakości Wysokiej…");
        } catch (Exception e) {
            toast(ctx, "Nie udało się ponowić wysyłki MMS: " + e.getMessage());
        }
    }

    private static void toast(Context ctx, String text) {
        try {
            Toast.makeText(ctx, text, Toast.LENGTH_LONG).show();
        } catch (Exception ignored) {}
    }
}
