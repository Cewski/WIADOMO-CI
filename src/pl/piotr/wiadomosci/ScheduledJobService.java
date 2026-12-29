package pl.piotr.wiadomosci;

import android.app.job.JobParameters;
import android.app.job.JobService;

/**
 * Zabezpieczenie wysyłki zaplanowanej wiadomości przez JobScheduler
 * (ustawiane zawsze, także przy dokładnym alarmie — m.in. na
 * wypadek cofnięcia zgody na dokładne alarmy). Zadanie jest trwałe
 * (setPersisted), więc przetrwa restart telefonu. Jeśli alarm
 * zdążył przejąć wysyłkę wcześniej, wpis ma stan wysyłana/wysłana
 * i nic się nie dzieje (brak podwójnej wysyłki).
 */
public class ScheduledJobService extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        long id = params.getExtras() == null
                ? -1 : params.getExtras().getLong("id", -1);
        if (id < 0) return false;
        new Thread(() -> {
            try {
                ScheduledMessages.sendEntry(this, id);
            } catch (Exception ignored) {
            } finally {
                jobFinished(params, false);
            }
        }).start();
        return true; // praca w tle
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true; // spróbuj ponownie później
    }
}
