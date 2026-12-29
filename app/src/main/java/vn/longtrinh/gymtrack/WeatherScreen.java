package vn.longtrinh.gymtrack;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Full-screen weather: one tab per place (the first is where the phone is, the others are cities the user added),
 * with an hourly table (temperature, rain, wind, humidity, UV, pressure, air quality) or a day-by-day list.
 */
final class WeatherScreen {
    private static final int TEXT = 0xFFF3F4F6, MUTED = 0xFF9CA3AF, RAIN = 0xFF60A5FA;
    private static final long REFRESH_AFTER = 20 * 60_000L;
    private static final int MAX_CITIES = 6;
    private static final int MISSING = Weather.MISSING;

    private final Activity act;
    private final Store s;
    private final int bg, card, soft;
    private final Consumer<Boolean> setExact;
    private final Runnable closed;
    private Dialog dialog;
    private LinearLayout page;
    private int tab;
    private boolean daily, panel, loading;
    private final HashSet<Integer> asked = new HashSet<>();

    WeatherScreen(Activity act, Store s, int bg, int card, int soft, Consumer<Boolean> setExact, Runnable closed) {
        this.act = act;
        this.s = s;
        this.bg = bg;
        this.card = card;
        this.soft = soft;
        this.setExact = setExact;
        this.closed = closed;
    }

    /** Opens on this tab (0 = phone location). */
    WeatherScreen at(int t) {
        tab = t;
        return this;
    }

    void show() {
        dialog = new Dialog(act, android.R.style.Theme_Material_NoActionBar);
        ScrollView scroll = new ScrollView(act);
        scroll.setBackgroundColor(bg);
        page = new LinearLayout(act);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(14), dp(10), dp(14), dp(24));
        scroll.addView(page);
        dialog.setContentView(scroll);
        dialog.setOnDismissListener(d -> closed.run());
        dialog.show();
        dialog.getWindow().setLayout(-1, -1);
        draw();
    }

    // ---- small view helpers ----

    private int dp(float v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private TextView glassChip(String value) {
        TextView t = tv(value, 12, 0xFFF8FAFC, true);
        GradientDrawable g = round(0x2EFFFFFF, 14);
        g.setStroke(dp(1), 0x4DFFFFFF);
        t.setBackground(g);
        t.setPadding(dp(10), dp(4), dp(10), dp(4));
        return t;
    }

    private View sunArcView(long now, long sunrise, long sunset, boolean night) {
        return new View(act) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF oval = new RectF();

            @Override
            protected void onDraw(Canvas c) {
                float pad = dp(6);
                float r = Math.min((getWidth() - pad * 2) / 2f, getHeight() - pad * 2);
                if (r <= 0) return;
                float cx = getWidth() / 2f;
                float cy = getHeight() - pad;
                oval.set(cx - r, cy - r, cx + r, cy + r);

                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(dp(2));
                p.setColor(0x55FFFFFF);
                c.drawArc(oval, 180, 180, false, p);

                float prog;
                if (night) prog = now >= sunset ? 1f : 0f;
                else prog = Math.max(0f, Math.min(1f, (float) (now - sunrise) / (sunset - sunrise)));

                if (prog > 0f) {
                    p.setColor(0xFFFDE68A);
                    c.drawArc(oval, 180, 180f * prog, false, p);
                }
                double rad = Math.toRadians(180 + 180f * prog);
                float sx = cx + (float) Math.cos(rad) * r;
                float sy = cy + (float) Math.sin(rad) * r;
                p.setStyle(Paint.Style.FILL);
                p.setColor(night ? 0xFFE2E8F0 : 0xFFFFF3B0);
                c.drawCircle(sx, sy, dp(4), p);
            }
        };
    }

    private TextView tv(String value, float size, int color, boolean bold) {
        TextView t = new TextView(act);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView pill(String value, int background, Runnable action) {
        TextView t = tv(value, 15, TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(background, 22));
        t.setMinHeight(dp(44));
        t.setMinWidth(dp(44));
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setOnClickListener(v -> action.run());
        return t;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(act);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(act);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams top(int margin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(margin);
        return p;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, -2, 1);
    }

    private static String fmt(int v, String unit) {
        return v == MISSING ? "–" : v + unit;
    }

    // ---- data ----

    private JSONObject city(int i) {
        try {
            return Weather.cities(s.prefs).getJSONObject(i);
        } catch (Exception e) {
            return null;
        }
    }

    private JSONObject detail(int t) {
        try {
            if (t == 0) {
                String raw = s.prefs.getString("w_detail", "");
                return raw.isEmpty() ? null : new JSONObject(raw);
            }
            JSONObject c = city(t - 1);
            return c == null ? null : c.optJSONObject("d");
        } catch (Exception e) {
            return null;
        }
    }

    private String name(int t) {
        if (t == 0) return Weather.placeLabel(s, Weather.cached(s.prefs));
        JSONObject c = city(t - 1);
        if (c == null) return "";
        String full = c.optString("name");
        int comma = full.indexOf(',');
        return comma > 0 ? full.substring(0, comma) : full;
    }

    /** US AQI by hour (epoch seconds), sorted. */
    private TreeMap<Long, Integer> airMap(JSONObject d) {
        TreeMap<Long, Integer> map = new TreeMap<>();
        JSONArray a = d.optJSONArray("aqi");
        if (a == null) return map;
        for (int i = 0; i < a.length(); i++) {
            JSONArray e = a.optJSONArray(i);
            if (e != null) map.put(e.optLong(0), e.optInt(1));
        }
        return map;
    }

    static int[] aqiColors(int v) {
        if (v <= 50) return new int[]{0xFFC0DD97, 0xFF173404};
        if (v <= 100) return new int[]{0xFFFAC775, 0xFF412402};
        if (v <= 150) return new int[]{0xFFF0997B, 0xFF4A1B0C};
        if (v <= 200) return new int[]{0xFFE24B4A, 0xFFFFFFFF};
        return new int[]{0xFFA32D2D, 0xFFFFFFFF};
    }

    private String aqiWord(int v) {
        if (v <= 50) return s.t("Good", "Tốt");
        if (v <= 100) return s.t("Moderate", "Trung bình");
        if (v <= 150) return s.t("Unhealthy for sensitive", "Kém");
        if (v <= 200) return s.t("Unhealthy", "Xấu");
        return s.t("Very unhealthy", "Rất xấu");
    }

    // ---- drawing ----

    private void go(int delta) {
        int n = 1 + Weather.cities(s.prefs).length();
        tab = (tab + delta + n) % n;
        panel = false;
        draw();
    }

    /** Swipe left/right on this view to change city; vertical drags still scroll the page. */
    private void swipeCities(View v) {
        float[] start = {0, 0};
        int slop = ViewConfiguration.get(act).getScaledTouchSlop();
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    start[0] = e.getRawX();
                    start[1] = e.getRawY();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(e.getRawX() - start[0]) > slop && Math.abs(e.getRawX() - start[0]) > Math.abs(e.getRawY() - start[1])) {
                        view.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    float dx = e.getRawX() - start[0];
                    if (Math.abs(dx) > dp(40) && Math.abs(dx) > Math.abs(e.getRawY() - start[1])) go(dx < 0 ? 1 : -1);
                    break;
                default:
                    break;
            }
            return true;
        });
    }

    private void draw() {
        page.removeAllViews();
        int n = 1 + Weather.cities(s.prefs).length();
        if (tab >= n) tab = n - 1;

        LinearLayout bar = row();
        bar.addView(pill("✕", card, () -> dialog.dismiss()));
        bar.addView(new View(act), weight());
        bar.addView(pill(loading ? "…" : "↻", card, () -> reload(true)));
        page.addView(bar);

        LinearLayout nav = row();
        nav.addView(pill("‹", card, () -> go(-1)));
        LinearLayout center = column();
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView title = tv((tab == 0 ? "📍 " : "") + name(tab), 18, TEXT, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        center.addView(title);
        center.addView(tv(tab == 0 ? (s.prefs.getBoolean("exact_loc", false) ? s.t("Exact location (GPS)", "Vị trí chính xác (GPS)")
                : s.t("Automatic location", "Vị trí tự động")) : s.t("Fixed city", "Thành phố cố định"), 12, MUTED, false));
        LinearLayout dots = row();
        dots.setGravity(Gravity.CENTER);
        for (int i = 0; i < n; i++) {
            TextView dot = tv("●", 8, i == tab ? TEXT : 0x55FFFFFF, false);
            dot.setPadding(dp(3), dp(2), dp(3), 0);
            dots.addView(dot);
        }
        center.addView(dots);
        swipeCities(center);
        LinearLayout.LayoutParams cp = weight();
        cp.leftMargin = dp(6);
        cp.rightMargin = dp(6);
        nav.addView(center, cp);
        nav.addView(pill("⚙", panel ? soft : card, () -> {
            panel = !panel;
            draw();
        }));
        LinearLayout.LayoutParams next = new LinearLayout.LayoutParams(-2, -2);
        next.leftMargin = dp(6);
        nav.addView(pill("›", card, () -> go(1)), next);
        page.addView(nav, top(8));

        if (panel) page.addView(panelView(), top(10));

        JSONObject d = detail(tab);
        try {
            if (d == null) {
                String hint = loading ? s.t("Loading…", "Đang tải…")
                        : tab == 0 && !Weather.error(s).isEmpty() ? Weather.error(s) : s.t("Tap ↻ to load the weather.", "Chạm ↻ để tải thời tiết.");
                page.addView(tv(hint, 14, MUTED, false), top(20));
            } else {
                content(d);
            }
        } catch (Exception e) {
            page.addView(tv(s.t("Couldn't show the weather. Tap ↻ to reload.", "Không hiển thị được. Chạm ↻ để tải lại."), 14, MUTED, false), top(20));
        }

        TextView add = pill("＋ " + s.t("Add city", "Thêm thành phố"), card, () -> searchCity(false));
        add.setTextSize(14);
        page.addView(add, top(14));
        TextView credit = tv(s.t("Weather: Visual Crossing · Air quality: Open-Meteo (CAMS)", "Thời tiết: Visual Crossing · Không khí: Open-Meteo (CAMS)"), 10, MUTED, false);
        credit.setOnClickListener(v -> act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.visualcrossing.com/"))));
        page.addView(credit, top(10));

        boolean old = d == null || System.currentTimeMillis() - d.optLong("time", 0) > REFRESH_AFTER;
        if (old && !loading && asked.add(tab)) page.post(() -> reload(false));
    }

    private View panelView() {
        LinearLayout box = column();
        box.setBackground(round(card, 16));
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        if (tab == 0) {
            box.addView(tv(s.t("Location of this tab", "Vị trí của tab này"), 15, TEXT, true));
            boolean exact = s.prefs.getBoolean("exact_loc", false);
            box.addView(pill((exact ? "" : "✓ ") + s.t("Automatic (network, a few km)", "Tự động (vị trí mạng, vài km)"), exact ? bg : soft, () -> {
                setExact.accept(false);
                draw();
            }), top(8));
            box.addView(pill((exact ? "✓ " : "") + s.t("Exact (GPS)", "Chính xác (GPS)"), exact ? soft : bg, () -> {
                setExact.accept(true);
                draw();
            }), top(6));
            box.addView(tv(s.t("Exact uses GPS when the saved place is over 2 hours old, and reloads when you move about 8 km. Uses more battery.",
                    "Chính xác dùng GPS khi vị trí đã lưu cũ hơn 2 giờ, và tải lại khi bạn di chuyển khoảng 8 km. Tốn pin hơn."), 12, MUTED, false), top(8));
            if (!Weather.hasLocation(act)) {
                box.addView(tv(s.t("Location isn't allowed yet. Long-press the weather on the main screen to allow it.",
                        "Chưa cho phép vị trí. Nhấn giữ thẻ thời tiết ở màn chính để cho phép."), 12, MUTED, false), top(6));
            }
        } else {
            box.addView(tv(name(tab), 15, TEXT, true));
            box.addView(pill(s.t("Change to another city", "Đổi sang thành phố khác"), soft, () -> searchCity(true)), top(8));
            box.addView(pill(s.t("Remove this city", "Xoá thành phố này"), soft, this::removeCity), top(6));
        }
        return box;
    }

    private void content(JSONObject d) throws Exception {
        long now = System.currentTimeMillis() / 1000;
        TreeMap<Long, Integer> air = airMap(d);

        String kind = d.optString("cond", "cloud");
        int tz = d.optInt("tz");
        long sunrise = d.optLong("sunrise", 0), sunset = d.optLong("sunset", 0);
        boolean night = Weather.night(now, sunrise, sunset, tz);
        LinearLayout head = row();
        head.addView(tv(Weather.emoji(kind, night, d.optString("icon")), 38, 0xFFFFFFFF, false));
        LinearLayout temp = column();
        temp.addView(tv(fmt(d.optInt("temp", MISSING), "°"), 36, 0xFFFFFFFF, true));
        temp.addView(tv(s.t("Feels like ", "Cảm giác ") + fmt(d.optInt("feels", MISSING), "°"), 14, 0xFFFFFFFF, true));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.leftMargin = dp(12);
        head.addView(temp, tp);
        java.util.Map.Entry<Long, Integer> nowAir = air.floorEntry(now);
        if (nowAir != null) {
            int v = nowAir.getValue();
            int[] c = aqiColors(v);
            TextView chip = tv("AQI " + v + "\n" + aqiWord(v), 12, c[1], true);
            GradientDrawable chipBg = round(c[0], 14);
            chip.setBackground(chipBg);
            chip.setPadding(dp(10), dp(5), dp(10), dp(5));
            chip.setMaxLines(3);
            chip.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(-2, -2);
            chipLp.leftMargin = dp(12);
            head.addView(new View(act), weight());
            head.addView(chip, chipLp);
        }
        LinearLayout sky = column();
        sky.setPadding(dp(14), dp(12), dp(14), dp(12));
        sky.addView(head);
        if (sunrise > 0 && sunset > 0) {
            LinearLayout sunRow = row();
            sunRow.addView(tv("↑ " + Weather.clock(sunrise, tz), 13, 0xFFFDE68A, true));
            View arc = sunArcView(now, sunrise, sunset, night);
            LinearLayout.LayoutParams arcLp = new LinearLayout.LayoutParams(dp(64), dp(34));
            arcLp.leftMargin = dp(8);
            arcLp.rightMargin = dp(8);
            sunRow.addView(arc, arcLp);
            sunRow.addView(tv("↓ " + Weather.clock(sunset, tz), 13, 0xFFFDBA74, true));
            sky.addView(sunRow, top(8));
        }

        // Frosted mini stat pills from the current hour
        JSONArray hoursArr = d.optJSONArray("hours");
        JSONArray curHour = null;
        if (hoursArr != null) {
            for (int i = 0; i < hoursArr.length(); i++) {
                JSONArray h = hoursArr.optJSONArray(i);
                if (h != null && h.optLong(0) + 3600 > now) {
                    curHour = h;
                    break;
                }
            }
        }
        if (curHour != null) {
            LinearLayout pills = row();
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
            gap.rightMargin = dp(6);
            pills.addView(glassChip("💧 " + fmt(curHour.optInt(2, MISSING), "%")), gap);
            LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(-2, -2);
            gap2.rightMargin = dp(6);
            pills.addView(glassChip("💨 " + fmt(curHour.optInt(3, MISSING), " km/h")), gap2);
            pills.addView(glassChip(s.t("RH ", "Ẩm ") + fmt(curHour.optInt(4, MISSING), "%")));
            sky.addView(pills, top(10));
        }

        boolean golden = WeatherBackground.isGolden(now, sunrise, sunset, night);
        View skyCard = WeatherBackground.wrap(act, sky, kind, night, golden, 16);
        swipeCities(skyCard);
        page.addView(skyCard, top(14));

        LinearLayout tabs = row();
        tabs.addView(pill(s.t("Hourly", "Theo giờ"), daily ? card : soft, () -> {
            daily = false;
            draw();
        }), weight());
        LinearLayout.LayoutParams second = weight();
        second.leftMargin = dp(8);
        tabs.addView(pill(s.t("Daily", "Theo ngày"), daily ? soft : card, () -> {
            daily = true;
            draw();
        }), second);
        page.addView(tabs, top(14));

        LinearLayout body = column();
        body.setBackground(round(card, 16));
        body.setPadding(dp(10), dp(10), dp(10), dp(10));
        body.addView(daily ? dayList(d, air) : hourTable(d, air, now));
        page.addView(body, top(10));

        String when = Instant.ofEpochMilli(d.optLong("time", 0)).atZone(ZoneId.systemDefault()).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"));
        page.addView(tv(s.t("Updated ", "Cập nhật ") + when, 11, MUTED, false), top(6));
    }

    private TextView cell(String value, int color, boolean bold, int width, int height) {
        TextView t = tv(value, 13, color, bold);
        t.setGravity(Gravity.CENTER);
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(width), dp(height)));
        return t;
    }

    private View hourTable(JSONObject d, TreeMap<Long, Integer> air, long now) throws Exception {
        JSONArray hours = d.getJSONArray("hours");
        int tz = d.optInt("tz");
        List<JSONArray> cols = new ArrayList<>();
        for (int i = 0; i < hours.length(); i++) {
            JSONArray h = hours.getJSONArray(i);
            if (h.getLong(0) + 3600 > now) cols.add(h);
        }
        String[] labels = {s.t("Temp °", "Nhiệt độ °"), s.t("Rain %", "Mưa %"), s.t("Wind km/h", "Gió km/h"), s.t("Humidity %", "Ẩm %"),
                "UV", s.t("Pressure hPa", "Áp suất hPa"), "AQI"};
        int[] index = {1, 2, 3, 4, 5, 6};

        LinearLayout names = column();
        names.addView(cell("", MUTED, false, 84, 28));
        for (String label : labels) {
            TextView l = cell(label, MUTED, false, 84, 34);
            l.setTextSize(12);
            l.setGravity(Gravity.CENTER_VERTICAL);
            names.addView(l);
        }

        LinearLayout grid = column();
        LinearLayout header = new LinearLayout(act);
        for (int i = 0; i < cols.size(); i++) {
            JSONArray h = cols.get(i);
            int hour = Instant.ofEpochSecond(h.getLong(0)).atOffset(ZoneOffset.ofTotalSeconds(tz)).getHour();
            TextView t = cell(i == 0 ? s.t("Now", "Nay") : hour + "h", i == 0 ? TEXT : MUTED, i == 0, 46, 28);
            t.setTextSize(12);
            header.addView(t);
        }
        grid.addView(header);
        for (int r = 0; r < labels.length; r++) {
            LinearLayout line = new LinearLayout(act);
            for (JSONArray h : cols) {
                if (r < index.length) {
                    int v = h.optInt(index[r], MISSING);
                    boolean wet = r == 1 && v >= 50;
                    TextView tc = cell(fmt(v, ""), wet ? RAIN : TEXT, wet || r == 0, 46, 34);
                    if (r == 0) tc.setTextSize(16);
                    line.addView(tc);
                } else {
                    long hourStart = h.getLong(0) - h.getLong(0) % 3600;
                    Integer v = air.get(hourStart);
                    if (v == null) {
                        line.addView(cell("–", MUTED, false, 46, 34));
                    } else {
                        int[] c = aqiColors(v);
                        TextView t = cell(String.valueOf(v), c[1], true, 40, 28);
                        t.setBackground(round(c[0], 6));
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(28));
                        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                        t.setLayoutParams(lp);
                        line.addView(t);
                    }
                }
            }
            grid.addView(line);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(act);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(grid);
        LinearLayout both = new LinearLayout(act);
        both.addView(names, new LinearLayout.LayoutParams(dp(84), -2));
        both.addView(scroll, weight());
        return both;
    }

    private View dayList(JSONObject d, TreeMap<Long, Integer> air) throws Exception {
        JSONArray days = d.getJSONArray("days");
        int tz = d.optInt("tz");
        String[] names = "vi".equals(s.prefs.getString("lang", "en"))
                ? new String[]{"T2", "T3", "T4", "T5", "T6", "T7", "CN"}
                : new String[]{"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
        LinearLayout list = column();
        for (int i = 0; i < days.length(); i++) {
            JSONArray day = days.getJSONArray(i);
            long epoch = day.getLong(0);
            LocalDate date = Instant.ofEpochSecond(epoch).atOffset(ZoneOffset.ofTotalSeconds(tz)).toLocalDate();
            LinearLayout line = row();
            line.setPadding(0, dp(7), 0, dp(7));
            TextView label = tv(i == 0 ? s.t("Today", "Hôm nay") : names[date.getDayOfWeek().getValue() - 1], 14, TEXT, i == 0);
            line.addView(label, new LinearLayout.LayoutParams(dp(62), -2));
            line.addView(tv(Weather.icon(day.optString(5)), 20, TEXT, false), new LinearLayout.LayoutParams(dp(34), -2));
            int rain = day.optInt(2, MISSING);
            line.addView(tv(fmt(rain, "%"), 14, rain >= 50 ? RAIN : TEXT, rain >= 50), new LinearLayout.LayoutParams(dp(44), -2));
            TextView mid = tv("💨 " + fmt(day.optInt(3, MISSING), "") + " · UV " + fmt(day.optInt(4, MISSING), ""), 12, MUTED, false);
            mid.setSingleLine(true);
            mid.setEllipsize(TextUtils.TruncateAt.END);
            line.addView(mid, weight());
            int peak = -1;
            for (int v : air.subMap(epoch, epoch + 86400).values()) peak = Math.max(peak, v);
            if (peak >= 0) {
                int[] c = aqiColors(peak);
                TextView chip = tv("AQI " + peak, 12, c[1], true);
                chip.setBackground(round(c[0], 8));
                chip.setPadding(dp(6), dp(2), dp(6), dp(2));
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
                cp.rightMargin = dp(6);
                line.addView(chip, cp);
            }
            int max = day.optInt(6, MISSING), min = day.optInt(7, MISSING);
            TextView t = tv(max == MISSING || min == MISSING ? fmt(day.optInt(1, MISSING), "°") : max + "° / " + min + "°", 14, TEXT, true);
            t.setGravity(Gravity.END);
            line.addView(t, new LinearLayout.LayoutParams(dp(72), -2));
            list.addView(line);
        }
        list.addView(tv(s.t("Air quality is forecast for about the next 5 days only.", "Chất lượng không khí chỉ có dự báo khoảng 5 ngày đầu."), 11, MUTED, false), top(6));
        return list;
    }

    // ---- actions ----

    private void reload(boolean report) {
        if (loading) return;
        final int t = tab;
        final double[] at = new double[2];
        if (t > 0) {
            JSONObject c = city(t - 1);
            if (c == null) return;
            at[0] = c.optDouble("lat");
            at[1] = c.optDouble("lon");
        }
        loading = true;
        draw();
        Context app = act.getApplicationContext();
        Weather.EXEC.execute(() -> {
            String err;
            if (t == 0) err = Weather.refresh(app, report) ? "" : s.prefs.getString("w_error", "network");
            else err = Weather.refreshCity(app, at[0], at[1]);
            final String failed = err;
            act.runOnUiThread(() -> {
                loading = false;
                if (t == 0) GymWidget.updateAll(app);
                if (!failed.isEmpty()) Toast.makeText(app, Weather.errorText(s, failed), Toast.LENGTH_LONG).show();
                else if (report) Toast.makeText(app, s.t("Updated", "Đã cập nhật"), Toast.LENGTH_SHORT).show();
                if (dialog.isShowing()) draw();
            });
        });
    }

    private void removeCity() {
        try {
            JSONArray list = Weather.cities(s.prefs);
            list.remove(tab - 1);
            Weather.saveCities(s.prefs, list);
        } catch (Exception ignored) {
            return;
        }
        tab = Math.max(0, tab - 1);
        panel = false;
        asked.clear();
        draw();
    }

    /** Asks for a city name, then lists matches. Adds the pick as a new tab, or replaces the current tab's city. */
    private void searchCity(boolean replace) {
        if (!replace && Weather.cities(s.prefs).length() >= MAX_CITIES) {
            Toast.makeText(act, s.t("Up to " + MAX_CITIES + " extra cities.", "Tối đa " + MAX_CITIES + " thành phố thêm."), Toast.LENGTH_LONG).show();
            return;
        }
        LinearLayout box = column();
        box.setPadding(dp(24), dp(12), dp(24), 0);
        EditText query = new EditText(act);
        query.setSingleLine(true);
        query.setHint(s.t("City name", "Tên thành phố"));
        box.addView(query);
        new AlertDialog.Builder(act)
                .setTitle(replace ? s.t("Change city", "Đổi thành phố") : s.t("Add city", "Thêm thành phố"))
                .setView(box)
                .setPositiveButton(s.t("Search", "Tìm"), (dlg, w) -> {
                    String name = query.getText().toString().trim();
                    if (name.isEmpty()) return;
                    String language = "vi".equals(s.prefs.getString("lang", "en")) ? "vi" : "en";
                    Weather.EXEC.execute(() -> {
                        try {
                            List<Weather.Place> found = Weather.search(name, language);
                            act.runOnUiThread(() -> pickCity(found, replace));
                        } catch (Exception ex) {
                            act.runOnUiThread(() -> Toast.makeText(act, s.t("Couldn't search. Check the connection.", "Không tìm được. Kiểm tra kết nối."), Toast.LENGTH_LONG).show());
                        }
                    });
                })
                .setNegativeButton(s.t("Cancel", "Huỷ"), null)
                .show();
    }

    private void pickCity(List<Weather.Place> found, boolean replace) {
        if (found.isEmpty()) {
            Toast.makeText(act, s.t("No city found.", "Không tìm thấy thành phố."), Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[found.size()];
        for (int i = 0; i < names.length; i++) names[i] = found.get(i).name;
        new AlertDialog.Builder(act).setItems(names, (dlg, which) -> {
            Weather.Place place = found.get(which);
            try {
                if (replace) {
                    JSONArray list = Weather.cities(s.prefs);
                    list.put(tab - 1, new JSONObject().put("name", place.name).put("lat", place.lat).put("lon", place.lon));
                    Weather.saveCities(s.prefs, list);
                } else {
                    Weather.addCity(s.prefs, place);
                    tab = Weather.cities(s.prefs).length();
                }
            } catch (Exception e) {
                return;
            }
            panel = false;
            asked.clear();
            draw();
        }).show();
    }
}
