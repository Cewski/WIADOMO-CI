package pl.piotr.wiadomosci;

import java.util.List;

/** Testy JVM filtra spamu: słowa kluczowe i nieznani nadawcy (v0.17.0). */
public class SpamLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        // Parsowanie listy: linie, przecinki, duplikaty, puste wpisy.
        List<String> kw = SpamLogic.parseKeywords("kryptowaluty\nWYGRAŁEŚ, pożyczka;;\n\nkryptowaluty");
        check("parse: 3 unikalne słowa", kw.size() == 3);
        check("parse: normalizacja polskich znaków", kw.contains("wygrales"));
        check("parse: pusta lista", SpamLogic.parseKeywords("").isEmpty()
                && SpamLogic.parseKeywords(null).isEmpty()
                && SpamLogic.parseKeywords(" \n , ; ").isEmpty());

        // Dopasowanie treści bez względu na wielkość liter i diakrytyki.
        check("słowo w treści", SpamLogic.matchesKeyword(
                "Gratulacje! WYGRAŁEŚ nagrodę, kliknij link", kw));
        check("słowo bez diakrytyków w treści", SpamLogic.matchesKeyword(
                "wygrales iPhone", kw));
        check("brak słowa", !SpamLogic.matchesKeyword("Cześć, do zobaczenia", kw));
        check("pusta treść", !SpamLogic.matchesKeyword("", kw)
                && !SpamLogic.matchesKeyword(null, kw));
        check("pusta lista słów", !SpamLogic.matchesKeyword("kryptowaluty",
                SpamLogic.parseKeywords("")));

        // Decyzja: słowo kluczowe działa dla każdego nadawcy.
        check("spam: słowo, znany nadawca",
                SpamLogic.isSpam("inwestuj w kryptowaluty", kw, false, true));
        check("spam: słowo, nieznany nadawca",
                SpamLogic.isSpam("inwestuj w kryptowaluty", kw, true, false));
        // Nieznany nadawca tylko przy włączonej opcji.
        check("spam: nieznany przy włączonej opcji",
                SpamLogic.isSpam("Dzień dobry", kw, true, false));
        check("nie spam: nieznany przy wyłączonej opcji",
                !SpamLogic.isSpam("Dzień dobry", kw, false, false));
        check("nie spam: znany nadawca, czysta treść",
                !SpamLogic.isSpam("Dzień dobry", kw, true, true));
        // Domyślnie wyłączony filtr: nic nie jest spamem.
        check("nie spam: filtr domyślny",
                !SpamLogic.isSpam("cokolwiek", SpamLogic.parseKeywords(""),
                        false, false));

        // Widok Spam w stanach rozmów.
        int mask = ThreadStateLogic.withFlag(0, ThreadStateLogic.SPAM, true);
        check("spam: widoczny tylko w widoku Spam",
                ThreadStateLogic.visibleIn(mask, ThreadStateLogic.VIEW_SPAM)
                        && !ThreadStateLogic.visibleIn(mask, ThreadStateLogic.VIEW_MAIN)
                        && !ThreadStateLogic.visibleIn(mask, ThreadStateLogic.VIEW_ARCHIVED)
                        && !ThreadStateLogic.visibleIn(mask, ThreadStateLogic.VIEW_BLOCKED));
        check("spam: bez powiadomienia", !ThreadStateLogic.shouldNotify(mask));
        int restored = ThreadStateLogic.withFlag(mask, ThreadStateLogic.SPAM, false);
        check("nie spam: wraca na listę i powiadamia",
                ThreadStateLogic.visibleIn(restored, ThreadStateLogic.VIEW_MAIN)
                        && ThreadStateLogic.shouldNotify(restored));
        // Serializacja zachowuje flagę SPAM.
        java.util.Map<String, Integer> map = new java.util.LinkedHashMap<>();
        map.put("600100200", mask);
        check("spam: serializacja",
                ThreadStateLogic.decode(ThreadStateLogic.encode(map))
                        .get("600100200") == mask);

        System.out.println("SpamLogicTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
