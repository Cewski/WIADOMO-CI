package pl.piotr.wiadomosci;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Czysta logika wyszukiwania w rozmowie i separatora nowych wiadomości.
 * Bez zależności od Androida — testowalna na JVM
 * (tests/ThreadSearchTest.java).
 *
 * Wyszukiwanie ignoruje wielkość liter i polskie znaki diakrytyczne
 * („zolw” znajduje „Żółw”), a trafienia zwraca we współrzędnych
 * oryginalnego tekstu, żeby dało się je podświetlić w dymku.
 */
public final class ThreadSearch {
    private ThreadSearch() {}

    /** Jedno trafienie: indeks wiadomości i zakres [start, end) w jej tekście. */
    public static final class Hit {
        public final int msgIndex;
        public final int start;
        public final int end;

        public Hit(int msgIndex, int start, int end) {
            this.msgIndex = msgIndex;
            this.start = start;
            this.end = end;
        }
    }

    /**
     * Składa tekst do małych liter bez diakrytyków, zachowując mapę
     * pozycji: folded.charAt(i) pochodzi z oryginału o indeksie map[i].
     * Znaki łączące (np. osobny ogonek) są pomijane, więc długość może
     * się skrócić — mapa pozwala wrócić do oryginalnych współrzędnych.
     */
    static final class Folded {
        final String text;
        final int[] map; // map[i] = indeks w oryginale; map[len] = długość oryginału

        Folded(String text, int[] map) {
            this.text = text;
            this.map = map;
        }
    }

    static Folded foldWithMap(String s) {
        if (s == null) s = "";
        StringBuilder out = new StringBuilder(s.length());
        List<Integer> map = new ArrayList<>();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            String piece = foldChar(c);
            for (int j = 0; j < piece.length(); j++) {
                out.append(piece.charAt(j));
                map.add(i);
            }
        }
        int[] m = new int[map.size() + 1];
        for (int i = 0; i < map.size(); i++) m[i] = map.get(i);
        m[map.size()] = s.length();
        return new Folded(out.toString(), m);
    }

    private static String foldChar(char c) {
        char lower = Character.toLowerCase(c);
        // Szybka ścieżka (v0.30.0): ASCII i polskie znaki bez
        // Normalizer.normalize per znak — wyszukiwanie w długiej
        // rozmowie i globalne składa każdy tekst, a Normalizer był
        // tu najkosztowniejszy. Wynik identyczny jak dotąd.
        if (lower < 128) return String.valueOf(lower);
        switch (lower) {
            case 'ą': return "a";
            case 'ć': return "c";
            case 'ę': return "e";
            case 'ł': return "l";
            case 'ń': return "n";
            case 'ó': return "o";
            case 'ś': return "s";
            case 'ź': case 'ż': return "z";
            case 'đ': return "d";
            case 'ø': return "o";
            case 'æ': return "ae";
            case 'œ': return "oe";
            case 'ß': return "ss";
            default: break;
        }
        String decomposed = Normalizer.normalize(
                String.valueOf(lower), Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder(decomposed.length());
        for (int i = 0; i < decomposed.length(); i++) {
            char d = decomposed.charAt(i);
            if (Character.getType(d) != Character.NON_SPACING_MARK) sb.append(d);
        }
        return sb.toString();
    }

    /** Małe litery bez diakrytyków: „Żółwik” -> „zolwik”. */
    public static String fold(String s) {
        return foldWithMap(s).text;
    }

    /**
     * Wszystkie trafienia zapytania w tekstach wiadomości, w kolejności
     * rozmowy. Puste/białe zapytanie = brak trafień. Trafienia w jednej
     * wiadomości nie nakładają się (po trafieniu szukamy dalej za nim).
     */
    public static List<Hit> findAll(List<String> texts, String query) {
        List<Hit> hits = new ArrayList<>();
        if (texts == null || query == null) return hits;
        String q = fold(query.trim());
        if (q.isEmpty()) return hits;
        for (int i = 0; i < texts.size(); i++) {
            String text = texts.get(i);
            if (text == null || text.isEmpty()) continue;
            Folded f = foldWithMap(text);
            int from = 0;
            while (true) {
                int at = f.text.indexOf(q, from);
                if (at < 0) break;
                int start = f.map[at];
                int end = f.map[at + q.length()];
                hits.add(new Hit(i, start, end));
                from = at + Math.max(1, q.length());
            }
        }
        return hits;
    }

    /** Trafienia tylko z jednej wiadomości (do podświetlania dymka). */
    public static List<Hit> hitsIn(List<Hit> hits, int msgIndex) {
        List<Hit> out = new ArrayList<>();
        if (hits == null) return out;
        for (Hit h : hits) if (h.msgIndex == msgIndex) out.add(h);
        return out;
    }

    /** Następny indeks trafienia, cyklicznie; -1, gdy brak trafień. */
    public static int nextIndex(int current, int count) {
        if (count <= 0) return -1;
        if (current < 0 || current >= count) return 0;
        return (current + 1) % count;
    }

    /** Poprzedni indeks trafienia, cyklicznie; -1, gdy brak trafień. */
    public static int prevIndex(int current, int count) {
        if (count <= 0) return -1;
        if (current < 0 || current >= count) return count - 1;
        return (current - 1 + count) % count;
    }

    /** Licznik do paska wyszukiwania: „3/12”, „0/0” albo pusty. */
    public static String counterLabel(int active, int count, boolean hasQuery) {
        if (!hasQuery) return "";
        if (count <= 0) return "Brak wyników";
        return (active + 1) + "/" + count;
    }

    // ------------------------------------------------------------------
    // Separator „Nowe wiadomości”
    // ------------------------------------------------------------------

    /**
     * Indeks pierwszej nieprzeczytanej wiadomości przychodzącej albo -1.
     * outgoing[i]/read[i] opisują wiadomość i w kolejności rozmowy.
     */
    public static int firstUnreadIncoming(boolean[] outgoing, boolean[] read) {
        if (outgoing == null || read == null) return -1;
        int n = Math.min(outgoing.length, read.length);
        for (int i = 0; i < n; i++) {
            if (!outgoing[i] && !read[i]) return i;
        }
        return -1;
    }

    /** Liczba nieprzeczytanych wiadomości przychodzących. */
    public static int countUnreadIncoming(boolean[] outgoing, boolean[] read) {
        if (outgoing == null || read == null) return 0;
        int n = Math.min(outgoing.length, read.length);
        int count = 0;
        for (int i = 0; i < n; i++) {
            if (!outgoing[i] && !read[i]) count++;
        }
        return count;
    }

    /** Etykieta separatora z liczbą nowych wiadomości. */
    public static String separatorLabel(int count) {
        if (count <= 1) return "Nowa wiadomość";
        return "Nowe wiadomości · " + count;
    }

    /** Małe litery wg Locale.ROOT — pomocniczo dla porównań zapytań. */
    static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
