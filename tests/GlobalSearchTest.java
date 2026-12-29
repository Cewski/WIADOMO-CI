package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.List;

/** Testy JVM wyszukiwarki globalnej po wszystkich rozmowach. */
public class GlobalSearchTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        // Dopasowanie bez polskich znaków i wielkości liter
        check("zolw znajduje Żółw", GlobalSearch.matches("Widziałem Żółwia", "zolw"));
        check("ŻÓŁW znajduje zolw", GlobalSearch.matches("zolw bez znaków", "ŻÓŁW"));
        check("brak dopasowania", !GlobalSearch.matches("Kot śpi", "pies"));
        check("puste zapytanie", !GlobalSearch.matches("Kot", "  "));
        check("null tekst", GlobalSearch.firstHit(null, "kot") == null);

        int[] hit = GlobalSearch.firstHit("Cześć, żółw płynie", "ZOLW");
        check("zakres trafienia w oryginale", hit != null
                && "żółw".equals("Cześć, żółw płynie".substring(hit[0], hit[1])));

        // Fragment krótkiego tekstu bez przycinania
        GlobalSearch.Snippet s1 = GlobalSearch.snippet("Krótka wiadomość o żółwiu", 19, 24);
        check("krótki fragment cały",
                s1.text.equals("Krótka wiadomość o żółwiu")
                        && s1.text.substring(s1.start, s1.end).equals("żółwi"));

        // Fragment długiego tekstu: wielokropki i poprawne podświetlenie
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 40; i++) longText.append("słowo ");
        longText.append("ŻÓŁW ");
        for (int i = 0; i < 40; i++) longText.append("inne ");
        String lt = longText.toString();
        int[] lh = GlobalSearch.firstHit(lt, "zolw");
        GlobalSearch.Snippet s2 = GlobalSearch.snippet(lt, lh[0], lh[1]);
        check("długi fragment przycięty", s2.text.length()
                <= GlobalSearch.SNIPPET_LENGTH + 2);
        check("długi fragment ma wielokropki",
                s2.text.startsWith("…") && s2.text.endsWith("…"));
        check("podświetlenie we fragmencie trafia w ŻÓŁW",
                s2.text.substring(s2.start, s2.end).equals("ŻÓŁW"));

        // Nowe linie spłaszczane do jednego wiersza
        GlobalSearch.Snippet s3 = GlobalSearch.snippet("linia1\nlinia2 żółw", 13, 17);
        check("nowe linie jako spacje", !s3.text.contains("\n"));

        // Budowanie wyniku
        GlobalSearch.Result r = GlobalSearch.resultFor(
                5, 99, false, true, 123456L, "Anna", "600100200",
                "Spotkanie w Łodzi o 9", "lodzi");
        check("wynik zbudowany", r != null && r.threadId == 5 && r.msgId == 99
                && r.outgoing && "Anna".equals(r.title));
        check("wynik podświetla Łodzi", r != null
                && r.snippet.substring(r.hlStart, r.hlEnd).equals("Łodzi"));
        check("brak trafienia = brak wyniku", GlobalSearch.resultFor(
                5, 100, false, false, 1L, "Anna", "600", "Cześć", "pies") == null);

        // Kolejność: najnowsze najpierw, duplikaty usunięte, limit 100
        List<GlobalSearch.Result> many = new ArrayList<>();
        for (int i = 0; i < 150; i++) {
            GlobalSearch.Result x = new GlobalSearch.Result();
            x.threadId = 1;
            x.msgId = i + 1;
            x.date = i;
            many.add(x);
        }
        many.add(many.get(149)); // duplikat tej samej wiadomości
        List<GlobalSearch.Result> limited = GlobalSearch.sortAndLimit(many);
        check("limit wyników", limited.size() == GlobalSearch.MAX_RESULTS);
        check("najnowsze najpierw", limited.get(0).date == 149
                && limited.get(1).date == 148);
        check("pusta lista", GlobalSearch.sortAndLimit(null).isEmpty());

        // MMS i SMS o tym samym id to różne wyniki
        GlobalSearch.Result sms = new GlobalSearch.Result();
        sms.threadId = 1; sms.msgId = 7; sms.isMms = false; sms.date = 10;
        GlobalSearch.Result mms = new GlobalSearch.Result();
        mms.threadId = 1; mms.msgId = 7; mms.isMms = true; mms.date = 20;
        check("SMS i MMS rozróżniane",
                GlobalSearch.sortAndLimit(java.util.Arrays.asList(sms, mms)).size() == 2);

        System.out.println("GlobalSearchTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
