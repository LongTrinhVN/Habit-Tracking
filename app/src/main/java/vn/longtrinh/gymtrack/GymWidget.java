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
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.content.SharedPreferences;
import android.text.TextPaint;
import android.text.TextUtils;
import android.widget.RemoteViews;
import org.json.JSONObject;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Set;

public class GymWidget extends AppWidgetProvider {
    private static final String TOGGLE = "vn.longtrinh.gymtrack.TOGGLE";
    private static final String MIDNIGHT = "vn.longtrinh.gymtrack.MIDNIGHT";
    private static final String REFRESH = "vn.longtrinh.gymtrack.REFRESH";
    /** Below this width (dp) the widget keeps its old look; wider, it adds the weather and events column. */
    private static final int WIDE_DP = 300;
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
        } else if (Stopwatch.CMD.equals(action)) {
            // A button of the stopwatch on the widget or in its notification.
            log(c, "click " + i.getStringExtra("cmd"));
            Stopwatch.command(c, i.getStringExtra("cmd"));
        } else if (REFRESH.equals(action)) {
            // Tapping the weather and events column reloads the weather now.
            PendingResult pending = goAsync();
            Weather.EXEC.execute(() -> {
                try {
                    Weather.refresh(c.getApplicationContext());
                    updateAll(c.getApplicationContext());
                } finally {
                    pending.finish();
                }
            });
        } else {
            super.onReceive(c, i);
        }
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) remember(c, id, true);
        for (int id : ids) update(c, m, id, true);
        Weather.watchMove(c);
        schedule(c);
        RefreshJob.schedule(c);
    }

    /** Redraws every widget and sets the next midnight refresh; used when the app is opened. */
    static void refresh(Context c) {
        if (ids(c, AppWidgetManager.getInstance(c), false).isEmpty()) return;
        updateAll(c);
        schedule(c);
        RefreshJob.schedule(c);
    }

    @Override
    public void onEnabled(Context c) {
        schedule(c);
        RefreshJob.schedule(c);
    }

    @Override
    public void onDisabled(Context c) {
        c.getSystemService(AlarmManager.class).cancel(midnightIntent(c));
        RefreshJob.cancel(c);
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
        remember(c, id, true);
        log(c, "size #" + id + " " + options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) + "x" + options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0));
        // Holding or resizing a widget makes the launcher report many passing sizes. Redrawing for each one made the
        // widget flicker and stretch, so wait until the sizes stop changing and draw once, once.
        Runnable old = SETTLE.get(id);
        if (old != null) SETTLE_HANDLER.removeCallbacks(old);
        PendingResult previous = SETTLE_RESULT.get(id);
        if (previous != null) previous.finish();
        PendingResult pending = goAsync();
        SETTLE_RESULT.put(id, pending);
        Runnable run = () -> {
            try {
                // Always draw once the sizes have settled: another update during the hold may have drawn a passing size.
                update(c, m, id, true);
            } finally {
                SETTLE.remove(id);
                SETTLE_RESULT.remove(id);
                pending.finish();
            }
        };
        SETTLE.put(id, run);
        SETTLE_HANDLER.postDelayed(run, 800);
    }

    private static final android.os.Handler SETTLE_HANDLER = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final android.util.SparseArray<Runnable> SETTLE = new android.util.SparseArray<>();
    private static final android.util.SparseArray<PendingResult> SETTLE_RESULT = new android.util.SparseArray<>();

    @Override
    public void onDeleted(Context c, int[] ids) {
        Store s = new Store(c);
        for (int id : ids) {
            s.prefs.edit().remove("widget_" + id).remove("alpha_" + id).remove("bg_" + id).apply();
            remember(c, id, false);
        }
    }

    /** Last few widget events, shown in the app menu under "Widget diagnostics". */
    static void log(Context c, String line) {
        try {
            SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
            String[] old = p.getString("wd_log", "").split("\n");
            StringBuilder b = new StringBuilder();
            int from = Math.max(0, old.length - 11);
            for (int i = from; i < old.length; i++) if (!old[i].isEmpty()) b.append(old[i]).append('\n');
            b.append(java.time.LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))).append(' ').append(line);
            p.edit().putString("wd_log", b.toString()).apply();
        } catch (RuntimeException ignored) {
            // Logging must never break the widget.
        }
    }

    /** Widget ids the launcher has handed to this app (update, size change), kept in case Android's own list comes back short. */
    private static void remember(Context c, int id, boolean add) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
        for (String t : p.getString("wd_ids", "").split(",")) if (!t.isEmpty()) all.add(t);
        if (add ? all.add(String.valueOf(id)) : all.remove(String.valueOf(id))) p.edit().putString("wd_ids", TextUtils.join(",", all)).apply();
    }

    /** Every widget to draw: Android's list plus the remembered ones. Logs when the two lists differ. */
    private static java.util.Set<Integer> ids(Context c, AppWidgetManager m, boolean report) {
        java.util.LinkedHashSet<Integer> all = new java.util.LinkedHashSet<>();
        for (int id : m.getAppWidgetIds(new ComponentName(c, GymWidget.class))) all.add(id);
        int api = all.size();
        for (String t : c.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("wd_ids", "").split(",")) {
            if (!t.isEmpty()) all.add(Integer.parseInt(t));
        }
        if (report && api != all.size()) log(c, "updateAll android lists " + api + " widgets, remembered " + all.size());
        return all;
    }

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        for (int id : ids(c, m, true)) {
            try {
                update(c, m, id);
            } catch (RuntimeException e) {
                log(c, "update #" + id + " failed " + e.getClass().getSimpleName() + " " + e.getMessage());
            }
        }
    }

    static void update(Context c, AppWidgetManager m, int id) {
        update(c, m, id, false);
    }

    /**
     * refit = true reads the size the launcher reports now (when the widget is added or its size settled) and keeps it.
     * Other redraws (a stopwatch press, the weather, midnight) use the kept size, because the launcher can report
     * passing or odd sizes at those moments, which picked the wrong layout or squeezed the grid.
     */
    static void update(Context c, AppWidgetManager m, int id, boolean refit) {
        Store s = new Store(c);
        int width = 0, height = 0;
        String saved = s.prefs.getString("size_" + id, "");
        if (!refit && saved.matches("[1-9]\\d*x\\d+")) {
            String[] parts = saved.split("x");
            width = Integer.parseInt(parts[0]);
            height = Integer.parseInt(parts[1]);
        } else {
            Bundle o = m.getAppWidgetOptions(id);
            width = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
            height = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
            s.prefs.edit().putString("size_" + id, width + "x" + height).apply();
        }
        boolean wide = width >= WIDE_DP;
        RemoteViews v = new RemoteViews(c.getPackageName(), wide ? R.layout.widget_wide : R.layout.widget);
        String habitId = s.prefs.getString("widget_" + id, "");
        JSONObject h = s.habit(habitId);
        v.setInt(R.id.bg, "setColorFilter", s.background(s.prefs.contains("bg_" + id) ? "bg_" + id : "bg_default"));
        v.setInt(R.id.bg, "setImageAlpha", s.prefs.getInt("alpha_" + id, s.prefs.getInt("alpha_default", 55)) * 255 / 100);
        PendingIntent open = PendingIntent.getActivity(c, id, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(R.id.grid, open);
        float scale = Math.min(c.getResources().getDisplayMetrics().density, 2f);
        // Wide: the grid takes 53% of the width left after padding and a gap, the side column 47% (see widget_wide.xml).
        int inner = (width > 0 ? width : 250) - 16;
        int gridWidth = wide ? Math.round((inner - 8) * 0.53f) : inner;
        int gridHeight = Math.max(24, (height > 0 ? height : 120) - 52);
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
            v.setImageViewBitmap(R.id.grid, grid(s, days, color, Math.max(100, gridWidth), gridHeight, scale));
            // Once today is ticked the button goes grey; tapping it again still unticks.
            boolean done = days.contains(today);
            v.setInt(R.id.tickBg, "setColorFilter", done ? GREY : color);
            v.setInt(R.id.tickBg, "setImageAlpha", done ? GREY_ALPHA : 255);
            v.setTextColor(R.id.tick, done ? GREY_TEXT : DARK);
            v.setTextViewText(R.id.tick, label);
            Intent toggle = new Intent(c, GymWidget.class).setAction(TOGGLE).putExtra("habit", habitId);
            v.setOnClickPendingIntent(R.id.tickBox, PendingIntent.getBroadcast(c, id, toggle, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }
        stopwatchViews(c, v, open);
        if (wide) {
            LocalDate today = LocalDate.now();
            boolean calendarOk = Cal.canRead(c);
            List<Cal.Event> events = calendarOk ? Cal.forDay(Cal.range(c, today, today), today) : new java.util.ArrayList<>();
            int sideWidth = Math.round((inner - 8) * 0.47f);
            int sideHeight = Math.max(40, (height > 0 ? height : 120) - 16);
            v.setImageViewBitmap(R.id.side, side(s, Weather.cached(s.prefs), events, calendarOk, sideWidth, sideHeight, scale));
            v.setOnClickPendingIntent(R.id.side, PendingIntent.getBroadcast(c, id + 100_000,
                    new Intent(c, GymWidget.class).setAction(REFRESH), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }
        try {
            m.updateAppWidget(id, v);
            Weather.Data shown = Weather.cached(s.prefs);
            log(c, "drawn #" + id + (wide ? " wide " : " narrow ") + width + "x" + height + (shown.ok ? " weather " + Weather.updated(shown) + " " + shown.place : ""));
        } catch (RuntimeException e) {
            log(c, "draw failed #" + id + " " + e.getClass().getSimpleName() + " " + e.getMessage());
            RemoteViews bare = new RemoteViews(c.getPackageName(), R.layout.widget);
            bare.setTextViewText(R.id.tick, "! " + e.getClass().getSimpleName() + " " + e.getMessage());
            m.updateAppWidget(id, bare);
            return;
        }
    }

    /** The running time next to the tick button while the stopwatch runs or is paused. The system ticks the clock by itself, so it needs no redraw each second. */
    private static void stopwatchViews(Context c, RemoteViews v, PendingIntent open) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        String state = Stopwatch.state(p);
        if (state.equals("idle")) {
            v.setViewVisibility(R.id.swBox, android.view.View.GONE);
            v.setChronometer(R.id.swTime, android.os.SystemClock.elapsedRealtime(), null, false);
            return;
        }
        boolean run = state.equals("run");
        v.setViewVisibility(R.id.swBox, android.view.View.VISIBLE);
        v.setChronometer(R.id.swTime, android.os.SystemClock.elapsedRealtime() - Stopwatch.elapsed(p), null, run);
        v.setInt(R.id.swBg, "setColorFilter", run ? Stopwatch.color(p, Stopwatch.PLAY, Stopwatch.PLAY_DEFAULT) : GREY);
        v.setOnClickPendingIntent(R.id.swBox, open);
    }

    /** Redraws only the stopwatch time of every widget (no grid or weather bitmaps), so a press shows at once. */
    static void updateStopwatch(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        for (int id : ids(c, m, false)) {
            try {
                String saved = p.getString("size_" + id, "");
                boolean wide = saved.matches("[1-9]\\d*x\\d+") && Integer.parseInt(saved.split("x")[0]) >= WIDE_DP;
                RemoteViews v = new RemoteViews(c.getPackageName(), wide ? R.layout.widget_wide : R.layout.widget);
                PendingIntent open = PendingIntent.getActivity(c, id, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
                stopwatchViews(c, v, open);
                m.partiallyUpdateAppWidget(id, v);
            } catch (RuntimeException e) {
                log(c, "stopwatch partial #" + id + " failed " + e.getClass().getSimpleName() + " " + e.getMessage());
            }
        }
    }

    /** Last 4 weeks, Monday first, with the day of the month in each square, drawn to the widget's size (in dp). */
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
        float number = Math.min(10f, (ch - 3) * 0.5f);
        for (int col = 0; col < 7; col++) {
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(11);
            p.setStyle(Paint.Style.FILL);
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
                if (number >= 6.5f) {
                    // Day of the month, white like the numbers in the app; future days are dimmer.
                    p.setTextAlign(Paint.Align.LEFT);
                    p.setTextSize(number);
                    p.setColor(d.isAfter(today) ? 0x88FFFFFF : 0xFFFFFFFF);
                    canvas.drawText(String.valueOf(d.getDayOfMonth()), x + 3, y + (bottom - y) / 2 + number * 0.36f, p);
                    p.setTextAlign(Paint.Align.CENTER);
                }
            }
        }
        return b;
    }

    /** Brightens a dark calendar colour so it stays readable on the dark widget. */
    static int lift(int color) {
        float r = (color >> 16) & 255, g = (color >> 8) & 255, b = color & 255;
        float lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
        if (lum < 0.55f) {
            float t = (0.55f - lum) / (1f - lum);
            r += (255 - r) * t;
            g += (255 - g) * t;
            b += (255 - b) * t;
        }
        return 0xFF000000 | (int) r << 16 | (int) g << 8 | (int) b;
    }

    /** US AQI of the current hour from the saved forecast, or -1 when unknown. */
    private static int airNow(Store s) {
        try {
            org.json.JSONArray air = new JSONObject(s.prefs.getString("w_detail", "{}")).optJSONArray("aqi");
            long now = System.currentTimeMillis() / 1000;
            for (int i = 0; air != null && i < air.length(); i++) {
                org.json.JSONArray hour = air.getJSONArray(i);
                long start = hour.getLong(0);
                if (start <= now && now < start + 3600) return hour.getInt(1);
            }
        } catch (org.json.JSONException ignored) {
            // Unreadable detail: show no air quality.
        }
        return -1;
    }

    /** Weather and place on top, today's events below as coloured cards. Sizes in dp. */
    private static Bitmap side(Store s, Weather.Data w, List<Cal.Event> events, boolean calendarOk, int width, int height, float scale) {
        Bitmap b = Bitmap.createBitmap((int) (width * scale), (int) (height * scale), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        canvas.scale(scale, scale);
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        boolean old = w.ok && Weather.stale(w);
        int main = old ? 0xFF9CA3AF : 0xFFFFFFFF;

        // Line 1: icon, temperature and the rain chance for the next whole hour. A shadow keeps the text readable on any wallpaper.
        p.setShadowLayer(2.5f, 0, 1, 0xE6000000);
        if (w.ok) {
            p.setTypeface(Typeface.DEFAULT);
            p.setTextSize(16);
            boolean night = Weather.night(System.currentTimeMillis() / 1000, w.sunrise, w.sunset, w.tz);
            String icon = Weather.emoji(w.kind, night, w.icon);
            canvas.drawText(icon, 0, 17, p);
            float x = p.measureText(icon) + 4;
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(23);
            p.setColor(main);
            String temp = w.temp + "°";
            canvas.drawText(temp, x, 19, p);
            x += p.measureText(temp) + 6;
            p.setTextSize(13);
            canvas.drawText(TextUtils.ellipsize(Weather.popText(s, w), p, Math.max(0, width - x), TextUtils.TruncateAt.END).toString(), x, 16, p);
            // Line 2: place, and the air quality (or the time of the last update when unknown) on the right.
            int aqi = airNow(s);
            p.setTextSize(11);
            String right = aqi >= 0 ? "AQI " + aqi : Weather.updated(w);
            float rightWidth = p.measureText(right) + (aqi >= 0 ? 12 : 0);
            if (aqi >= 0) {
                int[] c = WeatherScreen.aqiColors(aqi);
                p.clearShadowLayer();
                p.setColor(c[0]);
                canvas.drawRoundRect(width - rightWidth, 23, width, 39, 6, 6, p);
                p.setColor(c[1]);
                canvas.drawText(right, width - rightWidth + 6, 35, p);
                p.setShadowLayer(2.5f, 0, 1, 0xE6000000);
            } else {
                p.setColor(main);
                canvas.drawText(right, width - rightWidth, 35, p);
            }
            p.setTextSize(13);
            p.setColor(main);
            String place = "📍 " + Weather.placeLabel(s, w);
            canvas.drawText(TextUtils.ellipsize(place, p, Math.max(0, width - rightWidth - 6), TextUtils.TruncateAt.END).toString(), 0, 35, p);
        } else {
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(17);
            p.setColor(0xFF9CA3AF);
            canvas.drawText("--°", 0, 17, p);
            p.setTypeface(Typeface.DEFAULT);
            p.setTextSize(11);
            String hint = Weather.error(s);
            if (hint.isEmpty()) hint = s.t("Tap to load weather", "Chạm để tải thời tiết");
            canvas.drawText(TextUtils.ellipsize(hint, p, Math.max(0, width - 38), TextUtils.TruncateAt.END).toString(), 36, 16, p);
        }
        p.clearShadowLayer();
        p.setColor(0x33FFFFFF);
        canvas.drawRect(0, 42, width, 43, p);

        float top = 47, avail = height - top;
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(11);
        p.setColor(0xFF9CA3AF);
        if (avail < 18) return b;
        if (!calendarOk) {
            canvas.drawText(TextUtils.ellipsize(s.t("Allow calendar in the app", "Cấp quyền lịch trong app"), p, width, TextUtils.TruncateAt.END).toString(), 0, top + 12, p);
            return b;
        }
        if (events.isEmpty()) {
            canvas.drawText(s.t("No events today", "Hôm nay không có sự kiện"), 0, top + 12, p);
            return b;
        }

        // Two-line cards when up to 3 fit; otherwise one-line cards. More events than fit end with "+N more".
        int total = events.size();
        float gap = 3, twoLine = 30, oneLine = 20, more = 12;
        int limit = Math.min(total, 3);
        boolean two = limit * (twoLine + gap) + (total > limit ? more : 0) <= avail + gap;
        float cardHeight = two ? twoLine : oneLine;
        int shown = limit;
        while (shown > 0 && shown * (cardHeight + gap) + (total > shown ? more : 0) > avail + gap) shown--;
        float y = top;
        RectF card = new RectF();
        for (int i = 0; i < shown; i++) {
            Cal.Event e = events.get(i);
            int accent = lift(e.color);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x73000000);
            card.set(0, y, width, y + cardHeight);
            canvas.drawRoundRect(card, 6, 6, p);
            p.setColor(accent);
            card.set(4, y + 4, 7, y + cardHeight - 4);
            canvas.drawRoundRect(card, 1.5f, 1.5f, p);
            String time = Cal.time(s, e);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(10);
            if (two) {
                canvas.drawText(time, 12, y + 12, p);
                p.setTypeface(Typeface.DEFAULT);
                p.setTextSize(11.5f);
                p.setColor(0xFFFFFFFF);
                canvas.drawText(TextUtils.ellipsize(e.title, p, width - 16, TextUtils.TruncateAt.END).toString(), 12, y + 25, p);
            } else {
                canvas.drawText(time, 12, y + 14, p);
                float x = 12 + p.measureText(time) + 5;
                p.setTypeface(Typeface.DEFAULT);
                p.setTextSize(11);
                p.setColor(0xFFFFFFFF);
                canvas.drawText(TextUtils.ellipsize(e.title, p, Math.max(0, width - x - 4), TextUtils.TruncateAt.END).toString(), x, y + 14, p);
            }
            y += cardHeight + gap;
        }
        if (total > shown) {
            p.setTypeface(Typeface.DEFAULT);
            p.setTextSize(10);
            p.setColor(0xFF9CA3AF);
            int rest = total - shown;
            canvas.drawText(s.t("+" + rest + " more", "+" + rest + " nữa"), 2, y + 9, p);
        }
        return b;
    }
}
