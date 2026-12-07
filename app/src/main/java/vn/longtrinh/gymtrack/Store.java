package vn.longtrinh.gymtrack;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Keeps the data in the same JSON layout as a HabitKit export, so unknown fields survive.
 * Backups and exports use a much smaller layout (see exportCompact); both layouts can be imported.
 */
final class Store {
    static final String[] TABLES = {"habits", "completions", "intervals", "reminders", "categories", "categoryMappings"};
    static final String[] COLORS = {"lime", "green", "emerald", "teal", "cyan", "sky", "blue", "indigo", "violet", "purple", "fuchsia", "pink", "rose", "red", "orange", "amber", "yellow"};
    private static final int[] RGB = {0xFF84CC16, 0xFF22C55E, 0xFF10B981, 0xFF14B8A6, 0xFF06B6D4, 0xFF0EA5E9, 0xFF3B82F6, 0xFF6366F1, 0xFF8B5CF6, 0xFFA855F7, 0xFFD946EF, 0xFFEC4899, 0xFFF43F5E, 0xFFEF4444, 0xFFF97316, 0xFFF59E0B, 0xFFEAB308};

    private final AtomicFile file;
    final SharedPreferences prefs;
    private JSONObject root;

    private final Context context;

    Store(Context c) {
        context = c.getApplicationContext();
        file = new AtomicFile(new File(c.getFilesDir(), "data.json"));
        prefs = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        if (!file.getBaseFile().exists()) {
            root = new JSONObject();
        } else {
            try {
                root = new JSONObject(new String(file.readFully(), StandardCharsets.UTF_8));
            } catch (IOException | JSONException e) {
                throw new IllegalStateException("Cannot read data file", e);
            }
        }
        ensureTables(root);
    }

    private static void ensureTables(JSONObject o) {
        try {
            for (String t : TABLES) if (o.optJSONArray(t) == null) o.put(t, new JSONArray());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Dark backgrounds only, so the white text stays readable. */
    static final int[] BACKGROUNDS = {0xFF0E1013, 0xFF000000, 0xFF111C36, 0xFF0F241B, 0xFF241533, 0xFF2A1A14};

    String[] backgroundNames() {
        return t("Charcoal,Black,Navy,Forest,Plum,Brown", "Xám than,Đen,Xanh navy,Xanh rêu,Tím,Nâu").split(",");
    }

    int background(String key) {
        int i = prefs.getInt(key, 0);
        return BACKGROUNDS[i >= 0 && i < BACKGROUNDS.length ? i : 0];
    }

    String t(String en, String vi) {
        return "vi".equals(prefs.getString("lang", "en")) ? vi : en;
    }

    static int color(String name) {
        for (int i = 0; i < COLORS.length; i++) if (COLORS[i].equals(name)) return RGB[i];
        return RGB[0];
    }

    private JSONArray table(String name) {
        return root.optJSONArray(name);
    }

    private void save() {
        FileOutputStream out = null;
        try {
            out = file.startWrite();
            out.write(root.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
            DriveSync.auto(context);
        } catch (IOException e) {
            if (out != null) file.failWrite(out);
            throw new IllegalStateException("Cannot save data", e);
        }
    }

    List<JSONObject> habits() {
        List<JSONObject> list = new ArrayList<>();
        JSONArray a = table("habits");
        for (int i = 0; i < a.length(); i++) {
            JSONObject h = a.optJSONObject(i);
            if (h != null && !h.optBoolean("archived")) list.add(h);
        }
        list.sort(Comparator.comparingInt(h -> h.optInt("orderIndex")));
        return list;
    }

    JSONObject habit(String id) {
        for (JSONObject h : habits()) if (h.optString("id").equals(id)) return h;
        return null;
    }

    private static LocalDate day(JSONObject c) {
        try {
            return Instant.parse(c.optString("date")).atOffset(ZoneOffset.UTC)
                    .plusMinutes(c.optInt("timezoneOffsetInMinutes")).toLocalDate();
        } catch (RuntimeException e) {
            return null;
        }
    }

    TreeSet<LocalDate> days(String habitId) {
        TreeSet<LocalDate> set = new TreeSet<>();
        JSONArray a = table("completions");
        for (int i = 0; i < a.length(); i++) {
            JSONObject c = a.optJSONObject(i);
            if (c == null || !c.optString("habitId").equals(habitId) || c.optInt("amountOfCompletions") <= 0) continue;
            LocalDate d = day(c);
            if (d != null) set.add(d);
        }
        return set;
    }

    /** Flips the day. Returns true when the day is now ticked. */
    boolean toggle(String habitId, LocalDate date) {
        if (date.isAfter(LocalDate.now()) || habit(habitId) == null) return false;
        int value = days(habitId).contains(date) ? 0 : 1;
        boolean found = false;
        JSONArray a = table("completions");
        try {
            for (int i = 0; i < a.length(); i++) {
                JSONObject c = a.optJSONObject(i);
                if (c != null && c.optString("habitId").equals(habitId) && date.equals(day(c))) {
                    c.put("amountOfCompletions", value);
                    found = true;
                }
            }
            if (!found) a.put(newCompletion(habitId, date, value));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        save();
        return value == 1;
    }

    private static JSONObject newCompletion(String habitId, LocalDate date, int value) throws JSONException {
        ZonedDateTime start = date.atStartOfDay(ZoneId.systemDefault());
        return new JSONObject()
                .put("id", UUID.randomUUID().toString())
                .put("date", start.toInstant().toString())
                .put("habitId", habitId)
                .put("timezoneOffsetInMinutes", start.getOffset().getTotalSeconds() / 60)
                .put("amountOfCompletions", value)
                .put("note", JSONObject.NULL);
    }

    private static JSONObject newHabit(String id, String name, String color, int order, String now) throws JSONException {
        return new JSONObject()
                .put("id", id).put("name", name).put("description", JSONObject.NULL)
                .put("icon", "activity").put("color", color).put("archived", false)
                .put("orderIndex", order).put("createdAt", now)
                .put("isInverse", false).put("emoji", JSONObject.NULL);
    }

    private static JSONObject newInterval(String habitId, String now) throws JSONException {
        return new JSONObject()
                .put("id", UUID.randomUUID().toString()).put("habitId", habitId).put("startDate", now)
                .put("endDate", JSONObject.NULL).put("type", "none")
                .put("requiredNumberOfCompletions", JSONObject.NULL)
                .put("requiredNumberOfCompletionsPerDay", 1).put("unitType", "incremental")
                .put("streakType", "day").put("allowExceedingGoal", false);
    }

    // Per-track and app settings live in SharedPreferences and are part of the backup.

    LocalDate expiry(String habitId) {
        return prefs.contains("expiry_" + habitId) ? LocalDate.ofEpochDay(prefs.getLong("expiry_" + habitId, 0)) : null;
    }

    void setExpiry(String habitId, LocalDate date) {
        SharedPreferences.Editor e = prefs.edit();
        if (date == null) e.remove("expiry_" + habitId);
        else e.putLong("expiry_" + habitId, date.toEpochDay());
        e.apply();
        settingsChanged();
    }

    void setGoal(String habitId, int goal) {
        prefs.edit().putInt("goal_" + habitId, goal).apply();
        settingsChanged();
    }

    /** Colour of the app, colour and opacity of the widgets already on the home screen and of new ones. */
    void setAppearance(int app, int widget, int alpha) {
        applyAppearance(app, widget, alpha);
        settingsChanged();
    }

    private void applyAppearance(int app, int widget, int alpha) {
        SharedPreferences.Editor e = prefs.edit().putInt("app_bg", app).putInt("bg_default", widget).putInt("alpha_default", alpha);
        for (int id : AppWidgetManager.getInstance(context).getAppWidgetIds(new ComponentName(context, GymWidget.class))) {
            e.putInt("bg_" + id, widget).putInt("alpha_" + id, alpha);
        }
        e.apply();
    }

    /** Call after a setting that is part of the backup changed. */
    void settingsChanged() {
        DriveSync.auto(context);
    }

    void addHabit(String name, String color) {
        try {
            String id = UUID.randomUUID().toString();
            String now = Instant.now().toString();
            table("habits").put(newHabit(id, name, color, table("habits").length(), now));
            table("intervals").put(newInterval(id, now));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        save();
    }

    void editHabit(String id, String name, String color) {
        try {
            habit(id).put("name", name).put("color", color);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        save();
    }

    void deleteHabit(String id) {
        for (String t : TABLES) {
            JSONArray a = table(t);
            String key = t.equals("habits") ? "id" : "habitId";
            for (int i = a.length() - 1; i >= 0; i--) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && id.equals(o.optString(key))) a.remove(i);
            }
        }
        prefs.edit().remove("goal_" + id).remove("expiry_" + id).apply();
        save();
    }

    /**
     * The small layout used for backups and exports. Per track: id, name, colour, optional weekly goal
     * and end date, and the ticked days as one bit per day from the first tick (base64). A full export
     * (only == null) also carries the app settings. About 0.5 KB for three years of daily ticks.
     */
    String exportCompact(String only) {
        try {
            JSONObject o = new JSONObject().put("v", 2);
            if (only == null) {
                o.put("s", new JSONObject()
                        .put("l", prefs.getString("lang", "en"))
                        .put("a", prefs.getInt("app_bg", 0))
                        .put("w", prefs.getInt("bg_default", 0))
                        .put("o", prefs.getInt("alpha_default", 55))
                        .put("t", prefs.getInt("tile", 0))
                        .put("m", prefs.getBoolean("lunar", false) ? 1 : 0));
            }
            JSONArray list = new JSONArray();
            for (JSONObject h : habits()) {
                String id = h.optString("id");
                if (only != null && !only.equals(id)) continue;
                JSONObject c = new JSONObject().put("i", id).put("n", h.optString("name")).put("c", h.optString("color"));
                int goal = prefs.getInt("goal_" + id, 0);
                if (goal > 0) c.put("g", goal);
                LocalDate end = expiry(id);
                if (end != null) c.put("e", end.toEpochDay());
                TreeSet<LocalDate> days = days(id);
                if (!days.isEmpty()) {
                    long first = days.first().toEpochDay();
                    byte[] bits = new byte[(int) ((days.last().toEpochDay() - first) / 8 + 1)];
                    for (LocalDate d : days) {
                        int k = (int) (d.toEpochDay() - first);
                        bits[k >> 3] |= 1 << (k & 7);
                    }
                    c.put("f", first).put("b", Base64.getEncoder().withoutPadding().encodeToString(bits));
                }
                list.put(c);
            }
            return o.put("h", list).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Turns the small layout into the HabitKit layout, so one merge path serves both. */
    private static JSONObject expand(JSONObject o) throws JSONException {
        JSONObject next = new JSONObject();
        ensureTables(next);
        JSONArray list = o.getJSONArray("h");
        String now = Instant.now().toString();
        for (int i = 0; i < list.length(); i++) {
            JSONObject c = list.getJSONObject(i);
            String id = c.getString("i");
            next.getJSONArray("habits").put(newHabit(id, c.getString("n"), c.optString("c", "lime"), i, now));
            next.getJSONArray("intervals").put(newInterval(id, now));
            String text = c.optString("b", "");
            if (text.isEmpty()) continue;
            byte[] bits = Base64.getDecoder().decode(text);
            long first = c.getLong("f");
            for (int k = 0; k < bits.length * 8; k++) {
                if ((bits[k >> 3] >> (k & 7) & 1) != 0) {
                    next.getJSONArray("completions").put(newCompletion(id, LocalDate.ofEpochDay(first + k), 1));
                }
            }
        }
        return next;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Goals and end dates of the imported tracks, plus the app settings when the file has them. */
    private void applyExtras(JSONObject o) throws JSONException {
        SharedPreferences.Editor e = prefs.edit();
        JSONArray list = o.getJSONArray("h");
        for (int i = 0; i < list.length(); i++) {
            JSONObject c = list.getJSONObject(i);
            String id = c.getString("i");
            if (c.optInt("g") > 0) e.putInt("goal_" + id, clamp(c.optInt("g"), 1, 7)); else e.remove("goal_" + id);
            if (c.has("e")) e.putLong("expiry_" + id, c.getLong("e")); else e.remove("expiry_" + id);
        }
        JSONObject st = o.optJSONObject("s");
        if (st != null) {
            e.putString("lang", "vi".equals(st.optString("l")) ? "vi" : "en")
                    .putInt("tile", clamp(st.optInt("t"), 0, 2))
                    .putBoolean("lunar", st.optInt("m") == 1);
        }
        e.apply();
        if (st != null) {
            applyAppearance(clamp(st.optInt("a"), 0, BACKGROUNDS.length - 1), clamp(st.optInt("w"), 0, BACKGROUNDS.length - 1),
                    clamp(st.optInt("o", 55), 0, 100));
        }
    }

    private int orderOf(String habitId) {
        JSONArray a = table("habits");
        for (int i = 0; i < a.length(); i++) {
            JSONObject h = a.optJSONObject(i);
            if (h != null && habitId.equals(h.optString("id"))) return h.optInt("orderIndex");
        }
        return -1;
    }

    /** One track in the same layout, with the shared categories. */
    String export(String habitId) {
        try {
            JSONObject one = new JSONObject(root.toString());
            for (String t : TABLES) {
                if (t.equals("categories")) continue;
                JSONArray a = one.getJSONArray(t);
                String key = t.equals("habits") ? "id" : "habitId";
                for (int i = a.length() - 1; i >= 0; i--) {
                    if (!habitId.equals(a.getJSONObject(i).optString(key))) a.remove(i);
                }
            }
            return one.toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Adds the file's tracks. A track with the same id is replaced, other tracks are kept.
     * Throws before touching anything if the file is not a HabitKit export.
     */
    void importJson(String text) throws JSONException {
        JSONObject file = new JSONObject(text);
        boolean compact = file.optInt("v") == 2;
        JSONObject next = compact ? expand(file) : file;
        if (compact) {
            // A track that is already here keeps its position, new ones go to the end.
            JSONArray fresh = next.getJSONArray("habits");
            int count = table("habits").length();
            for (int i = 0; i < fresh.length(); i++) {
                JSONObject h = fresh.getJSONObject(i);
                int old = orderOf(h.getString("id"));
                h.put("orderIndex", old >= 0 ? old : count + i);
            }
        }
        JSONArray habits = next.getJSONArray("habits");
        JSONArray completions = next.getJSONArray("completions");
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < habits.length(); i++) {
            ids.add(habits.getJSONObject(i).getString("id"));
            habits.getJSONObject(i).getString("name");
        }
        for (int i = 0; i < completions.length(); i++) {
            completions.getJSONObject(i).getString("habitId");
            completions.getJSONObject(i).getString("date");
        }
        ensureTables(next);
        JSONObject merged = new JSONObject(root.toString());
        for (String t : TABLES) {
            JSONArray old = merged.getJSONArray(t);
            JSONArray add = next.getJSONArray(t);
            if (t.equals("categories")) {
                Set<String> have = new HashSet<>();
                for (int i = 0; i < old.length(); i++) have.add(old.getJSONObject(i).optString("id"));
                for (int i = 0; i < add.length(); i++) {
                    if (!have.contains(add.getJSONObject(i).optString("id"))) old.put(add.getJSONObject(i));
                }
                continue;
            }
            String key = t.equals("habits") ? "id" : "habitId";
            for (int i = old.length() - 1; i >= 0; i--) {
                if (ids.contains(old.getJSONObject(i).optString(key))) old.remove(i);
            }
            for (int i = 0; i < add.length(); i++) {
                if (ids.contains(add.getJSONObject(i).optString(key))) old.put(add.getJSONObject(i));
            }
        }
        if (compact) applyExtras(file);
        root = merged;
        save();
    }
}
