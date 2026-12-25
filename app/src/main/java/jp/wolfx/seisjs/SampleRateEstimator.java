package jp.wolfx.seisjs;

import java.util.Arrays;

final class SampleRateEstimator {
    private static final int WINDOW_SIZE = 21;
    private static final int MINIMUM_SAMPLES = 8;
    private static final double CHANGE_THRESHOLD = 0.12;
    private static final int CHANGE_CONFIRMATIONS = 4;
    private static final double MINIMUM_INTERVAL_MS = 2.0;
    private static final double MAXIMUM_INTERVAL_MS = 250.0;
    private static final double DISCONTINUITY_MS = 500.0;

    private final double[] intervalsMs = new double[WINDOW_SIZE];
    private long previousTimestampNanos;
    private int intervalCount;
    private double committedRateHz;
    private double pendingRateHz;
    private int pendingConfirmations;

    Result addTimestamp(long timestampNanos) {
        if (timestampNanos <= 0L) {
            return new Result(committedRateHz, false, true, Double.NaN);
        }
        if (previousTimestampNanos == 0L) {
            previousTimestampNanos = timestampNanos;
            return new Result(committedRateHz, false, false, Double.NaN);
        }
        double intervalMs = (timestampNanos - previousTimestampNanos) / 1_000_000.0;
        previousTimestampNanos = timestampNanos;
        if (!Double.isFinite(intervalMs) || intervalMs <= 0.0) {
            return new Result(committedRateHz, false, true, intervalMs);
        }
        if (intervalMs >= DISCONTINUITY_MS) {
            intervalCount = 0;
            clearPendingRate();
            return new Result(committedRateHz, false, true, intervalMs);
        }
        if (intervalMs < MINIMUM_INTERVAL_MS || intervalMs > MAXIMUM_INTERVAL_MS) {
            return new Result(committedRateHz, false, false, intervalMs);
        }
        if (intervalCount < WINDOW_SIZE) {
            intervalsMs[intervalCount++] = intervalMs;
        } else {
            System.arraycopy(intervalsMs, 1, intervalsMs, 0, WINDOW_SIZE - 1);
            intervalsMs[WINDOW_SIZE - 1] = intervalMs;
        }
        if (intervalCount < MINIMUM_SAMPLES) {
            return new Result(committedRateHz, false, false, intervalMs);
        }
        double rate = 1000.0 / median(intervalsMs, intervalCount);
        if (committedRateHz <= 0.0) {
            committedRateHz = rate;
            clearPendingRate();
            return new Result(committedRateHz, true, false, intervalMs);
        }
        if (Math.abs(rate - committedRateHz) / committedRateHz <= CHANGE_THRESHOLD) {
            clearPendingRate();
            return new Result(committedRateHz, false, false, intervalMs);
        }
        if (pendingRateHz > 0.0
                && Math.abs(rate - pendingRateHz) / pendingRateHz <= CHANGE_THRESHOLD / 2.0) {
            pendingConfirmations++;
            pendingRateHz = (pendingRateHz + rate) / 2.0;
        } else {
            pendingRateHz = rate;
            pendingConfirmations = 1;
        }
        if (pendingConfirmations < CHANGE_CONFIRMATIONS) {
            return new Result(committedRateHz, false, false, intervalMs);
        }
        committedRateHz = pendingRateHz;
        clearPendingRate();
        return new Result(committedRateHz, true, false, intervalMs);
    }

    void reset() {
        previousTimestampNanos = 0L;
        intervalCount = 0;
        committedRateHz = 0.0;
        clearPendingRate();
    }

    double getCommittedRateHz() {
        return committedRateHz;
    }

    private void clearPendingRate() {
        pendingRateHz = 0.0;
        pendingConfirmations = 0;
    }

    private static double median(double[] source, int count) {
        double[] values = Arrays.copyOf(source, count);
        Arrays.sort(values);
        int middle = count / 2;
        return (count & 1) == 1 ? values[middle] : (values[middle - 1] + values[middle]) / 2.0;
    }

    static final class Result {
        final double rateHz;
        final boolean rateChanged;
        final boolean timingDiscontinuity;
        final double actualIntervalMs;

        Result(double rateHz, boolean rateChanged, boolean timingDiscontinuity, double actualIntervalMs) {
            this.rateHz = rateHz;
            this.rateChanged = rateChanged;
            this.timingDiscontinuity = timingDiscontinuity;
            this.actualIntervalMs = actualIntervalMs;
        }
    }
}
