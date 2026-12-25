package jp.wolfx.seisjs;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import java.util.Locale;

public final class MetricsPanelView extends View {
    private static final int BACKGROUND = Color.rgb(255, 255, 255);
    private static final int MUTED_SURFACE = Color.rgb(233, 237, 241);
    private static final int TEXT = Color.rgb(17, 24, 32);
    private static final int MUTED = Color.rgb(100, 112, 125);
    private static final int BORDER = Color.rgb(185, 194, 203);
    private static final int[] JMA_COLORS = {
            0xff2a2a2c, 0xff6b7878, 0xff1e6ee6, 0xff32b464,
            0xffffe05d, 0xffffaa13, 0xffef700f, 0xffe60000,
            0xffa00000, 0xff5d0090};
    private static final int[] INTENSITY_COLORS = {
            0xff000000, 0xff2c93ff, 0xff2d3bd2, 0xff13cf9e,
            0xff25d100, 0xff34fcfc, 0xfffda000, 0xfffd6500,
            0xff8800ff, 0xffaf00ff, 0xfff900ff, 0xfffe0f29,
            0xff7a0315};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private MetricsState state = MetricsState.empty(0L);

    public MetricsPanelView(Context context) {
        super(context);
        setBackgroundColor(BACKGROUND);
        setMinimumHeight(500);
    }

    public void setState(MetricsState state) {
        if (state != null) {
            this.state = state;
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(width, dp(520));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int padding = dp(10);
        float rowHeight = dp(38);
        float gap = dp(6);
        String[] labels = {"X", "Y", "Z", "PGA", "PGV", "PGD", "LPGM", "Sva30"};
        String[] values = {
                String.format(Locale.US, "%.2f cm/s²", state.x * 100.0),
                String.format(Locale.US, "%.2f cm/s²", state.y * 100.0),
                String.format(Locale.US, "%.2f cm/s²", state.z * 100.0),
                String.format(Locale.US, "%.2f", state.current.pga),
                String.format(Locale.US, "%.3f", state.current.pgv),
                String.format(Locale.US, "%.3f", state.current.pgd),
                state.current.lpgm + " · 最大 " + state.maximum.lpgm,
                String.format(Locale.US, "%.3f · 最大 %.3f", state.current.sva30, state.maximum.sva30)};
        float top = padding;
        for (int i = 0; i < labels.length; i++) {
            drawRow(canvas, padding, top, width - padding, rowHeight, labels[i], values[i], i);
            top += rowHeight + gap;
        }
        top += dp(4);
        float cardGap = dp(6);
        float cardWidth = (width - padding * 2 - cardGap * 3) / 4f;
        String[] cardLabels = {"实时震度", "最大震度", "实时烈度", "最大烈度"};
        String[] cardValues = {
                jmaLabel(state.current.jmaIntensity),
                jmaLabel(state.maximum.jmaIntensity),
                intensityLabel(state.current.cnIntensity),
                intensityLabel(state.maximum.cnIntensity)};
        int[] cardColors = {
                jmaColor(state.current.jmaIntensity),
                jmaColor(state.maximum.jmaIntensity),
                intensityColor(state.current.cnIntensity),
                intensityColor(state.maximum.cnIntensity)};
        for (int i = 0; i < 4; i++) {
            float left = padding + i * (cardWidth + cardGap);
            drawCard(canvas, left, top, cardWidth, dp(112), cardLabels[i], cardValues[i], cardColors[i]);
        }
    }

    private void drawRow(Canvas canvas, float left, float top, float right, float height,
            String label, String value, int index) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(MUTED_SURFACE);
        canvas.drawRoundRect(new RectF(left, top, right, top + height), dp(7), dp(7), paint);
        paint.setColor(TEXT);
        paint.setTextSize(dp(18));
        paint.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE,
                android.graphics.Typeface.BOLD));
        canvas.drawText(label + ": " + value, left + dp(12), top + dp(25), paint);
        paint.setTypeface(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(BORDER);
        canvas.drawRoundRect(new RectF(left, top, right, top + height), dp(7), dp(7), paint);
    }

    private void drawCard(Canvas canvas, float left, float top, float width, float height,
            String label, String value, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(MUTED);
        paint.setTextSize(dp(12));
        paint.setTypeface(null);
        float labelWidth = paint.measureText(label);
        canvas.drawText(label, left + (width - labelWidth) / 2f, top + dp(16), paint);
        paint.setColor(color);
        canvas.drawRoundRect(new RectF(left, top + dp(25), left + width, top + height),
                dp(8), dp(8), paint);
        paint.setColor(Color.WHITE);
        paint.setTextSize(dp(26));
        paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        float valueWidth = paint.measureText(value);
        canvas.drawText(value, left + (width - valueWidth) / 2f, top + dp(25) + dp(52), paint);
        paint.setTypeface(null);
    }

    private int jmaColor(double value) {
        if (!Double.isFinite(value) || value < 0.0) return MUTED;
        int index = value >= 6.5 ? 9 : value >= 6.0 ? 8 : value >= 5.5 ? 7
                : value >= 5.0 ? 6 : value >= 4.5 ? 5 : value >= 3.5 ? 4
                : value >= 2.5 ? 3 : value >= 1.5 ? 2 : value >= 0.5 ? 1 : 0;
        return JMA_COLORS[index];
    }

    private int intensityColor(double value) {
        if (!Double.isFinite(value)) return MUTED;
        int index = Math.max(0, Math.min(INTENSITY_COLORS.length - 1, (int) Math.round(value)));
        return INTENSITY_COLORS[index];
    }

    private String jmaLabel(double value) {
        if (!Double.isFinite(value) || value < 0.0) return "-";
        if (value < 0.5) return "0";
        if (value < 1.5) return "1";
        if (value < 2.5) return "2";
        if (value < 3.5) return "3";
        if (value < 4.5) return "4";
        if (value < 5.0) return "5弱";
        if (value < 5.5) return "5強";
        if (value < 6.0) return "6弱";
        if (value < 6.5) return "6強";
        return "7";
    }

    private String intensityLabel(double value) {
        return Double.isFinite(value) ? String.valueOf(Math.round(value * 10.0) / 10.0) : "-";
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
