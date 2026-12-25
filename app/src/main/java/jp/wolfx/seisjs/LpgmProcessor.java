package jp.wolfx.seisjs;

final class LpgmProcessor {
    private static final int OSCILLATORS = 32;
    private static final double FIRST_PERIOD = 1.6;
    private static final double PERIOD_STEP = 0.2;
    private static final double DAMPING = 0.05;
    private static final double HIGH_PASS_FREQUENCY = 0.05;
    private static final int MAX_WINDOW_SECONDS = 30;

    private final double sampleRate;
    private final double sampleTime;
    private final int maxWindowSamples;
    private final double[] periods = new double[OSCILLATORS];
    private final double[] a00 = new double[OSCILLATORS];
    private final double[] a01 = new double[OSCILLATORS];
    private final double[] a10 = new double[OSCILLATORS];
    private final double[] a11 = new double[OSCILLATORS];
    private final double[] b00 = new double[OSCILLATORS];
    private final double[] b01 = new double[OSCILLATORS];
    private final double[] b10 = new double[OSCILLATORS];
    private final double[] b11 = new double[OSCILLATORS];
    private final double[] xi00 = new double[OSCILLATORS];
    private final double[] xi01 = new double[OSCILLATORS];
    private final double[] xi10 = new double[OSCILLATORS];
    private final double[] xi11 = new double[OSCILLATORS];
    private final double[] acc0 = new double[3];
    private final double[] accH = new double[3];
    private final double[] accH1 = new double[3];
    private final double[] accH2 = new double[3];
    private final double[] accFiltered = new double[3];
    private final double[] accFiltered1 = new double[3];
    private final double[] velocity = new double[3];
    private final double[] maxSva;
    private final double[] highPass = new double[3];
    private final double[] highPassState1 = new double[3];
    private final double[] highPassState2 = new double[3];
    private int maxPosition;
    private int maxCount;
    private double maximum;
    private boolean initialSample = true;
    private int level;
    private double[] sva = new double[OSCILLATORS];

    LpgmProcessor(double sampleRate) {
        if (!finite(sampleRate) || sampleRate <= 0.0) {
            throw new IllegalArgumentException("sampleRate must be positive");
        }
        this.sampleRate = sampleRate;
        this.sampleTime = 1.0 / sampleRate;
        this.maxWindowSamples = Math.max(1, (int) Math.round(MAX_WINDOW_SECONDS * sampleRate));
        this.maxSva = new double[maxWindowSamples];
        initializeHighPass();
        initializeOscillators();
    }

    int update(double[] accelerationGal) {
        if (accelerationGal == null || accelerationGal.length < 3
                || !finite(accelerationGal[0]) || !finite(accelerationGal[1])
                || !finite(accelerationGal[2])) {
            return level;
        }
        if (initialSample) {
            acc0[0] = accelerationGal[0];
            acc0[1] = accelerationGal[1];
            acc0[2] = accelerationGal[2];
            initialSample = false;
        }
        for (int axis = 0; axis < 3; axis++) {
            accH2[axis] = accH1[axis];
            accH1[axis] = accH[axis];
            accH[axis] = accelerationGal[axis] - acc0[axis];
            double filtered = highPass[0] * accH[axis]
                    + highPass[1] * accH1[axis]
                    + highPass[2] * accH2[axis]
                    - highPassState1[axis] * highPassA1()
                    - highPassState2[axis] * highPassA2();
            highPassState2[axis] = highPassState1[axis];
            highPassState1[axis] = filtered;
            accFiltered1[axis] = accFiltered[axis];
            accFiltered[axis] = filtered;
            velocity[axis] += (accFiltered1[axis] + filtered) * sampleTime * 0.5;
        }

        double previousX = accFiltered1[0];
        double previousY = accFiltered1[1];
        double currentX = accFiltered[0];
        double currentY = accFiltered[1];
        double currentMax = 0.0;
        for (int i = 0; i < OSCILLATORS; i++) {
            double old00 = xi00[i];
            double old01 = xi01[i];
            double old10 = xi10[i];
            double old11 = xi11[i];
            double next00 = a00[i] * old00 + a01[i] * old10
                    + b00[i] * previousX + b01[i] * currentX;
            double next01 = a00[i] * old01 + a01[i] * old11
                    + b00[i] * previousY + b01[i] * currentY;
            double next10 = a10[i] * old00 + a11[i] * old10
                    + b10[i] * previousX + b11[i] * currentX;
            double next11 = a10[i] * old01 + a11[i] * old11
                    + b10[i] * previousY + b11[i] * currentY;
            xi00[i] = next00;
            xi01[i] = next01;
            xi10[i] = next10;
            xi11[i] = next11;
            sva[i] = Math.hypot(next10 + velocity[0], next11 + velocity[1]);
            currentMax = Math.max(currentMax, sva[i]);
        }
        boolean expired = maxCount == maxSva.length && maxSva[maxPosition] == maximum;
        maxSva[maxPosition] = currentMax;
        maxPosition = (maxPosition + 1) % maxSva.length;
        if (maxCount < maxSva.length) maxCount++;
        if (expired && currentMax < maximum) {
            maximum = 0.0;
            for (double value : maxSva) maximum = Math.max(maximum, value);
        } else {
            maximum = Math.max(maximum, currentMax);
        }
        level = maximum < 5.0 ? 0 : maximum < 15.0 ? 1 : maximum < 50.0 ? 2
                : maximum < 100.0 ? 3 : 4;
        return level;
    }

    double getMaximumSva30() {
        return maxCount == 0 ? 0.0 : maximum;
    }

    int getLevel() {
        return level;
    }

    private void initializeHighPass() {
        double tan = Math.tan(Math.PI * HIGH_PASS_FREQUENCY / sampleRate);
        double denominator = 1.0 + Math.sqrt(2.0) * tan + tan * tan;
        highPass[0] = 1.0 / denominator;
        highPass[1] = -2.0 / denominator;
        highPass[2] = 1.0 / denominator;
    }

    private double highPassA1() {
        double tan = Math.tan(Math.PI * HIGH_PASS_FREQUENCY / sampleRate);
        double denominator = 1.0 + Math.sqrt(2.0) * tan + tan * tan;
        return 2.0 * (tan * tan - 1.0) / denominator;
    }

    private double highPassA2() {
        double tan = Math.tan(Math.PI * HIGH_PASS_FREQUENCY / sampleRate);
        double denominator = 1.0 + Math.sqrt(2.0) * tan + tan * tan;
        return (1.0 - Math.sqrt(2.0) * tan + tan * tan) / denominator;
    }

    private void initializeOscillators() {
        double xi = DAMPING;
        double root = Math.sqrt(1.0 - xi * xi);
        for (int i = 0; i < OSCILLATORS; i++) {
            double period = FIRST_PERIOD + i * PERIOD_STEP;
            periods[i] = period;
            double omega = 2.0 * Math.PI / period;
            double omega2 = omega * omega;
            double omega3 = omega2 * omega;
            double sin = Math.sin(omega * root * sampleTime);
            double cos = Math.cos(omega * root * sampleTime);
            double decay = Math.exp(-DAMPING * omega * sampleTime);
            a00[i] = decay * (xi / root * sin + cos);
            a01[i] = decay * sin / (omega * root);
            a10[i] = -decay * sin * omega / root;
            a11[i] = decay * (-DAMPING / root * sin + cos);
            b00[i] = decay * (((2.0 * xi * xi - 1.0) / (omega2 * sampleTime)
                    + xi / omega) * sin / (omega * root)
                    + (2.0 * xi / (omega3 * sampleTime) + 1.0 / omega2) * cos)
                    - 2.0 * xi / (omega3 * sampleTime);
            b01[i] = -decay * ((2.0 * xi * xi - 1.0) / (omega2 * sampleTime)
                    * sin / (omega * root) + 2.0 * xi / (omega3 * sampleTime) * cos)
                    + 2.0 * xi / (omega3 * sampleTime) - 1.0 / omega2;
            b10[i] = decay * (((2.0 * xi * xi - 1.0) / (omega2 * sampleTime)
                    + xi / omega) * (cos - xi * sin / root)
                    - (2.0 * xi / (omega3 * sampleTime) + 1.0 / omega2)
                    * (omega * root * sin + xi * omega * cos))
                    + 1.0 / (omega2 * sampleTime);
            b11[i] = -decay * ((2.0 * xi * xi - 1.0) / (omega2 * sampleTime)
                    * (cos - xi * sin / root)
                    - 2.0 * xi / (omega3 * sampleTime)
                    * (omega * root * sin + xi * omega * cos))
                    - 1.0 / (omega2 * sampleTime);
        }
    }

    private static boolean finite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }
}
