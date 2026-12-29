package vn.longtrinh.gymtrack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/**
 * The sun's path over the horizon: a dashed arc from sunrise to sunset, the part already travelled in gold,
 * the sun (or moon at night) on it, and the daylight left written under the arc. Drawn over a sky, no background of its own.
 */
final class SunPathView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float density;
    private final long now, sunrise, sunset;
    private final String riseText, setText, caption;

    SunPathView(Context c, long now, long sunrise, long sunset, String riseText, String setText, String caption) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        this.now = now;
        this.sunrise = sunrise;
        this.sunset = sunset;
        this.riseText = riseText;
        this.setText = setText;
        this.caption = caption;
    }

    /** "Daylight left 6h 02m" by day, "Sunrise in 5h 10m" at night. */
    static String caption(long now, long sunrise, long sunset, boolean vi) {
        boolean day = now >= sunrise && now <= sunset;
        long secs = day ? sunset - now : (now < sunrise ? sunrise - now : sunrise + 86400 - now);
        long m = Math.max(0, secs / 60);
        String t = (m / 60) + "h " + (m % 60 < 10 ? "0" : "") + (m % 60) + "m";
        if (day) return vi ? "Còn " + t + " nắng" : "Daylight left " + t;
        return vi ? "Mặt trời mọc sau " + t : "Sunrise in " + t;
    }

    private float dp(float v) {
        return v * density;
    }

    private float px(float cx, float rx, float t) {
        return cx - rx * (float) Math.cos(Math.PI * t);
    }

    private float py(float hy, float ry, float t) {
        return hy - ry * (float) Math.sin(Math.PI * t);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || sunset <= sunrise) return;
        boolean noText = riseText.isEmpty() && setText.isEmpty() && caption.isEmpty();
        boolean mini = !noText && w < dp(160);
        float band = noText ? dp(6) : dp(mini ? 15 : 22);
        float hy = h - band;
        float cx = w / 2f, rx = w / 2f - dp(noText ? 8 : mini ? 10 : 14), ry = hy - dp(noText ? 8 : mini ? 6 : 10);
        if (ry <= 0 || rx <= 0) return;
        boolean day = now >= sunrise && now <= sunset;
        float prog = day ? (float) (now - sunrise) / (sunset - sunrise) : 0f;

        // dashed full arc
        path.reset();
        for (int i = 0; i <= 48; i++) {
            float t = i / 48f;
            if (i == 0) path.moveTo(px(cx, rx, t), py(hy, ry, t));
            else path.lineTo(px(cx, rx, t), py(hy, ry, t));
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(dp(1.6f));
        p.setColor(0x66FFFFFF);
        p.setPathEffect(new DashPathEffect(new float[]{dp(4), dp(4)}, 0));
        c.drawPath(path, p);
        p.setPathEffect(null);

        // travelled part in gold
        if (day && prog > 0f) {
            path.reset();
            int steps = Math.max(2, (int) (48 * prog));
            for (int i = 0; i <= steps; i++) {
                float t = prog * i / steps;
                if (i == 0) path.moveTo(px(cx, rx, t), py(hy, ry, t));
                else path.lineTo(px(cx, rx, t), py(hy, ry, t));
            }
            p.setStrokeWidth(dp(noText ? 2.5f : 3));
            p.setColor(0xFFFDE68A);
            c.drawPath(path, p);
        }

        // horizon band (only when text sits inside)
        if (!noText) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x73081028);
            c.drawRect(0, hy, w, h, p);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1));
        p.setColor(0x8CFFFFFF);
        c.drawLine(0, hy, w, hy, p);

        // sun, or moon waiting at the end of the arc
        float t = day ? prog : (now < sunrise ? 0f : 1f);
        float sx = px(cx, rx, t), sy = day ? py(hy, ry, t) : hy;
        float glow = dp(noText ? 12 : mini ? 13 : 20);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(sx, sy, glow, day ? new int[]{0xF2FFF0AA, 0x00FFDC78} : new int[]{0xB3DCE6FF, 0x00DCE6FF},
                null, Shader.TileMode.CLAMP));
        c.drawCircle(sx, sy, glow, p);
        p.setShader(null);
        p.setColor(day ? 0xFFFFF3B0 : 0xFFE8EEFC);
        c.drawCircle(sx, sy, dp(noText ? 4.5f : mini ? 4 : 6), p);

        if (noText) return;

        // texts in the horizon band
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.setTextSize(dp(mini ? 10 : 12));
        float base = h - dp(mini ? 3 : 6);
        p.setTextAlign(Paint.Align.LEFT);
        p.setColor(0xFFFDE68A);
        c.drawText(riseText, dp(mini ? 2 : 8), base, p);
        p.setTextAlign(Paint.Align.RIGHT);
        p.setColor(0xFFFDBA74);
        c.drawText(setText, w - dp(mini ? 2 : 8), base, p);
        if (!caption.isEmpty()) {
            p.setTextAlign(Paint.Align.CENTER);
            p.setColor(0xFFFFFFFF);
            c.drawText(caption, cx, base, p);
        }
    }
}
