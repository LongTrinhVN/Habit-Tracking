package vn.longtrinh.gymtrack;

import android.Manifest;
import android.content.Intent;
import android.content.Context;
import android.app.PendingIntent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.CancellationSignal;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Current temperature and the rain chance hour by hour, from Visual Crossing (the user's own free key).
 * The place comes from the approximate system location, or from a city the user picked.
 * Everything is cached in the settings so the widget and the app can draw without the network.
 */
final class Weather {
    /** One thread for all network work, so refreshes never overlap. */
    static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    /** Older than this and the widget greys the weather out. */
    static final long STALE = 3 * 3600_000L;

    /** One hourly slot: start time (seconds since 1970), rain chance in percent (-1 unknown), rain in mm, temperature in °C. */
    static final class Hour {
        long epoch;
        int pop = -1;
        double mm;
        boolean hasTemp;
        int temp;
    }

    /** Hourly slots kept: the one containing now and the next 24, so the app can show a full day ahead. */
    static final int KEEP_HOURS = 25;

    static final class Data {
        boolean ok;
        int temp;
        String icon = "";
        long time;
        int tz;
        String place = "";
        List<Hour> hours = new ArrayList<>();
        /** clear, cloud, rain, thunder, snow or storm. */
        String kind = "cloud";
        /** Today's sunrise and sunset, seconds since 1970; 0 when unknown. */
        long sunrise, sunset;
    }

    static final class Place {
        String name;
        double lat, lon;
    }

    static boolean hasLocation(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean hasFine(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** The "exact location" option: GPS when the saved place is old, and a refresh when the phone moves. */
    static boolean exact(Context c) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        return p.getBoolean("exact_loc", false) && hasFine(c) && !fixed(p);
    }

    static final float MOVE_METERS = 8000f;
    static final long MOVE_GAP_MS = 15 * 60_000L;
    /** In exact mode the GPS fix this app took is trusted this long (under the 30 min timer so each timer run takes a new one); after that, or after a move of MOVE_METERS, it takes a new one. */
    static final long GPS_MAX_AGE = 25 * 60_000L;

    /** Asks Android to call MoveReceiver when the phone has moved MOVE_METERS (network location, no GPS), or stops that. */
    static void watchMove(Context c) {
        LocationManager lm = c.getSystemService(LocationManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, 9, new Intent(c, MoveReceiver.class),
                PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            lm.removeUpdates(pi);
            if (exact(c) && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, MOVE_GAP_MS, MOVE_METERS, pi);
            }
        } catch (Exception ignored) {
            // No permission or no network location right now; the timer refresh still works.
        }
    }

    static boolean hasBackground(Context c) {
        return Build.VERSION.SDK_INT < 29
                || c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean fixed(SharedPreferences p) {
        return "fixed".equals(p.getString("loc_mode", "auto")) && p.contains("fix_lat");
    }

    static Data cached(SharedPreferences p) {
        Data d = new Data();
        d.ok = p.contains("w_time") && p.contains("w_icon");
        if (!d.ok) return d;
        d.temp = p.getInt("w_temp", 0);
        d.icon = p.getString("w_icon", "");
        d.time = p.getLong("w_time", 0);
        d.tz = p.getInt("w_tz", 0);
        d.place = p.getString("w_place", "");
        d.kind = p.getString("w_cond", "cloud");
        d.sunrise = p.getLong("w_sunrise", 0);
        d.sunset = p.getLong("w_sunset", 0);
        try {
            JSONArray list = new JSONArray(p.getString("w_hours", "[]"));
            for (int i = 0; i < list.length(); i++) {
                JSONArray a = list.getJSONArray(i);
                Hour h = new Hour();
                h.epoch = a.getLong(0);
                h.pop = a.getInt(1);
                h.mm = a.getDouble(2);
                if (a.length() > 3 && !a.isNull(3)) {
                    h.hasTemp = true;
                    h.temp = a.getInt(3);
                }
                d.hours.add(h);
            }
        } catch (Exception e) {
            d.hours.clear();
        }
        return d;
    }

    /** Card data for an added city, built from its saved detail; not ok when it has never loaded. */
    static Data fromCity(JSONObject city) {
        Data d = new Data();
        JSONObject x = city == null ? null : city.optJSONObject("d");
        if (x == null || !x.has("hours")) return d;
        String full = city.optString("name");
        int comma = full.indexOf(',');
        d.place = comma > 0 ? full.substring(0, comma) : full;
        d.ok = true;
        d.temp = x.optInt("temp", 0);
        d.icon = x.optString("icon", "");
        d.time = x.optLong("time", 0);
        d.tz = x.optInt("tz");
        d.kind = x.optString("cond", "cloud");
        d.sunrise = x.optLong("sunrise", 0);
        d.sunset = x.optLong("sunset", 0);
        JSONArray list = x.optJSONArray("hours");
        for (int i = 0; list != null && i < list.length() && i < KEEP_HOURS; i++) {
            JSONArray a = list.optJSONArray(i);
            if (a == null) continue;
            Hour h = new Hour();
            h.epoch = a.optLong(0);
            int temp = a.optInt(1, MISSING), pop = a.optInt(2, MISSING);
            h.hasTemp = temp != MISSING;
            h.temp = temp;
            h.pop = pop == MISSING ? -1 : pop;
            d.hours.add(h);
        }
        return d;
    }

    /** Visual Crossing icon names mapped to an emoji. */
    static String icon(String name) {
        if (name == null) return "☁️";
        if (name.startsWith("thunder")) return "⛈️";
        if (name.startsWith("showers")) return "🌦️";
        if (name.contains("rain") || name.contains("hail") || name.contains("sleet")) return "🌧️";
        if (name.contains("snow")) return "❄️";
        if (name.equals("fog")) return "🌫️";
        if (name.equals("wind")) return "💨";
        if (name.equals("clear-day")) return "☀️";
        if (name.equals("clear-night")) return "🌙";
        if (name.equals("partly-cloudy-day")) return "⛅";
        if (name.equals("partly-cloudy-night")) return "☁️";
        return "☁️";
    }

    /** The slot that contains this moment is offset 0, the next whole hour is offset 1. Null when the cache has no such slot. */
    static Hour at(Data d, int offset) {
        long now = System.currentTimeMillis() / 1000;
        int current = -1;
        for (int i = 0; i < d.hours.size(); i++) if (d.hours.get(i).epoch <= now) current = i;
        int index = current + offset;
        return current < 0 || index >= d.hours.size() ? null : d.hours.get(index);
    }

    /** Hour of day at the weather's location, for example 17. */
    static int hourOfDay(Data d, Hour h) {
        return java.time.Instant.ofEpochSecond(h.epoch).atOffset(ZoneOffset.ofTotalSeconds(d.tz)).getHour();
    }

    /** Rain chance for the next whole hour, with that hour in brackets. Empty when unknown. */
    static String popText(Store s, Data d) {
        Hour h = at(d, 1);
        if (h == null || h.pop < 0) return "";
        return s.t("Rain " + h.pop + "% (" + hourOfDay(d, h) + "h)", "Mưa " + h.pop + "% (" + hourOfDay(d, h) + "h)");
    }

    static String placeLabel(Store s, Data d) {
        return d.place == null || d.place.isEmpty() ? s.t("Current location", "Vị trí hiện tại") : d.place;
    }

    static String updated(Data d) {
        return java.time.Instant.ofEpochMilli(d.time).atZone(java.time.ZoneId.systemDefault())
                .toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"));
    }

    static boolean stale(Data d) {
        return System.currentTimeMillis() - d.time > STALE;
    }

    /** Why the last refresh failed, in words for the user; empty when it worked. */
    static String error(Store s) {
        return errorText(s, s.prefs.getString("w_error", ""));
    }

    static String errorText(Store s, String e) {
        if (e.equals("no_location"))
            return s.t("No location yet. Allow location, or choose a city in the menu.", "Chưa có vị trí. Hãy cho phép vị trí, hoặc chọn thành phố trong menu.");
        if (e.equals("no_key"))
            return s.t("Add your free Visual Crossing key in the weather settings (long-press the weather).", "Hãy dán khóa Visual Crossing miễn phí trong cài đặt thời tiết (nhấn giữ phần thời tiết).");
        if (e.equals("bad_key"))
            return s.t("Visual Crossing refused the key. Check it in the weather settings.", "Visual Crossing từ chối khóa. Hãy kiểm tra lại trong cài đặt thời tiết.");
        if (e.equals("limit"))
            return s.t("Visual Crossing daily limit reached. Try later.", "Đã hết hạn mức ngày của Visual Crossing. Thử lại sau.");
        if (e.equals("network"))
            return s.t("Couldn't reach the weather service.", "Không kết nối được dịch vụ thời tiết.");
        return "";
    }

    /** Blocking. Call only from a background thread. Returns true when fresh data was stored. */
    static boolean refresh(Context c) {
        return refresh(c, false);
    }

    /** Opening the app: takes a fresh position (no weather call) and loads the weather only when it moved 2 km or more from the saved one. */
    static void onOpen(Context c) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        if (fixed(p) || !hasLocation(c)) return;
        double[] loc = locate(c, p, true);
        if (loc == null) return;
        if (p.contains("w_lat")) {
            float[] gap = new float[1];
            Location.distanceBetween(loc[0], loc[1], Double.parseDouble(p.getString("w_lat", "0")), Double.parseDouble(p.getString("w_lon", "0")), gap);
            if (gap[0] < 2000) return;
        }
        refresh(c, false);
    }

    /** fresh = take a new position now instead of trusting an older one (the load button). */
    static boolean refresh(Context c, boolean fresh) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        String key = p.getString("vc_key", "").trim();
        if (key.isEmpty()) {
            p.edit().putString("w_error", "no_key").apply();
            return false;
        }
        double[] loc = locate(c, p, fresh);
        if (loc == null) {
            p.edit().putString("w_error", "no_location").apply();
            return false;
        }
        try {
            JSONObject root = timeline(key, loc[0], loc[1]);
            long now = System.currentTimeMillis() / 1000;
            // Every hourly slot from the one containing now onwards, at most KEEP_HOURS of them.
            JSONArray out = new JSONArray();
            List<JSONObject> all = new ArrayList<>();
            JSONArray days = root.getJSONArray("days");
            for (int i = 0; i < days.length(); i++) {
                JSONArray hours = days.getJSONObject(i).optJSONArray("hours");
                if (hours == null) continue;
                for (int j = 0; j < hours.length(); j++) all.add(hours.getJSONObject(j));
            }
            int first = -1;
            for (int i = 0; i < all.size(); i++) if (all.get(i).getLong("datetimeEpoch") <= now) first = i;
            if (first < 0) throw new Exception("no hourly data");
            for (int i = first; i < all.size() && out.length() < KEEP_HOURS; i++) {
                JSONObject h = all.get(i);
                int pop = h.isNull("precipprob") ? -1 : (int) Math.round(h.optDouble("precipprob", -1));
                JSONArray slotOut = new JSONArray().put(h.getLong("datetimeEpoch")).put(pop).put(h.isNull("precip") ? 0 : h.optDouble("precip", 0));
                if (h.isNull("temp")) slotOut.put(JSONObject.NULL);
                else slotOut.put((int) Math.round(h.getDouble("temp")));
                out.put(slotOut);
            }
            JSONObject slot = all.get(first);
            JSONObject cur = root.optJSONObject("currentConditions");
            double temp = cur != null && !cur.isNull("temp") ? cur.getDouble("temp") : slot.getDouble("temp");
            String icon = cur != null && !cur.isNull("icon") ? cur.getString("icon") : slot.optString("icon", "");
            if (icon.isEmpty()) icon = "cloudy";
            String place = place(c, p, loc[0], loc[1]);
            JSONArray oldAir = null;
            try {
                oldAir = new JSONObject(p.getString("w_detail", "{}")).optJSONArray("aqi");
            } catch (Exception ignored) {
                // No earlier detail saved.
            }
            JSONObject detail = detail(root, now, air(loc[0], loc[1], oldAir));
            p.edit().putString("w_detail", detail.toString())
                    .putString("w_cond", detail.optString("cond", "cloud"))
                    .putLong("w_sunrise", detail.optLong("sunrise", 0))
                    .putLong("w_sunset", detail.optLong("sunset", 0))
                    .putInt("w_temp", (int) Math.round(temp))
                    .putString("w_icon", icon)
                    .putString("w_hours", out.toString())
                    .putInt("w_tz", (int) Math.round(root.optDouble("tzoffset", 0) * 3600))
                    .putLong("w_time", System.currentTimeMillis())
                    .putString("w_lat", String.valueOf(loc[0]))
                    .putString("w_lon", String.valueOf(loc[1]))
                    .putString("w_place", place)
                    .remove("w_error").apply();
            return true;
        } catch (Exception e) {
            String m = String.valueOf(e.getMessage());
            p.edit().putString("w_error", m.equals("HTTP 401") ? "bad_key" : m.equals("HTTP 429") ? "limit" : "network").apply();
            return false;
        }
    }

    /**
     * Vietnam calls a tropical cyclone a storm (bão) from Beaufort force 8, sustained wind of 62 km/h or more
     * (Quyết định 18/2021/QĐ-TTg). Here it only means rain or thunder together with that much wind at the place; it is not an official storm call.
     */
    static final int STORM_KMH = 62;

    /** Visual Crossing icon, wind (km/h) and rain chance to one of: clear, cloud, rain, thunder, snow, storm. */
    static String kind(String icon, int wind, int pop) {
        String i = icon == null ? "" : icon;
        boolean snow = i.contains("snow");
        boolean thunder = i.startsWith("thunder");
        boolean rain = i.contains("rain") || i.startsWith("showers") || i.contains("hail") || i.contains("sleet");
        if (!snow && (thunder || rain || pop >= 70) && wind >= STORM_KMH) return "storm";
        if (snow) return "snow";
        if (thunder) return "thunder";
        if (rain) return "rain";
        if (i.startsWith("clear")) return "clear";
        return "cloud";
    }

    /** True between sunset and the next sunrise. Without sun times it is night from 18h to 6h at the place. */
    static boolean night(long now, long sunrise, long sunset, int tz) {
        if (sunrise > 0 && sunset > 0) {
            // The saved times may be from an earlier day: move them by whole days to today.
            long shift = Math.floorDiv(now - sunrise, 86400L) * 86400L;
            return now < sunrise + shift || now >= sunset + shift;
        }
        int hour = java.time.Instant.ofEpochSecond(now).atOffset(ZoneOffset.ofTotalSeconds(tz)).getHour();
        return hour < 6 || hour >= 18;
    }

    /** The picture for the weather now: the real condition, and a moon instead of a sun at night. */
    static String emoji(String kind, boolean night, String icon) {
        switch (kind) {
            case "clear": return night ? "🌙" : "☀️";
            case "rain": return "🌧️";
            case "thunder": return "⛈️";
            case "snow": return "❄️";
            case "storm": return "🌪️";
            default: return icon(icon);
        }
    }

    /** Clock time like 05:58 at the place whose offset from UTC is tz seconds. */
    static String clock(long epoch, int tz) {
        return java.time.Instant.ofEpochSecond(epoch).atOffset(ZoneOffset.ofTotalSeconds(tz)).format(DateTimeFormatter.ofPattern("HH:mm"));
    }

    /** Marks a value the service did not give. */
    static final int MISSING = -1000;
    /** Hourly slots kept in the detail screen. */
    static final int DETAIL_HOURS = 48;

    /** One Visual Crossing call: current conditions, every hour and every day (about 15) for a place. */
    static JSONObject timeline(String key, double lat, double lon) throws Exception {
        String url = String.format(Locale.US, "https://weather.visualcrossing.com/VisualCrossingWebServices/rest/services/timeline/%.4f,%.4f"
                        + "?unitGroup=metric&include=current,hours,days&elements=datetimeEpoch,sunriseEpoch,sunsetEpoch,temp,tempmax,tempmin,feelslike,icon,precip,precipprob,windspeed,humidity,pressure,uvindex&key=%s",
                lat, lon, URLEncoder.encode(key, "UTF-8"));
        return new JSONObject(get(url));
    }

    private static int num(JSONObject o, String k) {
        return o.isNull(k) ? MISSING : (int) Math.round(o.optDouble(k, MISSING));
    }

    /**
     * What the detail screen draws, from one timeline answer:
     * hours [epoch, temp, rain %, wind km/h, humidity %, UV, pressure hPa], days [epoch, temp, rain %, wind km/h, UV, icon, max, min],
     * plus temp, feels, icon, tz (seconds), time (ms) and aqi [[epoch, US AQI]] when known. MISSING marks an unknown number.
     */
    static JSONObject detail(JSONObject root, long now, JSONArray air) throws Exception {
        JSONArray days = root.getJSONArray("days");
        JSONArray daysOut = new JSONArray();
        List<JSONObject> all = new ArrayList<>();
        for (int i = 0; i < days.length(); i++) {
            JSONObject d = days.getJSONObject(i);
            daysOut.put(new JSONArray().put(d.getLong("datetimeEpoch")).put(num(d, "temp")).put(num(d, "precipprob"))
                    .put(num(d, "windspeed")).put(num(d, "uvindex")).put(d.optString("icon", ""))
                    .put(num(d, "tempmax")).put(num(d, "tempmin")));
            JSONArray hours = d.optJSONArray("hours");
            if (hours == null) continue;
            for (int j = 0; j < hours.length(); j++) all.add(hours.getJSONObject(j));
        }
        int first = -1;
        for (int i = 0; i < all.size(); i++) if (all.get(i).getLong("datetimeEpoch") <= now) first = i;
        if (first < 0) throw new Exception("no hourly data");
        JSONArray hoursOut = new JSONArray();
        for (int i = first; i < all.size() && hoursOut.length() < DETAIL_HOURS; i++) {
            JSONObject h = all.get(i);
            hoursOut.put(new JSONArray().put(h.getLong("datetimeEpoch")).put(num(h, "temp")).put(num(h, "precipprob"))
                    .put(num(h, "windspeed")).put(num(h, "humidity")).put(num(h, "uvindex")).put(num(h, "pressure")));
        }
        JSONObject slot = all.get(first);
        JSONObject cur = root.optJSONObject("currentConditions");
        boolean useCur = cur != null && !cur.isNull("temp");
        JSONObject src = useCur ? cur : slot;
        String icon = cur != null && !cur.isNull("icon") ? cur.getString("icon") : slot.optString("icon", "");
        if (icon.isEmpty()) icon = "cloudy";
        long sunrise = 0, sunset = 0;
        for (int i = 0; i < days.length(); i++) {
            JSONObject day = days.getJSONObject(i);
            long start = day.getLong("datetimeEpoch");
            if (start <= now && now < start + 86400) {
                sunrise = day.optLong("sunriseEpoch", 0);
                sunset = day.optLong("sunsetEpoch", 0);
            }
        }
        int wind = Math.max(0, num(src, "windspeed"));
        int pop = Math.max(0, num(slot, "precipprob"));
        JSONObject out = new JSONObject();
        out.put("cond", kind(icon, wind, pop)).put("sunrise", sunrise).put("sunset", sunset).put("wind", wind);
        out.put("temp", num(src, "temp")).put("feels", num(src, "feelslike")).put("icon", icon)
                .put("tz", (int) Math.round(root.optDouble("tzoffset", 0) * 3600))
                .put("time", System.currentTimeMillis()).put("hours", hoursOut).put("days", daysOut);
        if (air != null) out.put("aqi", air);
        return out;
    }

    /** US AQI by the hour for about 5 days from Open-Meteo (CAMS model, no key). Returns the fallback when the call fails. */
    static JSONArray air(double lat, double lon, JSONArray fallback) {
        try {
            String url = String.format(Locale.US, "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%.4f&longitude=%.4f"
                    + "&hourly=us_aqi&forecast_days=5&timezone=GMT", lat, lon);
            JSONObject hourly = new JSONObject(get(url)).getJSONObject("hourly");
            JSONArray time = hourly.getJSONArray("time"), value = hourly.getJSONArray("us_aqi");
            JSONArray out = new JSONArray();
            for (int i = 0; i < time.length() && i < value.length(); i++) {
                if (value.isNull(i)) continue;
                long epoch = java.time.LocalDateTime.parse(time.getString(i)).toEpochSecond(ZoneOffset.UTC);
                out.put(new JSONArray().put(epoch).put((int) Math.round(value.getDouble(i))));
            }
            return out.length() > 0 ? out : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    /** The extra cities the user added, each {name, lat, lon, d: detail or absent}. */
    static JSONArray cities(SharedPreferences p) {
        try {
            return new JSONArray(p.getString("cities", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    static void saveCities(SharedPreferences p, JSONArray list) {
        p.edit().putString("cities", list.toString()).apply();
    }

    static void addCity(SharedPreferences p, Place place) throws Exception {
        JSONArray list = cities(p);
        list.put(new JSONObject().put("name", place.name).put("lat", place.lat).put("lon", place.lon));
        saveCities(p, list);
    }

    /** Blocking. Reloads the added city the home card is showing (nothing when it shows the phone's place). Returns whether it called the weather service. */
    static boolean refreshHomeCity(Context c) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        int tab = p.getInt("home_tab", 0);
        if (tab <= 0) return false;
        try {
            JSONObject city = cities(p).getJSONObject(tab - 1);
            refreshCity(c, city.getDouble("lat"), city.getDouble("lon"));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Blocking. Reloads every added city, so each tab is as fresh as the phone's place. */
    static void refreshCities(Context c) {
        JSONArray list = cities(c.getSharedPreferences("settings", Context.MODE_PRIVATE));
        for (int i = 0; i < list.length(); i++) {
            try {
                JSONObject city = list.getJSONObject(i);
                refreshCity(c, city.getDouble("lat"), city.getDouble("lon"));
            } catch (Exception e) {
                // A bad saved city is skipped; the others still load.
            }
        }
    }

    /** Blocking. Loads the detail for one extra city and saves it. Returns "" when it worked, else an error code like w_error. */
    static String refreshCity(Context c, double lat, double lon) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        String key = p.getString("vc_key", "").trim();
        if (key.isEmpty()) return "no_key";
        try {
            JSONObject root = timeline(key, lat, lon);
            JSONArray old = null;
            JSONArray before = cities(p);
            for (int i = 0; i < before.length(); i++) {
                JSONObject city = before.getJSONObject(i);
                JSONObject d = city.optJSONObject("d");
                if (city.getDouble("lat") == lat && city.getDouble("lon") == lon && d != null) old = d.optJSONArray("aqi");
            }
            JSONObject detail = detail(root, System.currentTimeMillis() / 1000, air(lat, lon, old));
            // Read the list again: the city may have been removed while the network call ran.
            JSONArray list = cities(p);
            for (int i = 0; i < list.length(); i++) {
                JSONObject city = list.getJSONObject(i);
                if (city.getDouble("lat") == lat && city.getDouble("lon") == lon) city.put("d", detail);
            }
            saveCities(p, list);
            return "";
        } catch (Exception e) {
            String m = String.valueOf(e.getMessage());
            return m.equals("HTTP 401") ? "bad_key" : m.equals("HTTP 429") ? "limit" : "network";
        }
    }

    /** Fixed city if chosen; otherwise the freshest system location, then the last one we saved. */
    private static double[] locate(Context c, SharedPreferences p, boolean now) {
        if (fixed(p)) {
            return new double[]{Double.parseDouble(p.getString("fix_lat", "0")), Double.parseDouble(p.getString("fix_lon", "0"))};
        }
        Location best = null;
        if (hasLocation(c)) {
            LocationManager lm = c.getSystemService(LocationManager.class);
            if (exact(c) && Build.VERSION.SDK_INT >= 30) {
                // Exact mode: our own GPS fix, so a coarse network position that other apps left behind can't set the place.
                double[] gps = gpsFix(lm, p, now);
                if (gps != null) {
                    p.edit().putString("last_lat", String.valueOf(gps[0])).putString("last_lon", String.valueOf(gps[1])).apply();
                    return gps;
                }
            }
            for (String provider : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER}) {
                try {
                    Location l = lm.getLastKnownLocation(provider);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                } catch (Exception ignored) {
                    // A provider can be missing, or refuse approximate-only access.
                }
            }
            boolean old = now || best == null || System.currentTimeMillis() - best.getTime() > 25 * 60_000L;
            if (old && Build.VERSION.SDK_INT >= 30) {
                Location fresh = exact(c) ? currentFix(lm, LocationManager.GPS_PROVIDER) : null;
                if (fresh == null) fresh = currentFix(lm, LocationManager.NETWORK_PROVIDER);
                if (fresh != null) best = fresh;
            }
        }
        if (best != null) {
            p.edit().putString("last_lat", String.valueOf(best.getLatitude())).putString("last_lon", String.valueOf(best.getLongitude())).apply();
            return new double[]{best.getLatitude(), best.getLongitude()};
        }
        if (p.contains("last_lat")) {
            return new double[]{Double.parseDouble(p.getString("last_lat", "0")), Double.parseDouble(p.getString("last_lon", "0"))};
        }
        return null;
    }

    /**
     * The GPS position for exact mode: the one saved from the last GPS fix while it is under 25 minutes old and the phone
     * has not moved 8 km since (MoveReceiver sets "gps_now"); otherwise a new GPS fix, saved with its time.
     * Null when GPS gives nothing in time (indoors, no background location); the caller then falls back to the system's last position.
     */
    private static double[] gpsFix(LocationManager lm, SharedPreferences p, boolean now) {
        boolean recent = System.currentTimeMillis() - p.getLong("gps_time", 0) < 120_000L;
        boolean force = (now && !recent) || p.getBoolean("gps_now", false);
        boolean fresh = p.contains("gps_lat") && System.currentTimeMillis() - p.getLong("gps_time", 0) < GPS_MAX_AGE;
        if (fresh && !force) {
            return new double[]{Double.parseDouble(p.getString("gps_lat", "0")), Double.parseDouble(p.getString("gps_lon", "0"))};
        }
        Location l = currentFix(lm, LocationManager.GPS_PROVIDER);
        if (l == null) return null;
        p.edit().remove("gps_now").putString("gps_lat", String.valueOf(l.getLatitude())).putString("gps_lon", String.valueOf(l.getLongitude()))
                .putLong("gps_time", System.currentTimeMillis()).apply();
        return new double[]{l.getLatitude(), l.getLongitude()};
    }

    /** A single fix from one provider, only when the system has nothing recent. Gives up after 20 seconds. */
    private static Location currentFix(LocationManager lm, String provider) {
        try {
            if (!lm.isProviderEnabled(provider)) return null;
            CountDownLatch done = new CountDownLatch(1);
            Location[] out = new Location[1];
            CancellationSignal cancel = new CancellationSignal();
            lm.getCurrentLocation(provider, cancel, Runnable::run, l -> {
                out[0] = l;
                done.countDown();
            });
            if (!done.await(20, TimeUnit.SECONDS)) cancel.cancel();
            return out[0];
        } catch (Exception e) {
            return null;
        }
    }

    /** Place name for the line under the temperature; looked up again only after moving more than 3 km. */
    private static String place(Context c, SharedPreferences p, double lat, double lon) {
        if (fixed(p)) return p.getString("fix_name", "");
        boolean precise = exact(c);
        if (p.contains("geo_lat") && p.getBoolean("geo_exact2", false) == precise) {
            float[] gap = new float[1];
            Location.distanceBetween(lat, lon, Double.parseDouble(p.getString("geo_lat", "0")), Double.parseDouble(p.getString("geo_lon", "0")), gap);
            if (gap[0] < (precise ? 300 : 3000)) return p.getString("geo_name", "");
        }
        String name = geocode(c, p, lat, lon, precise);
        if (name == null) return "";
        p.edit().putString("geo_lat", String.valueOf(lat)).putString("geo_lon", String.valueOf(lon)).putString("geo_name", name).putBoolean("geo_exact2", precise).apply();
        return name;
    }

    @SuppressWarnings("deprecation")
    private static String geocode(Context c, SharedPreferences p, double lat, double lon, boolean precise) {
        try {
            if (!Geocoder.isPresent()) return null;
            Geocoder g = new Geocoder(c, "vi".equals(p.getString("lang", "en")) ? new Locale("vi") : Locale.ENGLISH);
            List<Address> list = g.getFromLocation(lat, lon, 1);
            if (list == null || list.isEmpty()) return null;
            Address a = list.get(0);
            if (precise) {
                // One name only: ward, else district, else street, else any other name.
                String one = first(a.getSubLocality(), a.getSubAdminArea(), a.getThoroughfare(), a.getFeatureName(), a.getLocality(), a.getAdminArea());
                if (one != null) return one;
            }
            String second = first(a.getLocality(), a.getAdminArea());
            String main = first(a.getSubLocality(), a.getSubAdminArea(), a.getLocality(), a.getAdminArea());
            if (main == null) return null;
            return second != null && !second.equals(main) ? main + ", " + second : main;
        } catch (Exception e) {
            return null;
        }
    }

    private static String first(String... values) {
        for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim();
        return null;
    }

    /** City search for the fixed location option. Blocking; call from a background thread. */
    static List<Place> search(String name, String language) throws Exception {
        String url = "https://geocoding-api.open-meteo.com/v1/search?count=6&format=json&language=" + language
                + "&name=" + URLEncoder.encode(name, "UTF-8");
        JSONObject root = new JSONObject(get(url));
        List<Place> out = new ArrayList<>();
        JSONArray results = root.optJSONArray("results");
        if (results == null) return out;
        for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.getJSONObject(i);
            Place place = new Place();
            StringBuilder label = new StringBuilder(r.optString("name"));
            String admin = r.optString("admin1", "");
            String country = r.optString("country", "");
            if (!admin.isEmpty() && !admin.equals(r.optString("name"))) label.append(", ").append(admin);
            if (!country.isEmpty()) label.append(", ").append(country);
            place.name = label.toString();
            place.lat = r.getDouble("latitude");
            place.lon = r.getDouble("longitude");
            out.add(place);
        }
        return out;
    }

    private static String get(String address) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(address).openConnection();
        conn.setConnectTimeout(15_000);
        conn.setReadTimeout(20_000);
        try {
            if (conn.getResponseCode() != 200) throw new Exception("HTTP " + conn.getResponseCode());
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = conn.getInputStream()) {
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
            }
            return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }
}
