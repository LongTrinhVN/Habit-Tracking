package vn.longtrinh.gymtrack;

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
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** Keeps the data in the same JSON layout as a HabitKit export, so unknown fields survive. */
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

    void toggle(String habitId, LocalDate date) {
        if (date.isAfter(LocalDate.now()) || habit(habitId) == null) return;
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
            if (!found) {
                ZonedDateTime start = date.atStartOfDay(ZoneId.systemDefault());
                a.put(new JSONObject()
                        .put("id", UUID.randomUUID().toString())
                        .put("date", start.toInstant().toString())
                        .put("habitId", habitId)
                        .put("timezoneOffsetInMinutes", start.getOffset().getTotalSeconds() / 60)
                        .put("amountOfCompletions", value)
                        .put("note", JSONObject.NULL));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        save();
    }

    void addHabit(String name, String color) {
        try {
            String id = UUID.randomUUID().toString();
            String now = Instant.now().toString();
            table("habits").put(new JSONObject()
                    .put("id", id).put("name", name).put("description", JSONObject.NULL)
                    .put("icon", "activity").put("color", color).put("archived", false)
                    .put("orderIndex", table("habits").length()).put("createdAt", now)
                    .put("isInverse", false).put("emoji", JSONObject.NULL));
            table("intervals").put(new JSONObject()
                    .put("id", UUID.randomUUID().toString()).put("habitId", id).put("startDate", now)
                    .put("endDate", JSONObject.NULL).put("type", "none")
                    .put("requiredNumberOfCompletions", JSONObject.NULL)
                    .put("requiredNumberOfCompletionsPerDay", 1).put("unitType", "incremental")
                    .put("streakType", "day").put("allowExceedingGoal", false));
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
        save();
    }

    String export() {
        return root.toString();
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
        JSONObject next = new JSONObject(text);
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
        root = merged;
        save();
    }
}
