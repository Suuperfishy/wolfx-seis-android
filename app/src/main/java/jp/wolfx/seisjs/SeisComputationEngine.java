package jp.wolfx.seisjs;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

public final class SeisComputationEngine {
    private static final double[] SOS_PERIODS = {0.5411961, 1.30656296};
    private static final double JMA_WINDOW_SECONDS = 60.0;
    private static final int JMA_MAX_SAMPLES = 30_000;
    private static final double JMA_UPDATE_SECONDS = 1.0;

    private final GroundMotion groundMotion = new GroundMotion();
    private final HorizontalFrame horizontalFrame = new HorizontalFrame();
    private final SampleRateEstimator sampleRateEstimator = new SampleRateEstimator();
    private static final int METRIC_HISTORY_TICKS = 120;
    private final Deque<SensorSample> pendingSamples = new ArrayDeque<>();
    private final Deque<SeisMetrics> metricHistory = new ArrayDeque<>();
    private double lastActualIntervalMs = Double.NaN;
    private double lastJmaAmplitudeGal = Double.NaN;
    private double lastJmaRawIntensity = Double.NaN;
    private int lastJmaRequiredSamples;
    private double[] lastFilteredAcceleration = {0.0, 0.0, 0.0};
    private double[] lastFilteredVelocity = {0.0, 0.0, 0.0};
    private double[] lastFilteredDisplacement = {0.0, 0.0, 0.0};
    private LpgmProcessor lpgmProcessor;
    private double lpgmSampleRateHz;
    private SeisMetrics current = SeisMetrics.empty();
    private SeisMetrics maximum = SeisMetrics.empty();
    private long lastTimestampNanos;
    private double sampleRateHz;
    private double[] recentX = new double[0];
    private double[] recentY = new double[0];
    private double[] recentZ = new double[0];
    private int recentStart;
    private int recentSize;
    private long lastJmaTimestampNanos;
    private double cachedJmaIntensity = -3.0;

    public synchronized SeisMetrics addSample(SensorSample sample) {
        if (sample == null || !finite(sample.xGal) || !finite(sample.yGal) || !finite(sample.zGal)) {
            return current;
        }
        if (sample.timestampNanos <= lastTimestampNanos) return current;
        lastTimestampNanos = sample.timestampNanos;
        SampleRateEstimator.Result timing = sampleRateEstimator.addTimestamp(sample.timestampNanos);
        lastActualIntervalMs = timing.actualIntervalMs;
        if (timing.timingDiscontinuity) {
            horizontalFrame.reset();
            pendingSamples.clear();
            resetPhysicalContinuity();
        }
        if (sampleRateHz <= 0.0) {
            pendingSamples.addLast(sample);
            while (pendingSamples.size() > 256) {
                pendingSamples.removeFirst();
            }
        }
        if (timing.rateChanged || sampleRateHz <= 0.0) {
            sampleRateHz = timing.rateHz;
            if (sampleRateHz > 0.0) {
                groundMotion.setSampleRate(sampleRateHz);
                resetPhysicalContinuity();
                if (!pendingSamples.isEmpty()) {
                    SensorSample queued;
                    while ((queued = pendingSamples.pollFirst()) != null) {
                        processSample(queued);
                    }
                } else {
                    processSample(sample);
                }
            }
        } else {
            processSample(sample);
        }
        return current;
    }

    private void processSample(SensorSample sample) {
        boolean frameChanged = horizontalFrame.update(sample.gravityX, sample.gravityY,
                sample.gravityZ, sample.timestampNanos / 1_000_000L);
        if (frameChanged && !horizontalFrame.isValid()) {
            resetPhysicalContinuity();
        }
        groundMotion.update(sample.xGal, sample.yGal, sample.zGal);
        lastFilteredAcceleration = groundMotion.getFilteredAcceleration();
        lastFilteredVelocity = groundMotion.getFilteredVelocity();
        lastFilteredDisplacement = groundMotion.getFilteredDisplacement();
        if (!horizontalFrame.isValid()) {
            lpgmProcessor = null;
            lpgmSampleRateHz = 0.0;
        } else if (frameChanged || lpgmProcessor == null
                || Math.abs(lpgmSampleRateHz - sampleRateHz) > Math.max(1.0, sampleRateHz * 0.12)) {
            lpgmProcessor = new LpgmProcessor(sampleRateHz);
            lpgmSampleRateHz = sampleRateHz;
        }
        if (lpgmProcessor != null) {
            double[] horizontal = horizontalFrame.transform(sample.xGal, sample.yGal, sample.zGal);
            if (horizontal != null) {
                lpgmProcessor.update(horizontal);
            }
        }
        appendRecent(sample.xGal, sample.yGal, sample.zGal);
        if (lastJmaTimestampNanos == 0L
                || sample.timestampNanos - lastJmaTimestampNanos
                >= (long) (JMA_UPDATE_SECONDS * 1_000_000_000L)) {
            cachedJmaIntensity = calculateJmaIntensity();
            lastJmaTimestampNanos = sample.timestampNanos;
        }
        current = calculateMetrics();
        metricHistory.addLast(current);
        while (metricHistory.size() > METRIC_HISTORY_TICKS) {
            metricHistory.removeFirst();
        }
        maximum = rollingMaximum();
    }

    public synchronized void reset() {
        lastTimestampNanos = 0L;
        horizontalFrame.reset();
        sampleRateEstimator.reset();
        pendingSamples.clear();
        groundMotion.reset();
        lastActualIntervalMs = Double.NaN;
        lastJmaAmplitudeGal = Double.NaN;
        lastJmaRawIntensity = Double.NaN;
        lastJmaRequiredSamples = 0;
        lastFilteredAcceleration = new double[]{0.0, 0.0, 0.0};
        lastFilteredVelocity = new double[]{0.0, 0.0, 0.0};
        lastFilteredDisplacement = new double[]{0.0, 0.0, 0.0};
        sampleRateHz = 0.0;
        recentX = new double[0];
        recentY = new double[0];
        recentZ = new double[0];
        recentStart = 0;
        recentSize = 0;
        lastJmaTimestampNanos = 0L;
        cachedJmaIntensity = -3.0;
        lpgmProcessor = null;
        lpgmSampleRateHz = 0.0;
        current = SeisMetrics.empty();
        maximum = SeisMetrics.empty();
        metricHistory.clear();
    }

    private SeisMetrics rollingMaximum() {
        SeisMetrics result = SeisMetrics.empty();
        for (SeisMetrics value : metricHistory) {
            result = result.max(value);
        }
        return result;
    }

    public synchronized SeisMetrics getCurrent() {
        return current;
    }

    public synchronized SeisMetrics getMaximum() {
        return maximum;
    }

    public synchronized double getSampleRateHz() {
        return sampleRateHz;
    }

    public synchronized boolean isHorizontalFrameValid() {
        return horizontalFrame.isValid();
    }

    public synchronized ComputationDiagnostics getDiagnostics(long timestampNanos) {
        return new ComputationDiagnostics(
                timestampNanos,
                sampleRateHz,
                lastActualIntervalMs,
                groundMotion.getRingSize(),
                groundMotion.getRingFilled(),
                lastFilteredAcceleration,
                lastFilteredVelocity,
                lastFilteredDisplacement,
                lastJmaRequiredSamples,
                recentSize,
                lastJmaAmplitudeGal,
                lastJmaRawIntensity);
    }

    public synchronized JmaTestResult runJmaSelfTest() {
        SeisComputationEngine test = new SeisComputationEngine();
        long timestamp = 1_000_000_000L;
        int samples = 3600;
        for (int i = 0; i < samples; i++) {
            double time = i / 60.0;
            double acceleration = 80.0 * Math.sin(2.0 * Math.PI * 2.0 * time);
            test.addSample(new SensorSample(
                    timestamp + i * 16_666_667L,
                    acceleration, acceleration * 0.6, acceleration * 0.3,
                    0.0, 0.0, 9.8));
        }
        SeisMetrics result = test.getCurrent();
        return new JmaTestResult(result.jmaIntensity, result.pga, result.pgv, samples);
    }

    private void appendRecent(double x, double y, double z) {
        if (recentX.length != JMA_MAX_SAMPLES) {
            recentX = new double[JMA_MAX_SAMPLES];
            recentY = new double[JMA_MAX_SAMPLES];
            recentZ = new double[JMA_MAX_SAMPLES];
            recentStart = 0;
            recentSize = 0;
        }
        int capacity = recentX.length;
        int index = (recentStart + recentSize) % capacity;
        recentX[index] = x;
        recentY[index] = y;
        recentZ[index] = z;
        if (recentSize < capacity) {
            recentSize++;
        } else {
            recentStart = (recentStart + 1) % capacity;
        }
        int desired = Math.min(capacity, Math.max(64,
                (int) Math.ceil(Math.max(sampleRateHz, 1.0) * JMA_WINDOW_SECONDS)));
        while (recentSize > desired) {
            recentStart = (recentStart + 1) % capacity;
            recentSize--;
        }
    }

    private void resetPhysicalContinuity() {
        groundMotion.reset();
        recentStart = 0;
        recentSize = 0;
        lastJmaTimestampNanos = 0L;
        cachedJmaIntensity = -3.0;
        lastJmaAmplitudeGal = Double.NaN;
        lastJmaRawIntensity = Double.NaN;
        lastJmaRequiredSamples = 0;
        lpgmProcessor = null;
        lpgmSampleRateHz = 0.0;
    }

    private SeisMetrics calculateMetrics() {
        GroundMotion.Snapshot motion = groundMotion.snapshot();
        double jma = cachedJmaIntensity;
        double cn = calculateChinaIntensity(motion.pga, motion.pgv);
        return new SeisMetrics(
                motion.pgaAxes,
                motion.pgvAxes,
                motion.pgdAxes,
                motion.pga,
                motion.pgv,
                motion.pgd,
                jma,
                cn,
                lpgmProcessor == null ? 0 : lpgmProcessor.getLevel(),
                lpgmProcessor == null ? 0.0 : lpgmProcessor.getMaximumSva30());
    }

    private double calculateJmaIntensity() {
        int required = Math.max(1, (int) Math.ceil(0.3 * sampleRateHz - 1e-12));
        lastJmaRequiredSamples = required;
        if (sampleRateHz <= 0.0 || recentSize < required) {
            lastJmaAmplitudeGal = Double.NaN;
            lastJmaRawIntensity = Double.NaN;
            return -3.0;
        }
        int count = recentSize;
        double[] sumSquares = new double[count];
        double[] weights = new double[count];
        for (int k = 1; k <= count / 2; k++) {
            double weight = jmaWeight(k * sampleRateHz / count);
            weights[k] = weight;
            weights[count - k] = weight;
        }
        for (int axis = 0; axis < 3; axis++) {
            double[] real = new double[count];
            double[] imaginary = new double[count];
            for (int i = 0; i < count; i++) {
                int index = (recentStart + i) % recentX.length;
                real[i] = axis == 0 ? recentX[index] : axis == 1 ? recentY[index] : recentZ[index];
            }
            int different = 1;
            while (different < count && real[different] == real[0]) different++;
            if (different == count) continue;
            transform(real, imaginary, false);
            for (int k = 0; k < count; k++) {
                real[k] *= weights[k];
                imaginary[k] *= weights[k];
            }
            transform(real, imaginary, true);
            for (int i = 0; i < count; i++) {
                sumSquares[i] += real[i] * real[i];
            }
        }
        Arrays.sort(sumSquares);
        double amplitude = Math.sqrt(sumSquares[count - required]);
        if (!finite(amplitude) || amplitude <= 0.0) {
            lastJmaAmplitudeGal = finite(amplitude) ? amplitude : Double.NaN;
            lastJmaRawIntensity = Double.NaN;
            return -3.0;
        }
        double raw = 2.0 * Math.log10(amplitude) + 0.94;
        lastJmaAmplitudeGal = amplitude;
        lastJmaRawIntensity = raw;
        return BigDecimal.valueOf(raw).setScale(2, RoundingMode.HALF_UP)
                .setScale(1, RoundingMode.DOWN).doubleValue();
    }

    private static void transform(double[] real, double[] imaginary, boolean inverse) {
        int n = real.length;
        if ((n & (n - 1)) == 0) {
            fft(real, imaginary, inverse);
            return;
        }
        if (inverse) {
            for (int i = 0; i < n; i++) {
                imaginary[i] = -imaginary[i];
            }
        }
        bluesteinForward(real, imaginary);
        if (inverse) {
            for (int i = 0; i < n; i++) {
                real[i] /= n;
                imaginary[i] = -imaginary[i] / n;
            }
        }
    }

    private static void bluesteinForward(double[] real, double[] imaginary) {
        int n = real.length;
        int convolutionSize = 1;
        while (convolutionSize < 2 * n - 1) {
            convolutionSize <<= 1;
        }
        double[] cosine = new double[n];
        double[] sine = new double[n];
        double[] kernelReal = new double[convolutionSize];
        double[] kernelImaginary = new double[convolutionSize];
        for (int i = 0; i < n; i++) {
            double angle = Math.PI * ((long) i * i % (2L * n)) / n;
            cosine[i] = Math.cos(angle);
            sine[i] = Math.sin(angle);
            kernelReal[i] = cosine[i];
            kernelImaginary[i] = sine[i];
            if (i > 0) {
                kernelReal[convolutionSize - i] = cosine[i];
                kernelImaginary[convolutionSize - i] = sine[i];
            }
        }
        fft(kernelReal, kernelImaginary, false);
        double[] workReal = new double[convolutionSize];
        double[] workImaginary = new double[convolutionSize];
        for (int i = 0; i < n; i++) {
            workReal[i] = real[i] * cosine[i] + imaginary[i] * sine[i];
            workImaginary[i] = imaginary[i] * cosine[i] - real[i] * sine[i];
        }
        fft(workReal, workImaginary, false);
        for (int i = 0; i < convolutionSize; i++) {
            double productReal = workReal[i] * kernelReal[i]
                    - workImaginary[i] * kernelImaginary[i];
            workImaginary[i] = workReal[i] * kernelImaginary[i]
                    + workImaginary[i] * kernelReal[i];
            workReal[i] = productReal;
        }
        fft(workReal, workImaginary, true);
        for (int i = 0; i < n; i++) {
            real[i] = workReal[i] * cosine[i] + workImaginary[i] * sine[i];
            imaginary[i] = workImaginary[i] * cosine[i] - workReal[i] * sine[i];
        }
    }

    private static void fft(double[] real, double[] imaginary, boolean inverse) {
        int n = real.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double value = real[i]; real[i] = real[j]; real[j] = value;
                value = imaginary[i]; imaginary[i] = imaginary[j]; imaginary[j] = value;
            }
        }
        for (int length = 2; length <= n; length <<= 1) {
            double angle = (inverse ? 2.0 : -2.0) * Math.PI / length;
            double wRealStep = Math.cos(angle);
            double wImagStep = Math.sin(angle);
            for (int start = 0; start < n; start += length) {
                double wReal = 1.0;
                double wImag = 0.0;
                int half = length >> 1;
                for (int offset = 0; offset < half; offset++) {
                    int left = start + offset;
                    int right = left + half;
                    double tReal = wReal * real[right] - wImag * imaginary[right];
                    double tImag = wReal * imaginary[right] + wImag * real[right];
                    double uReal = real[left];
                    double uImag = imaginary[left];
                    real[left] = uReal + tReal;
                    imaginary[left] = uImag + tImag;
                    real[right] = uReal - tReal;
                    imaginary[right] = uImag - tImag;
                    double nextReal = wReal * wRealStep - wImag * wImagStep;
                    wImag = wReal * wImagStep + wImag * wRealStep;
                    wReal = nextReal;
                }
            }
        }
        if (inverse) {
            for (int i = 0; i < n; i++) {
                real[i] /= n;
                imaginary[i] /= n;
            }
        }
    }

    private static double jmaWeight(double frequency) {
        if (!finite(frequency) || frequency <= 0.0) {
            return 0.0;
        }
        double f = frequency / 10.0;
        double f2 = f * f;
        double f4 = f2 * f2;
        double f6 = f4 * f2;
        double f8 = f4 * f4;
        double f10 = f8 * f2;
        double f12 = f6 * f6;
        double denominator = 1.0 + 0.694 * f2 + 0.241 * f4 + 0.0557 * f6
                + 0.009664 * f8 + 0.00134 * f10 + 0.000155 * f12;
        return Math.sqrt(-Math.expm1(-Math.pow(frequency / 0.5, 3.0)))
                / Math.sqrt(denominator) / Math.sqrt(frequency);
    }

    private static double calculateChinaIntensity(double pga, double pgv) {
        if (!finite(pga) || !finite(pgv) || pga <= 0.0 || pgv <= 0.0) {
            return 1.0;
        }
        double first = 3.17 * Math.log10(pga / 100.0) + 6.59;
        double second = 3.0 * Math.log10(pgv / 100.0) + 9.77;
        double result = first >= 6.0 && second >= 6.0 ? second : (first + second) / 2.0;
        return Math.floor(Math.min(12.0, Math.max(1.0, result)) * 10.0 + 0.5) / 10.0;
    }

    private static boolean finite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    private static final class GroundMotion {
        private final BiquadState[][] accelerationHighPassStates = states();
        private final BiquadState[][] accelerationLowPassStates = states();
        private final BiquadState[][] velocityHighPassStates = states();
        private final BiquadState[][] velocityLowPassStates = states();
        private final BiquadState[][] displacementHighPassStates = states();
        private final BiquadState[][] displacementLowPassStates = states();
        private final double[] previousRawAcceleration = new double[3];
        private final double[] previousVelocity = new double[3];
        private final double[] rawVelocity = new double[3];
        private final double[] rawDisplacement = new double[3];
        private final double[] filteredAcceleration = new double[3];
        private final double[] filteredVelocity = new double[3];
        private final double[] filteredDisplacement = new double[3];
        private double[][] accelerationRings = rings(3, 1);
        private double[][] velocityRings = rings(3, 1);
        private double[][] displacementRings = rings(3, 1);
        private double[] vectorPgaRing = new double[1];
        private double[] vectorPgvRing = new double[1];
        private double[] vectorPgdRing = new double[1];
        private double sampleRate;
        private double coefficientSampleRate;
        private double sampleTime = 0.1;
        private int ringPosition = -1;
        private int ringFilled;
        private Filter[] highPass = new Filter[0];
        private Filter[] lowPass = new Filter[0];
        private double initialSample;
        private boolean hasInitialSample;

        void setSampleRate(double rate) {
            int rounded = Math.max(1, (int) Math.round(rate));
            if (rounded == (int) Math.round(sampleRate) && sampleRate > 0.0
                    && accelerationRings[0].length == Math.max(1, (int) Math.floor(rate))) {
                sampleTime = 1.0 / rate;
                return;
            }
            sampleRate = rate;
            coefficientSampleRate = Math.max(1.0, Math.round(rate));
            sampleTime = 1.0 / rate;
            double nyquist = coefficientSampleRate / 2.0;
            double low = Math.max(0.001, Math.min(0.1, nyquist * 0.45));
            double high = Math.max(low * 1.5, Math.min(10.0, nyquist * 0.49));
            highPass = new Filter[]{
                    filter(true, low, SOS_PERIODS[0], coefficientSampleRate),
                    filter(true, low, SOS_PERIODS[1], coefficientSampleRate)};
            lowPass = new Filter[]{
                    filter(false, high, SOS_PERIODS[0], coefficientSampleRate),
                    filter(false, high, SOS_PERIODS[1], coefficientSampleRate)};
            allocateRings(Math.max(1, (int) Math.floor(rate)));
            reset();
        }

        void update(double x, double y, double z) {
            double[] input = {x, y, z};
            if (!finite(x) || !finite(y) || !finite(z) || highPass.length == 0) {
                return;
            }
            ringPosition = (ringPosition + 1) % accelerationRings[0].length;
            ringFilled = Math.min(ringFilled + 1, accelerationRings[0].length);
            double pgaSquared = 0.0;
            double pgvSquared = 0.0;
            double pgdSquared = 0.0;
            for (int axis = 0; axis < 3; axis++) {
                double filtered = applyBandpass(input[axis], accelerationHighPassStates[axis], accelerationLowPassStates[axis]);
                rawVelocity[axis] += (input[axis] + previousRawAcceleration[axis]) * sampleTime * 0.5;
                previousRawAcceleration[axis] = input[axis];
                double velocity = applyBandpass(rawVelocity[axis], velocityHighPassStates[axis], velocityLowPassStates[axis]);
                rawDisplacement[axis] += (velocity + previousVelocity[axis]) * sampleTime * 0.5;
                previousVelocity[axis] = velocity;
                double displacement = applyBandpass(rawDisplacement[axis], displacementHighPassStates[axis], displacementLowPassStates[axis]);
                filteredAcceleration[axis] = filtered;
                filteredVelocity[axis] = velocity;
                filteredDisplacement[axis] = displacement;
                accelerationRings[axis][ringPosition] = Math.abs(filtered);
                velocityRings[axis][ringPosition] = Math.abs(velocity);
                displacementRings[axis][ringPosition] = Math.abs(displacement);
                pgaSquared += filtered * filtered;
                pgvSquared += velocity * velocity;
                pgdSquared += displacement * displacement;
            }
            vectorPgaRing[ringPosition] = pgaSquared;
            vectorPgvRing[ringPosition] = pgvSquared;
            vectorPgdRing[ringPosition] = pgdSquared;
        }

        double[] getFilteredAcceleration() {
            return Arrays.copyOf(filteredAcceleration, 3);
        }

        double[] getFilteredVelocity() {
            return Arrays.copyOf(filteredVelocity, 3);
        }

        double[] getFilteredDisplacement() {
            return Arrays.copyOf(filteredDisplacement, 3);
        }

        int getRingSize() {
            return accelerationRings[0].length;
        }

        int getRingFilled() {
            return ringFilled;
        }

        Snapshot snapshot() {
            double[] pgaAxes = new double[3];
            double[] pgvAxes = new double[3];
            double[] pgdAxes = new double[3];
            double pgaSquared = 0.0;
            double pgvSquared = 0.0;
            double pgdSquared = 0.0;
            for (int axis = 0; axis < 3; axis++) {
                pgaAxes[axis] = max(accelerationRings[axis]);
                pgvAxes[axis] = max(velocityRings[axis]);
                pgdAxes[axis] = max(displacementRings[axis]);
            }
            for (int i = 0; i < ringFilled; i++) {
                pgaSquared = Math.max(pgaSquared, vectorPgaRing[i]);
                pgvSquared = Math.max(pgvSquared, vectorPgvRing[i]);
                pgdSquared = Math.max(pgdSquared, vectorPgdRing[i]);
            }
            return new Snapshot(
                    pgaAxes, pgvAxes, pgdAxes,
                    Math.sqrt(pgaSquared), Math.sqrt(pgvSquared), Math.sqrt(pgdSquared));
        }

        void reset() {
            ringPosition = -1;
            ringFilled = 0;
            Arrays.fill(previousRawAcceleration, 0.0);
            Arrays.fill(previousVelocity, 0.0);
            Arrays.fill(rawVelocity, 0.0);
            Arrays.fill(rawDisplacement, 0.0);
            hasInitialSample = false;
            resetStates(accelerationHighPassStates);
            resetStates(accelerationLowPassStates);
            resetStates(velocityHighPassStates);
            resetStates(velocityLowPassStates);
            resetStates(displacementHighPassStates);
            resetStates(displacementLowPassStates);
            for (double[] ring : accelerationRings) Arrays.fill(ring, 0.0);
            for (double[] ring : velocityRings) Arrays.fill(ring, 0.0);
            for (double[] ring : displacementRings) Arrays.fill(ring, 0.0);
            Arrays.fill(vectorPgaRing, 0.0);
            Arrays.fill(vectorPgvRing, 0.0);
            Arrays.fill(vectorPgdRing, 0.0);
        }

        private double applyBandpass(double value, BiquadState[] highPassStates, BiquadState[] lowPassStates) {
            double result = value;
            for (int i = 0; i < highPassStates.length; i++) {
                result = highPassStates[i].apply(highPass[i], result);
            }
            for (int i = 0; i < lowPassStates.length; i++) {
                result = lowPassStates[i].apply(lowPass[i], result);
            }
            return result;
        }

        private static void resetStates(BiquadState[][] states) {
            for (BiquadState[] axis : states) {
                for (BiquadState state : axis) {
                    state.reset();
                }
            }
        }

        private void allocateRings(int size) {
            accelerationRings = rings(3, size);
            velocityRings = rings(3, size);
            displacementRings = rings(3, size);
            vectorPgaRing = new double[size];
            vectorPgvRing = new double[size];
            vectorPgdRing = new double[size];
        }

        private static double[][] rings(int axes, int size) {
            double[][] result = new double[axes][];
            for (int i = 0; i < axes; i++) result[i] = new double[size];
            return result;
        }

        private static BiquadState[][] states() {
            BiquadState[][] result = new BiquadState[3][2];
            for (int axis = 0; axis < 3; axis++) for (int i = 0; i < 2; i++) result[axis][i] = new BiquadState();
            return result;
        }

        private static Filter filter(boolean highPass, double frequency, double period, double rate) {
            double omega = 2.0 * Math.PI * frequency / rate;
            double cos = Math.cos(omega);
            double sin = Math.sin(omega) / (2.0 * period);
            double numerator = highPass ? 1.0 + cos : 1.0 - cos;
            double denominator = 1.0 + sin;
            return new Filter(
                    numerator / 2.0 / denominator,
                    (highPass ? -numerator : numerator) / denominator,
                    numerator / 2.0 / denominator,
                    -2.0 * cos / denominator,
                    (1.0 - sin) / denominator);
        }

        private static double max(double[] values) {
            double result = 0.0;
            for (int i = 0; i < values.length; i++) result = Math.max(result, values[i]);
            return result;
        }

        private static final class BiquadState {
            double x1;
            double x2;
            double y1;
            double y2;

            double apply(Filter filter, double input) {
                double output = filter.b0 * input + filter.b1 * x1 + filter.b2 * x2
                        - filter.a1 * y1 - filter.a2 * y2;
                x2 = x1;
                x1 = input;
                y2 = y1;
                y1 = output;
                return output;
            }

            void reset() {
                x1 = x2 = y1 = y2 = 0.0;
            }
        }

        private static final class Filter {
            final double b0;
            final double b1;
            final double b2;
            final double a1;
            final double a2;

            Filter(double b0, double b1, double b2, double a1, double a2) {
                this.b0 = b0;
                this.b1 = b1;
                this.b2 = b2;
                this.a1 = a1;
                this.a2 = a2;
            }
        }

        private static final class Snapshot {
            final double[] pgaAxes;
            final double[] pgvAxes;
            final double[] pgdAxes;
            final double pga;
            final double pgv;
            final double pgd;

            Snapshot(double[] pgaAxes, double[] pgvAxes, double[] pgdAxes, double pga, double pgv, double pgd) {
                this.pgaAxes = pgaAxes;
                this.pgvAxes = pgvAxes;
                this.pgdAxes = pgdAxes;
                this.pga = pga;
                this.pgv = pgv;
                this.pgd = pgd;
            }
        }
    }
}
