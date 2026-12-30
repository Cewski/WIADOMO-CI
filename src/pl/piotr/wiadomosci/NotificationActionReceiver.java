package pl.piotr.wiadomosci;

import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Akcje powiadomienia o nowej wiadomości:
 * „Odpowiedz” (szybka odpowiedź RemoteInput — wysyła SMS do nadawcy
 * i oznacza rozmowę jako przeczytaną) oraz „Oznacz jako przeczytane”.
 * Powiadomienia dla rozmów wyciszonych/zablokowanych w ogóle się nie
 * pokazują, więc tutaj nie trzeba tego sprawdzać ponownie.
 *
 * Blokada aplikacji (W1): przy włączonej blokadzie akcje są
 * odrzucane (obrona w głąb — powiadomienie mogło powstać przed
 * włączeniem blokady; nowe powiadomienia przy blokadzie w ogóle
 * nie mają akcji, patrz Util.notifyMessage). Powiadomienia nie
 * kasujemy, żeby po odblokowaniu dało się otworzyć rozmowę.
 */
public class NotificationActionReceiver extends BroadcastReceiver {
    public static final String ACTION_REPLY = "pl.piotr.wiadomosci.SZYBKA_ODPOWIEDZ";
    public static final String ACTION_MARK_READ = "pl.piotr.wiadomosci.OZNACZ_PRZECZYTANE";
    /** Użytkownik przesunął powiadomienie (deleteIntent): sprzątanie grupy. */
    public static final String ACTION_DISMISSED = "pl.piotr.wiadomosci.POWIADOMIENIE_ODRZUCONE";
    public static final String KEY_REPLY = "szybka_odpowiedz_tresc";
    // Akcje porządkowe v0.22.0.
    public static final String ACTION_ARCHIVE = "pl.piotr.wiadomosci.ARCHIWIZUJ";
    public static final String ACTION_BLOCK = "pl.piotr.wiadomosci.BLOKUJ";
    public static final String ACTION_SPAM = "pl.piotr.wiadomosci.SPAM";
    public static final String ACTION_COPY_CODE = "pl.piotr.wiadomosci.KOPIUJ_KOD";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        long threadId = intent.getLongExtra("thread_id", -1);
        String address = intent.getStringExtra("address");
        if (address == null) address = "";
        int notifId = intent.getIntExtra("notif_id",
                Util.notificationId(threadId, address));

        if (ACTION_DISMISSED.equals(action)) {
            // Powiadomienie właśnie znika z listy — po chwili sprawdź,
            // czy podsumowanie grupy ma jeszcze co podsumowywać.
            final PendingResult pending = goAsync();
            new Thread(() -> {
                try {
                    Thread.sleep(400);
                    Util.cleanupGroupSummary(context);
                } catch (InterruptedException ignored) {
                } finally {
                    pending.finish();
                }
            }).start();
            return;
        }

        if (!ACTION_DISMISSED.equals(action) && AppLock.enabled(context)) {
            toast(context, "Aplikacja jest zablokowana — odblokuj ją, "
                    + "aby odpowiadać i oznaczać wiadomości.");
            return;
        }

        if (ACTION_COPY_CODE.equals(action)) {
            String code = intent.getStringExtra("kod");
            if (code != null && !code.isEmpty()) {
                try {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) context
                                    .getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData
                            .newPlainText("Kod", code));
                    toast(context, "Skopiowano kod " + code + ".");
                } catch (Exception e) {
                    toast(context, "Nie udało się skopiować kodu — "
                            + "otwórz rozmowę i użyj „Kopiuj kod”.");
                }
            }
            cancel(context, notifId);
            return;
        }

        if (ACTION_ARCHIVE.equals(action) || ACTION_BLOCK.equals(action)
                || ACTION_SPAM.equals(action)) {
            final String addr = address;
            final int flag = ACTION_ARCHIVE.equals(action)
                    ? ThreadStateLogic.ARCHIVED
                    : ACTION_BLOCK.equals(action)
                            ? ThreadStateLogic.BLOCKED | ThreadStateLogic.SPAM
                            : ThreadStateLogic.SPAM;
            final String done = ACTION_ARCHIVE.equals(action)
                    ? "Zarchiwizowano rozmowę."
                    : ACTION_BLOCK.equals(action)
                            ? "Zablokowano numer i przeniesiono do Spam."
                            : "Przeniesiono do Spam.";
            final PendingResult pending = goAsync();
            new Thread(() -> {
                try {
                    if ((flag & ThreadStateLogic.BLOCKED) != 0
                            && (flag & ThreadStateLogic.SPAM) != 0) {
                        ThreadStates.setFlag(context, addr,
                                ThreadStateLogic.BLOCKED, true);
                        ThreadStates.setFlag(context, addr,
                                ThreadStateLogic.SPAM, true);
                    } else {
                        ThreadStates.setFlag(context, addr, flag, true);
                    }
                    Util.markThreadRead(context, threadId, addr);
                    cancel(context, notifId);
                    toast(context, done);
                } finally {
                    pending.finish();
                }
            }).start();
            return;
        }

        if (ACTION_MARK_READ.equals(action)) {
            final String addr = address;
            final PendingResult pending = goAsync();
            new Thread(() -> {
                try {
                    Util.markThreadRead(context, threadId, addr);
                    cancel(context, notifId);
                } finally {
                    pending.finish();
                }
            }).start();
            return;
        }

        if (ACTION_REPLY.equals(action)) {
            Bundle results = RemoteInput.getResultsFromIntent(intent);
            CharSequence typed = results == null ? null : results.getCharSequence(KEY_REPLY);
            String body = typed == null ? "" : typed.toString().trim();
            if (body.isEmpty() || address.trim().isEmpty()) {
                cancel(context, notifId);
                return;
            }
            final String addr = address.trim();
            final PendingResult pending = goAsync();
            new Thread(() -> {
                try {
                    // Ten sam sendSms co zwykle: sentIntent zawsze,
                    // status w dymku rozmowy pokaże wynik raportu.
                    Util.sendSms(context, addr, body);
                    Util.markThreadRead(context, threadId, addr);
                    cancel(context, notifId);
                    toast(context, "Wysyłanie odpowiedzi do "
                            + Util.contactName(context, addr) + "…");
                } catch (Exception e) {
                    // Nie kasujemy powiadomienia — można spróbować jeszcze raz
                    // albo otworzyć rozmowę i wysłać normalnie.
                    toast(context, "Nie udało się wysłać odpowiedzi: "
                            + e.getMessage());
                } finally {
                    pending.finish();
                }
            }).start();
        }
    }

    private static void cancel(Context ctx, int notifId) {
        Util.cancelNotificationById(ctx, notifId);
    }

    private static void toast(Context ctx, String text) {
        try {
            Toast.makeText(ctx, text, Toast.LENGTH_LONG).show();
        } catch (Exception ignored) {}
    }
}
