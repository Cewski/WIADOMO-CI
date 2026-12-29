package pl.piotr.wiadomosci;

import android.app.job.JobParameters;
import android.app.job.JobService;

/**
 * Zabezpieczenie przypomnienia przez JobScheduler (ustawiane
 * zawsze, także przy dokładnym alarmie). Zadanie jest trwałe
 * (persisted), więc przetrwa restart telefonu; bez wake locków.
 * Jeśli alarm zdążył pokazać przypomnienie, wpis ma stan inny niż
 * oczekujące i nic się nie dzieje.
 */
public class ReminderJobService extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        long id = params.getExtras() == null ? -1
                : params.getExtras().getLong("id", -1);
        if (id < 0) return false;
        new Thread(() -> {
            try {
                Reminders.fire(getApplicationContext(), id);
            } catch (Exception ignored) {
            } finally {
                jobFinished(params, false);
            }
        }).start();
        return true; // praca w tle
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true; // spróbuj ponownie
    }
}
