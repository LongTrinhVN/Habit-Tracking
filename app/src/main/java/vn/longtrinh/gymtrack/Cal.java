package vn.longtrinh.gymtrack;

import android.Manifest;
import android.accounts.Account;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.CalendarContract;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;
import android.provider.CalendarContract.Instances;
import android.provider.CalendarContract.Reminders;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.JulianFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Google Calendar through the phone's own calendar storage. Android syncs that storage with the Google
 * account in both directions, so the app only reads and writes it and needs no Google sign-in of its own.
 */
final class Cal {
    static final class Calendar {
        long id;
        String name, account, type;
        int color;
        boolean primary, visible = true, syncOn = true;

        String label() {
            return account == null || account.isEmpty() || account.equals(name) ? name : name + " (" + account + ")";
        }
    }

    static final class Event {
        long id, calendarId, begin, end;
        String title;
        boolean allDay;
        int color;
        LocalDate first, last;

        boolean multiDay() {
            return !first.equals(last);
        }
    }

    /** Fields that the day list does not need and the editor does. */
    static final class Detail {
        String notes = "";
        boolean recurring;
        int reminder = -1;
        /** Shared by the events that one repeat choice created, empty otherwise. */
        String series = "";
    }

    /** A line at the end of the notes that ties the events of one repeat choice together. */
    private static final String SERIES = "#gt-series:";

    static boolean canRead(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean canWrite(Context c) {
        return canRead(c) && c.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    /** Events touching the days from..to (inclusive), all-day ones first within a day. */
    static List<Event> range(Context c, LocalDate from, LocalDate to) {
        List<Event> out = new ArrayList<>();
        if (!canRead(c)) return out;
        Set<Long> allowed = new HashSet<>();
        for (Calendar k : load(c, Calendars.CAL_ACCESS_READ, true)) allowed.add(k.id);
        Set<Long> chosen = chosen(c);
        if (chosen != null) allowed.retainAll(chosen);
        if (allowed.isEmpty()) return out;
        String only = Instances.CALENDAR_ID + " IN (" + join(allowed) + ")";
        Uri.Builder b = Instances.CONTENT_BY_DAY_URI.buildUpon();
        ContentUris.appendId(b, from.getLong(JulianFields.JULIAN_DAY));
        ContentUris.appendId(b, to.getLong(JulianFields.JULIAN_DAY));
        String[] full = {Instances.EVENT_ID, Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY,
                Instances.START_DAY, Instances.END_DAY, Instances.EVENT_COLOR, Instances.CALENDAR_COLOR, Instances.CALENDAR_ID};
        String[] basic = {Instances.EVENT_ID, Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY,
                Instances.START_DAY, Instances.END_DAY};
        if (!read(c, b.build(), full, only, out)) {
            out.clear();
            read(c, b.build(), basic, only, out);
        }
        out.sort(Comparator.comparing((Event e) -> !e.allDay).thenComparingLong(e -> e.begin));
        return out;
    }

    private static boolean read(Context c, Uri uri, String[] projection, String selection, List<Event> out) {
        boolean extra = projection.length > 7;
        try (Cursor q = c.getContentResolver().query(uri, projection, selection, null, Instances.BEGIN + " ASC")) {
            if (q == null) return true;
            while (q.moveToNext()) {
                Event e = new Event();
                e.id = q.getLong(0);
                e.title = q.getString(1) == null || q.getString(1).isEmpty() ? "(no title)" : q.getString(1);
                e.begin = q.getLong(2);
                e.end = q.getLong(3);
                e.allDay = q.getInt(4) == 1;
                // Days come from the times themselves: all-day events are whole days in UTC, and an end exactly
                // at midnight does not count as a day of the event.
                ZoneId zone = e.allDay ? ZoneOffset.UTC : ZoneId.systemDefault();
                e.first = java.time.Instant.ofEpochMilli(e.begin).atZone(zone).toLocalDate();
                e.last = java.time.Instant.ofEpochMilli(e.end > e.begin ? e.end - 1 : e.begin).atZone(zone).toLocalDate();
                int own = extra ? q.getInt(7) : 0;
                e.color = visible(0xFF000000 | (own != 0 ? own : extra ? q.getInt(8) : 0xFF3B82F6));
                e.calendarId = extra ? q.getLong(9) : 0;
                out.add(e);
            }
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    /** Very dark colours (the phone's local calendars are often black) vanish on the dark app, so those are lightened. */
    static int visible(int color) {
        int r = (color >> 16) & 255, g = (color >> 8) & 255, b = color & 255;
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f < 0.2f ? GymWidget.lift(color) : color;
    }

    static List<Event> forDay(List<Event> events, LocalDate day) {
        List<Event> out = new ArrayList<>();
        for (Event e : events) if (!day.isBefore(e.first) && !day.isAfter(e.last)) out.add(e);
        return out;
    }

    static String time(Store s, Event e) {
        if (e.allDay) return s.t("All day", "Cả ngày");
        ZoneId zone = ZoneId.systemDefault();
        return fmt(java.time.Instant.ofEpochMilli(e.begin).atZone(zone).toLocalTime()) + "–"
                + fmt(java.time.Instant.ofEpochMilli(e.end).atZone(zone).toLocalTime());
    }

    static String fmt(LocalTime t) {
        return t.getHour() + ":" + (t.getMinute() < 10 ? "0" : "") + t.getMinute();
    }

    static Detail detail(Context c, long eventId) {
        Detail d = new Detail();
        try (Cursor q = c.getContentResolver().query(ContentUris.withAppendedId(Events.CONTENT_URI, eventId),
                new String[]{Events.DESCRIPTION, Events.RRULE, Events.RDATE}, null, null, null)) {
            if (q != null && q.moveToFirst()) {
                d.notes = q.getString(0) == null ? "" : q.getString(0);
                d.recurring = (q.getString(1) != null && !q.getString(1).isEmpty()) || (q.getString(2) != null && !q.getString(2).isEmpty());
                int mark = d.notes.lastIndexOf(SERIES);
                if (mark >= 0) {
                    d.series = d.notes.substring(mark + SERIES.length()).trim();
                    d.notes = d.notes.substring(0, mark).trim();
                }
            }
        } catch (Exception ignored) {
            // Leave the defaults.
        }
        try (Cursor q = c.getContentResolver().query(Reminders.CONTENT_URI, new String[]{Reminders.MINUTES},
                Reminders.EVENT_ID + "=?", new String[]{String.valueOf(eventId)}, null)) {
            if (q != null && q.moveToFirst() && q.getInt(0) >= 0) d.reminder = q.getInt(0);
        } catch (Exception ignored) {
            // Leave the defaults.
        }
        return d;
    }

    /** Calendars that can take new events (ticked ones only), the account's main one first. */
    static List<Calendar> calendars(Context c) {
        List<Calendar> out = new ArrayList<>();
        Set<Long> chosen = chosen(c);
        for (Calendar k : load(c, Calendars.CAL_ACCESS_CONTRIBUTOR, false)) if (chosen == null || chosen.contains(k.id)) out.add(k);
        return out;
    }

    /** Every Google and local calendar the phone knows, hidden or not synced ones too, for the list where the user ticks what to sync. */
    static List<Calendar> all(Context c) {
        List<Calendar> out = load(c, Calendars.CAL_ACCESS_READ, true);
        out.sort(Comparator.comparing((Calendar k) -> String.valueOf(k.account)).thenComparing(k -> !k.primary)
                .thenComparing(k -> String.valueOf(k.name)));
        return out;
    }

    /** Google accounts and the phone's own local account; other vendors' calendars are left out. */
    private static List<Calendar> load(Context c, int minAccess, boolean withHidden) {
        List<Calendar> out = new ArrayList<>();
        if (!canRead(c)) return out;
        String[] projection = {Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE,
                Calendars.CALENDAR_COLOR, Calendars.IS_PRIMARY, Calendars.VISIBLE, Calendars.SYNC_EVENTS};
        try (Cursor q = c.getContentResolver().query(Calendars.CONTENT_URI, projection,
                Calendars.CALENDAR_ACCESS_LEVEL + ">=? AND (" + Calendars.ACCOUNT_TYPE + "=? OR " + Calendars.ACCOUNT_TYPE + "=?)"
                        + (withHidden ? "" : " AND " + Calendars.VISIBLE + "=1"),
                new String[]{String.valueOf(minAccess), "com.google", CalendarContract.ACCOUNT_TYPE_LOCAL}, null)) {
            while (q != null && q.moveToNext()) {
                Calendar k = new Calendar();
                k.id = q.getLong(0);
                k.name = q.getString(1);
                k.account = q.getString(2);
                k.type = q.getString(3);
                k.color = visible(0xFF000000 | q.getInt(4));
                k.primary = q.getInt(5) == 1;
                k.visible = q.getInt(6) == 1;
                k.syncOn = q.getInt(7) == 1;
                out.add(k);
            }
        } catch (Exception ignored) {
            // No calendars to offer.
        }
        out.sort(Comparator.comparing((Calendar k) -> !k.primary));
        return out;
    }

    /** Turns on showing and syncing for a calendar the user ticked. Returns false if Android refused. */
    static boolean enable(Context c, long calendarId) {
        try {
            ContentValues v = new ContentValues();
            v.put(Calendars.VISIBLE, 1);
            v.put(Calendars.SYNC_EVENTS, 1);
            return c.getContentResolver().update(ContentUris.withAppendedId(Calendars.CONTENT_URI, calendarId), v, null, null) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** The ticked calendar ids, or null while the user has never chosen (then every calendar counts). */
    static Set<Long> chosen(Context c) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        if (!p.contains("sync_cals")) return null;
        Set<Long> out = new HashSet<>();
        for (String part : p.getString("sync_cals", "").split(",")) {
            try {
                if (!part.trim().isEmpty()) out.add(Long.parseLong(part.trim()));
            } catch (NumberFormatException ignored) {
                // Skip a damaged entry.
            }
        }
        return out;
    }

    static void saveChosen(Context c, Set<Long> ids) {
        c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("sync_cals", join(ids)).apply();
    }

    private static String join(Set<Long> ids) {
        StringBuilder sb = new StringBuilder();
        for (long id : ids) sb.append(sb.length() == 0 ? "" : ",").append(id);
        return sb.toString();
    }

    /**
     * Adds an event with an optional alert. The colour is one of the account's own event colours, chosen in turn,
     * so that Google shows the same colour. If the phone refuses the colour, the event is saved without it.
     */
    static long insert(Context c, Calendar cal, String title, String notes, LocalDate day, boolean allDay,
                       LocalTime start, LocalTime end, int reminder) {
        ContentValues v = values(title, notes, day, allDay, start, end);
        v.put(Events.CALENDAR_ID, cal.id);
        Integer key = nextColorKey(c, cal);
        Uri uri = null;
        if (key != null) {
            ContentValues withColor = new ContentValues(v);
            withColor.put(Events.EVENT_COLOR_KEY, key);
            try {
                uri = c.getContentResolver().insert(Events.CONTENT_URI, withColor);
            } catch (Exception ignored) {
                // Fall through and save without the colour.
            }
        }
        if (uri == null) uri = c.getContentResolver().insert(Events.CONTENT_URI, v);
        if (uri == null) return -1;
        long id = ContentUris.parseId(uri);
        setReminder(c, id, reminder);
        return id;
    }

    static void update(Context c, Event e, String title, String notes, boolean allDay, LocalTime start, LocalTime end, int reminder) {
        String series = detail(c, e.id).series;
        if (!series.isEmpty()) notes = withSeries(notes, series);
        ContentValues v = values(title, notes, e.first, allDay, start, end);
        c.getContentResolver().update(ContentUris.withAppendedId(Events.CONTENT_URI, e.id), v, null, null);
        c.getContentResolver().delete(Reminders.CONTENT_URI, Reminders.EVENT_ID + "=?", new String[]{String.valueOf(e.id)});
        setReminder(c, e.id, reminder);
    }

    static void delete(Context c, long eventId) {
        c.getContentResolver().delete(ContentUris.withAppendedId(Events.CONTENT_URI, eventId), null, null);
    }

    private static String withSeries(String notes, String series) {
        return (notes.isEmpty() ? "" : notes + "\n") + SERIES + series;
    }

    /** Writes everything one repeat choice asks for, all with the same colour. Blocking; throws when Android refuses. */
    static void insertRepeat(Context c, Calendar cal, String title, String notes, Repeat.Plan plan, boolean allDay,
                             LocalTime start, LocalTime end, int reminder) throws Exception {
        String marked = withSeries(notes, Long.toString(System.currentTimeMillis(), 36));
        Integer key = nextColorKey(c, cal);
        List<ContentValues> events = new ArrayList<>();
        for (Repeat.Rule rule : plan.rules) {
            ContentValues v = values(title, marked, rule.first, allDay, start, end);
            long length = v.getAsLong(Events.DTEND) - v.getAsLong(Events.DTSTART);
            v.remove(Events.DTEND);
            v.put(Events.DURATION, allDay ? "P1D" : "PT" + length / 1000 + "S");
            String rrule = rule.rrule;
            if (plan.last != null) {
                rrule += ";UNTIL=" + (allDay ? Repeat.untilText(plan.last) : java.time.format.DateTimeFormatter
                        .ofPattern("yyyyMMdd'T'HHmmss'Z'").format(plan.last.atTime(23, 59, 59)
                                .atZone(ZoneId.systemDefault()).withZoneSameInstant(ZoneOffset.UTC)));
            }
            v.put(Events.RRULE, rrule);
            events.add(v);
        }
        for (LocalDate day : plan.singles) events.add(values(title, marked, day, allDay, start, end));

        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        for (int i = 0; i < events.size(); i++) {
            ContentValues v = events.get(i);
            v.put(Events.CALENDAR_ID, cal.id);
            if (key != null) v.put(Events.EVENT_COLOR_KEY, key);
            int at = ops.size();
            ops.add(ContentProviderOperation.newInsert(Events.CONTENT_URI).withValues(v).build());
            if (reminder >= 0) {
                ops.add(ContentProviderOperation.newInsert(Reminders.CONTENT_URI)
                        .withValueBackReference(Reminders.EVENT_ID, at)
                        .withValue(Reminders.MINUTES, reminder)
                        .withValue(Reminders.METHOD, Reminders.METHOD_ALERT).build());
            }
            if (ops.size() >= 100 || i == events.size() - 1) {
                c.getContentResolver().applyBatch(CalendarContract.AUTHORITY, ops);
                ops = new ArrayList<>();
            }
        }
    }

    /** Deletes every event of one repeat choice. */
    static void deleteSeries(Context c, String series) {
        List<Long> ids = new ArrayList<>();
        try (Cursor q = c.getContentResolver().query(Events.CONTENT_URI, new String[]{Events._ID},
                Events.DESCRIPTION + " LIKE ? AND " + Events.DELETED + "=0", new String[]{"%" + SERIES + series}, null)) {
            while (q != null && q.moveToNext()) ids.add(q.getLong(0));
        }
        for (long id : ids) delete(c, id);
    }

    /** Removes one date of a repeating event and keeps the rest. */
    static void cancelOccurrence(Context c, Event e) {
        ContentValues v = new ContentValues();
        v.put(Events.ORIGINAL_INSTANCE_TIME, e.begin);
        v.put(Events.STATUS, Events.STATUS_CANCELED);
        c.getContentResolver().insert(ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, e.id), v);
    }

    private static ContentValues values(String title, String notes, LocalDate day, boolean allDay, LocalTime start, LocalTime end) {
        ContentValues v = new ContentValues();
        v.put(Events.TITLE, title);
        v.put(Events.DESCRIPTION, notes);
        v.put(Events.ALL_DAY, allDay ? 1 : 0);
        if (allDay) {
            // All-day events are stored as whole days in UTC; the end day is exclusive.
            long from = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
            v.put(Events.DTSTART, from);
            v.put(Events.DTEND, from + 86_400_000L);
            v.put(Events.EVENT_TIMEZONE, "UTC");
        } else {
            ZoneId zone = ZoneId.systemDefault();
            v.put(Events.DTSTART, day.atTime(start).atZone(zone).toInstant().toEpochMilli());
            v.put(Events.DTEND, day.atTime(end).atZone(zone).toInstant().toEpochMilli());
            v.put(Events.EVENT_TIMEZONE, zone.getId());
        }
        return v;
    }

    private static void setReminder(Context c, long eventId, int minutes) {
        if (minutes < 0) return;
        ContentValues r = new ContentValues();
        r.put(Reminders.EVENT_ID, eventId);
        r.put(Reminders.MINUTES, minutes);
        r.put(Reminders.METHOD, Reminders.METHOD_ALERT);
        try {
            c.getContentResolver().insert(Reminders.CONTENT_URI, r);
        } catch (Exception ignored) {
            // The event is saved; only the alert is missing.
        }
    }

    private static Integer nextColorKey(Context c, Calendar cal) {
        List<Integer> keys = new ArrayList<>();
        try (Cursor q = c.getContentResolver().query(CalendarContract.Colors.CONTENT_URI, new String[]{CalendarContract.Colors.COLOR_KEY},
                CalendarContract.Colors.ACCOUNT_NAME + "=? AND " + CalendarContract.Colors.ACCOUNT_TYPE + "=? AND "
                        + CalendarContract.Colors.COLOR_TYPE + "=?",
                new String[]{String.valueOf(cal.account), String.valueOf(cal.type), String.valueOf(CalendarContract.Colors.TYPE_EVENT)}, null)) {
            while (q != null && q.moveToNext()) keys.add(Integer.parseInt(q.getString(0)));
        } catch (Exception e) {
            return null;
        }
        if (keys.isEmpty()) return null;
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        int n = p.getInt("event_color_n", 0);
        p.edit().putInt("event_color_n", n + 1).apply();
        return keys.get(n % keys.size());
    }

    /** Asks Android to sync the calendar accounts now. Best effort: a refusal is ignored. */
    static void requestSync(Context c) {
        if (!canRead(c)) return;
        Set<String> seen = new HashSet<>();
        try (Cursor q = c.getContentResolver().query(Calendars.CONTENT_URI, new String[]{Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE},
                null, null, null)) {
            while (q != null && q.moveToNext()) {
                String name = q.getString(0), type = q.getString(1);
                if (type == null || type.equals(CalendarContract.ACCOUNT_TYPE_LOCAL) || !seen.add(name + "|" + type)) continue;
                Bundle extras = new Bundle();
                extras.putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true);
                extras.putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true);
                try {
                    ContentResolver.requestSync(new Account(name, type), CalendarContract.AUTHORITY, extras);
                } catch (Exception ignored) {
                    // Android decides when to sync; that is still fine.
                }
            }
        } catch (Exception ignored) {
            // Nothing to sync.
        }
    }
}
