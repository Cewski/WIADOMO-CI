package pl.piotr.wiadomosci;

/**
 * Testy JVM agregacji raportów wysłania/doręczenia SMS
 * (SmsReportLogic): kolejności raportów, duplikaty, częściowy
 * błąd, doręczenie przed wysłaniem, monotoniczność stanu.
 */
public class SmsReportAggregationTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    private static SmsReportLogic.Record begin(int parts) {
        return SmsReportLogic.begin(parts, 77, 1000);
    }

    private static boolean sent(SmsReportLogic.Record r, int part, boolean ok) {
        return SmsReportLogic.apply(r, SmsReportLogic.KIND_SENT, part,
                r.parts, ok, ok ? 0 : 2, 2000);
    }

    private static boolean delivered(SmsReportLogic.Record r, int part,
                                     boolean ok) {
        return SmsReportLogic.apply(r, SmsReportLogic.KIND_DELIVERED, part,
                r.parts, ok, 0, 3000);
    }

    public static void main(String[] args) {
        // Jedna część: wysyłanie -> wysłano -> doręczono
        SmsReportLogic.Record one = begin(1);
        check("start wysyłanie", one.state == SmsReportLogic.SENDING);
        check("raport wysłania zmienia", sent(one, 0, true));
        check("wysłano po raporcie", one.state == SmsReportLogic.SENT);
        check("doręczono po raporcie doręczenia",
                delivered(one, 0, true)
                        && one.state == SmsReportLogic.DELIVERED);

        // Wieloczęściowa: wysłano dopiero po wszystkich częściach
        SmsReportLogic.Record multi = begin(3);
        sent(multi, 0, true);
        sent(multi, 2, true);
        check("częściowy sukces to nadal wysyłanie",
                multi.state == SmsReportLogic.SENDING);
        sent(multi, 1, true);
        check("wysłano po wszystkich częściach",
                multi.state == SmsReportLogic.SENT);
        delivered(multi, 1, true);
        check("częściowe doręczenie nie zmienia stanu",
                multi.state == SmsReportLogic.SENT);
        delivered(multi, 0, true);
        delivered(multi, 2, true);
        check("doręczono po wszystkich częściach",
                multi.state == SmsReportLogic.DELIVERED);

        // Duplikaty raportów ignorowane, pierwszy wynik wygrywa
        SmsReportLogic.Record dup = begin(2);
        check("pierwszy raport przyjęty", sent(dup, 0, true));
        check("duplikat ignorowany", !sent(dup, 0, true));
        check("duplikat z błędem ignorowany", !sent(dup, 0, false));
        check("stan bez zmian po duplikatach",
                dup.state == SmsReportLogic.SENDING && dup.sentFail.isEmpty());
        sent(dup, 1, true);
        check("wysłano mimo duplikatów", dup.state == SmsReportLogic.SENT);

        // Częściowy błąd: jedna część padła -> błąd całości,
        // późniejsze sukcesy innych części nie cofają stanu
        SmsReportLogic.Record partial = begin(3);
        sent(partial, 0, true);
        sent(partial, 1, false);
        check("częściowy błąd czeka na raporty wszystkich części",
                partial.state == SmsReportLogic.SENDING);
        sent(partial, 2, true);
        check("po wszystkich raportach stan częściowy",
                partial.state == SmsReportLogic.PARTIAL_FAILED);
        check("kod błędu zapisany", partial.lastErrorCode == 2);
        delivered(partial, 0, true);
        delivered(partial, 1, true);
        delivered(partial, 2, true);
        check("doręczenie po błędzie częściowym nie cofa stanu",
                partial.state == SmsReportLogic.PARTIAL_FAILED);

        // Doręczenie przed raportami wysłania (implikuje wysyłkę)
        SmsReportLogic.Record early = begin(2);
        delivered(early, 0, true);
        check("częściowe wczesne doręczenie = wysyłanie",
                early.state == SmsReportLogic.SENDING);
        delivered(early, 1, true);
        check("pełne doręczenie przed wysłaniem = doręczono",
                early.state == SmsReportLogic.DELIVERED);
        sent(early, 0, true);
        sent(early, 1, false);
        check("spóźnione raporty wysłania nie cofają doręczenia",
                early.state == SmsReportLogic.DELIVERED);

        // Błąd raportu doręczenia nie jest błędem wysyłki
        SmsReportLogic.Record delFail = begin(1);
        sent(delFail, 0, true);
        delivered(delFail, 0, false);
        check("błąd doręczenia daje niedoręczono",
                delFail.state == SmsReportLogic.UNDELIVERED);
        check("duplikat doręczenia po błędzie ignorowany",
                !delivered(delFail, 0, true)
                        && delFail.state == SmsReportLogic.UNDELIVERED);

        // Błąd jedynej części
        SmsReportLogic.Record failOne = begin(1);
        sent(failOne, 0, false);
        check("błąd jednej części", failOne.state == SmsReportLogic.FAILED);

        // Raport spoza zakresu części ignorowany
        SmsReportLogic.Record range = begin(2);
        check("część poza zakresem ignorowana",
                !sent(range, 5, true) && !sent(range, -1, true)
                        && range.state == SmsReportLogic.SENDING);

        // Liczba części z raportu, gdy rekord jej nie znał
        SmsReportLogic.Record unknown = SmsReportLogic.begin(1, 0, 1000);
        SmsReportLogic.apply(unknown, SmsReportLogic.KIND_SENT, 0, 3,
                true, 0, 2000);
        check("liczba części przyjęta z raportu",
                unknown.parts == 3
                        && unknown.state == SmsReportLogic.SENDING);

        // failAll (wyjątek przy wysyłce) tylko ze stanu wysyłania
        SmsReportLogic.Record exc = begin(2);
        sent(exc, 0, true);
        check("failAll oznacza błąd",
                SmsReportLogic.failAll(exc, 1, 4000)
                        && exc.state == SmsReportLogic.FAILED
                        && exc.sentFail.contains(1));
        check("failAll drugi raz bez zmian",
                !SmsReportLogic.failAll(exc, 1, 5000));
        SmsReportLogic.Record done = begin(1);
        sent(done, 0, true);
        check("failAll po wysłaniu bez zmian",
                !SmsReportLogic.failAll(done, 1, 4000)
                        && done.state == SmsReportLogic.SENT);

        // Serializacja roundtrip ze zbiorami i metadanymi
        SmsReportLogic.Record ser = begin(3);
        sent(ser, 0, true);
        sent(ser, 2, false);
        delivered(ser, 0, true);
        SmsReportLogic.Record back =
                SmsReportLogic.decode(SmsReportLogic.encode(ser));
        check("roundtrip istnieje", back != null);
        check("roundtrip pola", back != null && back.parts == 3
                && back.state == SmsReportLogic.SENDING
                && back.scheduledId == 77
                && back.sentOk.contains(0) && back.sentFail.contains(2)
                && back.deliveredOk.contains(0)
                && back.lastErrorCode == 2);
        check("uszkodzony zapis = null",
                SmsReportLogic.decode("śmieci") == null
                        && SmsReportLogic.decode("") == null
                        && SmsReportLogic.decode(null) == null);

        // Opisy błędów
        check("opis braku zasięgu",
                SmsReportLogic.errorText(2).contains("zasięgu"));
        check("opis trybu samolotowego",
                SmsReportLogic.errorText(4).contains("samolotowy"));
        check("opis nieznanego kodu",
                SmsReportLogic.errorText(99).contains("99"));

        System.out.println("SmsReportAggregationTest: " + passed
                + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
