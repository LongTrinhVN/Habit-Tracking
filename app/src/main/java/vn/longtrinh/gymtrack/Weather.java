package vn.longtrinh.gymtrack;

import android.Manifest;
import android.content.Context;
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
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Current temperature and the rain chance for the next 3 hours, from Open-Meteo (no key needed).
 * The place comes from the approximate system location, or from a city the user picked.
 * Everything is cached in the settings so the widget and the app can draw without the network.
 */
final class Weather {
    /** One thread for all network work, so refreshes never overlap. */
    static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    /** Older than this and the widget greys the weather out. */
    static final long STALE = 3 * 3600_000L;

    static final class Data {
        boolean ok;
        int temp, code, pop = -1;
        long time;
        String place = "";
    }

    static final class Place {
        String name;
        double lat, lon;
    }

    static boolean hasLocation(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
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
        d.ok = p.contains("w_time");
        if (!d.ok) return d;
        d.temp = p.getInt("w_temp", 0);
        d.code = p.getInt("w_code", 0);
        d.pop = p.getInt("w_pop", -1);
        d.time = p.getLong("w_time", 0);
        d.place = p.getString("w_place", "");
        return d;
    }

    static String icon(int code) {
        if (code == 0) return "☀️";
        if (code == 1) return "🌤️";
        if (code == 2) return "⛅";
        if (code == 3) return "☁️";
        if (code == 45 || code == 48) return "🌫️";
        if (code >= 51 && code <= 57) return "🌦️";
        if (code >= 61 && code <= 67) return "🌧️";
        if (code >= 71 && code <= 77) return "❄️";
        if (code >= 80 && code <= 82) return "🌧️";
        if (code == 85 || code == 86) return "🌨️";
        if (code >= 95) return "⛈️";
        return "☁️";
    }

    static String popText(Store s, Data d) {
        if (d.pop < 0) return "";
        return s.t("Rain " + d.pop + "% (next 3h)", "Mưa " + d.pop + "% (3h tới)");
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
        String e = s.prefs.getString("w_error", "");
        if (e.equals("no_location"))
            return s.t("No location yet. Allow location, or choose a city in the menu.", "Chưa có vị trí. Hãy cho phép vị trí, hoặc chọn thành phố trong menu.");
        if (e.equals("network"))
            return s.t("Couldn't reach the weather service.", "Không kết nối được dịch vụ thời tiết.");
        return "";
    }

    /** Blocking. Call only from a background thread. Returns true when fresh data was stored. */
    static boolean refresh(Context c) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        double[] loc = locate(c, p);
        if (loc == null) {
            p.edit().putString("w_error", "no_location").apply();
            return false;
        }
        try {
            String url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f"
                    + "&current=temperature_2m,weather_code&hourly=precipitation_probability&timezone=auto&forecast_days=2", loc[0], loc[1]);
            JSONObject root = new JSONObject(get(url));
            JSONObject cur = root.getJSONObject("current");
            LocalDateTime now = LocalDateTime.parse(cur.getString("time"));
            JSONObject hourly = root.getJSONObject("hourly");
            JSONArray times = hourly.getJSONArray("time"), chance = hourly.getJSONArray("precipitation_probability");
            // The next three hourly slots after now; the rain chance shown is the highest of them.
            int pop = -1, seen = 0;
            for (int i = 0; i < times.length() && seen < 3; i++) {
                if (!LocalDateTime.parse(times.getString(i)).isAfter(now)) continue;
                seen++;
                if (!chance.isNull(i)) pop = Math.max(pop, (int) Math.round(chance.getDouble(i)));
            }
            String place = place(c, p, loc[0], loc[1]);
            p.edit().putInt("w_temp", (int) Math.round(cur.getDouble("temperature_2m")))
                    .putInt("w_code", cur.getInt("weather_code"))
                    .putInt("w_pop", pop)
                    .putLong("w_time", System.currentTimeMillis())
                    .putString("w_place", place)
                    .remove("w_error").apply();
            return true;
        } catch (Exception e) {
            p.edit().putString("w_error", "network").apply();
            return false;
        }
    }

    /** Fixed city if chosen; otherwise the freshest system location, then the last one we saved. */
    private static double[] locate(Context c, SharedPreferences p) {
        if (fixed(p)) {
            return new double[]{Double.parseDouble(p.getString("fix_lat", "0")), Double.parseDouble(p.getString("fix_lon", "0"))};
        }
        Location best = null;
        if (hasLocation(c)) {
            LocationManager lm = c.getSystemService(LocationManager.class);
            for (String provider : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER}) {
                try {
                    Location l = lm.getLastKnownLocation(provider);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                } catch (Exception ignored) {
                    // A provider can be missing, or refuse approximate-only access.
                }
            }
            boolean old = best == null || System.currentTimeMillis() - best.getTime() > 2 * 3600_000L;
            if (old && Build.VERSION.SDK_INT >= 30) {
                Location fresh = currentFix(lm);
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

    /** A single network-based fix, only when the system has nothing recent. Gives up after 20 seconds. */
    private static Location currentFix(LocationManager lm) {
        try {
            if (!lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return null;
            CountDownLatch done = new CountDownLatch(1);
            Location[] out = new Location[1];
            CancellationSignal cancel = new CancellationSignal();
            lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, cancel, Runnable::run, l -> {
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
        if (p.contains("geo_lat")) {
            float[] gap = new float[1];
            Location.distanceBetween(lat, lon, Double.parseDouble(p.getString("geo_lat", "0")), Double.parseDouble(p.getString("geo_lon", "0")), gap);
            if (gap[0] < 3000) return p.getString("geo_name", "");
        }
        String name = geocode(c, p, lat, lon);
        if (name == null) return "";
        p.edit().putString("geo_lat", String.valueOf(lat)).putString("geo_lon", String.valueOf(lon)).putString("geo_name", name).apply();
        return name;
    }

    @SuppressWarnings("deprecation")
    private static String geocode(Context c, SharedPreferences p, double lat, double lon) {
        try {
            if (!Geocoder.isPresent()) return null;
            Geocoder g = new Geocoder(c, "vi".equals(p.getString("lang", "en")) ? new Locale("vi") : Locale.ENGLISH);
            List<Address> list = g.getFromLocation(lat, lon, 1);
            if (list == null || list.isEmpty()) return null;
            Address a = list.get(0);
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
