package pl.piotr.wiadomosci;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Czysta logika wyglądu pojedynczej rozmowy: własny kolor (paleta
 * albo gotowy motyw) i własne tło (wzór albo osobne zdjęcie tej
 * rozmowy) zapisane per numer rozmówcy.
 * Bez zależności od Androida — testowalna na JVM
 * (tests/ThreadAppearanceLogicTest.java). Zapis: ThreadAppearance,
 * pliki zdjęć: ChatBackground.
 *
 * Kodowanie koloru: -1 = domyślny (globalny), 0..8 = kolor palety
 * (Palette.COLOR_NAMES), 100+indeks = gotowy motyw (Palette.THEME_NAMES).
 * Kodowanie tła: -1 = domyślne (globalne ustawienie), 0 = brak wzoru,
 * 1 = kwadraciki, 2 = zygzaki, 3 = siatka, 4 = ukośne linie,
 * 5 = gradient błękitny, 6 = gradient zielony, 7 = gradient
 * beżowy (gradienty v0.31.0, rysowane w ChatBackground).
 * Osobne zdjęcie rozmowy to osobna flaga (Appearance.ownPhoto):
 * gdy jest włączona i plik zdjęcia istnieje, wygrywa z tłem
 * globalnym; gdy pliku brakuje, obowiązuje fallback globalny
 * (zdjęcie globalne albo wzór) — patrz resolve().
 */
public final class ThreadAppearanceLogic {
    private ThreadAppearanceLogic() {}

    public static final int COLOR_DEFAULT = -1;
    public static final int THEME_OFFSET = 100;

    public static final int BG_DEFAULT = -1;
    public static final int BG_NONE = 0;
    public static final int BG_DOTS = 1;
    public static final int BG_WAVES = 2;
    public static final int BG_GRID = 3;
    public static final int BG_DIAGONAL = 4;
    public static final int BG_GRADIENT_BLUE = 5;
    public static final int BG_GRADIENT_GREEN = 6;
    public static final int BG_GRADIENT_BEIGE = 7;

    /** Czy kod tła to gotowy gradient (v0.31.0). */
    public static boolean isGradient(int background) {
        return background >= BG_GRADIENT_BLUE
                && background <= BG_GRADIENT_BEIGE;
    }

    /** Nazwy wzorów tła rozmowy (indeks = kod tła bez BG_DEFAULT). */
    public static final String[] BG_NAMES = {
            "Brak (gładkie tło)", "Kwadraciki", "Zygzaki", "Siatka", "Ukośne linie",
            "Gradient błękitny", "Gradient zielony", "Gradient beżowy",
    };

    /** Wygląd jednej rozmowy. */
    public static final class Appearance {
        public int color = COLOR_DEFAULT;
        public int background = BG_DEFAULT;
        /**
         * Własne zdjęcie tła tylko tej rozmowy (plik w pamięci
         * aplikacji, ChatBackground). Włączenie zdjęcia zeruje wzór
         * do BG_DEFAULT, a wybór wzoru wyłącza zdjęcie (plik zostaje
         * do ponownego włączenia) — robi to ThreadAppearance.
         */
        public boolean ownPhoto = false;

        public Appearance() {}

        public Appearance(int color, int background) {
            this(color, background, false);
        }

        public Appearance(int color, int background, boolean ownPhoto) {
            this.color = safeColor(color);
            this.background = safeBackground(background);
            this.ownPhoto = ownPhoto;
        }

        public boolean isDefault() {
            return color == COLOR_DEFAULT && background == BG_DEFAULT
                    && !ownPhoto;
        }
    }

    // Źródło skutecznego tła rozmowy (wynik resolve()).
    public static final int SOURCE_PATTERN = 0;       // wzór (może być BG_NONE)
    public static final int SOURCE_GLOBAL_PHOTO = 1;  // zdjęcie globalne
    public static final int SOURCE_THREAD_PHOTO = 2;  // zdjęcie tej rozmowy

    /** Skuteczne tło rozmowy: źródło + kod wzoru (gdy SOURCE_PATTERN). */
    public static final class Resolution {
        public final int source;
        public final int pattern;

        Resolution(int source, int pattern) {
            this.source = source;
            this.pattern = pattern;
        }
    }

    /**
     * Rozstrzyga skuteczne tło rozmowy. Kolejność:
     * 1. własne zdjęcie rozmowy — tylko gdy flaga włączona i plik
     *    istnieje (brak pliku = cichy fallback, bez crasha);
     * 2. jawny wzór rozmowy (także BG_NONE = gładkie, bez zdjęcia);
     * 3. zdjęcie globalne, gdy ustawione;
     * 4. wzór globalny (albo BG_NONE).
     */
    public static Resolution resolve(Appearance appearance,
                                     int globalBackground,
                                     boolean globalPhotoExists,
                                     boolean threadPhotoExists) {
        Appearance a = appearance == null ? new Appearance() : appearance;
        if (a.ownPhoto && threadPhotoExists) {
            return new Resolution(SOURCE_THREAD_PHOTO, BG_NONE);
        }
        int threadBg = safeBackground(a.background);
        if (threadBg != BG_DEFAULT) {
            return new Resolution(SOURCE_PATTERN, threadBg);
        }
        if (globalPhotoExists) {
            return new Resolution(SOURCE_GLOBAL_PHOTO, BG_NONE);
        }
        return new Resolution(SOURCE_PATTERN,
                effectiveBackground(BG_DEFAULT, globalBackground));
    }

    /** Bezpieczny kod koloru (nieznany = domyślny). */
    public static int safeColor(int color) {
        if (color >= 0 && color < Palette.COLOR_NAMES.length) return color;
        if (color >= THEME_OFFSET
                && color < THEME_OFFSET + Palette.THEME_NAMES.length) return color;
        return COLOR_DEFAULT;
    }

    /**
     * Migracja kodu koloru sprzed v0.14.4 (14 motywów): kody
     * usuniętych motywów 106-112 (fluorescencyjne, Żółć na czerni,
     * Czerń na żółci) przechodzą na domyślny kolor rozmowy, a
     * Bursztyn i grafit 113 na nowy kod 106. Pozostałe kody bez
     * zmian (przez safeColor). Wywoływana raz przy aktualizacji
     * (ThreadAppearance), bo nowy kod 106 oznacza inny motyw.
     */
    public static int migrateLegacyColor(int color) {
        if (color >= THEME_OFFSET + 6 && color <= THEME_OFFSET + 12) {
            return COLOR_DEFAULT;
        }
        if (color == THEME_OFFSET + 13) return THEME_OFFSET + 6;
        return safeColor(color);
    }

    /** Bezpieczny kod tła (nieznany = domyślne globalne). */
    public static int safeBackground(int background) {
        return (background >= BG_NONE && background < BG_NAMES.length)
                ? background : BG_DEFAULT;
    }

    public static boolean isThemeColor(int color) {
        return color >= THEME_OFFSET
                && color < THEME_OFFSET + Palette.THEME_NAMES.length;
    }

    /** Nazwa koloru rozmowy po polsku (do menu i TalkBacka). */
    public static String colorName(int color) {
        int c = safeColor(color);
        if (c == COLOR_DEFAULT) return "Domyślny";
        if (isThemeColor(c)) return "Motyw: " + Palette.THEME_NAMES[c - THEME_OFFSET];
        return Palette.COLOR_NAMES[c];
    }

    /** Nazwa tła rozmowy po polsku. */
    public static String backgroundName(int background) {
        int b = safeBackground(background);
        return b == BG_DEFAULT ? "Domyślne (globalne)" : BG_NAMES[b];
    }

    /**
     * Skuteczny wzór tła: ustawienie rozmowy wygrywa z globalnym,
     * chyba że rozmowa ma „domyślne”. Zwraca kod 0..7.
     */
    public static int effectiveBackground(int threadBackground, int globalBackground) {
        int t = safeBackground(threadBackground);
        if (t != BG_DEFAULT) return t;
        int g = safeBackground(globalBackground);
        return g == BG_DEFAULT ? BG_NONE : g;
    }

    /** Opis tła rozmowy do menu/podsumowań (uwzględnia własne zdjęcie). */
    public static String backgroundLabel(Appearance appearance,
                                         boolean threadPhotoExists) {
        Appearance a = appearance == null ? new Appearance() : appearance;
        if (a.ownPhoto && threadPhotoExists) {
            return "Własne zdjęcie tej rozmowy";
        }
        if (a.ownPhoto) {
            return "Własne zdjęcie tej rozmowy (brak pliku — tło globalne)";
        }
        return backgroundName(a.background);
    }

    /**
     * Nazwa pliku zdjęcia tła rozmowy dla klucza rozmowy
     * (ThreadStateLogic.keyFor). Skrót SHA-256 zamiast numeru:
     * nazwa nie zdradza numeru rozmówcy i jest bezpieczna dla
     * każdego klucza (także nazw alfanumerycznych i rozmów
     * grupowych), bez znaków niedozwolonych w ścieżce.
     * Pusty klucz = pusty napis (brak pliku).
     */
    public static String photoFileName(String threadKey) {
        if (threadKey == null || threadKey.trim().isEmpty()) return "";
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(threadKey.trim().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("tlo_");
            for (int i = 0; i < 16 && i < digest.length; i++) {
                sb.append(Character.forDigit((digest[i] >> 4) & 0xF, 16));
                sb.append(Character.forDigit(digest[i] & 0xF, 16));
            }
            return sb.append(".jpg").toString();
        } catch (Exception e) {
            // SHA-256 jest wymagany na każdej JVM/Androidzie; gdyby
            // jednak był niedostępny, stabilny hashCode zamiast crasha.
            return "tlo_" + Integer.toHexString(threadKey.trim().hashCode())
                    + ".jpg";
        }
    }

    // Serializacja mapy kluczRozmowy -> "kolor,tło[,1]" (linia na
    // rozmowę; trzecie pole 1 = własne zdjęcie rozmowy, dopisywane
    // tylko gdy włączone, więc zapis bez zdjęcia jest identyczny
    // jak przed v0.15.0, a starsza wersja aplikacji ignoruje
    // trzecie pole). Rozmowy w pełni domyślne nie są zapisywane.

    public static String encode(Map<String, Appearance> map) {
        StringBuilder sb = new StringBuilder();
        if (map != null) {
            for (Map.Entry<String, Appearance> e
                    : new TreeMap<>(map).entrySet()) {
                String key = e.getKey();
                Appearance a = e.getValue();
                if (key == null || key.isEmpty() || a == null || a.isDefault()) {
                    continue;
                }
                if (sb.length() > 0) sb.append('\n');
                sb.append(key).append('\t')
                        .append(safeColor(a.color)).append(',')
                        .append(safeBackground(a.background));
                if (a.ownPhoto) sb.append(",1");
            }
        }
        return sb.toString();
    }

    /** Wczytuje mapę; uszkodzone linie są pomijane. */
    public static Map<String, Appearance> decode(String raw) {
        return decode(raw, false);
    }

    /**
     * Wczytuje mapę zapisaną przed v0.14.4, migrując kody kolorów
     * usuniętych motywów (migrateLegacyColor).
     */
    public static Map<String, Appearance> decodeLegacy(String raw) {
        return decode(raw, true);
    }

    private static Map<String, Appearance> decode(String raw, boolean legacy) {
        Map<String, Appearance> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n", -1)) {
            int tab = line.lastIndexOf('\t');
            if (tab <= 0) continue;
            String key = line.substring(0, tab).trim();
            String[] parts = line.substring(tab + 1).split(",", -1);
            if (key.isEmpty() || parts.length < 2) continue;
            try {
                int color = Integer.parseInt(parts[0].trim());
                if (legacy) color = migrateLegacyColor(color);
                // Trzecie pole (własne zdjęcie) jest opcjonalne:
                // zapis sprzed v0.15.0 go nie ma, a uszkodzone
                // trzecie pole nie kasuje koloru i wzoru rozmowy.
                boolean ownPhoto = parts.length >= 3
                        && "1".equals(parts[2].trim());
                Appearance a = new Appearance(color,
                        Integer.parseInt(parts[1].trim()), ownPhoto);
                if (!a.isDefault()) out.put(key, a);
            } catch (NumberFormatException ignored) {}
        }
        return out;
    }
}
