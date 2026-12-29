package pl.piotr.wiadomosci;

/** Testy JVM gestów przesunięcia rozmowy w bok. */
public class SwipeLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        // Domyślne akcje: prawo = archiwum, lewo = przeczytane
        check("domyślnie w prawo archiwizuj",
                SwipeLogic.DEFAULT_RIGHT == SwipeLogic.ARCHIVE);
        check("domyślnie w lewo przeczytane",
                SwipeLogic.DEFAULT_LEFT == SwipeLogic.READ);

        // Kierunek wybiera akcję
        check("dx>0 akcja prawa", SwipeLogic.actionFor(50,
                SwipeLogic.MUTE, SwipeLogic.ARCHIVE) == SwipeLogic.ARCHIVE);
        check("dx<0 akcja lewa", SwipeLogic.actionFor(-50,
                SwipeLogic.MUTE, SwipeLogic.ARCHIVE) == SwipeLogic.MUTE);
        check("dx=0 brak", SwipeLogic.actionFor(0,
                SwipeLogic.MUTE, SwipeLogic.ARCHIVE) == SwipeLogic.NONE);
        check("nieprawidłowa akcja -> brak",
                SwipeLogic.actionFor(50, 99, -3) == SwipeLogic.NONE);
        check("safeAction granice", SwipeLogic.safeAction(0) == 0
                && SwipeLogic.safeAction(4) == 4
                && SwipeLogic.safeAction(5) == SwipeLogic.NONE);

        // Próg wykonania: 35% szerokości
        check("próg: za mało", !SwipeLogic.shouldTrigger(100, 400));
        check("próg: dokładnie 35%", SwipeLogic.shouldTrigger(140, 400));
        check("próg: w lewo", SwipeLogic.shouldTrigger(-200, 400));
        check("próg: zerowa szerokość", !SwipeLogic.shouldTrigger(200, 0));

        // Tło pokazuje się dopiero po wyraźnym ruchu
        check("tło: mały ruch", !SwipeLogic.shouldShowBackground(10));
        check("tło: wyraźny ruch", SwipeLogic.shouldShowBackground(30));
        check("tło: w lewo", SwipeLogic.shouldShowBackground(-30));

        // Gest poziomy vs przewijanie listy
        check("poziomy dominuje", SwipeLogic.isHorizontal(60, 10, 16));
        check("pionowy to przewijanie", !SwipeLogic.isHorizontal(20, 60, 16));
        check("poniżej slop", !SwipeLogic.isHorizontal(10, 0, 16));
        check("ukośny 45 stopni to nie gest", !SwipeLogic.isHorizontal(40, 40, 16));

        // Cofanie
        check("archiwum odwracalne", SwipeLogic.isUndoable(SwipeLogic.ARCHIVE));
        check("wyciszenie odwracalne", SwipeLogic.isUndoable(SwipeLogic.MUTE));
        check("przeczytane odwracalne", SwipeLogic.isUndoable(SwipeLogic.READ));
        check("usuwanie przez kosz, nie pasek", !SwipeLogic.isUndoable(SwipeLogic.DELETE)
                && SwipeLogic.isDestructive(SwipeLogic.DELETE));
        check("brak nie jest destrukcyjne", !SwipeLogic.isDestructive(SwipeLogic.NONE));

        // Etykiety zależne od stanu
        check("etykieta archiwizuj",
                "Archiwizuj".equals(SwipeLogic.labelFor(SwipeLogic.ARCHIVE, false, false, true)));
        check("etykieta przywróć",
                "Przywróć".equals(SwipeLogic.labelFor(SwipeLogic.ARCHIVE, true, false, true)));
        check("etykieta wycisz",
                "Wycisz".equals(SwipeLogic.labelFor(SwipeLogic.MUTE, false, false, true)));
        check("etykieta włącz dźwięk",
                "Włącz dźwięk".equals(SwipeLogic.labelFor(SwipeLogic.MUTE, false, true, true)));
        check("etykieta usuń",
                "Usuń".equals(SwipeLogic.labelFor(SwipeLogic.DELETE, false, false, true)));
        check("etykieta przeczytane",
                "Przeczytane".equals(SwipeLogic.labelFor(SwipeLogic.READ, false, false, true)));
        check("etykieta już przeczytane",
                "Już przeczytane".equals(SwipeLogic.labelFor(SwipeLogic.READ, false, false, false)));
        check("etykieta brak pusta",
                "".equals(SwipeLogic.labelFor(SwipeLogic.NONE, false, false, true)));
        check("nazwy akcji kompletne", SwipeLogic.ACTION_NAMES.length == 5
                && SwipeLogic.ACTION_SHORT.length == 5);

        System.out.println("SwipeLogicTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
