package vn.longtrinh.gymtrack;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;

/** Android calls this when the phone has moved far enough; it refreshes the weather for the new place. */
public class MoveReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        Location l = Build.VERSION.SDK_INT >= 33 ? i.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED, Location.class)
                : legacy(i);
        if (l == null || !Weather.exact(c)) return;
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        if (System.currentTimeMillis() - p.getLong("w_time", 0) < Weather.MOVE_GAP_MS) return;
        if (p.contains("w_lat")) {
            float[] gap = new float[1];
            Location.distanceBetween(l.getLatitude(), l.getLongitude(), Double.parseDouble(p.getString("w_lat", "0")),
                    Double.parseDouble(p.getString("w_lon", "0")), gap);
            if (gap[0] < Weather.MOVE_METERS) return;
        }
        // Moved far enough: the refresh below takes a new GPS fix instead of trusting the network position.
        p.edit().putString("last_lat", String.valueOf(l.getLatitude())).putString("last_lon", String.valueOf(l.getLongitude()))
                .putBoolean("gps_now", true).apply();
        PendingResult pending = goAsync();
        Context app = c.getApplicationContext();
        Weather.EXEC.execute(() -> {
            try {
                Weather.refresh(app);
                GymWidget.updateAll(app);
            } finally {
                pending.finish();
            }
        });
    }

    @SuppressWarnings("deprecation")
    private static Location legacy(Intent i) {
        return i.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED);
    }
}
