package pl.piotr.wiadomosci;

/**
 * Jakość załączników MMS — czysta logika bez Androida, testowalna
 * na JVM (tests/MmsQualityTest.java).
 *
 * Limity MMS w Polsce (stan na grudzień 2026): Plus i Play ok. 300 KB
 * (307 200 B), T-Mobile 300 KB w konfiguracji / do ok. 600 KB,
 * Orange do 600 KB we własnej sieci (do innej sieci zwykle 300 KB).
 * Limit dotyczy CAŁEJ wiadomości razem z nagłówkami i tekstem, dlatego
 * budżet na sam załącznik jest mniejszy o zapas na nagłówki/tekst.
 */
public final class MmsQuality {
    private MmsQuality() {}

    public static final int ECO = 0;    // Oszczędna
    public static final int HIGH = 1;   // Wysoka (domyślna)
    public static final int MAX = 2;    // Maksymalna
    public static final int DEFAULT = HIGH;

    public static final String[] NAMES = {"Oszczędna", "Wysoka", "Maksymalna"};

    /** Opisy opcji do ustawień (z limitem i ostrzeżeniem dla Maksymalnej). */
    public static final String[] DESCRIPTIONS = {
            "Oszczędna — ok. 100 KB, maks. 800 px. Szybka wysyłka, "
                    + "przejdzie u każdego operatora.",
            "Wysoka — ok. 280 KB, maks. 1280 px. Bezpieczna dla "
                    + "wszystkich operatorów w Polsce (limit ok. 300 KB).",
            "Maksymalna — ok. 580 KB, maks. 1920 px, wyższa jakość JPEG. "
                    + "Działa w Orange i T-Mobile (limit do ok. 600 KB); "
                    + "do innych sieci operator może zdjęcie skompresować "
                    + "albo odrzucić wiadomość.",
    };

    /** Zapas na nagłówki PDU/SMIL i część tekstową MMS. */
    public static final int HEADER_RESERVE_BYTES = 4 * 1024;

    /** Bezpieczny indeks jakości (nieznana wartość = domyślna Wysoka). */
    public static int safe(int quality) {
        return (quality < ECO || quality > MAX) ? DEFAULT : quality;
    }

    public static String name(int quality) {
        return NAMES[safe(quality)];
    }

    /** Docelowy rozmiar całego MMS (załącznik + nagłówki + tekst). */
    public static int targetBytes(int quality) {
        switch (safe(quality)) {
            case ECO: return 100 * 1024;
            case MAX: return 580 * 1024;
            default: return 280 * 1024;
        }
    }

    /**
     * Twardy limit rozmiaru CAŁEGO PDU MMS przed wysyłką (v0.14.1,
     * audyt A7): załącznik + tekst + nagłówki/SMIL. Liczony dziesiętnie
     * pod limity operatorów (Wysoka 295 000 B &lt; 300 KB, Maksymalna
     * 595 000 B &lt; 600 KB), Oszczędna ok. 100 KB z małym zapasem na
     * nagłówki ponad cel 100 KiB. PDU ponad limit NIE jest wysyłane —
     * użytkownik dostaje czytelny błąd z propozycją niższej jakości
     * albo skrócenia tekstu, zamiast odrzucenia/przycięcia u operatora.
     */
    public static int hardLimitBytes(int quality) {
        switch (safe(quality)) {
            case ECO: return 105_000;
            case MAX: return 595_000;
            default: return 295_000;
        }
    }

    /**
     * Bramka rozmiaru gotowego PDU: null = wolno wysłać, inaczej
     * czytelny komunikat błędu (po polsku, z rozmiarem, limitem
     * i propozycją). textBytes pomaga odróżnić za długi tekst
     * (niższa jakość wtedy nie pomoże) od za dużego załącznika.
     */
    public static String checkPduSize(int quality, long pduBytes,
                                      int textBytes) {
        int q = safe(quality);
        int limit = hardLimitBytes(q);
        if (pduBytes <= limit) return null;
        StringBuilder sb = new StringBuilder();
        sb.append("Wiadomość MMS jest za duża dla jakości ")
                .append(name(q)).append(": ok. ")
                .append(Math.round(pduBytes / 1024.0)).append(" KB, limit ok. ")
                .append(Math.round(limit / 1000.0)).append(" KB. ");
        if (textBytes > limit / 2) {
            sb.append("Sam tekst jest bardzo długi — skróć go i spróbuj ponownie.");
        } else if (q > ECO) {
            sb.append("Wybierz niższą jakość MMS (")
                    .append(name(q - 1))
                    .append(") albo skróć tekst/nagranie i spróbuj ponownie.");
        } else {
            sb.append("Skróć tekst albo nagranie i spróbuj ponownie.");
        }
        return sb.toString();
    }

    /**
     * Budżet na sam załącznik: cel minus zapas na nagłówki i długość
     * tekstu (UTF-8, przybliżona liczba bajtów podana przez wołającego).
     * Nigdy nie schodzi poniżej połowy celu, żeby długi tekst nie
     * zniszczył załącznika całkowicie.
     */
    public static int mediaBudgetBytes(int quality, int textBytes) {
        int target = targetBytes(quality);
        int budget = target - HEADER_RESERVE_BYTES - Math.max(0, textBytes);
        return Math.max(target / 2, budget);
    }

    /** Najdłuższy bok zdjęcia po kompresji (px); małych nie powiększamy. */
    public static int maxImageDim(int quality) {
        switch (safe(quality)) {
            case ECO: return 800;
            case MAX: return 1920;
            default: return 1280;
        }
    }

    /** Startowa jakość JPEG; adaptacyjnie obniżana do zmieszczenia się w budżecie. */
    public static int jpegQualityStart(int quality) {
        switch (safe(quality)) {
            case ECO: return 72;
            case MAX: return 90;
            default: return 82;
        }
    }

    /** Dolna granica jakości JPEG, zanim zaczniemy zmniejszać rozdzielczość. */
    public static int jpegQualityFloor(int quality) {
        switch (safe(quality)) {
            case ECO: return 42;
            case MAX: return 58;
            default: return 46;
        }
    }

    /**
     * Skaluje wymiary do najdłuższego boku maxDim, zachowując proporcje.
     * Nigdy nie powiększa oryginału; wynik co najmniej 1 px.
     */
    public static int[] scaledDimensions(int width, int height, int maxDim) {
        if (width <= 0) width = maxDim;
        if (height <= 0) height = maxDim;
        double scale = Math.min(1.0, (double) maxDim / Math.max(width, height));
        return new int[]{
                Math.max(1, (int) Math.round(width * scale)),
                Math.max(1, (int) Math.round(height * scale))};
    }

    /**
     * Krok próbkowania przy dekodowaniu (potęga dwójki): największy,
     * przy którym dłuższy bok po dekodowaniu nadal ma co najmniej
     * maxDim px — dalsze skalowanie robi już dokładny resize.
     */
    public static int sampleSize(int width, int height, int maxDim) {
        int longest = Math.max(width, height);
        int sample = 1;
        while (longest / (sample * 2) >= maxDim && sample < 32) {
            sample *= 2;
        }
        return sample;
    }

    /**
     * Kolejne próby kompresji zdjęcia: pary {najdłuższy bok, jakość JPEG}
     * od najlepszej do najsłabszej. Najpierw obniżamy jakość JPEG do
     * granicy, potem rozdzielczość krokami ~0,85 przy jakości granicznej,
     * na końcu awaryjnie mały rozmiar i niska jakość — tak, aby wynik
     * praktycznie zawsze zmieścił się w budżecie opcji.
     */
    public static int[][] compressionAttempts(int quality, int width, int height) {
        int maxDim = maxImageDim(quality);
        int startQ = jpegQualityStart(quality);
        int floorQ = jpegQualityFloor(quality);
        int[] dims = scaledDimensions(width, height, maxDim);
        int dim = Math.max(dims[0], dims[1]);
        java.util.List<int[]> attempts = new java.util.ArrayList<>();
        for (int q = startQ; q > floorQ; q -= 8) {
            attempts.add(new int[]{dim, q});
        }
        attempts.add(new int[]{dim, floorQ});
        int d = dim;
        while (d > 320) {
            d = Math.max(320, (int) Math.round(d * 0.85));
            attempts.add(new int[]{d, floorQ});
        }
        attempts.add(new int[]{256, 38});
        attempts.add(new int[]{192, 32});
        attempts.add(new int[]{128, 28});
        return attempts.toArray(new int[0][]);
    }

    /** Maksymalna długość wideo MMS dla jakości (dłuższe przycinane). */
    public static long videoMaxDurationMs(int quality) {
        switch (safe(quality)) {
            case ECO: return 15000;
            case MAX: return 60000;
            default: return 30000;
        }
    }

    /**
     * Maksymalna długość wiadomości głosowej AMR-NB 12,2 kb/s
     * (ok. 1,5 KB/s): Oszczędna 1 min, Wysoka 2 min, Maksymalna 4 min —
     * każda mieści się w budżecie swojej opcji.
     */
    public static long voiceMaxDurationMs(int quality) {
        switch (safe(quality)) {
            case ECO: return 60000;
            case MAX: return 240000;
            default: return 120000;
        }
    }

    /** Limit rozmiaru pliku głosowego (budżet załącznika bez tekstu). */
    public static int voiceMaxFileBytes(int quality) {
        return mediaBudgetBytes(quality, 0);
    }

    /** Krótki opis wyboru, np. „Wysoka (ok. 280 KB, maks. 1280 px)”. */
    public static String describe(int quality) {
        return name(quality) + " (ok. " + (targetBytes(quality) / 1024)
                + " KB, maks. " + maxImageDim(quality) + " px)";
    }

    /** Czy po niepowodzeniu warto proponować ponowienie w Wysokiej. */
    public static boolean shouldOfferRetryInHigh(int quality) {
        return safe(quality) == MAX;
    }
}
