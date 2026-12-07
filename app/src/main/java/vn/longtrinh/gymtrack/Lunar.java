package vn.longtrinh.gymtrack;

import java.time.LocalDate;

/** Vietnamese lunar calendar (UTC+7), after Ho Ngoc Duc's astronomical algorithm. */
final class Lunar {
    private static final double TZ = 7.0;

    /** {day, month, year, leap (0 or 1)} of the lunar date that falls on the given solar date. */
    static int[] of(LocalDate date) {
        int dd = date.getDayOfMonth(), mm = date.getMonthValue(), yy = date.getYear();
        int dayNumber = jd(dd, mm, yy);
        int k = (int) ((dayNumber - 2415021.076998695) / 29.530588853);
        int monthStart = newMoonDay(k + 1);
        if (monthStart > dayNumber) monthStart = newMoonDay(k);
        int a11 = month11(yy), b11 = a11, year;
        if (a11 >= monthStart) {
            year = yy;
            a11 = month11(yy - 1);
        } else {
            year = yy + 1;
            b11 = month11(yy + 1);
        }
        int day = dayNumber - monthStart + 1;
        int diff = (monthStart - a11) / 29;
        int leap = 0, month = diff + 11;
        if (b11 - a11 > 365) {
            int leapDiff = leapOffset(a11);
            if (diff >= leapDiff) {
                month = diff + 10;
                if (diff == leapDiff) leap = 1;
            }
        }
        if (month > 12) month -= 12;
        if (month >= 11 && diff < 4) year -= 1;
        return new int[]{day, month, year, leap};
    }

    /** Text for a calendar cell: the day, or day/month on the first day of a lunar month. */
    static String label(LocalDate date) {
        int[] l = of(date);
        return l[0] == 1 ? l[0] + "/" + l[1] : String.valueOf(l[0]);
    }

    private static int jd(int dd, int mm, int yy) {
        int a = (14 - mm) / 12, y = yy + 4800 - a, m = mm + 12 * a - 3;
        int jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045;
        if (jd < 2299161) jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - 32083;
        return jd;
    }

    private static int newMoonDay(int k) {
        double t = k / 1236.85, t2 = t * t, t3 = t2 * t, dr = Math.PI / 180;
        double jd1 = 2415020.75933 + 29.53058868 * k + 0.0001178 * t2 - 0.000000155 * t3;
        jd1 += 0.00033 * Math.sin((166.56 + 132.87 * t - 0.009173 * t2) * dr);
        double m = 359.2242 + 29.10535608 * k - 0.0000333 * t2 - 0.00000347 * t3;
        double mpr = 306.0253 + 385.81691806 * k + 0.0107306 * t2 + 0.00001236 * t3;
        double f = 21.2964 + 390.67050646 * k - 0.0016528 * t2 - 0.00000239 * t3;
        double c1 = (0.1734 - 0.000393 * t) * Math.sin(m * dr) + 0.0021 * Math.sin(2 * dr * m);
        c1 -= 0.4068 * Math.sin(mpr * dr) - 0.0161 * Math.sin(dr * 2 * mpr);
        c1 -= 0.0004 * Math.sin(dr * 3 * mpr);
        c1 += 0.0104 * Math.sin(dr * 2 * f) - 0.0051 * Math.sin(dr * (m + mpr));
        c1 -= 0.0074 * Math.sin(dr * (m - mpr)) - 0.0004 * Math.sin(dr * (2 * f + m));
        c1 -= 0.0004 * Math.sin(dr * (2 * f - m)) + 0.0006 * Math.sin(dr * (2 * f + mpr));
        c1 += 0.0010 * Math.sin(dr * (2 * f - mpr)) + 0.0005 * Math.sin(dr * (2 * mpr + m));
        double deltat = t < -11
                ? 0.001 + 0.000839 * t + 0.0002261 * t2 - 0.00000845 * t3 - 0.000000081 * t * t3
                : -0.000278 + 0.000265 * t + 0.000262 * t2;
        return (int) (jd1 + c1 - deltat + 0.5 + TZ / 24);
    }

    private static int sunLongitude(int jdn) {
        double t = (jdn - 2451545.5 - TZ / 24) / 36525, t2 = t * t, dr = Math.PI / 180;
        double m = 357.52910 + 35999.05030 * t - 0.0001559 * t2 - 0.00000048 * t * t2;
        double l0 = 280.46645 + 36000.76983 * t + 0.0003032 * t2;
        double dl = (1.914600 - 0.004817 * t - 0.000014 * t2) * Math.sin(dr * m);
        dl += (0.019993 - 0.000101 * t) * Math.sin(dr * 2 * m) + 0.000290 * Math.sin(dr * 3 * m);
        double l = (l0 + dl) * dr;
        l -= Math.PI * 2 * (int) (l / (Math.PI * 2));
        return (int) (l / Math.PI * 6);
    }

    private static int month11(int yy) {
        int off = jd(31, 12, yy) - 2415021;
        int k = (int) (off / 29.530588853);
        int nm = newMoonDay(k);
        if (sunLongitude(nm) >= 9) nm = newMoonDay(k - 1);
        return nm;
    }

    private static int leapOffset(int a11) {
        int k = (int) ((a11 - 2415021.076998695) / 29.530588853 + 0.5);
        int last, i = 1, arc = sunLongitude(newMoonDay(k + i));
        do {
            last = arc;
            i++;
            arc = sunLongitude(newMoonDay(k + i));
        } while (arc != last && i < 14);
        return i - 1;
    }
}
