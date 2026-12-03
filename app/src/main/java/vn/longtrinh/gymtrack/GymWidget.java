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
import android.os.Bundle;
import android.os.Bundle;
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
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle options) {
        update(c, m, id);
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

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle options) {
        update(c, m, id);
    }

    static void update(Context c, AppWidgetManager m, int id) {
        Store s = new Store(c);
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        String habitId = s.prefs.getString("widget_" + id, "");
        JSONObject h = s.habit(habitId);
        Bundle o = m.getAppWidgetOptions(id);
        float density = Math.min(c.getResources().getDisplayMetrics().density, 3f);
        int wDp = Math.max(o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180), 110) - 16;
        int hDp = Math.max(o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110), 80) - 16;
        v.setInt(R.id.bg, "setImageAlpha", s.prefs.getInt("alpha_" + id, 55) * 255 / 100);
        PendingIntent open = PendingIntent.getActivity(c, id, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(R.id.grid, open);
        String label;
        int color = 0xFF84CC16;
        if (h == null) {
            label = s.t("Open app", "Mở app");
            v.setImageViewBitmap(R.id.grid, null);
            v.setOnClickPendingIntent(R.id.tick, open);
        } else {
            Set<LocalDate> days = s.days(habitId);
            LocalDate today = LocalDate.now();
            long month = days.stream().filter(d -> d.getYear() == today.getYear() && d.getMonth() == today.getMonth()).count();
            label = (days.contains(today) ? s.t("✓ Done", "✓ Đã tập") : s.t("Tick today", "Tick hôm nay"))
                    + " · " + month + s.t(" this month", " buổi/tháng");
            int goal = s.prefs.getInt("goal_" + habitId, 0);
            if (goal > 0) {
                LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                long week = days.stream().filter(d -> !d.isBefore(monday) && !d.isAfter(today)).count();
                label += " · " + week + "/" + goal;
            }
            color = Store.color(h.optString("color"));
            v.setImageViewBitmap(R.id.grid, grid(s, days, color, (int) (wDp * density), (int) (Math.max(hDp - 36, 30) * density), density));
            v.setContentDescription(R.id.grid, h.optString("name"));
            Intent toggle = new Intent(c, GymWidget.class).setAction(TOGGLE).putExtra("habit", habitId);
            v.setOnClickPendingIntent(R.id.tick, PendingIntent.getBroadcast(c, id, toggle, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }
        v.setImageViewBitmap(R.id.tick, pill(label, color, (int) (wDp * density), (int) (30 * density), density));
        v.setContentDescription(R.id.tick, label);
        m.updateAppWidget(id, v);
    }

    private static Bitmap pill(String text, int color, int w, int h, float density) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        canvas.drawRoundRect(0, 0, w, h, h / 2f, h / 2f, p);
        p.setColor(0xFF101216);
        p.setFakeBoldText(true);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(12 * density);
        float room = w - h / 2f;
        if (p.measureText(text) > room) p.setTextSize(p.getTextSize() * room / p.measureText(text));
        canvas.drawText(text, w / 2f, h / 2f - (p.ascent() + p.descent()) / 2, p);
        return b;
    }

    /** Last 4 weeks, Monday first, drawn to the current widget size. */
    private static Bitmap grid(Store s, Set<LocalDate> days, int color, int w, int h, float density) {
        String[] names = s.t("M,T,W,T,F,S,S", "T2,T3,T4,T5,T6,T7,CN").split(",");
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(10 * density);
        float head = h >= 70 * density ? 14 * density : 0;
        float cw = w / 7f, ch = (h - head) / 4f, gap = 2 * density, round = 4 * density;
        LocalDate today = LocalDate.now();
        LocalDate start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(3);
        for (int col = 0; col < 7; col++) {
            if (head > 0) {
                p.setColor(0xFFFFFFFF);
                canvas.drawText(names[col], col * cw + cw / 2, 10 * density, p);
            }
            for (int row = 0; row < 4; row++) {
                LocalDate d = start.plusDays(row * 7 + col);
                float x = col * cw, y = head + row * ch;
                if (d.equals(today)) {
                    p.setColor(0xFFFFFFFF);
                    canvas.drawRoundRect(x, y, x + cw, y + ch, round, round, p);
                }
                p.setColor(days.contains(d) ? color : d.isAfter(today) ? 0x22FFFFFF : 0xFF555A64);
                canvas.drawRoundRect(x + gap, y + gap, x + cw - gap, y + ch - gap, round, round, p);
            }
        }
        return b;
    }
}
