package pl.piotr.wiadomosci;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Alarm przypomnienia o rozmowie (AlarmManager). Nieeksportowany —
 * inne aplikacje nie mogą go wywołać.
 */
public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Reminders.ACTION_FIRE.equals(intent.getAction())) return;
        long id = intent.getLongExtra("id", -1);
        if (id < 0) return;
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                // fire sprawdza termin i stan wpisu (claim).
                Reminders.fire(context, id);
            } catch (Exception ignored) {
            } finally {
                pending.finish();
            }
        }).start();
    }
}
