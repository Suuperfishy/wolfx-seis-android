package jp.wolfx.seisjs;

public final class SensorSample {
    public final long timestampNanos;
    public final double xGal;
    public final double yGal;
    public final double zGal;
    public final double gravityX;
    public final double gravityY;
    public final double gravityZ;

    public SensorSample(
            long timestampNanos,
            double xGal,
            double yGal,
            double zGal,
            double gravityX,
            double gravityY,
            double gravityZ) {
        this.timestampNanos = timestampNanos;
        this.xGal = xGal;
        this.yGal = yGal;
        this.zGal = zGal;
        this.gravityX = gravityX;
        this.gravityY = gravityY;
        this.gravityZ = gravityZ;
    }
}
