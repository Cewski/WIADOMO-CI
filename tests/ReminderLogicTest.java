package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Testy JVM przypomnień o nieodpisanej rozmowie. */
public class ReminderLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        long now = ScheduledLogic.millisFor(2026, 11, 29, 23, 30);
        check("za godzinę", ReminderLogic.whenFor(
                ReminderLogic.IN_1_HOUR, now) == now + 3600_000L);
        check("za 3 godziny", ReminderLogic.whenFor(
                ReminderLogic.IN_3_HOURS, now) == now + 3 * 3600_000L);
        long tomorrow = ReminderLogic.whenFor(
                ReminderLogic.TOMORROW_MORNING, now);
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(tomorrow);
        check("jutro rano 8:00", c.get(Calendar.DAY_OF_MONTH) == 30
                && c.get(Calendar.HOUR_OF_DAY) == 8
                && c.get(Calendar.MINUTE) == 0);
        long early = ScheduledLogic.millisFor(2026, 11, 29, 6, 0);
        Calendar c2 = Calendar.getInstance();
        c2.setTimeInMillis(ReminderLogic.whenFor(
                ReminderLogic.TOMORROW_MORNING, early));
        check("jutro rano nawet przed 8:00 = następny dzień",
                c2.get(Calendar.DAY_OF_MONTH) == 30);
        check("nieznana opcja = godzina",
                ReminderLogic.whenFor(99, now) == now + 3600_000L);

        check("walidacja ok",
                ReminderLogic.validate("600100200", now + 1000, now) == null);
        check("walidacja brak numeru",
                ReminderLogic.validate("", now + 1000, now) != null);
        check("walidacja przeszłość",
                ReminderLogic.validate("600100200", now, now) != null);

        ReminderLogic.Entry a = new ReminderLogic.Entry(
                1, 10, "+48 600 100 200", "Anna", now + 7200_000L, now);
        ReminderLogic.Entry b = new ReminderLogic.Entry(
                2, 11, "700200300", "Bartek\tX\nY", now + 3600_000L, now);
        List<ReminderLogic.Entry> list = new ArrayList<>();
        list.add(a); list.add(b);
        check("sortowanie", ReminderLogic.sorted(list).get(0).id == 2);
        check("due", ReminderLogic.due(list, now + 3600_000L).size() == 1);
        check("findForAddress format numeru",
                ReminderLogic.findForAddress(list, "600100200") == a);
        // Zastępowanie przypomnienia tej samej rozmowy
        ReminderLogic.Entry a2 = new ReminderLogic.Entry(
                3, 10, "600100200", "Anna", now + 9999_000L, now);
        List<ReminderLogic.Entry> replaced = ReminderLogic.withAdded(list, a2);
        check("jedno na rozmowę", replaced.size() == 2
                && ReminderLogic.findForAddress(replaced, "+48600100200").id == 3);
        // Serializacja z polskimi znakami i escapowaniem
        List<ReminderLogic.Entry> back = ReminderLogic.decode(
                ReminderLogic.encode(list));
        check("roundtrip liczba", back.size() == 2);
        check("roundtrip pola", back.get(0).address.equals(a.address)
                && back.get(1).title.equals(b.title)
                && back.get(1).when == b.when && back.get(0).threadId == 10);
        check("uszkodzona linia pomijana",
                ReminderLogic.decode("śmieci\n" + ReminderLogic.encode(list)).size() == 2);
        check("pusty zapis", ReminderLogic.decode("").isEmpty()
                && ReminderLogic.decode(null).isEmpty());
        check("requestCode odrębny zakres",
                (ReminderLogic.requestCode(123) & 0x40000000) != 0);
        check("notificationId zakres",
                ReminderLogic.notificationId(5) >= 40000000);

        // Stany wpisu (v0.14.0): serializacja stanu i powodu błędu
        ReminderLogic.Entry failedEntry = new ReminderLogic.Entry(
                50, 10, "600100200", "Anna", now - 1000, now - 2000);
        failedEntry.state = ReminderLogic.FAILED;
        failedEntry.claimAt = now - 900;
        failedEntry.finishedAt = now - 800;
        failedEntry.error = "Wyciszone trybem „nie przeszkadzać”.";
        List<ReminderLogic.Entry> stateBack = ReminderLogic.decode(
                ReminderLogic.encode(java.util.Collections
                        .singletonList(failedEntry)));
        check("roundtrip stanu nieudanego", stateBack.size() == 1
                && stateBack.get(0).state == ReminderLogic.FAILED
                && stateBack.get(0).claimAt == now - 900
                && stateBack.get(0).finishedAt == now - 800
                && stateBack.get(0).error.equals(failedEntry.error));

        // Kompatybilność: stara linia bez stanu = oczekujące
        String legacy = "7\t10\t" + (now + 5000) + "\t" + now
                + "\t600100200\tAnna";
        List<ReminderLogic.Entry> legacyBack = ReminderLogic.decode(legacy);
        check("stara linia = oczekujące", legacyBack.size() == 1
                && legacyBack.get(0).state == ReminderLogic.PENDING
                && legacyBack.get(0).error.isEmpty());

        // Decyzje claim: termin, idempotencja, utknięte pokazywanie
        ReminderLogic.Entry pending = new ReminderLogic.Entry(
                60, 10, "600", "", now + 3600000, now);
        check("claim przed terminem = czekaj",
                ReminderLogic.claimDecision(pending, now, false)
                        == ReminderLogic.CLAIM_WAIT);
        check("claim po terminie = pokazuj",
                ReminderLogic.claimDecision(pending, now + 3600000, false)
                        == ReminderLogic.CLAIM_FIRE);
        pending.state = ReminderLogic.SHOWING;
        pending.claimAt = now;
        check("drugi wyzwalacz przy pokazywaniu = pomiń",
                ReminderLogic.claimDecision(pending, now + 1000, false)
                        == ReminderLogic.CLAIM_SKIP);
        check("pokazywanie po 15 min = niepewne",
                ReminderLogic.claimDecision(pending,
                        now + ReminderLogic.STALE_SHOWING_MS + 1, false)
                        == ReminderLogic.CLAIM_STALE_FAIL);
        pending.state = ReminderLogic.SHOWN;
        check("pokazane = pomiń",
                ReminderLogic.claimDecision(pending, now + 9999999, true)
                        == ReminderLogic.CLAIM_SKIP);
        pending.state = ReminderLogic.FAILED;
        check("nieudane = pomiń (ponowienie tylko ręczne)",
                ReminderLogic.claimDecision(pending, now + 9999999, true)
                        == ReminderLogic.CLAIM_SKIP);

        // due i findForAddress tylko dla oczekujących
        ReminderLogic.Entry dueFailed = new ReminderLogic.Entry(
                61, 10, "600100200", "", now - 1000, now);
        dueFailed.state = ReminderLogic.FAILED;
        check("due pomija nieudane",
                ReminderLogic.due(java.util.Collections
                        .singletonList(dueFailed), now).isEmpty());
        check("findForAddress pomija nieudane",
                ReminderLogic.findForAddress(java.util.Collections
                        .singletonList(dueFailed), "600100200") == null);

        // Czyszczenie pokazanych po dobie
        ReminderLogic.Entry shown = new ReminderLogic.Entry(
                62, 10, "600", "", now - 1000, now - 2000);
        shown.state = ReminderLogic.SHOWN;
        shown.finishedAt = now;
        check("świeże pokazane zostaje",
                !ReminderLogic.shownExpired(shown, now + 1000));
        check("pokazane po dobie do czyszczenia",
                ReminderLogic.shownExpired(shown,
                        now + ReminderLogic.SHOWN_KEEP_MS + 1));

        System.out.println("ReminderLogicTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
