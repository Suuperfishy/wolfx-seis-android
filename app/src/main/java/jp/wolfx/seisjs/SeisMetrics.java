package jp.wolfx.seisjs;

import java.util.Arrays;

public final class SeisMetrics {
    public final double[] pgaAxes;
    public final double[] pgvAxes;
    public final double[] pgdAxes;
    public final double pga;
    public final double pgv;
    public final double pgd;
    public final double jmaIntensity;
    public final double cnIntensity;
    public final int lpgm;
    public final double sva30;
    public final boolean jmaValid;

    public SeisMetrics(
            double[] pgaAxes,
            double[] pgvAxes,
            double[] pgdAxes,
            double pga,
            double pgv,
            double pgd,
            double jmaIntensity,
            double cnIntensity,
            int lpgm,
            double sva30) {
        this.pgaAxes = Arrays.copyOf(pgaAxes, 3);
        this.pgvAxes = Arrays.copyOf(pgvAxes, 3);
        this.pgdAxes = Arrays.copyOf(pgdAxes, 3);
        this.pga = pga;
        this.pgv = pgv;
        this.pgd = pgd;
        this.jmaIntensity = jmaIntensity;
        this.cnIntensity = cnIntensity;
        this.lpgm = lpgm;
        this.sva30 = sva30;
        this.jmaValid = Double.isFinite(jmaIntensity) && jmaIntensity >= -2.9;
    }

    public static SeisMetrics empty() {
        return new SeisMetrics(
                new double[]{0d, 0d, 0d},
                new double[]{0d, 0d, 0d},
                new double[]{0d, 0d, 0d},
                0d, 0d, 0d,
                -3d, 1d, 0, 0d);
    }

    public SeisMetrics max(SeisMetrics other) {
        return new SeisMetrics(
                maxAxes(pgaAxes, other.pgaAxes),
                maxAxes(pgvAxes, other.pgvAxes),
                maxAxes(pgdAxes, other.pgdAxes),
                Math.max(pga, other.pga),
                Math.max(pgv, other.pgv),
                Math.max(pgd, other.pgd),
                Math.max(jmaIntensity, other.jmaIntensity),
                Math.max(cnIntensity, other.cnIntensity),
                Math.max(lpgm, other.lpgm),
                Math.max(sva30, other.sva30));
    }

    private static double[] maxAxes(double[] left, double[] right) {
        return new double[]{
                Math.max(left[0], right[0]),
                Math.max(left[1], right[1]),
                Math.max(left[2], right[2])};
    }
}
