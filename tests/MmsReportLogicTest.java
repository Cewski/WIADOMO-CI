package pl.piotr.wiadomosci;

/**
 * Testy JVM statusów doręczenia/odczytu MMS (MmsReportLogic):
 * mapowanie m-delivery-ind / m-read-orig-ind na stan dymka
 * i monotoniczność przejść (spóźniony raport nie cofa statusu).
 */
public class MmsReportLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        // m-delivery-ind -> stan dymka.
        check("retrieved = doręczono", MmsReportLogic.DELIVERED.equals(
                MmsReportLogic.stateForReport(MmsPdu.TYPE_DELIVERY_IND,
                        MmsPdu.STATUS_RETRIEVED, -1)));
        check("forwarded = doręczono", MmsReportLogic.DELIVERED.equals(
                MmsReportLogic.stateForReport(MmsPdu.TYPE_DELIVERY_IND,
                        MmsPdu.STATUS_FORWARDED, -1)));
        check("expired = niedoręczono", MmsReportLogic.UNDELIVERED.equals(
                MmsReportLogic.stateForReport(MmsPdu.TYPE_DELIVERY_IND,
                        MmsPdu.STATUS_EXPIRED, -1)));
        check("rejected = niedoręczono", MmsReportLogic.UNDELIVERED.equals(
                MmsReportLogic.stateForReport(MmsPdu.TYPE_DELIVERY_IND,
                        MmsPdu.STATUS_REJECTED, -1)));
        check("unreachable = niedoręczono", MmsReportLogic.UNDELIVERED.equals(
                MmsReportLogic.stateForReport(MmsPdu.TYPE_DELIVERY_IND,
                        MmsPdu.STATUS_UNREACHABLE, -1)));
        check("unrecognised = niedoręczono", MmsReportLogic.UNDELIVERED.equals(
                MmsReportLogic.stateForReport(MmsPdu.TYPE_DELIVERY_IND,
                        MmsPdu.STATUS_UNRECOGNISED, -1)));
        check("deferred = bez zmiany", MmsReportLogic.stateForReport(
                MmsPdu.TYPE_DELIVERY_IND, MmsPdu.STATUS_DEFERRED, -1) == null);
        check("indeterminate = bez zmiany", MmsReportLogic.stateForReport(
                MmsPdu.TYPE_DELIVERY_IND, MmsPdu.STATUS_INDETERMINATE, -1) == null);
        check("brak statusu = bez zmiany", MmsReportLogic.stateForReport(
                MmsPdu.TYPE_DELIVERY_IND, -1, -1) == null);

        // m-read-orig-ind -> odczytano tylko przy Read.
        check("read = odczytano", MmsReportLogic.READ.equals(
                MmsReportLogic.stateForReport(MmsPdu.TYPE_READ_ORIG_IND,
                        -1, MmsPdu.READ_STATUS_READ)));
        check("deleted bez odczytu = bez zmiany", MmsReportLogic.stateForReport(
                MmsPdu.TYPE_READ_ORIG_IND, -1,
                MmsPdu.READ_STATUS_DELETED) == null);

        // Inne typy nie są raportami statusu.
        check("notification nie zmienia statusu", MmsReportLogic.stateForReport(
                MmsPdu.TYPE_NOTIFICATION_IND, MmsPdu.STATUS_RETRIEVED, -1) == null);
        check("retrieve-conf nie zmienia statusu", MmsReportLogic.stateForReport(
                MmsPdu.TYPE_RETRIEVE_CONF, MmsPdu.STATUS_RETRIEVED, -1) == null);

        // Monotoniczność.
        check("wysyłanie -> wysłano", MmsReportLogic.SENT.equals(
                MmsReportLogic.merge(MmsReportLogic.SENDING, MmsReportLogic.SENT)));
        check("wysłano -> doręczono", MmsReportLogic.DELIVERED.equals(
                MmsReportLogic.merge(MmsReportLogic.SENT, MmsReportLogic.DELIVERED)));
        check("doręczono nie cofa się do wysłano", MmsReportLogic.DELIVERED.equals(
                MmsReportLogic.merge(MmsReportLogic.DELIVERED, MmsReportLogic.SENT)));
        check("odczytano nie cofa się do doręczono", MmsReportLogic.READ.equals(
                MmsReportLogic.merge(MmsReportLogic.READ, MmsReportLogic.DELIVERED)));
        check("niedoręczono nie cofa doręczenia", MmsReportLogic.DELIVERED.equals(
                MmsReportLogic.merge(MmsReportLogic.DELIVERED,
                        MmsReportLogic.UNDELIVERED)));
        check("doręczenie wygrywa z błędem wysyłki", MmsReportLogic.DELIVERED.equals(
                MmsReportLogic.merge(MmsReportLogic.FAILED, MmsReportLogic.DELIVERED)));
        check("błąd nie cofa wysłania", MmsReportLogic.SENT.equals(
                MmsReportLogic.merge(MmsReportLogic.SENT, MmsReportLogic.FAILED)));
        check("brak raportu nie zmienia stanu", MmsReportLogic.SENT.equals(
                MmsReportLogic.merge(MmsReportLogic.SENT, null)));
        check("pierwszy stan z raportu", MmsReportLogic.DELIVERED.equals(
                MmsReportLogic.merge(null, MmsReportLogic.DELIVERED)));

        System.out.println("MmsReportLogicTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
