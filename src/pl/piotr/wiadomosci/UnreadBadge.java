package pl.piotr.wiadomosci;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.provider.Telephony;

/**
 * Licznik nieprzeczytanych na ikonie aplikacji (v0.13.0), bez nowych
 * uprawnień.
 *
 * Android nie ma jednego API badge'a: większość launcherów (też
 * HONOR/MagicOS) pokazuje liczbę na podstawie aktywnych powiadomień
 * aplikacji — dlatego powiadomienie o wiadomości niesie setNumber()
 * z liczbą nieprzeczytanych (Util.notifyMessage), a po przeczytaniu
 * powiadomienie jest anulowane. Dodatkowo wysyłamy bezpieczne
 * broadcasty w stylu ShortcutBadger (Samsung / Sony / HTC / LG /
 * Apex), które część launcherów honoruje; launchery wymagające
 * osobnych uprawnień (np. Nova/TeslaUnread, Huawei przez provider)
 * świadomie pomijamy — tam licznik zależy od powiadomień.
 */
public final class UnreadBadge {
    private UnreadBadge() {}

    private static volatile int cachedCount = 0;

    /** Ostatnio policzona liczba nieprzeczytanych (do setNumber). */
    public static int cachedCount() {
        return cachedCount;
    }

    /** Liczy nieprzeczytane SMS + MMS (wołać w tle). */
    public static int countUnread(Context ctx) {
        int total = 0;
        total += count(ctx, Telephony.Sms.CONTENT_URI,
                Telephony.Sms.READ + "=0 AND " + Telephony.Sms.TYPE + "="
                        + Telephony.Sms.MESSAGE_TYPE_INBOX);
        total += count(ctx, Telephony.Mms.CONTENT_URI,
                Telephony.Mms.READ + "=0 AND " + Telephony.Mms.MESSAGE_BOX + "="
                        + Telephony.Mms.MESSAGE_BOX_INBOX);
        cachedCount = total;
        return total;
    }

    private static int count(Context ctx, android.net.Uri uri, String where) {
        try {
            Cursor c = ctx.getContentResolver().query(uri,
                    new String[]{"_id"}, where, null, null);
            if (c != null) {
                try {
                    return c.getCount();
                } finally {
                    c.close();
                }
            }
        } catch (Exception ignored) {}
        return 0;
    }

    /** Przelicza licznik w tle i wysyła broadcasty badge'a. */
    public static void refreshAsync(final Context ctx) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            int n = countUnread(app);
            broadcast(app, n);
        }).start();
    }

    /** Broadcasty badge'a honorowane przez część launcherów (best effort). */
    public static void broadcast(Context ctx, int count) {
        String pkg = ctx.getPackageName();
        String cls = pkg + ".MainActivity";
        // Samsung / ogólny BADGE_COUNT_UPDATE (też część launcherów HONOR).
        try {
            Intent i = new Intent("android.intent.action.BADGE_COUNT_UPDATE");
            i.putExtra("badge_count", count);
            i.putExtra("badge_count_package_name", pkg);
            i.putExtra("badge_count_class_name", cls);
            ctx.sendBroadcast(i);
        } catch (Exception ignored) {}
        // Sony.
        try {
            Intent i = new Intent("com.sonyericsson.home.action.UPDATE_BADGE");
            i.putExtra("com.sonyericsson.home.intent.extra.badge.ACTIVITY_NAME", cls);
            i.putExtra("com.sonyericsson.home.intent.extra.badge.SHOW_MESSAGE",
                    count > 0);
            i.putExtra("com.sonyericsson.home.intent.extra.badge.MESSAGE",
                    String.valueOf(count));
            i.putExtra("com.sonyericsson.home.intent.extra.badge.PACKAGE_NAME", pkg);
            ctx.sendBroadcast(i);
        } catch (Exception ignored) {}
        // HTC.
        try {
            Intent i = new Intent("com.htc.launcher.action.UPDATE_SHORTCUT");
            i.putExtra("packagename", pkg);
            i.putExtra("count", count);
            ctx.sendBroadcast(i);
        } catch (Exception ignored) {}
        // LG.
        try {
            Intent i = new Intent("android.intent.action.BADGE_COUNT_UPDATE");
            i.putExtra("badge_count", count);
            i.putExtra("badge_count_package_name", pkg);
            i.putExtra("badge_count_class_name", cls);
            i.setPackage("com.lge.launcher2");
            ctx.sendBroadcast(i);
        } catch (Exception ignored) {}
        // Apex.
        try {
            Intent i = new Intent("com.anddoes.launcher.COUNTER_CHANGED");
            i.putExtra("package", pkg);
            i.putExtra("class", cls);
            i.putExtra("count", count);
            ctx.sendBroadcast(i);
        } catch (Exception ignored) {}
    }
}
