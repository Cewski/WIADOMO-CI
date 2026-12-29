package pl.piotr.wiadomosci;

/** Testy JVM planu kompresji wideo do limitu MMS (VideoPlan). */
public class VideoPlanTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        // Krótki klip 3 s Full HD: duża rozdzielczość, mieści się w limicie.
        VideoPlan.Plan short3 = VideoPlan.plan(1920, 1080, 3000, true);
        check("3 s: najdłuższy bok 640", Math.max(short3.outWidth, short3.outHeight) == 640);
        check("3 s: proporcje 16:9", short3.outWidth == 640 && short3.outHeight == 360);
        check("3 s: bez przycinania", !short3.trimmed && short3.durationMs == 3000);
        check("3 s: szacunek w limicie", short3.estimatedBytes <= VideoPlan.MAX_BYTES);
        check("3 s: dźwięk 24 kb/s", short3.audioBitrate == 24000);
        check("3 s: 24 fps", short3.fps == 24);

        // Typowe wideo z kamery 10 s: ok. 352 px, nadal w limicie.
        VideoPlan.Plan ten = VideoPlan.plan(1920, 1080, 10000, true);
        check("10 s: bok 320-352", Math.max(ten.outWidth, ten.outHeight) >= 320
                && Math.max(ten.outWidth, ten.outHeight) <= 352);
        check("10 s: szacunek <= cel + narzut",
                ten.estimatedBytes <= VideoPlan.TARGET_BYTES + VideoPlan.OVERHEAD_BYTES);
        check("10 s: bitrate obrazu sensowny",
                ten.videoBitrate >= 120000 && ten.videoBitrate <= 260000);

        // Długie nagranie 2 minuty: przycięte do 30 s.
        VideoPlan.Plan long120 = VideoPlan.plan(1280, 720, 120000, true);
        check("120 s: przycięte", long120.trimmed);
        check("120 s: długość <= 30 s", long120.durationMs <= 30000);
        check("120 s: szacunek w limicie", long120.estimatedBytes <= VideoPlan.MAX_BYTES);
        check("120 s: mała rozdzielczość", Math.max(long120.outWidth, long120.outHeight) <= 320);
        check("120 s: mniej fps", long120.fps <= 20);

        // Pionowe wideo: proporcje zachowane, wymiary parzyste.
        VideoPlan.Plan portrait = VideoPlan.plan(1080, 1920, 8000, true);
        check("pion: wysokość > szerokość", portrait.outHeight > portrait.outWidth);
        check("pion: wymiary parzyste",
                portrait.outWidth % 2 == 0 && portrait.outHeight % 2 == 0);
        check("pion: min. 96 px", portrait.outWidth >= 96 && portrait.outHeight >= 96);

        // Mały oryginał nie jest powiększany.
        VideoPlan.Plan small = VideoPlan.plan(320, 240, 5000, false);
        check("mały oryginał bez powiększania",
                small.outWidth == 320 && small.outHeight == 240);
        check("bez dźwięku: audioBitrate 0", small.audioBitrate == 0);

        // Nieznana długość i wymiary: bezpieczne wartości domyślne.
        VideoPlan.Plan unknown = VideoPlan.plan(0, 0, 0, true);
        check("nieznane dane: plan istnieje", unknown.outWidth > 0 && unknown.outHeight > 0);
        check("nieznane dane: długość <= 30 s", unknown.durationMs <= 30000);
        check("nieznane dane: szacunek w limicie",
                unknown.estimatedBytes <= VideoPlan.MAX_BYTES);

        // Bardzo długie wideo bez dźwięku też mieści się w limicie.
        VideoPlan.Plan silent = VideoPlan.plan(640, 480, 600000, false);
        check("600 s bez dźwięku: przycięte i w limicie",
                silent.trimmed && silent.estimatedBytes <= VideoPlan.MAX_BYTES);

        // Ponowna próba z mniejszym bitrate (scale) daje mniejszy szacunek.
        VideoPlan.Plan retry = VideoPlan.plan(1920, 1080, 10000, true, 0.7);
        check("retry scale 0,7: mniejszy bitrate", retry.videoBitrate < ten.videoBitrate);
        check("retry scale 0,7: mniejszy szacunek", retry.estimatedBytes < ten.estimatedBytes);

        // Każdy plan mieści się w twardym limicie (siatka czasów).
        for (long ms = 1000; ms <= 180000; ms += 7000) {
            VideoPlan.Plan p = VideoPlan.plan(1920, 1080, ms, true);
            check("plan " + ms + " ms w limicie",
                    p.estimatedBytes <= VideoPlan.MAX_BYTES);
            check("plan " + ms + " ms bitrate >= min",
                    p.videoBitrate >= VideoPlan.MIN_VIDEO_BITRATE);
        }

        // Wysyłka bez transkodowania tylko dla małego MP4.
        check("asIs mały mp4", VideoPlan.canSendAsIs(200 * 1024, "video/mp4", 640, 360, 10000));
        check("asIs za duży plik nie", !VideoPlan.canSendAsIs(400 * 1024, "video/mp4", 640, 360, 10000));
        check("asIs webm nie", !VideoPlan.canSendAsIs(100 * 1024, "video/webm", 640, 360, 10000));
        check("asIs za długi nie", !VideoPlan.canSendAsIs(100 * 1024, "video/mp4", 640, 360, 60000));
        check("asIs za duża rozdzielczość nie",
                !VideoPlan.canSendAsIs(100 * 1024, "video/mp4", 1920, 1080, 10000));
        check("asIs pusty plik nie", !VideoPlan.canSendAsIs(0, "video/mp4", 640, 360, 10000));

        // Formatowanie po polsku.
        check("czas 0:10", "0:10".equals(VideoPlan.formatDuration(10000)));
        check("czas 1:05", "1:05".equals(VideoPlan.formatDuration(65000)));
        check("rozmiar KB", "280 KB".equals(VideoPlan.formatSize(280 * 1024)));
        check("rozmiar MB z przecinkiem", "1,5 MB".equals(VideoPlan.formatSize(1536 * 1024)));
        check("opis planu", ten.describe().contains("×") && ten.describe().contains("KB"));

        // Komunikat o jakości: kompresja, przycinanie, bez kompresji.
        String msg = VideoPlan.qualityMessage(long120, 120000, 40L * 1024 * 1024, false);
        check("komunikat wspomina limit MMS", msg.contains("limit"));
        check("komunikat wspomina przycięcie", msg.contains("przycięte"));
        String msgAsIs = VideoPlan.qualityMessage(ten, 10000, 200 * 1024, true);
        check("komunikat bez kompresji", msgAsIs.contains("bez kompresji"));

        // Jakości MMS: Oszczędna ~100 KB/15 s, Maksymalna ~580 KB/60 s.
        check("limit Oszczędnej", VideoPlan.targetBytes(MmsQuality.ECO) == 100 * 1024);
        check("limit Maksymalnej", VideoPlan.targetBytes(MmsQuality.MAX) == 580 * 1024);
        VideoPlan.Plan eco = VideoPlan.plan(1920, 1080, 60000, true, MmsQuality.ECO);
        check("eco przycina do maks. 15 s (dłuższe mocniej, by zmieścić 100 KB)",
                eco.durationMs <= 15000 && eco.trimmed);
        check("eco szacunek w limicie", eco.estimatedBytes <= VideoPlan.maxBytes(MmsQuality.ECO));
        VideoPlan.Plan max = VideoPlan.plan(1920, 1080, 120000, true, MmsQuality.MAX);
        check("max przycina do 60 s", max.durationMs == 60000);
        check("max szacunek w limicie", max.estimatedBytes <= VideoPlan.maxBytes(MmsQuality.MAX));
        VideoPlan.Plan max10 = VideoPlan.plan(1920, 1080, 10000, true, MmsQuality.MAX);
        VideoPlan.Plan high10 = VideoPlan.plan(1920, 1080, 10000, true, MmsQuality.HIGH);
        check("max lepsza jakość niż wysoka",
                max10.videoBitrate > high10.videoBitrate
                        && Math.max(max10.outWidth, max10.outHeight)
                                >= Math.max(high10.outWidth, high10.outHeight));
        check("asIs max dopuszcza 500 KB mp4",
                VideoPlan.canSendAsIs(500 * 1024, "video/mp4", 1280, 720, 20000,
                        MmsQuality.MAX));
        check("asIs wysoka odrzuca 500 KB",
                !VideoPlan.canSendAsIs(500 * 1024, "video/mp4", 1280, 720, 20000,
                        MmsQuality.HIGH));
        check("asIs eco odrzuca 200 KB",
                !VideoPlan.canSendAsIs(200 * 1024, "video/mp4", 640, 360, 10000,
                        MmsQuality.ECO));
        String msgMax = VideoPlan.qualityMessage(max, 120000, 40L * 1024 * 1024,
                false, MmsQuality.MAX);
        check("komunikat max wspomina jakość i limit",
                msgMax.contains("Maksymalna") && msgMax.contains("580"));

        System.out.println("VideoPlanTest: " + passed + " OK, " + failed + " FAIL");
        if (failed > 0) System.exit(1);
    }
}
