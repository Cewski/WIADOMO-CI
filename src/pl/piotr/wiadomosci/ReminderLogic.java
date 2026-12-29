package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/**
 * Czysta logika przypomnień o nieodpisanej rozmowie: terminy
 * (za godzinę / za 3 godziny / jutro rano), serializacja i sortowanie.
 * Bez zależności od Androida — testowalna na JVM
 * (tests/ReminderLogicTest.java). Alarmy i powiadomienie: Reminders.
 *
 * Jedno aktywne przypomnienie na rozmowę: ponowne ustawienie dla tej
 * samej rozmowy zastępuje poprzednie (klucz = ThreadStateLogic.keyFor).
 *
 * Stany wpisu (od v0.14.0): PENDING (oczekujące) → SHOWING
 * (pokazywanie, claim z timestampem) → SHOWN (pokazane) albo
 * FAILED (nieudane, np. wyciszone trybem „nie przeszkadzać”;
 * zostaje na liście do ponownego pokazania). Stare linie zapisu
 * bez pól stanu wczytują się jako oczekujące.
 */
public final class ReminderLogic {
    private ReminderLogic() {}

    public static final int IN_1_HOUR = 0;
    public static final int IN_3_HOURS = 1;
    public static final int TOMORROW_MORNING = 2;

    public static final String[] OPTION_NAMES = {
            "Za godzinę", "Za 3 godziny", "Jutro rano (8:00)",
    };

    /** Godzina „jutro rano”. */
    public static final int MORNING_HOUR = 8;

    // Stany wpisu przypomnienia.
    public static final int PENDING = 0;
    public static final int SHOWING = 1;
    public static final int SHOWN = 2;
    public static final int FAILED = 3;

    /** Po tym czasie wpis SHOWING uznajemy za niepewny/nieudany. */
    public static final long STALE_SHOWING_MS = 15L * 60 * 1000;

    /** Tolerancja terminu przy wyzwalaniu (jak zaplanowane). */
    public static final long DUE_TOLERANCE_MS = 60L * 1000;

    /** Jak długo trzymamy wpisy SHOWN (potem czyszczenie). */
    public static final long SHOWN_KEEP_MS = 24L * 3600 * 1000;

    // Decyzje claimDecision() — te same wartości co ScheduledLogic.
    public static final int CLAIM_FIRE = 0;
    public static final int CLAIM_WAIT = 1;
    public static final int CLAIM_SKIP = 2;
    public static final int CLAIM_STALE_FAIL = 3;

    /** Termin przypomnienia dla opcji; zawsze w przyszłości względem now. */
    public static long whenFor(int option, long now) {
        switch (option) {
            case IN_3_HOURS:
                return now + 3L * 3600_000L;
            case TOMORROW_MORNING: {
                Calendar c = Calendar.getInstance();
                c.setTimeInMillis(now);
                c.add(Calendar.DAY_OF_MONTH, 1);
                c.set(Calendar.HOUR_OF_DAY, MORNING_HOUR);
                c.set(Calendar.MINUTE, 0);
                c.set(Calendar.SECOND, 0);
                c.set(Calendar.MILLISECOND, 0);
                return c.getTimeInMillis();
            }
            case IN_1_HOUR:
            default:
                return now + 3600_000L;
        }
    }

    /** Jedno przypomnienie o rozmowie. */
    public static final class Entry {
        public long id;
        public long threadId;
        public String address = "";
        public String title = "";
        public long when;
        public long created;
        public int state = PENDING;
        public long claimAt;    // początek pokazywania (claim SHOWING)
        public long finishedAt; // przejście do SHOWN/FAILED
        public String error = ""; // powód niepowodzenia dla FAILED

        public Entry() {}

        public Entry(long id, long threadId, String address, String title,
                     long when, long created) {
            this.id = id;
            this.threadId = threadId;
            this.address = address == null ? "" : address;
            this.title = title == null ? "" : title;
            this.when = when;
            this.created = created;
        }

        /** Klucz rozmowy (jak stany rozmów) — do zastępowania duplikatów. */
        public String key() {
            return ThreadStateLogic.keyFor(address);
        }
    }

    /** Komunikat błędu po polsku albo null, gdy wpis jest poprawny. */
    public static String validate(String address, long when, long now) {
        if (address == null || address.trim().isEmpty()) {
            return "Brak numeru rozmówcy — nie można ustawić przypomnienia.";
        }
        if (when <= now) return "Termin przypomnienia musi być w przyszłości.";
        return null;
    }

    /** Wpisy posortowane od najwcześniejszego terminu. */
    public static List<Entry> sorted(List<Entry> entries) {
        List<Entry> out = new ArrayList<>();
        if (entries != null) out.addAll(entries);
        Collections.sort(out, (a, b) -> {
            if (a.when != b.when) return a.when < b.when ? -1 : 1;
            return a.id < b.id ? -1 : (a.id == b.id ? 0 : 1);
        });
        return out;
    }

    /** Oczekujące wpisy po terminie (np. telefon był wyłączony). */
    public static List<Entry> due(List<Entry> entries, long now) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : sorted(entries)) {
            if (e.state == PENDING && e.when <= now) out.add(e);
        }
        return out;
    }

    /**
     * Decyzja wyzwalacza: pokazuj tylko oczekujące i po terminie
     * (z tolerancją); przed terminem przestaw alarm; pokazywane/
     * pokazane/nieudane — drugi wyzwalacz nic nie robi, chyba że
     * pokazywanie utknęło (stale) — wtedy oznacz nieudane.
     */
    public static int claimDecision(Entry e, long now, boolean force) {
        if (e == null) return CLAIM_SKIP;
        switch (e.state) {
            case PENDING:
                if (force || e.when <= now + DUE_TOLERANCE_MS) {
                    return CLAIM_FIRE;
                }
                return CLAIM_WAIT;
            case SHOWING:
                return isStaleShowing(e, now) ? CLAIM_STALE_FAIL : CLAIM_SKIP;
            default:
                return CLAIM_SKIP;
        }
    }

    public static boolean isStaleShowing(Entry e, long now) {
        return e != null && e.state == SHOWING
                && e.claimAt > 0 && now - e.claimAt > STALE_SHOWING_MS;
    }

    /** Czy wpis SHOWN można już usunąć (starszy niż SHOWN_KEEP_MS). */
    public static boolean shownExpired(Entry e, long now) {
        long at = e.finishedAt > 0 ? e.finishedAt : e.when;
        return e.state == SHOWN && now - at > SHOWN_KEEP_MS;
    }

    public static Entry findById(List<Entry> entries, long id) {
        if (entries != null) {
            for (Entry e : entries) if (e.id == id) return e;
        }
        return null;
    }

    /** Oczekujące przypomnienie dla rozmowy o podanym adresie albo null. */
    public static Entry findForAddress(List<Entry> entries, String address) {
        String key = ThreadStateLogic.keyFor(address);
        if (key.isEmpty() || entries == null) return null;
        for (Entry e : entries) {
            if (e.state == PENDING && key.equals(e.key())) return e;
        }
        return null;
    }

    /**
     * Lista po dodaniu wpisu: poprzednie przypomnienie tej samej
     * rozmowy jest zastępowane (jedno aktywne na rozmowę).
     */
    public static List<Entry> withAdded(List<Entry> entries, Entry entry) {
        List<Entry> out = new ArrayList<>();
        if (entries != null) {
            for (Entry e : entries) {
                if (!entry.key().isEmpty() && entry.key().equals(e.key())) continue;
                out.add(e);
            }
        }
        out.add(entry);
        return out;
    }

    /** Stabilny, odrębny od zaplanowanych kod żądania PendingIntent. */
    public static int requestCode(long id) {
        int code = (int) (id ^ (id >>> 32));
        return 0x40000000 | (code & 0x3fffffff);
    }

    /** Identyfikator powiadomienia przypomnienia (osobny zakres). */
    public static int notificationId(long id) {
        return 40000000 + (int) ((id & Long.MAX_VALUE) % 10000000L);
    }

    public static long newId(List<Entry> entries, long now, int randomTail) {
        long id = now * 1000L + (randomTail & 0x3ff);
        while (findById(entries, id) != null) id++;
        return id;
    }

    // Serializacja jak ScheduledLogic: pola tabulatorem, escapowanie \.

    public static String encode(List<Entry> entries) {
        StringBuilder sb = new StringBuilder();
        if (entries != null) {
            for (Entry e : entries) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(e.id).append('\t')
                        .append(e.threadId).append('\t')
                        .append(e.when).append('\t')
                        .append(e.created).append('\t')
                        .append(ScheduledLogic.escape(e.address)).append('\t')
                        .append(ScheduledLogic.escape(e.title)).append('\t')
                        .append(e.state).append('\t')
                        .append(e.claimAt).append('\t')
                        .append(e.finishedAt).append('\t')
                        .append(ScheduledLogic.escape(e.error));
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
                e.threadId = Long.parseLong(f[1].trim());
                e.when = Long.parseLong(f[2].trim());
                e.created = Long.parseLong(f[3].trim());
                e.address = ScheduledLogic.unescape(f[4]);
                e.title = ScheduledLogic.unescape(f[5]);
                if (f.length >= 10) {
                    // Format v0.14.0: stan i metadane pokazywania.
                    try {
                        e.state = Integer.parseInt(f[6].trim());
                        if (e.state < PENDING || e.state > FAILED) {
                            e.state = PENDING;
                        }
                        e.claimAt = Long.parseLong(f[7].trim());
                        e.finishedAt = Long.parseLong(f[8].trim());
                        StringBuilder err = new StringBuilder(
                                ScheduledLogic.unescape(f[9]));
                        for (int i = 10; i < f.length; i++) {
                            err.append('\t')
                                    .append(ScheduledLogic.unescape(f[i]));
                        }
                        e.error = err.toString();
                    } catch (NumberFormatException badMeta) {
                        e.state = PENDING;
                        e.claimAt = 0;
                        e.finishedAt = 0;
                        e.error = "";
                    }
                }
                // Stara linia (6 pól) = oczekujące (state=PENDING).
                if (!e.address.isEmpty()) out.add(e);
            } catch (NumberFormatException ignored) {}
        }
        return out;
    }
}
