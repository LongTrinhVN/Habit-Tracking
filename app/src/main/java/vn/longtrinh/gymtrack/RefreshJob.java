package vn.longtrinh.gymtrack;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import java.util.concurrent.TimeUnit;

/** Refreshes the weather and redraws the widgets on a timer, even when the app is closed. */
public class RefreshJob extends JobService {
    private static final int ID = 7;
    static final int[] CHOICES = {15, 30, 60, 120};

    @Override
    public boolean onStartJob(JobParameters params) {
        Context app = getApplicationContext();
        Weather.watchMove(app);
        Weather.EXEC.execute(() -> {
            try {
                Weather.refresh(app);
                Weather.refreshHomeCity(app);
                GymWidget.updateAll(app);
            } finally {
                jobFinished(params, false);
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }

    static int minutes(Context c) {
        int m = c.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("refresh_min", 30);
        for (int choice : CHOICES) if (choice == m) return m;
        return 30;
    }

    /**
     * Keeps one repeating job at the chosen interval. It runs only with a network, so on a flight it waits.
     * Android may shift the exact time to save battery; 15 minutes is the shortest it allows.
     */
    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        long every = TimeUnit.MINUTES.toMillis(minutes(c));
        JobInfo existing = js.getPendingJob(ID);
        // Re-scheduling restarts the timer, so leave a matching job alone.
        if (existing != null && existing.getIntervalMillis() == every) return;
        js.schedule(new JobInfo.Builder(ID, new ComponentName(c, RefreshJob.class))
                .setPeriodic(every)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build());
    }

    static void cancel(Context c) {
        c.getSystemService(JobScheduler.class).cancel(ID);
    }
}
