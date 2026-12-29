package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.List;

/**
 * Testy JVM listy MMS oczekujących na pobranie (MmsPendingLogic):
 * deduplikacja, status pobierania, backoff, wygaśnięcie adresu,
 * walidacja content-location. Wpis znika dopiero po zapisie —
 * tutaj sprawdzamy, że błąd nigdy nie usuwa wpisu z listy.
 */
public class MmsPendingLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    private static MmsPendingLogic.Entry entry(String location, String tid,
                                               long addedAt, long expiry) {
        MmsPendingLogic.Entry e = new MmsPendingLogic.Entry();
        e.location = location;
        e.from = "+48600100200";
        e.subject = "Temat";
        e.size = 12345;
        e.addedAtMs = addedAt;
        e.expiryMs = expiry;
        e.transactionId = tid;
        return e;
    }

    public static void main(String[] args) {
        long now = 1_800_000_000_000L;
        long hour = 3600_000L;

        // Walidacja content-location.
        check("http ok", MmsPendingLogic.isValidContentLocation(
                "http://mms.orange.pl/abc?x=1"));
        check("https ok", MmsPendingLogic.isValidContentLocation(
                "https://mms.example.pl:8443/a/b"));
        check("prywatny IP operatora ok", MmsPendingLogic.isValidContentLocation(
                "http://10.10.10.10/mms/123"));
        check("file odrzucony", !MmsPendingLogic.isValidContentLocation(
                "file:///etc/passwd"));
        check("content odrzucony", !MmsPendingLogic.isValidContentLocation(
                "content://mms/1"));
        check("javascript odrzucony", !MmsPendingLogic.isValidContentLocation(
                "javascript:alert(1)"));
        check("względny odrzucony", !MmsPendingLogic.isValidContentLocation(
                "/mms/abc"));
        check("pusty odrzucony", !MmsPendingLogic.isValidContentLocation(""));
        check("null odrzucony", !MmsPendingLogic.isValidContentLocation(null));
        check("spacja odrzucona", !MmsPendingLogic.isValidContentLocation(
                "http://mms.example.pl/a b"));
        check("user:pass odrzucony", !MmsPendingLogic.isValidContentLocation(
                "http://user:pass@mms.example.pl/a"));
        check("brak hosta odrzucony", !MmsPendingLogic.isValidContentLocation(
                "http:///abc"));
        check("za długi odrzucony", !MmsPendingLogic.isValidContentLocation(
                "http://mms.example.pl/" + "a".repeat(3000)));

        // Deduplikacja: ta sama lokalizacja albo ten sam transaction-id
        // scala się w jeden wpis i nie zeruje prób.
        List<MmsPendingLogic.Entry> list = new ArrayList<>();
        MmsPendingLogic.Entry a = entry("http://mms.example.pl/1", "TX1", now, now + 72 * hour);
        MmsPendingLogic.addOrMerge(list, a, now);
        check("jeden wpis po dodaniu", list.size() == 1);
        MmsPendingLogic.markFailed(a, now, "brak sieci");
        MmsPendingLogic.Entry dup = entry("http://mms.example.pl/1", "TX1", now + 1000, now + 96 * hour);
        MmsPendingLogic.Entry merged = MmsPendingLogic.addOrMerge(list, dup, now + 1000);
        check("duplikat po lokalizacji scalony", list.size() == 1 && merged == a);
        check("scalenie nie zeruje prób", a.attempts == 1);
        check("scalenie wydłuża expiry", a.expiryMs == now + 96 * hour);
        MmsPendingLogic.Entry dupTid = entry("http://mms.example.pl/inny", "TX1", now, 0);
        MmsPendingLogic.addOrMerge(list, dupTid, now);
        check("duplikat po transaction-id scalony", list.size() == 1);
        MmsPendingLogic.addOrMerge(list,
                entry("http://mms.example.pl/2", "TX2", now, 0), now);
        check("inny MMS = drugi wpis", list.size() == 2);

        // Backoff: rośnie, ma sufit, błąd zostawia wpis na liście.
        check("backoff 1 = 1 min", MmsPendingLogic.backoffMs(1) == 60_000L);
        check("backoff 2 = 5 min", MmsPendingLogic.backoffMs(2) == 5 * 60_000L);
        check("backoff 3 = 15 min", MmsPendingLogic.backoffMs(3) == 15 * 60_000L);
        check("backoff sufit 6 h", MmsPendingLogic.backoffMs(20) == 6 * hour);
        MmsPendingLogic.Entry b = entry("http://mms.example.pl/3", "TX3", now, now + 72 * hour);
        MmsPendingLogic.markFailed(b, now, "HTTP 500");
        check("błąd: stan failed", b.state == MmsPendingLogic.STATE_FAILED);
        check("błąd: próba policzona", b.attempts == 1);
        check("błąd: nextRetry za 1 min", b.nextRetryMs == now + 60_000L);
        check("auto przed terminem nie pobiera",
                !MmsPendingLogic.canDownload(b, now + 30_000L, false));
        check("auto po terminie pobiera",
                MmsPendingLogic.canDownload(b, now + 61_000L, false));
        check("ręcznie omija backoff",
                MmsPendingLogic.canDownload(b, now + 1000L, true));
        // Backoff nie wykracza poza wygaśnięcie adresu.
        MmsPendingLogic.Entry soon = entry("http://mms.example.pl/4", "TX4",
                now, now + 10 * 60_000L);
        soon.attempts = 5;
        MmsPendingLogic.markFailed(soon, now, "błąd");
        check("ponowienie przed expiry", soon.nextRetryMs < soon.expiryMs
                && soon.nextRetryMs > now);
        // Limit prób automatycznych; ręczne nadal działa.
        MmsPendingLogic.Entry many = entry("http://mms.example.pl/5", "TX5", now, 0);
        many.attempts = MmsPendingLogic.MAX_AUTO_ATTEMPTS;
        many.state = MmsPendingLogic.STATE_FAILED;
        check("auto po limicie prób nie pobiera",
                !MmsPendingLogic.canDownload(many, now + 24 * hour, false));
        check("ręcznie po limicie prób pobiera",
                MmsPendingLogic.canDownload(many, now + 24 * hour, true));

        // Status pobierania: podwójny start zablokowany, zawieszony
        // (śmierć procesu) wolno ponowić po czasie.
        MmsPendingLogic.Entry dl = entry("http://mms.example.pl/6", "TX6", now, 0);
        MmsPendingLogic.markDownloading(dl, now);
        check("w trakcie: ręcznie nie startuje drugi raz",
                !MmsPendingLogic.canDownload(dl, now + 60_000L, true));
        check("w trakcie: auto nie startuje drugi raz",
                !MmsPendingLogic.canDownload(dl, now + 60_000L, false));
        check("zawieszone pobieranie wolno ponowić",
                MmsPendingLogic.canDownload(dl,
                        now + MmsPendingLogic.DOWNLOADING_STALE_MS + 1000L, true));

        // Wygaśnięcie: po terminie nie pobieramy, wpis oznaczony wygasły,
        // po dobie znika; bez expiry działa maks. wiek wpisu.
        MmsPendingLogic.Entry exp = entry("http://mms.example.pl/7", "TX7",
                now, now + hour);
        check("przed expiry nie wygasł", !MmsPendingLogic.isExpired(exp, now));
        check("po expiry wygasł", MmsPendingLogic.isExpired(exp, now + 2 * hour));
        check("wygasłego nie pobieramy ręcznie",
                !MmsPendingLogic.canDownload(exp, now + 2 * hour, true));
        List<MmsPendingLogic.Entry> expList = new ArrayList<>();
        expList.add(exp);
        int newly = MmsPendingLogic.refreshExpired(expList, now + 2 * hour);
        check("refresh oznacza wygasły", newly == 1
                && exp.state == MmsPendingLogic.STATE_EXPIRED
                && expList.size() == 1);
        MmsPendingLogic.refreshExpired(expList, now + 2 * hour + 25 * hour);
        check("wygasły po dobie usunięty", expList.isEmpty());
        MmsPendingLogic.Entry old = entry("http://mms.example.pl/8", "TX8", now, 0);
        check("bez expiry: maks. wiek 7 dni",
                MmsPendingLogic.isExpired(old, now + 8 * 24 * hour)
                        && !MmsPendingLogic.isExpired(old, now + 6 * 24 * hour));
        // Błąd po expiry oznacza wygasły zamiast planować ponowienie.
        MmsPendingLogic.Entry expFail = entry("http://mms.example.pl/9", "TX9",
                now, now + hour);
        MmsPendingLogic.markFailed(expFail, now + 2 * hour, "za późno");
        check("błąd po expiry = wygasły",
                expFail.state == MmsPendingLogic.STATE_EXPIRED
                        && expFail.nextRetryMs == 0);
        // Ponowna notyfikacja z nowym terminem przywraca wygasły wpis.
        List<MmsPendingLogic.Entry> revive = new ArrayList<>();
        revive.add(expFail);
        MmsPendingLogic.addOrMerge(revive, entry("http://mms.example.pl/9",
                "TX9", now + 2 * hour, now + 74 * hour), now + 2 * hour);
        check("nowa notyfikacja przywraca wygasły",
                expFail.state == MmsPendingLogic.STATE_WAITING);

        // Najbliższe automatyczne ponowienie.
        List<MmsPendingLogic.Entry> sched = new ArrayList<>();
        MmsPendingLogic.Entry s1 = entry("http://mms.example.pl/a", "TA", now, 0);
        MmsPendingLogic.markFailed(s1, now, "x");            // +1 min
        MmsPendingLogic.Entry s2 = entry("http://mms.example.pl/b", "TB", now, 0);
        s2.attempts = 2;
        MmsPendingLogic.markFailed(s2, now, "x");            // próba 3: +15 min
        sched.add(s1);
        sched.add(s2);
        check("najbliższe ponowienie za 1 min",
                MmsPendingLogic.nextAutoRetryMs(sched, now) == now + 60_000L);
        check("brak ponowień dla pustej listy",
                MmsPendingLogic.nextAutoRetryMs(new ArrayList<>(), now) == 0);
        check("downloadable auto tylko gotowe",
                MmsPendingLogic.downloadable(sched, now + 61_000L, false).size() == 1);
        check("downloadable ręcznie wszystkie",
                MmsPendingLogic.downloadable(sched, now, true).size() == 2);

        // Limit liczby wpisów.
        List<MmsPendingLogic.Entry> big = new ArrayList<>();
        for (int i = 0; i < MmsPendingLogic.MAX_ENTRIES + 20; i++) {
            MmsPendingLogic.addOrMerge(big, entry(
                    "http://mms.example.pl/" + i, "T" + i, now + i, 0), now + i);
        }
        check("limit wpisów", big.size() == MmsPendingLogic.MAX_ENTRIES);

        System.out.println("MmsPendingLogicTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
