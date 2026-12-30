package pl.piotr.wiadomosci;

/** Testy JVM logiki powiadomień v0.16.0: kanały, widoczna rozmowa, id. */
public class NotificationLogicTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        // Kanały: każda kombinacja ustawień ma odrębne id (kanał
        // Androida jest niezmienny po utworzeniu).
        check("kanal baner wlaczony",
                NotificationLogic.channelId(true, true, true, true)
                        .equals("wiadomosci_v2_w1_d1_b1_p1"));
        check("kanal bez banera inny niz z banerem",
                !NotificationLogic.channelId(true, true, true, true)
                        .equals(NotificationLogic.channelId(true, true, false, true)));
        check("kanal bez dzwieku i wibracji",
                NotificationLogic.channelId(false, false, false, false)
                        .equals("wiadomosci_v2_w0_d0_b0_p0"));
        check("nazwa kanalu bez banera",
                NotificationLogic.channelName(false).contains("bez banera"));
        check("nazwa kanalu z banerem",
                NotificationLogic.channelName(true).equals("Wiadomości"));

        // Widoczna rozmowa: dopasowanie po thread_id.
        check("widoczna po thread_id",
                NotificationLogic.isVisibleConversation(7, "600500600", 7, "600100200"));
        check("inna rozmowa po thread_id i adresie",
                !NotificationLogic.isVisibleConversation(7, "600500600", 8, "600100200"));
        // MMS oczekujący bez thread_id: dopasowanie po adresie,
        // format numeru nie ma znaczenia.
        check("widoczna po adresie +48",
                NotificationLogic.isVisibleConversation(7, "600 500 600", -1, "+48600500600"));
        check("widoczna po adresie 0048",
                NotificationLogic.isVisibleConversation(-1, "+48600500600", -1, "0048600500600"));
        check("pusty adres nie dopasowuje",
                !NotificationLogic.isVisibleConversation(7, "", -1, ""));
        check("null nie dopasowuje",
                !NotificationLogic.isVisibleConversation(-1, null, -1, null));
        check("nadawca firmowy po nazwie",
                NotificationLogic.isVisibleConversation(-1, "PZU", -1, "pzu"));
        check("inny nadawca firmowy",
                !NotificationLogic.isVisibleConversation(-1, "PZU", -1, "Orange"));

        // Id powiadomienia: jedno na rozmowę, stabilne dla formatów numeru.
        check("id z thread_id",
                NotificationLogic.notificationId(5, "600500600") == 100005);
        check("id adresowe stabilne dla formatu",
                NotificationLogic.notificationId(-1, "+48 600 500 600")
                        == NotificationLogic.notificationId(-1, "600500600"));
        check("id adresowe poza zakresem watkow",
                NotificationLogic.notificationId(-1, "600500600") >= 20000000);
        check("id podsumowania poza zakresami",
                NotificationLogic.SUMMARY_NOTIFICATION_ID > 20000000 + 0xffffff);

        System.out.println("NotificationLogicTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
