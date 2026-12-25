package jp.wolfx.seisjs;

public final class LocationState {
    public final boolean available;
    public final boolean automatic;
    public final double latitude;
    public final double longitude;
    public final float accuracy;
    public final double altitude;
    public final long locationTimeMillis;
    public final String region;
    public final long updatedAtMillis;

    public LocationState(
            boolean available,
            boolean automatic,
            double latitude,
            double longitude,
            float accuracy,
            double altitude,
            long locationTimeMillis,
            String region,
            long updatedAtMillis) {
        this.available = available;
        this.automatic = automatic;
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracy = accuracy;
        this.altitude = altitude;
        this.locationTimeMillis = locationTimeMillis;
        this.region = region == null ? "" : region;
        this.updatedAtMillis = updatedAtMillis;
    }

    public static LocationState unavailable(boolean automatic, String region, long now) {
        return new LocationState(
                false, automatic, Double.NaN, Double.NaN, Float.NaN,
                Double.NaN, 0L, region, now);
    }
}
