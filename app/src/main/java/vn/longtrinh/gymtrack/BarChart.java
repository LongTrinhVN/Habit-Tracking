package vn.longtrinh.gymtrack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

final class BarChart extends View {
    private final String[] labels;
    private final int[] values;
    private final int color;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    BarChart(Context c, String[] labels, int[] values, int color) {
        super(c);
        this.labels = labels;
        this.values = values;
        this.color = color;
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < values.length; i++) text.append(labels[i]).append(": ").append(values[i]).append(", ");
        setContentDescription(text);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        int max = 1;
        for (int v : values) max = Math.max(max, v);
        float slot = (float) getWidth() / values.length;
        float bar = Math.min(slot * 0.65f, 48 * d);
        float base = getHeight() - 18 * d;
        float space = base - 20 * d;
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(11 * d);
        for (int i = 0; i < values.length; i++) {
            float x = slot * i + slot / 2;
            float top = base - space * values[i] / max;
            p.setColor(color);
            canvas.drawRoundRect(x - bar / 2, top, x + bar / 2, base, 4 * d, 4 * d, p);
            p.setColor(0xFFF3F4F6);
            if (values[i] > 0) canvas.drawText(String.valueOf(values[i]), x, top - 4 * d, p);
            p.setColor(0xFF9CA3AF);
            canvas.drawText(labels[i], x, getHeight() - 4 * d, p);
        }
    }
}
