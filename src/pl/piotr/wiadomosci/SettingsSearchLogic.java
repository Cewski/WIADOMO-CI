package pl.piotr.wiadomosci;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Czysta logika wyszukiwarki ustawień (v0.18.0): dopasowanie zapytania
 * do nazwy/opisu opcji bez względu na wielkość liter i polskie znaki
 * („powiadomienia” znajduje „Powiadomienia”, „lacznosc” — „łączność”).
 * Testowalna na JVM.
 */
public final class SettingsSearchLogic {
    private SettingsSearchLogic() {}

    /** Normalizacja: małe litery, bez znaków diakrytycznych, ł→l. */
    public static String normalize(String s) {
        if (s == null) return "";
        String lower = s.toLowerCase(Locale.ROOT).replace('ł', 'l');
        String decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{Mn}+", "").trim();
    }

    /**
     * Czy opcja pasuje do zapytania: każde słowo zapytania musi
     * występować w znormalizowanej nazwie/opisie. Puste zapytanie
     * pasuje do wszystkiego.
     */
    public static boolean matches(String query, String haystack) {
        String q = normalize(query);
        if (q.isEmpty()) return true;
        String h = normalize(haystack);
        for (String word : q.split("\\s+")) {
            if (!word.isEmpty() && !h.contains(word)) return false;
        }
        return true;
    }
}
