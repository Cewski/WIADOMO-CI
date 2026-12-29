package pl.piotr.wiadomosci;

import android.app.job.JobParameters;
import android.app.job.JobService;

/**
 * Automatyczne ponowienie pobrania MMS z listy oczekujących po backoffie
 * (v0.14.1). Job jest trwały (persisted), wymaga sieci i jest planowany
 * przez MmsManager.scheduleRetryJob na najbliższy termin ponowienia;
 * samo pobranie zleca systemowa usługa MMS jak przy ręcznym pobraniu.
 * Działa tylko przy włączonym auto-pobieraniu MMS.
 */
public class MmsDownloadJobService extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try {
                MmsManager.retryDuePending(this);
            } catch (Exception ignored) {
            } finally {
                jobFinished(params, false);
            }
        }).start();
        return true; // praca w tle
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true; // przeplanuj przy kolejnej okazji (sieć wróci)
    }
}
