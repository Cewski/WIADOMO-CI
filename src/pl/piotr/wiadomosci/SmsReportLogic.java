package pl.piotr.wiadomosci;

import java.util.TreeSet;

/**
 * Czysta agregacja raportów wysłania/doręczenia wieloczęściowego SMS.
 * Bez zależności od Androida — testowalna na JVM
 * (tests/SmsReportAggregationTest.java). Trwały zapis i reakcje
 * (provider, powiadomienia, wpisy zaplanowane) obsługuje
 * DeliveryReceiver.
 *
 * Zasady (monotoniczne, niezależne od kolejności raportów):
 * - stan startuje jako SENDING,
 * - SENT dopiero, gdy wszystkie części potwierdziły wysyłkę,
 * - DELIVERED, gdy wszystkie części mają raport doręczenia
 *   (raport doręczenia implikuje wysyłkę, więc może przyjść
 *   przed raportami wysłania),
 * - FAILED, gdy choć jedna część zgłosiła błąd wysyłki,
 * - spóźniony raport nie cofa stanu: SENT nie przykryje DELIVERED,
 *   błąd wysyłki po DELIVERED też nie (sprzeczny, spóźniony raport),
 * - błąd raportu doręczenia nie jest błędem wysyłki — stan zostaje,
 * - duplikat raportu tej samej części (ten sam rodzaj) jest ignorowany;
 *   pierwszy wynik części wygrywa.
 */
public final class SmsReportLogic {
    private SmsReportLogic() {}

    public static final int SENDING = 0;
    public static final int SENT = 1;
    public static final int DELIVERED = 2;
    public static final int FAILED = 3;
    public static final int UNDELIVERED = 4;
    public static final int PARTIAL_FAILED = 5;

    /** Rodzaje raportów. */
    public static final int KIND_SENT = 0;
    public static final int KIND_DELIVERED = 1;

    /** Rekord agregacji jednej wiadomości. */
    public static final class Record {
        public int parts = 1;
        public final TreeSet<Integer> sentOk = new TreeSet<>();
        public final TreeSet<Integer> sentFail = new TreeSet<>();
        public final TreeSet<Integer> deliveredOk = new TreeSet<>();
        public final TreeSet<Integer> deliveredFail = new TreeSet<>();
        public int state = SENDING;
        public long scheduledId = 0; // id wpisu zaplanowanego albo 0
        public long updatedAt = 0;
        public int lastErrorCode = 0; // kod błędu wysyłki (SmsManager)

        public Record copy() {
            Record r = new Record();
            r.parts = parts;
            r.sentOk.addAll(sentOk);
            r.sentFail.addAll(sentFail);
            r.deliveredOk.addAll(deliveredOk);
            r.deliveredFail.addAll(deliveredFail);
            r.state = state;
            r.scheduledId = scheduledId;
            r.updatedAt = updatedAt;
            r.lastErrorCode = lastErrorCode;
            return r;
        }
    }

    /** Nowy rekord przed wysyłką (stan SENDING). */
    public static Record begin(int parts, long scheduledId, long now) {
        Record r = new Record();
        r.parts = Math.max(1, parts);
        r.scheduledId = scheduledId;
        r.updatedAt = now;
        r.state = SENDING;
        return r;
    }

    /**
     * Stosuje jeden raport części. Zwraca true, gdy rekord się zmienił
     * (duplikaty i raporty spoza zakresu zwracają false).
     * part jest 0-based, parts to łączna liczba części z raportu
     * (gdy rekord jeszcze nie zna liczby części, przyjmuje ją).
     */
    public static boolean apply(Record r, int kind, int part, int parts,
                                boolean ok, int errorCode, long now) {
        if (r == null) return false;
        if (parts > r.parts) r.parts = parts;
        if (part < 0 || part >= r.parts) return false;
        TreeSet<Integer> okSet;
        TreeSet<Integer> failSet;
        if (kind == KIND_DELIVERED) {
            okSet = r.deliveredOk;
            failSet = r.deliveredFail;
        } else {
            okSet = r.sentOk;
            failSet = r.sentFail;
        }
        if (okSet.contains(part) || failSet.contains(part)) return false;
        if (ok) okSet.add(part); else failSet.add(part);
        if (kind == KIND_SENT && !ok && errorCode != 0) {
            r.lastErrorCode = errorCode;
        }
        r.updatedAt = now;
        r.state = computeState(r);
        return true;
    }

    /** Oznacza całość jako nieudaną (np. wyjątek przy wysyłce). */
    public static boolean failAll(Record r, int errorCode, long now) {
        if (r == null || r.state != SENDING) {
            return false;
        }
        for (int i = 0; i < r.parts; i++) {
            if (!r.sentOk.contains(i)) r.sentFail.add(i);
        }
        if (errorCode != 0) r.lastErrorCode = errorCode;
        r.updatedAt = now;
        r.state = FAILED;
        return true;
    }

    static int computeState(Record r) {
        // DELIVERED i FAILED są terminalne: spóźniony, sprzeczny
        // raport nie cofa żadnego z nich (kolejność rozstrzyga,
        // który stan terminalny osiągnięto pierwszy).
        if (r.state == DELIVERED || r.state == FAILED
                || r.state == PARTIAL_FAILED || r.state == UNDELIVERED) {
            return r.state;
        }
        if (r.deliveredOk.size() >= r.parts) return DELIVERED;
        // Błąd części nie kończy od razu długiego SMS-a: czekamy na
        // raporty wszystkich części, inaczej ponowienie mogłoby
        // zdublować części jeszcze wysyłane (v0.32.0).
        if (!r.sentFail.isEmpty()
                && r.sentOk.size() + r.sentFail.size() >= r.parts) {
            return r.sentOk.isEmpty() ? FAILED : PARTIAL_FAILED;
        }
        if (r.sentOk.size() >= r.parts) {
            if (!r.deliveredFail.isEmpty()
                    && r.deliveredOk.size() + r.deliveredFail.size() >= r.parts) {
                return UNDELIVERED;
            }
            return SENT;
        }
        return SENDING;
    }

    /** Czy stan jest końcowy dla wysyłki (wysłano/doręczono/błąd). */
    public static boolean isTerminal(int state) {
        return state == SENT || state == DELIVERED || state == FAILED
                || state == UNDELIVERED || state == PARTIAL_FAILED;
    }

    /** Opis błędu wysyłki po polsku dla kodów SmsManager (RESULT_ERROR_*). */
    public static String errorText(int errorCode) {
        switch (errorCode) {
            case 1: return "błąd ogólny operatora/sieci";
            case 2: return "brak zasięgu sieci";
            case 3: return "błąd danych wiadomości (PDU)";
            case 4: return "radio wyłączone (tryb samolotowy?)";
            case 5: return "przekroczony limit wysyłki SMS";
            default: return errorCode == 0
                    ? "nieznany błąd wysyłki"
                    : "błąd wysyłki (kod " + errorCode + ")";
        }
    }

    // ------------------------------------------------------------------
    // Serializacja: parts;state;scheduledId;updatedAt;lastErrorCode;
    // sentOk;sentFail;deliveredOk;deliveredFail (zbiory po przecinku)
    // ------------------------------------------------------------------

    public static String encode(Record r) {
        if (r == null) return "";
        StringBuilder sb = new StringBuilder();
        sb.append(r.parts).append(';')
                .append(r.state).append(';')
                .append(r.scheduledId).append(';')
                .append(r.updatedAt).append(';')
                .append(r.lastErrorCode).append(';')
                .append(join(r.sentOk)).append(';')
                .append(join(r.sentFail)).append(';')
                .append(join(r.deliveredOk)).append(';')
                .append(join(r.deliveredFail));
        return sb.toString();
    }

    /** Wczytuje rekord; null przy uszkodzonym zapisie. */
    public static Record decode(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        String[] f = raw.split(";", -1);
        if (f.length < 9) return null;
        try {
            Record r = new Record();
            r.parts = Math.max(1, Integer.parseInt(f[0].trim()));
            r.state = Integer.parseInt(f[1].trim());
            if (r.state < SENDING || r.state > PARTIAL_FAILED) r.state = SENDING;
            r.scheduledId = Long.parseLong(f[2].trim());
            r.updatedAt = Long.parseLong(f[3].trim());
            r.lastErrorCode = Integer.parseInt(f[4].trim());
            parseInto(f[5], r.sentOk);
            parseInto(f[6], r.sentFail);
            parseInto(f[7], r.deliveredOk);
            parseInto(f[8], r.deliveredFail);
            // Stan terminalny z zapisu zachowujemy; pozostałe
            // przeliczamy z liczników części.
            if (!isTerminal(r.state)) r.state = computeState(r);
            return r;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String join(TreeSet<Integer> set) {
        StringBuilder sb = new StringBuilder();
        for (Integer i : set) {
            if (sb.length() > 0) sb.append(',');
            sb.append(i.intValue());
        }
        return sb.toString();
    }

    private static void parseInto(String raw, TreeSet<Integer> set) {
        if (raw == null || raw.isEmpty()) return;
        for (String p : raw.split(",", -1)) {
            if (p.isEmpty()) continue;
            try { set.add(Integer.valueOf(p.trim())); }
            catch (NumberFormatException ignored) {}
        }
    }
}
