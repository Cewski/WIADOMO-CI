package pl.piotr.wiadomosci;

/**
 * Czysta logika wyglądu v0.31.0: style (Klasyczny / Soft UI), tryb AMOLED, gęstość interfejsu i kolory awatarów.
 * Bez zależności od Androida — testowalna na JVM
 * (tests/AppearanceLogicTest.java). Kolory i rysowanie: Ui.
 */
public final class AppearanceLogic {
    private AppearanceLogic() {}

    // Style wyglądu (wartości zgodne z Prefs.UI_STYLE).
    public static final int STYLE_CLASSIC = 0;
    /** Dawny Material You Expressive — usunięty, działa jak Klasyczny. */
    public static final int STYLE_REMOVED_EXPRESSIVE = 1;
    public static final int STYLE_SOFT = 2;
    /** Dawny Claymorphism — usunięty v0.32.0, migruje do Soft UI. */
    public static final int STYLE_REMOVED_CLAY = 3;

    /** Bezpieczny styl: usunięty Clay = Soft UI, inne nieznane = Klasyczny. */
    public static int safeStyle(int style) {
        if (style == STYLE_SOFT || style == STYLE_REMOVED_CLAY) return STYLE_SOFT;
        return STYLE_CLASSIC;
    }

    // Tryb wyświetlania (Prefs.THEME): 0 system, 1 jasny, 2 ciemny,
    // 3 AMOLED (ciemny na czystej czerni, v0.31.0).
    public static final int THEME_SYSTEM = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;
    public static final int THEME_AMOLED = 3;

    public static int safeTheme(int theme) {
        return (theme >= THEME_SYSTEM && theme <= THEME_AMOLED)
                ? theme : THEME_SYSTEM;
    }

    /** Czy tryb wymusza ciemny wygląd niezależnie od systemu. */
    public static boolean themeForcesDark(int theme) {
        int t = safeTheme(theme);
        return t == THEME_DARK || t == THEME_AMOLED;
    }

    /** Czy tryb to AMOLED (czysta czerń). */
    public static boolean isAmoled(int theme) {
        return safeTheme(theme) == THEME_AMOLED;
    }

    // Gęstość interfejsu (Prefs.DENSITY, v0.31.0).
    public static final int DENSITY_COMFORTABLE = 0;
    public static final int DENSITY_COMPACT = 1;

    public static int safeDensity(int density) {
        return density == DENSITY_COMPACT
                ? DENSITY_COMPACT : DENSITY_COMFORTABLE;
    }

    /**
     * Skala odstępów wg gęstości: wygodna = 1, zwarta = 0,78.
     * Cele dotykowe (min. 48 dp) nie są skalowane — skalowane są
     * tylko odstępy i paddingi wierszy/kart/dymków.
     */
    public static float densityScale(int density) {
        return safeDensity(density) == DENSITY_COMPACT ? 0.78f : 1f;
    }

    /** Odstęp w dp po uwzględnieniu gęstości (min. 1 dp). */
    public static int scaledDp(int dp, int density) {
        return Math.max(1, Math.round(dp * densityScale(density)));
    }

    /**
     * Indeks koloru awatara z inicjałem: stabilny dla nazwy/numeru,
     * w zakresie 0..count-1. Paleta w Ui (błękity/zielenie/beże,
     * bez fioletu i różu).
     */
    public static int avatarColorIndex(String title, int count) {
        if (count <= 0) return 0;
        int hash = title == null ? 0 : title.trim().hashCode();
        return Math.floorMod(hash, count);
    }

    /** Inicjał awatara: pierwsza litera, dla numeru ostatnia cyfra. */
    public static String avatarInitial(String title) {
        if (title == null) return "?";
        String t = title.trim();
        if (t.isEmpty()) return "?";
        char ch = t.charAt(0);
        if (ch == '+' && t.length() > 1) ch = t.charAt(t.length() - 1);
        return String.valueOf(Character.toUpperCase(ch));
    }

    /** Zaokrąglenie dymka wg stylu (dp): klasyczny delikatne. */
    public static int bubbleRadiusDp(int style) {
        switch (safeStyle(style)) {
            case STYLE_SOFT: return 18;
            default: return 10; // klasyczny: delikatne, nie ostre
        }
    }

    /** Zaokrąglenie kart/wierszy wg stylu (dp). */
    public static int cardRadiusDp(int style) {
        switch (safeStyle(style)) {
            case STYLE_SOFT: return 16;
            default: return 0; // klasyczny: ostre rogi kart
        }
    }
}
