package vn.longtrinh.gymtrack;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** Runs only while the stopwatch is running and redraws its notification every second. */
public class StopwatchService extends Service {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            Notification n = Stopwatch.build(StopwatchService.this);
            if (n == null || !"run".equals(Stopwatch.state(getSharedPreferences("settings", MODE_PRIVATE)))) {
                stopForeground(n == null ? STOP_FOREGROUND_REMOVE : STOP_FOREGROUND_DETACH);
                stopSelf();
                return;
            }
            getSystemService(NotificationManager.class).notify(Stopwatch.NOTE_ID, n);
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notification n = Stopwatch.build(this);
        if (n == null) n = Stopwatch.placeholder(this);
        if (Build.VERSION.SDK_INT >= 34) startForeground(Stopwatch.NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(Stopwatch.NOTE_ID, n);
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 1000);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(tick);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
