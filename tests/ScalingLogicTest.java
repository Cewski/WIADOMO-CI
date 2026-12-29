package pl.piotr.wiadomosci;

/** Testy JVM skalowania interfejsu do ustawień systemowych. */
public class ScalingLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        // fontScale: bezpieczne wartości
        check("fontScale 1 bez zmian", ScalingLogic.safeFontScale(1f) == 1f);
        check("fontScale 0,85", ScalingLogic.safeFontScale(0.85f) == 0.85f);
        check("fontScale 1,3", ScalingLogic.safeFontScale(1.3f) == 1.3f);
        check("fontScale 0 = 1", ScalingLogic.safeFontScale(0f) == 1f);
        check("fontScale NaN = 1", ScalingLogic.safeFontScale(Float.NaN) == 1f);
        check("fontScale ogromny ograniczony",
                ScalingLogic.safeFontScale(10f) == 3f);

        // Elementy z tekstem rosną z czcionką, nie kurczą się
        check("awatar przy fontScale 1 bez zmian",
                ScalingLogic.textElementDp(48, 1f) == 48);
        check("awatar przy fontScale 0,85 bez kurczenia",
                ScalingLogic.textElementDp(48, 0.85f) == 48);
        check("awatar przy fontScale 1,3 rośnie",
                ScalingLogic.textElementDp(48, 1.3f) == 62);
        check("awatar przy fontScale 2 ograniczony do +60%",
                ScalingLogic.textElementDp(48, 2f) == 77);
        check("badge przy fontScale 1,3 rośnie",
                ScalingLogic.textElementDp(20, 1.3f) == 26);

        // Cele dotykowe min. 48 dp
        check("cel dotykowy min. 48", ScalingLogic.touchTargetDp(40, 1f) == 48);
        check("cel dotykowy 48 przy fontScale 1",
                ScalingLogic.touchTargetDp(48, 1f) == 48);
        check("cel dotykowy rośnie przy fontScale 1,3",
                ScalingLogic.touchTargetDp(48, 1.3f) == 62);
        check("cel dotykowy przy małej czcionce nadal 48",
                ScalingLogic.touchTargetDp(48, 0.85f) == 48);

        // Margines treści wg szerokości ekranu
        check("mały ekran mniejszy margines",
                ScalingLogic.contentSidePaddingDp(320, 10) == 8);
        check("telefon margines bazowy",
                ScalingLogic.contentSidePaddingDp(411, 10) == 10);
        check("granica 840 margines bazowy",
                ScalingLogic.contentSidePaddingDp(840, 10) == 10);
        check("duży ekran treść wyśrodkowana do 840",
                ScalingLogic.contentSidePaddingDp(1280, 10) == 230);
        check("nieznana szerokość = bazowy",
                ScalingLogic.contentSidePaddingDp(0, 10) == 10);

        // Szerokość dymka
        check("dymek telefon 78%",
                ScalingLogic.bubbleMaxWidthDp(411, 1f) == 321);
        check("dymek przy dużej czcionce szerszy",
                ScalingLogic.bubbleMaxWidthDp(411, 1.3f) == 349);
        check("dymek duży ekran limit 560",
                ScalingLogic.bubbleMaxWidthDp(1280, 1.3f) == 560);
        check("dymek mały ekran min. 160",
                ScalingLogic.bubbleMaxWidthDp(200, 1f) == 160);
        check("dymek nieznana szerokość",
                ScalingLogic.bubbleMaxWidthDp(0, 1f) == 281);

        System.out.println("ScalingLogicTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
