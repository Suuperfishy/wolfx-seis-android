package jp.wolfx.seisjs;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import java.util.Locale;

public final class CalibrationView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private SensorSnapshot sensor = SensorSnapshot.empty();
    private boolean horizontal;
    private float headingError;
    private long updatedAt;

    public CalibrationView(Context context) {
        super(context);
        setMinimumHeight(470);
    }

    public void setSensor(SensorSnapshot sensor, boolean horizontal, float headingError) {
        this.sensor = sensor == null ? SensorSnapshot.empty() : sensor;
        this.horizontal = horizontal;
        this.headingError = headingError;
        updatedAt = System.currentTimeMillis();
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(470));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int width = getWidth();
        int centerX = width / 2;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(32, 38, 44));
        canvas.drawColor(Color.rgb(32, 38, 44));
        paint.setColor(Color.WHITE);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(17));
        canvas.drawText("目标：设备完全水平、机头朝正北", centerX, dp(28), paint);

        float circleRadius = dp(75);
        float circleY = dp(125);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(Color.WHITE);
        canvas.drawCircle(centerX, circleY, circleRadius, paint);
        canvas.drawLine(centerX, circleY - circleRadius, centerX, circleY + circleRadius, paint);
        canvas.drawLine(centerX - circleRadius, circleY, centerX + circleRadius, circleY, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(dp(14));
        canvas.drawText("北", centerX, circleY - circleRadius - dp(10), paint);
        canvas.drawText("重力球", centerX, circleY + circleRadius + dp(24), paint);

        float gravityX = sensor.gravityX;
        float gravityY = sensor.gravityY;
        float gravityZ = sensor.gravityZ;
        float gravityNorm = (float) Math.sqrt(gravityX * gravityX + gravityY * gravityY + gravityZ * gravityZ);
        float ballX = centerX;
        float ballY = circleY;
        if (Float.isFinite(gravityNorm) && gravityNorm > 0.01f) {
            ballX += Math.max(-circleRadius + dp(8), Math.min(circleRadius - dp(8), gravityX / gravityNorm * circleRadius));
            ballY += Math.max(-circleRadius + dp(8), Math.min(circleRadius - dp(8), -gravityY / gravityNorm * circleRadius));
        }
        paint.setColor(horizontal ? Color.rgb(54, 191, 99) : Color.rgb(79, 170, 240));
        canvas.drawCircle(ballX, ballY, dp(10), paint);

        float compassY = dp(315);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(centerX, compassY, dp(60), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(dp(13));
        canvas.drawText("N", centerX, compassY - dp(66), paint);
        canvas.drawText("指北针", centerX, compassY + dp(88), paint);
        float alpha = sensor.alpha;
        if (Float.isFinite(alpha)) {
            double angle = Math.toRadians(alpha - 90.0);
            float tipX = centerX + (float) Math.cos(angle) * dp(50);
            float tipY = compassY + (float) Math.sin(angle) * dp(50);
            paint.setColor(Color.rgb(224, 63, 70));
            canvas.drawLine(centerX, compassY, tipX, tipY, paint);
            canvas.drawCircle(tipX, tipY, dp(6), paint);
        }
        paint.setColor(Color.WHITE);
        paint.setTextSize(dp(14));
        String state = horizontal ? "水平状态：已稳定" : "水平状态：请保持水平静止";
        canvas.drawText(state, centerX, dp(410), paint);
        String heading = Float.isFinite(alpha)
                ? String.format(Locale.US, "当前方位：%.1f°，偏差：%.1f°", alpha, headingError)
                : "当前方位：等待指南针数据";
        canvas.drawText(heading, centerX, dp(438), paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
