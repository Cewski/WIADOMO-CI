package pl.piotr.wiadomosci;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Czysta logika filtra spamu (v0.17.0) — własna implementacja
 * mechanizmu znanego z Fossify Messages (bez kopiowania kodu GPL):
 * słowa kluczowe w treści oraz nieznani nadawcy. Wynik to kwarantanna
 * (widok „Spam”), nigdy kasowanie bez śladu. Bez zależności od
 * Androida — testowalna na JVM (tests/SpamLogicTest.java).
 */
public final class SpamLogic {
    private SpamLogic() {}

    /** Maks. liczba słów kluczowych i długość jednego (ochrona ustawień). */
    public static final int MAX_KEYWORDS = 100;
    public static final int MAX_KEYWORD_LENGTH = 80;

    /** Parsuje listę słów kluczowych: jedno w linii albo po przecinku. */
    public static List<String> parseKeywords(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String part : raw.split("[\\n,;]+")) {
            String k = part.trim();
            if (k.isEmpty()) continue;
            if (k.length() > MAX_KEYWORD_LENGTH) {
                k = k.substring(0, MAX_KEYWORD_LENGTH).trim();
            }
            String norm = normalize(k);
            if (!norm.isEmpty() && !out.contains(norm)) out.add(norm);
            if (out.size() >= MAX_KEYWORDS) break;
        }
        return out;
    }

    /** Normalizacja do porównań: małe litery, bez polskich znaków. */
    public static String normalize(String s) {
        if (s == null) return "";
        String lower = s.toLowerCase(Locale.ROOT)
                .replace('ł', 'l').replace('đ', 'd');
        String decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{M}+", "")
                .replaceAll("\\s+", " ").trim();
    }

    /** Czy treść zawiera którekolwiek słowo kluczowe (po normalizacji). */
    public static boolean matchesKeyword(String body, List<String> keywords) {
        if (body == null || keywords == null || keywords.isEmpty()) return false;
        String normBody = normalize(body);
        if (normBody.isEmpty()) return false;
        for (String k : keywords) {
            if (k != null && !k.isEmpty() && normBody.contains(k)) return true;
        }
        return false;
    }

    /**
     * Decyzja filtra: spam, gdy treść pasuje do słowa kluczowego albo
     * (przy włączonej opcji) nadawca jest nieznany — spoza kontaktów
     * i bez dotychczasowej rozmowy. Nadawca znany z kontaktów nigdy
     * nie trafia do spamu za samą nieznajomość, ale słowo kluczowe
     * działa dla każdego (świadomy wybór użytkownika).
     */
    public static boolean isSpam(String body, List<String> keywords,
                                 boolean blockUnknown, boolean knownSender) {
        if (matchesKeyword(body, keywords)) return true;
        return blockUnknown && !knownSender;
    }
}
