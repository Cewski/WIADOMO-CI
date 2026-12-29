package pl.piotr.wiadomosci;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Czysta logika podpowiedzi odbiorcy: normalizacja numerów, składanie
 * polskich znaków diakrytycznych, deduplikacja i sortowanie propozycji.
 * Bez zależności od Androida — testowalna na JVM (tests/RecipientSearchTest.java).
 */
public final class RecipientSearch {
    private RecipientSearch() {}

    public static final class Candidate {
        public String name;       // nazwa kontaktu albo numer
        public String number;     // numer do wysyłki (jak w kontaktach/wątku)
        public boolean recent;    // jest w historii rozmów
        public long lastDate;     // data ostatniej rozmowy (ms), 0 gdy brak
        public boolean fromContacts;

        public Candidate(String name, String number, boolean recent,
                         long lastDate, boolean fromContacts) {
            this.name = name == null ? "" : name.trim();
            this.number = number == null ? "" : number.trim();
            this.recent = recent;
            this.lastDate = lastDate;
            this.fromContacts = fromContacts;
            if (this.name.isEmpty()) this.name = this.number;
        }
    }

    /**
     * Klucz deduplikacji numeru: same cyfry, polski prefiks +48/0048
     * sprowadzony do numeru krajowego. Nadawcy alfanumeryczni (np. „PZU”)
     * porównywani po złożonej nazwie.
     */
    public static String numberKey(String number) {
        if (number == null) return "";
        String digits = number.replaceAll("[^0-9]", "");
        if (digits.length() >= 6) {
            if (digits.startsWith("0048") && digits.length() == 13) {
                digits = digits.substring(4);
            } else if (digits.startsWith("48") && digits.length() == 11) {
                digits = digits.substring(2);
            }
            return "n:" + digits;
        }
        return "a:" + fold(number.trim());
    }

    /** Małe litery bez znaków diakrytycznych: „Żółwik” -> „zolwik”, „Ł” -> „l”. */
    public static String fold(String s) {
        if (s == null) return "";
        String lower = s.toLowerCase(Locale.ROOT)
                .replace('ł', 'l').replace('đ', 'd').replace('ø', 'o');
        String decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{Mn}+", "");
    }

    /** Same cyfry zapytania (do dopasowania po numerze). */
    public static String digitsOf(String s) {
        return s == null ? "" : s.replaceAll("[^0-9]", "");
    }

    /**
     * Łączy kandydatów z kontaktów i historii rozmów, deduplikując po numerze.
     * Nazwa z kontaktów ma pierwszeństwo, flaga „ostatnia rozmowa” i data
     * zachowywane z historii.
     */
    public static List<Candidate> merge(List<Candidate> all) {
        Map<String, Candidate> byKey = new LinkedHashMap<>();
        for (Candidate c : all) {
            if (c == null || c.number.isEmpty()) continue;
            String key = numberKey(c.number);
            Candidate existing = byKey.get(key);
            if (existing == null) {
                byKey.put(key, new Candidate(c.name, c.number, c.recent,
                        c.lastDate, c.fromContacts));
            } else {
                if (c.fromContacts && !existing.fromContacts) {
                    existing.name = c.name;
                    existing.number = c.number;
                    existing.fromContacts = true;
                } else if (existing.name.equals(existing.number)
                        && !c.name.equals(c.number)) {
                    existing.name = c.name;
                }
                if (c.recent) {
                    existing.recent = true;
                    existing.lastDate = Math.max(existing.lastDate, c.lastDate);
                }
            }
        }
        return new ArrayList<>(byKey.values());
    }

    /**
     * Filtruje i sortuje propozycje dla zapytania.
     * Puste zapytanie: ostatnie rozmowy (najnowsze najpierw).
     * Kolejność: dopasowanie od początku nazwy/numeru, potem ostatnie
     * rozmowy, potem alfabetycznie.
     */
    public static List<Candidate> suggest(List<Candidate> candidates,
                                          String query, int limit) {
        String q = query == null ? "" : query.trim();
        List<Candidate> result = new ArrayList<>();
        if (q.isEmpty()) {
            for (Candidate c : candidates) if (c.recent) result.add(c);
            Collections.sort(result, new Comparator<Candidate>() {
                @Override public int compare(Candidate a, Candidate b) {
                    int byDate = Long.compare(b.lastDate, a.lastDate);
                    if (byDate != 0) return byDate;
                    return fold(a.name).compareTo(fold(b.name));
                }
            });
        } else {
            final String foldedQ = fold(q);
            final String digitsQ = digitsOf(q);
            final Map<Candidate, Integer> score = new LinkedHashMap<>();
            for (Candidate c : candidates) {
                int s = score(c, foldedQ, digitsQ);
                if (s >= 0) {
                    score.put(c, s);
                    result.add(c);
                }
            }
            Collections.sort(result, new Comparator<Candidate>() {
                @Override public int compare(Candidate a, Candidate b) {
                    int byScore = Integer.compare(score.get(a), score.get(b));
                    if (byScore != 0) return byScore;
                    if (a.recent != b.recent) return a.recent ? -1 : 1;
                    int byDate = Long.compare(b.lastDate, a.lastDate);
                    if (byDate != 0) return byDate;
                    return fold(a.name).compareTo(fold(b.name));
                }
            });
        }
        if (result.size() > limit) return new ArrayList<>(result.subList(0, limit));
        return result;
    }

    /** Niższy wynik = lepsze dopasowanie; -1 = brak dopasowania. */
    static int score(Candidate c, String foldedQ, String digitsQ) {
        String foldedName = fold(c.name);
        // Dopasowanie od początku nazwy albo od początku dowolnego słowa nazwy.
        if (foldedName.startsWith(foldedQ)) return 0;
        for (String word : foldedName.split("[^a-z0-9]+")) {
            if (!word.isEmpty() && word.startsWith(foldedQ)) return 1;
        }
        if (digitsQ.length() >= 2) {
            String keyDigits = numberKey(c.number);
            String numDigits = keyDigits.startsWith("n:")
                    ? keyDigits.substring(2) : digitsOf(c.number);
            String qDigits = digitsQ;
            if (qDigits.startsWith("0048") && qDigits.length() > 4) {
                qDigits = qDigits.substring(4);
            } else if (qDigits.startsWith("48") && qDigits.length() > 2
                    && numDigits.length() == 9) {
                // „48511…” ma pasować do numeru krajowego „511…”.
                if (numDigits.startsWith(qDigits.substring(2))) return 0;
            }
            if (numDigits.startsWith(qDigits)) return 0;
            if (numDigits.contains(qDigits)) return 2;
        }
        if (foldedName.contains(foldedQ)) return 3;
        if (fold(c.number).contains(foldedQ)) return 4;
        return -1;
    }

    /**
     * Ostatnie rozmowy do listy wyboru odbiorcy (v0.14.3): najnowsze
     * najpierw, z limitem — ekran „Nowa wiadomość” pokazuje je od razu,
     * bez pustego formularza.
     */
    public static List<Candidate> recentList(List<Candidate> candidates,
                                             int limit) {
        return suggest(candidates, "", limit);
    }

    /**
     * Kontakty telefonu do listy wyboru odbiorcy: alfabetycznie
     * (bez znaków diakrytycznych), bez osób już pokazanych w ostatnich
     * rozmowach (bez duplikatów), z limitem renderowania — dłuższą
     * książkę zawęża wyszukiwarka.
     */
    public static List<Candidate> contactList(List<Candidate> candidates,
                                              int limit) {
        List<Candidate> result = new ArrayList<>();
        if (candidates != null) {
            for (Candidate c : candidates) {
                if (c != null && c.fromContacts && !c.recent) result.add(c);
            }
        }
        Collections.sort(result, new Comparator<Candidate>() {
            @Override public int compare(Candidate a, Candidate b) {
                int byName = fold(a.name).compareTo(fold(b.name));
                if (byName != 0) return byName;
                return a.number.compareTo(b.number);
            }
        });
        if (limit >= 0 && result.size() > limit) {
            return new ArrayList<>(result.subList(0, limit));
        }
        return result;
    }

    /** Ile kontaktów jest poza ostatnimi rozmowami (do komunikatu o limicie). */
    public static int contactCount(List<Candidate> candidates) {
        int count = 0;
        if (candidates != null) {
            for (Candidate c : candidates) {
                if (c != null && c.fromContacts && !c.recent) count++;
            }
        }
        return count;
    }

    /**
     * Numer wpisany ręcznie w wyszukiwarce odbiorcy albo null, gdy wpis
     * nie wygląda na numer (wtedy działa tylko wybór z listy).
     */
    public static String manualNumber(String query) {
        if (query == null) return null;
        String t = query.trim();
        return looksLikeNumber(t) ? t : null;
    }

    /** Czy wpis wygląda na numer telefonu (można wysłać bez wyboru z listy). */
    public static boolean looksLikeNumber(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.isEmpty()) return false;
        String digits = digitsOf(t);
        if (digits.length() < 3) {
            // Krótkie numery firmowe/usługowe też bywają odbiorcami.
            return t.matches("\\+?[0-9][0-9\\s\\-()]*");
        }
        return t.matches("\\+?[0-9][0-9\\s\\-()]*");
    }
}
