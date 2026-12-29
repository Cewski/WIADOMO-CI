package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Czysta logika wyszukiwarki globalnej (po wszystkich rozmowach).
 * Bez zależności od Androida — testowalna na JVM
 * (tests/GlobalSearchTest.java). Zapytanie do bazy i budowanie
 * listy wyników robi MainActivity; tutaj: dopasowanie bez polskich
 * znaków (jak ThreadSearch), fragment z podświetleniem, limit
 * i kolejność wyników.
 */
public final class GlobalSearch {
    private GlobalSearch() {}

    /** Maksymalna liczba wyników pokazywanych naraz. */
    public static final int MAX_RESULTS = 100;
    /** Długość fragmentu wokół trafienia. */
    public static final int SNIPPET_LENGTH = 120;

    /** Jeden wynik: wiadomość (albo sama rozmowa, gdy msgId <= 0). */
    public static final class Result {
        public long threadId;
        public long msgId;      // <= 0: wynik to rozmowa (dopasowanie nazwy)
        public boolean isMms;
        public boolean outgoing;
        public long date;
        public String title = "";
        public String address = "";
        public String text = "";
        public String snippet = "";
        public int hlStart = -1; // zakres podświetlenia we fragmencie
        public int hlEnd = -1;

        public String key() {
            return threadId + ":" + (isMms ? -msgId : msgId);
        }
    }

    /** Fragment tekstu z zakresem podświetlenia. */
    public static final class Snippet {
        public final String text;
        public final int start;
        public final int end;

        public Snippet(String text, int start, int end) {
            this.text = text;
            this.start = start;
            this.end = end;
        }
    }

    /** Pierwsze trafienie zapytania w tekście: {start, end} albo null. */
    public static int[] firstHit(String text, String query) {
        if (text == null || query == null || query.trim().isEmpty()) return null;
        List<ThreadSearch.Hit> hits = ThreadSearch.findAll(
                Collections.singletonList(text), query);
        if (hits.isEmpty()) return null;
        ThreadSearch.Hit h = hits.get(0);
        return new int[]{h.start, h.end};
    }

    /** Czy tekst pasuje do zapytania (bez wielkości liter i diakrytyków). */
    public static boolean matches(String text, String query) {
        return firstHit(text, query) != null;
    }

    /**
     * Fragment wokół trafienia [hitStart, hitEnd): przycina długi tekst
     * wielokropkami i przelicza zakres podświetlenia na współrzędne
     * fragmentu. Nowe linie zamienia na spacje (jeden wiersz wyniku).
     */
    public static Snippet snippet(String text, int hitStart, int hitEnd) {
        if (text == null) text = "";
        String flat = text.replace('\n', ' ').replace('\r', ' ');
        int start = Math.max(0, Math.min(hitStart, flat.length()));
        int end = Math.max(start, Math.min(hitEnd, flat.length()));
        if (flat.length() <= SNIPPET_LENGTH) {
            return new Snippet(flat, start, end);
        }
        int from = Math.max(0, start - SNIPPET_LENGTH / 3);
        int to = Math.min(flat.length(), from + SNIPPET_LENGTH);
        if (to - from < SNIPPET_LENGTH) from = Math.max(0, to - SNIPPET_LENGTH);
        // Trafienie musi zostać w środku fragmentu.
        if (end > to) {
            to = Math.min(flat.length(), end + 10);
            from = Math.max(0, to - SNIPPET_LENGTH);
        }
        String prefix = from > 0 ? "…" : "";
        String suffix = to < flat.length() ? "…" : "";
        String body = flat.substring(from, to);
        int hlStart = prefix.length() + (start - from);
        int hlEnd = prefix.length() + (end - from);
        hlStart = Math.max(0, Math.min(hlStart, prefix.length() + body.length()));
        hlEnd = Math.max(hlStart, Math.min(hlEnd, prefix.length() + body.length()));
        return new Snippet(prefix + body + suffix, hlStart, hlEnd);
    }

    /** Buduje wynik z wiadomości, jeśli jej treść pasuje; inaczej null. */
    public static Result resultFor(long threadId, long msgId, boolean isMms,
                                   boolean outgoing, long date, String title,
                                   String address, String text, String query) {
        int[] hit = firstHit(text, query);
        if (hit == null) return null;
        Result r = new Result();
        r.threadId = threadId;
        r.msgId = msgId;
        r.isMms = isMms;
        r.outgoing = outgoing;
        r.date = date;
        r.title = title == null ? "" : title;
        r.address = address == null ? "" : address;
        r.text = text == null ? "" : text;
        Snippet s = snippet(r.text, hit[0], hit[1]);
        r.snippet = s.text;
        r.hlStart = s.start;
        r.hlEnd = s.end;
        return r;
    }

    /**
     * Porządkuje wyniki: bez duplikatów tej samej wiadomości,
     * od najnowszych, najwyżej {@link #MAX_RESULTS}.
     */
    public static List<Result> sortAndLimit(List<Result> results) {
        List<Result> out = new ArrayList<>();
        if (results == null) return out;
        Set<String> seen = new HashSet<>();
        for (Result r : results) {
            if (r == null) continue;
            if (r.msgId > 0 && !seen.add(r.key())) continue;
            out.add(r);
        }
        Collections.sort(out, (a, b) -> {
            if (a.date != b.date) return a.date > b.date ? -1 : 1;
            if (a.threadId != b.threadId) return a.threadId < b.threadId ? -1 : 1;
            return 0;
        });
        if (out.size() > MAX_RESULTS) {
            return new ArrayList<>(out.subList(0, MAX_RESULTS));
        }
        return out;
    }
}
