package jp.wolfx.seisjs;

public final class JmaTestResult {
    public final double intensity;
    public final double pga;
    public final double pgv;
    public final long sampleCount;

    public JmaTestResult(double intensity, double pga, double pgv, long sampleCount) {
        this.intensity = intensity;
        this.pga = pga;
        this.pgv = pgv;
        this.sampleCount = sampleCount;
    }
}
