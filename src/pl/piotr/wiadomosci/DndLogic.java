package pl.piotr.wiadomosci;

import java.util.Calendar;

/**
 * Czysta logika trybu „nie przeszkadzać” w aplikacji (harmonogram
 * godzin, np. 22:00–07:00 przez północ). Bez zależności od Androida —
 * testowalna na JVM (tests/DndLogicTest.java).
 *
 * Zasady: przedział jest domknięty od strony początku i otwarty od
 * strony końca ([od, do)), więc o godzinie końca powiadomienia już
 * działają. Gdy „od” == „do”, tryb jest nieaktywny (brak przedziału),
 * a nie całodobowy — tak użytkownik nie wyciszy się przypadkiem.
 */
public final class DndLogic {
    private DndLogic() {}

    public static final int DEFAULT_FROM = 22 * 60; // 22:00
    public static final int DEFAULT_TO = 7 * 60;    // 07:00

    /** Normalizuje minuty doby do zakresu 0..1439. */
    public static int normalize(int minutes) {
        int m = minutes % (24 * 60);
        return m < 0 ? m + 24 * 60 : m;
    }

    /** Minuty od północy dla podanego czasu (strefa lokalna). */
    public static int minutesOfDay(long millis) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    /** Czy harmonogram jest aktywny o podanej minucie doby. */
    public static boolean isActive(boolean enabled, int from, int to, int nowMinutes) {
        if (!enabled) return false;
        int f = normalize(from);
        int t = normalize(to);
        int now = normalize(nowMinutes);
        if (f == t) return false;
        if (f < t) return now >= f && now < t;      // w ciągu dnia, np. 13:00–15:00
        return now >= f || now < t;                  // przez północ, np. 22:00–07:00
    }

    /**
     * Czy wyciszyć powiadomienie: tryb aktywny i rozmowa nie jest
     * objęta wyjątkiem dla przypiętych rozmów.
     */
    public static boolean shouldSilence(boolean enabled, int from, int to,
                                        int nowMinutes, boolean pinned,
                                        boolean allowPinned) {
        if (pinned && allowPinned) return false;
        return isActive(enabled, from, to, nowMinutes);
    }

    /** „22:00” z minut doby. */
    public static String format(int minutes) {
        int m = normalize(minutes);
        int h = m / 60;
        int min = m % 60;
        return (h < 10 ? "0" : "") + h + ":" + (min < 10 ? "0" : "") + min;
    }

    /** Opis harmonogramu po polsku, np. „22:00–07:00 (przez północ)”. */
    public static String describe(boolean enabled, int from, int to) {
        if (!enabled) return "Wyłączony";
        int f = normalize(from);
        int t = normalize(to);
        if (f == t) {
            return format(f) + "–" + format(t)
                    + " — godziny są równe, więc tryb jest nieaktywny";
        }
        return format(f) + "–" + format(t) + (f > t ? " (przez północ)" : "");
    }
}
