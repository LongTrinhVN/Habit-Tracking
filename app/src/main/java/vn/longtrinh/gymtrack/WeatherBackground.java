package vn.longtrinh.gymtrack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.PowerManager;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import java.util.Random;

/**
 * A sky that moves: multi-stop sky gradient (with golden hour), glowing sun or moon,
 * twinkling stars with shooting star, layered parallax clouds, depth rain/snow with mist,
 * and branching lightning bolts.
 * It only animates while its window is visible and has focus, and not in battery saver.
 */
final class WeatherBackground extends View {
    private static final String[] KINDS = {"clear", "cloud", "rain", "thunder", "snow", "storm"};
    // Multi-stop sky palettes: {top, mid, bottom} for day and night.
    private static final int[][][] SKY_GRAD = {
            {{0xFF1D5EA8, 0xFF4A96D6, 0xFF9FD0F2}, {0xFF070D21, 0xFF13224A, 0xFF263D6E}}, // clear
            {{0xFF3A6FB0, 0xFF6C9DCB, 0xFFBBD3E8}, {0xFF121B28, 0xFF1F2B3D, 0xFF334459}}, // cloud
            {{0xFF1E2A3B, 0xFF33485E, 0xFF587185}, {0xFF0D1420, 0xFF182233, 0xFF28374D}}, // rain
            {{0xFF111624, 0xFF232D42, 0xFF3D4B63}, {0xFF080C16, 0xFF121A2B, 0xFF232D45}}, // thunder
            {{0xFF5A7696, 0xFF89A7C4, 0xFFCFE0F0}, {0xFF1A2538, 0xFF2A3B54, 0xFF4B607A}}, // snow
            {{0xFF0D1320, 0xFF1B2436, 0xFF2F3C52}, {0xFF060910, 0xFF0F1521, 0xFF1C2434}}  // storm
    };
    private static final int[] GOLDEN_SKY = {0xFF2B2D6E, 0xFFA14E6E, 0xFFF28B50, 0xFFFCD27F};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path boltPath = new Path();
    private final Path cloudPath = new Path();
    private final android.graphics.RectF cloudBase = new android.graphics.RectF();
    private final Random rnd = new Random();
    private final float density;
    private final String kind;
    private final boolean night;
    private final boolean golden;

    private int w, h;
    private Shader skyShader, mistShader;
    private float[] dropX, dropY, dropV, dropPhase;
    private int[] dropLayer;
    private float[] cloudX, cloudY, cloudS, cloudV;
    private boolean[] cloudBack;
    private float[] starX, starY, starR, starPhase;
    private float[] boltX, boltY;
    private int boltLen;
    private float shootX, shootY, shootT;
    private boolean shootActive;
    private float flash, clock;
    private long last;
    private boolean focused = true;

    WeatherBackground(Context c, String kind, boolean night) {
        this(c, kind, night, false);
    }

    WeatherBackground(Context c, String kind, boolean night, boolean golden) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        this.kind = kind == null ? "cloud" : kind;
        this.night = night;
        this.golden = golden && !night;
    }

    /** True within about 75 minutes of sunrise or sunset: the sky turns golden. */
    static boolean isGolden(long now, long sunrise, long sunset, boolean night) {
        return !night && sunrise > 0 && sunset > 0
                && (Math.abs(now - sunrise) < 4500L || Math.abs(now - sunset) < 4500L);
    }

    /** Wraps content in a rounded sky. */
    static FrameLayout wrap(Context c, View content, String kind, boolean night, float radiusDp) {
        return wrap(c, content, kind, night, false, radiusDp);
    }

    /** Wraps content in a rounded sky, with optional golden-hour palette. */
    static FrameLayout wrap(Context c, View content, String kind, boolean night, boolean golden, float radiusDp) {
        FrameLayout root = new FrameLayout(c);
        root.addView(new WeatherBackground(c, kind, night, golden), new FrameLayout.LayoutParams(-1, -1));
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
        if (w <= 0 || h <= 0) return;

        // Cached sky gradient shader
        if (golden && (kind.equals("clear") || kind.equals("cloud"))) {
            // golden hour
            skyShader = new LinearGradient(0, 0, 0, h, GOLDEN_SKY,
                    new float[]{0f, 0.45f, 0.80f, 1f}, Shader.TileMode.CLAMP);
        } else {
            int[] cols = SKY_GRAD[index()][night ? 1 : 0];
            skyShader = new LinearGradient(0, 0, 0, h, cols,
                    new float[]{0f, 0.58f, 1f}, Shader.TileMode.CLAMP);
        }
        mistShader = new LinearGradient(0, h * 0.60f, 0, h,
                new int[]{0x00DCEBFA, 0x36DCEBFA}, null, Shader.TileMode.CLAMP);

        // 3-layer precipitation
        boolean snow = kind.equals("snow");
        int drops = kind.equals("rain") ? 80 : kind.equals("thunder") ? 95 : kind.equals("storm") ? 135 : snow ? 60 : 0;
        dropX = new float[drops];
        dropY = new float[drops];
        dropV = new float[drops];
        dropPhase = new float[drops];
        dropLayer = new int[drops];
        for (int i = 0; i < drops; i++) {
            int layer = i % 3;
            dropLayer[i] = layer;
            dropX[i] = rnd.nextFloat() * w;
            dropY[i] = rnd.nextFloat() * h;
            if (snow) {
                dropV[i] = dp((22 + layer * 16) + rnd.nextFloat() * 14);
            } else {
                dropV[i] = dp((260 + layer * 170) + rnd.nextFloat() * 90);
            }
            dropPhase[i] = rnd.nextFloat() * 6.283f;
        }

        // 2-layer parallax clouds (subtle soft clouds even on clear day)
        int clouds = kind.equals("clear") ? (night ? 0 : 2) : kind.equals("cloud") ? 6 : 5;
        cloudX = new float[clouds];
        cloudY = new float[clouds];
        cloudS = new float[clouds];
        cloudV = new float[clouds];
        cloudBack = new boolean[clouds];
        for (int i = 0; i < clouds; i++) {
            boolean back = i < (clouds + 1) / 2;
            cloudBack[i] = back;
            cloudX[i] = rnd.nextFloat() * (w + dp(100)) - dp(50);
            cloudY[i] = dp((back ? 24 : 14) + rnd.nextFloat() * 44);
            cloudS[i] = dp((back ? 0.65f : 0.90f) + rnd.nextFloat() * 0.45f);
            cloudV[i] = dp((back ? 5f : 11f) + rnd.nextFloat() * 6f);
        }

        // Multi-size twinkling stars
        int stars = kind.equals("clear") && night ? 42 : 0;
        starX = new float[stars];
        starY = new float[stars];
        starR = new float[stars];
        starPhase = new float[stars];
        for (int i = 0; i < stars; i++) {
            starX[i] = rnd.nextFloat() * w;
            starY[i] = rnd.nextFloat() * h * 0.68f;
            starR[i] = dp(0.7f + rnd.nextFloat() * 1.3f);
            starPhase[i] = rnd.nextFloat() * 6.283f;
        }

        boltX = new float[24];
        boltY = new float[24];
        boltLen = 0;
    }

    private void generateBolt() {
        boltLen = 0;
        float bx = w * (0.25f + rnd.nextFloat() * 0.50f);
        float by = 0;
        boltX[boltLen] = bx;
        boltY[boltLen] = by;
        boltLen++;
        while (by < h * 0.72f && boltLen < boltX.length) {
            bx += (rnd.nextFloat() - 0.5f) * dp(32);
            by += dp(16 + rnd.nextFloat() * 18);
            boltX[boltLen] = bx;
            boltY[boltLen] = by;
            boltLen++;
        }
        boltPath.reset();
        boltPath.moveTo(boltX[0], boltY[0]);
        for (int i = 1; i < boltLen; i++) boltPath.lineTo(boltX[i], boltY[i]);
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

    private void drawCloud(Canvas c, float x, float y, float s, boolean back) {
        int col;
        boolean dark = kind.equals("rain") || kind.equals("thunder") || kind.equals("storm");
        if (dark) col = back ? 0x448296AF : 0x88202B3A;
        else if (golden) col = back ? 0x50FFD8B0 : 0x66FFE6C8;
        else if (night) col = back ? 0x2A9AB2D4 : 0x38B8CCE8;
        else col = back ? 0x50FFFFFF : 0x75FFFFFF;
        // One path, one fill: overlapping circles no longer show seams, and a flat base gives a proper cloud shape.
        cloudPath.reset();
        cloudPath.addCircle(x + 14 * s, y - 2 * s, 12 * s, Path.Direction.CW);
        cloudPath.addCircle(x + 28 * s, y - 10 * s, 16 * s, Path.Direction.CW);
        cloudPath.addCircle(x + 44 * s, y - 3 * s, 12 * s, Path.Direction.CW);
        cloudBase.set(x, y - 2 * s, x + 58 * s, y + 10 * s);
        cloudPath.addRoundRect(cloudBase, 6 * s, 6 * s, Path.Direction.CW);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(col);
        c.drawPath(cloudPath, paint);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (w <= 0 || h <= 0) return;
        long now = System.nanoTime();
        float dt = last == 0 ? 0 : Math.min(0.05f, (now - last) / 1e9f);
        last = now;
        clock += dt;

        // 1. Multi-stop sky gradient
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(skyShader);
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        boolean storm = kind.equals("storm"), thunder = kind.equals("thunder");

        // 2. Glowing Sun / Moon + stars & shooting star
        if (kind.equals("clear")) {
            float cx = golden ? w * 0.72f : w - dp(58);
            float cy = golden ? h * 0.48f : dp(50);
            if (!night) {
                float pulse = 1f + 0.06f * (float) Math.sin(clock * 1.4f);
                float haloR = dp(86) * pulse;
                int[] haloCols = golden
                        ? new int[]{0xF2FFEBA0, 0x73FFA550, 0x00FF783C}
                        : new int[]{0xF2FFF4BE, 0x62FFD666, 0x00FFD666};
                paint.setShader(new RadialGradient(cx, cy, haloR, haloCols,
                        new float[]{0f, 0.30f, 1f}, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, haloR, paint);
                paint.setShader(null);
                paint.setColor(golden ? 0xFFFFE8A3 : 0xFFFFF6CC);
                c.drawCircle(cx, cy, dp(golden ? 21 : 18), paint);
            } else {
                // Twinkling multi-size stars
                for (int i = 0; i < starX.length; i++) {
                    float a = 0.25f + 0.70f * Math.abs((float) Math.sin(clock * (1.1f + starR[i] / dp(2)) + starPhase[i]));
                    paint.setColor(0xFFFFFBE6);
                    paint.setAlpha((int) (255 * a));
                    c.drawCircle(starX[i], starY[i], starR[i], paint);
                }
                paint.setAlpha(255);

                // Occasional shooting star
                if (!shootActive && dt > 0 && rnd.nextFloat() < 0.22f * dt) {
                    shootActive = true;
                    shootX = w * (0.12f + rnd.nextFloat() * 0.40f);
                    shootY = h * (0.08f + rnd.nextFloat() * 0.24f);
                    shootT = 0;
                }
                if (shootActive) {
                    shootX += dp(200) * dt;
                    shootY += dp(76) * dt;
                    shootT += dt;
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(1.6f));
                    paint.setShader(new LinearGradient(shootX, shootY, shootX - dp(40), shootY - dp(15),
                            0xF2FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                    c.drawLine(shootX, shootY, shootX - dp(40), shootY - dp(15), paint);
                    paint.setShader(null);
                    paint.setStyle(Paint.Style.FILL);
                    if (shootT > 0.7f || shootX > w + dp(50)) shootActive = false;
                }

                // Soft moon halo + crescent
                float haloR = dp(58);
                paint.setShader(new RadialGradient(cx, cy, haloR,
                        new int[]{0x73E6EEFF, 0x00C8DCFF}, null, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, haloR, paint);
                paint.setShader(null);
                paint.setColor(0xFFF4F6EA);
                c.drawCircle(cx, cy, dp(16), paint);
                paint.setColor(0xFF0B1633);
                c.drawCircle(cx + dp(7), cy - dp(4), dp(14), paint);
            }
        }

        // 3. Back clouds
        for (int i = 0; i < cloudX.length; i++) {
            if (!cloudBack[i]) continue;
            cloudX[i] += cloudV[i] * dt;
            if (cloudX[i] > w + dp(70)) cloudX[i] = -dp(95);
            drawCloud(c, cloudX[i], cloudY[i], cloudS[i], true);
        }

        // 4. Precipitation & lightning
        if (kind.equals("snow")) {
            for (int i = 0; i < dropX.length; i++) {
                int layer = dropLayer[i];
                dropY[i] += dropV[i] * dt;
                dropX[i] += (float) Math.sin(clock * 1.8f + dropPhase[i]) * dp(10 + layer * 4) * dt;
                if (dropY[i] > h + dp(6)) {
                    dropY[i] = -dp(6);
                    dropX[i] = rnd.nextFloat() * w;
                }
                float rad = dp(1.8f + layer * 1.3f);
                int centerAlpha = layer == 0 ? 0x5CEFFFFF : layer == 1 ? 0xA6FFFFFF : 0xEBFFFFFF;
                paint.setShader(new RadialGradient(dropX[i], dropY[i], rad,
                        new int[]{centerAlpha, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
                c.drawCircle(dropX[i], dropY[i], rad, paint);
            }
            paint.setShader(null);
        } else if (kind.equals("rain") || thunder || storm) {
            float slant = storm ? 0.50f : thunder ? 0.30f : 0.14f;
            paint.setStyle(Paint.Style.STROKE);
            for (int i = 0; i < dropX.length; i++) {
                int layer = dropLayer[i];
                dropY[i] += dropV[i] * dt;
                dropX[i] -= dropV[i] * slant * dt;
                if (dropY[i] > h + dp(18)) {
                    dropY[i] = -dp(18);
                    dropX[i] = rnd.nextFloat() * (w + dp(90));
                }
                if (dropX[i] < -dp(10)) dropX[i] += w + dp(20);
                float len = dp(8 + layer * 5);
                paint.setStrokeWidth(dp(0.8f + layer * 0.45f));
                paint.setColor(0xFFD2E8FF);
                paint.setAlpha(layer == 0 ? 58 : layer == 1 ? 110 : 184);
                c.drawLine(dropX[i], dropY[i], dropX[i] + slant * len, dropY[i] - len, paint);
            }
            paint.setAlpha(255);
            paint.setStyle(Paint.Style.FILL);

            // Soft mist haze along bottom edge
            paint.setShader(mistShader);
            c.drawRect(0, h * 0.60f, w, h, paint);
            paint.setShader(null);

            // Branching jagged lightning bolt + ambient glow
            if (thunder || storm) {
                if (dt > 0 && rnd.nextFloat() < (storm ? 0.65f : 0.38f) * dt) {
                    flash = 1f;
                    generateBolt();
                }
                if (flash > 0.03f) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(0xFFD7E6FF);
                    paint.setAlpha((int) (flash * 56));
                    c.drawRect(0, 0, w, h, paint);
                    if (boltLen > 1) {
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeCap(Paint.Cap.ROUND);
                        paint.setStrokeJoin(Paint.Join.ROUND);
                        paint.setColor(0xFFAAD2FF);
                        paint.setStrokeWidth(dp(5.5f));
                        paint.setAlpha((int) (flash * 155));
                        c.drawPath(boltPath, paint);
                        paint.setColor(0xFFFFFFFF);
                        paint.setStrokeWidth(dp(1.8f));
                        paint.setAlpha((int) (flash * 255));
                        c.drawPath(boltPath, paint);
                    }
                    paint.setAlpha(255);
                    paint.setStyle(Paint.Style.FILL);
                    flash -= dt * 2.6f;
                }
            }
        }

        // 5. Front clouds (drawn above back clouds for parallax depth)
        for (int i = 0; i < cloudX.length; i++) {
            if (cloudBack[i]) continue;
            cloudX[i] += cloudV[i] * dt;
            if (cloudX[i] > w + dp(70)) cloudX[i] = -dp(95);
            drawCloud(c, cloudX[i], cloudY[i], cloudS[i], false);
        }

        if (animating()) postInvalidateOnAnimation();
    }
}
