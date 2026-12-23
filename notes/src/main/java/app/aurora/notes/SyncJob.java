package app.aurora.notes;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Система запускает обмен, когда телефон в Wi-Fi. Не дома — повторит позже сама. */
public final class SyncJob extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> jobFinished(params, !Sync.run(getApplicationContext()))).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
