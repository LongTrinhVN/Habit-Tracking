package vn.longtrinh.gymtrack;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** What the user chose on the repeat tabs, and which calendar events that becomes. Plain Java, no Android. */
final class Repeat {
    enum Mode { ONCE, SOLAR, LUNAR }
    enum Kind { WEEK, MONTH, YEAR, DAYS }
    enum End { FOREVER, M1, M3, Y1, Y5, COUNT, UNTIL }

    /** How far ahead events are written one by one when there is no end date. */
    static final int HORIZON_MONTHLY = 10, HORIZON_YEARLY = 30;
    static final int MAX_SINGLES = 500;

    Mode mode = Mode.ONCE;
    Kind kind = Kind.YEAR;
    End end;
    LocalDate from, until;
    int count = 10;
    boolean clamp = true, leap = false;
    final Set<Integer> weekdays = new TreeSet<>(), monthDays = new TreeSet<>(), lunarMonthDays = new TreeSet<>();
    /** Month * 100 + day. */
    final Set<Integer> yearDays = new TreeSet<>(), lunarYearDays = new TreeSet<>();
    final Set<LocalDate> days = new TreeSet<>();

    static final class Rule {
        final String rrule;
        final LocalDate first;

        Rule(String rrule, LocalDate first) {
            this.rrule = rrule;
            this.first = first;
        }
    }

    /** Repeating events for Google to expand, plus single events for dates its rules cannot express. */
    static final class Plan {
        final List<Rule> rules = new ArrayList<>();
        final List<LocalDate> singles = new ArrayList<>();
        /** The last day of the rules, null when they never end. */
        LocalDate last;
    }

    Repeat(LocalDate anchor) {
        from = anchor;
        until = anchor.plusYears(1);
        int[] l = Lunar.of(anchor);
        weekdays.add(anchor.getDayOfWeek().getValue());
        monthDays.add(anchor.getDayOfMonth());
        lunarMonthDays.add(l[0]);
        yearDays.add(anchor.getMonthValue() * 100 + anchor.getDayOfMonth());
        lunarYearDays.add(l[1] * 100 + l[0]);
        days.add(anchor);
    }

    End end() {
        if (end != null) return end;
        return kind == Kind.WEEK ? End.M3 : kind == Kind.MONTH ? End.Y1 : End.FOREVER;
    }

    /** The end date to show, null when there is none. */
    LocalDate shownEnd() {
        switch (end()) {
            case FOREVER:
                return null;
            case COUNT:
                List<LocalDate> d = dates();
                return d.isEmpty() ? null : d.get(d.size() - 1);
            default:
                return lastDay();
        }
    }

    private LocalDate lastDay() {
        switch (end()) {
            case M1: return from.plusMonths(1).minusDays(1);
            case M3: return from.plusMonths(3).minusDays(1);
            case Y1: return from.plusYears(1).minusDays(1);
            case Y5: return from.plusYears(5).minusDays(1);
            case UNTIL: return until;
            default: return from.plusYears(kind == Kind.YEAR ? HORIZON_YEARLY : HORIZON_MONTHLY).minusDays(1);
        }
    }

    List<LocalDate> dates() {
        List<LocalDate> out = new ArrayList<>();
        if (mode == Mode.ONCE) {
            out.add(from);
        } else if (mode == Mode.SOLAR && kind == Kind.DAYS) {
            out.addAll(days);
        } else {
            LocalDate stop = lastDay();
            for (LocalDate d = from; !d.isAfter(stop); d = d.plusDays(1)) {
                if (!hit(d)) continue;
                out.add(d);
                if (end() == End.COUNT && out.size() >= count) break;
            }
        }
        return out;
    }

    private boolean hit(LocalDate d) {
        if (mode == Mode.SOLAR) {
            if (kind == Kind.WEEK) return weekdays.contains(d.getDayOfWeek().getValue());
            if (kind == Kind.MONTH) {
                for (int x : monthDays) if (solarDay(d, x)) return true;
                return false;
            }
            for (int x : yearDays) if (d.getMonthValue() == x / 100 && solarDay(d, x % 100)) return true;
            return false;
        }
        int[] l = Lunar.of(d);
        if (l[3] == 1 && !leap) return false;
        boolean shortEnd = clamp && l[0] == 29 && Lunar.of(d.plusDays(1))[0] == 1;
        if (kind == Kind.MONTH) return lunarMonthDays.contains(l[0]) || shortEnd && lunarMonthDays.contains(30);
        return lunarYearDays.contains(l[1] * 100 + l[0]) || shortEnd && lunarYearDays.contains(l[1] * 100 + 30);
    }

    private boolean solarDay(LocalDate d, int wanted) {
        return d.getDayOfMonth() == wanted || clamp && d.getDayOfMonth() == d.lengthOfMonth() && wanted > d.lengthOfMonth();
    }

    Plan plan() {
        Plan p = new Plan();
        List<LocalDate> all = dates();
        if (mode != Mode.SOLAR || kind == Kind.DAYS) {
            p.singles.addAll(all);
            return p;
        }
        if (all.isEmpty()) return p;
        p.last = end() == End.FOREVER ? null : end() == End.COUNT ? all.get(all.size() - 1) : lastDay();
        if (kind == Kind.WEEK) {
            String[] names = {"MO", "TU", "WE", "TH", "FR", "SA", "SU"};
            StringBuilder by = new StringBuilder();
            for (int w : weekdays) by.append(by.length() == 0 ? "" : ",").append(names[w - 1]);
            p.rules.add(new Rule("FREQ=WEEKLY;BYDAY=" + by, all.get(0)));
        } else if (kind == Kind.MONTH) {
            StringBuilder by = new StringBuilder();
            List<Integer> plain = new ArrayList<>(), clamped = new ArrayList<>();
            for (int x : monthDays) (clamp && x > 28 ? clamped : plain).add(x);
            for (int x : plain) by.append(by.length() == 0 ? "" : ",").append(x);
            LocalDate first = null;
            for (LocalDate d : all) {
                if (plain.contains(d.getDayOfMonth())) {
                    if (first == null) first = d;
                } else if (!clamped.isEmpty()) {
                    p.singles.add(d);
                }
            }
            if (first != null) p.rules.add(new Rule("FREQ=MONTHLY;BYMONTHDAY=" + by, first));
        } else {
            for (int x : yearDays) {
                int month = x / 100, day = x % 100;
                boolean odd = clamp && month == 2 && day == 29;
                for (LocalDate d : all) {
                    if (d.getMonthValue() != month || !solarDay(d, day)) continue;
                    if (odd) {
                        p.singles.add(d);
                    } else {
                        p.rules.add(new Rule("FREQ=YEARLY;BYMONTH=" + month + ";BYMONTHDAY=" + day, d));
                        break;
                    }
                }
            }
        }
        return p;
    }

    static String untilText(LocalDate day) {
        return day.format(DateTimeFormatter.BASIC_ISO_DATE);
    }
}
