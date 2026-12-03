package vn.longtrinh.gymtrack;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.widget.RemoteViews;
import org.json.JSONObject;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Set;

public class GymWidget extends AppWidgetProvider {
    private static final String TOGGLE = "vn.longtrinh.gymtrack.TOGGLE";

    @Override
    public void onReceive(Context c, Intent i) {
        if (TOGGLE.equals(i.getAction())) {
            new Store(c).toggle(i.getStringExtra("habit"), LocalDate.now());
            updateAll(c);
        } else {
            super.onReceive(c, i);
        }
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) update(c, m, id);
    }

    @Override
    public void onDeleted(Context c, int[] ids) {
        Store s = new Store(c);
        for (int id : ids) s.prefs.edit().remove("widget_" + id).remove("alpha_" + id).apply();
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
        v.setInt(R.id.bg, "setImageAlpha", s.prefs.getInt("alpha_" + id, 55) * 255 / 100);
        PendingIntent open = PendingIntent.getActivity(c, id, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(R.id.grid, open);
        v.setOnClickPendingIntent(R.id.name, open);
        if (h == null) {
            v.setTextViewText(R.id.name, s.t("Track not found", "Không tìm thấy track"));
            v.setTextViewText(R.id.count, "");
            v.setImageViewBitmap(R.id.grid, null);
            v.setTextViewText(R.id.tick, s.t("Open app", "Mở app"));
            v.setOnClickPendingIntent(R.id.tick, open);
        } else {
            Set<LocalDate> days = s.days(habitId);
            LocalDate today = LocalDate.now();
            long month = days.stream().filter(d -> d.getYear() == today.getYear() && d.getMonth() == today.getMonth()).count();
            String count = s.t("This month: " + month, "Tháng này: " + month + " buổi");
            int goal = s.prefs.getInt("goal_" + habitId, 0);
            if (goal > 0) {
                LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                long week = days.stream().filter(d -> !d.isBefore(monday) && !d.isAfter(today)).count();
                count += s.t(" · Week ", " · Tuần ") + week + "/" + goal;
            }
            int color = Store.color(h.optString("color"));
            v.setTextViewText(R.id.name, h.optString("name"));
            v.setTextViewText(R.id.count, count);
            v.setImageViewBitmap(R.id.grid, grid(s, days, color));
            v.setInt(R.id.tick, "setBackgroundColor", color);
            v.setTextViewText(R.id.tick, days.contains(today) ? s.t("✓ Done today", "✓ Đã tập hôm nay") : s.t("Tick today", "Tick hôm nay"));
            Intent toggle = new Intent(c, GymWidget.class).setAction(TOGGLE).putExtra("habit", habitId);
            v.setOnClickPendingIntent(R.id.tick, PendingIntent.getBroadcast(c, id, toggle, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }
        m.updateAppWidget(id, v);
    }

    /** Last 4 weeks, Monday first. */
    private static Bitmap grid(Store s, Set<LocalDate> days, int color) {
        String[] names = s.t("Mon,Tue,Wed,Thu,Fri,Sat,Sun", "T2,T3,T4,T5,T6,T7,CN").split(",");
        Bitmap b = Bitmap.createBitmap(560, 260, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(24);
        LocalDate today = LocalDate.now();
        LocalDate start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(3);
        for (int col = 0; col < 7; col++) {
            p.setColor(0xFFFFFFFF);
            canvas.drawText(names[col], col * 80 + 40, 24, p);
            for (int row = 0; row < 4; row++) {
                LocalDate d = start.plusDays(row * 7 + col);
                float x = col * 80 + 6, y = 38 + row * 56;
                if (d.equals(today)) {
                    p.setColor(0xFFFFFFFF);
                    canvas.drawRoundRect(x - 4, y - 4, x + 72, y + 50, 16, 16, p);
                }
                p.setColor(days.contains(d) ? color : d.isAfter(today) ? 0x22FFFFFF : 0xFF555A64);
                canvas.drawRoundRect(x, y, x + 68, y + 46, 12, 12, p);
            }
        }
        return b;
    }
}
