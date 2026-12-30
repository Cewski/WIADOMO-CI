package pl.piotr.wiadomosci;

/** Testy JVM palety kolorów, kontrastu i grubości czcionki. */
public class PaletteTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    /** Odcień HSV w stopniach 0-360. */
    private static double hue(int argb) {
        double r = ((argb >> 16) & 0xFF) / 255.0;
        double g = ((argb >> 8) & 0xFF) / 255.0;
        double b = (argb & 0xFF) / 255.0;
        double max = Math.max(r, Math.max(g, b));
        double min = Math.min(r, Math.min(g, b));
        double d = max - min;
        if (d == 0) return 0;
        double h;
        if (max == r) h = 60 * (((g - b) / d) % 6);
        else if (max == g) h = 60 * ((b - r) / d + 2);
        else h = 60 * ((r - g) / d + 4);
        return h < 0 ? h + 360 : h;
    }

    /** Nasycenie HSV 0-1. */
    private static double saturation(int argb) {
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        return max == 0 ? 0 : (max - min) / (double) max;
    }

    /** Zakazany odcień (v0.15.0): hue 255-355 przy widocznym nasyceniu. */
    private static boolean forbiddenHue(int argb) {
        double h = hue(argb);
        return h >= 255 && h <= 355 && saturation(argb) > 0.03;
    }

    private static String hex(int argb) {
        return String.format("#%06X", argb & 0xFFFFFF);
    }

    public static void main(String[] args) {
        int white = 0xFFFFFFFF;
        int black = 0xFF000000;
        check("kontrast biel/czerń = 21",
                Math.abs(Palette.contrastRatio(white, black) - 21.0) < 0.1);
        check("kontrast ten sam kolor = 1",
                Math.abs(Palette.contrastRatio(white, white) - 1.0) < 0.001);
        check("9 kolorów", Palette.COLOR_NAMES.length == 9);
        // v0.15.0: indeks 7 = stalowy błękit, indeks 8 = beżowy
        // (te same indeksy co wcześniej — migracja automatyczna).
        check("indeks 7 to Stalowy błękit",
                Palette.COLOR_NAMES[7].equals("Stalowy błękit"));
        check("indeks 8 to Beżowy", Palette.COLOR_NAMES[8].equals("Beżowy"));
        check("motyw 3 to Granatowa noc",
                Palette.THEME_NAMES[3].equals("Granatowa noc"));
        for (String n : Palette.COLOR_NAMES) {
            String low = n.toLowerCase(java.util.Locale.ROOT);
            check("nazwa koloru bez zakazanych odcieni: " + n,
                    !low.contains("fiolet") && !low.contains("róż")
                            && !low.contains("indygo")
                            && !low.contains("lawend"));
        }
        for (int i = 0; i < Palette.THEME_NAMES.length; i++) {
            String low = (Palette.THEME_NAMES[i] + " "
                    + Palette.THEME_DESCRIPTIONS[i])
                    .toLowerCase(java.util.Locale.ROOT);
            check("nazwa i opis motywu bez zakazanych odcieni: "
                            + Palette.THEME_NAMES[i],
                    !low.contains("fiolet") && !low.contains("róż")
                            && !low.contains("indygo")
                            && !low.contains("lawend"));
        }
        // Odcienie nowych kolorów: stalowy błękit bez domieszki
        // czerwieni (hue błękitu), beżowe dymki w zakresie beżu.
        check("stalowy błękit ma hue błękitu",
                hue(Palette.ACCENT_LIGHT[7]) >= 190
                        && hue(Palette.ACCENT_LIGHT[7]) <= 225);
        check("dymek beżowy ma hue beżu",
                hue(Palette.BUBBLE_OUT_LIGHT[8]) >= 25
                        && hue(Palette.BUBBLE_OUT_LIGHT[8]) <= 50);
        check("jasny dymek czerwonego jest beżowy, nie różowy",
                hue(Palette.BUBBLE_OUT_LIGHT[3]) >= 25
                        && hue(Palette.BUBBLE_OUT_LIGHT[3]) <= 50);
        int[][] arrays = {Palette.HEADER_LIGHT, Palette.HEADER_DARK,
                Palette.ACCENT_LIGHT, Palette.ACCENT_DARK,
                Palette.BUBBLE_OUT_LIGHT, Palette.BUBBLE_OUT_DARK,
                Palette.ACCENT_TEXT_LIGHT, Palette.ACCENT_TEXT_DARK};
        for (int[] a : arrays) check("tablica 9 kolorów", a.length == 9);
        // Biały tekst na pasku i przyciskach akcentu: min. 4,0 (duży tekst/ikony),
        // docelowo AA 4,5 dla większości.
        for (int i = 0; i < 9; i++) {
            check("nagłówek jasny " + Palette.COLOR_NAMES[i] + " kontrast >= 4,0",
                    Palette.contrastRatio(Palette.HEADER_LIGHT[i], white) >= 4.0);
            check("akcent jasny " + Palette.COLOR_NAMES[i] + " kontrast >= 3,5",
                    Palette.contrastRatio(Palette.ACCENT_LIGHT[i], white) >= 3.5);
            check("dymek jasny " + Palette.COLOR_NAMES[i] + " z ciemnym tekstem >= 7",
                    Palette.contrastRatio(Palette.BUBBLE_OUT_LIGHT[i], 0xFF1A2B22) >= 7.0);
            check("dymek ciemny " + Palette.COLOR_NAMES[i] + " z jasnym tekstem >= 4,5",
                    Palette.contrastRatio(Palette.BUBBLE_OUT_DARK[i], 0xFFE6EFE9) >= 4.5);
            check("tekst akcentu jasny " + Palette.COLOR_NAMES[i] + " >= 4,5",
                    Palette.contrastRatio(Palette.ACCENT_TEXT_LIGHT[i], 0xFFF4F7F4) >= 4.5);
            check("tekst akcentu ciemny " + Palette.COLOR_NAMES[i] + " >= 4,5",
                    Palette.contrastRatio(Palette.ACCENT_TEXT_DARK[i], 0xFF101714) >= 4.5);
        }
        // Material 3: powierzchnie tonalne — tekst AA (>= 4,5) na każdej.
        for (int i = 0; i < 9; i++) {
            check("kontener tonalny jasny " + Palette.COLOR_NAMES[i] + " >= 4,5",
                    Palette.contrastRatio(Palette.primaryContainer(i, false),
                            Palette.onPrimaryContainer(i, false)) >= 4.5);
            check("kontener tonalny ciemny " + Palette.COLOR_NAMES[i] + " >= 4,5",
                    Palette.contrastRatio(Palette.primaryContainer(i, true),
                            Palette.onPrimaryContainer(i, true)) >= 4.5);
            check("powierzchnia jasna " + Palette.COLOR_NAMES[i] + " z tekstem >= 7",
                    Palette.contrastRatio(Palette.surface(i, false), 0xFF1B2A24) >= 7.0);
            check("powierzchnia ciemna " + Palette.COLOR_NAMES[i] + " z tekstem >= 7",
                    Palette.contrastRatio(Palette.surface(i, true), 0xFFE6EFE9) >= 7.0);
            check("powierzchnia wariantowa jasna " + Palette.COLOR_NAMES[i] + " >= 7",
                    Palette.contrastRatio(Palette.surfaceVariant(i, false),
                            0xFF1B2A24) >= 7.0);
            check("powierzchnia wariantowa ciemna " + Palette.COLOR_NAMES[i] + " >= 7",
                    Palette.contrastRatio(Palette.surfaceVariant(i, true),
                            0xFFE6EFE9) >= 7.0);
            check("dymek przychodzący (surface) jasny " + Palette.COLOR_NAMES[i],
                    Palette.contrastRatio(Palette.surface(i, false), 0xFF1B2A24) >= 4.5);
        }
        // Gotowe motywy (v0.13.0): min. 6, komplet kolorów, kontrast AA
        // każdej pary tekst/tło w trybie jasnym i ciemnym.
        check("12 gotowych motywów (7 dotychczasowych + 5 nowych v0.32.0)",
                Palette.THEME_NAMES.length == 12);
        check("Bursztyn i grafit na indeksie 6",
                Palette.THEME_NAMES[6].equals("Bursztyn i grafit")
                        && Palette.THEME_DESCRIPTIONS[6].length() > 10);
        for (String removed : new String[]{"Neonowa zieleń", "Neonowy róż",
                "Neonowy cyjan", "Neonowy pomarańcz", "Neonowy fiolet",
                "Żółć na czerni", "Czerń na żółci"}) {
            boolean present = false;
            for (String n : Palette.THEME_NAMES) if (n.equals(removed)) present = true;
            check("usunięty motyw " + removed, !present);
        }
        check("indeksy starych motywów bez zmian",
                Palette.THEME_NAMES[0].equals("Spokojna zieleń")
                        && Palette.THEME_NAMES[5].equals("Mięta"));
        // Migracja motywu sprzed v0.14.4 (14 motywów).
        check("migracja motywu: własny kolor zostaje",
                Palette.migrateLegacyTheme(-1) == Palette.CUSTOM_THEME);
        for (int i = 0; i <= 5; i++) {
            check("migracja motywu " + i + " bez zmian",
                    Palette.migrateLegacyTheme(i) == i);
        }
        for (int i = 6; i <= 12; i++) {
            check("migracja usuniętego motywu " + i + " na Spokojną zieleń",
                    Palette.migrateLegacyTheme(i) == 0);
        }
        check("migracja Bursztynu 13 na 6",
                Palette.migrateLegacyTheme(13) == 6);
        check("migracja motywu spoza zakresu = własny kolor",
                Palette.migrateLegacyTheme(99) == Palette.CUSTOM_THEME
                        && Palette.migrateLegacyTheme(-7) == Palette.CUSTOM_THEME);
        int[][] themeArrays = {Palette.THEME_COLOR_INDEX,
                Palette.THEME_ACCENT_LIGHT, Palette.THEME_ACCENT_DARK,
                Palette.THEME_ACCENT_TEXT_LIGHT, Palette.THEME_ACCENT_TEXT_DARK,
                Palette.THEME_HEADER_LIGHT, Palette.THEME_HEADER_DARK,
                Palette.THEME_BUBBLE_OUT_LIGHT, Palette.THEME_BUBBLE_OUT_DARK,
                Palette.THEME_BUBBLE_IN_LIGHT, Palette.THEME_BUBBLE_IN_DARK,
                Palette.THEME_BG_LIGHT, Palette.THEME_BG_DARK,
                Palette.THEME_CHAT_BG_LIGHT, Palette.THEME_CHAT_BG_DARK,
                Palette.THEME_TEXT_LIGHT, Palette.THEME_TEXT_DARK,
                Palette.THEME_MUTED_LIGHT, Palette.THEME_MUTED_DARK,
                Palette.THEME_DIVIDER_LIGHT, Palette.THEME_DIVIDER_DARK,
                Palette.THEME_OUTLINE_LIGHT, Palette.THEME_OUTLINE_DARK,
                Palette.THEME_DESCRIPTIONS.length == Palette.THEME_NAMES.length
                        ? new int[Palette.THEME_NAMES.length] : new int[0]};
        for (int[] a : themeArrays) {
            check("tablica motywów ma tyle pozycji, co nazwy",
                    a.length == Palette.THEME_NAMES.length);
        }
        // v0.15.0: żaden kolor palety, motywów ani powierzchni
        // pochodnych (kontenery tonalne, powierzchnie) nie ma
        // zakazanego odcienia hue 255-355 przy nasyceniu > 0,03.
        for (int[] a : arrays) {
            for (int c : a) {
                check("paleta bez zakazanego hue " + hex(c),
                        !forbiddenHue(c));
            }
        }
        for (int[] a : themeArrays) {
            for (int c : a) {
                // THEME_COLOR_INDEX to indeksy, nie kolory.
                if (a == Palette.THEME_COLOR_INDEX) continue;
                check("motywy bez zakazanego hue " + hex(c),
                        !forbiddenHue(c));
            }
        }
        for (int i = 0; i < 9; i++) {
            for (boolean dark : new boolean[]{false, true}) {
                String mode = dark ? " ciemny" : " jasny";
                check("kontener tonalny bez zakazanego hue "
                                + Palette.COLOR_NAMES[i] + mode,
                        !forbiddenHue(Palette.primaryContainer(i, dark)));
                check("powierzchnia bez zakazanego hue "
                                + Palette.COLOR_NAMES[i] + mode,
                        !forbiddenHue(Palette.surface(i, dark)));
                check("powierzchnia wariantowa bez zakazanego hue "
                                + Palette.COLOR_NAMES[i] + mode,
                        !forbiddenHue(Palette.surfaceVariant(i, dark)));
            }
        }
        for (int i = 0; i < Palette.THEME_NAMES.length; i++) {
            for (boolean dark : new boolean[]{false, true}) {
                String mode = dark ? " ciemny" : " jasny";
                check("kontener motywu bez zakazanego hue "
                                + Palette.THEME_NAMES[i] + mode,
                        !forbiddenHue(Palette.themePrimaryContainer(i, dark)));
                check("powierzchnia motywu bez zakazanego hue "
                                + Palette.THEME_NAMES[i] + mode,
                        !forbiddenHue(Palette.themeSurface(i, dark)));
                check("powierzchnia wariantowa motywu bez zakazanego hue "
                                + Palette.THEME_NAMES[i] + mode,
                        !forbiddenHue(Palette.themeSurfaceVariant(i, dark)));
            }
        }
        check("własny kolor to -1", Palette.CUSTOM_THEME == -1);
        check("safeTheme własny kolor", Palette.safeTheme(-1) == -1);
        check("safeTheme poza zakresem = własny kolor",
                Palette.safeTheme(99) == Palette.CUSTOM_THEME);
        check("isTheme 0", Palette.isTheme(0));
        check("isTheme -1 nie", !Palette.isTheme(-1));
        for (int t = 0; t < Palette.THEME_NAMES.length; t++) {
            String name = Palette.THEME_NAMES[t];
            check("motyw " + name + " oparty na kolorze palety",
                    Palette.THEME_COLOR_INDEX[t] >= 0
                            && Palette.THEME_COLOR_INDEX[t] < 9);
            for (boolean dark : new boolean[]{false, true}) {
                String mode = dark ? " ciemny" : " jasny";
                int bg = Palette.themeBg(t, dark);
                int chatBg = Palette.themeChatBg(t, dark);
                int text = Palette.themeText(t, dark);
                int muted = Palette.themeMuted(t, dark);
                check("motyw " + name + mode + " tekst na tle AA",
                        Palette.contrastRatio(text, bg) >= 4.5);
                check("motyw " + name + mode + " tekst na tle rozmowy AA",
                        Palette.contrastRatio(text, chatBg) >= 4.5);
                check("motyw " + name + mode + " tekst wyciszony na tle AA",
                        Palette.contrastRatio(muted, bg) >= 4.5);
                check("motyw " + name + mode + " tekst na powierzchni AA",
                        Palette.contrastRatio(text,
                                Palette.themeSurface(t, dark)) >= 4.5);
                check("motyw " + name + mode + " tekst wyciszony na powierzchni AA",
                        Palette.contrastRatio(muted,
                                Palette.themeSurface(t, dark)) >= 4.5);
                check("motyw " + name + mode + " tekst na powierzchni wariantowej AA",
                        Palette.contrastRatio(text,
                                Palette.themeSurfaceVariant(t, dark)) >= 4.5);
                check("motyw " + name + mode + " pasek górny AA",
                        Palette.contrastRatio(
                                Palette.themePrimaryContainer(t, dark),
                                Palette.themeAccentText(t, dark)) >= 4.5);
                check("motyw " + name + mode + " akcent-tekst na tle AA",
                        Palette.contrastRatio(
                                Palette.themeAccentText(t, dark), bg) >= 4.5);
                check("motyw " + name + mode + " dymek przychodzący AA",
                        Palette.contrastRatio(text,
                                Palette.themeBubbleIn(t, dark)) >= 4.5);
                check("motyw " + name + mode + " dymek własny AA",
                        Palette.contrastRatio(text,
                                Palette.themeBubbleOut(t, dark)) >= 4.5);
                check("motyw " + name + mode + " biały tekst na nagłówku >= 4,0",
                        Palette.contrastRatio(Palette.themeHeader(t, dark),
                                white) >= 4.0);
                check("motyw " + name + mode + " tekst na akcencie AA",
                        Palette.contrastRatio(Palette.themeAccent(t, dark),
                                Palette.onAccent(Palette.themeAccent(t, dark)))
                                >= 4.5);
            }
        }

        for (int i = 0; i < 9; i++) {
            check("onAccent jasny " + Palette.COLOR_NAMES[i] + " AA",
                    Palette.contrastRatio(Palette.ACCENT_LIGHT[i],
                            Palette.onAccent(Palette.ACCENT_LIGHT[i])) >= 4.5);
            check("onAccent ciemny " + Palette.COLOR_NAMES[i] + " AA",
                    Palette.contrastRatio(Palette.ACCENT_DARK[i],
                            Palette.onAccent(Palette.ACCENT_DARK[i])) >= 4.5);
        }
        check("blend 0 = pierwszy kolor", Palette.blend(0xFF102030, 0xFFFFFFFF, 0) == 0xFF102030);
        check("blend 1 = drugi kolor", Palette.blend(0xFF102030, 0xFFFFFFFF, 1) == 0xFFFFFFFF);
        check("blend poza zakresem przycina",
                Palette.blend(0xFF000000, 0xFFFFFFFF, 5) == 0xFFFFFFFF);
        check("kontener tonalny zły indeks = kolor 0",
                Palette.primaryContainer(99, false) == Palette.primaryContainer(0, false));

        check("safeIndex ujemny", Palette.safeIndex(-1) == 0);
        check("safeIndex za duży", Palette.safeIndex(99) == 0);
        check("safeIndex ok", Palette.safeIndex(5) == 5);

        check("grubość tekst bez korekty", Palette.weightFor(0, false) == 400);
        check("grubość nagłówek bez korekty", Palette.weightFor(0, true) == 600);
        check("grubość pogrubiony tekst +300", Palette.weightFor(300, false) == 700);
        check("grubość nagłówek +300", Palette.weightFor(300, true) == 900);
        check("grubość korekta ujemna", Palette.weightFor(-300, false) == 100);
        check("grubość korekta ponad zakres", Palette.weightFor(9999, true) == 900);
        check("grubość korekta poniżej zakresu", Palette.weightFor(-9999, false) == 100);

        System.out.println("PaletteTest: " + passed + " OK, " + failed + " FAIL");
        if (failed > 0) System.exit(1);
    }
}
