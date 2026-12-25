package jp.wolfx.seisjs;

import java.util.Arrays;

public final class ComputationDiagnostics {
    public final long timestampNanos;
    public final double sampleRateHz;
    public final double actualIntervalMs;
    public final int ringSize;
    public final int ringFilled;
    public final double[] filteredAccelerationGal;
    public final double[] filteredVelocityCmPerSecond;
    public final double[] filteredDisplacementCm;
    public final int jmaRequiredSamples;
    public final int jmaWindowSamples;
    public final double jmaThresholdAmplitudeGal;
    public final double jmaRawIntensity;

    public ComputationDiagnostics(
            long timestampNanos,
            double sampleRateHz,
            double actualIntervalMs,
            int ringSize,
            int ringFilled,
            double[] filteredAccelerationGal,
            double[] filteredVelocityCmPerSecond,
            double[] filteredDisplacementCm,
            int jmaRequiredSamples,
            int jmaWindowSamples,
            double jmaThresholdAmplitudeGal,
            double jmaRawIntensity) {
        this.timestampNanos = timestampNanos;
        this.sampleRateHz = sampleRateHz;
        this.actualIntervalMs = actualIntervalMs;
        this.ringSize = ringSize;
        this.ringFilled = ringFilled;
        this.filteredAccelerationGal = copy(filteredAccelerationGal);
        this.filteredVelocityCmPerSecond = copy(filteredVelocityCmPerSecond);
        this.filteredDisplacementCm = copy(filteredDisplacementCm);
        this.jmaRequiredSamples = jmaRequiredSamples;
        this.jmaWindowSamples = jmaWindowSamples;
        this.jmaThresholdAmplitudeGal = jmaThresholdAmplitudeGal;
        this.jmaRawIntensity = jmaRawIntensity;
    }

    public static ComputationDiagnostics empty() {
        return new ComputationDiagnostics(
                0L, 0.0, Double.NaN, 0, 0,
                new double[]{0.0, 0.0, 0.0},
                new double[]{0.0, 0.0, 0.0},
                new double[]{0.0, 0.0, 0.0},
                0, 0, Double.NaN, Double.NaN);
    }

    private static double[] copy(double[] values) {
        return values == null ? new double[]{0.0, 0.0, 0.0} : Arrays.copyOf(values, 3);
    }
}
