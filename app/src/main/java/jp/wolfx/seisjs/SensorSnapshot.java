package jp.wolfx.seisjs;

public final class SensorSnapshot {
    public final long timestampNanos;
    public final float linearX;
    public final float linearY;
    public final float linearZ;
    public final float gravityX;
    public final float gravityY;
    public final float gravityZ;
    public final float alpha;
    public final float beta;
    public final float gamma;
    public final boolean absolute;

    public SensorSnapshot(
            long timestampNanos,
            float linearX,
            float linearY,
            float linearZ,
            float gravityX,
            float gravityY,
            float gravityZ,
            float alpha,
            float beta,
            float gamma,
            boolean absolute) {
        this.timestampNanos = timestampNanos;
        this.linearX = linearX;
        this.linearY = linearY;
        this.linearZ = linearZ;
        this.gravityX = gravityX;
        this.gravityY = gravityY;
        this.gravityZ = gravityZ;
        this.alpha = alpha;
        this.beta = beta;
        this.gamma = gamma;
        this.absolute = absolute;
    }

    public static SensorSnapshot empty() {
        return new SensorSnapshot(
                0L,
                0f, 0f, 0f,
                0f, 0f, 0f,
                Float.NaN, Float.NaN, Float.NaN,
                false);
    }
}
