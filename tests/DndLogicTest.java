package pl.piotr.wiadomosci;

/** Testy JVM harmonogramu trybu „nie przeszkadzać”. */
public class DndLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    private static int hm(int h, int m) { return h * 60 + m; }

    public static void main(String[] args) {
        // Przez północ 22:00–07:00
        check("23:00 aktywny", DndLogic.isActive(true, hm(22,0), hm(7,0), hm(23,0)));
        check("00:00 aktywny", DndLogic.isActive(true, hm(22,0), hm(7,0), 0));
        check("06:59 aktywny", DndLogic.isActive(true, hm(22,0), hm(7,0), hm(6,59)));
        check("07:00 koniec (otwarty)", !DndLogic.isActive(true, hm(22,0), hm(7,0), hm(7,0)));
        check("21:59 jeszcze nie", !DndLogic.isActive(true, hm(22,0), hm(7,0), hm(21,59)));
        check("22:00 początek (domknięty)", DndLogic.isActive(true, hm(22,0), hm(7,0), hm(22,0)));
        check("12:00 nieaktywny", !DndLogic.isActive(true, hm(22,0), hm(7,0), hm(12,0)));
        // W ciągu dnia 13:00–15:00
        check("13:00 aktywny", DndLogic.isActive(true, hm(13,0), hm(15,0), hm(13,0)));
        check("14:59 aktywny", DndLogic.isActive(true, hm(13,0), hm(15,0), hm(14,59)));
        check("15:00 koniec", !DndLogic.isActive(true, hm(13,0), hm(15,0), hm(15,0)));
        check("12:59 nie", !DndLogic.isActive(true, hm(13,0), hm(15,0), hm(12,59)));
        check("23:00 poza dziennym", !DndLogic.isActive(true, hm(13,0), hm(15,0), hm(23,0)));
        // Wyłączony i równe godziny
        check("wyłączony nigdy", !DndLogic.isActive(false, hm(22,0), hm(7,0), hm(23,0)));
        check("równe godziny = nieaktywny",
                !DndLogic.isActive(true, hm(22,0), hm(22,0), hm(22,0))
                && !DndLogic.isActive(true, hm(0,0), hm(0,0), hm(3,0)));
        // Normalizacja
        check("normalize ujemne", DndLogic.normalize(-30) == hm(23,30));
        check("normalize ponad dobę", DndLogic.normalize(24*60 + 90) == 90);
        check("format", "07:05".equals(DndLogic.format(hm(7,5)))
                && "22:00".equals(DndLogic.format(hm(22,0))));
        // Wyjątek przypiętych
        check("przypięta z wyjątkiem dzwoni",
                !DndLogic.shouldSilence(true, hm(22,0), hm(7,0), hm(23,0), true, true));
        check("przypięta bez wyjątku wyciszona",
                DndLogic.shouldSilence(true, hm(22,0), hm(7,0), hm(23,0), true, false));
        check("zwykła wyciszona mimo wyjątku",
                DndLogic.shouldSilence(true, hm(22,0), hm(7,0), hm(23,0), false, true));
        check("poza godzinami nie wycisza",
                !DndLogic.shouldSilence(true, hm(22,0), hm(7,0), hm(12,0), false, false));
        check("opis przez północ",
                DndLogic.describe(true, hm(22,0), hm(7,0)).contains("przez północ"));
        check("opis wyłączony", "Wyłączony".equals(DndLogic.describe(false, 0, 0)));
        System.out.println("DndLogicTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
