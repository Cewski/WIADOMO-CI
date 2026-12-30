import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import pl.piotr.wiadomosci.BackupFormat;
import pl.piotr.wiadomosci.GlobalSearch;
import pl.piotr.wiadomosci.NotificationLogic;
import pl.piotr.wiadomosci.Pagination;
import pl.piotr.wiadomosci.SimLogic;
import pl.piotr.wiadomosci.SmsReportLogic;
import pl.piotr.wiadomosci.SmsSendLogic;
import pl.piotr.wiadomosci.SpamLogic;
import pl.piotr.wiadomosci.ThreadSearch;

/**
 * Testy głównych przepływów na czystej logice (JVM, v0.30.0):
 * wysyłka długiego SMS-a z raportami części, błąd i ponowienie,
 * odbiór (spam/powiadomienie/widoczna rozmowa), separator nowych,
 * paginacja bardzo długiej rozmowy, wyszukiwanie, wybór SIM
 * i rotacja kopii po rename prefiksów. Warstwa Androida (provider,
 * SmsManager, powiadomienia) wymaga urządzenia — te testy pilnują
 * decyzji, które ta warstwa wykonuje.
 */
public class MainFlowsTest {
    static int checks = 0;

    static void check(boolean cond, String name) {
        checks++;
        if (!cond) throw new AssertionError("FAIL: " + name);
        System.out.println("OK: " + name);
    }

    public static void main(String[] args) {
        long now = 1_800_000_000_000L;

        // --- Przepływ: wysyłka długiego SMS-a (3 części) z raportami ---
        String body = SmsSendLogic.applySignature(
                "Długa wiadomość testowa", "Cewski");
        check(SmsSendLogic.validationError("+48 600 100 200", body) == null,
                "flow send: validation passes");
        SmsReportLogic.Record r = SmsReportLogic.begin(3, 0, now);
        check(r.state == SmsReportLogic.SENDING, "flow send: starts sending");
        SmsReportLogic.apply(r, SmsReportLogic.KIND_SENT, 0, 3, true, 0, now);
        SmsReportLogic.apply(r, SmsReportLogic.KIND_SENT, 1, 3, true, 0, now);
        check(r.state == SmsReportLogic.SENDING,
                "flow send: not sent until all parts confirm");
        SmsReportLogic.apply(r, SmsReportLogic.KIND_SENT, 2, 3, true, 0, now);
        check(r.state == SmsReportLogic.SENT, "flow send: sent after all parts");
        // Duplikat raportu nie cofa stanu.
        SmsReportLogic.apply(r, SmsReportLogic.KIND_SENT, 2, 3, true, 0, now);
        check(r.state == SmsReportLogic.SENT, "flow send: duplicate ignored");
        SmsReportLogic.apply(r, SmsReportLogic.KIND_DELIVERED, 0, 3, true, 0, now);
        SmsReportLogic.apply(r, SmsReportLogic.KIND_DELIVERED, 1, 3, true, 0, now);
        check(r.state == SmsReportLogic.SENT,
                "flow send: not delivered until all delivery reports");
        SmsReportLogic.apply(r, SmsReportLogic.KIND_DELIVERED, 2, 3, true, 0, now);
        check(r.state == SmsReportLogic.DELIVERED,
                "flow send: delivered after all parts");

        // --- Przepływ: błąd jednej części -> ponowienie bez dubla podpisu ---
        SmsReportLogic.Record f = SmsReportLogic.begin(2, 0, now);
        SmsReportLogic.apply(f, SmsReportLogic.KIND_SENT, 0, 2, true, 0, now);
        SmsReportLogic.apply(f, SmsReportLogic.KIND_SENT, 1, 2, false, 1, now);
        check(f.state == SmsReportLogic.PARTIAL_FAILED,
                "flow retry: one failed part fails the message");
        check(SmsSendLogic.isRetryableState("blad"),
                "flow retry: failed state is retryable");
        String resent = SmsSendLogic.applySignature(
                SmsSendLogic.stripSignature(body, "Cewski"), "Cewski");
        check(resent.equals(body), "flow retry: signature not duplicated");
        // Rekord raportu przeżywa zapis/odczyt (trwałość agregacji).
        SmsReportLogic.Record decoded =
                SmsReportLogic.decode(SmsReportLogic.encode(f));
        check(decoded != null && decoded.state == SmsReportLogic.PARTIAL_FAILED,
                "flow retry: report record roundtrip");

        // --- Przepływ: odbiór — spam, widoczna rozmowa, powiadomienie ---
        List<String> keywords = SpamLogic.parseKeywords("kryptowaluty\nwygrałeś");
        check(SpamLogic.isSpam("Wygrałeś nagrodę!", keywords, false, false),
                "flow receive: keyword spam detected (diacritics)");
        check(!SpamLogic.isSpam("Cześć, oddzwonię", keywords, false, false),
                "flow receive: normal message not spam");
        check(NotificationLogic.isVisibleConversation(7, "600100200",
                7, "600100200"),
                "flow receive: open conversation suppresses banner");
        check(!NotificationLogic.isVisibleConversation(7, "600100200",
                8, "600100201"),
                "flow receive: other conversation notifies");
        check(SmsSendLogic.saneIncomingDate(now + 72L * 3600000, now) == now,
                "flow receive: future sender date clamped");

        // --- Przepływ: separator nowych i oznaczanie przeczytanych ---
        boolean[] outgoing = {false, true, false, false};
        boolean[] read = {true, true, false, false};
        check(ThreadSearch.firstUnreadIncoming(outgoing, read) == 2,
                "flow read: separator at first unread incoming");
        boolean[] allRead = {true, true, true, true};
        check(ThreadSearch.firstUnreadIncoming(outgoing, allRead) == -1,
                "flow read: no separator when all read");

        // --- Przepływ: bardzo długa rozmowa — paginacja i wyszukiwanie ---
        int total = 5000;
        int[] window = Pagination.initialWindow(total);
        check(window[1] == total && window[1] - window[0] == Pagination.PAGE_SIZE,
                "flow long: opens on last page");
        int[] older = Pagination.expandOlder(window[0], window[1], total);
        check(older[0] == window[0] - Pagination.PAGE_SIZE
                && older[1] == window[1], "flow long: older page expands up");
        int[] around = Pagination.windowForIndex(total, 123);
        check(around[0] <= 123 && 123 < around[1],
                "flow long: search jump window contains hit");
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            texts.add(i == 4321 ? "Spotkanie przy Żółwiu" : "wiadomość " + i);
        }
        List<ThreadSearch.Hit> hits = ThreadSearch.findAll(texts, "zolwiu");
        check(hits.size() == 1 && hits.get(0).msgIndex == 4321,
                "flow long: search finds diacritic hit in 5000 messages");
        check(GlobalSearch.matches("Żółw morski", "zolw"),
                "flow search: global fold matches");
        check(!GlobalSearch.matches("kot", "pies"),
                "flow search: no false positive");

        // --- Przepływ: wybór karty SIM ---
        check(SimLogic.resolveSubId(-1, new int[]{1, 2}) == -1,
                "flow sim: system card by default");
        check(SimLogic.resolveSubId(2, new int[]{1, 2}) == 2,
                "flow sim: chosen active card used");
        check(SimLogic.resolveSubId(2, new int[]{1}) == -1,
                "flow sim: removed card falls back to system");
        check(SimLogic.effectiveSubId(2, new int[]{1, 2}, 1) == 2,
                "flow sim: effective = chosen");
        check(SimLogic.effectiveSubId(-1, new int[]{1, 2}, 1) == 1,
                "flow sim: effective = system default");

        // --- Przepływ: rotacja kopii po rename prefiksów (v0.30.0) ---
        // Stare kopie mają prefiks „wiadomosci-piotra-”, nowe
        // „wiadomosci-cewskiego-”. Sortowanie po dacie z nazwy:
        // najstarsza (stary prefiks, grudzień) kasuje się pierwsza,
        // a nie najnowsza tylko dlatego, że „cewskiego” < „piotra”.
        List<String> backups = new ArrayList<>(Arrays.asList(
                "wiadomosci-cewskiego-kopia-20261230-120000-000.json",
                "wiadomosci-piotra-kopia-20261220-100000-000.json",
                "wiadomosci-piotra-kopia-20261228-100000-000.json",
                "wiadomosci-cewskiego-kopia-20261229-120000-000.json"));
        Collections.sort(backups, BackupFormat::compareBackupNames);
        check(backups.get(0).contains("20261220"),
                "flow backup: oldest first across prefixes");
        check(backups.get(backups.size() - 1).contains("20261230"),
                "flow backup: newest last across prefixes");
        List<String> rotate = BackupFormat.filesToRotate(backups, 2);
        check(rotate.size() == 2 && rotate.get(0).contains("20261220")
                && rotate.get(1).contains("20261228"),
                "flow backup: rotation deletes oldest, keeps newest");

        System.out.println("ALL MAIN FLOW TESTS PASSED (" + checks + ")");
    }
}
