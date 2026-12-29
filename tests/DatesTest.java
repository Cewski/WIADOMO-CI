package pl.piotr.wiadomosci;

import java.util.Calendar;

/** Testy JVM formatowania dat (separator Dziś/Wczoraj, lista rozmów). */
public class DatesTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    private static long at(int year, int month, int day, int hour, int min) {
        Calendar c = Calendar.getInstance();
        c.set(year, month - 1, day, hour, min, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static void main(String[] args) {
        long now = at(2026, 12, 29, 11, 37);
        check("dziś", "Dziś".equals(Dates.formatDayLabel(at(2026, 12, 29, 8, 0), now)));
        check("wczoraj", "Wczoraj".equals(Dates.formatDayLabel(at(2026, 12, 28, 23, 59), now)));
        check("wczoraj przez granicę roku",
                "Wczoraj".equals(Dates.formatDayLabel(at(2025, 12, 31, 12, 0),
                        at(2026, 1, 1, 9, 0))));
        String older = Dates.formatDayLabel(at(2026, 12, 20, 12, 0), now);
        check("starsza data z rokiem", older.contains("2026") && older.contains("20"));
        check("lista: dziś = godzina",
                Dates.formatDate(at(2026, 12, 29, 9, 5), now).matches("\\d{1,2}:\\d{2}"));
        check("lista: ten rok bez roku",
                !Dates.formatDate(at(2026, 6, 15, 9, 5), now).contains("2026"));
        check("lista: inny rok z rokiem",
                Dates.formatDate(at(2025, 6, 15, 9, 5), now).contains("2025"));
        check("lista: zero = pusto", Dates.formatDate(0, now).isEmpty());
        check("godzina HH:mm", Dates.formatTime(at(2026, 12, 29, 9, 5)).matches("\\d{1,2}:05"));

        System.out.println("DatesTest: " + passed + " OK, " + failed + " FAIL");
        if (failed > 0) System.exit(1);
    }
}
