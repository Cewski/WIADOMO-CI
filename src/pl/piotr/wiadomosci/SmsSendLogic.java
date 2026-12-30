package pl.piotr.wiadomosci;

/**
 * Czysta logika wysyłki SMS (bez Androida, testowalna na JVM):
 * walidacja adresu i treści przed wysyłką, podpis (dodawanie
 * i zdejmowanie przy ponowieniu) oraz decyzja o ponowieniu
 * nieudanej wiadomości.
 *
 * Audyt v0.30.0: wcześniej Util.sendSms ufał wywołującym —
 * pusty adres albo sama spacja w treści trafiały do SmsManager
 * i providera, a nieudany SMS dało się tylko skopiować ręcznie
 * (brak „Wyślij ponownie” dla zwykłej wiadomości, była tylko
 * dla zaplanowanych). Walidacja jest tu celowo łagodna: numery
 * krótkie, kody z * i # oraz format +48… przechodzą; odrzucamy
 * tylko to, czego na pewno nie da się wysłać.
 */
public final class SmsSendLogic {
    private SmsSendLogic() {}

    /** Maks. długość adresu (E.164 to 15 cyfr; zapas na formatowanie). */
    public static final int MAX_ADDRESS_LENGTH = 32;

    /**
     * Normalizuje adres do wysyłki: przycina białe znaki na końcach.
     * Wewnętrznego formatowania (spacje, myślniki) nie ruszamy —
     * SmsManager i provider radzą sobie z nim, a zmiana mogłaby
     * rozdzielić istniejącą rozmowę na dwie. Null -> "".
     */
    public static String normalizeAddress(String address) {
        return address == null ? "" : address.trim();
    }

    /**
     * Czy adres wygląda na wysyłalny: co najmniej jedna cyfra,
     * dozwolone cyfry, wiodące +, spacje, myślniki, nawiasy, kropki
     * oraz * i # (kody krótkie). Nazwy alfanumeryczne nadawców
     * (np. „Orange”) nie są adresami, na które da się odpowiedzieć
     * SMS-em, więc je odrzucamy zamiast wysyłać w próżnię.
     */
    public static boolean isSendableAddress(String address) {
        String a = normalizeAddress(address);
        if (a.isEmpty() || a.length() > MAX_ADDRESS_LENGTH) return false;
        boolean hasDigit = false;
        for (int i = 0; i < a.length(); i++) {
            char c = a.charAt(i);
            if (c >= '0' && c <= '9') {
                hasDigit = true;
            } else if (c == '+' && i == 0) {
                // tylko wiodący plus (numer międzynarodowy)
            } else if (c == ' ' || c == '-' || c == '(' || c == ')'
                    || c == '.' || c == '*' || c == '#') {
                // formatowanie i kody krótkie
            } else {
                return false;
            }
        }
        return hasDigit;
    }

    /** Czy treść ma cokolwiek poza białymi znakami. */
    public static boolean isSendableBody(String body) {
        return body != null && !body.trim().isEmpty();
    }

    /**
     * Komunikat błędu walidacji albo null, gdy wolno wysłać.
     * Kolejność: adres przed treścią (użytkownik najpierw poprawia
     * odbiorcę).
     */
    public static String validationError(String address, String body) {
        if (!isSendableAddress(address)) {
            return "Nieprawidłowy numer odbiorcy — sprawdź numer "
                    + "i spróbuj ponownie.";
        }
        if (!isSendableBody(body)) {
            return "Wiadomość jest pusta.";
        }
        return null;
    }

    /**
     * Dokleja podpis na końcu treści (jak dotąd: nowa linia + podpis),
     * ale tylko raz — ponowienie wysyłki treści, która już ma podpis,
     * nie dokleja go drugi raz.
     */
    public static String applySignature(String body, String signature) {
        String b = body == null ? "" : body;
        String sig = signature == null ? "" : signature.trim();
        if (sig.isEmpty()) return b;
        if (b.equals(sig) || b.endsWith("\n" + sig)) return b;
        return b + "\n" + sig;
    }

    /**
     * Zdejmuje podpis z końca treści przed ponowieniem wysyłki,
     * bo Util.sendSms doklei go ponownie (inaczej podpis dublowałby
     * się przy każdej próbie). Treść równa samemu podpisowi zostaje
     * bez zmian — nie wysyłamy pustej wiadomości.
     */
    public static String stripSignature(String body, String signature) {
        String b = body == null ? "" : body;
        String sig = signature == null ? "" : signature.trim();
        if (sig.isEmpty()) return b;
        String suffix = "\n" + sig;
        if (b.length() > suffix.length() && b.endsWith(suffix)) {
            return b.substring(0, b.length() - suffix.length());
        }
        return b;
    }

    /**
     * Czy wiadomość w danym stanie raportu wolno wysłać ponownie:
     * tylko potwierdzony błąd wysyłki. „Wysyłanie” mogłoby jeszcze
     * dojść (duplikat), a „wysłano/doręczono” nie wymaga ponowienia.
     */
    public static boolean isRetryableState(String state) {
        return DeliveryReceiver.STATE_FAILED.equals(state)
                || DeliveryReceiver.STATE_PARTIAL.equals(state);
    }

    /**
     * Data przychodzącego SMS-a do zapisu: czas nadawcy, ale gdy
     * jest zerowy albo wyraźnie z przyszłości (błędny zegar sieci /
     * strefy), używamy czasu odbioru — inaczej wiadomość lądowałaby
     * na końcu historii z datą z przyszłości i psuła kolejność
     * oraz separator „Nowe wiadomości”. Tolerancja 24 h na różnice
     * stref i zegarów.
     */
    public static long saneIncomingDate(long senderMillis, long nowMillis) {
        if (senderMillis <= 0) return nowMillis;
        if (senderMillis > nowMillis + 24L * 60 * 60 * 1000) {
            return nowMillis;
        }
        return senderMillis;
    }
}
