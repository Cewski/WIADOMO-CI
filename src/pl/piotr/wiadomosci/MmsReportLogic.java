package pl.piotr.wiadomosci;

/**
 * Status doręczenia/odczytu MMS z raportów m-delivery-ind
 * i m-read-orig-ind — czysta logika bez Androida, testowalna na JVM
 * (tests/MmsReportLogicTest.java). Stany są tymi samymi napisami,
 * których używa DeliveryReceiver dla dymków (SMS i MMS pod ujemnym id),
 * a przejścia są monotoniczne: spóźniony/duplikowany raport nie cofa
 * statusu (np. „wysłano” po „doręczono”, „niedoręczono” po „odczytano”).
 */
public final class MmsReportLogic {
    private MmsReportLogic() {}

    public static final String SENDING = "wysylanie";
    public static final String SENT = "wyslano";
    public static final String DELIVERED = "doreczono";
    public static final String READ = "odczytano";
    public static final String FAILED = "blad";
    public static final String UNDELIVERED = "niedoreczono";

    /**
     * Stan dymka wynikający z raportu albo null, gdy raport nie zmienia
     * statusu (odroczone/nieokreślone doręczenie, usunięcie bez odczytu,
     * nieznany typ/status). Raport nigdy nie jest nowym MMS-em.
     */
    public static String stateForReport(int messageType, int status,
                                        int readStatus) {
        if (messageType == MmsPdu.TYPE_DELIVERY_IND) {
            switch (status) {
                case MmsPdu.STATUS_RETRIEVED:
                case MmsPdu.STATUS_FORWARDED:
                    return DELIVERED;
                case MmsPdu.STATUS_EXPIRED:
                case MmsPdu.STATUS_REJECTED:
                case MmsPdu.STATUS_UNRECOGNISED:
                case MmsPdu.STATUS_UNREACHABLE:
                    return UNDELIVERED;
                default:
                    // Deferred / Indeterminate / brak pola: MMS nadal
                    // czeka u operatora, status zostaje „wysłano”.
                    return null;
            }
        }
        if (messageType == MmsPdu.TYPE_READ_ORIG_IND
                || messageType == MmsPdu.TYPE_READ_REC_IND) {
            return readStatus == MmsPdu.READ_STATUS_READ ? READ : null;
        }
        return null;
    }

    /** Ranga stanu do porównań monotonicznych; nieznany/brak = 0. */
    public static int rank(String state) {
        if (state == null) return 0;
        switch (state) {
            case SENDING: return 1;
            case FAILED: return 2;
            case SENT: return 3;
            case UNDELIVERED: return 4;
            case DELIVERED: return 5;
            case READ: return 6;
            default: return 0;
        }
    }

    /**
     * Łączy bieżący stan z nowym raportem monotonicznie. Prawda
     * z raportu wygrywa z wcześniejszym błędem wysyłki (doręczono po
     * „nie wysłano” = doręczono), ale nic nie cofa doręczenia/odczytu.
     */
    public static String merge(String current, String next) {
        if (next == null || rank(next) == 0) return current;
        if (current == null || rank(next) > rank(current)) return next;
        return current;
    }
}
