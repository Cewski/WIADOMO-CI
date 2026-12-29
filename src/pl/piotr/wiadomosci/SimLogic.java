package pl.piotr.wiadomosci;

/**
 * Dual SIM, limity operatora i roaming — czysta logika bez Androida,
 * testowalna na JVM (tests/SimLogicTest.java). Warstwa Androida
 * (Util/MmsManager/Prefs) tylko dostarcza dane wejściowe: wybrany
 * subId z ustawień, listę aktywnych subskrypcji (gdy da się ją odczytać
 * bez READ_PHONE_STATE — zwykle się nie da i wtedy przekazujemy null,
 * czyli „nie wiemy”), domyślną subskrypcję SMS systemu, limit MMS
 * z CarrierConfigManager oraz flagę roamingu z TelephonyManager.
 *
 * Zasady bezpieczeństwa (v0.15.0, bez nowych uprawnień):
 * - wybór -1 = karta systemowa (domyślna), zachowanie jak przed 0.15.0;
 * - wybrana karta, która na pewno nie jest aktywna (znana lista
 *   aktywnych subskrypcji jej nie zawiera), NIE jest używana — wysyłka
 *   idzie kartą domyślną zamiast kończyć się błędem operatora;
 * - gdy listy aktywnych subskrypcji nie da się odczytać (brak
 *   READ_PHONE_STATE, którego świadomie nie dodajemy), próbujemy
 *   wybranej karty; ewentualny błąd zgłosi system/operator czytelnym
 *   kodem (MmsStatusReceiver), a wiadomość zostanie oznaczona jako
 *   nieudana, nie zginie;
 * - limit MMS operatora może tylko OBNIŻYĆ sufit bramki rozmiaru
 *   względem jakości wybranej przez użytkownika, nigdy podnieść.
 */
public final class SimLogic {
    private SimLogic() {}

    /** Wybór „karta systemowa (domyślna)” w ustawieniach. */
    public static final int DEFAULT_SUB_ID = -1;

    /** Etykieta wyboru domyślnego do UI ustawień. */
    public static final String DEFAULT_LABEL = "Systemowa (domyślna)";

    /**
     * Czy subId może być prawdziwą subskrypcją. Prawdziwe identyfikatory
     * są dodatnie; -1 to INVALID_SUBSCRIPTION_ID, a Integer.MAX_VALUE
     * to DEFAULT_SUBSCRIPTION_ID (sentinel systemu, nie karta).
     */
    public static boolean isPlausibleSubId(int subId) {
        return subId > 0 && subId != Integer.MAX_VALUE;
    }

    /** Normalizuje zapisany wybór: wszystko poza prawdziwym subId = domyślna. */
    public static int normalizeChosenSubId(int subId) {
        return isPlausibleSubId(subId) ? subId : DEFAULT_SUB_ID;
    }

    private static boolean contains(int[] ids, int subId) {
        if (ids == null) return false;
        for (int id : ids) {
            if (id == subId) return true;
        }
        return false;
    }

    /**
     * Czy wybranej karty wolno użyć. activeSubIds == null oznacza
     * „nie udało się odczytać listy” (brak uprawnienia) — wtedy nie
     * blokujemy wyboru użytkownika. Pusta tablica oznacza znany brak
     * aktywnych kart — wtedy wybrana karta na pewno nie działa.
     */
    public static boolean isChosenUsable(int chosenSubId, int[] activeSubIds) {
        int chosen = normalizeChosenSubId(chosenSubId);
        if (chosen == DEFAULT_SUB_ID) return false;
        return activeSubIds == null || contains(activeSubIds, chosen);
    }

    /**
     * SubId do jawnego przekazania SmsManager.createForSubscriptionId
     * albo DEFAULT_SUB_ID (-1), gdy ma działać karta systemowa:
     * brak wyboru, wybór nieprawidłowy albo karta na pewno nieaktywna.
     */
    public static int resolveSubId(int chosenSubId, int[] activeSubIds) {
        return isChosenUsable(chosenSubId, activeSubIds)
                ? normalizeChosenSubId(chosenSubId) : DEFAULT_SUB_ID;
    }

    /**
     * Faktyczna subskrypcja, której dotyczą limity operatora i roaming:
     * wybrana (gdy używalna), inaczej domyślna subskrypcja SMS systemu
     * (SubscriptionManager.getDefaultSmsSubscriptionId, może być -1).
     */
    public static int effectiveSubId(int chosenSubId, int[] activeSubIds,
                                     int defaultSmsSubId) {
        int resolved = resolveSubId(chosenSubId, activeSubIds);
        if (resolved != DEFAULT_SUB_ID) return resolved;
        return isPlausibleSubId(defaultSmsSubId)
                ? defaultSmsSubId : DEFAULT_SUB_ID;
    }

    /**
     * Czy limit MMS z CarrierConfig wygląda na prawdziwy. 0/ujemny =
     * brak danych; wartości poniżej 10 KB nie zdarzają się u operatorów
     * i traktujemy je jak błędną konfigurację (fallback do limitów
     * jakości), żeby zepsuta konfiguracja nie blokowała każdego MMS.
     */
    public static boolean isPlausibleCarrierLimit(long carrierMaxBytes) {
        return carrierMaxBytes >= 10_000L;
    }

    /**
     * Sufit bramki rozmiaru całego PDU: mniejszy z twardego limitu
     * jakości użytkownika i limitu operatora. Limit operatora nigdy
     * nie podnosi sufitu ponad wybraną jakość; brak/nieprawdopodobny
     * limit operatora = dotychczasowe limity jakości (fallback).
     */
    public static int effectiveLimitBytes(int qualityHardLimitBytes,
                                          long carrierMaxBytes) {
        if (!isPlausibleCarrierLimit(carrierMaxBytes)) {
            return qualityHardLimitBytes;
        }
        return (int) Math.min((long) qualityHardLimitBytes, carrierMaxBytes);
    }

    /** Czy to limit operatora (a nie jakość) jest wiążącym sufitem. */
    public static boolean carrierLimitApplies(int qualityHardLimitBytes,
                                              long carrierMaxBytes) {
        return isPlausibleCarrierLimit(carrierMaxBytes)
                && carrierMaxBytes < qualityHardLimitBytes;
    }

    /**
     * Bramka rozmiaru gotowego PDU z limitem operatora: null = wolno
     * wysłać, inaczej czytelny komunikat. Gdy wiąże limit operatora,
     * komunikat mówi o karcie SIM/operatorze (niższa jakość może nie
     * wystarczyć, jeśli limit operatora jest jeszcze niższy), inaczej
     * działa dotychczasowy komunikat jakości (MmsQuality.checkPduSize).
     */
    public static String checkPduSize(int quality, long pduBytes,
                                      int textBytes, long carrierMaxBytes) {
        int q = MmsQuality.safe(quality);
        int qualityLimit = MmsQuality.hardLimitBytes(q);
        int limit = effectiveLimitBytes(qualityLimit, carrierMaxBytes);
        if (pduBytes <= limit) return null;
        if (!carrierLimitApplies(qualityLimit, carrierMaxBytes)) {
            return MmsQuality.checkPduSize(q, pduBytes, textBytes);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Wiadomość MMS jest za duża dla wybranej karty SIM: ok. ")
                .append(Math.round(pduBytes / 1024.0)).append(" KB, limit ")
                .append("operatora ok. ")
                .append(Math.round(limit / 1000.0)).append(" KB")
                .append(" (jakość ").append(MmsQuality.name(q))
                .append(" pozwala ok. ")
                .append(Math.round(qualityLimit / 1000.0)).append(" KB). ");
        if (textBytes > limit / 2) {
            sb.append("Sam tekst jest bardzo długi — skróć go i spróbuj ponownie.");
        } else if (q > MmsQuality.ECO) {
            sb.append("Wybierz niższą jakość MMS albo mniejszy załącznik "
                    + "i spróbuj ponownie.");
        } else {
            sb.append("Skróć tekst albo wybierz mniejszy załącznik "
                    + "i spróbuj ponownie.");
        }
        return sb.toString();
    }

    /**
     * Czy MMS wolno pobrać automatycznie: auto-pobieranie włączone
     * i (nie jesteśmy w roamingu albo użytkownik zgodził się na
     * pobieranie w roamingu). Ręczne pobranie („Pobierz MMS”) nigdy
     * nie jest tu blokowane — to świadoma decyzja użytkownika.
     */
    public static boolean shouldAutoDownload(boolean autoDownload,
                                             boolean roaming,
                                             boolean roamingAllowed) {
        return autoDownload && (!roaming || roamingAllowed);
    }

    /** Czy automatyczne pobranie wstrzymuje wyłącznie roaming. */
    public static boolean roamingBlocksAutoDownload(boolean autoDownload,
                                                    boolean roaming,
                                                    boolean roamingAllowed) {
        return autoDownload && roaming && !roamingAllowed;
    }
}
