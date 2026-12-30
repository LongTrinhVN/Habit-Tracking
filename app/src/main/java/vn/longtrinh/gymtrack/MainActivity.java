package vn.longtrinh.gymtrack;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.os.Build;
import android.os.SystemClock;
import android.widget.Chronometer;
import android.widget.ImageView;
import android.os.Handler;
import android.os.Looper;
import android.provider.CalendarContract;
import android.provider.Settings;
import android.widget.Button;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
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
import android.text.TextUtils;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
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
    private static final int REQ_PERMS = 10, REQ_BG = 11, REQ_NOTIF = 12, REQ_FINE = 13;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable redraw = this::changed;
    // Redraws when Google Calendar changes the phone's calendar, so events added elsewhere show up while the app is open.
    private final ContentObserver calendarWatcher = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean self) {
            ui.removeCallbacks(redraw);
            ui.postDelayed(redraw, 800);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        migrateFixedCity();
        if (state != null) {
            selected = state.getString("selected");
            exportId = state.getString("exportId");
            exportHabitKit = state.getBoolean("exportHabitKit");
            month = YearMonth.parse(state.getString("month"));
            chartYear = state.getInt("year");
        }
    }

    /** Before 2.0 one fixed city could replace the phone location; now it becomes an extra city and tab 1 follows the phone again. */
    private void migrateFixedCity() {
        android.content.SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
        if (!"fixed".equals(p.getString("loc_mode", "auto"))) return;
        try {
            if (p.contains("fix_lat")) {
                Weather.Place place = new Weather.Place();
                place.name = p.getString("fix_name", "");
                place.lat = Double.parseDouble(p.getString("fix_lat", "0"));
                place.lon = Double.parseDouble(p.getString("fix_lon", "0"));
                Weather.addCity(p, place);
            }
        } catch (Exception ignored) {
            // A bad saved city is dropped; the phone location still works.
        }
        p.edit().putString("loc_mode", "auto").apply();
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
        Stopwatch.listener = this::render;
        Weather.watchMove(this);
        askPermissionsOnce();
        watchCalendar();
        render();
        Context app = getApplicationContext();
        Weather.EXEC.execute(() -> {
            Weather.onOpen(app);
            runOnUiThread(() -> {
                GymWidget.updateAll(app);
                render();
            });
        });
        refreshCityIfOld();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Stopwatch.listener = null;
        // Leaving the app redraws the widgets too, so the home screen shows the stopwatch started or stopped here.
        GymWidget.refresh(this);
        ui.removeCallbacks(redraw);
        getContentResolver().unregisterContentObserver(calendarWatcher);
    }

    private void watchCalendar() {
        getContentResolver().unregisterContentObserver(calendarWatcher);
        if (Cal.canRead(this)) getContentResolver().registerContentObserver(CalendarContract.Events.CONTENT_URI, true, calendarWatcher);
    }

    /** Calendar and approximate location are asked once, the first time this version opens; the menu can ask again. */
    private void askPermissionsOnce() {
        android.content.SharedPreferences p = getSharedPreferences("settings", MODE_PRIVATE);
        if (p.getBoolean("perm_asked", false)) return;
        p.edit().putBoolean("perm_asked", true).apply();
        List<String> need = new ArrayList<>();
        for (String perm : new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR, Manifest.permission.ACCESS_COARSE_LOCATION}) {
            if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) need.add(perm);
        }
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        s = new Store(this);
        if (code == REQ_NOTIF) Stopwatch.sync(this);
        if (code == REQ_FINE) {
            if (!Weather.hasFine(this)) {
                s.prefs.edit().putBoolean("exact_loc", false).apply();
                Toast.makeText(this, s.t("Exact location was not allowed, so it stays off.", "Chưa được cho phép vị trí chính xác nên vẫn tắt."), Toast.LENGTH_LONG).show();
            }
            Weather.watchMove(this);
        }
        watchCalendar();
        // Location is allowed only while using the app: explain once how to allow it all the time.
        if (code == REQ_PERMS && Weather.hasLocation(this) && !Weather.hasBackground(this) && !s.prefs.getBoolean("bg_explained", false)) {
            explainBackground();
        }
        changed();
    }

    private void explainBackground() {
        s.prefs.edit().putBoolean("bg_explained", true).apply();
        new AlertDialog.Builder(this)
                .setMessage(s.t("So the widget shows the weather where you are after you travel, allow location \"All the time\" on the next screen. Approximate location is enough.",
                        "Để widget hiện đúng thời tiết nơi bạn đến sau khi di chuyển, hãy cho phép vị trí \"Luôn luôn\" ở màn hình tiếp theo. Vị trí xấp xỉ là đủ."))
                .setPositiveButton(s.t("Open settings", "Mở cài đặt"), (d, w) -> openLocationSettings())
                .setNegativeButton(s.t("Not now", "Để sau"), null)
                .show();
    }

    private void openLocationSettings() {
        if (Build.VERSION.SDK_INT == 29) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, REQ_BG);
        } else {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }

    /** Reloads the weather in the background and redraws; quiet unless asked to report. */
    private void loadWeather(boolean report) {
        Context app = getApplicationContext();
        Weather.EXEC.execute(() -> {
            boolean ok = Weather.refresh(app, true);
            runOnUiThread(() -> {
                GymWidget.updateAll(app);
                render();
                if (report) {
                    Store st = new Store(app);
                    Toast.makeText(app, ok ? st.t("Updated", "Đã cập nhật") : Weather.error(st), Toast.LENGTH_LONG).show();
                }
            });
            // The other cities follow, so the phone's place shows without waiting for them.
            Weather.refreshCities(app);
            runOnUiThread(() -> {
                if (!sliding) render();
            });
        });
    }

    /** The load button: asks Android to sync the calendar, reloads the weather, saves the Drive backup if one is chosen and redraws app and widgets. */
    private void loadAll() {
        Toast.makeText(this, s.t("Updating…", "Đang cập nhật…"), Toast.LENGTH_SHORT).show();
        Context app = getApplicationContext();
        Weather.EXEC.execute(() -> Cal.requestSync(app));
        loadWeather(true);
        if (s.prefs.contains("backup_uri")) DriveSync.QUEUE.execute(() -> {
            if (!DriveSync.write(app)) runOnUiThread(() -> Toast.makeText(app,
                    s.t("Drive backup failed", "Sao lưu Drive chưa được"), Toast.LENGTH_LONG).show());
        });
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
        LinearLayout.LayoutParams loadGap = new LinearLayout.LayoutParams(-2, -2);
        loadGap.rightMargin = dp(8);
        header.addView(pill("↻", CARD, TEXT, this::loadAll), loadGap);
        header.addView(pill("⋮", CARD, TEXT, this::menu));
        box.addView(header);
        homeTab = s.prefs.getInt("home_tab", 0);
        weatherView = weatherCard();
        box.addView(weatherView, top(12));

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
                        s.t("Drive backup", "Sao lưu Drive"),
                        s.t("Synced calendars", "Lịch đồng bộ"),
                        s.t("Calendar and weather", "Lịch và thời tiết"),
                        s.t("Widget diagnostics", "Chẩn đoán widget")},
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
                this::backupDialog,
                this::calendarChoice,
                this::weatherSettings,
                this::widgetDiagnostics);
    }

    private void widgetDiagnostics() {
        String log = s.prefs.getString("wd_log", "");
        TextView view = text(log.isEmpty() ? s.t("Nothing yet. Press the stopwatch on the widget, then open this again.", "Chưa có gì. Bấm Stopwatch trên widget rồi mở lại mục này.") : log, 12, TEXT, false);
        view.setTextIsSelectable(true);
        view.setPadding(dp(24), dp(12), dp(24), 0);
        ScrollView sv = new ScrollView(this);
        sv.addView(view);
        new AlertDialog.Builder(this).setTitle(s.t("Widget diagnostics", "Chẩn đoán widget")).setView(sv)
                .setPositiveButton("OK", null)
                .setNeutralButton(s.t("Clear", "Xóa"), (d, w) -> s.prefs.edit().remove("wd_log").apply()).show();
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

    private Spinner stopwatchColor(String key, int fallback) {
        Spinner spinner = new Spinner(this);
        spinner.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, Stopwatch.names(s)) {
            @Override
            public View getView(int position, View convert, ViewGroup parent) {
                return dot(super.getView(position, convert, parent), Stopwatch.COLORS[position]);
            }

            @Override
            public View getDropDownView(int position, View convert, ViewGroup parent) {
                return dot(super.getDropDownView(position, convert, parent), Stopwatch.COLORS[position]);
            }
        });
        spinner.setSelection(s.prefs.getInt(key, fallback));
        return spinner;
    }

    private void section(LinearLayout box, String title) {
        box.addView(text(title, 13, MUTED, true), top(18));
    }

    private void field(LinearLayout box, String label, View view) {
        TextView name = new TextView(this);
        name.setText(label);
        box.addView(name, top(8));
        box.addView(view);
    }

    /** Colours in groups: the app, the widgets and the stopwatch. */
    private void appearance() {
        LinearLayout box = column();
        box.setPadding(dp(24), dp(4), dp(24), dp(8));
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
        Spinner swPlay = stopwatchColor(Stopwatch.PLAY, Stopwatch.PLAY_DEFAULT);
        Spinner swPause = stopwatchColor(Stopwatch.PAUSE, Stopwatch.PAUSE_DEFAULT);
        Spinner swStop = stopwatchColor(Stopwatch.STOP, Stopwatch.STOP_DEFAULT);
        section(box, s.t("App", "App"));
        field(box, s.t("Background", "Màu nền"), app);
        section(box, s.t("Widget", "Widget"));
        field(box, s.t("Background", "Màu nền"), widget);
        box.addView(label, top(12));
        box.addView(alpha);
        section(box, s.t("Stopwatch", "Đồng hồ bấm giờ"));
        field(box, s.t("Start and continue button", "Nút chạy và chạy tiếp"), swPlay);
        field(box, s.t("Pause button", "Nút tạm dừng"), swPause);
        field(box, s.t("Stop button", "Nút dừng"), swStop);
        ScrollView scrollBox = new ScrollView(this);
        scrollBox.addView(box);
        new AlertDialog.Builder(this)
                .setTitle(s.t("Appearance", "Giao diện"))
                .setView(scrollBox)
                .setPositiveButton("OK", (d, which) -> {
                    s.setAppearance(app.getSelectedItemPosition(), widget.getSelectedItemPosition(), alpha.getProgress());
                    s.prefs.edit().putInt(Stopwatch.PLAY, swPlay.getSelectedItemPosition())
                            .putInt(Stopwatch.PAUSE, swPause.getSelectedItemPosition())
                            .putInt(Stopwatch.STOP, swStop.getSelectedItemPosition()).apply();
                    Stopwatch.sync(this);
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
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        names.add(s.t("Add event", "Thêm sự kiện"));
        actions.add(() -> eventDialog(d, null));
        // With an end date set the only end-date choice is to remove it; to move it, remove it and set a new one.
        if (end != null) {
            names.add(s.t("Remove end date (", "Xoá ngày hết hạn (") + end.format(DATE) + ")");
            actions.add(() -> {
                s.setExpiry(id, null);
                changed();
            });
        } else {
            names.add(s.t("Set membership end date here", "Đặt ngày hết membership ở đây"));
            actions.add(() -> {
                s.setExpiry(id, d);
                changed();
            });
        }
        show(d.format(DATE), names.toArray(new String[0]), actions.toArray(new Runnable[0]));
    }

    /** Events of one day; from here the day can also be ticked, and events edited or deleted. */
    private void dayDialog(String id, LocalDate d, List<Cal.Event> events) {
        LinearLayout box = column();
        box.setPadding(dp(20), dp(8), dp(20), 0);
        AlertDialog[] dialog = new AlertDialog[1];
        for (Cal.Event e : events) {
            LinearLayout item = row();
            item.setPadding(0, dp(6), 0, dp(6));
            View bar = new View(this);
            bar.setBackground(round(e.color, 2));
            item.addView(bar, new LinearLayout.LayoutParams(dp(5), dp(38)));
            LinearLayout lines = column();
            lines.addView(text(Cal.time(s, e), 12, MUTED, true));
            lines.addView(text(e.title, 16, TEXT, false));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.leftMargin = dp(10);
            item.addView(lines, lp);
            item.setOnClickListener(v -> {
                dialog[0].dismiss();
                editEvent(e, d);
            });
            box.addView(item);
        }
        ScrollView scrollBox = new ScrollView(this);
        scrollBox.addView(box);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(d.format(DATE))
                .setView(scrollBox)
                .setPositiveButton(s.t("Add event", "Thêm sự kiện"), (x, w) -> eventDialog(d, null))
                .setNegativeButton(s.t("Delete…", "Xoá…"), (x, w) -> deleteDialog(events));
        if (!d.isAfter(LocalDate.now())) {
            boolean ticked = s.days(id).contains(d);
            b.setNeutralButton(ticked ? s.t("Untick day", "Bỏ tick") : s.t("Tick day", "Tick ngày"), (x, w) -> {
                if (s.toggle(id, d)) Haptics.tick(this, false);
                changed();
            });
        }
        dialog[0] = b.show();
    }

    private void editEvent(Cal.Event e, LocalDate d) {
        if (e.multiDay() || Cal.detail(this, e.id).recurring) {
            Toast.makeText(this, s.t("Repeating or multi-day events are edited in Google Calendar.",
                    "Sự kiện lặp lại hoặc nhiều ngày thì sửa trong Google Calendar."), Toast.LENGTH_LONG).show();
            return;
        }
        eventDialog(d, e);
    }

    private static final int[] TIMED_ALERTS = {-1, 10, 30, 60, 1440};
    // For all-day events the alert counts back from midnight: 360 is 6 PM the day before, 900 is 9 AM the day before.
    private static final int[] ALLDAY_ALERTS = {-1, 360, 900};

    private String alertLabel(int minutes, boolean allDay) {
        if (minutes < 0) return s.t("No reminder", "Không nhắc");
        if (allDay) {
            if (minutes == 360) return s.t("Day before, 6:00 PM", "Hôm trước, 18:00");
            if (minutes == 900) return s.t("Day before, 9:00 AM", "Hôm trước, 9:00");
        } else {
            if (minutes == 1440) return s.t("1 day before", "Trước 1 ngày");
            if (minutes == 60) return s.t("1 hour before", "Trước 1 giờ");
            if (minutes < 60) return s.t(minutes + " minutes before", "Trước " + minutes + " phút");
        }
        return s.t(minutes + " minutes before (current)", "Trước " + minutes + " phút (hiện tại)");
    }

    /** Fills the reminder choices for timed or all-day events and selects the given value. */
    private void fillAlerts(Spinner spinner, List<Integer> values, boolean allDay, int select) {
        values.clear();
        for (int m : allDay ? ALLDAY_ALERTS : TIMED_ALERTS) values.add(m);
        // Keep an existing reminder that is not one of the standard choices, so editing does not drop it.
        if (!values.contains(select)) values.add(select);
        List<String> labels = new ArrayList<>();
        for (int m : values) labels.add(alertLabel(m, allDay));
        spinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        spinner.setSelection(values.indexOf(select));
    }

    private void eventDialog(LocalDate day, Cal.Event edit) {
        if (!Cal.canWrite(this)) {
            Toast.makeText(this, s.t("Allow calendar access, then try again.", "Hãy cho phép quyền lịch rồi thử lại."), Toast.LENGTH_LONG).show();
            requestPermissions(new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR}, REQ_PERMS);
            return;
        }
        List<Cal.Calendar> calendars = Cal.calendars(this);
        if (calendars.isEmpty()) {
            Toast.makeText(this, s.t("No synced calendar to add events to. Tick one in the menu under Synced calendars, or add a Google account.",
                    "Chưa có lịch đồng bộ để thêm sự kiện. Hãy tick một lịch trong menu mục Lịch đồng bộ, hoặc thêm tài khoản Google."), Toast.LENGTH_LONG).show();
            return;
        }
        Cal.Detail old = edit == null ? new Cal.Detail() : Cal.detail(this, edit.id);

        LinearLayout box = column();
        box.setPadding(dp(24), dp(12), dp(24), dp(4));
        EditText title = new EditText(this);
        title.setHint(s.t("Title", "Tiêu đề"));
        title.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        EditText notes = new EditText(this);
        notes.setHint(s.t("Notes", "Ghi chú"));
        notes.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        notes.setMinLines(2);
        Switch allDay = new Switch(this);
        allDay.setText(s.t("All day", "Cả ngày"));
        LocalTime[] start = {LocalTime.of(9, 0)}, end = {LocalTime.of(10, 0)};
        if (edit != null) {
            title.setText(edit.title);
            notes.setText(old.notes);
            allDay.setChecked(edit.allDay);
            if (!edit.allDay) {
                java.time.ZoneId zone = java.time.ZoneId.systemDefault();
                start[0] = java.time.Instant.ofEpochMilli(edit.begin).atZone(zone).toLocalTime().withSecond(0).withNano(0);
                end[0] = java.time.Instant.ofEpochMilli(edit.end).atZone(zone).toLocalTime().withSecond(0).withNano(0);
            }
        }
        Button startButton = new Button(this), endButton = new Button(this);
        Runnable labels = () -> {
            startButton.setText(s.t("Start ", "Bắt đầu ") + Cal.fmt(start[0]));
            endButton.setText(s.t("End ", "Kết thúc ") + Cal.fmt(end[0]));
        };
        labels.run();
        startButton.setOnClickListener(v -> new TimePickerDialog(this, (view, hour, minute) -> {
            start[0] = LocalTime.of(hour, minute);
            labels.run();
        }, start[0].getHour(), start[0].getMinute(), true).show());
        endButton.setOnClickListener(v -> new TimePickerDialog(this, (view, hour, minute) -> {
            end[0] = LocalTime.of(hour, minute);
            labels.run();
        }, end[0].getHour(), end[0].getMinute(), true).show());
        LinearLayout times = row();
        times.addView(startButton, weight());
        times.addView(endButton, weight());
        times.setVisibility(allDay.isChecked() ? View.GONE : View.VISIBLE);

        Spinner alert = new Spinner(this);
        List<Integer> alertValues = new ArrayList<>();
        int timedDefault = s.prefs.getInt("ev_reminder", 30);
        int firstChoice = edit == null ? (allDay.isChecked() ? 360 : timedDefault) : old.reminder;
        fillAlerts(alert, alertValues, allDay.isChecked(), firstChoice);
        allDay.setOnCheckedChangeListener((view, on) -> {
            times.setVisibility(on ? View.GONE : View.VISIBLE);
            int current = alertValues.get(alert.getSelectedItemPosition());
            fillAlerts(alert, alertValues, on, current < 0 ? -1 : on ? 360 : timedDefault);
        });

        Spinner calendar = new Spinner(this);
        if (edit == null) {
            List<String> names = new ArrayList<>();
            int pick = 0;
            long remembered = s.prefs.getLong("ev_cal", -1);
            for (int i = 0; i < calendars.size(); i++) {
                names.add(calendars.get(i).label());
                if (calendars.get(i).id == remembered) pick = i;
            }
            calendar.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
            calendar.setSelection(pick);
        }
        box.addView(title);
        // Repeat tabs are only for new events; an existing one is edited as a single date.
        RepeatPicker picker = null;
        if (edit == null) {
            picker = new RepeatPicker(this, s, day, repeating -> {
                if (repeating) allDay.setChecked(true);
            });
            box.addView(picker.view, top(8));
        }
        RepeatPicker repeat = picker;
        box.addView(notes, top(8));
        box.addView(allDay, top(8));
        box.addView(times, top(4));
        box.addView(alert, top(8));
        if (edit == null) box.addView(calendar, top(8));
        ScrollView scrollBox = new ScrollView(this);
        scrollBox.addView(box);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(edit == null ? s.t("New event", "Sự kiện mới") : s.t("Edit event", "Sửa sự kiện") + " · " + day.format(DATE))
                .setView(scrollBox)
                .setPositiveButton(s.t("Save", "Lưu"), null)
                .setNegativeButton(s.t("Cancel", "Huỷ"), null)
                .create();
        dialog.show();
        themeDialog(dialog);
        int accent = RepeatPicker.accent(BG);
        title.setBackgroundTintList(android.content.res.ColorStateList.valueOf(accent));
        notes.setBackgroundTintList(android.content.res.ColorStateList.valueOf(accent));
        // Set here so that a mistake keeps the dialog open.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = title.getText().toString().trim();
            if (name.isEmpty()) {
                title.setError(s.t("Enter a title", "Nhập tiêu đề"));
                return;
            }
            boolean whole = allDay.isChecked();
            if (!whole && !end[0].isAfter(start[0])) {
                Toast.makeText(this, s.t("The end must be after the start.", "Giờ kết thúc phải sau giờ bắt đầu."), Toast.LENGTH_LONG).show();
                return;
            }
            int minutes = alertValues.get(alert.getSelectedItemPosition());
            if (repeat != null && repeat.state.mode != Repeat.Mode.ONCE) {
                Repeat.Plan plan = repeat.state.plan();
                if (plan.rules.isEmpty() && plan.singles.isEmpty()) {
                    Toast.makeText(this, s.t("No date falls in this range.", "Không có ngày nào trong khoảng này."), Toast.LENGTH_LONG).show();
                    return;
                }
                if (plan.singles.size() > Repeat.MAX_SINGLES) {
                    Toast.makeText(this, s.t("Too many events. Pick fewer days or a shorter range.",
                            "Quá nhiều sự kiện. Hãy chọn ít ngày hơn hoặc khoảng ngắn hơn."), Toast.LENGTH_LONG).show();
                    return;
                }
                Cal.Calendar target = calendars.get(calendar.getSelectedItemPosition());
                android.content.SharedPreferences.Editor keep = s.prefs.edit().putLong("ev_cal", target.id);
                if (!whole) keep.putInt("ev_reminder", minutes);
                keep.apply();
                dialog.dismiss();
                Context app = getApplicationContext();
                String memo = notes.getText().toString();
                Weather.EXEC.execute(() -> {
                    String error = null;
                    try {
                        Cal.insertRepeat(app, target, name, memo, plan, whole, start[0], end[0], minutes);
                    } catch (Exception ex) {
                        error = String.valueOf(ex.getMessage());
                    }
                    Cal.requestSync(app);
                    String failed = error;
                    runOnUiThread(() -> {
                        if (failed != null) {
                            Toast.makeText(app, s.t("Couldn't save the event: ", "Không lưu được sự kiện: ") + failed, Toast.LENGTH_LONG).show();
                        }
                        changed();
                    });
                });
                return;
            }
            LocalDate when = repeat == null ? day : repeat.state.from;
            try {
                if (edit == null) {
                    Cal.Calendar target = calendars.get(calendar.getSelectedItemPosition());
                    if (Cal.insert(this, target, name, notes.getText().toString(), when, whole, start[0], end[0], minutes) < 0) {
                        throw new IllegalStateException("not saved");
                    }
                    android.content.SharedPreferences.Editor remember = s.prefs.edit().putLong("ev_cal", target.id);
                    if (!whole) remember.putInt("ev_reminder", minutes);
                    remember.apply();
                } else {
                    Cal.update(this, edit, name, notes.getText().toString(), whole, start[0], end[0], minutes);
                }
            } catch (Exception ex) {
                Toast.makeText(this, s.t("Couldn't save the event: ", "Không lưu được sự kiện: ") + ex.getMessage(), Toast.LENGTH_LONG).show();
                return;
            }
            dialog.dismiss();
            Context app = getApplicationContext();
            Weather.EXEC.execute(() -> Cal.requestSync(app));
            changed();
        });
    }

    /** Gives a dialog the app's background colour and the matching accent, as picked under Appearance. */
    private void themeDialog(AlertDialog dialog) {
        android.graphics.drawable.GradientDrawable card = new android.graphics.drawable.GradientDrawable();
        card.setColor(CARD);
        card.setCornerRadius(dp(18));
        dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(card, dp(16)));
        int accent = RepeatPicker.accent(BG);
        for (int which : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE}) {
            dialog.getButton(which).setTextColor(accent);
        }
    }

    /** One event is confirmed directly; several give a list with "All" on top to tick what to delete. */
    private void deleteDialog(List<Cal.Event> events) {
        if (events.size() == 1) {
            deleteConfirm(events);
            return;
        }
        int n = events.size();
        String[] names = new String[n + 1];
        names[0] = s.t("All", "Tất cả");
        for (int i = 0; i < n; i++) names[i + 1] = Cal.time(s, events.get(i)) + "  " + events.get(i).title;
        boolean[] checked = new boolean[n + 1];
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(s.t("Delete which events?", "Xoá sự kiện nào?"))
                .setMultiChoiceItems(names, checked, (dlg, which, on) -> {
                    ListView list = ((AlertDialog) dlg).getListView();
                    if (which == 0) {
                        for (int i = 1; i <= n; i++) {
                            checked[i] = on;
                            list.setItemChecked(i, on);
                        }
                    } else {
                        boolean all = true;
                        for (int i = 1; i <= n; i++) all &= checked[i];
                        checked[0] = all;
                        list.setItemChecked(0, all);
                    }
                })
                .setPositiveButton(s.t("Delete", "Xoá"), null)
                .setNegativeButton(s.t("Cancel", "Huỷ"), null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            List<Cal.Event> picked = new ArrayList<>();
            for (int i = 0; i < n; i++) if (checked[i + 1]) picked.add(events.get(i));
            if (picked.isEmpty()) {
                Toast.makeText(this, s.t("Tick at least one event.", "Hãy tick ít nhất một sự kiện."), Toast.LENGTH_SHORT).show();
                return;
            }
            dialog.dismiss();
            deleteConfirm(picked);
        });
    }

    private void deleteConfirm(List<Cal.Event> picked) {
        boolean repeating = false;
        List<Cal.Detail> details = new ArrayList<>();
        for (Cal.Event e : picked) {
            Cal.Detail d = Cal.detail(this, e.id);
            details.add(d);
            repeating |= d.recurring || !d.series.isEmpty();
        }
        String message = picked.size() == 1
                ? s.t("Delete \"" + picked.get(0).title + "\"?", "Xoá \"" + picked.get(0).title + "\"?")
                : s.t("Delete " + picked.size() + " events?", "Xoá " + picked.size() + " sự kiện?");
        if (!repeating) {
            confirm(message, () -> deleteEvents(picked, details, false));
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(message)
                .setMessage(s.t("Some of these repeat.", "Có sự kiện lặp lại."))
                .setPositiveButton(s.t("This date only", "Chỉ ngày này"), (x, w) -> deleteEvents(picked, details, false))
                .setNegativeButton(s.t("Whole series", "Cả chuỗi"), (x, w) -> deleteEvents(picked, details, true))
                .setNeutralButton(s.t("Cancel", "Huỷ"), null)
                .show();
    }

    private void deleteEvents(List<Cal.Event> picked, List<Cal.Detail> details, boolean wholeSeries) {
        try {
            for (int i = 0; i < picked.size(); i++) {
                Cal.Event e = picked.get(i);
                Cal.Detail d = details.get(i);
                if (wholeSeries && !d.series.isEmpty()) Cal.deleteSeries(this, d.series);
                else if (!wholeSeries && d.recurring) Cal.cancelOccurrence(this, e);
                else Cal.delete(this, e.id);
            }
        } catch (Exception ex) {
            Toast.makeText(this, s.t("Couldn't delete: ", "Không xoá được: ") + ex.getMessage(), Toast.LENGTH_LONG).show();
        }
        Context app = getApplicationContext();
        Weather.EXEC.execute(() -> Cal.requestSync(app));
        changed();
    }

    /** Which place the home weather card shows: 0 is the phone's location, 1 and up are the added cities. */
    private int homeTab = 0;
    private View weatherView;
    private boolean sliding;
    private static final long CITY_FRESH_MS = 10 * 60_000L;

    private void openWeather() {
        new WeatherScreen(this, s, BG, CARD, SOFT, this::setExact, this::render).at(homeTab).show();
    }

    /** Slides the weather card out, swaps in the next place and slides it in from the other side. */
    private void homeSlide(int step) {
        View old = weatherView;
        if (sliding || old == null || !(old.getParent() instanceof ViewGroup)) return;
        int n = 1 + Weather.cities(s.prefs).length();
        if (n < 2) {
            old.animate().translationX(0).setDuration(160).start();
            return;
        }
        sliding = true;
        float width = old.getWidth();
        old.animate().translationX(-step * width).alpha(0).setDuration(110).withEndAction(() -> {
            homeTab = (homeTab + step + n) % n;
            s.prefs.edit().putInt("home_tab", homeTab).apply();
            ViewGroup parent = (ViewGroup) old.getParent();
            int index = parent.indexOfChild(old);
            ViewGroup.LayoutParams lp = old.getLayoutParams();
            View fresh = weatherCard();
            parent.removeViewAt(index);
            parent.addView(fresh, index, lp);
            weatherView = fresh;
            fresh.setTranslationX(step * width);
            fresh.setAlpha(0);
            fresh.animate().translationX(0).alpha(1).setDuration(190)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator())
                    .withEndAction(() -> sliding = false).start();
            refreshCityIfOld();
        }).start();
    }

    /** The city on the card reloads at once when its data is older than 10 minutes, so swiping to it shows fresh weather. */
    private void refreshCityIfOld() {
        if (homeTab <= 0) return;
        Weather.Data d = homeData();
        if (d.ok && System.currentTimeMillis() - d.time < CITY_FRESH_MS) return;
        Context app = getApplicationContext();
        int tab = homeTab;
        Weather.EXEC.execute(() -> {
            Weather.refreshHomeCity(app);
            runOnUiThread(() -> {
                if (homeTab == tab && !sliding) render();
            });
        });
    }

    /** Exact (GPS) or automatic location for the first weather tab. */
    private void setExact(boolean on) {
        s.prefs.edit().putBoolean("exact_loc", on).apply();
        if (on && !Weather.hasFine(this)) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_FINE);
        }
        Weather.watchMove(this);
        loadWeather(false);
    }

    /** Swipe left/right on the top part of the weather card to change place; a tap or long-press still works there. */
    private void swipePlaces(View v, View.OnClickListener open, View.OnLongClickListener settings) {
        android.view.GestureDetector taps = new android.view.GestureDetector(this, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(android.view.MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapUp(android.view.MotionEvent e) {
                open.onClick(v);
                return true;
            }

            @Override
            public void onLongPress(android.view.MotionEvent e) {
                settings.onLongClick(v);
            }
        });
        float[] start = {0, 0};
        boolean[] drag = {false};
        int slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        android.view.VelocityTracker[] speed = {null};
        v.setOnTouchListener((view, e) -> {
            if (!drag[0]) taps.onTouchEvent(e);
            View card = weatherView;
            if (card == null || sliding) return true;
            if (speed[0] == null) speed[0] = android.view.VelocityTracker.obtain();
            speed[0].addMovement(e);
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    start[0] = e.getRawX();
                    start[1] = e.getRawY();
                    drag[0] = false;
                    break;
                case android.view.MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - start[0];
                    if (!drag[0] && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(e.getRawY() - start[1])) {
                        drag[0] = true;
                        // Stop the tap and long-press from firing once the finger is dragging.
                        android.view.MotionEvent cancel = android.view.MotionEvent.obtain(e);
                        cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
                        taps.onTouchEvent(cancel);
                        cancel.recycle();
                        view.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    if (drag[0]) card.setTranslationX(dx);
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    if (drag[0]) {
                        drag[0] = false;
                        float dxEnd = e.getRawX() - start[0];
                        speed[0].computeCurrentVelocity(1000);
                        float vx = speed[0].getXVelocity() / getResources().getDisplayMetrics().density;
                        boolean flick = Math.abs(vx) > 400 && vx * dxEnd > 0;
                        if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP && (flick || Math.abs(dxEnd) > card.getWidth() / 4f)) {
                            homeSlide(dxEnd < 0 ? 1 : -1);
                        } else {
                            card.animate().translationX(0).setDuration(160).start();
                        }
                    }
                    speed[0].recycle();
                    speed[0] = null;
                    break;
                default:
                    break;
            }
            return true;
        });
    }

    private Weather.Data homeData() {
        if (homeTab == 0) return Weather.cached(s.prefs);
        try {
            return Weather.fromCity(Weather.cities(s.prefs).getJSONObject(homeTab - 1));
        } catch (Exception e) {
            return new Weather.Data();
        }
    }

    private View weatherCard() {
        int places = 1 + Weather.cities(s.prefs).length();
        if (homeTab >= places) homeTab = 0;
        final Weather.Data w = homeData();
        boolean old = w.ok && Weather.stale(w);
        long now = System.currentTimeMillis() / 1000;
        boolean night = Weather.night(now, w.sunrise, w.sunset, w.tz);
        int white = old ? MUTED : 0xFFFFFFFF, soft = 0xCCFFFFFF;
        LinearLayout card = column();
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (!w.ok) card.setBackground(round(CARD, 16));
        View.OnClickListener open = v -> {
            if (w.ok || homeTab > 0) openWeather();
            else loadAll();
        };
        View.OnLongClickListener settings = v -> {
            weatherSettings();
            return true;
        };
        int curAqi = -1, curRh = Weather.MISSING, curFeels = Weather.MISSING;
        if (w.ok) {
            try {
                JSONObject d = null;
                if (homeTab == 0) {
                    String raw = s.prefs.getString("w_detail", "");
                    if (!raw.isEmpty()) d = new JSONObject(raw);
                } else {
                    d = Weather.cities(s.prefs).getJSONObject(homeTab - 1).optJSONObject("d");
                }
                if (d != null) {
                    curFeels = d.optInt("feels", Weather.MISSING);
                    JSONArray aqiArr = d.optJSONArray("aqi");
                    if (aqiArr != null) {
                        long bestT = -1;
                        for (int i = 0; i < aqiArr.length(); i++) {
                            JSONArray e = aqiArr.optJSONArray(i);
                            if (e != null && e.optLong(0) <= now && e.optLong(0) > bestT) {
                                bestT = e.optLong(0);
                                curAqi = e.optInt(1, -1);
                            }
                        }
                    }
                    JSONArray hrs = d.optJSONArray("hours");
                    if (hrs != null) {
                        for (int i = 0; i < hrs.length(); i++) {
                            JSONArray h = hrs.optJSONArray(i);
                            if (h != null && h.optLong(0) + 3600 > now) {
                                curRh = h.optInt(4, Weather.MISSING);
                                break;
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        LinearLayout r = row();
        r.addView(text(w.ok ? Weather.emoji(w.kind, night, w.icon) : "☁️", 30, TEXT, false));
        LinearLayout mid = column();
        if (w.ok) {
            LinearLayout tempLine = row();
            tempLine.addView(text(w.temp + "°", 32, white, true));
            if (curFeels != Weather.MISSING) {
                TextView feelChip = text(s.t("Feels ", "Cảm giác ") + curFeels + "°", 11, white, true);
                GradientDrawable fg = round(0x2EFFFFFF, 12);
                fg.setStroke(dp(1), 0x40FFFFFF);
                feelChip.setBackground(fg);
                feelChip.setPadding(dp(8), dp(2), dp(8), dp(2));
                feelChip.setSingleLine(true);
                LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-2, -2);
                fp.leftMargin = dp(8);
                tempLine.addView(feelChip, fp);
            }
            mid.addView(tempLine);
            TextView where = text((homeTab == 0 ? "📍 " : "🏙️ ") + Weather.placeLabel(s, w), 12, soft, false);
            where.setSingleLine(true);
            where.setEllipsize(TextUtils.TruncateAt.END);
            mid.addView(where);
        } else {
            String hint = homeTab > 0 ? s.t("Tap to load this city's weather", "Chạm để tải thời tiết thành phố này") : Weather.error(s);
            mid.addView(text(hint.isEmpty() ? s.t("Tap to load the weather", "Chạm để tải thời tiết") : hint, 13, MUTED, false));
        }
        LinearLayout.LayoutParams place = weight();
        place.leftMargin = dp(12);
        r.addView(mid, place);
        if (w.ok && w.sunrise > 0 && w.sunset > 0) {
            LinearLayout.LayoutParams arcLp = new LinearLayout.LayoutParams(dp(96), dp(58));
            arcLp.leftMargin = dp(6);
            r.addView(new SunPathView(this, now, w.sunrise, w.sunset, "↑ " + Weather.clock(w.sunrise, w.tz), "↓ " + Weather.clock(w.sunset, w.tz), ""), arcLp);
        }
        card.addView(r);
        if (w.ok) {
            LinearLayout chips = row();
            if (curAqi >= 0) {
                int[] ac = WeatherScreen.aqiColors(curAqi);
                TextView aqiChip = text("AQI " + curAqi, 12, ac[1], true);
                aqiChip.setBackground(round(ac[0], 12));
                aqiChip.setPadding(dp(9), dp(2), dp(9), dp(2));
                LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-2, -2);
                gp.rightMargin = dp(6);
                chips.addView(aqiChip, gp);
            }
            if (curRh != Weather.MISSING) {
                TextView rhChip = text(s.t("RH ", "Ẩm ") + curRh + "%", 12, white, true);
                GradientDrawable rg = round(0x2EFFFFFF, 12);
                rg.setStroke(dp(1), 0x40FFFFFF);
                rhChip.setBackground(rg);
                rhChip.setPadding(dp(9), dp(2), dp(9), dp(2));
                LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-2, -2);
                gp.rightMargin = dp(6);
                chips.addView(rhChip, gp);
            }
            String popLabel = "💧 " + Weather.popText(s, w).replaceFirst("^(Rain|Mưa) ", "");
            TextView rainChip = text(popLabel, 12, white, true);
            GradientDrawable pg = round(0x2EFFFFFF, 12);
            pg.setStroke(dp(1), 0x40FFFFFF);
            rainChip.setBackground(pg);
            rainChip.setPadding(dp(9), dp(2), dp(9), dp(2));
            chips.addView(rainChip);
            card.addView(chips, top(6));
        }
        if (places > 1) {
            LinearLayout dots = row();
            dots.setGravity(Gravity.CENTER);
            for (int i = 0; i < places; i++) {
                TextView dot = text("●", 7, i == homeTab ? 0xFFFFFFFF : 0x66FFFFFF, false);
                dot.setPadding(dp(3), 0, dp(3), 0);
                dots.addView(dot);
            }
            card.addView(dots, top(2));
            swipePlaces(r, open, settings);
        }
        if (w.ok) card.addView(hourly(w, open, settings), top(8));
        TextView credit = text("Weather data provided by Visual Crossing Weather", 10, w.ok ? 0xB3FFFFFF : MUTED, false);
        credit.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.visualcrossing.com/"))));
        card.addView(credit, top(6));
        View shown = w.ok ? WeatherBackground.wrap(this, card, w.kind, night, WeatherBackground.isGolden(now, w.sunrise, w.sunset, night), 16) : card;
        shown.setOnClickListener(open);
        shown.setOnLongClickListener(settings);
        return shown;
    }

    /** This hour and the next 24, swiped sideways: the hour of day on top, then the temperature, then the rain chance. A tap on it still opens the weather. */
    private View hourly(Weather.Data w, View.OnClickListener open, View.OnLongClickListener settings) {
        LinearLayout line = row();
        for (int i = 0; i < Weather.KEEP_HOURS - 1; i++) {
            Weather.Hour h = Weather.at(w, i);
            LinearLayout cell = column();
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.addView(text(h == null ? "–" : Weather.hourOfDay(w, h) + "h", 12, 0xCCFFFFFF, false));
            cell.addView(text(h != null && h.hasTemp ? h.temp + "°" : "–", 15, 0xFFFFFFFF, true));
            boolean known = h != null && h.pop >= 0;
            cell.addView(text(known ? h.pop + "%" : "–", 14, 0xFFFFFFFF, known && h.pop >= 50));
            line.addView(cell, new LinearLayout.LayoutParams(dp(46), LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        line.setBackground(round(0x24FFFFFF, 14));
        line.setPadding(dp(4), dp(6), dp(4), dp(6));
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(line);
        scroll.setOnClickListener(open);
        scroll.setOnLongClickListener(settings);
        return scroll;
    }

    private Button button(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    /** Which calendars of which Gmail accounts the app shows and adds events to. Unticking never deletes anything. */
    private void calendarChoice() {
        if (!Cal.canRead(this)) {
            Toast.makeText(this, s.t("Allow calendar access first.", "Hãy cho phép quyền lịch trước."), Toast.LENGTH_LONG).show();
            requestPermissions(new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR}, REQ_PERMS);
            return;
        }
        List<Cal.Calendar> list = Cal.all(this);
        if (list.isEmpty()) {
            Toast.makeText(this, s.t("No calendars found. Add a Google account and turn on calendar sync.",
                    "Không thấy lịch nào. Hãy thêm tài khoản Google và bật đồng bộ lịch."), Toast.LENGTH_LONG).show();
            return;
        }
        java.util.Set<Long> chosen = Cal.chosen(this);
        LinearLayout box = column();
        box.setPadding(dp(20), dp(12), dp(20), dp(4));
        box.addView(text(s.t("Tick the calendars to show in the app and the widget, and to add events to. Events you add here go to Google Calendar, and events added there to a ticked calendar show up here. Ticking a hidden or non-syncing calendar switches it on in Android. Unticking only hides a calendar here; nothing is deleted. Google accounts and the phone's local calendars are listed (local ones stay on this phone and do not sync to Google); a calendar added later starts unticked.",
                "Tick các lịch muốn hiện trong app và widget, và để thêm sự kiện vào. Sự kiện thêm ở đây sẽ sang Google Calendar, và sự kiện thêm bên đó vào lịch đã tick sẽ hiện ở đây. Tick một lịch đang ẩn hoặc tắt đồng bộ sẽ bật nó trong Android. Bỏ tick chỉ ẩn lịch trong app, không xoá gì. Liệt kê tài khoản Google và lịch cục bộ của máy (lịch cục bộ chỉ nằm trên máy này, không đồng bộ lên Google); lịch mới thêm sau này mặc định chưa tick."), 12, MUTED, false));
        LinearLayout accountButtons = row();
        accountButtons.addView(button(s.t("Account sync settings", "Cài đặt đồng bộ tài khoản"), () ->
                startActivity(new Intent(Settings.ACTION_SYNC_SETTINGS))), weight());
        accountButtons.addView(button(s.t("Add Google account", "Thêm tài khoản Google"), () ->
                startActivity(new Intent(Settings.ACTION_ADD_ACCOUNT).putExtra(Settings.EXTRA_ACCOUNT_TYPES, new String[]{"com.google"}))), weight());
        box.addView(accountButtons, top(6));
        List<android.widget.CheckBox> boxes = new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        String account = null;
        android.widget.CheckBox head = null;
        List<android.widget.CheckBox> kids = null;
        for (Cal.Calendar k : list) {
            String owner = k.account == null ? "" : k.account;
            if (head == null || !owner.equals(account)) {
                account = owner;
                final List<android.widget.CheckBox> group = new ArrayList<>();
                final android.widget.CheckBox header = new android.widget.CheckBox(this);
                header.setText(android.provider.CalendarContract.ACCOUNT_TYPE_LOCAL.equals(k.type)
                        ? s.t("On this device (local, not synced to Google)", "Trên máy này (cục bộ, không đồng bộ Google)")
                        : owner.isEmpty() ? s.t("Phone", "Điện thoại") : owner);
                header.setTypeface(Typeface.DEFAULT_BOLD);
                header.setOnClickListener(v -> {
                    for (android.widget.CheckBox kid : group) kid.setChecked(header.isChecked());
                });
                box.addView(header, top(10));
                head = header;
                kids = group;
            }
            final android.widget.CheckBox header = head;
            final List<android.widget.CheckBox> group = kids;
            android.widget.CheckBox row = new android.widget.CheckBox(this);
            boolean local = android.provider.CalendarContract.ACCOUNT_TYPE_LOCAL.equals(k.type);
            String note = local ? ""
                    : !k.visible ? s.t(" (hidden in Google Calendar)", " (đang ẩn trong Google Calendar)")
                    : !k.syncOn ? s.t(" (sync off)", " (đồng bộ đang tắt)") : "";
            android.text.SpannableString label = new android.text.SpannableString("● " + k.name + note);
            label.setSpan(new android.text.style.ForegroundColorSpan(k.color), 0, 1, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            row.setText(label);
            row.setChecked(chosen == null ? k.visible : chosen.contains(k.id));
            row.setOnCheckedChangeListener((v, on) -> {
                boolean all = true;
                for (android.widget.CheckBox kid : group) all &= kid.isChecked();
                header.setChecked(all);
            });
            group.add(row);
            boxes.add(row);
            ids.add(k.id);
            LinearLayout.LayoutParams indent = new LinearLayout.LayoutParams(-1, -2);
            indent.leftMargin = dp(28);
            box.addView(row, indent);
            boolean all = true;
            for (android.widget.CheckBox kid : group) all &= kid.isChecked();
            header.setChecked(all);
        }
        ScrollView scrollBox = new ScrollView(this);
        scrollBox.addView(box);
        new AlertDialog.Builder(this)
                .setTitle(s.t("Synced calendars", "Lịch đồng bộ"))
                .setView(scrollBox)
                .setPositiveButton("OK", (d, w) -> {
                    java.util.Set<Long> picked = new java.util.HashSet<>();
                    int refused = 0;
                    for (int i = 0; i < boxes.size(); i++) {
                        if (!boxes.get(i).isChecked()) continue;
                        picked.add(ids.get(i));
                        Cal.Calendar k = list.get(i);
                        // A ticked calendar that is hidden or not syncing is switched on, or it would stay empty.
                        if ((!k.visible || !k.syncOn) && !Cal.enable(this, k.id)) refused++;
                    }
                    Cal.saveChosen(this, picked);
                    Context app = getApplicationContext();
                    Weather.EXEC.execute(() -> Cal.requestSync(app));
                    if (refused > 0) {
                        Toast.makeText(this, s.t("Android refused to switch " + refused + " calendar(s) on. Turn them on in the Google Calendar app (Settings).",
                                "Android không cho bật " + refused + " lịch. Hãy bật trong app Google Calendar (Cài đặt)."), Toast.LENGTH_LONG).show();
                    }
                    changed();
                })
                .setNegativeButton(s.t("Cancel", "Huỷ"), null)
                .show();
    }

    /** Calendar and location access, where the weather comes from, and how often it refreshes in the background. */
    private void weatherSettings() {
        LinearLayout box = column();
        box.setPadding(dp(24), dp(12), dp(24), dp(4));

        box.addView(text(s.t("Calendar: ", "Lịch: ") + (Cal.canWrite(this) ? s.t("allowed", "đã cho phép") : s.t("not allowed", "chưa cho phép")), 14, TEXT, false));
        if (!Cal.canWrite(this)) {
            box.addView(button(s.t("Allow calendar", "Cho phép lịch"), () ->
                    requestPermissions(new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR}, REQ_PERMS)));
        }

        String locationState = !Weather.hasLocation(this) ? s.t("not allowed", "chưa cho phép")
                : Weather.hasBackground(this) ? s.t("allowed all the time", "cho phép luôn luôn")
                : s.t("only while the app is open (the widget may show an old place after a trip)",
                        "chỉ khi mở app (widget có thể hiện nơi cũ sau chuyến đi)");
        box.addView(text(s.t("Location: ", "Vị trí: ") + locationState, 14, TEXT, false), top(14));
        if (!Weather.hasLocation(this)) {
            box.addView(button(s.t("Allow location", "Cho phép vị trí"), () ->
                    requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_PERMS)));
        } else if (!Weather.hasBackground(this)) {
            box.addView(button(s.t("Allow all the time", "Cho phép luôn luôn"), this::openLocationSettings));
        }

        box.addView(text(s.t("Where the weather is taken (phone location or exact GPS) and extra cities are set inside the weather screen: tap the weather card, then the gear.",
                "Vị trí lấy thời tiết (vị trí điện thoại hoặc GPS chính xác) và thành phố thêm được chọn trong màn thời tiết: chạm thẻ thời tiết rồi bấm biểu tượng bánh răng."), 12, MUTED, false), top(10));

        box.addView(text(s.t("Weather source: Visual Crossing", "Nguồn thời tiết: Visual Crossing"), 14, TEXT, false), top(14));
        EditText keyField = new EditText(this);
        keyField.setSingleLine(true);
        keyField.setHint(s.t("Paste your free API key", "Dán khóa API miễn phí"));
        keyField.setText(s.prefs.getString("vc_key", ""));
        box.addView(keyField);
        LinearLayout keyLinks = row();
        keyLinks.addView(button(s.t("Sign up", "Đăng ký"), () ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.visualcrossing.com/sign-up/")))), weight());
        keyLinks.addView(button(s.t("Log in / see my key", "Đăng nhập / xem khóa"), () ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.visualcrossing.com/account/")))), weight());
        box.addView(keyLinks);
        box.addView(text(s.t("Free, no card needed. Log in, open Account, copy the key and paste it above.",
                "Miễn phí, không cần thẻ. Đăng nhập, mở Account, copy khóa rồi dán vào ô trên."), 12, MUTED, false));

        box.addView(text(s.t("Refresh in the background", "Tự cập nhật nền"), 14, TEXT, false), top(14));
        Spinner every = new Spinner(this);
        String[] labels = {s.t("Every 15 minutes (most battery)", "Mỗi 15 phút (tốn pin nhất)"), s.t("Every 30 minutes", "Mỗi 30 phút"),
                s.t("Every hour", "Mỗi giờ"), s.t("Every 2 hours", "Mỗi 2 giờ")};
        every.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        int now = RefreshJob.minutes(this);
        for (int i = 0; i < RefreshJob.CHOICES.length; i++) if (RefreshJob.CHOICES[i] == now) every.setSelection(i);
        box.addView(every);
        box.addView(text(s.t("Android may shift the exact time to save battery. Press the ↻ button at the top to refresh at once.",
                "Android có thể lệch giờ để tiết kiệm pin. Bấm nút ↻ ở đầu app để làm mới ngay."), 12, MUTED, false), top(6));

        ScrollView scrollBox = new ScrollView(this);
        scrollBox.addView(box);
        new AlertDialog.Builder(this)
                .setTitle(s.t("Calendar and weather", "Lịch và thời tiết"))
                .setView(scrollBox)
                .setPositiveButton("OK", (d, w) -> {
                    String newKey = keyField.getText().toString().trim();
                    boolean reload = !newKey.equals(s.prefs.getString("vc_key", ""));
                    s.prefs.edit().putString("vc_key", newKey)
                            .putInt("refresh_min", RefreshJob.CHOICES[every.getSelectedItemPosition()]).apply();
                    GymWidget.refresh(this);
                    RefreshJob.schedule(this);
                    if (reload) loadWeather(false);
                })
                .setNegativeButton(s.t("Cancel", "Huỷ"), null)
                .show();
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
            cycleLabel = s.t("Years", "Năm tập");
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

        TextView tickToday = pill(done ? s.t("✓ Done today", "✓ Đã tập hôm nay") : s.t("Tick today", "Tick hôm nay"),
                done ? DONE_BG : color, done ? TEXT : DARK, () -> {
                    if (s.toggle(id, LocalDate.now())) Haptics.tick(this, false);
                    changed();
                });
        tickToday.setSingleLine(true);
        tickToday.setPadding(dp(8), 0, dp(8), 0);
        LinearLayout tickRow = row();
        tickRow.addView(tickToday, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout.LayoutParams swGap = new LinearLayout.LayoutParams(-2, -2);
        swGap.leftMargin = dp(8);
        tickRow.addView(stopwatchControls(), swGap);
        box.addView(tickRow, top(12));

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
        List<Cal.Event> monthEvents = Cal.range(this, month.atDay(1), month.atEndOfMonth());
        HashMap<LocalDate, List<Cal.Event>> byDay = new HashMap<>();
        for (LocalDate cur = month.atDay(1); !cur.isAfter(month.atEndOfMonth()); cur = cur.plusDays(1)) {
            List<Cal.Event> list = Cal.forDay(monthEvents, cur);
            if (!list.isEmpty()) byDay.put(cur, list);
        }
        int day = 2 - month.atDay(1).getDayOfWeek().getValue();
        // Always six rows, so the card keeps its height while swiping.
        for (int r = 0; r < 6; r++) {
            LinearLayout line = row();
            for (int i = 0; i < 7; i++, day++) {
                FrameLayout cell = new FrameLayout(this);
                if (day >= 1 && day <= month.lengthOfMonth()) {
                    LocalDate d = month.atDay(day);
                    final List<Cal.Event> evs = byDay.get(d);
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
                        lp.bottomMargin = evs == null ? dp(3) : dp(6);
                        box.addView(l, lp);
                    }
                    if (last) {
                        t.setPadding(0, dp(5), 0, lunar ? dp(3) : 0);
                        TextView end = text(s.t("END", "HẾT"), 7, on ? DARK : ORANGE, true);
                        box.addView(end, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
                    }
                    if (evs != null) {
                        // Up to three thin bars at the bottom of the square, in the events' own colours.
                        LinearLayout bars = new LinearLayout(this);
                        for (int k = 0; k < Math.min(3, evs.size()); k++) {
                            View bar = new View(this);
                            bar.setBackground(round(evs.get(k).color, 2));
                            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(3), 1);
                            if (k > 0) bp.leftMargin = dp(1);
                            bars.addView(bar, bp);
                        }
                        FrameLayout.LayoutParams barPlace = new FrameLayout.LayoutParams(dp(22), dp(3), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                        barPlace.bottomMargin = dp(1);
                        box.addView(bars, barPlace);
                    }
                    // A day with events opens its list (which can also tick the day); other days tick as before.
                    if (evs != null || !d.isAfter(today)) box.setOnClickListener(v -> {
                        if (evs != null) {
                            dayDialog(id, d, evs);
                        } else {
                            if (s.toggle(id, d)) Haptics.tick(this, false);
                            changed();
                        }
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

    /** Same row as the tick button: one start button, or the running time with pause/continue and stop. */
    private View stopwatchControls() {
        SharedPreferences p = s.prefs;
        String state = Stopwatch.state(p);
        boolean running = state.equals("run");
        int play = Stopwatch.color(p, Stopwatch.PLAY, Stopwatch.PLAY_DEFAULT);
        LinearLayout r = row();
        if (state.equals("idle")) {
            r.addView(pill("⏱ " + s.t("Stopwatch", "Bấm giờ"), play, 0xFFFFFFFF, () -> stopwatchCommand("toggle")));
            return r;
        }
        Chronometer time = new Chronometer(this);
        time.setTextSize(20);
        time.setTypeface(Typeface.DEFAULT_BOLD);
        time.setTextColor(running ? TEXT : MUTED);
        time.setBase(SystemClock.elapsedRealtime() - Stopwatch.elapsed(p));
        if (running) time.start();
        else time.stop();
        r.addView(time);
        r.addView(stopwatchButton(running ? "pause" : "play", running ? Stopwatch.color(p, Stopwatch.PAUSE, Stopwatch.PAUSE_DEFAULT) : play,
                running ? s.t("Pause", "Tạm dừng") : s.t("Resume", "Chạy tiếp"), () -> stopwatchCommand("toggle")), swMargin());
        r.addView(stopwatchButton("stop", Stopwatch.color(p, Stopwatch.STOP, Stopwatch.STOP_DEFAULT),
                s.t("Stop", "Dừng"), () -> stopwatchCommand("stop")), swMargin());
        return r;
    }

    private LinearLayout.LayoutParams swMargin() {
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(dp(40), dp(40));
        m.leftMargin = dp(8);
        return m;
    }

    private ImageView stopwatchButton(String kind, int color, String description, Runnable action) {
        ImageView b = new ImageView(this);
        b.setImageBitmap(Stopwatch.button(color, kind, 40, getResources().getDisplayMetrics().density));
        b.setContentDescription(description);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    /** Asks once for the notification permission (Android 13+) so the lock screen clock can show. */
    private void stopwatchCommand(String cmd) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !s.prefs.getBoolean("notif_asked", false)) {
            s.prefs.edit().putBoolean("notif_asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }
        Stopwatch.command(this, cmd);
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
