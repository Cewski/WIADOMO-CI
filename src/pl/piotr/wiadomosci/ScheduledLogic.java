package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/**
 * Czysta logika wysyłki z opóźnieniem i wiadomości zaplanowanych.
 * Bez zależności od Androida — testowalna na JVM
 * (tests/ScheduledLogicTest.java). Zapis na telefonie, alarmy
 * i samą wysyłkę obsługuje ScheduledMessages.
 *
 * Serializacja: jeden wpis na linię, pola rozdzielone tabulatorem,
 * znaki specjalne escapowane ukośnikiem (\\, \t, \n, \r) — treść
 * wiadomości może zawierać dowolne znaki, w tym polskie.
 * Pola: id, when, created, address, title, body oraz (od v0.14.0)
 * state, claimAt, finishedAt, msgId, error. Stare linie bez pól
 * stanu wczytują się jako oczekujące (PENDING).
 *
 * Stany wpisu: PENDING (oczekująca) → SENDING (wysyłana, claim
 * z timestampem) → SENT (wysłana, potwierdzona raportem) albo
 * FAILED (nieudana; treść i błąd zostają na liście do ponowienia).
 */
public final class ScheduledLogic {
    private ScheduledLogic() {}

    /** Opcje opóźnienia wysyłki w sekundach (indeks = ustawienie). */
    public static final int[] DELAY_SECONDS = {0, 3, 5, 10, 15, 20, 25, 30};
    public static final String[] DELAY_NAMES = {
            "Bez opóźnienia", "3 sekundy", "5 sekund", "10 sekund",
            "15 sekund", "20 sekund", "25 sekund", "30 sekund",
    };

    /** Maks. wyprzedzenie zaplanowanej wiadomości: rok. */
    public static final long MAX_AHEAD_MS = 366L * 24 * 3600 * 1000;

    // Stany wpisu zaplanowanej wiadomości.
    public static final int PENDING = 0;
    public static final int SENDING = 1;
    public static final int SENT = 2;
    public static final int FAILED = 3;

    /** Po tym czasie wpis SENDING uznajemy za niepewny/nieudany. */
    public static final long STALE_SENDING_MS = 15L * 60 * 1000;

    /** Tolerancja terminu przy wyzwalaniu (alarm/job mogą ruszyć chwilę wcześniej). */
    public static final long DUE_TOLERANCE_MS = 60L * 1000;

    /** Jak długo trzymamy wpisy SENT na liście (potem czyszczenie). */
    public static final long SENT_KEEP_MS = 7L * 24 * 3600 * 1000;

    // Decyzje claimDecision().
    public static final int CLAIM_SEND = 0;       // można wysyłać (claim)
    public static final int CLAIM_WAIT = 1;       // za wcześnie — przestaw alarm
    public static final int CLAIM_SKIP = 2;       // inny wyzwalacz/stan — nic nie rób
    public static final int CLAIM_STALE_FAIL = 3; // SENDING za długo — oznacz nieudaną

    public static int delaySeconds(int index) {
        if (index < 0 || index >= DELAY_SECONDS.length) return 0;
        return DELAY_SECONDS[index];
    }

    /** Jedna zaplanowana wiadomość SMS. */
    public static final class Entry {
        public long id;
        public String address = "";
        public String title = "";
        public String body = "";
        public long when;    // czas wysyłki (ms od epoki)
        public long created; // czas zaplanowania
        public int state = PENDING;
        public long claimAt;    // początek wysyłki (claim SENDING)
        public long finishedAt; // przejście do SENT/FAILED
        public long msgId;      // id w providerze SMS (0 = brak)
        public String error = ""; // opis błędu dla FAILED

        public Entry() {}

        public Entry(long id, String address, String title, String body,
                     long when, long created) {
            this.id = id;
            this.address = address == null ? "" : address;
            this.title = title == null ? "" : title;
            this.body = body == null ? "" : body;
            this.when = when;
            this.created = created;
        }
    }

    /**
     * Sprawdza zaplanowaną wiadomość; zwraca komunikat błędu po polsku
     * albo null, gdy wszystko jest w porządku.
     */
    public static String validate(String address, String body, long when, long now) {
        if (address == null || address.trim().isEmpty()) {
            return "Brak numeru odbiorcy.";
        }
        if (body == null || body.trim().isEmpty()) {
            return "Wiadomość jest pusta — wpisz treść przed zaplanowaniem.";
        }
        if (when <= now) {
            return "Wybierz przyszłą datę i godzinę wysyłki.";
        }
        if (when - now > MAX_AHEAD_MS) {
            return "Można zaplanować wiadomość najwyżej rok do przodu.";
        }
        return null;
    }

    /** Millisekundy dla daty i godziny z dialogów (strefa lokalna telefonu). */
    public static long millisFor(int year, int monthZeroBased, int day,
                                 int hour, int minute) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.YEAR, year);
        c.set(Calendar.MONTH, monthZeroBased);
        c.set(Calendar.DAY_OF_MONTH, day);
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, minute);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** Wpisy posortowane od najwcześniejszej wysyłki. */
    public static List<Entry> sorted(List<Entry> entries) {
        List<Entry> out = new ArrayList<>();
        if (entries != null) out.addAll(entries);
        Collections.sort(out, (a, b) -> {
            if (a.when != b.when) return a.when < b.when ? -1 : 1;
            return a.id < b.id ? -1 : (a.id == b.id ? 0 : 1);
        });
        return out;
    }

    /** Oczekujące wpisy, których czas wysyłki już minął. */
    public static List<Entry> due(List<Entry> entries, long now) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : sorted(entries)) {
            if (e.state == PENDING && e.when <= now) out.add(e);
        }
        return out;
    }

    /** Najbliższy przyszły czas wysyłki oczekującego wpisu albo -1. */
    public static long nextWhen(List<Entry> entries, long now) {
        long best = -1;
        if (entries != null) {
            for (Entry e : entries) {
                if (e.state == PENDING && e.when > now
                        && (best < 0 || e.when < best)) best = e.when;
            }
        }
        return best;
    }

    /**
     * Decyzja wyzwalacza (alarm/job/restart) dla wpisu:
     * wysyłaj tylko oczekującą i po terminie (z tolerancją);
     * przed terminem każ przestawić alarm (wyścig z edycją);
     * wysyłana/wysłana/nieudana — drugi wyzwalacz nic nie robi,
     * chyba że wysyłka utknęła (stale) — wtedy oznacz nieudaną.
     */
    public static int claimDecision(Entry e, long now, boolean force) {
        if (e == null) return CLAIM_SKIP;
        switch (e.state) {
            case PENDING:
                if (force || e.when <= now + DUE_TOLERANCE_MS) {
                    return CLAIM_SEND;
                }
                return CLAIM_WAIT;
            case SENDING:
                return isStaleSending(e, now) ? CLAIM_STALE_FAIL : CLAIM_SKIP;
            default:
                return CLAIM_SKIP;
        }
    }

    /** Wpis w stanie SENDING dłużej niż STALE_SENDING_MS. */
    public static boolean isStaleSending(Entry e, long now) {
        return e != null && e.state == SENDING
                && e.claimAt > 0 && now - e.claimAt > STALE_SENDING_MS;
    }

    /** Czy wpis SENT można już usunąć z listy (starszy niż SENT_KEEP_MS). */
    public static boolean sentExpired(Entry e, long now) {
        long at = e.finishedAt > 0 ? e.finishedAt : e.when;
        return e.state == SENT && now - at > SENT_KEEP_MS;
    }

    public static Entry findById(List<Entry> entries, long id) {
        if (entries != null) {
            for (Entry e : entries) if (e.id == id) return e;
        }
        return null;
    }

    /** Stabilny kod żądania PendingIntent dla alarmu wpisu. */
    public static int requestCode(long id) {
        int code = (int) (id ^ (id >>> 32)) & 0x7fffffff;
        return code == 0 ? 1 : code;
    }

    /** Nowe id wpisu: czas utworzenia + losowy ogon, unikalne w liście. */
    public static long newId(List<Entry> entries, long now, int randomTail) {
        long id = now * 1000L + (randomTail & 0x3ff);
        while (findById(entries, id) != null) id++;
        return id;
    }

    // ------------------------------------------------------------------
    // Serializacja
    // ------------------------------------------------------------------

    public static String encode(List<Entry> entries) {
        StringBuilder sb = new StringBuilder();
        if (entries != null) {
            for (Entry e : entries) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(e.id).append('\t')
                        .append(e.when).append('\t')
                        .append(e.created).append('\t')
                        .append(escape(e.address)).append('\t')
                        .append(escape(e.title)).append('\t')
                        .append(escape(e.body)).append('\t')
                        .append(e.state).append('\t')
                        .append(e.claimAt).append('\t')
                        .append(e.finishedAt).append('\t')
                        .append(e.msgId).append('\t')
                        .append(escape(e.error));
            }
        }
        return sb.toString();
    }

    /** Wczytuje listę; uszkodzone linie są pomijane. */
    public static List<Entry> decode(String raw) {
        List<Entry> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n", -1)) {
            if (line.isEmpty()) continue;
            String[] f = line.split("\t", -1);
            if (f.length < 6) continue;
            try {
                Entry e = new Entry();
                e.id = Long.parseLong(f[0].trim());
                e.when = Long.parseLong(f[1].trim());
                e.created = Long.parseLong(f[2].trim());
                e.address = unescape(f[3]);
                e.title = unescape(f[4]);
                e.body = unescape(f[5]);
                if (f.length >= 11) {
                    // Format v0.14.0: stan i metadane wysyłki.
                    try {
                        e.state = Integer.parseInt(f[6].trim());
                        if (e.state < PENDING || e.state > FAILED) {
                            e.state = PENDING;
                        }
                        e.claimAt = Long.parseLong(f[7].trim());
                        e.finishedAt = Long.parseLong(f[8].trim());
                        e.msgId = Long.parseLong(f[9].trim());
                        StringBuilder err = new StringBuilder(unescape(f[10]));
                        for (int i = 11; i < f.length; i++) {
                            err.append('\t').append(unescape(f[i]));
                        }
                        e.error = err.toString();
                    } catch (NumberFormatException badMeta) {
                        // Uszkodzone metadane: wpis zostaje oczekujący.
                        e.state = PENDING;
                        e.claimAt = 0;
                        e.finishedAt = 0;
                        e.msgId = 0;
                        e.error = "";
                    }
                } else if (f.length > 6) {
                    // Starszy/uszkodzony zapis z dodatkowymi polami:
                    // łączymy resztę z treścią (jak przed v0.14.0).
                    StringBuilder body = new StringBuilder(e.body);
                    for (int i = 6; i < f.length; i++) {
                        body.append('\t').append(unescape(f[i]));
                    }
                    e.body = body.toString();
                }
                // Stara linia (6 pól) = oczekująca (state=PENDING).
                if (!e.address.isEmpty() && !e.body.isEmpty()) out.add(e);
            } catch (NumberFormatException ignored) {}
        }
        return out;
    }

    static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '\t': sb.append("\\t"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    static String unescape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 't': sb.append('\t'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case '\\': sb.append('\\'); break;
                    default: sb.append(n);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
