package pl.piotr.wiadomosci;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Czysta logika funkcji v0.22.0 (inspiracje: Google Messages,
 * SMS Organizer, Textra, QKSMS, Signal, Pulse — mechanizmy,
 * własna implementacja, bez kodu GPL/AGPL). Bez zależności od
 * Androida — testowalna na JVM (tests/FeaturesLogicTest.java).
 * Kategorie listy, filtry wyszukiwania i gwiazdki usunięte
 * 30.12.2026 decyzją Cewskiego; wykrywanie promocji zostało tylko
 * na potrzeby auto-czyszczenia, a wykrywanie linków — ostrzeżenia
 * o linku od nieznanego nadawcy.
 */
public final class FeaturesLogic {
    private FeaturesLogic() {}

    // ------------------------------------------------------------------
    // Kody OTP
    // ------------------------------------------------------------------

    private static final Pattern OTP_CONTEXT = Pattern.compile(
            "(?i)(kod|code|otp|blik|haslo|hasło|weryfik|autoryz|logowan|"
                    + "potwierdzen|jednorazow|pin\\b|token)");
    private static final Pattern OTP_NUMBER = Pattern.compile(
            "(?<![0-9])([0-9]{4,8})(?![0-9])");
    private static final Pattern OTP_SPLIT = Pattern.compile(
            "(?<![0-9])([0-9]{3})[ \\-]([0-9]{3})(?![0-9])");

    /**
     * Wykrywa kod jednorazowy (4–8 cyfr) w wiadomości z kontekstem
     * kodu (kod/BLIK/weryfikacja…). Zwraca sam kod albo null.
     * Bez kontekstu nie zgadujemy — numery telefonów, kwoty i daty
     * nie są kodami.
     */
    public static String extractOtp(String text) {
        if (text == null || text.isEmpty()) return null;
        if (!OTP_CONTEXT.matcher(text).find()) return null;
        Matcher split = OTP_SPLIT.matcher(text);
        if (split.find()) return split.group(1) + split.group(2);
        Matcher m = OTP_NUMBER.matcher(text);
        String best = null;
        while (m.find()) {
            String code = m.group(1);
            // Rok (19xx/20xx) przy braku innych kandydatów pomijamy.
            if (code.length() == 4 && (code.startsWith("19")
                    || code.startsWith("20"))) {
                if (best == null) best = code;
                continue;
            }
            return code;
        }
        return best;
    }

    public static boolean isOtpMessage(String text) {
        return extractOtp(text) != null;
    }

    /** Czy wiadomość z kodem kwalifikuje się do auto-usunięcia. */
    public static boolean otpExpired(String text, long dateMs, long nowMs,
                                     int afterDays) {
        if (afterDays <= 0 || dateMs <= 0) return false;
        if (!isOtpMessage(text)) return false;
        return nowMs - dateMs >= afterDays * 24L * 60 * 60 * 1000;
    }

    // ------------------------------------------------------------------
    // Promocje (tylko auto-czyszczenie; chipy kategorii usunięte)
    // ------------------------------------------------------------------

    private static final String[] PROMO_WORDS = {
            "promocj", "rabat", "wyprzedaz", "wyprzedaż", "kup teraz",
            "-50%", "-30%", "-20%", "gratis", "oferta specjalna",
            "tylko dzis", "tylko dziś", "ostatnia szansa", "newsletter",
            "rezygnacja", "wypisz sie", "wypisz się", "stop sms"};

    private static boolean containsAny(String text, String[] words) {
        if (text == null) return false;
        String t = text.toLowerCase(Locale.ROOT);
        for (String w : words) {
            if (t.contains(w)) return true;
        }
        return false;
    }

    /** Czy podgląd rozmowy wygląda na promocję (auto-czyszczenie). */
    public static boolean isPromoSnippet(String snippet) {
        return containsAny(snippet, PROMO_WORDS);
    }

    // ------------------------------------------------------------------
    // Reakcje iOS (Tapback) jako osobny SMS
    // ------------------------------------------------------------------

    public static final class Reaction {
        public final String emoji;
        public final String quoted;
        public Reaction(String emoji, String quoted) {
            this.emoji = emoji;
            this.quoted = quoted;
        }
    }

    private static final String[][] REACTION_VERBS = {
            {"❤️", "polubil", "polubiła", "polubil(a)", "loved", "loved an"},
            {"👍", "polubil kciuk", "liked", "thumbs up"},
            {"👎", "nie polubil", "disliked"},
            {"😂", "rozsmieszylo", "rozśmieszyło", "laughed at", "haha"},
            {"‼️", "podkreslil", "podkreślił", "emphasized"},
            {"❓", "zapytanie", "questioned"},
    };

    private static String fold(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.ROOT);
        t = t.replace('ą', 'a').replace('ć', 'c').replace('ę', 'e')
                .replace('ł', 'l').replace('ń', 'n').replace('ó', 'o')
                .replace('ś', 's').replace('ź', 'z').replace('ż', 'z');
        return t;
    }

    /**
     * Rozpoznaje SMS-reakcję z iPhone'a, np.
     * „Polubił(a) „Cześć””, „Loved “Hello””, „Laughed at „…””.
     * Zwraca emoji + cytowany fragment albo null.
     */
    public static Reaction parseIosReaction(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        if (trimmed.length() < 8 || trimmed.length() > 600) return null;
        // Cytat w cudzysłowach typograficznych albo prostych.
        int open = -1;
        char[] opens = {'„', '“', '"', '«'};
        char[] closes = {'”', '“', '"', '»'};
        int close = -1;
        for (int i = 0; i < opens.length && open < 0; i++) {
            int idx = trimmed.indexOf(opens[i]);
            if (idx >= 0 && idx <= 40) {
                int end = trimmed.lastIndexOf(closes[i] == '“' ? '”' : closes[i]);
                if (end > idx) { open = idx; close = end; }
            }
        }
        if (open < 0) return null;
        String head = fold(trimmed.substring(0, open)).trim();
        String quoted = trimmed.substring(open + 1, close).trim();
        if (quoted.isEmpty()) return null;
        // Kolejność ma znaczenie: „nie polubil” przed „polubil”,
        // „polubil kciuk” przed samym „polubil”.
        String[][] ordered = {
                REACTION_VERBS[2], REACTION_VERBS[1], REACTION_VERBS[0],
                REACTION_VERBS[3], REACTION_VERBS[4], REACTION_VERBS[5]};
        for (String[] row : ordered) {
            for (int i = 1; i < row.length; i++) {
                String verb = fold(row[i]);
                if (head.equals(verb) || head.startsWith(verb + " ")
                        || head.startsWith(verb + "(")) {
                    return new Reaction(row[0], quoted);
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Cytowana odpowiedź
    // ------------------------------------------------------------------

    /** Format cytatu w SMS: „> fragment” + nowa linia (działa wszędzie). */
    public static String quoteText(String original) {
        if (original == null) return "";
        String flat = original.trim().replaceAll("\\s+", " ");
        if (flat.length() > 120) flat = flat.substring(0, 117) + "…";
        return "> " + flat + "\n";
    }

    // ------------------------------------------------------------------
    // Linki (ostrzeżenie o linku od nieznanego nadawcy)
    // ------------------------------------------------------------------

    // Jedno źródło wykrywania linków: LinkMeta (http/https/www,
    // gołe domeny, e-maile, telefony). Ostrzeżenie dotyczy linków WWW.
    public static boolean hasLink(String text) {
        if (text == null) return false;
        for (LinkMeta.Found f : LinkMeta.findLinks(text)) {
            if (f.href.startsWith("http")) return true;
        }
        return false;
    }

    /** Domena pierwszego linku w tekście albo pusty napis. */
    public static String firstLinkDomain(String text) {
        if (text == null) return "";
        for (LinkMeta.Found f : LinkMeta.findLinks(text)) {
            if (f.href.startsWith("http")) return LinkMeta.domainOf(f.href);
        }
        return "";
    }

    // ------------------------------------------------------------------
    // Auto-odpowiedź i auto-czyszczenie
    // ------------------------------------------------------------------

    /** Czy adres wygląda na zwykły numer (auto-odpowiedź tylko do ludzi). */
    public static boolean isPlainNumber(String address) {
        if (address == null) return false;
        String a = address.replaceAll("[\\s\\-()]", "");
        return a.matches("\\+?[0-9]{9,15}");
    }

    /**
     * Decyzja auto-odpowiedzi: włączona, zwykły numer, nie spam/
     * zablokowana, minął odstęp od ostatniej auto-odpowiedzi do
     * tego nadawcy (ochrona przed pętlą i kosztami).
     */
    public static boolean shouldAutoReply(boolean enabled, String address,
                                          boolean spamOrBlocked,
                                          long lastReplyMs, long nowMs,
                                          int minGapHours) {
        if (!enabled || spamOrBlocked) return false;
        if (!isPlainNumber(address)) return false;
        if (lastReplyMs <= 0) return true;
        long gap = Math.max(1, minGapHours) * 60L * 60 * 1000;
        return nowMs - lastReplyMs >= gap;
    }

    /** Czy rozmowa promocyjna/spam kwalifikuje się do auto-czyszczenia. */
    public static boolean cleanupEligible(boolean promo, boolean spam,
                                          long lastDateMs, long nowMs,
                                          int afterDays) {
        if (afterDays <= 0 || lastDateMs <= 0) return false;
        if (!spam && !promo) return false;
        return nowMs - lastDateMs >= afterDays * 24L * 60 * 60 * 1000;
    }
}
