package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.List;

/**
 * Czysta logika szybkich szablonów nad polem pisania: domyślna lista,
 * serializacja, walidacja i wstawianie tekstu do pola pisania.
 * Bez zależności od Androida — testowalna na JVM
 * (tests/QuickTemplatesTest.java). Zapis: Prefs.QUICK_TEMPLATES_LIST.
 */
public final class QuickTemplates {
    private QuickTemplates() {}

    public static final String[] DEFAULTS = {"Jadę", "Oddzwonię", "OK", "Dziękuję"};
    public static final int MAX_TEMPLATES = 24;
    public static final int MAX_LENGTH = 120;

    /** Lista domyślna (nowa kopia). */
    public static List<String> defaults() {
        List<String> out = new ArrayList<>();
        for (String d : DEFAULTS) out.add(d);
        return out;
    }

    /** Czyści szablon: przycina, zwija białe znaki, ogranicza długość. */
    public static String normalize(String raw) {
        if (raw == null) return "";
        String s = raw.replaceAll("\\s+", " ").trim();
        if (s.length() > MAX_LENGTH) s = s.substring(0, MAX_LENGTH).trim();
        return s;
    }

    /** Komunikat błędu po polsku albo null, gdy szablon jest poprawny. */
    public static String validate(List<String> current, String candidate,
                                  int ignoreIndex) {
        String s = normalize(candidate);
        if (s.isEmpty()) return "Szablon nie może być pusty.";
        if (current != null) {
            if (ignoreIndex < 0 && current.size() >= MAX_TEMPLATES) {
                return "Można mieć najwyżej " + MAX_TEMPLATES + " szablonów.";
            }
            for (int i = 0; i < current.size(); i++) {
                if (i != ignoreIndex && s.equalsIgnoreCase(current.get(i))) {
                    return "Taki szablon już istnieje.";
                }
            }
        }
        return null;
    }

    /** Dodaje szablon na końcu; zwraca nową listę albo null przy błędzie. */
    public static List<String> added(List<String> current, String candidate) {
        if (validate(current, candidate, -1) != null) return null;
        List<String> out = new ArrayList<>();
        if (current != null) out.addAll(current);
        out.add(normalize(candidate));
        return out;
    }

    /** Zmienia szablon; zwraca nową listę albo null przy błędzie. */
    public static List<String> updated(List<String> current, int index,
                                       String candidate) {
        if (current == null || index < 0 || index >= current.size()) return null;
        if (validate(current, candidate, index) != null) return null;
        List<String> out = new ArrayList<>(current);
        out.set(index, normalize(candidate));
        return out;
    }

    /** Usuwa szablon; zwraca nową listę (może być pusta). */
    public static List<String> removed(List<String> current, int index) {
        List<String> out = new ArrayList<>();
        if (current != null) out.addAll(current);
        if (index >= 0 && index < out.size()) out.remove(index);
        return out;
    }

    // Serializacja: jeden szablon na linię (normalize usuwa znaki nowej
    // linii, więc format jest jednoznaczny). Pusty zapis = brak szablonów;
    // brak klucza w preferencjach (null) = lista domyślna.

    public static String encode(List<String> templates) {
        StringBuilder sb = new StringBuilder();
        if (templates != null) {
            for (String t : templates) {
                String s = normalize(t);
                if (s.isEmpty()) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(s);
            }
        }
        return sb.toString();
    }

    /** null (brak zapisu) = domyślne; pusty zapis = pusta lista. */
    public static List<String> decode(String raw) {
        if (raw == null) return defaults();
        List<String> out = new ArrayList<>();
        for (String line : raw.split("\n", -1)) {
            String s = normalize(line);
            if (!s.isEmpty() && out.size() < MAX_TEMPLATES
                    && !containsIgnoreCase(out, s)) {
                out.add(s);
            }
        }
        return out;
    }

    private static boolean containsIgnoreCase(List<String> list, String s) {
        for (String item : list) if (s.equalsIgnoreCase(item)) return true;
        return false;
    }

    /**
     * Wstawia szablon w miejscu kursora, dokładając spację tylko tam,
     * gdzie trzeba (nie na początku i nie po spacji/nowej linii).
     * Zwraca {nowyTekst, nowaPozycjaKursora}.
     */
    public static Object[] insertAt(String existing, String template, int cursor) {
        String base = existing == null ? "" : existing;
        String tpl = normalize(template);
        int pos = Math.max(0, Math.min(cursor, base.length()));
        if (tpl.isEmpty()) return new Object[]{base, pos};
        String before = base.substring(0, pos);
        String after = base.substring(pos);
        StringBuilder sb = new StringBuilder(before);
        if (!before.isEmpty()) {
            char last = before.charAt(before.length() - 1);
            if (!Character.isWhitespace(last)) sb.append(' ');
        }
        sb.append(tpl);
        int newCursor = sb.length();
        if (!after.isEmpty() && !Character.isWhitespace(after.charAt(0))) {
            sb.append(' ');
            newCursor = sb.length();
        }
        sb.append(after);
        return new Object[]{sb.toString(), newCursor};
    }
}
