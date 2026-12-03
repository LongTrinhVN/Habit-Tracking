package vn.longtrinh.gymtrack;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

public class MainActivity extends Activity {
    private static final int IMPORT = 1, EXPORT = 2;
    private Store s;
    private String selected;
    private YearMonth month = YearMonth.now();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            selected = state.getString("selected");
            month = YearMonth.parse(state.getString("month"));
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("selected", selected);
        out.putString("month", month.toString());
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void changed() {
        GymWidget.updateAll(this);
        render();
    }

    private LinearLayout row(View... views) {
        LinearLayout r = new LinearLayout(this);
        for (View v : views) r.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
        return r;
    }

    private Button button(String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(0, 0, 0, 0);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private TextView text(String value, int size) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setPadding(0, 16, 0, 16);
        return t;
    }

    private void render() {
        s = new Store(this);
        List<JSONObject> habits = s.habits();
        JSONObject h = s.habit(selected);
        if (h == null && !habits.isEmpty()) h = habits.get(0);
        selected = h == null ? null : h.optString("id");

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(32, 32, 32, 32);

        boolean vi = "vi".equals(s.prefs.getString("lang", "en"));
        box.addView(row(
                button("Import", this::pickImport),
                button("Export", this::pickExport),
                button(vi ? "English" : "Tiếng Việt", () -> {
                    s.prefs.edit().putString("lang", vi ? "en" : "vi").apply();
                    changed();
                })));
        box.addView(button(s.t("+ New track", "+ Track mới"), () -> editDialog(null)));
        for (JSONObject item : habits) {
            String id = item.optString("id");
            Button b = button((id.equals(selected) ? "● " : "") + item.optString("name"), () -> {
                selected = id;
                render();
            });
            b.setTextColor(Store.color(item.optString("color")));
            box.addView(b);
        }
        if (h != null) detail(box, h);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
    }

    private void detail(LinearLayout box, JSONObject h) {
        String id = h.optString("id");
        int color = Store.color(h.optString("color"));
        TreeSet<LocalDate> days = s.days(id);
        LocalDate today = LocalDate.now();

        box.addView(text(h.optString("name"), 24));
        box.addView(button(days.contains(today) ? s.t("✓ Done today", "✓ Đã tập hôm nay") : s.t("Tick today", "Tick hôm nay"), () -> {
            s.toggle(id, LocalDate.now());
            changed();
        }));

        long count = days.stream().filter(d -> YearMonth.from(d).equals(month)).count();
        TextView title = text(month.getMonthValue() + "/" + month.getYear() + "  ·  " + count + s.t(" sessions", " buổi"), 16);
        title.setGravity(android.view.Gravity.CENTER);
        LinearLayout nav = new LinearLayout(this);
        nav.addView(button("‹", () -> { month = month.minusMonths(1); render(); }), new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(title, new LinearLayout.LayoutParams(0, -2, 4));
        nav.addView(button("›", () -> { month = month.plusMonths(1); render(); }), new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(nav);

        View[] header = new View[7];
        String[] names = s.t("Mon,Tue,Wed,Thu,Fri,Sat,Sun", "T2,T3,T4,T5,T6,T7,CN").split(",");
        for (int i = 0; i < 7; i++) {
            TextView t = text(names[i], 12);
            t.setGravity(android.view.Gravity.CENTER);
            header[i] = t;
        }
        box.addView(row(header));
        int day = 2 - month.atDay(1).getDayOfWeek().getValue();
        while (day <= month.lengthOfMonth()) {
            View[] cells = new View[7];
            for (int i = 0; i < 7; i++, day++) {
                if (day < 1 || day > month.lengthOfMonth()) {
                    cells[i] = new View(this);
                    continue;
                }
                LocalDate d = month.atDay(day);
                Button b = button(String.valueOf(day), () -> {
                    s.toggle(id, d);
                    changed();
                });
                if (days.contains(d)) {
                    b.setBackgroundTintList(ColorStateList.valueOf(color));
                    b.setTextColor(0xFF101216);
                }
                b.setEnabled(!d.isAfter(today));
                cells[i] = b;
            }
            box.addView(row(cells));
        }

        int goal = s.prefs.getInt("goal_" + id, 0);
        box.addView(button(s.t("Weekly goal: ", "Mục tiêu tuần: ") + (goal == 0 ? s.t("off", "tắt") : goal), () -> {
            String[] options = new String[8];
            options[0] = s.t("Off", "Tắt");
            for (int i = 1; i < 8; i++) options[i] = String.valueOf(i);
            new AlertDialog.Builder(this).setItems(options, (dialog, which) -> {
                s.prefs.edit().putInt("goal_" + id, which).apply();
                changed();
            }).show();
        }));
        box.addView(row(
                button(s.t("Edit", "Sửa"), () -> editDialog(h)),
                button(s.t("Delete", "Xoá"), () -> confirm(s.t("Delete this track and all its history?", "Xoá track này và toàn bộ lịch sử?"), () -> {
                    s.deleteHabit(id);
                    changed();
                }))));

        Map<Integer, Integer> years = new TreeMap<>((a, b) -> b - a);
        Map<YearMonth, Integer> months = new TreeMap<>((a, b) -> b.compareTo(a));
        for (LocalDate d : days) {
            years.merge(d.getYear(), 1, Integer::sum);
            months.merge(YearMonth.from(d), 1, Integer::sum);
        }
        StringBuilder stats = new StringBuilder(s.t("Total: ", "Tổng: ")).append(days.size()).append("\n\n").append(s.t("By year", "Theo năm"));
        years.forEach((y, n) -> stats.append("\n").append(y).append(": ").append(n));
        stats.append("\n\n").append(s.t("By month", "Theo tháng"));
        months.forEach((m, n) -> stats.append("\n").append(m.getMonthValue()).append("/").append(m.getYear()).append(": ").append(n));
        box.addView(text(stats.toString(), 16));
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
        color.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, Store.COLORS));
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

    private void pickImport() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), IMPORT);
    }

    private void pickExport() {
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, "gymtrack_export_" + LocalDate.now() + ".json"), EXPORT);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        s = new Store(this);
        try {
            if (request == EXPORT) {
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    out.write(s.export().getBytes(StandardCharsets.UTF_8));
                }
                Toast.makeText(this, s.t("Exported", "Đã export"), Toast.LENGTH_SHORT).show();
            } else if (request == IMPORT) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    byte[] buffer = new byte[8192];
                    for (int n; (n = in.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
                }
                String json = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
                confirm(s.t("Replace all current data with this file?", "Thay toàn bộ dữ liệu hiện tại bằng file này?"), () -> {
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
