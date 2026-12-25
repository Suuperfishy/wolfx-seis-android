package jp.wolfx.seisjs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class HorizontalFrame {
    private static final double MIN_GRAVITY = 6.0;
    private static final double MAX_GRAVITY = 13.5;
    private static final int MIN_SAMPLES = 12;
    private static final int MAX_SAMPLES = 151;
    private static final long MIN_DURATION_MS = 300L;
    private static final double ENTER_ANGLE_DEGREES = 3.0;
    private static final double EXIT_ANGLE_DEGREES = 8.0;
    private static final long EXIT_DURATION_MS = 400L;

    private final List<double[]> directions = new ArrayList<>();
    private final List<Long> directionTimes = new ArrayList<>();
    private double[] up;
    private double[] matrix;
    private Long exitStartedAtMs;
    private Long invalidStartedAtMs;

    boolean update(double x, double y, double z, long timestampMs) {
        double norm = Math.sqrt(x * x + y * y + z * z);
        if (!finite(norm) || norm < MIN_GRAVITY || norm > MAX_GRAVITY) {
            if (matrix != null) {
                if (invalidStartedAtMs == null) invalidStartedAtMs = timestampMs;
                return timestampMs - invalidStartedAtMs >= 1000L && invalidate();
            }
            directions.clear();
            directionTimes.clear();
            return false;
        }
        invalidStartedAtMs = null;
        double[] direction = {x / norm, y / norm, z / norm};
        if (matrix != null) {
            double tilt = angleDegrees(direction, up);
            if (tilt > EXIT_ANGLE_DEGREES) {
                if (exitStartedAtMs == null) {
                    exitStartedAtMs = timestampMs;
                }
                if (timestampMs - exitStartedAtMs >= EXIT_DURATION_MS) {
                    invalidate();
                    directions.add(direction);
                    directionTimes.add(timestampMs);
                    return true;
                }
            } else {
                exitStartedAtMs = null;
            }
            return false;
        }

        trimWindow(timestampMs);
        directions.add(direction);
        directionTimes.add(timestampMs);
        if (directions.size() < MIN_SAMPLES
                || timestampMs - directionTimes.get(0) < MIN_DURATION_MS) {
            return false;
        }
        double[] sum = new double[3];
        for (double[] value : directions) {
            sum[0] += value[0];
            sum[1] += value[1];
            sum[2] += value[2];
        }
        if (!normalize(sum)) {
            return false;
        }
        for (double[] value : directions) {
            if (angleDegrees(value, sum) > ENTER_ANGLE_DEGREES) {
                return false;
            }
        }
        double[] first = {1.0, 0.0, 0.0};
        double best = Math.abs(dot(sum, first));
        double[][] basis = {{1.0, 0.0, 0.0}, {0.0, 1.0, 0.0}, {0.0, 0.0, 1.0}};
        for (int i = 1; i < basis.length; i++) {
            double candidate = Math.abs(dot(sum, basis[i]));
            if (candidate < best) {
                best = candidate;
                first = basis[i];
            }
        }
        double[] horizontal1 = {
                first[0] - dot(first, sum) * sum[0],
                first[1] - dot(first, sum) * sum[1],
                first[2] - dot(first, sum) * sum[2]};
        if (!normalize(horizontal1)) {
            return false;
        }
        double[] horizontal2 = cross(sum, horizontal1);
        if (!normalize(horizontal2)) {
            return false;
        }
        up = Arrays.copyOf(sum, 3);
        matrix = new double[]{
                horizontal1[0], horizontal1[1], horizontal1[2],
                horizontal2[0], horizontal2[1], horizontal2[2],
                up[0], up[1], up[2]};
        exitStartedAtMs = null;
        return true;
    }

    double[] transform(double x, double y, double z) {
        if (matrix == null) {
            return null;
        }
        return new double[]{
                matrix[0] * x + matrix[1] * y + matrix[2] * z,
                matrix[3] * x + matrix[4] * y + matrix[5] * z,
                matrix[6] * x + matrix[7] * y + matrix[8] * z};
    }

    boolean isValid() {
        return matrix != null;
    }

    private void trimWindow(long timestampMs) {
        while (directions.size() >= MAX_SAMPLES
                || (directions.size() >= MIN_SAMPLES
                && timestampMs - directionTimes.get(0) >= MIN_DURATION_MS)) {
            directions.remove(0);
            directionTimes.remove(0);
        }
    }

    void reset() {
        invalidate();
    }

    private boolean invalidate() {
        invalidStartedAtMs = null;
        boolean changed = matrix != null;
        matrix = null;
        up = null;
        exitStartedAtMs = null;
        directions.clear();
        directionTimes.clear();
        return changed;
    }

    private static double angleDegrees(double[] left, double[] right) {
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, dot(left, right)))));
    }

    private static double dot(double[] left, double[] right) {
        return left[0] * right[0] + left[1] * right[1] + left[2] * right[2];
    }

    private static double[] cross(double[] left, double[] right) {
        return new double[]{
                left[1] * right[2] - left[2] * right[1],
                left[2] * right[0] - left[0] * right[2],
                left[0] * right[1] - left[1] * right[0]};
    }

    private static boolean normalize(double[] value) {
        double norm = Math.sqrt(value[0] * value[0] + value[1] * value[1] + value[2] * value[2]);
        if (!finite(norm) || norm <= 1e-12) {
            return false;
        }
        value[0] /= norm;
        value[1] /= norm;
        value[2] /= norm;
        return true;
    }

    private static boolean finite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }
}
