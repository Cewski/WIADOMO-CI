package pl.piotr.wiadomosci;

/**
 * Czysta logika paginacji bardzo długich rozmów.
 * Bez zależności od Androida — testowalna na JVM
 * (tests/PaginationTest.java).
 *
 * Rozmowa renderuje tylko okno [start, end) najnowszych wiadomości
 * (domyślnie ostatnie {@link #PAGE_SIZE}); starsze doczytują się
 * partiami przy przewijaniu w górę, nowsze — przy przewijaniu w dół
 * po skoku do starej wiadomości (np. z wyszukiwarki globalnej).
 * Pełna lista wiadomości zostaje w pamięci jako lekkie dane,
 * więc wyszukiwarka w rozmowie widzi całą historię.
 */
public final class Pagination {
    private Pagination() {}

    public static final int PAGE_SIZE = 100;

    /** Okno startowe: ostatnia partia wiadomości. Zwraca {start, end}. */
    public static int[] initialWindow(int total) {
        if (total <= 0) return new int[]{0, 0};
        return new int[]{Math.max(0, total - PAGE_SIZE), total};
    }

    /** Okno zawierające wiadomość o indeksie index (mniej więcej wyśrodkowane). */
    public static int[] windowForIndex(int total, int index) {
        if (total <= 0) return new int[]{0, 0};
        int idx = Math.max(0, Math.min(index, total - 1));
        if (total <= PAGE_SIZE) return new int[]{0, total};
        int start = idx - PAGE_SIZE * 2 / 5; // 40 wiadomości kontekstu przed trafieniem
        start = Math.max(0, Math.min(start, total - PAGE_SIZE));
        return new int[]{start, start + PAGE_SIZE};
    }

    /** Rozszerza okno o partię starszych wiadomości. */
    public static int[] expandOlder(int start, int end, int total) {
        int s = clampStart(start, total);
        int e = clampEnd(end, total, s);
        return new int[]{Math.max(0, s - PAGE_SIZE), e};
    }

    /** Rozszerza okno o partię nowszych wiadomości. */
    public static int[] expandNewer(int start, int end, int total) {
        int s = clampStart(start, total);
        int e = clampEnd(end, total, s);
        return new int[]{s, Math.min(total, e + PAGE_SIZE)};
    }

    /**
     * Okno po zapewnieniu, że wiadomość index jest w środku:
     * bez zmian, gdy już jest; inaczej okno wokół niej.
     */
    public static int[] ensureVisible(int start, int end, int total, int index) {
        if (total <= 0 || index < 0) return initialWindow(total);
        int s = clampStart(start, total);
        int e = clampEnd(end, total, s);
        if (index >= s && index < e) return new int[]{s, e};
        return windowForIndex(total, index);
    }

    public static boolean hasOlder(int start) {
        return start > 0;
    }

    public static boolean hasNewer(int end, int total) {
        return end < total;
    }

    /** Ile starszych wiadomości czeka poza oknem. */
    public static int olderCount(int start) {
        return Math.max(0, start);
    }

    /** Ile nowszych wiadomości czeka poza oknem. */
    public static int newerCount(int end, int total) {
        return Math.max(0, total - end);
    }

    /** Przycina okno do poprawnych granic po zmianie liczby wiadomości. */
    public static int[] clampWindow(int start, int end, int total) {
        if (total <= 0) return new int[]{0, 0};
        int s = clampStart(start, total);
        int e = clampEnd(end, total, s);
        if (e - s < Math.min(PAGE_SIZE, total)) {
            // Po usunięciu wiadomości okno nie może zostać za małe.
            s = Math.max(0, e - PAGE_SIZE);
        }
        return new int[]{s, e};
    }

    private static int clampStart(int start, int total) {
        if (total <= 0) return 0;
        return Math.max(0, Math.min(start, total - 1));
    }

    private static int clampEnd(int end, int total, int start) {
        if (total <= 0) return 0;
        return Math.max(start + 1, Math.min(end, total));
    }
}
