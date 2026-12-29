package pl.piotr.wiadomosci;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Testy JVM wyszukiwania w rozmowie i separatora nowych wiadomości. */
public class ThreadSearchTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        // Składanie diakrytyków i wielkości liter
        check("fold polskie znaki", "acelnoszz".equals(ThreadSearch.fold("ĄĆĘŁŃÓŚŹŻ")));
        check("fold małe litery", "zolwik".equals(ThreadSearch.fold("Żółwik")));
        check("fold null", "".equals(ThreadSearch.fold(null)));

        List<String> texts = Arrays.asList(
                "Cześć! Widziałeś żółwia?",
                "Żółw był w Łodzi, żółw spał.",
                "",
                "Nic tu nie ma.",
                null,
                "ZOLW bez znaków i żółw z znakami");

        // Diakrytyki: zapytanie bez znaków znajduje tekst ze znakami i odwrotnie
        List<ThreadSearch.Hit> hits = ThreadSearch.findAll(texts, "zolw");
        check("zolw: liczba trafień", hits.size() == 5);
        check("zolw: pierwsze w msg 0", hits.get(0).msgIndex == 0);
        check("zolw: zakres oryginału",
                "żółw".equals(texts.get(0).substring(hits.get(0).start, hits.get(0).end)));
        check("zolw: wielka litera na początku",
                "Żółw".equals(texts.get(1).substring(hits.get(1).start, hits.get(1).end)));
        List<ThreadSearch.Hit> hits2 = ThreadSearch.findAll(texts, "ŻÓŁW");
        check("ŻÓŁW: tyle samo trafień", hits2.size() == hits.size());

        // Wiele trafień w jednej wiadomości
        check("msg1 ma 2 trafienia", ThreadSearch.hitsIn(hits, 1).size() == 2);
        check("msg3 bez trafień", ThreadSearch.hitsIn(hits, 3).isEmpty());

        // Brak wyników / puste zapytanie
        check("brak wyników", ThreadSearch.findAll(texts, "krokodyl").isEmpty());
        check("puste zapytanie", ThreadSearch.findAll(texts, "").isEmpty());
        check("same spacje", ThreadSearch.findAll(texts, "   ").isEmpty());
        check("null zapytanie", ThreadSearch.findAll(texts, null).isEmpty());
        check("null teksty", ThreadSearch.findAll(null, "zolw").isEmpty());
        check("pusta lista", ThreadSearch.findAll(Collections.<String>emptyList(), "a").isEmpty());

        // Trafienia nienakładające się i dokładne zakresy
        List<ThreadSearch.Hit> aa = ThreadSearch.findAll(
                Collections.singletonList("aaaa"), "aa");
        check("aa w aaaa: 2 trafienia", aa.size() == 2
                && aa.get(0).start == 0 && aa.get(1).start == 2);
        List<ThreadSearch.Hit> lodz = ThreadSearch.findAll(texts, "lodzi");
        check("łodzi przez l", lodz.size() == 1
                && "Łodzi".equals(texts.get(1).substring(lodz.get(0).start, lodz.get(0).end)));

        // Nawigacja cykliczna
        check("next zwykły", ThreadSearch.nextIndex(0, 3) == 1);
        check("next zawija", ThreadSearch.nextIndex(2, 3) == 0);
        check("prev zwykły", ThreadSearch.prevIndex(2, 3) == 1);
        check("prev zawija", ThreadSearch.prevIndex(0, 3) == 2);
        check("next brak trafień", ThreadSearch.nextIndex(0, 0) == -1);
        check("prev brak trafień", ThreadSearch.prevIndex(0, 0) == -1);
        check("next z -1", ThreadSearch.nextIndex(-1, 3) == 0);
        check("prev z -1", ThreadSearch.prevIndex(-1, 3) == 2);

        // Licznik
        check("licznik 3/12", "3/12".equals(ThreadSearch.counterLabel(2, 12, true)));
        check("licznik brak wyników",
                "Brak wyników".equals(ThreadSearch.counterLabel(-1, 0, true)));
        check("licznik puste zapytanie",
                "".equals(ThreadSearch.counterLabel(-1, 0, false)));

        // Separator nowych wiadomości
        boolean[] out1 = {true, false, false, true, false};
        boolean[] read1 = {true, true, false, true, false};
        check("pierwsza nieprzeczytana", ThreadSearch.firstUnreadIncoming(out1, read1) == 2);
        check("liczba nieprzeczytanych", ThreadSearch.countUnreadIncoming(out1, read1) == 2);
        boolean[] out2 = {false, true};
        boolean[] read2 = {true, false}; // nieprzeczytana tylko wychodząca
        check("wychodząca się nie liczy", ThreadSearch.firstUnreadIncoming(out2, read2) == -1);
        check("liczba 0", ThreadSearch.countUnreadIncoming(out2, read2) == 0);
        check("puste tablice",
                ThreadSearch.firstUnreadIncoming(new boolean[0], new boolean[0]) == -1);
        check("null tablice", ThreadSearch.firstUnreadIncoming(null, null) == -1);
        check("etykieta 1", "Nowa wiadomość".equals(ThreadSearch.separatorLabel(1)));
        check("etykieta 5", "Nowe wiadomości · 5".equals(ThreadSearch.separatorLabel(5)));

        System.out.println("ThreadSearchTest: " + passed + " OK, " + failed + " FAIL");
        if (failed > 0) System.exit(1);
    }
}
