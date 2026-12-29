package pl.piotr.wiadomosci;

/**
 * Paleta kolorów aplikacji jako czyste dane (ARGB) + logika kontrastu
 * i grubości czcionki. Bez zależności od Androida — testowalne na JVM
 * (tests/PaletteTest.java).
 */
public final class Palette {
    private Palette() {}

    // Wybór koloru: 0-2 dotychczasowe zielenie (zachowane przy aktualizacji),
    // 3-8 pozostałe spokojne, czytelne odcienie. Indeksy są stałe:
    // v0.15.0: indeks 7 to łagodny stalowy błękit (bez domieszki
    // czerwieni w błękicie), indeks 8 to beżowy — zapisane wybory
    // przechodzą na nowe kolory automatycznie, bez migracji.
    // Zakazanych odcieni pilnuje PaletteTest (hue 255-355
    // przy nasyceniu > 0,03 nie występuje w palecie ani motywach).
    public static final String[] COLOR_NAMES = {
            "Spokojna szałwia", "Głębsza leśna", "Jaśniejsza miętowa",
            "Czerwony", "Pomarańczowy", "Żółty", "Niebieski",
            "Stalowy błękit", "Beżowy"};

    public static final int[] HEADER_LIGHT = {
            0xFF2F5D50, 0xFF1B4D34, 0xFF347C68,
            0xFF9C2C2C, 0xFFAA5214, 0xFF855C0A,
            0xFF1E5A96, 0xFF3D5A73, 0xFF6B5138};
    public static final int[] HEADER_DARK = {
            0xFF1E332C, 0xFF143022, 0xFF264A3E,
            0xFF5C1E1E, 0xFF663412, 0xFF5C420E,
            0xFF163A62, 0xFF273E52, 0xFF453322};
    public static final int[] ACCENT_LIGHT = {
            0xFF2E7D5B, 0xFF216E3F, 0xFF318366,
            0xFFB93434, 0xFFBC5B14, 0xFF98680B,
            0xFF246CB2, 0xFF4A6B84, 0xFF8A6A45};
    public static final int[] ACCENT_DARK = {
            0xFF3E9C6B, 0xFF389458, 0xFF60BA98,
            0xFFD86060, 0xFFE88A42, 0xFFD6A836,
            0xFF5C9CDE, 0xFF8FB0C4, 0xFFC9A87C};
    public static final int[] BUBBLE_OUT_LIGHT = {
            0xFFCDE8D2, 0xFFBEE2C4, 0xFFD6F0E0,
            0xFFF3E3CE, 0xFFFCE5CB, 0xFFFAF0C4,
            0xFFD4E6FA, 0xFFDCE8F0, 0xFFF0E2CC};
    public static final int[] BUBBLE_OUT_DARK = {
            0xFF245C46, 0xFF1E5C38, 0xFF2E6E58,
            0xFF6E2C2C, 0xFF76421C, 0xFF6E5618,
            0xFF224A76, 0xFF334E63, 0xFF5C4A32};
    public static final int[] ACCENT_TEXT_LIGHT = {
            0xFF1F6646, 0xFF185C32, 0xFF26745C,
            0xFF9C2424, 0xFFA44C10, 0xFF805808,
            0xFF185490, 0xFF33536B, 0xFF6E5233};
    public static final int[] ACCENT_TEXT_DARK = {
            0xFF8FD3AE, 0xFF82CD96, 0xFFA0E2C4,
            0xFFF0AC8A, 0xFFFAC48C, 0xFFF4D882,
            0xFF9ECAF8, 0xFFB9D2E2, 0xFFE4CBA6};

    // ---- Material Design 3: powierzchnie tonalne z koloru akcentu ----
    // Kontenery tonalne (pasek górny, chipy, karty kategorii, FAB tonalny)
    // wyliczane z akcentu, więc działają dla wszystkich 9 kolorów
    // i obu trybów. Tekst na kontenerze: ACCENT_TEXT_* (kontrast AA —
    // sprawdzane w PaletteTest).

    /** Mieszanie kolorów ARGB: ratio 0 = a, 1 = b. */
    public static int blend(int a, int b, double ratio) {
        double r = Math.max(0.0, Math.min(1.0, ratio));
        int red = (int) Math.round(((a >> 16) & 0xFF) * (1 - r)
                + ((b >> 16) & 0xFF) * r);
        int green = (int) Math.round(((a >> 8) & 0xFF) * (1 - r)
                + ((b >> 8) & 0xFF) * r);
        int blue = (int) Math.round((a & 0xFF) * (1 - r) + (b & 0xFF) * r);
        return 0xFF000000 | (red << 16) | (green << 8) | blue;
    }

    /**
     * Kontener tonalny (primaryContainer w Material 3): jasny odcień
     * akcentu w trybie jasnym, ciemny w trybie ciemnym.
     */
    public static int primaryContainer(int colorIndex, boolean dark) {
        int i = safeIndex(colorIndex);
        return dark
                ? blend(ACCENT_DARK[i], 0xFF101714, 0.68)
                : blend(ACCENT_LIGHT[i], 0xFFFFFFFF, 0.84);
    }

    /** Tekst/ikony na kontenerze tonalnym (onPrimaryContainer). */
    public static int onPrimaryContainer(int colorIndex, boolean dark) {
        int i = safeIndex(colorIndex);
        return dark ? ACCENT_TEXT_DARK[i] : ACCENT_TEXT_LIGHT[i];
    }

    /** Powierzchnia karty (surface) — lekko tonalna względem tła. */
    public static int surface(int colorIndex, boolean dark) {
        int i = safeIndex(colorIndex);
        return dark
                ? blend(ACCENT_DARK[i], 0xFF1A2420, 0.88)
                : blend(ACCENT_LIGHT[i], 0xFFFFFFFF, 0.96);
    }

    /** Powierzchnia wariantowa (surfaceVariant): pola, chipy nieaktywne. */
    public static int surfaceVariant(int colorIndex, boolean dark) {
        int i = safeIndex(colorIndex);
        return dark
                ? blend(ACCENT_DARK[i], 0xFF101714, 0.80)
                : blend(ACCENT_LIGHT[i], 0xFFFFFFFF, 0.90);
    }

    /**
     * Tekst/ikony na tle akcentu (przycisk wysyłki, badge): biel albo
     * bardzo ciemny kolor — ten z lepszym kontrastem. Jasne akcenty
     * trybu ciemnego z białym tekstem nie spełniają AA, z ciemnym tak.
     */
    public static int onAccent(int accent) {
        int darkText = 0xFF101714;
        return contrastRatio(accent, darkText) > contrastRatio(accent, 0xFFFFFFFF)
                ? darkText : 0xFFFFFFFF;
    }

    /** Bezpieczny indeks koloru (poza zakresem = 0). */
    public static int safeIndex(int idx) {
        return (idx < 0 || idx >= COLOR_NAMES.length) ? 0 : idx;
    }

    /** Względna luminancja WCAG koloru ARGB. */
    public static double luminance(int argb) {
        return 0.2126 * linear((argb >> 16) & 0xFF)
                + 0.7152 * linear((argb >> 8) & 0xFF)
                + 0.0722 * linear(argb & 0xFF);
    }

    private static double linear(int channel) {
        double c = channel / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** Współczynnik kontrastu WCAG między dwoma kolorami (1..21). */
    public static double contrastRatio(int a, int b) {
        double la = luminance(a);
        double lb = luminance(b);
        double hi = Math.max(la, lb);
        double lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    // ---- Gotowe motywy (v0.13.0; Bursztyn i grafit v0.14.3) ----
    // Indeksy 0-5 bez zmian, 6 = Bursztyn i grafit. Motywy dodane
    // w v0.14.3 (fluorescencyjne i pozostałe żółto-czarne) usunięto
    // w v0.14.4 na życzenie autora; zapisane wybory migruje
    // migrateLegacyTheme (Prefs, raz) i ThreadAppearanceLogic.
    // Kompletne zestawy kolorów oparte na 9 kolorach palety powyżej:
    // akcent, pasek górny (kontener tonalny), tła ekranu i rozmowy,
    // dymki przychodzące/wychodzące, tekst i tekst wyciszony — osobno
    // dla trybu jasnego i ciemnego. Wybór zapisuje Prefs.THEME_PRESET;
    // wartość CUSTOM_THEME (-1) oznacza dotychczasowy „Własny kolor”
    // (sam wybór koloru z palety, bez zmiany teł). Kontrast AA każdej
    // pary tekst/tło sprawdzają testy w tests/PaletteTest.java.

    /** Brak gotowego motywu: działa sam wybór koloru („Własny kolor”). */
    public static final int CUSTOM_THEME = -1;

    public static final String[] THEME_NAMES = {
            "Spokojna zieleń", "Ocean", "Zachód słońca",
            "Granatowa noc", "Grafit", "Mięta",
            "Bursztyn i grafit"};
    public static final String[] THEME_DESCRIPTIONS = {
            "Szałwia i kremowa zieleń — klasyczny wygląd aplikacji", "Błękit i stalowy błękit na jasnoniebieskim tle", "Pomarańcz i czerwień na ciepłym, piaskowym tle",
            "Beżowy akcent na kremowym tle za dnia i głębokim granacie nocą", "Stonowana szarość z chłodnym, grafitowym akcentem", "Świeża mięta na jasnym, zielonkawym tle",
            "Bursztynowy akcent na grafitowym tle nocą i kremowym za dnia"};
    /** Kolor palety, z którego motyw bierze akcent (Grafit nadpisuje go szarością). */
    public static final int[] THEME_COLOR_INDEX = {
            0, 6, 4,
            8, 7, 2,
            5};

    public static final int[] THEME_ACCENT_LIGHT = {
            ACCENT_LIGHT[0], ACCENT_LIGHT[6], ACCENT_LIGHT[4],
            ACCENT_LIGHT[8], 0xFF455A64, ACCENT_LIGHT[2],
            0xFF995C00};
    public static final int[] THEME_ACCENT_DARK = {
            ACCENT_DARK[0], ACCENT_DARK[6], ACCENT_DARK[4],
            ACCENT_DARK[8], 0xFF5B7684, ACCENT_DARK[2],
            0xFFFFB300};
    public static final int[] THEME_ACCENT_TEXT_LIGHT = {
            ACCENT_TEXT_LIGHT[0], ACCENT_TEXT_LIGHT[6], ACCENT_TEXT_LIGHT[3],
            ACCENT_TEXT_LIGHT[8], 0xFF37474F, ACCENT_TEXT_LIGHT[2],
            0xFF7A4800};
    public static final int[] THEME_ACCENT_TEXT_DARK = {
            ACCENT_TEXT_DARK[0], ACCENT_TEXT_DARK[6], ACCENT_TEXT_DARK[4],
            ACCENT_TEXT_DARK[8], 0xFFB0BEC5, ACCENT_TEXT_DARK[2],
            0xFFFFC94D};
    public static final int[] THEME_HEADER_LIGHT = {
            HEADER_LIGHT[0], HEADER_LIGHT[6], HEADER_LIGHT[4],
            0xFF1E3A56, 0xFF263238, HEADER_LIGHT[2],
            0xFF263238};
    public static final int[] THEME_HEADER_DARK = {
            HEADER_DARK[0], HEADER_DARK[6], HEADER_DARK[4],
            0xFF12263A, 0xFF1C262B, HEADER_DARK[2],
            0xFF10181C};
    public static final int[] THEME_BUBBLE_OUT_LIGHT = {
            BUBBLE_OUT_LIGHT[0], BUBBLE_OUT_LIGHT[7], BUBBLE_OUT_LIGHT[3],
            BUBBLE_OUT_LIGHT[8], 0xFFECEFF1, BUBBLE_OUT_LIGHT[2],
            0xFFFFE8BF};
    public static final int[] THEME_BUBBLE_OUT_DARK = {
            BUBBLE_OUT_DARK[0], BUBBLE_OUT_DARK[6], BUBBLE_OUT_DARK[4],
            BUBBLE_OUT_DARK[8], 0xFF37474F, BUBBLE_OUT_DARK[2],
            0xFF3D2E12};
    public static final int[] THEME_BUBBLE_IN_LIGHT = {
            0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFAF2,
            0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF,
            0xFFFFFFFF};
    public static final int[] THEME_BUBBLE_IN_DARK = {
            0xFF22302A, 0xFF16283C, 0xFF38241A,
            0xFF16283C, 0xFF212B30, 0xFF1A3528,
            0xFF212B30};
    public static final int[] THEME_BG_LIGHT = {
            0xFFF4F7F2, 0xFFEEF4FA, 0xFFFDF3E7,
            0xFFFAF3E6, 0xFFF2F4F5, 0xFFEFF9F2,
            0xFFFFF9EE};
    public static final int[] THEME_BG_DARK = {
            0xFF101714, 0xFF0B1622, 0xFF211511,
            0xFF0B1622, 0xFF12181B, 0xFF0D1F18,
            0xFF12181B};
    public static final int[] THEME_CHAT_BG_LIGHT = {
            0xFFE9EFE6, 0xFFE1EDF7, 0xFFFBE8D3,
            0xFFF1E4CC, 0xFFE6EAEC, 0xFFDFF2E6,
            0xFFFFF0D6};
    public static final int[] THEME_CHAT_BG_DARK = {
            0xFF131B17, 0xFF0E1D2E, 0xFF2A1B13,
            0xFF0E1D2E, 0xFF171F23, 0xFF122A20,
            0xFF171F23};
    public static final int[] THEME_TEXT_LIGHT = {
            0xFF1B2A24, 0xFF142A3D, 0xFF3A2415,
            0xFF1C2E42, 0xFF1E2A2E, 0xFF17352A,
            0xFF2E2110};
    public static final int[] THEME_TEXT_DARK = {
            0xFFE6EFE9, 0xFFE3EEF8, 0xFFF7E8D8,
            0xFFF3E9D6, 0xFFE6ECEE, 0xFFE2F5EA,
            0xFFF7EBD6};
    public static final int[] THEME_MUTED_LIGHT = {
            0xFF476355, 0xFF3D5A73, 0xFF6E4A2E,
            0xFF52657A, 0xFF43565E, 0xFF35604E,
            0xFF66522E};
    public static final int[] THEME_MUTED_DARK = {
            0xFFB7C9BE, 0xFFAEC6DA, 0xFFD9BFA6,
            0xFFC9B795, 0xFFB4C2C8, 0xFFA9D8BE,
            0xFFD9C4A0};
    public static final int[] THEME_DIVIDER_LIGHT = {
            0xFFDEE7DC, 0xFFC9DCEC, 0xFFF0D5B8,
            0xFFE3D3B4, 0xFFD3DBDE, 0xFFC4E6D2,
            0xFFEAD9B8};
    public static final int[] THEME_DIVIDER_DARK = {
            0xFF26362F, 0xFF21384D, 0xFF4A3222,
            0xFF2A3D52, 0xFF2C383E, 0xFF234536,
            0xFF38302A};
    public static final int[] THEME_OUTLINE_LIGHT = {
            0xFFC4D4C9, 0xFFAEC9DE, 0xFFE3BE96,
            0xFFC8AE82, 0xFFB7C3C8, 0xFF9FD3B8,
            0xFFD1B47C};
    public static final int[] THEME_OUTLINE_DARK = {
            0xFF3E5047, 0xFF3A5872, 0xFF6B4A33,
            0xFF4A5F78, 0xFF46565E, 0xFF386650,
            0xFF5E5240};

    /** Czy indeks wskazuje gotowy motyw (a nie „Własny kolor”). */
    public static boolean isTheme(int theme) {
        return theme >= 0 && theme < THEME_NAMES.length;
    }

    /** Bezpieczny indeks motywu (poza zakresem = CUSTOM_THEME). */
    public static int safeTheme(int theme) {
        return isTheme(theme) ? theme : CUSTOM_THEME;
    }

    /**
     * Migracja zapisanego motywu sprzed v0.14.4 (14 motywów) na listę
     * 7 motywów: 0-5 bez zmian, usunięte 6-12 (fluorescencyjne oraz
     * Żółć na czerni i Czerń na żółci) przechodzą na Spokojną zieleń
     * (0), Bursztyn i grafit 13 przechodzi na nowy indeks 6, a
     * CUSTOM_THEME i wartości spoza zakresu zostają Własnym kolorem.
     * Wywoływana raz przy aktualizacji (Prefs), bo nowy indeks 6
     * oznacza już inny motyw niż stary.
     */
    public static int migrateLegacyTheme(int legacy) {
        if (legacy >= 0 && legacy <= 5) return legacy;
        if (legacy >= 6 && legacy <= 12) return 0;
        if (legacy == 13) return 6;
        return CUSTOM_THEME;
    }

    private static int themeValue(int[] light, int[] dark, int theme, boolean darkMode) {
        int t = isTheme(theme) ? theme : 0;
        return darkMode ? dark[t] : light[t];
    }

    public static int themeAccent(int theme, boolean dark) {
        return themeValue(THEME_ACCENT_LIGHT, THEME_ACCENT_DARK, theme, dark);
    }

    public static int themeAccentText(int theme, boolean dark) {
        return themeValue(THEME_ACCENT_TEXT_LIGHT, THEME_ACCENT_TEXT_DARK, theme, dark);
    }

    public static int themeHeader(int theme, boolean dark) {
        return themeValue(THEME_HEADER_LIGHT, THEME_HEADER_DARK, theme, dark);
    }

    public static int themeBubbleOut(int theme, boolean dark) {
        return themeValue(THEME_BUBBLE_OUT_LIGHT, THEME_BUBBLE_OUT_DARK, theme, dark);
    }

    public static int themeBubbleIn(int theme, boolean dark) {
        return themeValue(THEME_BUBBLE_IN_LIGHT, THEME_BUBBLE_IN_DARK, theme, dark);
    }

    public static int themeBg(int theme, boolean dark) {
        return themeValue(THEME_BG_LIGHT, THEME_BG_DARK, theme, dark);
    }

    public static int themeChatBg(int theme, boolean dark) {
        return themeValue(THEME_CHAT_BG_LIGHT, THEME_CHAT_BG_DARK, theme, dark);
    }

    public static int themeText(int theme, boolean dark) {
        return themeValue(THEME_TEXT_LIGHT, THEME_TEXT_DARK, theme, dark);
    }

    public static int themeMuted(int theme, boolean dark) {
        return themeValue(THEME_MUTED_LIGHT, THEME_MUTED_DARK, theme, dark);
    }

    public static int themeDivider(int theme, boolean dark) {
        return themeValue(THEME_DIVIDER_LIGHT, THEME_DIVIDER_DARK, theme, dark);
    }

    public static int themeOutline(int theme, boolean dark) {
        return themeValue(THEME_OUTLINE_LIGHT, THEME_OUTLINE_DARK, theme, dark);
    }

    /** Pasek górny / kontener tonalny motywu (primaryContainer). */
    public static int themePrimaryContainer(int theme, boolean dark) {
        return dark
                ? blend(themeAccent(theme, true), themeBg(theme, true), 0.68)
                : blend(themeAccent(theme, false), 0xFFFFFFFF, 0.84);
    }

    /** Powierzchnia karty motywu: tło motywu lekko zabarwione akcentem. */
    public static int themeSurface(int theme, boolean dark) {
        return dark
                ? blend(themeAccent(theme, true), themeBubbleIn(theme, true), 0.88)
                : blend(themeAccent(theme, false), themeBg(theme, false), 0.94);
    }

    /** Powierzchnia wariantowa motywu: pola, chipy nieaktywne. */
    public static int themeSurfaceVariant(int theme, boolean dark) {
        return dark
                ? blend(themeAccent(theme, true), themeBg(theme, true), 0.80)
                : blend(themeAccent(theme, false), themeBg(theme, false), 0.88);
    }

    /**
     * Grubość czcionki: tekst 400 + korekta systemowa, nagłówki o 200
     * grubsze; wynik zawsze w zakresie 100-900.
     */
    public static int weightFor(int systemAdjustment, boolean bold) {
        int adj = Math.max(-300, Math.min(500, systemAdjustment));
        int weight = 400 + adj + (bold ? 200 : 0);
        return Math.max(100, Math.min(900, weight));
    }
}
