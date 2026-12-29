package pl.piotr.wiadomosci;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;

/**
 * Trwały zapis stanów rozmów (przypięte / archiwum / wyciszone /
 * zablokowane) w osobnym pliku SharedPreferences — reset ustawień
 * wyglądu ich nie kasuje. Logika: ThreadStateLogic.
 */
public final class ThreadStates {
    private ThreadStates() {}

    private static final String FILE = "stany_rozmow";
    private static final String KEY = "stany";

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static Map<String, Integer> loadAll(Context ctx) {
        return ThreadStateLogic.decode(sp(ctx).getString(KEY, ""));
    }

    /** Maska stanu rozmowy o podanych adresach (0 = zwykła rozmowa). */
    public static int maskFor(Context ctx, String addresses) {
        String key = ThreadStateLogic.keyFor(addresses);
        if (key.isEmpty()) return 0;
        Integer mask = loadAll(ctx).get(key);
        return mask == null ? 0 : mask;
    }

    /** Ustawia/czyści flagę rozmowy i zapisuje; zwraca nową maskę. */
    public static int setFlag(Context ctx, String addresses, int flag, boolean on) {
        String key = ThreadStateLogic.keyFor(addresses);
        if (key.isEmpty()) return 0;
        Map<String, Integer> all = loadAll(ctx);
        Integer current = all.get(key);
        int mask = ThreadStateLogic.withFlag(current == null ? 0 : current, flag, on);
        if (mask == 0) all.remove(key);
        else all.put(key, mask);
        sp(ctx).edit().putString(KEY, ThreadStateLogic.encode(all)).apply();
        return mask;
    }

    /**
     * Nowa wiadomość przychodząca od adresu: rozmowa wraca z archiwum.
     * Zwraca maskę po zmianie (do decyzji o powiadomieniu).
     */
    public static int onIncoming(Context ctx, String address) {
        String key = ThreadStateLogic.keyFor(address);
        if (key.isEmpty()) return 0;
        Map<String, Integer> all = loadAll(ctx);
        Integer current = all.get(key);
        int mask = current == null ? 0 : current;
        int updated = ThreadStateLogic.onIncoming(mask);
        if (updated != mask) {
            if (updated == 0) all.remove(key);
            else all.put(key, updated);
            sp(ctx).edit().putString(KEY, ThreadStateLogic.encode(all)).apply();
        }
        return updated;
    }
}
