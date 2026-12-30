import pl.piotr.wiadomosci.SmsSendLogic;

/** Testy walidacji wysyłki SMS, podpisu i ponawiania (JVM, v0.30.0). */
public class SmsSendLogicTest {
    static int checks = 0;

    static void check(boolean cond, String name) {
        checks++;
        if (!cond) throw new AssertionError("FAIL: " + name);
        System.out.println("OK: " + name);
    }

    public static void main(String[] args) {
        // Adresy wysyłalne: zwykłe, międzynarodowe, krótkie, formatowane.
        check(SmsSendLogic.isSendableAddress("600100200"), "plain number");
        check(SmsSendLogic.isSendableAddress("+48 600 100 200"), "intl formatted");
        check(SmsSendLogic.isSendableAddress(" 600-100-200 "), "dashes + trim");
        check(SmsSendLogic.isSendableAddress("(22) 123 45 67"), "parens");
        check(SmsSendLogic.isSendableAddress("19123"), "short code");
        check(SmsSendLogic.isSendableAddress("*100#"), "ussd-like code");
        // Adresy niewysyłalne.
        check(!SmsSendLogic.isSendableAddress(null), "null address");
        check(!SmsSendLogic.isSendableAddress(""), "empty address");
        check(!SmsSendLogic.isSendableAddress("   "), "blank address");
        check(!SmsSendLogic.isSendableAddress("Orange"), "alphanumeric sender");
        check(!SmsSendLogic.isSendableAddress("+"), "plus only");
        check(!SmsSendLogic.isSendableAddress("600+100"), "plus inside");
        check(!SmsSendLogic.isSendableAddress("600100200;600100201"),
                "two numbers in one address");
        check(SmsSendLogic.normalizeAddress(" 600 ").equals("600"),
                "normalize trims");
        check(SmsSendLogic.normalizeAddress(null).equals(""),
                "normalize null");

        // Treść.
        check(SmsSendLogic.isSendableBody("Cześć"), "body ok");
        check(!SmsSendLogic.isSendableBody(""), "body empty");
        check(!SmsSendLogic.isSendableBody("  \n "), "body blank");
        check(!SmsSendLogic.isSendableBody(null), "body null");
        check(SmsSendLogic.validationError("600100200", "Hej") == null,
                "validation ok");
        check(SmsSendLogic.validationError("", "Hej") != null,
                "validation bad address first");
        check(SmsSendLogic.validationError("600100200", " ") != null,
                "validation blank body");

        // Podpis: doklejanie raz, zdejmowanie przed ponowieniem.
        check(SmsSendLogic.applySignature("Hej", "Cewski")
                .equals("Hej\nCewski"), "signature appended");
        check(SmsSendLogic.applySignature("Hej\nCewski", "Cewski")
                .equals("Hej\nCewski"), "signature not doubled");
        check(SmsSendLogic.applySignature("Hej", "").equals("Hej"),
                "empty signature no-op");
        check(SmsSendLogic.applySignature("Hej", null).equals("Hej"),
                "null signature no-op");
        check(SmsSendLogic.stripSignature("Hej\nCewski", "Cewski")
                .equals("Hej"), "signature stripped for retry");
        check(SmsSendLogic.stripSignature("Cewski", "Cewski")
                .equals("Cewski"), "body == signature kept");
        check(SmsSendLogic.stripSignature("Hej", "Cewski").equals("Hej"),
                "strip without signature no-op");
        // Pełny cykl ponowienia: treść z podpisem -> zdejmij -> doklej
        // daje tę samą treść (podpis się nie dubluje).
        String stored = SmsSendLogic.applySignature("Do zobaczenia", "Cewski");
        String resent = SmsSendLogic.applySignature(
                SmsSendLogic.stripSignature(stored, "Cewski"), "Cewski");
        check(resent.equals(stored), "retry cycle keeps one signature");

        // Ponowienie tylko przy potwierdzonym błędzie.
        check(SmsSendLogic.isRetryableState("blad"), "failed retryable");
        check(!SmsSendLogic.isRetryableState("wysylanie"),
                "sending not retryable");
        check(!SmsSendLogic.isRetryableState("wyslano"), "sent not retryable");
        check(!SmsSendLogic.isRetryableState("doreczono"),
                "delivered not retryable");
        check(!SmsSendLogic.isRetryableState(null), "null not retryable");

        // Data przychodzącego SMS-a.
        long now = 1_800_000_000_000L;
        check(SmsSendLogic.saneIncomingDate(now - 60000, now) == now - 60000,
                "incoming date kept");
        check(SmsSendLogic.saneIncomingDate(0, now) == now,
                "incoming zero date -> now");
        check(SmsSendLogic.saneIncomingDate(-5, now) == now,
                "incoming negative date -> now");
        check(SmsSendLogic.saneIncomingDate(now + 3600000, now)
                == now + 3600000, "incoming +1h kept (timezone slack)");
        check(SmsSendLogic.saneIncomingDate(now + 48L * 3600000, now) == now,
                "incoming far future -> now");

        System.out.println("ALL SMS SEND LOGIC TESTS PASSED (" + checks + ")");
    }
}
