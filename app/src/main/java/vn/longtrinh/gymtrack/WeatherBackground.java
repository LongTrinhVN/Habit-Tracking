package vn.longtrinh.gymtrack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.os.PowerManager;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import java.util.Random;

/**
 * A sky that moves: sun or moon with stars, drifting clouds, rain, snow and lightning, picked by the weather kind.
 * It only animates while its window is visible and has focus, and not in battery saver.
 */
final class WeatherBackground extends View {
    // Sky colour by kind (clear, cloud, rain, thunder, snow, storm): {day, night}.
    private static final String[] KINDS = {"clear", "cloud", "rain", "thunder", "snow", "storm"};
    private static final int[][] SKY = {
            {0xFF2E78C7, 0xFF0F1B3D}, {0xFF5B6F85, 0xFF1E2735}, {0xFF3C4C61, 0xFF171F2C},
            {0xFF2B3345, 0xFF0F1420}, {0xFF7C93AB, 0xFF2A3547}, {0xFF20283A, 0xFF0C101A}};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final float density;
    private String kind;
    private boolean night;
    private int w, h;
    private float[] dropX, dropY, dropV, dropR, dropPhase;
    private float[] cloudX, cloudY, cloudS, cloudV;
    private float[] starX, starY, starPhase;
    private float flash, clock;
    private long last;
    private boolean focused = true;

    WeatherBackground(Context c, String kind, boolean night) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        this.kind = kind;
        this.night = night;
    }

    /** Wraps content in a rounded sky. */
    static FrameLayout wrap(Context c, View content, String kind, boolean night, float radiusDp) {
        FrameLayout root = new FrameLayout(c);
        root.addView(new WeatherBackground(c, kind, night), new FrameLayout.LayoutParams(-1, -1));
        root.addView(content, new FrameLayout.LayoutParams(-1, -2));
        float radius = radiusDp * c.getResources().getDisplayMetrics().density;
        root.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        root.setClipToOutline(true);
        return root;
    }

    private int index() {
        for (int i = 0; i < KINDS.length; i++) if (KINDS[i].equals(kind)) return i;
        return 1;
    }

    private float dp(float v) {
        return v * density;
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldW, int oldH) {
        super.onSizeChanged(width, height, oldW, oldH);
        w = width;
        h = height;
        build();
    }

    private void build() {
        int drops = kind.equals("rain") ? 55 : kind.equals("thunder") ? 75 : kind.equals("storm") ? 120 : kind.equals("snow") ? 50 : 0;
        dropX = new float[drops];
        dropY = new float[drops];
        dropV = new float[drops];
        dropR = new float[drops];
        dropPhase = new float[drops];
        for (int i = 0; i < drops; i++) {
            dropX[i] = rnd.nextFloat() * w;
            dropY[i] = rnd.nextFloat() * h;
            boolean snow = kind.equals("snow");
            dropV[i] = snow ? dp(36 + rnd.nextFloat() * 60) : dp(360 + rnd.nextFloat() * 300);
            dropR[i] = snow ? dp(1 + rnd.nextFloat() * 2.5f) : dp(1.1f);
            dropPhase[i] = rnd.nextFloat() * 6.28f;
        }
        int clouds = kind.equals("clear") ? 0 : kind.equals("cloud") ? 4 : 3;
        cloudX = new float[clouds];
        cloudY = new float[clouds];
        cloudS = new float[clouds];
        cloudV = new float[clouds];
        for (int i = 0; i < clouds; i++) {
            cloudX[i] = rnd.nextFloat() * w;
            cloudY[i] = dp(10 + rnd.nextFloat() * 50);
            cloudS[i] = dp(0.8f + rnd.nextFloat() * 0.8f);
            cloudV[i] = dp(9 + rnd.nextFloat() * 12);
        }
        int stars = kind.equals("clear") && night ? 30 : 0;
        starX = new float[stars];
        starY = new float[stars];
        starPhase = new float[stars];
        for (int i = 0; i < stars; i++) {
            starX[i] = rnd.nextFloat() * w;
            starY[i] = rnd.nextFloat() * h * 0.7f;
            starPhase[i] = rnd.nextFloat() * 6.28f;
        }
    }

    private boolean animating() {
        if (!focused || !isShown() || w == 0) return false;
        PowerManager pm = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
        return pm == null || !pm.isPowerSaveMode();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        focused = hasFocus;
        last = 0;
        invalidate();
    }

    @Override
    protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        last = 0;
        invalidate();
    }

    private void cloud(Canvas c, float x, float y, float s, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawCircle(x, y, 18 * s, paint);
        c.drawCircle(x + 20 * s, y - 8 * s, 22 * s, paint);
        c.drawCircle(x + 44 * s, y, 18 * s, paint);
        c.drawCircle(x + 22 * s, y + 6 * s, 20 * s, paint);
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = System.nanoTime();
        float dt = last == 0 ? 0 : Math.min(0.05f, (now - last) / 1e9f);
        last = now;
        clock += dt;
        int sky = SKY[index()][night ? 1 : 0];
        c.drawColor(sky);
        boolean storm = kind.equals("storm"), thunder = kind.equals("thunder");

        if (kind.equals("clear")) {
            float cx = w - dp(60), cy = dp(54);
            if (!night) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(3));
                paint.setColor(0xFFFFD54A);
                c.save();
                c.translate(cx, cy);
                c.rotate((float) Math.toDegrees(clock * 0.4f));
                for (int i = 0; i < 12; i++) {
                    c.rotate(30);
                    c.drawLine(dp(30), 0, dp(40), 0, paint);
                }
                c.restore();
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy, dp(22), paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFF1F1E6);
                c.drawCircle(cx, cy, dp(18), paint);
                paint.setColor(sky);
                c.drawCircle(cx + dp(8), cy - dp(4), dp(16), paint);
                for (int i = 0; i < starX.length; i++) {
                    paint.setColor(0xFFFFFFFF);
                    paint.setAlpha((int) (255 * (0.4f + 0.5f * (float) Math.sin(clock * 2 + starPhase[i]))));
                    c.drawCircle(starX[i], starY[i], dp(1.3f), paint);
                }
                paint.setAlpha(255);
            }
        }

        int cloudColor = storm || thunder ? 0x8C141A28 : night ? 0x1FFFFFFF : 0x47FFFFFF;
        for (int i = 0; i < cloudX.length; i++) {
            cloudX[i] += cloudV[i] * dt;
            if (cloudX[i] > w + dp(60)) cloudX[i] = -dp(90);
            cloud(c, cloudX[i], cloudY[i], cloudS[i], cloudColor);
        }

        if (kind.equals("snow")) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xE6FFFFFF);
            for (int i = 0; i < dropX.length; i++) {
                dropY[i] += dropV[i] * dt;
                dropX[i] += (float) Math.sin(clock * 2 + dropPhase[i]) * dp(12) * dt;
                if (dropY[i] > h) {
                    dropY[i] = -dp(4);
                    dropX[i] = rnd.nextFloat() * w;
                }
                c.drawCircle(dropX[i], dropY[i], dropR[i], paint);
            }
        } else if (kind.equals("rain") || thunder || storm) {
            float slant = storm ? 0.6f : 0.15f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dropR.length > 0 ? dropR[0] * 1.4f : dp(1.5f));
            paint.setColor(0x99BED7FF);
            for (int i = 0; i < dropX.length; i++) {
                dropY[i] += dropV[i] * dt;
                dropX[i] -= dropV[i] * slant * dt;
                if (dropY[i] > h) {
                    dropY[i] = -dp(12);
                    dropX[i] = rnd.nextFloat() * (w + dp(80));
                }
                if (dropX[i] < 0) dropX[i] += w;
                c.drawLine(dropX[i], dropY[i], dropX[i] + slant * dp(10), dropY[i] - dp(10), paint);
            }
            if (thunder || storm) {
                if (dt > 0 && rnd.nextFloat() < (storm ? 0.7f : 0.35f) * dt) flash = 1;
                if (flash > 0.02f) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0xFFFFFFFF);
                    paint.setAlpha((int) (flash * 128));
                    c.drawRect(0, 0, w, h, paint);
                    paint.setAlpha(255);
                    flash -= dt * 3;
                }
            }
        }
        if (animating()) postInvalidateOnAnimation();
    }
}
