package pl.piotr.wiadomosci;

/**
 * Czysta logika powiadomień i rejestru widocznej rozmowy (v0.16.0).
 * Bez zależności od Androida — testowalna na JVM
 * (tests/NotificationLogicTest.java). Własna implementacja mechanizmów
 * (oznaczanie przeczytanych, tłumienie banera dla otwartej rozmowy,
 * kanały powiadomień); bez kodu zewnętrznego.
 */
public final class NotificationLogic {
    private NotificationLogic() {}

    /** Grupa powiadomień rozmów (jedno podsumowanie dla wszystkich). */
    public static final String GROUP_KEY = "wiadomosci_rozmowy";

    /** Id powiadomienia podsumowania grupy (poza zakresami rozmów). */
    public static final int SUMMARY_NOTIFICATION_ID = 99999999;

    /** Maks. liczba wiadomości w stylu MessagingStyle powiadomienia. */
    public static final int MAX_STYLE_MESSAGES = 5;

    /**
     * Id kanału powiadomień o wiadomościach. Kanał Androida jest
     * niezmienny po utworzeniu (importance, dźwięk, wibracja,
     * widoczność na ekranie blokady), więc każda kombinacja ustawień
     * ma odrębne, wersjonowane id — zmiana ustawienia w aplikacji
     * przełącza na inny kanał zamiast próbować edytować istniejący.
     * Wersja v2 od v0.16.0 (doszedł baner heads-up i podgląd).
     */
    public static String channelId(boolean vibrate, boolean sound,
                                   boolean headsUp, boolean preview) {
        return "wiadomosci_v2_w" + (vibrate ? 1 : 0)
                + "_d" + (sound ? 1 : 0)
                + "_b" + (headsUp ? 1 : 0)
                + "_p" + (preview ? 1 : 0);
    }

    /** Nazwa kanału widoczna w ustawieniach systemu. */
    public static String channelName(boolean headsUp) {
        return headsUp ? "Wiadomości" : "Wiadomości (bez banera)";
    }

    /**
     * Czy wiadomość należy do rozmowy aktualnie widocznej na ekranie.
     * Dopasowanie po thread_id, a gdy go brak (np. MMS oczekujący
     * przed pobraniem) po znormalizowanym kluczu adresu — format
     * numeru (+48 / bez prefiksu / ze spacjami) nie ma znaczenia.
     * Pusty klucz nigdy nie dopasowuje (nieznany nadawca ≠ otwarta
     * rozmowa), a różne thread_id przy tym samym adresie też
     * dopasowują (wątek mógł powstać po otwarciu rozmowy).
     */
    public static boolean isVisibleConversation(long visibleThreadId,
                                                String visibleAddress,
                                                long threadId,
                                                String address) {
        if (visibleThreadId > 0 && threadId > 0
                && visibleThreadId == threadId) {
            return true;
        }
        String visibleKey = ThreadStateLogic.keyFor(visibleAddress);
        if (visibleKey.isEmpty()) return false;
        return visibleKey.equals(ThreadStateLogic.keyFor(address));
    }

    /**
     * Stabilny identyfikator powiadomienia rozmowy: jedno
     * powiadomienie na rozmowę, nadpisywane kolejnymi wiadomościami.
     * Bez thread_id (MMS oczekujący) id liczymy z klucza adresu,
     * żeby warianty formatu numeru dawały to samo powiadomienie.
     */
    public static int notificationId(long threadId, String address) {
        if (threadId > 0) return 100000 + (int) (threadId & 0xffffff);
        String key = ThreadStateLogic.keyFor(address);
        int h = Math.abs(key.hashCode() & 0xffffff);
        return 20000000 + h;
    }
}
