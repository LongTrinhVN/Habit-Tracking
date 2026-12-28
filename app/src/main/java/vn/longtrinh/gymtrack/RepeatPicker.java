package vn.longtrinh.gymtrack;

import android.app.DatePickerDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.text.SpannableString;
import android.text.style.AlignmentSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** The three tabs of a new event: one time, repeating by the solar calendar, repeating by the lunar one. */
final class RepeatPicker {
    /** Accent and main-date colours, in the order of Store.BACKGROUNDS. */
    private static final int[] ACCENTS = {0xFF3B82F6, 0xFF0EA5E9, 0xFF3B82F6, 0xFF10B981, 0xFFA855F7, 0xFFF97316};
    private static final int[] MAINS = {0xFFF59E0B, 0xFFEAB308, 0xFFF59E0B, 0xFFEAB308, 0xFFF59E0B, 0xFFEAB308};
    private static final int INK = 0xFF10131F, FAINT = 0x73FFFFFF;
    private final int accent, main, cell, line;

    final LinearLayout view;
    final Repeat state;
    private final Context c;
    private final Store s;
    private final Consumer<Boolean> modeChanged;
    private YearMonth month;
    /** Each repeat tab keeps its own choice. */
    private final Repeat.Kind[] kinds = {Repeat.Kind.YEAR, Repeat.Kind.YEAR, Repeat.Kind.YEAR};
    private final Repeat.End[] ends = new Repeat.End[3];
    private boolean touched;

    RepeatPicker(Context c, Store s, LocalDate day, Consumer<Boolean> modeChanged) {
        this.c = c;
        this.s = s;
        this.modeChanged = modeChanged;
        int bg = s.background("app_bg"), theme = indexOf(bg);
        accent = ACCENTS[theme];
        main = MAINS[theme];
        cell = lighten(bg, 0.12f);
        line = lighten(bg, 0.22f);
        state = new Repeat(day);
        month = YearMonth.from(day);
        view = column();
        draw();
    }

    private static int indexOf(int background) {
        for (int i = 0; i < ACCENTS.length; i++) if (Store.BACKGROUNDS[i] == background) return i;
        return 0;
    }

    static int accent(int background) {
        return ACCENTS[indexOf(background)];
    }

    static int lighten(int color, float amount) {
        int r = (color >> 16) & 255, g = (color >> 8) & 255, b = color & 255;
        r += (int) ((255 - r) * amount);
        g += (int) ((255 - g) * amount);
        b += (int) ((255 - b) * amount);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private void draw() {
        view.removeAllViews();
        Repeat.Mode mode = state.mode;
        boolean ranged = mode == Repeat.Mode.LUNAR || mode == Repeat.Mode.SOLAR && state.kind != Repeat.Kind.DAYS;

        LinearLayout tabs = row();
        String[] names = {s.t("One time", "Một lần"), s.t("Solar", "Lặp dương"), s.t("Lunar", "Lặp âm")};
        for (Repeat.Mode m : Repeat.Mode.values()) {
            tabs.addView(chip(names[m.ordinal()], mode == m, () -> {
                kinds[state.mode.ordinal()] = state.kind;
                ends[state.mode.ordinal()] = state.end;
                state.mode = m;
                state.kind = kinds[m.ordinal()];
                state.end = ends[m.ordinal()];
                modeChanged.accept(m != Repeat.Mode.ONCE);
            }, 10), tall());
        }
        view.addView(tabs);

        LinearLayout range = row();
        range.addView(dateBox(mode == Repeat.Mode.ONCE ? s.t("Date", "Ngày") : s.t("From", "Từ"), state.from, this::setFrom), weight());
        if (ranged) {
            range.addView(dateBox(s.t("To", "Đến"), state.shownEnd(), d -> {
                if (d.isBefore(state.from)) return;
                state.until = d;
                state.end = Repeat.End.UNTIL;
            }), weight());
        }
        view.addView(range, spaced());

        if (mode != Repeat.Mode.ONCE) {
            kindRow();
            choices();
            if (ranged) endRow();
            options();
            preview();
        }
    }

    private void setFrom(LocalDate d) {
        state.from = d;
        month = YearMonth.from(d);
        if (state.until.isBefore(d)) state.until = d.plusYears(1);
        // Until the user picks days themselves, the picks follow the start date.
        if (!touched) {
            Repeat fresh = new Repeat(d);
            replace(state.weekdays, fresh.weekdays);
            replace(state.monthDays, fresh.monthDays);
            replace(state.lunarMonthDays, fresh.lunarMonthDays);
            replace(state.yearDays, fresh.yearDays);
            replace(state.lunarYearDays, fresh.lunarYearDays);
            replace(state.days, fresh.days);
        }
    }

    private static <T> void replace(Set<T> target, Set<T> with) {
        target.clear();
        target.addAll(with);
    }

    /** Adds or removes a pick; the last one stays. */
    private <T> void flip(Set<T> set, T value) {
        touched = true;
        if (!set.contains(value)) set.add(value);
        else if (set.size() > 1) set.remove(value);
    }

    private void kindRow() {
        LinearLayout row = row();
        boolean lunar = state.mode == Repeat.Mode.LUNAR;
        Repeat.Kind[] list = lunar ? new Repeat.Kind[]{Repeat.Kind.MONTH, Repeat.Kind.YEAR} : Repeat.Kind.values();
        for (Repeat.Kind k : list) {
            String name = k == Repeat.Kind.WEEK ? s.t("Weekly", "Theo thứ") : k == Repeat.Kind.MONTH ? s.t("Monthly", "Tháng")
                    : k == Repeat.Kind.YEAR ? s.t("Yearly", "Năm") : s.t("Dates", "Từng ngày");
            row.addView(chip(name, state.kind == k, () -> {
                state.kind = k;
                state.end = null;
            }, 8), tall());
        }
        view.addView(row, spaced());
    }

    private String[] weekdayNames() {
        return new String[]{s.t("Mo", "T2"), s.t("Tu", "T3"), s.t("We", "T4"), s.t("Th", "T5"), s.t("Fr", "T6"), s.t("Sa", "T7"), s.t("Su", "CN")};
    }

    private void choices() {
        boolean lunar = state.mode == Repeat.Mode.LUNAR;
        if (state.kind == Repeat.Kind.WEEK) {
            LinearLayout row = row();
            for (int i = 1; i <= 7; i++) {
                int w = i;
                row.addView(chip(weekdayNames()[i - 1], state.weekdays.contains(w), () -> flip(state.weekdays, w), 8), weight());
            }
            view.addView(row, spaced());
        } else if (state.kind == Repeat.Kind.MONTH) {
            Set<Integer> picks = lunar ? state.lunarMonthDays : state.monthDays;
            List<View> cells = new ArrayList<>();
            for (int i = 1; i <= (lunar ? 30 : 31); i++) {
                int d = i;
                cells.add(chip(String.valueOf(d), picks.contains(d), () -> flip(picks, d), 8));
            }
            grid(cells);
            if (lunar) {
                view.addView(chip(s.t("Only the 1st and 15th", "Chỉ mùng 1 và rằm"), picks.size() == 2 && picks.contains(1) && picks.contains(15), () -> {
                    touched = true;
                    picks.clear();
                    picks.add(1);
                    picks.add(15);
                }, 8), spaced());
            }
        } else {
            calendar(lunar);
        }
    }

    /** A month to tap dates on, with the lunar day under each. Yearly picks ignore the year. */
    private void calendar(boolean lunar) {
        LinearLayout head = row();
        head.addView(chip("‹", false, () -> month = month.minusMonths(1), 6));
        TextView name = label(month.getMonthValue() + "/" + month.getYear(), 15);
        name.setGravity(Gravity.CENTER);
        name.setTextColor(accent);
        head.addView(name, weight());
        head.addView(chip("›", false, () -> month = month.plusMonths(1), 6));
        view.addView(head, spaced());

        List<View> cells = new ArrayList<>();
        for (String w : weekdayNames()) {
            TextView t = label(w, 11);
            if (cells.size() == 6) t.setTextColor(0xFFFF8A8A);
            t.setGravity(Gravity.CENTER);
            cells.add(t);
        }
        for (int i = 1; i < month.atDay(1).getDayOfWeek().getValue(); i++) cells.add(new View(c));
        for (int i = 1; i <= month.lengthOfMonth(); i++) {
            LocalDate d = month.atDay(i);
            int[] l = Lunar.of(d);
            int solarKey = d.getMonthValue() * 100 + d.getDayOfMonth(), lunarKey = l[1] * 100 + l[0];
            boolean on = state.kind == Repeat.Kind.DAYS ? state.days.contains(d)
                    : lunar ? state.lunarYearDays.contains(lunarKey) : state.yearDays.contains(solarKey);
            TextView day = chip("", on, () -> {
                if (state.kind == Repeat.Kind.DAYS) flip(state.days, d);
                else if (lunar) flip(state.lunarYearDays, lunarKey);
                else flip(state.yearDays, solarKey);
            }, 3);
            day.setMaxLines(2);
            day.setText(dayText(i, Lunar.label(d), lunar, on));
            cells.add(day);
        }
        grid(cells);

        // What is picked, so choices in other months stay in sight.
        List<String> picked = new ArrayList<>();
        if (state.kind == Repeat.Kind.DAYS) {
            for (LocalDate d : state.days) picked.add(d.getDayOfMonth() + "/" + d.getMonthValue() + "/" + d.getYear());
        } else {
            for (int x : lunar ? state.lunarYearDays : state.yearDays) picked.add(x % 100 + "/" + x / 100 + (lunar ? s.t(" lunar", " âm") : ""));
        }
        view.addView(label(s.t("Picked: ", "Đã chọn: ") + String.join(", ", picked), 13), spaced());
    }

    /** The solar day large on top, the lunar one small at the lower right; the calendar in use is the bright one. */
    private CharSequence dayText(int solar, String lunarDay, boolean lunar, boolean on) {
        SpannableString text = new SpannableString(solar + "\n" + lunarDay + " ");
        int split = String.valueOf(solar).length() + 1;
        int top = on ? INK : lunar ? FAINT : main, bottom = on ? INK : lunar ? main : FAINT;
        text.setSpan(new RelativeSizeSpan(1.3f), 0, split, 0);
        text.setSpan(new ForegroundColorSpan(top), 0, split, 0);
        text.setSpan(new StyleSpan(lunar ? Typeface.NORMAL : Typeface.BOLD), 0, split, 0);
        text.setSpan(new RelativeSizeSpan(0.8f), split, text.length(), 0);
        text.setSpan(new ForegroundColorSpan(bottom), split, text.length(), 0);
        text.setSpan(new StyleSpan(lunar ? Typeface.BOLD : Typeface.NORMAL), split, text.length(), 0);
        text.setSpan(new AlignmentSpan.Standard(Layout.Alignment.ALIGN_OPPOSITE), split, text.length(), 0);
        return text;
    }

    private void endRow() {
        Repeat.End[] list = {Repeat.End.FOREVER, Repeat.End.M1, Repeat.End.M3, Repeat.End.Y1, Repeat.End.Y5, Repeat.End.COUNT};
        String[] names = {s.t("Forever", "Mãi"), s.t("1 mo", "1 tháng"), s.t("3 mo", "3 tháng"), s.t("1 yr", "1 năm"),
                s.t("5 yr", "5 năm"), s.t("Times", "Số lần")};
        for (int from = 0; from < list.length; from += 3) {
            LinearLayout row = row();
            for (int i = from; i < from + 3; i++) {
                Repeat.End e = list[i];
                row.addView(chip(names[i], state.end() == e, () -> state.end = e, 8), weight());
            }
            view.addView(row, from == 0 ? spaced() : new LinearLayout.LayoutParams(-1, -2));
        }
        if (state.end() == Repeat.End.COUNT) {
            LinearLayout row = row();
            row.addView(chip("−", false, () -> state.count = Math.max(1, state.count - 1), 8), weight());
            TextView n = label(state.count + s.t(" times", " lần"), 15);
            n.setGravity(Gravity.CENTER);
            row.addView(n, weight());
            row.addView(chip("+", false, () -> state.count = Math.min(200, state.count + 1), 8), weight());
            view.addView(row, spaced());
        }
    }

    private void options() {
        boolean lunar = state.mode == Repeat.Mode.LUNAR;
        boolean dated = state.kind == Repeat.Kind.MONTH || state.kind == Repeat.Kind.YEAR;
        if (!dated) return;
        view.addView(chip(s.t("Missing day: use month's last day", "Thiếu ngày thì lấy ngày cuối tháng"), state.clamp,
                () -> state.clamp = !state.clamp, 8), spaced());
        if (lunar) {
            view.addView(chip(s.t("Repeat in leap months too", "Lặp cả tháng nhuận"), state.leap, () -> state.leap = !state.leap, 8), spaced());
        }
    }

    private void preview() {
        List<LocalDate> dates = state.dates();
        String head = state.end() == Repeat.End.FOREVER && !(state.mode == Repeat.Mode.SOLAR && state.kind == Repeat.Kind.DAYS)
                ? s.t("Repeats forever, next dates:", "Lặp mãi, các ngày tới:")
                : s.t(dates.size() + " dates:", "Tổng " + dates.size() + " lần:");
        view.addView(label(head, 14), spaced());
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < Math.min(100, dates.size()); i++) {
            LocalDate d = dates.get(i);
            int[] l = Lunar.of(d);
            text.append(i == 0 ? "" : "\n").append(weekdayNames()[d.getDayOfWeek().getValue() - 1]).append(", ")
                    .append(d.getDayOfMonth()).append('/').append(d.getMonthValue()).append('/').append(d.getYear())
                    .append(s.t(" · lunar ", " · âm ")).append(l[0]).append('/').append(l[1]);
        }
        ScrollView list = new ScrollView(c);
        list.addView(label(text.toString(), 13));
        // The list scrolls by itself inside the scrolling dialog.
        list.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) v.getParent().requestDisallowInterceptTouchEvent(true);
            return false;
        });
        view.addView(list, new LinearLayout.LayoutParams(-1, dp(Math.min(5, Math.max(1, dates.size())) * 19)));
    }

    private View dateBox(String title, LocalDate value, Consumer<LocalDate> picked) {
        LinearLayout box = column();
        box.addView(label(title, 12));
        String shown = value == null ? s.t("No end", "Không giới hạn")
                : value.getDayOfMonth() + "/" + value.getMonthValue() + "/" + value.getYear();
        LocalDate start = value == null ? state.from : value;
        box.addView(chip(shown, false, () -> new DatePickerDialog(c, (picker, y, m, d) -> {
            picked.accept(LocalDate.of(y, m + 1, d));
            draw();
        }, start.getYear(), start.getMonthValue() - 1, start.getDayOfMonth()).show(), 9));
        if (value != null) {
            int[] l = Lunar.of(value);
            box.addView(label(s.t("Lunar ", "Âm ") + l[0] + "/" + l[1], 11));
        }
        return box;
    }

    private void grid(List<View> cells) {
        for (int from = 0; from < cells.size(); from += 7) {
            LinearLayout row = row();
            for (int i = from; i < from + 7; i++) {
                row.addView(i < cells.size() ? cells.get(i) : new View(c), weight());
            }
            view.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    /** A rounded button that redraws the tabs after its action. */
    private TextView chip(String text, boolean on, Runnable action, int padding) {
        TextView t = label(text, 13);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(3), dp(padding), dp(3), dp(padding));
        t.setMaxLines(1);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(8));
        if (on) {
            shape.setColor(accent);
            t.setTextColor(INK);
        } else {
            shape.setColor(cell);
            shape.setStroke(dp(1), line);
        }
        t.setBackground(shape);
        t.setSelected(on);
        t.setOnClickListener(v -> {
            action.run();
            draw();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(padding == 6 ? dp(44) : -1, -2);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        t.setLayoutParams(lp);
        return t;
    }

    private TextView label(String value, int size) {
        TextView t = new TextView(c);
        t.setText(value);
        t.setTextSize(size);
        return t;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(c);
        l.setBaselineAligned(false);
        return l;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        return lp;
    }

    /** Like weight(), and as tall as the tallest button in the row. */
    private LinearLayout.LayoutParams tall() {
        LinearLayout.LayoutParams lp = weight();
        lp.height = -1;
        return lp;
    }

    private LinearLayout.LayoutParams spaced() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        return lp;
    }

    private int dp(float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
