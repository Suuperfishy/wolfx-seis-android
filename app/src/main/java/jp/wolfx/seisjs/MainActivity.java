package jp.wolfx.seisjs;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public final class MainActivity extends Activity {
    public static final String PREFERENCES = "wolfx_seis_preferences";
    public static final String PREF_SERVICE_STARTED = "sensor_service_started";
    public static final String PREF_PRIVATE_STATION = "private_station";
    public static final String PREF_AUTOMATIC_LOCATION = "automatic_location";
    public static final String PREF_HAS_MANUAL_LOCATION = "has_manual_location";
    public static final String PREF_MANUAL_LATITUDE = "manual_latitude";
    public static final String PREF_MANUAL_LONGITUDE = "manual_longitude";
    public static final String PREF_AUTO_RESTORE = "auto_restore";

    private static final int REQUEST_LOCATION = 1001;
    private static final int REQUEST_NOTIFICATIONS = 1002;
    private static final int REQUEST_EXPORT_DIAGNOSTICS = 1003;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private StationSettings stationSettings;
    private TextView statusText;
    private MetricsPanelView metricsPanel;
    private TextView locationText;
    private TextView jsonPreviewText;
    private TextView stationText;
    private Button serviceButton;
    private Switch privateSwitch;
    private Switch automaticLocationSwitch;
    private Switch autoRestoreSwitch;
    private boolean pendingStart;
    private Runnable refreshRunnable;
    private String pendingExportContent;
    private String pendingExportMimeType;
    private String pendingExportFileName;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        stationSettings = SensorForegroundService.getStationSettings(this);
        buildNativeUi();
        requestRequiredPermissionsIfNeeded();
        startRefreshLoop();
        handleDebugIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDebugIntent(intent);
    }

    private void handleDebugIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        if (intent.getBooleanExtra("debug_clear_diagnostics", false)) {
            SensorForegroundService.clearDiagnostics();
        }
        if (intent.getBooleanExtra("debug_start_measurement", false)) {
            handler.postDelayed(() -> SensorForegroundService.startMeasurement(this), 500L);
        }
        String export = intent.getStringExtra("debug_export_diagnostics");
        if ("json".equals(export) || "csv".equals(export)) {
            handler.postDelayed(() -> writeDebugDiagnostics(export), 500L);
        }
    }

    private void writeDebugDiagnostics(String format) {
        String content = "json".equals(format)
                ? SensorForegroundService.getDiagnosticsJson()
                : SensorForegroundService.getDiagnosticsCsv();
        File output = new File(getFilesDir(), "wolfx-seis-diagnostics." + format);
        try (FileOutputStream stream = new FileOutputStream(output)) {
            stream.write(content.getBytes(StandardCharsets.UTF_8));
            stream.flush();
            Log.d("WolfxSeisDebug", "diagnostics written " + output + " bytes=" + output.length());
        } catch (Exception exception) {
            Log.e("WolfxSeisDebug", "diagnostics export failed", exception);
        }
    }

    private void buildNativeUi() {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(Color.rgb(243, 245, 247));
        scrollView.setFillViewport(true);
        scrollView.setFocusableInTouchMode(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFocusableInTouchMode(true);
        root.setPadding(28, 28, 28, 28);
        scrollView.addView(root);

        TextView title = text("Wolfx SeisJS", 27, Color.rgb(20, 33, 61));
        root.addView(title, params(-1, 0, 0, 0, 0, 18));

        statusText = text("服务状态：读取中", 15, Color.DKGRAY);
        root.addView(section("运行状态", statusText));

        serviceButton = new Button(this);
        serviceButton.setText("开始测量");
        serviceButton.setOnClickListener(view -> toggleMeasurement());
        root.addView(serviceButton, params(-1, 0, 0, 0, 0, 14));

        metricsPanel = new MetricsPanelView(this);
        root.addView(section("指标", metricsPanel));

        jsonPreviewText = text("尚未生成上报 JSON", 12, Color.rgb(70, 70, 70));
        jsonPreviewText.setTypeface(android.graphics.Typeface.MONOSPACE);
        root.addView(section("调试与上报", jsonPreviewText));
        LinearLayout debugActions = new LinearLayout(this);
        debugActions.setOrientation(LinearLayout.VERTICAL);
        debugActions.addView(actionButton("生成 / 复制上报 JSON", view -> exportUploadJson()),
                params(-1, 0, 0, 0, 0, 4));
        debugActions.addView(actionButton("测试 JMA 震度计算", view -> runJmaTest()),
                params(-1, 0, 0, 0, 0, 4));
        debugActions.addView(actionButton("测试上报当前 JSON", view -> testUpload()),
                params(-1, 0, 0, 0, 0, 4));
        debugActions.addView(actionButton("导出诊断 JSON（原始+中间结果）",
                        view -> exportDiagnostics("json")),
                params(-1, 0, 0, 0, 0, 4));
        debugActions.addView(actionButton("导出诊断 CSV",
                        view -> exportDiagnostics("csv")),
                params(-1, 0, 0, 0, 0, 4));
        debugActions.addView(actionButton("清空诊断记录", view -> {
            SensorForegroundService.clearDiagnostics();
            toast("诊断记录已清空");
        }), params(-1, 0, 0, 0, 0, 4));
        root.addView(debugActions, params(-1, 0, 0, 0, 0, 14));

        locationText = text("定位状态：等待服务", 15, Color.rgb(55, 55, 55));
        root.addView(section("定位状态", locationText));

        stationText = text("测站设置：读取中", 14, Color.rgb(70, 70, 70));
        root.addView(section("测站信息", stationText));

        LinearLayout settings = new LinearLayout(this);
        settings.setOrientation(LinearLayout.VERTICAL);
        settings.setPadding(20, 14, 20, 14);
        settings.setBackgroundColor(Color.WHITE);

        privateSwitch = settingSwitch("私密测站（不上传真实位置）", stationSettings.privateStation);
        privateSwitch.setOnCheckedChangeListener((button, checked) -> {
            SensorForegroundService.setPrivateStation(this, checked);
            refreshUi();
        });
        settings.addView(privateSwitch, params(-1, 0, 0, 0, 0, 8));

        automaticLocationSwitch = settingSwitch("自动获取位置", stationSettings.automaticLocation);
        automaticLocationSwitch.setOnCheckedChangeListener((button, checked) -> {
            SensorForegroundService.setAutomaticLocation(this, checked);
            if (checked && !hasLocationPermission()) {
                requestLocationPermission(false);
            }
            refreshUi();
        });
        settings.addView(automaticLocationSwitch, params(-1, 0, 0, 0, 0, 8));

        autoRestoreSwitch = settingSwitch("开机自动恢复测量", stationSettings.autoRestore);
        autoRestoreSwitch.setOnCheckedChangeListener((button, checked) ->
                SensorForegroundService.setAutoRestore(this, checked));
        settings.addView(autoRestoreSwitch, params(-1, 0, 0, 0, 0, 8));

        Button manualLocation = actionButton("手动设置纬度和经度", view -> showManualLocationDialog());
        settings.addView(manualLocation, params(-1, 0, 0, 4, 0, 4));
        Button refreshLocation = actionButton("自动获取位置", view -> refreshLocation());
        settings.addView(refreshLocation, params(-1, 0, 0, 4, 0, 4));
        Button importUuid = actionButton("导入 UUID", view -> showImportUuidDialog());
        settings.addView(importUuid, params(-1, 0, 0, 4, 0, 4));
        Button copyUuid = actionButton("复制 UUID", view -> copyUuid());
        settings.addView(copyUuid, params(-1, 0, 0, 4, 0, 4));
        Button calibration = actionButton("传感器校准", view -> showCalibrationDialog());
        settings.addView(calibration, params(-1, 0, 0, 4, 0, 4));
        Button battery = actionButton("电池优化设置", view -> openBatterySettings());
        settings.addView(battery, params(-1, 0, 0, 4, 0, 4));

        LinearLayout settingsOuter = new LinearLayout(this);
        settingsOuter.setOrientation(LinearLayout.VERTICAL);
        settingsOuter.setPadding(0, 0, 0, 16);
        TextView heading = text("设置", 15, Color.rgb(21, 101, 192));
        heading.setPadding(20, 16, 20, 8);
        settingsOuter.addView(heading);
        settingsOuter.addView(settings);
        root.addView(settingsOuter);

        setContentView(scrollView);
        scrollView.post(() -> {
            scrollView.fullScroll(View.FOCUS_UP);
            scrollView.requestFocus();
        });
    }

    private Switch settingSwitch(String label, boolean checked) {
        Switch result = new Switch(this);
        result.setText(label);
        result.setTextSize(15);
        result.setTextColor(Color.DKGRAY);
        result.setChecked(checked);
        return result;
    }

    private Button actionButton(String label, View.OnClickListener listener) {
        Button result = new Button(this);
        result.setText(label);
        result.setOnClickListener(listener);
        return result;
    }

    private LinearLayout section(String title, View content) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(20, 14, 20, 14);
        container.setBackgroundColor(Color.WHITE);
        TextView heading = text(title, 15, Color.rgb(21, 101, 192));
        container.addView(heading, params(-1, 0, 0, 0, 0, 8));
        container.addView(content, params(-1, 0, 0, 0, 0, 0));
        container.setLayoutParams(params(-1, 0, 0, 0, 0, 16));
        return container;
    }

    private TextView text(String value, int size, int color) {
        TextView result = new TextView(this);
        result.setText(value);
        result.setTextSize(size);
        result.setTextColor(color);
        return result;
    }

    private LinearLayout.LayoutParams params(int width, int height, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams result = new LinearLayout.LayoutParams(width, height == 0
                ? LinearLayout.LayoutParams.WRAP_CONTENT : height);
        result.setMargins(left, top, right, bottom);
        return result;
    }

    private void startRefreshLoop() {
        refreshRunnable = new Runnable() {
            @Override
            public void run() {
                refreshUi();
                handler.postDelayed(this, 1000L);
            }
        };
        handler.post(refreshRunnable);
    }

    private void refreshUi() {
        ServiceState service = SensorForegroundService.getServiceState();
        MetricsState metrics = SensorForegroundService.getMetricsState();
        LocationState location = SensorForegroundService.getLocationState();
        ConnectionState connection = SensorForegroundService.getConnectionStateSnapshot();
        stationSettings = SensorForegroundService.getStationSettings(this);

        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date());
        statusText.setText(
                "服务器连接：" + connectionLabel(connection.state)
                        + "\n传感器状态：" + (service.sensorsRegistered ? "采集中" : "未注册")
                        + "\n定位状态：" + locationLabel(location)
                        + "\n前台服务：" + (service.foreground ? "运行中" : "未运行")
                        + "\n采样数：" + service.sampleCount
                        + "\n采样率：" + String.format(Locale.US, "%.1f Hz", service.sampleRateHz)
                        + "\n当前时间：" + now
                        + "\n当前版本：v" + stationSettings.version
                        + (connection.error.isEmpty() ? "" : "\n状态信息：" + connection.error));
        serviceButton.setText(service.running ? "停止测量" : "开始测量");

        metricsPanel.setState(metrics);
        if (jsonPreviewText != null) {
            jsonPreviewText.setText("当前 JSON：点击按钮生成\n实时 JMA："
                    + jmaLabel(metrics.current.jmaIntensity)
                    + "，最大 JMA：" + jmaLabel(metrics.maximum.jmaIntensity)
                    + "\n诊断样本：" + SensorForegroundService.getDiagnosticsSampleCount());
        }

        locationText.setText(formatLocation(location));
        stationText.setText(
                "UUID 尾部：" + stationSettings.uuidTail
                        + "\n完整 UUID：" + stationSettings.uuid
                        + "\n模式：" + (stationSettings.privateStation ? "私密测站" : "公开测站")
                        + "\n位置来源：" + (stationSettings.automaticLocation ? "自动定位" : "手动设置")
                        + "\n地区：" + (location.region.isEmpty() ? "未解析" : location.region));
    }

    private String connectionLabel(String state) {
        if ("ConnectOpen".equals(state)) return "已连接";
        if ("Connecting".equals(state)) return "连接中";
        if ("ConnectError".equals(state)) return "连接错误";
        return "未连接";
    }

    private String locationLabel(LocationState location) {
        if (!location.available) return location.automatic ? "等待定位" : "未设置";
        return location.automatic ? "已定位" : "手动坐标";
    }

    private String formatLocation(LocationState location) {
        if (!location.available) {
            return "定位状态：" + (location.automatic ? "等待定位" : "未设置手动坐标");
        }
        return String.format(Locale.US,
                "定位状态：%s\n纬度：%.6f\n经度：%.6f\n精度：%s\n海拔：%s\n地区：%s",
                location.automatic ? "自动定位" : "手动坐标",
                location.latitude,
                location.longitude,
                Float.isFinite(location.accuracy)
                        ? String.format(Locale.US, "%.1f m", location.accuracy) : "未知",
                Double.isFinite(location.altitude)
                        ? String.format(Locale.US, "%.1f m", location.altitude) : "未知",
                location.region.isEmpty() ? "未解析" : location.region);
    }

    private String jmaLabel(double value) {
        if (!Double.isFinite(value) || value < 0.0) return "-";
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

    private void toggleMeasurement() {
        if (SensorForegroundService.getServiceState().running) {
            SensorForegroundService.stopMeasurement(this);
            return;
        }
        pendingStart = true;
        requestRequiredPermissionsIfNeeded();
        if (hasRequiredPermissions()) {
            SensorForegroundService.startMeasurement(this);
            pendingStart = false;
            maybeRequestBatteryExemption();
        }
    }

    private void requestRequiredPermissionsIfNeeded() {
        if (stationSettings == null) {
            stationSettings = SensorForegroundService.getStationSettings(this);
        }
        if (stationSettings.automaticLocation && !hasLocationPermission()) {
            requestLocationPermission(pendingStart);
            return;
        }
        requestNotificationPermissionIfNeeded();
        if (pendingStart && hasRequiredPermissions()) {
            SensorForegroundService.startMeasurement(this);
            pendingStart = false;
        }
    }

    private void requestLocationPermission(boolean startAfter) {
        pendingStart = startAfter;
        requestPermissions(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        }, REQUEST_LOCATION);
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
        }
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasRequiredPermissions() {
        return (!stationSettings.automaticLocation || hasLocationPermission())
                && (Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED);
    }

    private void refreshLocation() {
        SensorForegroundService.setAutomaticLocation(this, true);
        if (!hasLocationPermission()) {
            requestLocationPermission(false);
            return;
        }
        if (!SensorForegroundService.getServiceState().running) {
            pendingStart = true;
            SensorForegroundService.startMeasurement(this);
        }
    }

    private void exportUploadJson() {
        String json = SensorForegroundService.getCurrentUploadJson();
        jsonPreviewText.setText(json);
        ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (manager != null) {
            manager.setPrimaryClip(ClipData.newPlainText("SeisJS upload JSON", json));
        }
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("application/json");
        share.putExtra(Intent.EXTRA_TEXT, json);
        startActivity(Intent.createChooser(share, "导出上报 JSON"));
    }

    private void runJmaTest() {
        JmaTestResult result = SensorForegroundService.runJmaSelfTest(this);
        new AlertDialog.Builder(this)
                .setTitle("JMA 测试结果")
                .setMessage(String.format(Locale.US,
                        "合成 60 Hz 正弦振动测试\n样本数：%d\nPGA：%.3f Gal\nPGV：%.3f cm/s\nJMA 计测震度：%.1f\n标签：%s",
                        result.sampleCount, result.pga, result.pgv, result.intensity,
                        jmaLabel(result.intensity)))
                .setPositiveButton("复制结果", (dialog, which) -> {
                    ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (manager != null) {
                        manager.setPrimaryClip(ClipData.newPlainText(
                                "JMA test", String.format(Locale.US,
                                        "intensity=%.1f,pga=%.3f,pgv=%.3f,samples=%d",
                                        result.intensity, result.pga, result.pgv, result.sampleCount)));
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void testUpload() {
        boolean sent = SensorForegroundService.sendTestUpload();
        toast(sent ? "测试 JSON 已发送" : "发送失败：服务未连接或没有样本");
    }

    private void exportDiagnostics(String format) {
        boolean json = "json".equals(format);
        pendingExportContent = json
                ? SensorForegroundService.getDiagnosticsJson()
                : SensorForegroundService.getDiagnosticsCsv();
        pendingExportMimeType = json ? "application/json" : "text/csv";
        pendingExportFileName = "wolfx-seis-diagnostics-"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date())
                + (json ? ".json" : ".csv");
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(pendingExportMimeType);
        intent.putExtra(Intent.EXTRA_TITLE, pendingExportFileName);
        try {
            startActivityForResult(intent, REQUEST_EXPORT_DIAGNOSTICS);
        } catch (RuntimeException exception) {
            toast("无法打开文件保存器");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_EXPORT_DIAGNOSTICS) {
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null
                || pendingExportContent == null) {
            toast("已取消导出");
            return;
        }
        try (OutputStream output = getContentResolver().openOutputStream(data.getData())) {
            if (output == null) {
                throw new IllegalStateException("output unavailable");
            }
            output.write(pendingExportContent.getBytes(StandardCharsets.UTF_8));
            output.flush();
            toast("诊断文件已保存");
        } catch (Exception exception) {
            toast("保存失败：" + exception.getClass().getSimpleName());
        } finally {
            pendingExportContent = null;
            pendingExportMimeType = null;
            pendingExportFileName = null;
        }
    }

    private void showManualLocationDialog() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = 24;
        content.setPadding(padding, 0, padding, 0);
        EditText latitude = new EditText(this);
        latitude.setHint("纬度（-90 到 90）");
        latitude.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED
                | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText longitude = new EditText(this);
        longitude.setHint("经度（-180 到 180）");
        longitude.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED
                | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        content.addView(latitude, params(-1, 0, 0, 8, 0, 4));
        content.addView(longitude, params(-1, 0, 0, 4, 0, 0));
        new AlertDialog.Builder(this)
                .setTitle("手动设置纬度和经度")
                .setView(content)
                .setPositiveButton("保存", (dialog, which) -> {
                    try {
                        double lat = Double.parseDouble(latitude.getText().toString().trim());
                        double lon = Double.parseDouble(longitude.getText().toString().trim());
                        if (!SensorForegroundService.setManualLocation(this, lat, lon)) {
                            toast("坐标范围无效");
                        }
                    } catch (NumberFormatException exception) {
                        toast("请输入有效坐标");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showImportUuidDialog() {
        EditText input = new EditText(this);
        input.setHint("xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx");
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("导入 UUID")
                .setMessage("导入后将作为当前测站身份使用")
                .setView(input)
                .setPositiveButton("导入", (dialog, which) -> {
                    if (!SensorForegroundService.importUuid(this, input.getText().toString().trim())) {
                        toast("UUID 格式无效");
                    } else {
                        toast("UUID 已导入");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showCalibrationDialog() {
        CalibrationView calibrationView = new CalibrationView(this);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("传感器校准")
                .setView(calibrationView)
                .setPositiveButton("完成", null)
                .create();
        Runnable updater = new Runnable() {
            @Override
            public void run() {
                if (!dialog.isShowing()) {
                    return;
                }
                SensorSnapshot sensor = SensorForegroundService.getSensorSnapshot();
                float norm = (float) Math.sqrt(
                        sensor.gravityX * sensor.gravityX
                                + sensor.gravityY * sensor.gravityY
                                + sensor.gravityZ * sensor.gravityZ);
                float tilt = Float.isFinite(norm) && norm > 0.01f
                        ? (float) Math.toDegrees(Math.acos(Math.max(-1.0,
                        Math.min(1.0, sensor.gravityZ / norm)))) : 90f;
                boolean horizontal = Float.isFinite(norm) && Math.abs(norm - 9.80665f) < 1.2f
                        && tilt < 3.0f;
                float headingError = Float.isFinite(sensor.alpha)
                        ? Math.min(Math.abs(sensor.alpha), Math.abs(360f - sensor.alpha)) : 180f;
                calibrationView.setSensor(sensor, horizontal, headingError);
                handler.postDelayed(this, 100L);
            }
        };
        dialog.setOnShowListener(ignored -> handler.post(updater));
        dialog.setOnDismissListener(ignored -> handler.removeCallbacks(updater));
        dialog.show();
    }

    private void copyUuid() {
        StationSettings settings = SensorForegroundService.getStationSettings(this);
        ClipboardManager manager = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (manager != null) {
            manager.setPrimaryClip(ClipData.newPlainText("UUID", settings.uuid));
            toast("UUID 已复制");
        }
    }

    private void maybeRequestBatteryExemption() {
        if (Build.VERSION.SDK_INT < 23) return;
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        if (powerManager == null || powerManager.isIgnoringBatteryOptimizations(getPackageName())) return;
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (RuntimeException ignored) {
        }
    }

    private void openBatterySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (RuntimeException ignored) {
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_LOCATION) {
            if (hasLocationPermission()) {
                requestNotificationPermissionIfNeeded();
                if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED) {
                    if (pendingStart) {
                        SensorForegroundService.startMeasurement(this);
                        pendingStart = false;
                    }
                }
            } else {
                pendingStart = false;
                toast("需要定位权限才能继续");
            }
        } else if (requestCode == REQUEST_NOTIFICATIONS && pendingStart) {
            if (hasRequiredPermissions()) {
                SensorForegroundService.startMeasurement(this);
                pendingStart = false;
            } else {
                pendingStart = false;
                toast("需要通知权限才能显示前台服务状态");
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (refreshRunnable != null) {
            handler.removeCallbacks(refreshRunnable);
        }
        super.onDestroy();
    }
}
