package jp.wolfx.seisjs;

public final class ServiceState {
    public final boolean running;
    public final boolean foreground;
    public final boolean sensorsRegistered;
    public final boolean offlineMeasurement;
    public final boolean locationListening;
    public final long sampleCount;
    public final double sampleRateHz;
    public final long lastSampleAtMillis;
    public final long updatedAtMillis;
    public final String error;

    public ServiceState(
            boolean running,
            boolean foreground,
            boolean sensorsRegistered,
            boolean offlineMeasurement,
            boolean locationListening,
            long sampleCount,
            double sampleRateHz,
            long lastSampleAtMillis,
            long updatedAtMillis,
            String error) {
        this.running = running;
        this.foreground = foreground;
        this.sensorsRegistered = sensorsRegistered;
        this.offlineMeasurement = offlineMeasurement;
        this.locationListening = locationListening;
        this.sampleCount = sampleCount;
        this.sampleRateHz = sampleRateHz;
        this.lastSampleAtMillis = lastSampleAtMillis;
        this.updatedAtMillis = updatedAtMillis;
        this.error = error == null ? "" : error;
    }

    public static ServiceState stopped(long now) {
        return new ServiceState(false, false, false, false, false, 0L, 0.0, 0L, now, "");
    }
}
