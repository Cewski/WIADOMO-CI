package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Testy JVM logiki podpowiedzi odbiorcy. Uruchomienie: patrz README. */
public class RecipientSearchTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    private static RecipientSearch.Candidate c(String name, String number,
                                                 boolean recent, long date,
                                                 boolean contacts) {
        return new RecipientSearch.Candidate(name, number, recent, date, contacts);
    }

    public static void main(String[] args) {
        // Składanie diakrytyków
        check("fold Żółwik", RecipientSearch.fold("Żółwik").equals("zolwik"));
        check("fold Łódź", RecipientSearch.fold("Łódź").equals("lodz"));
        check("fold ĄĘŚĆ", RecipientSearch.fold("ĄĘŚĆ").equals("aesc"));

        // Klucz numeru: +48 / 0048 / spacje / myślniki = ten sam numer
        String k = RecipientSearch.numberKey("600 100 200");
        check("key +48", k.equals(RecipientSearch.numberKey("+48 600-100-200")));
        check("key 0048", k.equals(RecipientSearch.numberKey("0048600100200")));
        check("key inny numer", !k.equals(RecipientSearch.numberKey("600100201")));
        check("key nadawca firmowy",
                RecipientSearch.numberKey("PZU").equals(RecipientSearch.numberKey("pzu")));

        // Deduplikacja: kontakt + historia = jeden wpis z nazwą i flagą recent
        List<RecipientSearch.Candidate> merged = RecipientSearch.merge(Arrays.asList(
                c("+48600100200", "+48600100200", true, 1000, false),
                c("Anna", "600 100 200", false, 0, true),
                c("Marek", "600300400", true, 2000, false),
                c("Marek", "+48 600 300 400", false, 0, true)));
        check("merge rozmiar", merged.size() == 2);
        RecipientSearch.Candidate first = merged.get(0);
        check("merge nazwa z kontaktów", first.name.equals("Anna"));
        check("merge recent zachowane", first.recent && first.lastDate == 1000);

        List<RecipientSearch.Candidate> pool = RecipientSearch.merge(Arrays.asList(
                c("Żółwik Anna", "600100200", false, 0, true),
                c("Anna Kowalska", "600100201", true, 5000, false),
                c("Jan Żółty", "600100200", true, 9000, true),
                c("PZU", "PZU", true, 7000, false),
                c("Babcia", "600300400", false, 0, true)));

        // Wyszukiwanie bez diakrytyków
        List<RecipientSearch.Candidate> r = RecipientSearch.suggest(pool, "zol", 20);
        check("zol znajduje Żółwik i Żółty", r.size() == 2);
        check("zol: początek nazwy przed słowem",
                r.get(0).name.equals("Żółwik Anna") && r.get(1).name.equals("Jan Żółty"));

        // Dopasowanie po numerze, także z prefiksem 48
        r = RecipientSearch.suggest(pool, "511", 20);
        check("511 znajduje Jana", r.size() == 1 && r.get(0).name.equals("Jan Żółty"));
        r = RecipientSearch.suggest(pool, "48511", 20);
        check("48511 znajduje Jana", r.size() == 1);
        r = RecipientSearch.suggest(pool, "11 485", 20);
        check("fragment numeru", r.size() == 1);

        // Sortowanie: początek nazwy, potem ostatnie rozmowy
        r = RecipientSearch.suggest(pool, "anna", 20);
        check("anna: dwie propozycje", r.size() == 2);
        check("anna: początek nazwy pierwszy", r.get(0).name.equals("Anna Kowalska"));

        // Puste zapytanie: tylko ostatnie rozmowy, najnowsze najpierw
        r = RecipientSearch.suggest(pool, "", 20);
        check("puste: 3 ostatnie rozmowy", r.size() == 3);
        check("puste: najnowsza pierwsza", r.get(0).name.equals("Jan Żółty"));
        check("puste: limit", RecipientSearch.suggest(pool, "", 2).size() == 2);

        // Brak dopasowania
        check("brak dopasowania", RecipientSearch.suggest(pool, "xyzqq", 20).isEmpty());

        // looksLikeNumber
        check("numer z +48", RecipientSearch.looksLikeNumber("+48 600 100 200"));
        check("nazwa to nie numer", !RecipientSearch.looksLikeNumber("Anna"));
        check("pusty to nie numer", !RecipientSearch.looksLikeNumber(""));

        // Duża lista: limit działa
        List<RecipientSearch.Candidate> many = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            many.add(c("Kontakt " + i, "6000000" + (10 + i), false, 0, true));
        }
        check("limit 20", RecipientSearch.suggest(many, "kontakt", 20).size() == 20);

        // Lista wyboru odbiorcy (v0.14.3): ostatnie + kontakty osobno,
        // bez duplikatów, kontakty alfabetycznie (też bez diakrytyków).
        List<RecipientSearch.Candidate> browse = RecipientSearch.merge(
                Arrays.asList(
                        c("Żaneta", "600100300", false, 0, true),
                        c("Anna Kowalska", "600100201", true, 5000, true),
                        c("Babcia", "600300400", false, 0, true),
                        c("Jan Żółty", "600100200", true, 9000, true),
                        c("PZU", "PZU", true, 7000, false)));
        List<RecipientSearch.Candidate> recents =
                RecipientSearch.recentList(browse, 30);
        check("ostatnie: 3 rozmowy", recents.size() == 3);
        check("ostatnie: najnowsza pierwsza",
                recents.get(0).name.equals("Jan Żółty"));
        List<RecipientSearch.Candidate> contacts =
                RecipientSearch.contactList(browse, 100);
        check("kontakty: bez ostatnich rozmów", contacts.size() == 2);
        check("kontakty: alfabetycznie",
                contacts.get(0).name.equals("Babcia")
                        && contacts.get(1).name.equals("Żaneta"));
        check("kontakty: limit renderowania",
                RecipientSearch.contactList(browse, 1).size() == 1);
        check("kontakty: liczba całkowita",
                RecipientSearch.contactCount(browse) == 2);
        check("kontakty: pusta lista",
                RecipientSearch.contactList(null, 100).isEmpty()
                        && RecipientSearch.contactCount(null) == 0);

        // Ręczny numer z wyszukiwarki.
        check("ręczny numer +48",
                "+48 600 100 200".equals(
                        RecipientSearch.manualNumber(" +48 600 100 200 ")));
        check("ręczny numer krótki",
                "123".equals(RecipientSearch.manualNumber("123")));
        check("nazwa to nie ręczny numer",
                RecipientSearch.manualNumber("Anna") == null);
        check("pusty wpis to nie ręczny numer",
                RecipientSearch.manualNumber("  ") == null
                        && RecipientSearch.manualNumber(null) == null);

        System.out.println("RecipientSearchTest: " + passed + " OK, " + failed + " FAIL");
        if (failed > 0) System.exit(1);
    }
}
