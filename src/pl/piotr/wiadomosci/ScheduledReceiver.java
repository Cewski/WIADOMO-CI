package pl.piotr.wiadomosci;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Alarm zaplanowanej wiadomości (AlarmManager). Nieeksportowany —
 * inne aplikacje nie mogą wywołać wysyłki przed czasem.
 */
public class ScheduledReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!ScheduledMessages.ACTION_SEND.equals(intent.getAction())) return;
        long id = intent.getLongExtra("id", -1);
        if (id < 0) return;
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                // sendEntry sprawdza termin i stan wpisu (claim),
                // więc spóźniony alarm po edycji nie wyśle przed czasem,
                // a drugi wyzwalacz nie wyśle drugi raz.
                ScheduledMessages.sendEntry(context, id);
            } catch (Exception ignored) {
            } finally {
                pending.finish();
            }
        }).start();
    }
}
