package pl.piotr.wiadomosci;

/** Testy JVM logiki wyglądu v0.31.0 (style, AMOLED, gęstość, awatary). */
public class AppearanceLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        check("styl klasyczny", AppearanceLogic.safeStyle(0) == 0);
        check("usunięty Expressive = klasyczny",
                AppearanceLogic.safeStyle(1) == AppearanceLogic.STYLE_CLASSIC);
        check("Soft UI", AppearanceLogic.safeStyle(2) == AppearanceLogic.STYLE_SOFT);
        check("usunięty Claymorphism = Soft UI", AppearanceLogic.safeStyle(3) == AppearanceLogic.STYLE_SOFT);
        check("nieznany styl = klasyczny", AppearanceLogic.safeStyle(99) == 0
                && AppearanceLogic.safeStyle(-1) == 0);

        check("tryb AMOLED wymusza ciemny",
                AppearanceLogic.themeForcesDark(AppearanceLogic.THEME_AMOLED)
                        && AppearanceLogic.isAmoled(AppearanceLogic.THEME_AMOLED));
        check("tryb ciemny nie jest AMOLED",
                AppearanceLogic.themeForcesDark(AppearanceLogic.THEME_DARK)
                        && !AppearanceLogic.isAmoled(AppearanceLogic.THEME_DARK));
        check("tryb jasny/system nie wymusza ciemnego",
                !AppearanceLogic.themeForcesDark(AppearanceLogic.THEME_LIGHT)
                        && !AppearanceLogic.themeForcesDark(AppearanceLogic.THEME_SYSTEM));
        check("nieznany tryb = systemowy",
                AppearanceLogic.safeTheme(42) == AppearanceLogic.THEME_SYSTEM);

        check("gęstość wygodna skala 1",
                AppearanceLogic.densityScale(AppearanceLogic.DENSITY_COMFORTABLE) == 1f);
        check("gęstość zwarta mniejsza",
                AppearanceLogic.densityScale(AppearanceLogic.DENSITY_COMPACT) < 1f
                        && AppearanceLogic.scaledDp(20, AppearanceLogic.DENSITY_COMPACT) < 20);
        check("gęstość nieznana = wygodna",
                AppearanceLogic.safeDensity(7) == AppearanceLogic.DENSITY_COMFORTABLE);
        check("skalowany odstęp min. 1 dp",
                AppearanceLogic.scaledDp(1, AppearanceLogic.DENSITY_COMPACT) >= 1);

        check("inicjał z nazwy", "A".equals(AppearanceLogic.avatarInitial("anna")));
        check("inicjał z numeru = ostatnia cyfra",
                "3".equals(AppearanceLogic.avatarInitial("+48 600 500 600")));
        check("inicjał pusty", "?".equals(AppearanceLogic.avatarInitial(""))
                && "?".equals(AppearanceLogic.avatarInitial(null)));
        int idx = AppearanceLogic.avatarColorIndex("Anna", 12);
        check("kolor awatara w zakresie i stabilny", idx >= 0 && idx < 12
                && idx == AppearanceLogic.avatarColorIndex("Anna", 12));
        check("kolor awatara pustej palety",
                AppearanceLogic.avatarColorIndex("Anna", 0) == 0);

        check("dymek klasyczny delikatnie zaokrąglony",
                AppearanceLogic.bubbleRadiusDp(AppearanceLogic.STYLE_CLASSIC) > 0
                        && AppearanceLogic.bubbleRadiusDp(AppearanceLogic.STYLE_CLASSIC)
                                < AppearanceLogic.bubbleRadiusDp(AppearanceLogic.STYLE_SOFT));
        check("karty klasyczne ostre, Soft UI miękkie",
                AppearanceLogic.cardRadiusDp(AppearanceLogic.STYLE_CLASSIC) == 0
                        && AppearanceLogic.cardRadiusDp(AppearanceLogic.STYLE_SOFT) >= 14);

        // Gradienty tła rozmowy (v0.31.0): nowe kody bezpieczne,
        // nieznane nadal = domyślne globalne.
        check("gradient błękitny bezpieczny",
                ThreadAppearanceLogic.safeBackground(
                        ThreadAppearanceLogic.BG_GRADIENT_BLUE)
                        == ThreadAppearanceLogic.BG_GRADIENT_BLUE);
        check("gradient zielony bezpieczny",
                ThreadAppearanceLogic.safeBackground(
                        ThreadAppearanceLogic.BG_GRADIENT_GREEN)
                        == ThreadAppearanceLogic.BG_GRADIENT_GREEN);
        check("gradient beżowy bezpieczny",
                ThreadAppearanceLogic.safeBackground(
                        ThreadAppearanceLogic.BG_GRADIENT_BEIGE)
                        == ThreadAppearanceLogic.BG_GRADIENT_BEIGE);
        check("nazwy gradientów istnieją",
                ThreadAppearanceLogic.BG_NAMES.length
                        == ThreadAppearanceLogic.BG_GRADIENT_BEIGE + 1);
        check("nieznane tło = domyślne",
                ThreadAppearanceLogic.safeBackground(99)
                        == ThreadAppearanceLogic.BG_DEFAULT);

        System.out.println("AppearanceLogicTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
