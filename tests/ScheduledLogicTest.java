package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/** Testy JVM harmonogramu zaplanowanych wiadomości i opóźnienia wysyłki. */
public class ScheduledLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        long now = 1_800_000_000_000L;

        // Opcje opóźnienia 0/3/5/10/15/20/25/30 s (v0.17.0)
        check("opóźnienia", Arrays.equals(ScheduledLogic.DELAY_SECONDS,
                new int[]{0, 3, 5, 10, 15, 20, 25, 30}));
        check("delaySeconds indeksy", ScheduledLogic.delaySeconds(0) == 0
                && ScheduledLogic.delaySeconds(1) == 3
                && ScheduledLogic.delaySeconds(3) == 10
                && ScheduledLogic.delaySeconds(7) == 30);
        check("delaySeconds poza zakresem = 0",
                ScheduledLogic.delaySeconds(99) == 0
                        && ScheduledLogic.delaySeconds(-1) == 0);
        check("nazwy opóźnień", ScheduledLogic.DELAY_NAMES.length == 8);

        // Walidacja
        check("poprawny wpis", ScheduledLogic.validate(
                "+48600100200", "Cześć", now + 3600000, now) == null);
        check("brak numeru", ScheduledLogic.validate(
                "", "Cześć", now + 1000, now) != null);
        check("pusta treść", ScheduledLogic.validate(
                "600100200", "   ", now + 1000, now) != null);
        check("czas przeszły", ScheduledLogic.validate(
                "600100200", "Cześć", now - 1, now) != null);
        check("czas równy teraz", ScheduledLogic.validate(
                "600100200", "Cześć", now, now) != null);
        check("za daleko w przyszłość", ScheduledLogic.validate(
                "600100200", "Cześć", now + ScheduledLogic.MAX_AHEAD_MS + 1,
                now) != null);

        // Data+godzina z dialogów
        long t = ScheduledLogic.millisFor(2027, 0, 15, 9, 30);
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        check("millisFor pola", c.get(Calendar.YEAR) == 2027
                && c.get(Calendar.MONTH) == 0
                && c.get(Calendar.DAY_OF_MONTH) == 15
                && c.get(Calendar.HOUR_OF_DAY) == 9
                && c.get(Calendar.MINUTE) == 30
                && c.get(Calendar.SECOND) == 0);

        // Sortowanie, zaległe, najbliższy termin
        ScheduledLogic.Entry a = new ScheduledLogic.Entry(
                1, "111", "A", "pierwsza", now + 5000, now);
        ScheduledLogic.Entry b = new ScheduledLogic.Entry(
                2, "222", "B", "zaległa", now - 5000, now);
        ScheduledLogic.Entry d = new ScheduledLogic.Entry(
                3, "333", "C", "druga", now + 1000, now);
        List<ScheduledLogic.Entry> list = Arrays.asList(a, b, d);
        List<ScheduledLogic.Entry> sorted = ScheduledLogic.sorted(list);
        check("sortowanie po czasie", sorted.get(0) == b
                && sorted.get(1) == d && sorted.get(2) == a);
        check("zaległe tylko b", ScheduledLogic.due(list, now).size() == 1
                && ScheduledLogic.due(list, now).get(0) == b);
        check("najbliższy przyszły", ScheduledLogic.nextWhen(list, now) == now + 1000);
        check("brak przyszłych", ScheduledLogic.nextWhen(
                Collections.singletonList(b), now) == -1);
        check("pusta lista", ScheduledLogic.sorted(null).isEmpty()
                && ScheduledLogic.due(null, now).isEmpty()
                && ScheduledLogic.nextWhen(null, now) == -1);

        // Id i kody żądań
        check("findById", ScheduledLogic.findById(list, 2) == b
                && ScheduledLogic.findById(list, 99) == null);
        long id1 = ScheduledLogic.newId(list, now, 7);
        check("newId unikalne", ScheduledLogic.findById(list, id1) == null);
        List<ScheduledLogic.Entry> withId = new ArrayList<>(list);
        withId.add(new ScheduledLogic.Entry(id1, "9", "", "x", now + 1, now));
        check("newId omija kolizję",
                ScheduledLogic.newId(withId, now, 7) != id1);
        check("requestCode dodatni i stabilny",
                ScheduledLogic.requestCode(id1) > 0
                        && ScheduledLogic.requestCode(id1)
                                == ScheduledLogic.requestCode(id1)
                        && ScheduledLogic.requestCode(0) == 1);

        // Serializacja: polskie znaki, tabulatory, nowe linie, ukośniki
        ScheduledLogic.Entry tricky = new ScheduledLogic.Entry(
                42, "+48 600 100 200", "Żółw Łódź",
                "Cześć!\nDruga linia\tz tabulatorem \\ i \"cudzysłowem\" ąęść",
                now + 60000, now);
        String encoded = ScheduledLogic.encode(Arrays.asList(tricky, a));
        List<ScheduledLogic.Entry> back = ScheduledLogic.decode(encoded);
        check("roundtrip liczba", back.size() == 2);
        check("roundtrip treść", back.get(0).body.equals(tricky.body));
        check("roundtrip tytuł i adres", back.get(0).title.equals("Żółw Łódź")
                && back.get(0).address.equals("+48 600 100 200"));
        check("roundtrip czasy", back.get(0).when == now + 60000
                && back.get(0).created == now && back.get(0).id == 42);
        check("pusta lista koduje się pusto",
                ScheduledLogic.encode(Collections.<ScheduledLogic.Entry>emptyList()).isEmpty()
                        && ScheduledLogic.decode("").isEmpty()
                        && ScheduledLogic.decode(null).isEmpty());
        check("uszkodzone linie pomijane",
                ScheduledLogic.decode("śmieci\n1\t2\n" + encoded).size() == 2);
        check("escape/unescape", ScheduledLogic.unescape(
                ScheduledLogic.escape("a\\tb\nc\td")).equals("a\\tb\nc\td"));

        // Stany wpisu (v0.14.0): serializacja stanu i metadanych
        ScheduledLogic.Entry failedEntry = new ScheduledLogic.Entry(
                50, "600100200", "Anna", "treść", now - 1000, now - 2000);
        failedEntry.state = ScheduledLogic.FAILED;
        failedEntry.claimAt = now - 900;
        failedEntry.finishedAt = now - 800;
        failedEntry.msgId = 12345;
        failedEntry.error = "brak zasięgu\tna serio\ntak";
        List<ScheduledLogic.Entry> stateBack = ScheduledLogic.decode(
                ScheduledLogic.encode(Arrays.asList(failedEntry)));
        check("roundtrip stanu nieudanego", stateBack.size() == 1
                && stateBack.get(0).state == ScheduledLogic.FAILED
                && stateBack.get(0).claimAt == now - 900
                && stateBack.get(0).finishedAt == now - 800
                && stateBack.get(0).msgId == 12345
                && stateBack.get(0).error.equals(failedEntry.error)
                && stateBack.get(0).body.equals("treść"));

        // Kompatybilność: stara linia bez stanu = oczekująca
        String legacy = "7\t" + (now + 5000) + "\t" + now
                + "\t600100200\tAnna\tStara treść";
        List<ScheduledLogic.Entry> legacyBack = ScheduledLogic.decode(legacy);
        check("stara linia = oczekująca", legacyBack.size() == 1
                && legacyBack.get(0).state == ScheduledLogic.PENDING
                && legacyBack.get(0).body.equals("Stara treść")
                && legacyBack.get(0).error.isEmpty());

        // Decyzje claim: termin, wyścig z edycją, idempotencja
        ScheduledLogic.Entry pending = new ScheduledLogic.Entry(
                60, "600", "", "x", now + 3600000, now);
        check("claim przed terminem = czekaj",
                ScheduledLogic.claimDecision(pending, now, false)
                        == ScheduledLogic.CLAIM_WAIT);
        check("claim przed terminem z force = wysyłaj",
                ScheduledLogic.claimDecision(pending, now, true)
                        == ScheduledLogic.CLAIM_SEND);
        check("claim po terminie = wysyłaj",
                ScheduledLogic.claimDecision(pending, now + 3600000, false)
                        == ScheduledLogic.CLAIM_SEND);
        check("claim w tolerancji minuty = wysyłaj",
                ScheduledLogic.claimDecision(pending,
                        now + 3600000 - 30000, false)
                        == ScheduledLogic.CLAIM_SEND);
        pending.state = ScheduledLogic.SENDING;
        pending.claimAt = now;
        check("drugi wyzwalacz przy wysyłana = pomiń",
                ScheduledLogic.claimDecision(pending, now + 1000, false)
                        == ScheduledLogic.CLAIM_SKIP);
        check("wysyłana po 15 min = niepewna",
                ScheduledLogic.claimDecision(pending,
                        now + ScheduledLogic.STALE_SENDING_MS + 1, false)
                        == ScheduledLogic.CLAIM_STALE_FAIL
                        && ScheduledLogic.isStaleSending(pending,
                                now + ScheduledLogic.STALE_SENDING_MS + 1));
        pending.state = ScheduledLogic.SENT;
        check("wysłana = pomiń",
                ScheduledLogic.claimDecision(pending, now + 9999999, true)
                        == ScheduledLogic.CLAIM_SKIP);
        pending.state = ScheduledLogic.FAILED;
        check("nieudana = pomiń (ponowienie tylko ręczne)",
                ScheduledLogic.claimDecision(pending, now + 9999999, true)
                        == ScheduledLogic.CLAIM_SKIP);
        check("claim null = pomiń",
                ScheduledLogic.claimDecision(null, now, true)
                        == ScheduledLogic.CLAIM_SKIP);

        // due/nextWhen tylko dla oczekujących
        ScheduledLogic.Entry dueFailed = new ScheduledLogic.Entry(
                61, "600", "", "x", now - 1000, now);
        dueFailed.state = ScheduledLogic.FAILED;
        ScheduledLogic.Entry duePending = new ScheduledLogic.Entry(
                62, "600", "", "x", now - 1000, now);
        check("due pomija nieudane",
                ScheduledLogic.due(Arrays.asList(dueFailed, duePending), now)
                        .size() == 1);
        ScheduledLogic.Entry futureFailed = new ScheduledLogic.Entry(
                63, "600", "", "x", now + 5000, now);
        futureFailed.state = ScheduledLogic.FAILED;
        check("nextWhen pomija nieudane",
                ScheduledLogic.nextWhen(
                        Collections.singletonList(futureFailed), now) == -1);

        // Czyszczenie starych wysłanych
        ScheduledLogic.Entry oldSent = new ScheduledLogic.Entry(
                64, "600", "", "x", now - 1000, now - 2000);
        oldSent.state = ScheduledLogic.SENT;
        oldSent.finishedAt = now;
        check("świeża wysłana zostaje",
                !ScheduledLogic.sentExpired(oldSent, now + 1000));
        check("wysłana po 7 dniach do czyszczenia",
                ScheduledLogic.sentExpired(oldSent,
                        now + ScheduledLogic.SENT_KEEP_MS + 1));

        // requestCode nigdy ujemny (też dla skrajnych id)
        check("requestCode dodatni dla skrajnych id",
                ScheduledLogic.requestCode(Long.MIN_VALUE) > 0
                        && ScheduledLogic.requestCode(-1) > 0);

        System.out.println("ScheduledLogicTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
