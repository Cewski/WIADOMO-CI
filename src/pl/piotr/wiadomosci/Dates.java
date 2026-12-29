package pl.piotr.wiadomosci;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Formatowanie dat po polsku — czysta logika, testowalna na JVM. */
public final class Dates {
    private Dates() {}

    public static String formatDate(long millis) {
        return formatDate(millis, System.currentTimeMillis());
    }

    static String formatDate(long millis, long nowMillis) {
        if (millis <= 0) return "";
        Calendar now = Calendar.getInstance();
        now.setTimeInMillis(nowMillis);
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(millis);
        if (sameDay(now, then)) {
            return new SimpleDateFormat("HH:mm", Locale.getDefault())
                    .format(new Date(millis));
        }
        if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR)) {
            return new SimpleDateFormat("d MMM", new Locale("pl"))
                    .format(new Date(millis));
        }
        return new SimpleDateFormat("d.MM.yyyy", Locale.getDefault())
                .format(new Date(millis));
    }

    public static String formatTime(long millis) {
        return new SimpleDateFormat("HH:mm", Locale.getDefault())
                .format(new Date(millis));
    }

    /** Etykieta separatora daty: Dziś / Wczoraj / data. */
    public static String formatDayLabel(long millis) {
        return formatDayLabel(millis, System.currentTimeMillis());
    }

    static String formatDayLabel(long millis, long nowMillis) {
        Calendar now = Calendar.getInstance();
        now.setTimeInMillis(nowMillis);
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(millis);
        if (sameDay(now, then)) return "Dziś";
        now.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(now, then)) return "Wczoraj";
        return new SimpleDateFormat("d MMMM yyyy", new Locale("pl"))
                .format(new Date(millis));
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }
}
