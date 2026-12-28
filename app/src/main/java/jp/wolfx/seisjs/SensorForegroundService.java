package jp.wolfx.seisjs;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SensorForegroundService extends Service implements SensorEventListener {
    private static final String TAG = "WolfxSeisService";
    public static final String ACTION_STOP = "jp.wolfx.seisjs.action.STOP";
    public static final String ACTION_EXPORT_DIAGNOSTICS = "jp.wolfx.seisjs.action.EXPORT_DIAGNOSTICS";
    public static final String ACTION_START_MEASUREMENT = "jp.wolfx.seisjs.action.START_MEASUREMENT";
    public static final String ACTION_START_OFFLINE = "jp.wolfx.seisjs.action.START_OFFLINE";
    public static final String ACTION_START_CALIBRATION = "jp.wolfx.seisjs.action.START_CALIBRATION";
    public static final String ACTION_STOP_CALIBRATION = "jp.wolfx.seisjs.action.STOP_CALIBRATION";
    public static final String ACTION_STOP_OFFLINE = "jp.wolfx.seisjs.action.STOP_OFFLINE";
    public static final String ACTION_RESUME_MEASUREMENT = "jp.wolfx.seisjs.action.RESUME_MEASUREMENT";
    public static final String ACTION_RESUME_OFFLINE = "jp.wolfx.seisjs.action.RESUME_OFFLINE";
    public static final String ACTION_REFRESH_LOCATION_ONLY = "jp.wolfx.seisjs.action.REFRESH_LOCATION_ONLY";
    public static final int VERSION = 33;

    private static final int NOTIFICATION_ID = 1201;
    private static final String CHANNEL_ID = "seis_measurement";
    private static final double GRAVITY_TIME_CONSTANT_SECONDS = 0.5;
    private static final float BROWSER_SENSOR_QUANTUM_MPS2 = 0.05f;
    private static final long SENSOR_STALE_TIMEOUT_MS = 3000L;
    private static final String UPLOAD_URL = "wss://seisjs.wolfx.jp/seis_push";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/147.0.0.0 Mobile Safari/537.36";

    private static volatile SensorForegroundService current;

    private SensorManager sensorManager;
    private LocationManager locationManager;
    private PowerManager.WakeLock wakeLock;
    private Sensor accelerometerSensor;
    private Sensor rotationSensor;
    private Handler handler;
    private Runnable publishRunnable;
    private ExecutorService geocoderExecutor;
    private NativeWebSocketClient websocketClient;
    private StationIdentityManager identityManager;
    private SeisComputationEngine computationEngine;

    private final Object snapshotLock = new Object();
    private float linearX;
    private float linearY;
    private float linearZ;
    private float gravityX;
    private float gravityY;
    private float gravityZ;
    private float alpha = Float.NaN;
    private float beta = Float.NaN;
    private float gamma = Float.NaN;
    private boolean absolute;
    private long sampleCount;
    private volatile Location lastLocation;
    private volatile String region = "";
    private volatile String connectionState = "Disconnect";
    private volatile String lastError = "";
    private volatile long lastSampleAtMillis;
    private volatile long stateUpdatedAtMillis;
    private volatile boolean foreground;
    private volatile boolean sensorsRegistered;
    private volatile boolean locationListening;
    private volatile boolean offlineMeasurement;
    private volatile boolean measurementActive;
    private volatile boolean calibrationOnly;
    private boolean offlineResultSaved;
    private long measurementStartedAtMillis;
    private volatile LocationState locationState = LocationState.unavailable(true, "", 0L);
    private volatile MetricsState metricsState = MetricsState.empty(0L);
    private final DiagnosticRecorder diagnosticRecorder = new DiagnosticRecorder();
    private float accelerometerX;
    private float accelerometerY;
    private float accelerometerZ;
    private long accelerometerTimestampNanos;
    private long gravityTimestampNanos;

    private final LocationListener locationListener = new LocationListener() {
        @Override
        public void onLocationChanged(Location location) {
            updateLocation(location, true);
        }
    };

    public static ServiceState getServiceState() {
        SensorForegroundService service = current;
        return service == null
                ? ServiceState.stopped(System.currentTimeMillis())
                : service.serviceState();
    }

    public static MetricsState getMetricsState() {
        SensorForegroundService service = current;
        return service == null
                ? MetricsState.empty(System.currentTimeMillis())
                : service.metricsState;
    }

    public static LocationState getLocationState() {
        SensorForegroundService service = current;
        return service == null
                ? LocationState.unavailable(true, "", System.currentTimeMillis())
                : service.locationState;
    }

    public static ConnectionState getConnectionStateSnapshot() {
        SensorForegroundService service = current;
        return service == null
                ? new ConnectionState("Disconnect", "", System.currentTimeMillis())
                : new ConnectionState(
                        service.connectionState,
                        service.lastError,
                        service.stateUpdatedAtMillis);
    }

    public static SensorSnapshot getSensorSnapshot() {
        SensorForegroundService service = current;
        if (service == null) {
            return SensorSnapshot.empty();
        }
        synchronized (service.snapshotLock) {
            return new SensorSnapshot(
                    service.accelerometerTimestampNanos,
                    service.linearX,
                    service.linearY,
                    service.linearZ,
                    service.gravityX,
                    service.gravityY,
                    service.gravityZ,
                    service.alpha,
                    service.beta,
                    service.gamma,
                    service.absolute);
        }
    }

    public static void startMeasurement(Context context) {
        context.getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .edit()
                .putBoolean(MainActivity.PREF_SERVICE_STARTED, true)
                .apply();
        Intent intent = new Intent(context, SensorForegroundService.class)
                .setAction(ACTION_START_MEASUREMENT);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void stopMeasurement(Context context) {
        context.getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .edit()
                .putBoolean(MainActivity.PREF_SERVICE_STARTED, false)
                .apply();
        context.stopService(new Intent(context, SensorForegroundService.class)
                .setAction(ACTION_STOP));
    }

    public static void startOfflineMeasurement(Context context) {
        context.getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .edit()
                .putBoolean(MainActivity.PREF_SERVICE_STARTED, false)
                .apply();
        Intent intent = new Intent(context, SensorForegroundService.class)
                .setAction(ACTION_START_OFFLINE);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void stopOfflineMeasurement(Context context) {
        context.startService(new Intent(context, SensorForegroundService.class)
                .setAction(ACTION_STOP_OFFLINE));
    }

    public static void startCalibration(Context context) {
        Intent intent = new Intent(context, SensorForegroundService.class)
                .setAction(ACTION_START_CALIBRATION);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void stopCalibration(Context context) {
        context.startService(new Intent(context, SensorForegroundService.class)
                .setAction(ACTION_STOP_CALIBRATION));
    }

    public static void refreshLocation(Context context) {
        Intent intent = new Intent(context, SensorForegroundService.class)
                .setAction(ACTION_REFRESH_LOCATION_ONLY);
        if (Build.VERSION.SDK_INT >= 26) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static boolean importUuid(Context context, String uuid) {
        boolean imported = new StationIdentityManager(context).importUuid(uuid);
        if (imported && current != null) {
            current.lastError = "";
            current.updateStateTime();
        }
        return imported;
    }

    public static void setPrivateStation(Context context, boolean privateStation) {
        context.getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .edit()
                .putBoolean(MainActivity.PREF_PRIVATE_STATION, privateStation)
                .apply();
        if (current != null) {
            current.onStationSettingsChanged();
        }
    }

    public static void setAutomaticLocation(Context context, boolean automatic) {
        context.getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .edit()
                .putBoolean(MainActivity.PREF_AUTOMATIC_LOCATION, automatic)
                .apply();
        if (current != null) {
            current.onStationSettingsChanged();
        }
    }

    public static boolean setManualLocation(Context context, double latitude, double longitude) {
        if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0
                || !Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
            return false;
        }
        context.getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .edit()
                .putBoolean(MainActivity.PREF_HAS_MANUAL_LOCATION, true)
                .putBoolean(MainActivity.PREF_AUTOMATIC_LOCATION, false)
                .putLong(MainActivity.PREF_MANUAL_LATITUDE, Double.doubleToRawLongBits(latitude))
                .putLong(MainActivity.PREF_MANUAL_LONGITUDE, Double.doubleToRawLongBits(longitude))
                .apply();
        if (current != null) {
            current.onStationSettingsChanged();
        }
        return true;
    }

    public static void clearManualLocation(Context context) {
        context.getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .edit()
                .putBoolean(MainActivity.PREF_HAS_MANUAL_LOCATION, false)
                .apply();
        if (current != null) {
            current.onStationSettingsChanged();
        }
    }

    public static void setAutoStartOnOpen(Context context, boolean enabled) {
        context.getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .edit()
                .putBoolean(MainActivity.PREF_AUTO_START_ON_OPEN, enabled)
                .apply();
    }

    public static String getDiagnosticsJson() {
        SensorForegroundService service = current;
        return service == null ? "{\"error\":\"service is not running\"}" : service.diagnosticsJson();
    }

    public static String getDiagnosticsCsv() {
        SensorForegroundService service = current;
        return service == null ? "error,service is not running\n" : service.diagnosticRecorder.toCsv();
    }

    private String diagnosticsJson() {
        try {
            JSONObject root = new JSONObject(diagnosticRecorder.toJson());
            root.put("websocket", websocketClient == null
                    ? JSONObject.NULL : new JSONObject(websocketClient.getDiagnosticsJson()));
            root.put("connectionState", connectionState);
            root.put("connectionError", lastError);
            return root.toString(2);
        } catch (Exception exception) {
            return "{\"error\":" + JSONObject.quote(exception.toString()) + "}";
        }
    }

    public static int getDiagnosticsSampleCount() {
        SensorForegroundService service = current;
        return service == null ? 0 : service.diagnosticRecorder.size();
    }

    public static void clearDiagnostics() {
        SensorForegroundService service = current;
        if (service != null) {
            service.diagnosticRecorder.clear();
        }
    }

    public static String getCurrentUploadJson() {
        SensorForegroundService service = current;
        if (service == null || service.sampleCount == 0L) {
            return "{\"error\":\"service is not running or has no samples\"}";
        }
        try {
            return service.buildPayload(System.currentTimeMillis()).toString(2);
        } catch (Exception exception) {
            String message = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
            return "{\"error\":" + JSONObject.quote("payload:" + message) + "}";
        }
    }

    public static StationSettings getStationSettings(Context context) {
        StationIdentityManager identity = new StationIdentityManager(context);
        android.content.SharedPreferences preferences = context.getSharedPreferences(
                MainActivity.PREFERENCES, MODE_PRIVATE);
        return new StationSettings(
                preferences.getBoolean(MainActivity.PREF_PRIVATE_STATION, true),
                preferences.getBoolean(MainActivity.PREF_AUTOMATIC_LOCATION, true),
                preferences.getBoolean(MainActivity.PREF_HAS_MANUAL_LOCATION, false),
                Double.longBitsToDouble(preferences.getLong(MainActivity.PREF_MANUAL_LATITUDE, 0L)),
                Double.longBitsToDouble(preferences.getLong(MainActivity.PREF_MANUAL_LONGITUDE, 0L)),
                preferences.getBoolean(MainActivity.PREF_AUTO_START_ON_OPEN, true),
                identity.getUuid(),
                serviceRegion(current),
                VERSION);
    }

    private static String serviceRegion(SensorForegroundService service) {
        return service == null ? "" : service.region;
    }

    public static String getSnapshotJson() {
        SensorForegroundService service = current;
        return service == null ? emptySnapshotJson() : service.snapshotJson();
    }

    public static String getLocationJson() {
        SensorForegroundService service = current;
        return service == null ? "{\"available\":false}" : service.locationJson();
    }

    public static String getConnectionState() {
        SensorForegroundService service = current;
        return service == null ? "Disconnect" : service.connectionState;
    }

    public static String getError() {
        SensorForegroundService service = current;
        return service == null ? "" : service.lastError;
    }

    public static SeisMetrics getCurrentMetrics() {
        SensorForegroundService service = current;
        return service == null ? SeisMetrics.empty() : service.computationEngine.getCurrent();
    }

    public static SeisMetrics getMaximumMetrics() {
        SensorForegroundService service = current;
        return service == null ? SeisMetrics.empty() : service.computationEngine.getMaximum();
    }

    private ServiceState serviceState() {
        return new ServiceState(
                measurementActive,
                foreground,
                sensorsRegistered,
                measurementActive && offlineMeasurement,
                locationListening,
                sampleCount,
                computationEngine == null ? 0.0 : computationEngine.getSampleRateHz(),
                lastSampleAtMillis,
                stateUpdatedAtMillis,
                lastError);
    }

    private void updateLocation(Location location, boolean automatic) {
        if (location == null) {
            return;
        }
        lastLocation = new Location(location);
        locationState = new LocationState(
                true,
                automatic,
                location.getLatitude(),
                location.getLongitude(),
                location.hasAccuracy() ? location.getAccuracy() : Float.NaN,
                location.hasAltitude() ? location.getAltitude() : Double.NaN,
                location.getTime(),
                region,
                System.currentTimeMillis());
        if (automatic) {
            resolveRegion(location);
        }
    }

    private void updateStateTime() {
        stateUpdatedAtMillis = System.currentTimeMillis();
    }

    private void onStationSettingsChanged() {
        boolean automatic = getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .getBoolean(MainActivity.PREF_AUTOMATIC_LOCATION, true);
        if (automatic) {
            registerLocation();
        } else {
            if (locationManager != null) {
                try {
                    locationManager.removeUpdates(locationListener);
                } catch (SecurityException ignored) {
                }
            }
            locationListening = false;
            loadManualLocation();
        }
        updateStateTime();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        current = this;
        updateStateTime();
        handler = new Handler(Looper.getMainLooper());
        geocoderExecutor = Executors.newSingleThreadExecutor();
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        identityManager = new StationIdentityManager(this);
        computationEngine = new SeisComputationEngine();
        Log.i(TAG, "identity ready uuid=" + identityManager.getUuid());

        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        if (powerManager != null) {
            wakeLock = powerManager.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    getPackageName() + ":SeisSensors");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire();
        }
        websocketClient = new NativeWebSocketClient(this, new NativeWebSocketClient.Listener() {
            @Override
            public void onStateChanged(String state) {
                connectionState = state;
                updateStateTime();
                Log.i(TAG, "websocket state=" + state);
            }

            @Override
            public void onError(String message) {
                lastError = message == null ? "websocket" : message;
                Log.e(TAG, "websocket error=" + lastError);
            }
        });
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_EXPORT_DIAGNOSTICS.equals(action)) {
            exportDiagnosticsToPrivateFile(intent.getStringExtra("format"));
            return START_STICKY;
        }
        if (ACTION_STOP.equals(action)) {
            getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                    .edit()
                    .putBoolean(MainActivity.PREF_SERVICE_STARTED, false)
                    .apply();
            if (offlineMeasurement) {
                finishOfflineMeasurement();
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_STOP_OFFLINE.equals(action)) {
            finishOfflineMeasurement();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_STOP_CALIBRATION.equals(action)) {
            if (!measurementActive) {
                calibrationOnly = false;
                if (sensorManager != null) {
                    sensorManager.unregisterListener(this);
                }
                sensorsRegistered = false;
                stopSelf();
            }
            return measurementActive ? START_STICKY : START_NOT_STICKY;
        }

        boolean startCalibration = ACTION_START_CALIBRATION.equals(action);
        if (startCalibration && !measurementActive) {
            calibrationOnly = true;
        }

        boolean locationOnly = ACTION_REFRESH_LOCATION_ONLY.equals(action);
        boolean startOffline = ACTION_START_OFFLINE.equals(action);
        boolean startOnline = ACTION_START_MEASUREMENT.equals(action);
        boolean resumeMeasurement = ACTION_RESUME_MEASUREMENT.equals(action)
                || (action == null && getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .getBoolean(MainActivity.PREF_SERVICE_STARTED, false));
        boolean resumeOffline = ACTION_RESUME_OFFLINE.equals(action);
        if (startOffline || startOnline) {
            resetMeasurementSession();
            offlineMeasurement = startOffline;
            measurementActive = true;
            offlineResultSaved = false;
            measurementStartedAtMillis = System.currentTimeMillis();
        } else if (resumeMeasurement) {
            measurementActive = true;
            offlineMeasurement = false;
        } else if (resumeOffline) {
            measurementActive = true;
            offlineMeasurement = true;
            offlineResultSaved = false;
            if (measurementStartedAtMillis <= 0L) {
                measurementStartedAtMillis = System.currentTimeMillis();
            }
        } else if (locationOnly && !measurementActive) {
            measurementActive = false;
            offlineMeasurement = false;
        }

        try {
            startInForeground();
            if (startOffline || startOnline || resumeMeasurement || resumeOffline || startCalibration) {
                registerSensors();
            }
            if (!startCalibration) {
                registerLocation();
            }
            if (startOnline || resumeMeasurement) {
                websocketClient.connect();
                startPublisher();
            }
        } catch (RuntimeException exception) {
            lastError = exception.getClass().getSimpleName();
            stopSelf();
        }
        return measurementActive ? START_STICKY : START_NOT_STICKY;
    }

    private void resetMeasurementSession() {
        synchronized (snapshotLock) {
            if (sensorManager != null) {
                sensorManager.unregisterListener(this);
            }
            computationEngine.reset();
            diagnosticRecorder.clear();
            sampleCount = 0L;
            lastSampleAtMillis = 0L;
            linearX = linearY = linearZ = 0f;
            gravityX = gravityY = gravityZ = 0f;
            accelerometerX = accelerometerY = accelerometerZ = 0f;
            accelerometerTimestampNanos = 0L;
            gravityTimestampNanos = 0L;
            alpha = beta = gamma = Float.NaN;
            absolute = false;
            sensorsRegistered = false;
            metricsState = MetricsState.empty(System.currentTimeMillis());
        }
        updateStateTime();
        Log.i(TAG, "new measurement session started");
    }

    private void finishOfflineMeasurement() {
        if (!offlineMeasurement || offlineResultSaved) {
            measurementActive = false;
            return;
        }
        try {
            SeisMetrics metrics = computationEngine.getCurrent();
            SeisMetrics maximum = computationEngine.getMaximum();
            JSONObject root = new JSONObject();
            root.put("format", "wolfx-seis-offline-measurement-v1");
            root.put("mode", "offline");
            root.put("startedAt", isoTimestamp(measurementStartedAtMillis));
            root.put("endedAt", isoTimestamp(System.currentTimeMillis()));
            root.put("sampleCount", sampleCount);
            root.put("sampleRateHz", computationEngine.getSampleRateHz());
            String uuid = identityManager == null ? "" : identityManager.getUuid();
            int separator = uuid.lastIndexOf('-');
            root.put("uuidTail", separator >= 0 ? uuid.substring(separator + 1) : uuid);
            JSONObject metricObject = new JSONObject();
            putMetrics(metricObject, metrics, maximum);
            root.put("metrics", metricObject);
            root.put("location", new JSONObject(locationJson()));
            root.put("diagnostics", new JSONObject(diagnosticRecorder.toJson()));
            File output = OfflineMeasurementStore.save(
                    this, root.toString(2), measurementStartedAtMillis);
            offlineResultSaved = true;
            lastError = "离线文件已保存：" + output.getName();
            Log.i(TAG, "offline measurement saved path=" + output
                    + " samples=" + sampleCount + " bytes=" + output.length());
        } catch (Exception exception) {
            lastError = "offline-save-" + exception.getClass().getSimpleName();
            Log.e(TAG, "offline measurement save failed", exception);
        } finally {
            measurementActive = false;
            offlineMeasurement = false;
            updateStateTime();
        }
    }

    private void checkDiagnosticExportRequest() {
        java.io.File jsonRequest = new java.io.File(getCacheDir(), "export-diagnostics.json.request");
        java.io.File csvRequest = new java.io.File(getCacheDir(), "export-diagnostics.csv.request");
        if (jsonRequest.exists()) {
            if (jsonRequest.delete()) {
                exportDiagnosticsToPrivateFile("json");
            }
        } else if (csvRequest.exists() && csvRequest.delete()) {
            exportDiagnosticsToPrivateFile("csv");
        }
    }

    private void exportDiagnosticsToPrivateFile(String format) {
        String normalized = "csv".equals(format) ? "csv" : "json";
        String content = "csv".equals(normalized)
                ? diagnosticRecorder.toCsv() : diagnosticRecorder.toJson();
        java.io.File output = new java.io.File(getFilesDir(), "wolfx-seis-diagnostics." + normalized);
        try (java.io.FileOutputStream stream = new java.io.FileOutputStream(output)) {
            stream.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            stream.flush();
            Log.i(TAG, "diagnostics written path=" + output + " bytes=" + output.length()
                    + " samples=" + diagnosticRecorder.size());
        } catch (Exception exception) {
            Log.e(TAG, "diagnostics export failed", exception);
        }
    }

    private void startInForeground() {
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) {
            int foregroundTypes = android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
            if (hasLocationPermission()) {
                foregroundTypes |= android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
            }
            startForeground(NOTIFICATION_ID, notification, foregroundTypes);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        foreground = true;
        updateStateTime();
    }

    private void registerSensors() {
        if (sensorManager == null) {
            sensorsRegistered = false;
            return;
        }
        accelerometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        boolean accelerometerRegistered = accelerometerSensor != null
                && sensorManager.registerListener(this, accelerometerSensor, 16_667);
        if (rotationSensor != null) {
            sensorManager.registerListener(this, rotationSensor, 100_000);
        }
        sensorsRegistered = accelerometerRegistered;
        updateStateTime();
    }

    private void registerLocation() {
        if (locationManager == null || !hasLocationPermission()) {
            locationListening = false;
            return;
        }
        boolean automatic = getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .getBoolean(MainActivity.PREF_AUTOMATIC_LOCATION, true);
        if (!automatic) {
            locationListening = false;
            loadManualLocation();
            return;
        }
        try {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER, 5000L, 0f, locationListener, Looper.getMainLooper());
                locationListening = true;
                Location location = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if (location != null) {
                    updateLocation(location, true);
                }
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER, 5000L, 0f, locationListener, Looper.getMainLooper());
                locationListening = true;
                if (lastLocation == null) {
                    Location location = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                    if (location != null) {
                        updateLocation(location, true);
                    }
                }
            }
        } catch (SecurityException exception) {
            lastError = "location-permission";
        }
    }

    private void loadManualLocation() {
        android.content.SharedPreferences preferences = getSharedPreferences(
                MainActivity.PREFERENCES, MODE_PRIVATE);
        if (!preferences.getBoolean(MainActivity.PREF_HAS_MANUAL_LOCATION, false)) {
            locationState = LocationState.unavailable(false, region, System.currentTimeMillis());
            return;
        }
        double latitude = Double.longBitsToDouble(
                preferences.getLong(MainActivity.PREF_MANUAL_LATITUDE, 0L));
        double longitude = Double.longBitsToDouble(
                preferences.getLong(MainActivity.PREF_MANUAL_LONGITUDE, 0L));
        Location location = new Location("manual");
        location.setLatitude(latitude);
        location.setLongitude(longitude);
        location.setTime(System.currentTimeMillis());
        updateLocation(location, false);
    }

    private void resolveRegion(Location location) {
        if (location == null || geocoderExecutor == null
                || getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .getBoolean(MainActivity.PREF_PRIVATE_STATION, true)) {
            return;
        }
        geocoderExecutor.execute(() -> {
            try {
                Geocoder geocoder = new Geocoder(this, Locale.getDefault());
                List<Address> addresses = geocoder.getFromLocation(
                        location.getLatitude(), location.getLongitude(), 1);
                if (addresses == null || addresses.isEmpty()) {
                    return;
                }
                Address address = addresses.get(0);
                List<String> parts = new ArrayList<>();
                if (address.getAdminArea() != null) parts.add(address.getAdminArea());
                if (address.getLocality() != null) parts.add(address.getLocality());
                if (address.getSubLocality() != null) parts.add(address.getSubLocality());
                if (parts.isEmpty() && address.getCountryName() != null) {
                    parts.add(address.getCountryName());
                }
                String resolved = String.join("", parts).trim();
                if (!resolved.isEmpty()) {
                    region = resolved;
                    Location currentLocation = lastLocation;
                    if (currentLocation != null) {
                        locationState = new LocationState(
                                true,
                                true,
                                currentLocation.getLatitude(),
                                currentLocation.getLongitude(),
                                currentLocation.hasAccuracy() ? currentLocation.getAccuracy() : Float.NaN,
                                currentLocation.hasAltitude() ? currentLocation.getAltitude() : Double.NaN,
                                currentLocation.getTime(),
                                region,
                                System.currentTimeMillis());
                    }
                }
            } catch (Exception exception) {
                Log.w(TAG, "reverse geocoding unavailable", exception);
            }
        });
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void startPublisher() {
        if (publishRunnable != null) {
            return;
        }
        publishRunnable = new Runnable() {
            @Override
            public void run() {
                publishCurrentMetrics();
                if (handler != null) {
                    handler.postDelayed(this, 1000L);
                }
            }
        };
        handler.post(publishRunnable);
    }

    private void publishCurrentMetrics() {
        checkDiagnosticExportRequest();
        if (websocketClient == null || sampleCount == 0L || !websocketClient.isOpen()) {
            return;
        }
        long sampleAgeMillis = System.currentTimeMillis() - lastSampleAtMillis;
        if (sampleAgeMillis < 0L || sampleAgeMillis > SENSOR_STALE_TIMEOUT_MS) {
            return;
        }
        try {
            long timestampMillis = System.currentTimeMillis();
            boolean sent = websocketClient.send(buildPayload(timestampMillis).toString());
            if (sampleCount % 10L == 0L) {
                Log.i(TAG, "publish samples=" + sampleCount + " sent=" + sent
                        + " pga=" + computationEngine.getCurrent().pga);
            }
        } catch (Exception exception) {
            lastError = "payload-" + exception.getClass().getSimpleName();
            Log.e(TAG, "payload failed", exception);
        }
    }

    private JSONObject buildPayload(long timestampMillis) throws Exception {
        SeisMetrics metrics = computationEngine.getCurrent();
        SeisMetrics maximum = computationEngine.getMaximum();
        JSONObject payload = new JSONObject();
        boolean privateStation = getSharedPreferences(MainActivity.PREFERENCES, MODE_PRIVATE)
                .getBoolean(MainActivity.PREF_PRIVATE_STATION, true);
        String uuid = identityManager.getUuid();
        Location location = lastLocation;
        if (privateStation) {
            payload.put("region", uuid.substring(uuid.lastIndexOf('-') + 1));
            payload.put("latitude", 0d);
            payload.put("longitude", 0d);
        } else {
            if (location == null || region.trim().isEmpty()) {
                throw new IllegalStateException("public location is unavailable");
            }
            payload.put("region", region);
            payload.put("latitude", location.getLatitude());
            payload.put("longitude", location.getLongitude());
        }
        payload.put("eUUID", identityManager.getEncryptedUuid(timestampMillis));
        payload.put("userAgent", USER_AGENT);
        payload.put("version", 33);
        putMetrics(payload, metrics, maximum);
        payload.put("timestamp", isoTimestamp(timestampMillis));
        payload.put("private", privateStation);
        payload.put("error_code", new JSONArray());
        return payload;
    }

    private void putMetrics(JSONObject payload, SeisMetrics metrics, SeisMetrics maximum) throws Exception {
        payload.put("PGA", metrics.pga);
        payload.put("PGV", metrics.pgv);
        payload.put("PGD", metrics.pgd);
        payload.put("PGA_EW", metrics.pgaAxes[0]);
        payload.put("PGA_NS", metrics.pgaAxes[1]);
        payload.put("PGA_UD", metrics.pgaAxes[2]);
        payload.put("PGV_EW", metrics.pgvAxes[0]);
        payload.put("PGV_NS", metrics.pgvAxes[1]);
        payload.put("PGV_UD", metrics.pgvAxes[2]);
        payload.put("PGD_EW", metrics.pgdAxes[0]);
        payload.put("PGD_NS", metrics.pgdAxes[1]);
        payload.put("PGD_UD", metrics.pgdAxes[2]);
        payload.put("Max_PGA", maximum.pga);
        payload.put("Max_PGV", maximum.pgv);
        payload.put("Max_PGD", maximum.pgd);
        payload.put("Max_PGA_EW", maximum.pgaAxes[0]);
        payload.put("Max_PGA_NS", maximum.pgaAxes[1]);
        payload.put("Max_PGA_UD", maximum.pgaAxes[2]);
        payload.put("Max_PGV_EW", maximum.pgvAxes[0]);
        payload.put("Max_PGV_NS", maximum.pgvAxes[1]);
        payload.put("Max_PGV_UD", maximum.pgvAxes[2]);
        payload.put("Max_PGD_EW", maximum.pgdAxes[0]);
        payload.put("Max_PGD_NS", maximum.pgdAxes[1]);
        payload.put("Max_PGD_UD", maximum.pgdAxes[2]);
        payload.put("Shindo", jmaLabel(metrics.jmaIntensity));
        payload.put("Max_Shindo", jmaLabel(maximum.jmaIntensity));
        payload.put("CalcShindo", metrics.jmaIntensity);
        payload.put("Max_CalcShindo", maximum.jmaIntensity);
        payload.put("Intensity", metrics.cnIntensity);
        payload.put("Max_Intensity", maximum.cnIntensity);
        payload.put("LPGM", metrics.lpgm);
        payload.put("Max_LPGM", maximum.lpgm);
        payload.put("Sva30", metrics.sva30);
        payload.put("Max_Sva30", maximum.sva30);
    }

    private static String jmaLabel(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value < -2.9) {
            return "0";
        }
        if (value < 0.5) return "0";
        if (value < 1.5) return "1";
        if (value < 2.5) return "2";
        if (value < 3.5) return "3";
        if (value < 4.5) return "4";
        if (value < 5.0) return "5弱";
        if (value < 5.5) return "5強";
        if (value < 6.0) return "6弱";
        if (value < 6.5) return "6強";
        return "7";
    }

    private static String isoTimestamp(long timestampMillis) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(timestampMillis));
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        synchronized (snapshotLock) {
            if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
                float measuredX = event.values[0];
                float measuredY = event.values[1];
                float measuredZ = event.values[2];
                accelerometerX = measuredX;
                accelerometerY = measuredY;
                accelerometerZ = measuredZ;
                accelerometerTimestampNanos = event.timestamp;
                if (gravityTimestampNanos == 0L) {
                    gravityX = measuredX;
                    gravityY = measuredY;
                    gravityZ = measuredZ;
                } else {
                    double deltaSeconds = (event.timestamp - gravityTimestampNanos) / 1_000_000_000.0;
                    double alpha = Math.exp(-Math.max(0.0, deltaSeconds)
                            / GRAVITY_TIME_CONSTANT_SECONDS);
                    gravityX = (float) (alpha * gravityX + (1.0 - alpha) * measuredX);
                    gravityY = (float) (alpha * gravityY + (1.0 - alpha) * measuredY);
                    gravityZ = (float) (alpha * gravityZ + (1.0 - alpha) * measuredZ);
                }
                gravityTimestampNanos = event.timestamp;
                linearX = quantizeBrowserSensor(measuredX - gravityX);
                linearY = quantizeBrowserSensor(measuredY - gravityY);
                linearZ = quantizeBrowserSensor(measuredZ - gravityZ);
                if (measurementActive) {
                    addComputationSample(event.timestamp, linearX, linearY, linearZ);
                }
            } else if (event.sensor.getType() == Sensor.TYPE_ROTATION_VECTOR) {
                float[] rotationMatrix = new float[9];
                float[] orientation = new float[3];
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);
                SensorManager.getOrientation(rotationMatrix, orientation);
                alpha = normalizeDegrees((float) Math.toDegrees(orientation[0]));
                beta = (float) Math.toDegrees(orientation[1]);
                gamma = (float) Math.toDegrees(orientation[2]);
                absolute = true;
            }
        }
    }

    private static float quantizeBrowserSensor(float value) {
        return Math.round(value / BROWSER_SENSOR_QUANTUM_MPS2) * BROWSER_SENSOR_QUANTUM_MPS2;
    }

    private void addComputationSample(long timestampNanos, float x, float y, float z) {
        SeisMetrics currentMetrics = computationEngine.addSample(new SensorSample(
                timestampNanos,
                x * 100.0,
                y * 100.0,
                z * 100.0,
                gravityX,
                gravityY,
                gravityZ));
        ComputationDiagnostics diagnostics = computationEngine.getDiagnostics(timestampNanos);
        diagnosticRecorder.add(
                timestampNanos,
                x,
                y,
                z,
                accelerometerX,
                accelerometerY,
                accelerometerZ,
                accelerometerTimestampNanos,
                gravityX,
                gravityY,
                gravityZ,
                gravityTimestampNanos,
                diagnostics.actualIntervalMs,
                diagnostics,
                currentMetrics);
        sampleCount++;
        lastSampleAtMillis = System.currentTimeMillis();
        MetricsState nextMetrics = new MetricsState(
                x,
                y,
                z,
                currentMetrics,
                computationEngine.getMaximum(),
                lastSampleAtMillis);
        metricsState = nextMetrics;
        updateStateTime();
        if (sampleCount == 1L) {
            Log.i(TAG, "first sensor sample timestamp=" + timestampNanos);
        }
    }

    private static float normalizeDegrees(float degrees) {
        float normalized = degrees % 360f;
        return normalized < 0f ? normalized + 360f : normalized;
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    private String snapshotJson() {
        synchronized (snapshotLock) {
            return "{"
                    + "\"x\":" + number(linearX) + ","
                    + "\"y\":" + number(linearY) + ","
                    + "\"z\":" + number(linearZ) + ","
                    + "\"gx\":" + number(gravityX) + ","
                    + "\"gy\":" + number(gravityY) + ","
                    + "\"gz\":" + number(gravityZ) + ","
                    + "\"alpha\":" + number(alpha) + ","
                    + "\"beta\":" + number(beta) + ","
                    + "\"gamma\":" + number(gamma) + ","
                    + "\"absolute\":" + absolute
                    + "}";
        }
    }

    private String locationJson() {
        Location location = lastLocation;
        if (location == null) {
            return "{\"available\":false}";
        }
        return "{"
                + "\"available\":true,"
                + "\"latitude\":" + number(location.getLatitude()) + ","
                + "\"longitude\":" + number(location.getLongitude()) + ","
                + "\"accuracy\":" + number(location.hasAccuracy() ? location.getAccuracy() : Double.NaN) + ","
                + "\"altitude\":" + number(location.hasAltitude() ? location.getAltitude() : Double.NaN) + ","
                + "\"timestamp\":" + location.getTime()
                + "}";
    }

    private static String emptySnapshotJson() {
        return "{\"x\":0,\"y\":0,\"z\":0,\"gx\":0,\"gy\":0,\"gz\":0,"
                + "\"alpha\":null,\"beta\":null,\"gamma\":null,\"absolute\":false}";
    }

    private static String number(float value) {
        return Float.isFinite(value) ? String.format(Locale.US, "%.7f", value) : "null";
    }

    private static String number(double value) {
        return Double.isFinite(value) ? String.format(Locale.US, "%.7f", value) : "null";
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("用于持续采集地面振动传感器数据");
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent openPendingIntent = PendingIntent.getActivity(
                this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stopIntent = new Intent(this, SensorForegroundService.class).setAction(ACTION_STOP);
        PendingIntent stopPendingIntent = PendingIntent.getService(
                this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder
                .setSmallIcon(R.drawable.ic_stat_seis)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_text))
                .setContentIntent(openPendingIntent)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(new Notification.Action.Builder(
                        null, getString(R.string.notification_stop), stopPendingIntent).build())
                .build();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        if (!measurementActive) {
            return;
        }
        String action = offlineMeasurement ? ACTION_RESUME_OFFLINE : ACTION_RESUME_MEASUREMENT;
        Intent restartIntent = new Intent(this, SensorForegroundService.class).setAction(action);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(restartIntent);
            } else {
                startService(restartIntent);
            }
        } catch (RuntimeException exception) {
            Log.e(TAG, "measurement service restart failed", exception);
        }
    }

    @Override
    public void onDestroy() {
        if (offlineMeasurement && !offlineResultSaved) {
            finishOfflineMeasurement();
        }
        if (publishRunnable != null && handler != null) {
            handler.removeCallbacks(publishRunnable);
        }
        if (websocketClient != null) {
            websocketClient.dispose();
        }
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        if (locationManager != null) {
            try {
                locationManager.removeUpdates(locationListener);
            } catch (SecurityException ignored) {
            }
        }
        if (geocoderExecutor != null) {
            geocoderExecutor.shutdownNow();
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        if (current == this) {
            current = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
