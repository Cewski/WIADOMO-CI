package pl.piotr.wiadomosci;

import android.content.Context;
import android.database.Cursor;
import android.provider.Telephony;

import java.util.List;

/**
 * Filtr spamu (v0.17.0): ocena przychodzącej wiadomości i oznaczenie
 * rozmowy flagą ThreadStateLogic.SPAM (kwarantanna — widok „Spam”
 * na liście, bez powiadomienia). Wiadomość zawsze jest zapisywana;
 * nic nie kasujemy. Logika decyzji: SpamLogic.
 *
 * Domyślnie wyłączony: pusta lista słów kluczowych i wyłączone
 * blokowanie nieznanych numerów, więc nic nie zaskoczy użytkownika.
 */
public final class SpamFilter {
    private SpamFilter() {}

    /** Czy filtr w ogóle może zadziałać (słowa albo nieznane numery). */
    public static boolean enabled(Context ctx) {
        return !keywords(ctx).isEmpty()
                || Prefs.getBool(ctx, Prefs.SPAM_UNKNOWN, false);
    }

    public static List<String> keywords(Context ctx) {
        return SpamLogic.parseKeywords(
                Prefs.getString(ctx, Prefs.SPAM_KEYWORDS, ""));
    }

    /**
     * Czy wiadomość od nadawcy o danej treści ma trafić do kwarantanny.
     * Wołać PRZED zapisem nowej wiadomości (sprawdzenie dotychczasowej
     * rozmowy nie może widzieć właśnie zapisanej wiadomości).
     */
    public static boolean isSpam(Context ctx, String address, String body) {
        if (!enabled(ctx)) return false;
        boolean blockUnknown = Prefs.getBool(ctx, Prefs.SPAM_UNKNOWN, false);
        boolean known = !blockUnknown || isKnownSender(ctx, address);
        return SpamLogic.isSpam(body, keywords(ctx), blockUnknown, known);
    }

    /** Oznacza rozmowę jako spam (kwarantanna) i zwraca nową maskę. */
    public static int quarantine(Context ctx, String address) {
        return ThreadStates.setFlag(ctx, address, ThreadStateLogic.SPAM, true);
    }

    /**
     * Znany nadawca: jest w kontaktach albo istnieje wcześniejsza
     * rozmowa (dowolna wiadomość SMS z tym adresem, też wysłana).
     * Adresy firmowe/alfa-numeryczne (np. „Orange”) bez kontaktu
     * traktujemy jak nieznane tylko, gdy nie ma z nimi rozmowy.
     */
    static boolean isKnownSender(Context ctx, String address) {
        if (address == null || address.trim().isEmpty()) return true;
        String name = Util.contactName(ctx, address);
        if (name != null && !name.equals(address)) return true;
        try {
            Cursor c = ctx.getContentResolver().query(
                    Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms._ID},
                    Telephony.Sms.ADDRESS + "=?",
                    new String[]{address}, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) return true;
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return false;
    }
}
