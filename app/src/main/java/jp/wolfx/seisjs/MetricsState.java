package jp.wolfx.seisjs;

import java.util.Arrays;

public final class MetricsState {
    public final double x;
    public final double y;
    public final double z;
    public final SeisMetrics current;
    public final SeisMetrics maximum;
    public final long updatedAtMillis;

    public MetricsState(
            double x,
            double y,
            double z,
            SeisMetrics current,
            SeisMetrics maximum,
            long updatedAtMillis) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.current = copy(current);
        this.maximum = copy(maximum);
        this.updatedAtMillis = updatedAtMillis;
    }

    public static MetricsState empty(long now) {
        SeisMetrics empty = SeisMetrics.empty();
        return new MetricsState(0.0, 0.0, 0.0, empty, empty, now);
    }

    private static SeisMetrics copy(SeisMetrics source) {
        if (source == null) {
            return SeisMetrics.empty();
        }
        return new SeisMetrics(
                Arrays.copyOf(source.pgaAxes, 3),
                Arrays.copyOf(source.pgvAxes, 3),
                Arrays.copyOf(source.pgdAxes, 3),
                source.pga,
                source.pgv,
                source.pgd,
                source.jmaIntensity,
                source.cnIntensity,
                source.lpgm,
                source.sva30);
    }
}
