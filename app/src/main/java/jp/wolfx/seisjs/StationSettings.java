package jp.wolfx.seisjs;

public final class StationSettings {
    public final boolean privateStation;
    public final boolean automaticLocation;
    public final boolean hasManualLocation;
    public final double manualLatitude;
    public final double manualLongitude;
    public final boolean autoRestore;
    public final String uuid;
    public final String uuidTail;
    public final String region;
    public final int version;

    public StationSettings(
            boolean privateStation,
            boolean automaticLocation,
            boolean hasManualLocation,
            double manualLatitude,
            double manualLongitude,
            boolean autoRestore,
            String uuid,
            String region,
            int version) {
        this.privateStation = privateStation;
        this.automaticLocation = automaticLocation;
        this.hasManualLocation = hasManualLocation;
        this.manualLatitude = manualLatitude;
        this.manualLongitude = manualLongitude;
        this.autoRestore = autoRestore;
        this.uuid = uuid == null ? "" : uuid;
        int separator = this.uuid.lastIndexOf('-');
        this.uuidTail = separator >= 0 ? this.uuid.substring(separator + 1) : this.uuid;
        this.region = region == null ? "" : region;
        this.version = version;
    }
}
