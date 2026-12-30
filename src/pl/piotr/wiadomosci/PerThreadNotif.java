package pl.piotr.wiadomosci;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Powiadomienie per rozmowa (v0.22.0, jak QKSMS/Textra): wybrana
 * rozmowa może mieć własny tryb powiadomienia niezależny od
 * ustawień globalnych. Realizacja kanałem powiadomień per rozmowa
 * (Util.ensureThreadChannel) — kanał jest niezmienny po utworzeniu,
 * więc tryb wchodzi w id kanału.
 */
public final class PerThreadNotif {
    private PerThreadNotif() {}

    public static final int MODE_DEFAULT = 0;
    public static final int MODE_SILENT = 1;    // bez dźwięku i wibracji, bez banera
    public static final int MODE_ALERT = 2;     // baner + dźwięk + wibracja zawsze
    public static final int MODE_CALM = 3;      // dźwięk i wibracja, bez banera

    public static final String[] MODE_NAMES = {
            "Jak w ustawieniach ogólnych",
            "Ciche (bez dźwięku, wibracji i banera)",
            "Zawsze alarmuj (baner, dźwięk, wibracja)",
            "Spokojne (dźwięk i wibracja, bez banera)"};

    private static final String FILE = "powiadomienia_rozmow";

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static String key(String address) {
        return ThreadStateLogic.keyFor(address == null ? "" : address);
    }

    public static int modeFor(Context c, String address) {
        String k = key(address);
        if (k.isEmpty()) return MODE_DEFAULT;
        int v = sp(c).getInt(k, MODE_DEFAULT);
        return (v < 0 || v >= MODE_NAMES.length) ? MODE_DEFAULT : v;
    }

    public static void setMode(Context c, String address, int mode) {
        String k = key(address);
        if (k.isEmpty()) return;
        if (mode == MODE_DEFAULT) {
            sp(c).edit().remove(k).apply();
        } else {
            sp(c).edit().putInt(k, mode).apply();
        }
    }

    /** Czy tryb wymusza baner heads-up (null = wg ustawień globalnych). */
    public static Boolean headsUp(int mode) {
        if (mode == MODE_ALERT) return Boolean.TRUE;
        if (mode == MODE_SILENT || mode == MODE_CALM) return Boolean.FALSE;
        return null;
    }

    public static Boolean sound(int mode) {
        if (mode == MODE_ALERT || mode == MODE_CALM) return Boolean.TRUE;
        if (mode == MODE_SILENT) return Boolean.FALSE;
        return null;
    }

    public static Boolean vibrate(int mode) {
        return sound(mode);
    }
}
