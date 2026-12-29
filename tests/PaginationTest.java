package pl.piotr.wiadomosci;

/** Testy JVM paginacji długich rozmów (zakresy okna). */
public class PaginationTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    private static boolean win(int[] w, int start, int end) {
        return w != null && w.length == 2 && w[0] == start && w[1] == end;
    }

    public static void main(String[] args) {
        int page = Pagination.PAGE_SIZE;
        check("partia 100", page == 100);

        // Okno startowe: ostatnie 100
        check("pusta rozmowa", win(Pagination.initialWindow(0), 0, 0));
        check("krótka rozmowa cała", win(Pagination.initialWindow(37), 0, 37));
        check("dokładnie 100", win(Pagination.initialWindow(100), 0, 100));
        check("101 wiadomości", win(Pagination.initialWindow(101), 1, 101));
        check("5000 wiadomości", win(Pagination.initialWindow(5000), 4900, 5000));

        // Doczytywanie starszych partiami
        check("starsze: partia w górę",
                win(Pagination.expandOlder(4900, 5000, 5000), 4800, 5000));
        check("starsze: do początku",
                win(Pagination.expandOlder(50, 5000, 5000), 0, 5000));
        check("starsze: już początek",
                win(Pagination.expandOlder(0, 100, 5000), 0, 100));

        // Doczytywanie nowszych po skoku do starej wiadomości
        check("nowsze: partia w dół",
                win(Pagination.expandNewer(0, 100, 5000), 0, 200));
        check("nowsze: do końca",
                win(Pagination.expandNewer(4900, 4950, 5000), 4900, 5000));
        check("nowsze: już koniec",
                win(Pagination.expandNewer(4900, 5000, 5000), 4900, 5000));

        // Okno wokół trafienia wyszukiwarki
        int[] w = Pagination.windowForIndex(5000, 1000);
        check("okno wokół trafienia zawiera je", w[0] <= 1000 && 1000 < w[1]);
        check("okno wokół trafienia ma partię", w[1] - w[0] == page);
        check("trafienie na początku", win(Pagination.windowForIndex(5000, 0), 0, 100));
        check("trafienie na końcu",
                win(Pagination.windowForIndex(5000, 4999), 4900, 5000));
        check("trafienie w krótkiej rozmowie",
                win(Pagination.windowForIndex(50, 10), 0, 50));
        check("indeks poza zakresem przycinany",
                win(Pagination.windowForIndex(5000, 99999), 4900, 5000));

        // ensureVisible: bez zmian, gdy wiadomość już w oknie
        check("widoczna: bez zmian",
                win(Pagination.ensureVisible(4900, 5000, 5000, 4950), 4900, 5000));
        int[] moved = Pagination.ensureVisible(4900, 5000, 5000, 10);
        check("niewidoczna: okno przesunięte", moved[0] <= 10 && 10 < moved[1]);
        check("ujemny indeks: okno startowe",
                win(Pagination.ensureVisible(0, 100, 5000, -1), 4900, 5000));

        // Liczniki i flagi
        check("hasOlder", Pagination.hasOlder(1) && !Pagination.hasOlder(0));
        check("hasNewer", Pagination.hasNewer(100, 5000)
                && !Pagination.hasNewer(5000, 5000));
        check("olderCount", Pagination.olderCount(4900) == 4900
                && Pagination.olderCount(0) == 0);
        check("newerCount", Pagination.newerCount(100, 5000) == 4900
                && Pagination.newerCount(5000, 5000) == 0);

        // Przycinanie po usunięciu wiadomości
        check("clamp po skróceniu listy",
                win(Pagination.clampWindow(4900, 5000, 300), 200, 300));
        check("clamp pustej", win(Pagination.clampWindow(10, 20, 0), 0, 0));
        int[] c = Pagination.clampWindow(0, 30, 5000);
        check("clamp uzupełnia za małe okno", c[1] - c[0] >= page || c[0] == 0);

        System.out.println("PaginationTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
