package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Czysta logika stanów rozmów z menu długiego przytrzymania:
 * przypięcie, archiwum, wyciszenie i blokada numeru.
 * Bez zależności od Androida — testowalna na JVM
 * (tests/ThreadStateLogicTest.java). Zapis na telefonie obsługuje
 * ThreadStates (SharedPreferences).
 *
 * Stan jest maską bitową przypisaną do klucza rozmowy (znormalizowane
 * adresy rozmówców), dzięki czemu przetrwa zmianę thread_id
 * (np. po przywróceniu rozmowy z kosza) i format numeru (+48 / bez).
 */
public final class ThreadStateLogic {
    private ThreadStateLogic() {}

    public static final int PINNED = 1;
    public static final int ARCHIVED = 2;
    public static final int MUTED = 4;
    public static final int BLOCKED = 8;
    public static final int SPAM = 16;

    // Widoki listy rozmów.
    public static final int VIEW_MAIN = 0;
    public static final int VIEW_ARCHIVED = 1;
    public static final int VIEW_BLOCKED = 2;
    public static final int VIEW_SPAM = 3;

    /**
     * Klucz rozmowy ze wszystkich adresów rozmówców (rozdzielonych
     * przecinkami): każdy adres znormalizowany przez
     * RecipientSearch.numberKey, posortowany — kolejność nie ma znaczenia.
     */
    public static String keyFor(String addresses) {
        if (addresses == null) return "";
        List<String> keys = new ArrayList<>();
        for (String part : addresses.split(",")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            String k = RecipientSearch.numberKey(p);
            if (!keys.contains(k)) keys.add(k);
        }
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            if (sb.length() > 0) sb.append('+');
            sb.append(k);
        }
        return sb.toString();
    }

    public static boolean has(int mask, int flag) {
        return (mask & flag) != 0;
    }

    /** Ustawia albo czyści flagę; zwraca nową maskę. */
    public static int withFlag(int mask, int flag, boolean on) {
        return on ? (mask | flag) : (mask & ~flag);
    }

    public static int toggled(int mask, int flag) {
        return mask ^ flag;
    }

    /**
     * Nowa wiadomość przychodząca: rozmowa wraca z archiwum na główną
     * listę (jak w Google Messages). Przypięcie, wyciszenie i blokada
     * zostają bez zmian — zablokowana rozmowa dalej jest ukryta.
     */
    public static int onIncoming(int mask) {
        return mask & ~ARCHIVED;
    }

    /** Czy pokazać powiadomienie o nowej wiadomości z tej rozmowy. */
    public static boolean shouldNotify(int mask) {
        return !has(mask, MUTED) && !has(mask, BLOCKED) && !has(mask, SPAM);
    }

    /** Czy rozmowa należy do danego widoku listy. */
    public static boolean visibleIn(int mask, int view) {
        switch (view) {
            case VIEW_ARCHIVED:
                return has(mask, ARCHIVED) && !has(mask, BLOCKED) && !has(mask, SPAM);
            case VIEW_BLOCKED:
                return has(mask, BLOCKED) && !has(mask, SPAM);
            case VIEW_SPAM:
                return has(mask, SPAM);
            case VIEW_MAIN:
            default:
                return !has(mask, ARCHIVED) && !has(mask, BLOCKED) && !has(mask, SPAM);
        }
    }

    /**
     * Porównanie do sortowania listy: przypięte najpierw, potem
     * najnowsza wiadomość. Zwraca ujemną, gdy A ma być przed B.
     */
    public static int compareForList(boolean pinnedA, long dateA,
                                     boolean pinnedB, long dateB) {
        if (pinnedA != pinnedB) return pinnedA ? -1 : 1;
        if (dateA != dateB) return dateA > dateB ? -1 : 1;
        return 0;
    }

    // ------------------------------------------------------------------
    // Serializacja mapy klucz -> maska (jeden wpis na linię: klucz\tmaska)
    // ------------------------------------------------------------------

    public static String encode(Map<String, Integer> states) {
        StringBuilder sb = new StringBuilder();
        if (states != null) {
            List<String> keys = new ArrayList<>(states.keySet());
            Collections.sort(keys);
            for (String k : keys) {
                Integer mask = states.get(k);
                if (k == null || k.isEmpty() || mask == null || mask == 0) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(k).append('\t').append(mask.intValue());
            }
        }
        return sb.toString();
    }

    /** Wczytuje mapę stanów; uszkodzone linie są pomijane. */
    public static Map<String, Integer> decode(String raw) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            int tab = line.lastIndexOf('\t');
            if (tab <= 0) continue;
            String key = line.substring(0, tab).trim();
            if (key.isEmpty()) continue;
            try {
                int mask = Integer.parseInt(line.substring(tab + 1).trim());
                mask &= (PINNED | ARCHIVED | MUTED | BLOCKED | SPAM);
                if (mask != 0) out.put(key, mask);
            } catch (NumberFormatException ignored) {}
        }
        return out;
    }
}
