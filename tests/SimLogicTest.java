import pl.piotr.wiadomosci.MmsQuality;
import pl.piotr.wiadomosci.SimLogic;

/** Testy czystej logiki dual SIM / limitu operatora / roamingu (JVM). */
public class SimLogicTest {
    static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        System.out.println("OK: " + name);
    }

    public static void main(String[] args) {
        // Plausible / normalize
        check(!SimLogic.isPlausibleSubId(-1), "invalid -1");
        check(!SimLogic.isPlausibleSubId(0), "invalid 0");
        check(!SimLogic.isPlausibleSubId(Integer.MAX_VALUE),
                "default sentinel not a card");
        check(SimLogic.isPlausibleSubId(1), "subId 1 plausible");
        check(SimLogic.normalizeChosenSubId(-5) == -1, "normalize negative");
        check(SimLogic.normalizeChosenSubId(7) == 7, "normalize keeps id");

        // Resolve: unknown active list (no READ_PHONE_STATE) -> try chosen
        check(SimLogic.resolveSubId(-1, null) == -1, "default choice");
        check(SimLogic.resolveSubId(3, null) == 3,
                "unknown active list keeps chosen");
        check(SimLogic.resolveSubId(3, new int[]{1, 3}) == 3,
                "chosen active");
        check(SimLogic.resolveSubId(3, new int[]{1, 2}) == -1,
                "chosen inactive falls back to system");
        check(SimLogic.resolveSubId(3, new int[0]) == -1,
                "no active cards falls back to system");
        check(SimLogic.resolveSubId(0, new int[]{1}) == -1,
                "invalid choice falls back");

        // Effective subId for carrier config / roaming
        check(SimLogic.effectiveSubId(3, null, 1) == 3, "effective chosen");
        check(SimLogic.effectiveSubId(-1, null, 1) == 1, "effective default");
        check(SimLogic.effectiveSubId(3, new int[]{1}, 1) == 1,
                "effective inactive chosen -> default");
        check(SimLogic.effectiveSubId(-1, null, -1) == -1,
                "effective none");
        check(SimLogic.effectiveSubId(-1, null, Integer.MAX_VALUE) == -1,
                "effective sentinel default -> -1");

        // Carrier limit: only lowers, never raises, fallback on garbage
        int high = MmsQuality.hardLimitBytes(MmsQuality.HIGH); // 295000
        int max = MmsQuality.hardLimitBytes(MmsQuality.MAX);   // 595000
        check(SimLogic.effectiveLimitBytes(high, 0) == high,
                "no carrier limit fallback");
        check(SimLogic.effectiveLimitBytes(high, -1) == high,
                "negative carrier limit fallback");
        check(SimLogic.effectiveLimitBytes(high, 500) == high,
                "implausible tiny carrier limit fallback");
        check(SimLogic.effectiveLimitBytes(high, 1_048_576) == high,
                "carrier limit never raises quality");
        check(SimLogic.effectiveLimitBytes(max, 307_200) == 307_200,
                "carrier limit lowers MAX");
        check(SimLogic.effectiveLimitBytes(high, 200_000) == 200_000,
                "carrier limit lowers HIGH");
        check(SimLogic.carrierLimitApplies(max, 307_200),
                "carrier applies MAX");
        check(!SimLogic.carrierLimitApplies(high, 307_200),
                "carrier above HIGH does not apply");
        check(!SimLogic.carrierLimitApplies(high, 0),
                "no carrier does not apply");

        // Size gate with carrier limit
        check(SimLogic.checkPduSize(MmsQuality.HIGH, 290_000, 10, 0) == null,
                "gate ok without carrier");
        check(SimLogic.checkPduSize(MmsQuality.MAX, 300_000, 10, 307_200)
                == null, "gate ok under carrier limit");
        String carrierError = SimLogic.checkPduSize(
                MmsQuality.MAX, 400_000, 10, 307_200);
        check(carrierError != null && carrierError.contains("karty SIM"),
                "gate carrier error mentions SIM: " + carrierError);
        String qualityError = SimLogic.checkPduSize(
                MmsQuality.HIGH, 400_000, 10, 0);
        check(qualityError != null && qualityError.contains("jakości"),
                "gate quality error without carrier: " + qualityError);
        String bothError = SimLogic.checkPduSize(
                MmsQuality.HIGH, 400_000, 10, 200_000);
        check(bothError != null && bothError.contains("operatora"),
                "gate carrier error when both exceeded: " + bothError);
        check(SimLogic.checkPduSize(MmsQuality.ECO, 100_000, 10, 307_200)
                == null, "gate ECO unaffected by carrier");

        // Roaming auto-download decision
        check(SimLogic.shouldAutoDownload(true, false, false),
                "auto at home");
        check(SimLogic.shouldAutoDownload(true, true, true),
                "auto roaming allowed");
        check(!SimLogic.shouldAutoDownload(true, true, false),
                "auto roaming blocked");
        check(!SimLogic.shouldAutoDownload(false, false, true),
                "auto off at home");
        check(!SimLogic.shouldAutoDownload(false, true, true),
                "auto off roaming");
        check(SimLogic.roamingBlocksAutoDownload(true, true, false),
                "roaming is the blocker");
        check(!SimLogic.roamingBlocksAutoDownload(false, true, false),
                "auto off is not roaming block");
        check(!SimLogic.roamingBlocksAutoDownload(true, false, false),
                "home is not roaming block");

        System.out.println("ALL SIM LOGIC TESTS PASSED");
    }
}
