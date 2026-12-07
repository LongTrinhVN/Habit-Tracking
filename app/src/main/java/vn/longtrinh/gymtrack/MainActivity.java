package vn.longtrinh.gymtrack;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.SeekBar;
import android.widget.Switch;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

public class MainActivity extends Activity {
    private static final int IMPORT = 1, EXPORT = 2, BACKUP = 3;
    private String exportId;
    private boolean exportHabitKit;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private Store s;
    private String selected;
    private YearMonth month = YearMonth.now();
    private int chartYear = LocalDate.now().getYear();
    private ScrollView scroll;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            selected = state.getString("selected");
            exportId = state.getString("exportId");
            exportHabitKit = state.getBoolean("exportHabitKit");
            month = YearMonth.parse(state.getString("month"));
            chartYear = state.getInt("year");
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("selected", selected);
        out.putString("exportId", exportId);
        out.putBoolean("exportHabitKit", exportHabitKit);
        out.putString("month", month.toString());
        out.putInt("year", chartYear);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Opening the app also refreshes the widgets and the midnight refresh, in case Android skipped them.
        GymWidget.refresh(this);
        render();
    }

    private void changed() {
        GymWidget.updateAll(this);
        render();
    }

    private int BG, CARD, SOFT;
    private static final int TEXT = 0xFFF3F4F6, MUTED = 0xFF9CA3AF, DARK = 0xFF101216;
    private static final int DONE_BG = 0x999CA3AF; // light grey at 0.6 alpha
    private static final int ORANGE = 0xFFF97316;

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView pill(String value, int background, int color, Runnable action) {
        TextView t = text(value, 15, color, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(background, 22));
        t.setMinHeight(dp(44));
        t.setMinWidth(dp(44));
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setOnClickListener(v -> action.run());
        return t;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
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

    private SwipeLayout card(LinearLayout parent) {
        SwipeLayout c = new SwipeLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 20));
        c.setPadding(dp(12), dp(12), dp(12), dp(12));
        parent.addView(c, top(12));
        return c;
    }

    private LinearLayout stepper(String title, Runnable back, Runnable next) {
        LinearLayout r = row();
        r.addView(pill("‹", SOFT, TEXT, back));
        TextView t = text(title, 16, TEXT, true);
        t.setGravity(Gravity.CENTER);
        r.addView(t, weight());
        r.addView(pill("›", SOFT, TEXT, next));
        return r;
    }

    private void render() {
        int scrollY = scroll == null ? 0 : scroll.getScrollY();
        s = new Store(this);
        BG = s.background("app_bg");
        CARD = lighten(BG, 0.06f);
        SOFT = lighten(BG, 0.12f);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        List<JSONObject> habits = s.habits();
        JSONObject h = s.habit(selected);
        if (h == null && !habits.isEmpty()) h = habits.get(0);
        selected = h == null ? null : h.optString("id");

        LinearLayout box = column();
        box.setPadding(dp(14), dp(14), dp(14), dp(24));

        LinearLayout header = row();
        header.addView(text("Gym Track", 22, TEXT, true), weight());
        header.addView(pill("⋮", CARD, TEXT, this::menu));
        box.addView(header);

        LinearLayout chips = row();
        for (JSONObject item : habits) {
            String id = item.optString("id");
            boolean on = id.equals(selected);
            int color = Store.color(item.optString("color"));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.rightMargin = dp(8);
            TextView chip = pill(item.optString("name"), on ? color : CARD, on ? DARK : color, () -> {
                selected = id;
                render();
            });
            chip.setOnLongClickListener(v -> {
                trackMenu(item);
                return true;
            });
            chips.addView(chip, p);
        }
        chips.addView(pill("+", CARD, TEXT, this::addMenu));
        HorizontalScrollView side = new HorizontalScrollView(this);
        side.setHorizontalScrollBarEnabled(false);
        side.addView(chips);
        box.addView(side, top(12));

        if (h != null) detail(box, h);

        scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.addView(box);
        setContentView(scroll);
        scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    private void show(String title, String[] names, Runnable... actions) {
        new AlertDialog.Builder(this).setTitle(title).setItems(names, (d, which) -> actions[which].run()).show();
    }

    private void menu() {
        boolean vi = "vi".equals(s.prefs.getString("lang", "en"));
        boolean lunar = s.prefs.getBoolean("lunar", false);
        show(null, new String[]{vi ? "English" : "Tiếng Việt", s.t("Appearance", "Giao diện"),
                        s.t("Lunar calendar: ", "Lịch âm: ") + (lunar ? s.t("on", "bật") : s.t("off", "tắt")),
                        s.t("Home screen shortcut", "Lối tắt ra màn hình chính"),
                        s.t("Drive backup", "Sao lưu Drive")},
                () -> {
                    s.prefs.edit().putString("lang", vi ? "en" : "vi").apply();
                    s.settingsChanged();
                    changed();
                },
                this::appearance,
                () -> {
                    s.prefs.edit().putBoolean("lunar", !lunar).apply();
                    s.settingsChanged();
                    render();
                },
                this::shortcutDialog,
                this::backupDialog);
    }

    /** Adds a home screen icon with a name typed by the user; the app's own name stays the same. */
    private void shortcutDialog() {
        ShortcutManager manager = getSystemService(ShortcutManager.class);
        if (manager == null || !manager.isRequestPinShortcutSupported()) {
            Toast.makeText(this, s.t("This launcher cannot add shortcuts", "Launcher này không hỗ trợ thêm lối tắt"), Toast.LENGTH_LONG).show();
            return;
        }
        LinearLayout box = column();
        box.setPadding(dp(24), dp(12), dp(24), 0);
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setText("Gym Track");
        name.setSelectAllOnFocus(true);
        box.addView(name);
        new AlertDialog.Builder(this)
                .setTitle(s.t("Name for the new icon", "Tên cho biểu tượng mới"))
                .setView(box)
                .setPositiveButton("OK", (d, w) -> {
                    String label = name.getText().toString().trim();
                    if (label.isEmpty()) return;
                    Drawable drawable = getDrawable(R.drawable.icon);
                    Bitmap bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
                    drawable.setBounds(0, 0, 192, 192);
                    drawable.draw(new Canvas(bitmap));
                    ShortcutInfo info = new ShortcutInfo.Builder(this, "gym_" + System.currentTimeMillis())
                            .setShortLabel(label).setLongLabel(label)
                            .setIcon(Icon.createWithBitmap(bitmap))
                            .setIntent(new Intent(this, MainActivity.class).setAction(Intent.ACTION_MAIN))
                            .build();
                    if (!manager.requestPinShortcut(info, null)) {
                        Toast.makeText(this, s.t("The launcher refused the shortcut", "Launcher từ chối lối tắt"), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(s.t("Cancel", "Huỷ"), null)
                .show();
    }

    private void addMenu() {
        show(null, new String[]{s.t("Create new track", "Tạo track mới"), s.t("Import from file", "Import từ file")},
                () -> editDialog(null),
                this::pickImport);
    }

    private void trackMenu(JSONObject h) {
        String id = h.optString("id");
        int goal = s.prefs.getInt("goal_" + id, 0);
        show(h.optString("name"), new String[]{
                        s.t("Edit", "Sửa"),
                        s.t("Delete", "Xoá"),
                        "Export",
                        s.t("Weekly goal: ", "Mục tiêu tuần: ") + (goal == 0 ? s.t("off", "tắt") : goal)},
                () -> editDialog(h),
                () -> confirm(s.t("Delete this track and all its history?", "Xoá track này và toàn bộ lịch sử?"), () -> {
                    s.deleteHabit(id);
                    changed();
                }),
                () -> show(s.t("Export format", "Định dạng export"), new String[]{
                                s.t("Compact (smallest, with settings)", "Gọn (nhẹ nhất, kèm cài đặt)"), "HabitKit"},
                        () -> pickExport(h, false),
                        () -> pickExport(h, true)),
                () -> {
                    String[] options = new String[8];
                    options[0] = s.t("Off", "Tắt");
                    for (int i = 1; i < 8; i++) options[i] = String.valueOf(i);
                    new AlertDialog.Builder(this).setItems(options, (dialog, which) -> {
                        s.setGoal(id, which);
                        changed();
                    }).show();
                });
    }

    private void backupDialog() {
        LinearLayout box = column();
        box.setPadding(dp(24), dp(12), dp(24), 0);
        String time = s.prefs.getString("backup_time", null);
        String error = s.prefs.getString("backup_error", null);
        boolean chosen = s.prefs.contains("backup_uri");
        TextView status = new TextView(this);
        status.setText((chosen ? s.t("Backup file chosen.", "Đã chọn file backup.") : s.t("No backup file yet.", "Chưa chọn file backup."))
                + "\n" + s.t("Last sync: ", "Lần sync cuối: ") + (time == null ? "-" : time)
                + (error == null ? "" : "\n" + s.t("Last error: ", "Lỗi gần nhất: ") + error));
        box.addView(status);
        Switch auto = new Switch(this);
        auto.setText(s.t("Auto sync after changes", "Tự sync khi có thay đổi"));
        auto.setChecked(s.prefs.getBoolean("auto_sync", false));
        auto.setOnCheckedChangeListener((view, on) -> {
            s.prefs.edit().putBoolean("auto_sync", on).apply();
            DriveSync.auto(getApplicationContext());
        });
        box.addView(auto, top(12));
        new AlertDialog.Builder(this)
                .setTitle(s.t("Drive backup", "Sao lưu Drive"))
                .setView(box)
                .setPositiveButton(s.t("Sync now", "Sync ngay"), (d, w) -> syncNow())
                .setNeutralButton(s.t("Choose file", "Chọn file"), (d, w) -> chooseBackup())
                .setNegativeButton(s.t("Close", "Đóng"), null)
                .show();
    }

    private void chooseBackup() {
        show(null, new String[]{
                        s.t("Use an existing file (overwrite it)", "Dùng file đã có (ghi đè)"),
                        s.t("Create a new file (first time)", "Tạo file mới (lần đầu)")},
                () -> confirm(s.t("The chosen file will be overwritten with the data on this phone. To restore from it instead, use + > Import first.",
                                "File được chọn sẽ bị ghi đè bằng dữ liệu trên máy này. Nếu muốn khôi phục từ file đó, hãy dùng + > Import trước."),
                        () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), BACKUP)),
                () -> startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json").putExtra(Intent.EXTRA_TITLE, "gymtrack_backup.json"), BACKUP));
    }

    private void syncNow() {
        if (!s.prefs.contains("backup_uri")) {
            Toast.makeText(this, s.t("Choose a location first", "Hãy chọn nơi lưu trước"), Toast.LENGTH_LONG).show();
            return;
        }
        Context app = getApplicationContext();
        DriveSync.QUEUE.execute(() -> {
            boolean ok = DriveSync.write(app);
            runOnUiThread(() -> Toast.makeText(app, ok ? s.t("Synced", "Đã sync")
                    : s.t("Not synced (no data or file error)", "Chưa sync (không có dữ liệu hoặc lỗi file)"), Toast.LENGTH_LONG).show());
        });
    }

    private static int lighten(int color, float amount) {
        int r = (color >> 16) & 255, g = (color >> 8) & 255, b = color & 255;
        r += (int) ((255 - r) * amount);
        g += (int) ((255 - g) * amount);
        b += (int) ((255 - b) * amount);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private Spinner backgroundPicker(String key) {
        Spinner spinner = new Spinner(this);
        spinner.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, s.backgroundNames()) {
            @Override
            public View getView(int position, View convert, ViewGroup parent) {
                return dot(super.getView(position, convert, parent), Store.BACKGROUNDS[position]);
            }

            @Override
            public View getDropDownView(int position, View convert, ViewGroup parent) {
                return dot(super.getDropDownView(position, convert, parent), Store.BACKGROUNDS[position]);
            }
        });
        spinner.setSelection(s.prefs.getInt(key, 0));
        return spinner;
    }

    /** App colour, plus colour and opacity applied to every widget on the home screen. */
    private void appearance() {
        LinearLayout box = column();
        box.setPadding(dp(24), dp(12), dp(24), 0);
        Spinner app = backgroundPicker("app_bg");
        Spinner widget = backgroundPicker("bg_default");
        SeekBar alpha = new SeekBar(this);
        alpha.setMax(100);
        alpha.setProgress(s.prefs.getInt("alpha_default", 55));
        TextView label = new TextView(this);
        String title = s.t("Widget background opacity: ", "Độ đậm nền widget: ");
        label.setText(title + alpha.getProgress() + "%");
        alpha.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean user) { label.setText(title + value + "%"); }
            public void onStartTrackingTouch(SeekBar bar) { }
            public void onStopTrackingTouch(SeekBar bar) { }
        });
        TextView appLabel = new TextView(this);
        appLabel.setText(s.t("App background", "Màu nền app"));
        TextView widgetLabel = new TextView(this);
        widgetLabel.setText(s.t("Widget background", "Màu nền widget"));
        box.addView(appLabel);
        box.addView(app);
        box.addView(widgetLabel, top(12));
        box.addView(widget);
        box.addView(label, top(12));
        box.addView(alpha);
        new AlertDialog.Builder(this)
                .setView(box)
                .setPositiveButton("OK", (d, which) -> {
                    s.setAppearance(app.getSelectedItemPosition(), widget.getSelectedItemPosition(), alpha.getProgress());
                    changed();
                })
                .setNegativeButton(s.t("Cancel", "Huỷ"), null)
                .show();
    }

    private LinearLayout tile(String value, String label, int color, View.OnClickListener click) {
        LinearLayout t = column();
        t.setBackground(round(CARD, 16));
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        t.addView(text(value, 24, color, true));
        t.addView(text(label, 12, MUTED, false));
        if (click != null) t.setOnClickListener(click);
        return t;
    }

    private void dayMenu(String id, LocalDate d) {
        LocalDate end = s.expiry(id);
        // With an end date set the only choice is to remove it; to move it, remove it and set a new one.
        if (end != null) {
            show(d.format(DATE), new String[]{s.t("Remove end date (", "Xoá ngày hết hạn (") + end.format(DATE) + ")"}, () -> {
                s.setExpiry(id, null);
                changed();
            });
        } else {
            show(d.format(DATE), new String[]{s.t("Set membership end date here", "Đặt ngày hết membership ở đây")}, () -> {
                s.setExpiry(id, d);
                changed();
            });
        }
    }

    private void detail(LinearLayout box, JSONObject h) {
        String id = h.optString("id");
        int color = Store.color(h.optString("color"));
        TreeSet<LocalDate> days = s.days(id);
        LocalDate today = LocalDate.now();
        boolean done = days.contains(today);

        LocalDate expiry = s.expiry(id);
        int mode = s.prefs.getInt("tile", 0);
        long thisMonth = days.stream().filter(d -> YearMonth.from(d).equals(YearMonth.now())).count();
        String cycleValue, cycleLabel;
        if (mode == 0) {
            cycleValue = String.valueOf(days.stream().filter(d -> d.getYear() == today.getYear()).count());
            cycleLabel = s.t("This year", "Năm nay");
        } else if (mode == 1) {
            cycleValue = String.valueOf(days.size());
            cycleLabel = s.t("Total", "Tổng");
        } else {
            cycleValue = days.isEmpty() ? "0.0" : String.format(Locale.US, "%.1f", ChronoUnit.DAYS.between(days.first(), today) / 365.25);
            cycleLabel = s.t("Years training", "Năm tập");
        }
        LinearLayout tiles = row();
        tiles.addView(tile(String.valueOf(thisMonth), s.t("This month", "Tháng này"), color, null), weight());
        LinearLayout.LayoutParams second = weight();
        second.leftMargin = dp(8);
        tiles.addView(tile(cycleValue, cycleLabel + " ⇄", color, v -> {
            s.prefs.edit().putInt("tile", (mode + 1) % 3).apply();
            render();
        }), second);
        if (expiry != null) {
            // The end date itself counts as the last day.
            LinearLayout.LayoutParams third = weight();
            third.leftMargin = dp(8);
            tiles.addView(tile(String.valueOf(Math.max(0, ChronoUnit.DAYS.between(today, expiry) + 1)),
                    s.t("Days left", "Ngày còn lại"), color, null), third);
        }
        box.addView(tiles, top(12));

        box.addView(pill(done ? s.t("✓ Done today", "✓ Đã tập hôm nay") : s.t("Tick today", "Tick hôm nay"),
                done ? DONE_BG : color, done ? TEXT : DARK, () -> {
                    if (s.toggle(id, LocalDate.now())) Haptics.tick(this, false);
                    changed();
                }), top(12));

        SwipeLayout calendar = card(box);
        calendar.onSwipe = step -> {
            month = month.plusMonths(step);
            fillCalendar(calendar, id, color, days);
        };
        fillCalendar(calendar, id, color, days);

        SwipeLayout monthly = card(box);
        monthly.onSwipe = step -> {
            chartYear += step;
            fillMonthly(monthly, color, days);
        };
        fillMonthly(monthly, color, days);

        TreeMap<Integer, Integer> years = new TreeMap<>();
        for (LocalDate d : days) years.merge(d.getYear(), 1, Integer::sum);
        if (!years.isEmpty()) {
            LinearLayout yearly = card(box);
            yearly.addView(text(s.t("By year", "Theo năm"), 16, TEXT, true));
            String[] yearNames = new String[years.size()];
            int[] totals = new int[years.size()];
            int i = 0;
            for (Map.Entry<Integer, Integer> e : years.entrySet()) {
                yearNames[i] = String.valueOf(e.getKey());
                totals[i++] = e.getValue();
            }
            yearly.addView(new BarChart(this, yearNames, totals, color), new LinearLayout.LayoutParams(-1, dp(140)));
        }
    }

    private void fillCalendar(SwipeLayout calendar, String id, int color, TreeSet<LocalDate> days) {
        calendar.removeAllViews();
        LocalDate today = LocalDate.now();
        long count = days.stream().filter(d -> YearMonth.from(d).equals(month)).count();
        calendar.addView(stepper(month.getMonthValue() + "/" + month.getYear() + " · " + count,
                () -> calendar.slide(-1), () -> calendar.slide(1)));
        String[] names = s.t("Mon,Tue,Wed,Thu,Fri,Sat,Sun", "T2,T3,T4,T5,T6,T7,CN").split(",");
        LinearLayout week = row();
        for (String name : names) {
            TextView t = text(name, 11, MUTED, false);
            t.setGravity(Gravity.CENTER);
            week.addView(t, weight());
        }
        calendar.addView(week, top(10));
        LocalDate expiry = s.expiry(id);
        boolean lunar = s.prefs.getBoolean("lunar", false);
        int day = 2 - month.atDay(1).getDayOfWeek().getValue();
        // Always six rows, so the card keeps its height while swiping.
        for (int r = 0; r < 6; r++) {
            LinearLayout line = row();
            for (int i = 0; i < 7; i++, day++) {
                FrameLayout cell = new FrameLayout(this);
                if (day >= 1 && day <= month.lengthOfMonth()) {
                    LocalDate d = month.atDay(day);
                    boolean on = days.contains(d);
                    TextView t = text(String.valueOf(day), 14, d.isAfter(today) ? 0xFF4B5563 : TEXT, on);
                    t.setGravity(Gravity.CENTER);
                    GradientDrawable circle = round(on ? color : 0, 18);
                    boolean last = d.equals(expiry);
                    // The membership end date gets an orange ring and a small label; today keeps a white ring.
                    if (last) circle.setStroke(dp(2), ORANGE);
                    else if (d.equals(today)) circle.setStroke(dp(2), TEXT);
                    t.setBackground(circle);
                    FrameLayout box = new FrameLayout(this);
                    box.addView(t, new FrameLayout.LayoutParams(-1, -1));
                    if (lunar) {
                        // Lunar day, small at the bottom right; the first of a lunar month also shows the month.
                        t.setPadding(0, last ? dp(5) : 0, 0, dp(3));
                        TextView l = text(Lunar.label(d), 8, on ? TEXT : d.isAfter(today) ? 0xFF4B5563 : MUTED, false);
                        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
                        lp.rightMargin = dp(4);
                        lp.bottomMargin = dp(3);
                        box.addView(l, lp);
                    }
                    if (last) {
                        t.setPadding(0, dp(5), 0, lunar ? dp(3) : 0);
                        TextView end = text(s.t("END", "HẾT"), 7, on ? DARK : ORANGE, true);
                        box.addView(end, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
                    }
                    if (!d.isAfter(today)) box.setOnClickListener(v -> {
                        if (s.toggle(id, d)) Haptics.tick(this, false);
                        changed();
                    });
                    box.setOnLongClickListener(v -> {
                        dayMenu(id, d);
                        return true;
                    });
                    cell.addView(box, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
                }
                line.addView(cell, new LinearLayout.LayoutParams(0, dp(42), 1));
            }
            calendar.addView(line);
        }
    }

    private void fillMonthly(SwipeLayout monthly, int color, TreeSet<LocalDate> days) {
        monthly.removeAllViews();
        int[] perMonth = new int[12];
        for (LocalDate d : days) if (d.getYear() == chartYear) perMonth[d.getMonthValue() - 1]++;
        monthly.addView(stepper(s.t("Months of ", "Theo tháng ") + chartYear,
                () -> monthly.slide(-1), () -> monthly.slide(1)));
        String[] monthNames = new String[12];
        for (int i = 0; i < 12; i++) monthNames[i] = String.valueOf(i + 1);
        monthly.addView(new BarChart(this, monthNames, perMonth, color), new LinearLayout.LayoutParams(-1, dp(160)));
    }

    private void confirm(String message, Runnable action) {
        new AlertDialog.Builder(this)
                .setMessage(message)
                .setPositiveButton("OK", (d, w) -> action.run())
                .setNegativeButton(s.t("Cancel", "Huỷ"), null)
                .show();
    }

    private void editDialog(JSONObject h) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 0);
        EditText name = new EditText(this);
        name.setHint(s.t("Name", "Tên"));
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        Spinner color = new Spinner(this);
        color.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, Store.COLORS) {
            @Override
            public View getView(int position, View convert, ViewGroup parent) {
                return swatch(super.getView(position, convert, parent), getItem(position));
            }

            @Override
            public View getDropDownView(int position, View convert, ViewGroup parent) {
                return swatch(super.getDropDownView(position, convert, parent), getItem(position));
            }
        });
        if (h != null) {
            name.setText(h.optString("name"));
            for (int i = 0; i < Store.COLORS.length; i++) if (Store.COLORS[i].equals(h.optString("color"))) color.setSelection(i);
        }
        box.addView(name);
        box.addView(color);
        new AlertDialog.Builder(this)
                .setView(box)
                .setPositiveButton("OK", (d, w) -> {
                    String value = name.getText().toString().trim();
                    if (value.isEmpty()) return;
                    if (h == null) s.addHabit(value, (String) color.getSelectedItem());
                    else s.editHabit(h.optString("id"), value, (String) color.getSelectedItem());
                    changed();
                })
                .setNegativeButton(s.t("Cancel", "Huỷ"), null)
                .show();
    }

    private View swatch(View view, String name) {
        return dot(view, Store.color(name));
    }

    private View dot(View view, int color) {
        GradientDrawable dot = round(color, 12);
        dot.setSize(dp(24), dp(24));
        dot.setStroke(dp(1), 0xFF9CA3AF);
        TextView t = (TextView) view;
        t.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null);
        t.setCompoundDrawablePadding(dp(12));
        return t;
    }

    private void pickImport() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), IMPORT);
    }

    private void pickExport(JSONObject h, boolean habitKit) {
        exportId = h.optString("id");
        exportHabitKit = habitKit;
        String name = h.optString("name").replaceAll("[^\\p{L}\\p{N}]+", "_");
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, "gymtrack_" + name + "_" + LocalDate.now() + ".json"), EXPORT);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        s = new Store(this);
        try {
            if (request == BACKUP) {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                s.prefs.edit().putString("backup_uri", uri.toString()).remove("backup_time").remove("backup_error").apply();
                syncNow();
            } else if (request == EXPORT) {
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    out.write((exportHabitKit ? s.export(exportId) : s.exportCompact(exportId)).getBytes(StandardCharsets.UTF_8));
                }
                Toast.makeText(this, s.t("Exported", "Đã export"), Toast.LENGTH_SHORT).show();
            } else if (request == IMPORT) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    byte[] buffer = new byte[8192];
                    for (int n; (n = in.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
                }
                String json = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
                confirm(s.t("Add the tracks in this file? A track that already exists is replaced.", "Thêm các track trong file? Track đã có sẽ bị thay thế."), () -> {
                    try {
                        s.importJson(json);
                        selected = null;
                        changed();
                        Toast.makeText(this, s.t("Imported", "Đã import"), Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(this, s.t("Not a valid export file", "File không hợp lệ"), Toast.LENGTH_LONG).show();
                    }
                });
            }
        } catch (Exception e) {
            Toast.makeText(this, s.t("File error: ", "Lỗi file: ") + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
