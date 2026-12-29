package pl.piotr.wiadomosci;

import android.app.job.JobParameters;
import android.app.job.JobService;

/**
 * Okresowe zadanie automatycznej kopii zapasowej (JobScheduler).
 * Zadanie jest trwałe (setPersisted w Backup.schedule), więc przetrwa
 * restart telefonu bez otwierania aplikacji. Job wykonuje kopię tylko,
 * gdy termin rzeczywiście minął — wcześniejsze/ponowione uruchomienie
 * nie robi nadprogramowej kopii i nie przyspiesza rotacji (H5).
 */
public class BackupJobService extends JobService {

    @Override
    public boolean onStartJob(JobParameters params) {
        if (!Backup.autoEnabled(this)) {
            jobFinished(params, false);
            return false;
        }
        if (!BackupFormat.backupDue(
                Backup.lastBackupAt(this), System.currentTimeMillis(),
                Backup.intervalMs(this))) {
            jobFinished(params, false);
            return false;
        }
        Backup.runAsync(this, result -> jobFinished(params, false), true);
        return true; // praca w tle
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true; // spróbuj ponownie później
    }
}
