package vn.longtrinh.gymtrack;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Build;
import android.os.SystemClock;
import android.widget.RemoteViews;

/**
 * One stopwatch for the whole app. Only the state is stored (running or paused, the start time moved by the
 * paused time, or the time kept while paused), so it keeps counting while the app is closed. The widget, the app
 * and the notification all draw their own ticking clock from it.
 */
final class Stopwatch {
    static final String CMD = "vn.longtrinh.gymtrack.STOPWATCH";
    static final String PLAY = "sw_c_play", PAUSE = "sw_c_pause", STOP = "sw_c_stop";
    static final int PLAY_DEFAULT = 0, PAUSE_DEFAULT = 7, STOP_DEFAULT = 5;
    static final int[] COLORS = {0xFF3B82F6, 0xFF22C55E, 0xFF14B8A6, 0xFFA855F7, 0xFFEC4899, 0xFFEF4444, 0xFFF59E0B, 0xFF6B7280};
    /** A new channel id each time the importance changes: an app cannot change the importance of a channel that already exists. */
    private static final String CHANNEL = "stopwatch_quiet";
    private static final int NOTE = 7001;
    /** The stopwatch stops by itself after this long, so a forgotten one doesn't run for days. */
    static final long MAX = 100L * 3600_000;

    /** Set by the open app so it redraws when a button on the widget or the notification is used. */
    static Runnable listener;

    static String[] names(Store s) {
        return s.t("Blue,Green,Teal,Purple,Pink,Red,Amber,Grey", "Xanh dương,Xanh lá,Xanh ngọc,Tím,Hồng,Đỏ,Hổ phách,Xám").split(",");
    }

    static int color(SharedPreferences p, String key, int fallback) {
        int i = p.getInt(key, fallback);
        return COLORS[i >= 0 && i < COLORS.length ? i : fallback];
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    /** "idle", "run" or "pause". */
    static String state(SharedPreferences p) {
        String s = p.getString("sw_state", "idle");
        if (s.equals("run")) return System.currentTimeMillis() - p.getLong("sw_start", System.currentTimeMillis()) >= MAX ? "idle" : s;
        return s.equals("pause") ? s : "idle";
    }

    static long elapsed(SharedPreferences p) {
        String s = state(p);
        if (s.equals("run")) return Math.max(0, System.currentTimeMillis() - p.getLong("sw_start", System.currentTimeMillis()));
        return s.equals("pause") ? p.getLong("sw_acc", 0) : 0;
    }

    /** Starts from 0 when idle, pauses when running, continues when paused; "stop" goes back to idle. */
    static void command(Context c, String cmd) {
        SharedPreferences p = prefs(c);
        String s = state(p);
        long now = System.currentTimeMillis();
        SharedPreferences.Editor e = p.edit();
        if ("stop".equals(cmd)) {
            e.putString("sw_state", "idle").remove("sw_start").remove("sw_acc");
        } else if (s.equals("idle")) {
            e.putString("sw_state", "run").putLong("sw_start", now).putLong("sw_acc", 0);
        } else if (s.equals("run")) {
            e.putString("sw_state", "pause").putLong("sw_acc", Math.max(0, now - p.getLong("sw_start", now)));
        } else {
            e.putString("sw_state", "run").putLong("sw_start", now - p.getLong("sw_acc", 0));
        }
        e.commit();
        GymWidget.log(c, "stopwatch " + state(p));
        sync(c);
    }

    /** Redraws the notification, the widgets and the open app from the stored state. */
    static void sync(Context c) {
        Context app = c.getApplicationContext();
        SharedPreferences p = prefs(app);
        // The widget and the open app come first, so a failure further down can never leave them showing the old state.
        try {
            GymWidget.updateAll(app);
        } catch (RuntimeException e) {
            GymWidget.log(app, "updateAll failed " + e.getClass().getSimpleName() + " " + e.getMessage());
        }
        if (listener != null) listener.run();
        try {
            android.app.AlarmManager alarms = app.getSystemService(android.app.AlarmManager.class);
            PendingIntent end = action(app, 3, "stop");
            if (state(p).equals("run")) alarms.set(android.app.AlarmManager.RTC, p.getLong("sw_start", 0) + MAX, end);
            else alarms.cancel(end);
        } catch (RuntimeException ignored) {
            // Only the 100 hour auto-stop is lost.
        }
        try {
            notification(app);
            // While it runs a foreground service redraws the notification every second, because some lock screens
            // show only the text of the notification and would stay on the time of the last redraw.
            if (state(p).equals("run") && build(app) != null) {
                app.startForegroundService(new Intent(app, StopwatchService.class));
            }
        } catch (RuntimeException ignored) {
            // Not allowed right now: the notification still has its own running clock.
        }
    }

    static String format(long ms) {
        long total = ms / 1000;
        long h = total / 3600, m = total % 3600 / 60, s = total % 60;
        return h > 0 ? String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s) : String.format(java.util.Locale.US, "%d:%02d", m, s);
    }

    private static PendingIntent action(Context c, int code, String cmd) {
        return PendingIntent.getBroadcast(c, code, new Intent(c, GymWidget.class).setAction(CMD).putExtra("cmd", cmd),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** The ongoing notification, also shown on the lock screen. Needs the notification permission on Android 13+. */
    private static void notification(Context c) {
        Notification n = build(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (n != null) nm.notify(NOTE, n);
        else if (state(prefs(c)).equals("idle")) nm.cancel(NOTE);
    }

    /** Default importance so it ranks above low ones and never pops up as a banner; silent: no sound or vibration. */
    private static void makeChannel(NotificationManager nm, Store s) {
        for (String old : new String[]{"stopwatch", "stopwatch_top"}) {
            if (nm.getNotificationChannel(old) != null) nm.deleteNotificationChannel(old);
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL, s.t("Stopwatch", "Đồng hồ bấm giờ"), NotificationManager.IMPORTANCE_DEFAULT);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        channel.setSound(null, null);
        channel.enableVibration(false);
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
    }

    /** The notification for the current state, or null when idle or when the notification permission is missing. */
    static Notification build(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        SharedPreferences p = prefs(c);
        String state = state(p);
        if (state.equals("idle")) return null;
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return null;
        Store s = new Store(c);
        boolean run = state.equals("run");
        long el = elapsed(p);
        makeChannel(nm, s);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.notif_stopwatch);
        v.setImageViewBitmap(R.id.noteDial, dial(c, el, run, color(p, PLAY, PLAY_DEFAULT)));
        v.setChronometer(R.id.noteTime, SystemClock.elapsedRealtime() - el, null, run);
        v.setTextViewText(R.id.noteInfo, run ? s.t("Running", "Đang chạy") : s.t("Paused", "Tạm dừng"));
        v.setTextViewText(R.id.noteToggleText, run ? s.t("Pause", "Tạm dừng") : s.t("Resume", "Chạy tiếp"));
        v.setInt(R.id.noteToggleBg, "setColorFilter", run ? color(p, PAUSE, PAUSE_DEFAULT) : color(p, PLAY, PLAY_DEFAULT));
        v.setOnClickPendingIntent(R.id.noteToggle, action(c, 1, "toggle"));
        v.setTextViewText(R.id.noteStopText, s.t("Stop", "Dừng"));
        v.setInt(R.id.noteStopBg, "setColorFilter", color(p, STOP, STOP_DEFAULT));
        v.setOnClickPendingIntent(R.id.noteStop, action(c, 2, "stop"));
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_stopwatch)
                .setContentTitle(s.t("Stopwatch", "Đồng hồ bấm giờ"))
                .setContentText(format(el))
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setCustomContentView(v)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory("stopwatch")
                .setWhen(System.currentTimeMillis())
                .setShowWhen(false)
                .setColor(color(p, PLAY, PLAY_DEFAULT))
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        Notification.Builder lock = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_stopwatch)
                .setContentTitle(s.t("Stopwatch", "Đồng hồ bấm giờ"))
                .setContentText((run ? s.t("Running ", "Đang chạy ") : s.t("Paused ", "Tạm dừng ")) + format(el))
                .setShowWhen(run)
                .setUsesChronometer(run)
                .setWhen(System.currentTimeMillis() - el)
                .setColor(color(p, PLAY, PLAY_DEFAULT));
        lock.addAction(0, run ? s.t("Pause", "Tạm dừng") : s.t("Resume", "Chạy tiếp"), action(c, 1, "toggle"));
        lock.addAction(0, s.t("Stop", "Dừng"), action(c, 2, "stop"));
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        b.setPublicVersion(lock.build());
        return b.build();
    }

    /** A round stopwatch face with a red second hand that points at the seconds of the elapsed time. */
    private static Bitmap dial(Context c, long ms, boolean run, int accent) {
        float density = c.getResources().getDisplayMetrics().density;
        int px = Math.round(64 * density);
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        float u = px / 64f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF0F1322);
        canvas.drawCircle(32 * u, 33 * u, 28 * u, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3 * u);
        p.setColor(run ? accent : 0xFF6B7280);
        canvas.drawCircle(32 * u, 33 * u, 28 * u, p);
        p.setStyle(Paint.Style.FILL);
        canvas.drawRoundRect(29 * u, 1 * u, 35 * u, 5.5f * u, u, u, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * u);
        p.setColor(0xFF6B7280);
        for (int i = 0; i < 12; i++) {
            double a = Math.toRadians(i * 30);
            float inner = i % 3 == 0 ? 20 : 23;
            canvas.drawLine((float) (32 * u + Math.sin(a) * inner * u), (float) (33 * u - Math.cos(a) * inner * u),
                    (float) (32 * u + Math.sin(a) * 25 * u), (float) (33 * u - Math.cos(a) * 25 * u), p);
        }
        double hand = Math.toRadians(ms / 1000 % 60 * 6);
        p.setColor(run ? 0xFFF87171 : 0xFF9CA3AF);
        p.setStrokeWidth(2.5f * u);
        p.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(32 * u, 33 * u, (float) (32 * u + Math.sin(hand) * 19 * u), (float) (33 * u - Math.cos(hand) * 19 * u), p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFF3F4F6);
        canvas.drawCircle(32 * u, 33 * u, 3 * u, p);
        return b;
    }

    /** Placeholder shown for an instant if the service has to start while there is nothing to show. */
    static Notification placeholder(Context c) {
        makeChannel(c.getSystemService(NotificationManager.class), new Store(c));
        return new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stopwatch).build();
    }

    static final int NOTE_ID = NOTE;

    /** A round button with a white play, pause or stop symbol, drawn to a size in dp. */
    static Bitmap button(int color, String kind, int dp, float scale) {
        int px = Math.max(8, Math.round(dp * scale));
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        canvas.drawCircle(px / 2f, px / 2f, px / 2f, p);
        symbol(canvas, p, kind, px / 24f);
        return b;
    }

    /** White symbol only (28 dp square), drawn in the middle of a widget button. */
    static Bitmap icon(String kind, float scale) {
        int px = Math.round(28 * scale);
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        symbol(new Canvas(b), new Paint(Paint.ANTI_ALIAS_FLAG), kind, px / 24f);
        return b;
    }

    private static void symbol(Canvas canvas, Paint p, String kind, float u) {
        p.setColor(0xFFFFFFFF);
        if (kind.equals("play")) {
            Path t = new Path();
            t.moveTo(9.5f * u, 7 * u);
            t.lineTo(17.5f * u, 12 * u);
            t.lineTo(9.5f * u, 17 * u);
            t.close();
            canvas.drawPath(t, p);
        } else if (kind.equals("pause")) {
            canvas.drawRoundRect(8 * u, 7 * u, 11 * u, 17 * u, u, u, p);
            canvas.drawRoundRect(13 * u, 7 * u, 16 * u, 17 * u, u, u, p);
        } else {
            canvas.drawRoundRect(8 * u, 8 * u, 16 * u, 16 * u, 1.5f * u, 1.5f * u, p);
        }
    }
}
