package pl.piotr.wiadomosci;

import java.util.HashMap;
import java.util.Map;

/** Testy JVM wyglądu pojedynczej rozmowy (kolor i tło). */
public class ThreadAppearanceLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        check("kolor palety", ThreadAppearanceLogic.safeColor(6) == 6);
        check("kolor motywu", ThreadAppearanceLogic.safeColor(101) == 101
                && ThreadAppearanceLogic.isThemeColor(101));
        check("kolor Bursztynu (106 = Bursztyn i grafit)",
                ThreadAppearanceLogic.safeColor(106) == 106
                        && ThreadAppearanceLogic.colorName(106)
                                .equals("Motyw: Bursztyn i grafit"));
        check("nowe motywy v0.32.0 jako kolory rozmowy",
                ThreadAppearanceLogic.safeColor(107) == 107
                        && ThreadAppearanceLogic.safeColor(111) == 111);
        check("kolor poza motywami = domyślny",
                ThreadAppearanceLogic.safeColor(112) == -1
                        && ThreadAppearanceLogic.safeColor(113) == -1);
        // Migracja kolorów sprzed v0.14.4 (14 motywów).
        for (int code = 106; code <= 112; code++) {
            check("migracja usuniętego motywu rozmowy " + code + " na domyślny",
                    ThreadAppearanceLogic.migrateLegacyColor(code) == -1);
        }
        check("migracja Bursztynu rozmowy 113 na 106",
                ThreadAppearanceLogic.migrateLegacyColor(113) == 106);
        check("migracja koloru rozmowy bez zmian",
                ThreadAppearanceLogic.migrateLegacyColor(105) == 105
                        && ThreadAppearanceLogic.migrateLegacyColor(6) == 6
                        && ThreadAppearanceLogic.migrateLegacyColor(-1) == -1
                        && ThreadAppearanceLogic.migrateLegacyColor(999) == -1);
        Map<String, ThreadAppearanceLogic.Appearance> legacy =
                ThreadAppearanceLogic.decodeLegacy(
                        "111\t113,2\n222\t108,-1\n333\t6,1");
        check("decodeLegacy migruje kolory rozmów",
                legacy.size() == 2
                        && legacy.get("111").color == 106
                        && legacy.get("111").background == 2
                        && !legacy.containsKey("222")
                        && legacy.get("333").color == 6);
        check("kolor nieznany = domyślny",
                ThreadAppearanceLogic.safeColor(99) == -1
                && ThreadAppearanceLogic.safeColor(999) == -1);
        check("nazwa koloru", "Domyślny".equals(
                ThreadAppearanceLogic.colorName(-1))
                && ThreadAppearanceLogic.colorName(100).startsWith("Motyw: "));
        check("tło nieznane = domyślne",
                ThreadAppearanceLogic.safeBackground(42) == -1);
        check("min. 4 wzory + brak",
                ThreadAppearanceLogic.BG_NAMES.length >= 5);
        check("skuteczne tło: rozmowa wygrywa",
                ThreadAppearanceLogic.effectiveBackground(
                        ThreadAppearanceLogic.BG_WAVES,
                        ThreadAppearanceLogic.BG_DOTS)
                        == ThreadAppearanceLogic.BG_WAVES);
        check("skuteczne tło: globalne",
                ThreadAppearanceLogic.effectiveBackground(-1,
                        ThreadAppearanceLogic.BG_GRID)
                        == ThreadAppearanceLogic.BG_GRID);
        check("skuteczne tło: brak",
                ThreadAppearanceLogic.effectiveBackground(-1, -1)
                        == ThreadAppearanceLogic.BG_NONE);
        check("rozmowa może wyłączyć globalny wzór",
                ThreadAppearanceLogic.effectiveBackground(
                        ThreadAppearanceLogic.BG_NONE,
                        ThreadAppearanceLogic.BG_DOTS)
                        == ThreadAppearanceLogic.BG_NONE);
        Map<String, ThreadAppearanceLogic.Appearance> map = new HashMap<>();
        map.put("600100200", new ThreadAppearanceLogic.Appearance(6, 2));
        map.put("700200300", new ThreadAppearanceLogic.Appearance(-1, -1));
        map.put("800300400", new ThreadAppearanceLogic.Appearance(103, -1));
        Map<String, ThreadAppearanceLogic.Appearance> back =
                ThreadAppearanceLogic.decode(ThreadAppearanceLogic.encode(map));
        check("roundtrip pomija domyślne", back.size() == 2);
        check("roundtrip wartości", back.get("600100200").color == 6
                && back.get("600100200").background == 2
                && back.get("800300400").color == 103);
        check("uszkodzony zapis", ThreadAppearanceLogic.decode(
                "śmieci\n600\t6,2").size() == 1);
        check("pusty zapis", ThreadAppearanceLogic.decode("").isEmpty()
                && ThreadAppearanceLogic.decode(null).isEmpty());
        // Własne zdjęcie rozmowy (v0.15.0): zapis, migracja, fallback.
        Map<String, ThreadAppearanceLogic.Appearance> photo =
                new HashMap<>();
        photo.put("600100200", new ThreadAppearanceLogic.Appearance(
                -1, -1, true));
        photo.put("700200300", new ThreadAppearanceLogic.Appearance(
                6, -1, true));
        String encodedPhoto = ThreadAppearanceLogic.encode(photo);
        check("samo zdjęcie rozmowy jest zapisywane (nie domyślne)",
                encodedPhoto.contains("600100200\t-1,-1,1"));
        Map<String, ThreadAppearanceLogic.Appearance> photoBack =
                ThreadAppearanceLogic.decode(encodedPhoto);
        check("roundtrip własnego zdjęcia",
                photoBack.size() == 2
                        && photoBack.get("600100200").ownPhoto
                        && photoBack.get("700200300").ownPhoto
                        && photoBack.get("700200300").color == 6);
        check("zapis bez zdjęcia identyczny jak przed v0.15.0",
                ThreadAppearanceLogic.encode(map)
                        .equals("600100200\t6,2\n800300400\t103,-1"));
        Map<String, ThreadAppearanceLogic.Appearance> oldFormat =
                ThreadAppearanceLogic.decode("600100200\t6,2\n700200300\t-1,3");
        check("stary format bez trzeciego pola = bez własnego zdjęcia",
                oldFormat.size() == 2
                        && !oldFormat.get("600100200").ownPhoto
                        && oldFormat.get("700200300").background == 3);
        Map<String, ThreadAppearanceLogic.Appearance> badThird =
                ThreadAppearanceLogic.decode("600100200\t6,2,xyz");
        check("uszkodzone trzecie pole nie kasuje koloru i wzoru",
                badThird.size() == 1
                        && badThird.get("600100200").color == 6
                        && !badThird.get("600100200").ownPhoto);
        check("decodeLegacy też rozumie trzecie pole",
                ThreadAppearanceLogic.decodeLegacy("111\t113,-1,1")
                        .get("111").ownPhoto);
        // Rozstrzyganie tła: zdjęcie rozmowy > wzór rozmowy >
        // zdjęcie globalne > wzór globalny.
        ThreadAppearanceLogic.Appearance own =
                new ThreadAppearanceLogic.Appearance(-1, -1, true);
        check("resolve: własne zdjęcie wygrywa z globalnym",
                ThreadAppearanceLogic.resolve(own,
                        ThreadAppearanceLogic.BG_DOTS, true, true).source
                        == ThreadAppearanceLogic.SOURCE_THREAD_PHOTO);
        check("resolve: brak pliku zdjęcia = fallback na zdjęcie globalne",
                ThreadAppearanceLogic.resolve(own,
                        ThreadAppearanceLogic.BG_DOTS, true, false).source
                        == ThreadAppearanceLogic.SOURCE_GLOBAL_PHOTO);
        check("resolve: brak pliku i brak globalnego = wzór globalny",
                ThreadAppearanceLogic.resolve(own,
                        ThreadAppearanceLogic.BG_GRID, false, false).source
                        == ThreadAppearanceLogic.SOURCE_PATTERN
                        && ThreadAppearanceLogic.resolve(own,
                                ThreadAppearanceLogic.BG_GRID, false,
                                false).pattern
                                == ThreadAppearanceLogic.BG_GRID);
        check("resolve: wzór rozmowy wygrywa ze zdjęciem globalnym",
                ThreadAppearanceLogic.resolve(
                        new ThreadAppearanceLogic.Appearance(-1,
                                ThreadAppearanceLogic.BG_NONE),
                        ThreadAppearanceLogic.BG_DOTS, true, false).pattern
                        == ThreadAppearanceLogic.BG_NONE);
        check("resolve: domyślna rozmowa + zdjęcie globalne",
                ThreadAppearanceLogic.resolve(null,
                        ThreadAppearanceLogic.BG_DOTS, true, false).source
                        == ThreadAppearanceLogic.SOURCE_GLOBAL_PHOTO);
        check("resolve: wszystko domyślne = gładkie tło",
                ThreadAppearanceLogic.resolve(null, -1, false, false)
                        .pattern == ThreadAppearanceLogic.BG_NONE);
        // Nazwa pliku zdjęcia: stabilna, bez numeru, bezpieczna.
        String fileName = ThreadAppearanceLogic.photoFileName("600100200");
        check("nazwa pliku zdjęcia stabilna i bez numeru",
                fileName.equals(
                        ThreadAppearanceLogic.photoFileName("600100200"))
                        && !fileName.contains("600100200")
                        && fileName.startsWith("tlo_")
                        && fileName.endsWith(".jpg"));
        check("nazwa pliku inna dla innej rozmowy",
                !fileName.equals(
                        ThreadAppearanceLogic.photoFileName("700200300")));
        check("nazwa pliku dla klucza grupowego/alfanumerycznego",
                ThreadAppearanceLogic.photoFileName("600+ABC/../x")
                        .matches("tlo_[0-9a-f]+\\.jpg"));
        check("pusty klucz = brak nazwy pliku",
                ThreadAppearanceLogic.photoFileName("").isEmpty()
                        && ThreadAppearanceLogic.photoFileName(null)
                                .isEmpty());
        check("etykieta tła ze zdjęciem i bez pliku",
                ThreadAppearanceLogic.backgroundLabel(own, true)
                        .contains("Własne zdjęcie")
                        && ThreadAppearanceLogic.backgroundLabel(own, false)
                                .contains("brak pliku")
                        && ThreadAppearanceLogic.backgroundLabel(null, false)
                                .contains("Domyślne"));
        System.out.println("ThreadAppearanceLogicTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
