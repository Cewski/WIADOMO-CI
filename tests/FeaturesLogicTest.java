package pl.piotr.wiadomosci;

/** Testy JVM funkcji v0.22.0 (OTP, promocje, reakcje iOS, linki). */
public class FeaturesLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; }
        else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        // OTP
        check("otp blik", "123456".equals(FeaturesLogic.extractOtp(
                "Twój kod BLIK to 123456. Nie udostępniaj go.")));
        check("otp split", "123456".equals(FeaturesLogic.extractOtp(
                "Kod weryfikacyjny: 123-456")));
        check("otp 4 cyfry", "9876".equals(FeaturesLogic.extractOtp(
                "Kod do logowania: 9876")));
        check("brak kontekstu = brak kodu",
                FeaturesLogic.extractOtp("Zadzwoń 512345678") == null);
        check("kwota nie kod",
                FeaturesLogic.extractOtp("Przelew 123456 zł wykonany") == null);
        check("otp wygasły", FeaturesLogic.otpExpired("Kod: 123456",
                1000, 1000 + 2L * 24 * 3600 * 1000, 1));
        check("otp świeży", !FeaturesLogic.otpExpired("Kod: 123456",
                1000, 1000 + 3600 * 1000, 1));
        check("otp wyłączone", !FeaturesLogic.otpExpired("Kod: 123456",
                1000, Long.MAX_VALUE / 2, 0));

        // Promocje (tylko auto-czyszczenie)
        check("promocja", FeaturesLogic.isPromoSnippet(
                "Wielka promocja -50% tylko dziś!"));
        check("nie promocja", !FeaturesLogic.isPromoSnippet(
                "Cześć, co słychać?"));
        check("promocja null", !FeaturesLogic.isPromoSnippet(null));

        // Reakcje iOS
        FeaturesLogic.Reaction r = FeaturesLogic.parseIosReaction(
                "Polubił(a) „Do zobaczenia jutro”");
        check("reakcja serce", r != null && "❤️".equals(r.emoji)
                && "Do zobaczenia jutro".equals(r.quoted));
        r = FeaturesLogic.parseIosReaction("Laughed at “Haha dobre”");
        check("reakcja śmiech", r != null && "😂".equals(r.emoji));
        r = FeaturesLogic.parseIosReaction("Liked “OK”");
        check("reakcja kciuk", r != null && "👍".equals(r.emoji));
        check("zwykły sms nie reakcja",
                FeaturesLogic.parseIosReaction("Cześć, co tam?") == null);
        check("cytat bez czasownika nie reakcja",
                FeaturesLogic.parseIosReaction("Powiedział „cześć” wczoraj")
                        == null);

        // Cytat
        check("cytat", FeaturesLogic.quoteText("Hej\ntam").startsWith("> Hej tam\n"));

        // Linki (ostrzeżenie o nieznanym nadawcy)
        check("link", FeaturesLogic.hasLink("Zobacz https://example.pl/x"));
        check("brak linku", !FeaturesLogic.hasLink("Cześć, co tam?"));
        check("domena", "example.pl".equals(
                FeaturesLogic.firstLinkDomain("https://www.example.pl/a?b=1")));

        // Auto-odpowiedź
        check("auto tak", FeaturesLogic.shouldAutoReply(true,
                "+48512345678", false, 0, 100000, 6));
        check("auto firma nie", !FeaturesLogic.shouldAutoReply(true,
                "Orange", false, 0, 100000, 6));
        check("auto spam nie", !FeaturesLogic.shouldAutoReply(true,
                "+48512345678", true, 0, 100000, 6));
        check("auto odstęp", !FeaturesLogic.shouldAutoReply(true,
                "+48512345678", false, 100000, 100000 + 3600000, 6));
        check("auto po odstępie", FeaturesLogic.shouldAutoReply(true,
                "+48512345678", false, 100000,
                100000 + 7L * 3600000, 6));
        check("auto wyłączona", !FeaturesLogic.shouldAutoReply(false,
                "+48512345678", false, 0, 100000, 6));

        // Auto-czyszczenie
        long now = 100L * 24 * 3600 * 1000;
        check("czyszczenie promocja stara", FeaturesLogic.cleanupEligible(
                true, false, now - 40L * 24 * 3600 * 1000, now, 30));
        check("czyszczenie nie-promocja nie", !FeaturesLogic.cleanupEligible(
                false, false, 1, now, 30));
        check("czyszczenie spam stary", FeaturesLogic.cleanupEligible(
                false, true, now - 40L * 24 * 3600 * 1000, now, 30));

        System.out.println("FeaturesLogicTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
