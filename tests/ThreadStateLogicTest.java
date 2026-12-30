package pl.piotr.wiadomosci;

import java.util.LinkedHashMap;
import java.util.Map;

/** Testy JVM stanów rozmów: przypięcie, archiwum, wyciszenie, blokada. */
public class ThreadStateLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        // Klucz rozmowy: format numeru nie ma znaczenia.
        check("klucz +48 = bez prefiksu",
                ThreadStateLogic.keyFor("+48 600 500 600")
                        .equals(ThreadStateLogic.keyFor("600500600")));
        check("klucz 0048 = krajowy",
                ThreadStateLogic.keyFor("0048600500600")
                        .equals(ThreadStateLogic.keyFor("600 500 600")));
        check("klucz pusty", ThreadStateLogic.keyFor("").isEmpty());
        check("klucz null", ThreadStateLogic.keyFor(null).isEmpty());
        check("klucz nadawcy firmowego",
                ThreadStateLogic.keyFor("PZU").equals(ThreadStateLogic.keyFor("pzu")));
        check("klucz grupowy niezależny od kolejności",
                ThreadStateLogic.keyFor("600500600, 600100200")
                        .equals(ThreadStateLogic.keyFor("600100200,600500600")));
        check("klucz grupowy bez duplikatów",
                ThreadStateLogic.keyFor("600500600, +48600500600")
                        .equals(ThreadStateLogic.keyFor("600500600")));

        // Flagi.
        int mask = 0;
        mask = ThreadStateLogic.withFlag(mask, ThreadStateLogic.PINNED, true);
        mask = ThreadStateLogic.withFlag(mask, ThreadStateLogic.MUTED, true);
        check("przypięta i wyciszona",
                ThreadStateLogic.has(mask, ThreadStateLogic.PINNED)
                        && ThreadStateLogic.has(mask, ThreadStateLogic.MUTED)
                        && !ThreadStateLogic.has(mask, ThreadStateLogic.ARCHIVED));
        mask = ThreadStateLogic.toggled(mask, ThreadStateLogic.PINNED);
        check("odpięcie przełącznikiem",
                !ThreadStateLogic.has(mask, ThreadStateLogic.PINNED)
                        && ThreadStateLogic.has(mask, ThreadStateLogic.MUTED));
        mask = ThreadStateLogic.withFlag(mask, ThreadStateLogic.MUTED, false);
        check("czyszczenie flagi", mask == 0);

        // Widoki listy.
        check("zwykła na głównej", ThreadStateLogic.visibleIn(0, ThreadStateLogic.VIEW_MAIN));
        check("zwykła nie w archiwum",
                !ThreadStateLogic.visibleIn(0, ThreadStateLogic.VIEW_ARCHIVED));
        check("archiwum w widoku archiwum",
                ThreadStateLogic.visibleIn(ThreadStateLogic.ARCHIVED,
                        ThreadStateLogic.VIEW_ARCHIVED));
        check("archiwum nie na głównej",
                !ThreadStateLogic.visibleIn(ThreadStateLogic.ARCHIVED,
                        ThreadStateLogic.VIEW_MAIN));
        check("zablokowana tylko w zablokowanych",
                ThreadStateLogic.visibleIn(ThreadStateLogic.BLOCKED,
                        ThreadStateLogic.VIEW_BLOCKED)
                        && !ThreadStateLogic.visibleIn(ThreadStateLogic.BLOCKED,
                                ThreadStateLogic.VIEW_MAIN)
                        && !ThreadStateLogic.visibleIn(
                                ThreadStateLogic.BLOCKED | ThreadStateLogic.ARCHIVED,
                                ThreadStateLogic.VIEW_ARCHIVED));
        check("przypięta+wyciszona na głównej",
                ThreadStateLogic.visibleIn(
                        ThreadStateLogic.PINNED | ThreadStateLogic.MUTED,
                        ThreadStateLogic.VIEW_MAIN));

        // Nowa wiadomość: wraca z archiwum, reszta bez zmian.
        int incoming = ThreadStateLogic.onIncoming(
                ThreadStateLogic.ARCHIVED | ThreadStateLogic.PINNED);
        check("nowa wiadomość odarchiwizuje",
                !ThreadStateLogic.has(incoming, ThreadStateLogic.ARCHIVED)
                        && ThreadStateLogic.has(incoming, ThreadStateLogic.PINNED));
        check("nowa wiadomość nie odblokowuje",
                ThreadStateLogic.has(
                        ThreadStateLogic.onIncoming(
                                ThreadStateLogic.BLOCKED | ThreadStateLogic.ARCHIVED),
                        ThreadStateLogic.BLOCKED));

        // Powiadomienia.
        check("zwykła powiadamia", ThreadStateLogic.shouldNotify(0));
        check("wyciszona nie powiadamia",
                !ThreadStateLogic.shouldNotify(ThreadStateLogic.MUTED));
        check("zablokowana nie powiadamia",
                !ThreadStateLogic.shouldNotify(ThreadStateLogic.BLOCKED));
        check("zarchiwizowana powiadamia (po powrocie na listę)",
                ThreadStateLogic.shouldNotify(ThreadStateLogic.ARCHIVED));

        // Sortowanie: przypięte najpierw, potem najnowsze.
        check("przypięta przed nowszą zwykłą",
                ThreadStateLogic.compareForList(true, 100, false, 999) < 0);
        check("zwykła po przypiętej",
                ThreadStateLogic.compareForList(false, 999, true, 100) > 0);
        check("nowsza przed starszą",
                ThreadStateLogic.compareForList(false, 200, false, 100) < 0);
        check("równe daty = remis",
                ThreadStateLogic.compareForList(true, 100, true, 100) == 0);

        // Serializacja.
        Map<String, Integer> states = new LinkedHashMap<>();
        states.put("n:600500600", ThreadStateLogic.PINNED | ThreadStateLogic.MUTED);
        states.put("a:pzu", ThreadStateLogic.BLOCKED);
        states.put("n:600100200", 0); // zero nie jest zapisywane
        String encoded = ThreadStateLogic.encode(states);
        Map<String, Integer> decoded = ThreadStateLogic.decode(encoded);
        check("roundtrip rozmiar", decoded.size() == 2);
        check("roundtrip maska",
                decoded.get("n:600500600")
                        == (ThreadStateLogic.PINNED | ThreadStateLogic.MUTED));
        check("roundtrip blokada", decoded.get("a:pzu") == ThreadStateLogic.BLOCKED);
        check("decode pusty", ThreadStateLogic.decode("").isEmpty());
        check("decode null", ThreadStateLogic.decode(null).isEmpty());
        check("decode uszkodzone linie pomijane",
                ThreadStateLogic.decode("bez-tabulatora\nklucz\tabc\n\t5\nok\t2")
                        .size() == 1);
        check("decode maskuje nieznane bity",
                ThreadStateLogic.decode("k\t255").get("k")
                        == (ThreadStateLogic.PINNED | ThreadStateLogic.ARCHIVED
                                | ThreadStateLogic.MUTED | ThreadStateLogic.BLOCKED
                                | ThreadStateLogic.SPAM));

        System.out.println("ThreadStateLogicTest: " + passed + " OK, " + failed + " FAIL");
        if (failed > 0) System.exit(1);
    }
}
