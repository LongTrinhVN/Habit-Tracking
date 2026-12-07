package vn.longtrinh.gymtrack;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.RemoteViews;
import org.json.JSONObject;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Set;

public class GymWidget extends AppWidgetProvider {
    private static final String TOGGLE = "vn.longtrinh.gymtrack.TOGGLE";
    private static final String MIDNIGHT = "vn.longtrinh.gymtrack.MIDNIGHT";
    private static final int GREY = 0xFF9CA3AF, GREY_TEXT = 0xFFF3F4F6, DARK = 0xFF101216;
    private static final int GREY_ALPHA = 153; // 0.6

    @Override
    public void onReceive(Context c, Intent i) {
        String action = i.getAction();
        if (MIDNIGHT.equals(action) || Intent.ACTION_DATE_CHANGED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action) || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            // A new day: redraw the grid, the month count and the tick button.
            updateAll(c);
            schedule(c);
        } else if (TOGGLE.equals(action)) {
            if (new Store(c).toggle(i.getStringExtra("habit"), LocalDate.now())) Haptics.tick(c, true);
            updateAll(c);
            // Keep the process alive until a queued auto sync has finished.
            PendingResult pending = goAsync();
            DriveSync.QUEUE.execute(pending::finish);
        } else {
            super.onReceive(c, i);
        }
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) update(c, m, id);
        schedule(c);
    }

    /** Redraws every widget and sets the next midnight refresh; used when the app is opened. */
    static void refresh(Context c) {
        if (AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, GymWidget.class)).length == 0) return;
        updateAll(c);
        schedule(c);
    }

    @Override
    public void onEnabled(Context c) {
        schedule(c);
    }

    @Override
    public void onDisabled(Context c) {
        c.getSystemService(AlarmManager.class).cancel(midnightIntent(c));
    }

    private static PendingIntent midnightIntent(Context c) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, GymWidget.class).setAction(MIDNIGHT),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Wakes the widget just after the next midnight. Not exact and not waking the phone, which is enough. */
    private static void schedule(Context c) {
        long at = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 30_000;
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC, at, midnightIntent(c));
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle options) {
        update(c, m, id);
    }

    @Override
    public void onDeleted(Context c, int[] ids) {
        Store s = new Store(c);
        for (int id : ids) s.prefs.edit().remove("widget_" + id).remove("alpha_" + id).remove("bg_" + id).apply();
    }

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        for (int id : m.getAppWidgetIds(new ComponentName(c, GymWidget.class))) update(c, m, id);
    }

    static void update(Context c, AppWidgetManager m, int id) {
        Store s = new Store(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        String habitId = s.prefs.getString("widget_" + id, "");
        JSONObject h = s.habit(habitId);
        v.setInt(R.id.bg, "setColorFilter", s.background(s.prefs.contains("bg_" + id) ? "bg_" + id : "bg_default"));
        v.setInt(R.id.bg, "setImageAlpha", s.prefs.getInt("alpha_" + id, s.prefs.getInt("alpha_default", 55)) * 255 / 100);
        PendingIntent open = PendingIntent.getActivity(c, id, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(R.id.grid, open);
        if (h == null) {
            v.setImageViewBitmap(R.id.grid, null);
            v.setInt(R.id.tickBg, "setColorFilter", 0xFF84CC16);
            v.setInt(R.id.tickBg, "setImageAlpha", 255);
            v.setTextColor(R.id.tick, DARK);
            v.setTextViewText(R.id.tick, s.t("Open app", "Mở app"));
            v.setOnClickPendingIntent(R.id.tickBox, open);
        } else {
            Set<LocalDate> days = s.days(habitId);
            LocalDate today = LocalDate.now();
            long month = days.stream().filter(d -> d.getYear() == today.getYear() && d.getMonth() == today.getMonth()).count();
            String label = (days.contains(today) ? s.t("✓ Done", "✓ Đã tập") : s.t("Tick today", "Tick hôm nay"))
                    + s.t(" · " + month + " this month", " · tháng này " + month);
            int goal = s.prefs.getInt("goal_" + habitId, 0);
            if (goal > 0) {
                LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                long week = days.stream().filter(d -> !d.isBefore(monday) && !d.isAfter(today)).count();
                label += " · " + week + "/" + goal;
            }
            int color = Store.color(h.optString("color"));
            Bundle o = m.getAppWidgetOptions(id);
            int width = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
            int height = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
            float scale = Math.min(c.getResources().getDisplayMetrics().density, 2f);
            v.setImageViewBitmap(R.id.grid, grid(s, days, color,
                    Math.max(100, (width > 0 ? width : 250) - 16), Math.max(24, (height > 0 ? height : 120) - 52), scale));
            // Once today is ticked the button goes grey; tapping it again still unticks.
            boolean done = days.contains(today);
            v.setInt(R.id.tickBg, "setColorFilter", done ? GREY : color);
            v.setInt(R.id.tickBg, "setImageAlpha", done ? GREY_ALPHA : 255);
            v.setTextColor(R.id.tick, done ? GREY_TEXT : DARK);
            v.setTextViewText(R.id.tick, label);
            Intent toggle = new Intent(c, GymWidget.class).setAction(TOGGLE).putExtra("habit", habitId);
            v.setOnClickPendingIntent(R.id.tickBox, PendingIntent.getBroadcast(c, id, toggle, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }
        m.updateAppWidget(id, v);
    }

    /** Last 4 weeks, Monday first, drawn to the widget's current size (in dp). */
    private static Bitmap grid(Store s, Set<LocalDate> days, int color, int w, int h, float scale) {
        String[] names = s.t("M,T,W,T,F,S,S", "T2,T3,T4,T5,T6,T7,CN").split(",");
        Bitmap b = Bitmap.createBitmap((int) (w * scale), (int) (h * scale), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        canvas.scale(scale, scale);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(11);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        LocalDate today = LocalDate.now();
        LocalDate start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(3);
        float head = h >= 60 ? 15 : 0;
        float cw = w / 7f, ch = (h - head) / 4f;
        for (int col = 0; col < 7; col++) {
            p.setColor(0xFFFFFFFF);
            if (head > 0) canvas.drawText(names[col], col * cw + cw / 2, 11, p);
            for (int row = 0; row < 4; row++) {
                LocalDate d = start.plusDays(row * 7 + col);
                float x = col * cw + 2, y = head + row * ch + 1.5f;
                float right = x + cw - 4, bottom = y + ch - 3;
                p.setColor(days.contains(d) ? color : d.isAfter(today) ? 0x22FFFFFF : 0x55FFFFFF);
                canvas.drawRoundRect(x, y, right, bottom, 5, 5, p);
                if (d.equals(today)) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(1.5f);
                    p.setColor(0xFFFFFFFF);
                    canvas.drawRoundRect(x, y, right, bottom, 5, 5, p);
                    p.setStyle(Paint.Style.FILL);
                }
            }
        }
        return b;
    }
}
