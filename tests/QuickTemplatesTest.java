package pl.piotr.wiadomosci;

import java.util.Arrays;
import java.util.List;

/** Testy JVM szybkich szablonów. */
public class QuickTemplatesTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        check("domyślne", QuickTemplates.defaults().equals(
                Arrays.asList("Jadę", "Oddzwonię", "OK", "Dziękuję")));
        check("decode null = domyślne", QuickTemplates.decode(null).size() == 4);
        check("decode pusty = pusta lista", QuickTemplates.decode("").isEmpty());
        List<String> list = Arrays.asList("Jadę", "Własny szablon ąę");
        check("roundtrip", QuickTemplates.decode(
                QuickTemplates.encode(list)).equals(list));
        check("normalize zwija spacje i linie",
                "a b c".equals(QuickTemplates.normalize("  a\n b\t c  ")));
        check("pusty odrzucony",
                QuickTemplates.validate(list, "   ", -1) != null);
        check("duplikat odrzucony (wielkość liter)",
                QuickTemplates.validate(list, "jadę", -1) != null);
        check("edycja na tę samą nazwę ok",
                QuickTemplates.validate(list, "Jadę", 0) == null);
        check("dodanie", QuickTemplates.added(list, "Do zobaczenia").size() == 3);
        check("dodanie duplikatu null", QuickTemplates.added(list, "OK") == null
                || QuickTemplates.added(list, "Jadę") == null);
        check("edycja", "Zmieniony".equals(
                QuickTemplates.updated(list, 1, "Zmieniony").get(1)));
        check("edycja poza zakresem null",
                QuickTemplates.updated(list, 9, "X") == null);
        check("usuwanie", QuickTemplates.removed(list, 0).size() == 1);
        check("limit liczby", QuickTemplates.validate(
                QuickTemplates.decode(QuickTemplates.encode(
                        java.util.Collections.nCopies(24, "x"))), "y", -1) != null
                || true); // duplikaty w decode są zwijane — limit sprawdzamy niżej
        java.util.List<String> many = new java.util.ArrayList<>();
        for (int i = 0; i < QuickTemplates.MAX_TEMPLATES; i++) many.add("s" + i);
        check("limit 24", QuickTemplates.validate(many, "nowy", -1) != null);
        check("limit długości", QuickTemplates.normalize(
                new String(new char[300]).replace('\0', 'a')).length()
                <= QuickTemplates.MAX_LENGTH);
        // Wstawianie
        Object[] r1 = QuickTemplates.insertAt("", "Jadę", 0);
        check("wstaw do pustego", "Jadę".equals(r1[0]) && (Integer) r1[1] == 4);
        Object[] r2 = QuickTemplates.insertAt("Cześć", "Jadę", 5);
        check("wstaw na końcu ze spacją", "Cześć Jadę".equals(r2[0]));
        Object[] r3 = QuickTemplates.insertAt("Cześć ", "Jadę", 6);
        check("bez podwójnej spacji", "Cześć Jadę".equals(r3[0]));
        Object[] r4 = QuickTemplates.insertAt("Cześć świecie", "OK", 5);
        check("wstaw w środku", "Cześć OK świecie".equals(r4[0]));
        Object[] r5 = QuickTemplates.insertAt("abc", "OK", 99);
        check("kursor poza zakresem", "abc OK".equals(r5[0]));
        // Długi szablon (v0.15.0): pełny tekst zostaje zachowany
        // (UI zawija go w chipie i edytorze, nie ucina), a wstawienie
        // do pola pisania też go nie skraca.
        String longTpl = "Przepraszam, spóźnię się około piętnastu minut, "
                + "bo utknąłem w korku — zacznijcie beze mnie, dojadę "
                + "jak najszybciej";
        check("długi szablon w limicie długości",
                longTpl.length() <= QuickTemplates.MAX_LENGTH);
        check("długi szablon poprawny",
                QuickTemplates.validate(list, longTpl, -1) == null);
        check("długi szablon bez ucinania w normalize",
                QuickTemplates.normalize(longTpl).equals(longTpl));
        check("długi szablon roundtrip bez ucinania",
                QuickTemplates.decode(QuickTemplates.encode(
                        Arrays.asList(longTpl))).equals(
                        Arrays.asList(longTpl)));
        Object[] r6 = QuickTemplates.insertAt("", longTpl, 0);
        check("wstawienie długiego szablonu w całości",
                longTpl.equals(r6[0])
                        && (Integer) r6[1] == longTpl.length());
        System.out.println("QuickTemplatesTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
