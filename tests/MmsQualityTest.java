package pl.piotr.wiadomosci;

/** Testy JVM wyboru jakości MMS i planu kompresji (MmsQuality). */
public class MmsQualityTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        // Limity opcji zgodne z ustaleniami (cała wiadomość z nagłówkami).
        check("Oszczędna 100 KB", MmsQuality.targetBytes(MmsQuality.ECO) == 100 * 1024);
        check("Wysoka 280 KB", MmsQuality.targetBytes(MmsQuality.HIGH) == 280 * 1024);
        check("Maksymalna 580 KB", MmsQuality.targetBytes(MmsQuality.MAX) == 580 * 1024);
        check("domyślna Wysoka", MmsQuality.DEFAULT == MmsQuality.HIGH);
        check("nieznana jakość = Wysoka", MmsQuality.safe(99) == MmsQuality.HIGH
                && MmsQuality.safe(-1) == MmsQuality.HIGH);

        // Rozdzielczości opcji.
        check("Oszczędna 800 px", MmsQuality.maxImageDim(MmsQuality.ECO) == 800);
        check("Wysoka 1280 px", MmsQuality.maxImageDim(MmsQuality.HIGH) == 1280);
        check("Maksymalna 1920 px", MmsQuality.maxImageDim(MmsQuality.MAX) == 1920);
        check("Maksymalna wyższa jakość JPEG niż Wysoka",
                MmsQuality.jpegQualityStart(MmsQuality.MAX)
                        > MmsQuality.jpegQualityStart(MmsQuality.HIGH));

        // Budżet załącznika: zapas na nagłówki i tekst, podłoga połowy celu.
        check("budżet Wysokiej bez tekstu",
                MmsQuality.mediaBudgetBytes(MmsQuality.HIGH, 0)
                        == 280 * 1024 - MmsQuality.HEADER_RESERVE_BYTES);
        check("budżet maleje z tekstem",
                MmsQuality.mediaBudgetBytes(MmsQuality.HIGH, 1000)
                        == MmsQuality.mediaBudgetBytes(MmsQuality.HIGH, 0) - 1000);
        check("budżet nie poniżej połowy celu",
                MmsQuality.mediaBudgetBytes(MmsQuality.ECO, 1000000)
                        == MmsQuality.targetBytes(MmsQuality.ECO) / 2);
        check("budżet Maksymalnej pod limitem Orange 600 KB",
                MmsQuality.mediaBudgetBytes(MmsQuality.MAX, 0) < 600 * 1024);
        check("budżet Wysokiej pod limitem 300 KB",
                MmsQuality.mediaBudgetBytes(MmsQuality.HIGH, 0) < 300 * 1024);

        // Skalowanie: proporcje, brak powiększania małych zdjęć.
        int[] big = MmsQuality.scaledDimensions(4000, 3000, 1280);
        check("4000x3000 -> 1280x960", big[0] == 1280 && big[1] == 960);
        int[] small = MmsQuality.scaledDimensions(640, 480, 1920);
        check("małe zdjęcie bez powiększania", small[0] == 640 && small[1] == 480);
        int[] portrait = MmsQuality.scaledDimensions(3000, 4000, 800);
        check("pion 3000x4000 -> 600x800", portrait[0] == 600 && portrait[1] == 800);
        int[] exact = MmsQuality.scaledDimensions(1280, 720, 1280);
        check("dokładny limit bez zmian", exact[0] == 1280 && exact[1] == 720);

        // Próbkowanie dekodowania.
        check("sample 4000px do 1280 = 2",
                MmsQuality.sampleSize(4000, 3000, 1280) == 2);
        check("sample 8000px do 800 = 8",
                MmsQuality.sampleSize(8000, 6000, 800) == 8);
        check("sample małego zdjęcia = 1",
                MmsQuality.sampleSize(640, 480, 1280) == 1);

        // Plan prób kompresji: start od limitu opcji i jakości startowej,
        // monotonicznie słabszy, kończy się awaryjnie małym rozmiarem.
        for (int q = MmsQuality.ECO; q <= MmsQuality.MAX; q++) {
            int[][] attempts = MmsQuality.compressionAttempts(q, 4000, 3000);
            check("próby " + MmsQuality.name(q) + ": pierwsza = limit opcji",
                    attempts[0][0] == MmsQuality.maxImageDim(q)
                            && attempts[0][1] == MmsQuality.jpegQualityStart(q));
            boolean monotonic = true;
            for (int i = 1; i < attempts.length; i++) {
                if (attempts[i][0] > attempts[i - 1][0]
                        || (attempts[i][0] == attempts[i - 1][0]
                                && attempts[i][1] > attempts[i - 1][1])) {
                    monotonic = false;
                }
            }
            check("próby " + MmsQuality.name(q) + ": monotoniczne", monotonic);
            int[] last = attempts[attempts.length - 1];
            check("próby " + MmsQuality.name(q) + ": awaryjny koniec 128 px",
                    last[0] == 128 && last[1] <= 32);
        }
        // Małe zdjęcie: próby nie przekraczają jego rozmiaru.
        int[][] smallAttempts =
                MmsQuality.compressionAttempts(MmsQuality.MAX, 640, 480);
        check("małe zdjęcie: próby bez powiększania",
                smallAttempts[0][0] == 640);

        // Wideo i głosówki wg jakości.
        check("wideo Oszczędna 15 s", MmsQuality.videoMaxDurationMs(MmsQuality.ECO) == 15000);
        check("wideo Wysoka 30 s", MmsQuality.videoMaxDurationMs(MmsQuality.HIGH) == 30000);
        check("wideo Maksymalna 60 s", MmsQuality.videoMaxDurationMs(MmsQuality.MAX) == 60000);
        check("głos Oszczędna 1 min", MmsQuality.voiceMaxDurationMs(MmsQuality.ECO) == 60000);
        check("głos Wysoka 2 min", MmsQuality.voiceMaxDurationMs(MmsQuality.HIGH) == 120000);
        check("głos Maksymalna 4 min", MmsQuality.voiceMaxDurationMs(MmsQuality.MAX) == 240000);
        // AMR-NB 12,2 kb/s = ok. 1525 B/s: nagranie maks. długości mieści się w budżecie.
        for (int q = MmsQuality.ECO; q <= MmsQuality.MAX; q++) {
            long amrBytes = MmsQuality.voiceMaxDurationMs(q) / 1000 * 1525;
            check("głos " + MmsQuality.name(q) + " mieści się w budżecie",
                    amrBytes <= MmsQuality.voiceMaxFileBytes(q));
        }

        // Ponowienie w Wysokiej tylko po Maksymalnej.
        check("ponowienie tylko dla Maksymalnej",
                MmsQuality.shouldOfferRetryInHigh(MmsQuality.MAX)
                        && !MmsQuality.shouldOfferRetryInHigh(MmsQuality.HIGH)
                        && !MmsQuality.shouldOfferRetryInHigh(MmsQuality.ECO));

        // Opisy zawierają limity i ostrzeżenie dla Maksymalnej.
        check("opis Maksymalnej ostrzega o innych sieciach",
                MmsQuality.DESCRIPTIONS[MmsQuality.MAX].contains("innych"));
        check("describe Wysokiej", MmsQuality.describe(MmsQuality.HIGH)
                .contains("280 KB"));

        // Twarda bramka rozmiaru całego PDU (v0.14.1): limity dziesiętne
        // pod operatorów, błąd z propozycją niższej jakości / skrócenia.
        check("twardy limit Oszczędnej ok. 100 KB",
                MmsQuality.hardLimitBytes(MmsQuality.ECO) == 105_000);
        check("twardy limit Wysokiej 295 KB < 300 KB operatora",
                MmsQuality.hardLimitBytes(MmsQuality.HIGH) == 295_000);
        check("twardy limit Maksymalnej 595 KB < 600 KB operatora",
                MmsQuality.hardLimitBytes(MmsQuality.MAX) == 595_000);
        for (int q = MmsQuality.ECO; q <= MmsQuality.MAX; q++) {
            check("PDU w limicie " + MmsQuality.name(q) + " przechodzi",
                    MmsQuality.checkPduSize(q,
                            MmsQuality.hardLimitBytes(q), 100) == null);
            check("PDU ponad limit " + MmsQuality.name(q) + " odrzucone",
                    MmsQuality.checkPduSize(q,
                            MmsQuality.hardLimitBytes(q) + 1, 100) != null);
            // Budżet załącznika + nagłówki mieści się w bramce bez tekstu.
            check("budżet+nagłówki w bramce " + MmsQuality.name(q),
                    MmsQuality.checkPduSize(q,
                            MmsQuality.mediaBudgetBytes(q, 0)
                                    + MmsQuality.HEADER_RESERVE_BYTES, 0) == null);
        }
        String tooBigHigh = MmsQuality.checkPduSize(MmsQuality.HIGH, 400_000, 100);
        check("błąd Wysokiej proponuje Oszczędną",
                tooBigHigh != null && tooBigHigh.contains("Oszczędna")
                        && tooBigHigh.contains("Wysoka"));
        String tooBigMax = MmsQuality.checkPduSize(MmsQuality.MAX, 700_000, 100);
        check("błąd Maksymalnej proponuje Wysoką",
                tooBigMax != null && tooBigMax.contains("Wysoka"));
        String longText = MmsQuality.checkPduSize(MmsQuality.HIGH, 400_000, 300_000);
        check("długi tekst: komunikat o skróceniu tekstu",
                longText != null && longText.contains("skróć"));
        String tooBigEco = MmsQuality.checkPduSize(MmsQuality.ECO, 200_000, 100);
        check("błąd Oszczędnej bez niższej jakości",
                tooBigEco != null && tooBigEco.contains("Skróć"));
        // Długi podpis + zdjęcie w budżecie podłogowym przekracza bramkę
        // (audyt A7: wcześniej operator odrzucał/przycinał po cichu).
        int floorBudget = MmsQuality.mediaBudgetBytes(MmsQuality.HIGH, 200_000);
        check("długi tekst + załącznik łapie bramka",
                MmsQuality.checkPduSize(MmsQuality.HIGH,
                        floorBudget + 200_000 + 1024, 200_000) != null);

        System.out.println("MmsQualityTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
