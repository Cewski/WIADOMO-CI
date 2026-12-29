package pl.piotr.wiadomosci;

import android.app.AlarmManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Odtwarzanie harmonogramu po zdarzeniach systemowych:
 * - restart telefonu (BOOT_COMPLETED) i aktualizacja aplikacji
 *   (MY_PACKAGE_REPLACED): alarmy zaplanowanych wiadomości
 *   i przypomnień, wysyłka/pokazanie zaległych oraz harmonogram
 *   automatycznej kopii zapasowej (Backup.schedule/maybeRunIfDue),
 * - zmiana czasu (TIME_SET) i strefy (TIMEZONE_CHANGED):
 *   przestawienie alarmów na nowe godziny ścienne,
 * - przyznanie zgody na dokładne alarmy
 *   (SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED): przestawienie
 *   alarmów niedokładnych na dokładne. Uwaga: system wysyła ten
 *   broadcast tylko przy przyznaniu zgody, nie przy cofnięciu —
 *   cofnięcie łapie zawsze ustawiane zadanie JobScheduler oraz
 *   rescheduleAll przy wejściu na ekrany aplikacji.
 *
 * Każda sekcja ma osobny try/catch, żeby wyjątek jednej nie
 * blokował pozostałych. Odbiornik jest eksportowany (wymóg dla
 * broadcastów systemowych w manifeście); obsługa jest idempotentna
 * i tylko przeplanowuje/wysyła zaległe, więc ewentualne wywołanie
 * z zewnątrz nie wysyła niczego przed terminem.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
        boolean time = Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action);
        boolean exact = AlarmManager
                .ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
                .equals(action);
        if (!boot && !time && !exact) return;
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                try {
                    ScheduledMessages.rescheduleAll(context);
                } catch (Exception ignored) {}
                try {
                    Reminders.rescheduleAll(context);
                } catch (Exception ignored) {}
                if (boot) {
                    try {
                        // Zaległe pobrania MMS (backoff) po restarcie.
                        MmsManager.retryDuePending(context);
                    } catch (Exception ignored) {}
                    try {
                        Backup.schedule(context);
                    } catch (Exception ignored) {}
                    try {
                        Backup.maybeRunIfDue(context);
                    } catch (Exception ignored) {}
                }
            } finally {
                pending.finish();
            }
        }).start();
    }
}
