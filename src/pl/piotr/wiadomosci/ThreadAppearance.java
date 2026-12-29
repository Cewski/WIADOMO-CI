package pl.piotr.wiadomosci;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import java.util.Map;

/**
 * Trwały zapis wyglądu pojedynczych rozmów (kolor + wzór tła albo
 * osobne zdjęcie tła tej rozmowy) per numer rozmówcy — osobny plik
 * SharedPreferences, jak stany rozmów, więc reset ustawień wyglądu
 * ich nie kasuje. Logika: ThreadAppearanceLogic; pliki zdjęć
 * (globalnego i per rozmowa): ChatBackground.
 *
 * Migracja: zapis sprzed v0.15.0 ("kolor,tło") wczytuje się bez
 * zmian jako rozmowa bez własnego zdjęcia, więc obowiązuje tło
 * globalne — dokładnie jak dotychczas. Żadna dodatkowa migracja
 * nie jest potrzebna i nic nie jest kasowane.
 */
public final class ThreadAppearance {
    private ThreadAppearance() {}

    private static final String FILE = "wyglad_rozmow";
    private static final String KEY = "wyglady";
    /** Migracja kolorów rozmów v0.14.4 (usunięte motywy) wykonana. */
    private static final String KEY_V144 = "wyglady_v144";

    /**
     * Jednorazowa migracja przy aktualizacji do v0.14.4: kolory
     * rozmów z usuniętych motywów wracają do domyślnego, Bursztyn
     * i grafit przechodzi na nowy kod. Bezpieczna przy każdym
     * wywołaniu — po migracji ustawia flagę KEY_V144.
     */
    private static synchronized void migrateIfNeeded(Context ctx) {
        SharedPreferences s = sp(ctx);
        if (s.getBoolean(KEY_V144, false)) return;
        Map<String, ThreadAppearanceLogic.Appearance> all =
                ThreadAppearanceLogic.decodeLegacy(s.getString(KEY, ""));
        s.edit().putString(KEY, ThreadAppearanceLogic.encode(all))
                .putBoolean(KEY_V144, true).apply();
    }

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Wygląd rozmowy o podanych adresach (domyślny, gdy nie ustawiono). */
    public static ThreadAppearanceLogic.Appearance forAddress(
            Context ctx, String addresses) {
        migrateIfNeeded(ctx);
        String key = ThreadStateLogic.keyFor(addresses);
        if (key.isEmpty()) return new ThreadAppearanceLogic.Appearance();
        ThreadAppearanceLogic.Appearance a = ThreadAppearanceLogic
                .decode(sp(ctx).getString(KEY, "")).get(key);
        return a == null ? new ThreadAppearanceLogic.Appearance() : a;
    }

    /** Zapisuje kolor rozmowy (-1 = domyślny), zachowując jej tło. */
    public static void setColor(Context ctx, String addresses, int color) {
        ThreadAppearanceLogic.Appearance a = forAddress(ctx, addresses);
        a.color = ThreadAppearanceLogic.safeColor(color);
        save(ctx, addresses, a);
    }

    /**
     * Zapisuje wzór tła rozmowy (-1 = domyślne globalne), zachowując
     * kolor. Wybór wzoru albo tła globalnego wyłącza własne zdjęcie
     * tej rozmowy (plik zdjęcia zostaje, można je włączyć z powrotem
     * bez ponownego wyboru z galerii; kasuje je clearOwnPhoto).
     */
    public static void setBackground(Context ctx, String addresses, int background) {
        ThreadAppearanceLogic.Appearance a = forAddress(ctx, addresses);
        a.background = ThreadAppearanceLogic.safeBackground(background);
        a.ownPhoto = false;
        save(ctx, addresses, a);
    }

    /**
     * Włącza/wyłącza własne zdjęcie tła tej rozmowy, zachowując
     * kolor. Włączenie zeruje wzór do domyślnego (zdjęcie wygrywa
     * z tłem globalnym — ThreadAppearanceLogic.resolve). Samo
     * włączenie bez pliku zdjęcia jest bezpieczne: obowiązuje
     * wtedy fallback globalny.
     */
    public static void setOwnPhoto(Context ctx, String addresses,
                                   boolean enabled) {
        ThreadAppearanceLogic.Appearance a = forAddress(ctx, addresses);
        a.ownPhoto = enabled;
        if (enabled) a.background = ThreadAppearanceLogic.BG_DEFAULT;
        save(ctx, addresses, a);
    }

    /**
     * Kopiuje wybrane zdjęcie jako tło tylko tej rozmowy i włącza
     * je. Wołać w tle (dekodowanie i zapis pliku). Zwraca true
     * przy powodzeniu; przy błędzie poprzednie tło zostaje bez zmian.
     */
    public static boolean saveOwnPhoto(Context ctx, String addresses,
                                       Uri uri) {
        if (addresses == null || addresses.trim().isEmpty() || uri == null) {
            return false;
        }
        if (!ChatBackground.saveThreadPhoto(ctx, addresses, uri)) {
            return false;
        }
        setOwnPhoto(ctx, addresses, true);
        return true;
    }

    /** Usuwa zdjęcie tła tej rozmowy (plik + flaga); wraca tło globalne. */
    public static void clearOwnPhoto(Context ctx, String addresses) {
        ChatBackground.clearThreadPhoto(ctx, addresses);
        setOwnPhoto(ctx, addresses, false);
    }

    private static void save(Context ctx, String addresses,
                             ThreadAppearanceLogic.Appearance appearance) {
        migrateIfNeeded(ctx);
        String key = ThreadStateLogic.keyFor(addresses);
        if (key.isEmpty()) return;
        Map<String, ThreadAppearanceLogic.Appearance> all =
                ThreadAppearanceLogic.decode(sp(ctx).getString(KEY, ""));
        if (appearance.isDefault()) all.remove(key);
        else all.put(key, appearance);
        sp(ctx).edit().putString(KEY, ThreadAppearanceLogic.encode(all)).apply();
    }
}
