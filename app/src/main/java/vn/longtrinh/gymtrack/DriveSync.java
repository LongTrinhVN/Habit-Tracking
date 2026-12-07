package vn.longtrinh.gymtrack;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Overwrites the backup file the user picked (for example on Google Drive). One way: phone to file. */
final class DriveSync {
    static final ExecutorService QUEUE = Executors.newSingleThreadExecutor();

    static void auto(Context c) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        if (p.getBoolean("auto_sync", false)) QUEUE.execute(() -> write(c));
    }

    /** Runs on QUEUE. Returns false and records the reason if nothing was written. */
    static boolean write(Context c) {
        Store s = new Store(c);
        String uri = s.prefs.getString("backup_uri", null);
        if (uri == null) return false;
        // Never replace a good backup with an empty one.
        if (s.habits().isEmpty()) return false;
        try (OutputStream out = c.getContentResolver().openOutputStream(Uri.parse(uri), "wt")) {
            out.write(s.exportCompact(null).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            s.prefs.edit().putString("backup_error", String.valueOf(e.getMessage())).apply();
            return false;
        }
        s.prefs.edit()
                .putString("backup_time", LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")))
                .remove("backup_error").apply();
        return true;
    }
}
