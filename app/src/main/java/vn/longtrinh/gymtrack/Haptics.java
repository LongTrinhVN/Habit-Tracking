package vn.longtrinh.gymtrack;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;

final class Haptics {
    /**
     * Short buzz after a tick. From the widget the app is in the background, and Android only lets
     * notification-type vibrations through from there, so it is sent as one.
     */
    static void tick(Context c, boolean fromWidget) {
        Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        if (v == null || !v.hasVibrator()) return;
        VibrationEffect effect = VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE);
        if (fromWidget) {
            v.vibrate(effect, new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build());
        } else {
            v.vibrate(effect);
        }
    }
}
