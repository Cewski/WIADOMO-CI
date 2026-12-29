package pl.piotr.wiadomosci;

/**
 * Dostosowanie interfejsu do ustawień systemowych (v0.14.4):
 * wielkości ekranu, gęstości (density) i wielkości czcionki
 * (fontScale). Tekst w aplikacji jest w sp (system skaluje go
 * fontScale), elementy w dp (system skaluje je density) — ta
 * logika tylko dobiera rozmiary w dp tak, by przy dużej czcionce
 * systemowej nic się nie ucinało, a na małych i dużych ekranach
 * układ był proporcjonalny. Czysta Java — testowalna na JVM
 * (tests/ScalingLogicTest.java).
 */
public final class ScalingLogic {
    private ScalingLogic() {}

    /** Maksymalna szerokość treści na dużych ekranach (dp). */
    public static final int MAX_CONTENT_WIDTH_DP = 840;
    /** Minimalny cel dotykowy (dp), także przy dużej czcionce. */
    public static final int MIN_TOUCH_TARGET_DP = 48;

    /** Bezpieczny fontScale (uszkodzony/zerowy = 1,0). */
    public static float safeFontScale(float fontScale) {
        if (Float.isNaN(fontScale) || Float.isInfinite(fontScale)
                || fontScale <= 0f) {
            return 1f;
        }
        return Math.max(0.5f, Math.min(3f, fontScale));
    }

    /**
     * Rozmiar elementu z tekstem (awatar z inicjałem, badge):
     * rośnie wraz z fontScale, by tekst w sp nie był ucinany przez
     * stały rozmiar w dp; przy małej czcionce nie kurczy się poniżej
     * rozmiaru bazowego. Wzrost ograniczony do +60%.
     */
    public static int textElementDp(int baseDp, float fontScale) {
        float scale = Math.max(1f, Math.min(1.6f, safeFontScale(fontScale)));
        return Math.round(baseDp * scale);
    }

    /**
     * Cel dotykowy: nigdy poniżej 48 dp, przy dużej czcionce
     * systemowej rośnie proporcjonalnie do tekstu (do +40%).
     */
    public static int touchTargetDp(int baseDp, float fontScale) {
        float scale = Math.max(1f, Math.min(1.4f, safeFontScale(fontScale)));
        return Math.max(MIN_TOUCH_TARGET_DP, Math.round(baseDp * scale));
    }

    /**
     * Margines boczny treści (dp) dla szerokości ekranu: na małych
     * ekranach mniejszy, by nie zabierać miejsca tekstowi; na
     * dużych treść ograniczona do MAX_CONTENT_WIDTH_DP i wyśrodkowana.
     */
    public static int contentSidePaddingDp(int screenWidthDp, int basePaddingDp) {
        if (screenWidthDp <= 0) return basePaddingDp;
        if (screenWidthDp < 360) return Math.max(4, basePaddingDp - 2);
        if (screenWidthDp <= MAX_CONTENT_WIDTH_DP) return basePaddingDp;
        return basePaddingDp + (screenWidthDp - MAX_CONTENT_WIDTH_DP) / 2;
    }

    /**
     * Maksymalna szerokość dymka wiadomości (dp): proporcja ekranu
     * rośnie z fontScale (większy tekst potrzebuje szerszego dymka,
     * inaczej łamie się co słowo), z twardym limitem na dużych
     * ekranach i zapasem na awatar/marginesy na małych.
     */
    public static int bubbleMaxWidthDp(int screenWidthDp, float fontScale) {
        int width = screenWidthDp > 0 ? screenWidthDp : 360;
        float fraction = safeFontScale(fontScale) > 1.15f ? 0.85f : 0.78f;
        int byScreen = Math.round(width * fraction);
        return Math.max(160, Math.min(byScreen, 560));
    }
}
