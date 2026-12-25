package jp.wolfx.seisjs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.Locale;
import java.util.TimeZone;

final class DiagnosticRecorder {
    private static final int MAX_SAMPLES = 15_000;
    private final Deque<Entry> entries = new ArrayDeque<>();

    synchronized void clear() {
        entries.clear();
    }

    synchronized int size() {
        return entries.size();
    }

    synchronized void add(
            long timestampNanos,
            float linearX,
            float linearY,
            float linearZ,
            float accelerometerX,
            float accelerometerY,
            float accelerometerZ,
            long accelerometerTimestampNanos,
            float gravityX,
            float gravityY,
            float gravityZ,
            long gravityTimestampNanos,
            double actualIntervalMs,
            ComputationDiagnostics diagnostics,
            SeisMetrics metrics) {
        if (entries.size() >= MAX_SAMPLES) {
            entries.removeFirst();
        }
        entries.addLast(new Entry(
                timestampNanos,
                linearX, linearY, linearZ,
                accelerometerX, accelerometerY, accelerometerZ, accelerometerTimestampNanos,
                gravityX, gravityY, gravityZ, gravityTimestampNanos,
                actualIntervalMs, diagnostics, metrics));
    }

    synchronized String toJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("format", "wolfx-seis-native-diagnostics-v1");
            root.put("source", "android-native");
            root.put("algorithm", "Wolfx SeisJS computation compatible replay");
            root.put("createdAt", isoTimestamp(System.currentTimeMillis()));
            root.put("sampleCount", entries.size());
            JSONArray samples = new JSONArray();
            for (Entry entry : entries) {
                samples.put(entry.toJson());
            }
            root.put("samples", samples);
            return root.toString(2);
        } catch (Exception exception) {
            return "{\"error\":" + JSONObject.quote(exception.toString()) + "}";
        }
    }

    synchronized String toCsv() {
        StringBuilder builder = new StringBuilder(Math.max(1024, entries.size() * 420));
        builder.append("timestampNanos,linearX_mps2,linearY_mps2,linearZ_mps2,linearX_Gal,linearY_Gal,linearZ_Gal,")
                .append("accelerometerX_mps2,accelerometerY_mps2,accelerometerZ_mps2,accelerometerTimestampNanos,")
                .append("gravityX_mps2,gravityY_mps2,gravityZ_mps2,gravityTimestampNanos,actualIntervalMs,sampleRateHz,")
                .append("filteredX_Gal,filteredY_Gal,filteredZ_Gal,filteredVelocityX_cmps,filteredVelocityY_cmps,filteredVelocityZ_cmps,")
                .append("filteredDisplacementX_cm,filteredDisplacementY_cm,filteredDisplacementZ_cm,pga_Gal,pgv_cmps,pgd_cm,")
                .append("jmaIntensity,jmaRequiredSamples,jmaWindowSamples,jmaThresholdAmplitudeGal,jmaRawIntensity\n");
        for (Entry entry : entries) {
            ComputationDiagnostics d = entry.diagnostics;
            SeisMetrics m = entry.metrics;
            builder.append(entry.timestampNanos).append(',')
                    .append(entry.linearX).append(',').append(entry.linearY).append(',').append(entry.linearZ).append(',')
                    .append(entry.linearX * 100.0f).append(',').append(entry.linearY * 100.0f).append(',').append(entry.linearZ * 100.0f).append(',')
                    .append(entry.accelerometerX).append(',').append(entry.accelerometerY).append(',').append(entry.accelerometerZ).append(',')
                    .append(entry.accelerometerTimestampNanos).append(',')
                    .append(entry.gravityX).append(',').append(entry.gravityY).append(',').append(entry.gravityZ).append(',')
                    .append(entry.gravityTimestampNanos).append(',').append(number(entry.actualIntervalMs)).append(',')
                    .append(number(d.sampleRateHz)).append(',')
                    .append(number(d.filteredAccelerationGal[0])).append(',').append(number(d.filteredAccelerationGal[1])).append(',').append(number(d.filteredAccelerationGal[2])).append(',')
                    .append(number(d.filteredVelocityCmPerSecond[0])).append(',').append(number(d.filteredVelocityCmPerSecond[1])).append(',').append(number(d.filteredVelocityCmPerSecond[2])).append(',')
                    .append(number(d.filteredDisplacementCm[0])).append(',').append(number(d.filteredDisplacementCm[1])).append(',').append(number(d.filteredDisplacementCm[2])).append(',')
                    .append(number(m.pga)).append(',').append(number(m.pgv)).append(',').append(number(m.pgd)).append(',')
                    .append(number(m.jmaIntensity)).append(',').append(d.jmaRequiredSamples).append(',').append(d.jmaWindowSamples).append(',')
                    .append(number(d.jmaThresholdAmplitudeGal)).append(',').append(number(d.jmaRawIntensity)).append('\n');
        }
        return builder.toString();
    }

    private static String number(double value) {
        return Double.isFinite(value) ? String.format(Locale.US, "%.9f", value) : "";
    }

    private static String isoTimestamp(long timestampMillis) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US);
        format.setTimeZone(TimeZone.getDefault());
        return format.format(new Date(timestampMillis));
    }

    private static final class Entry {
        final long timestampNanos;
        final float linearX;
        final float linearY;
        final float linearZ;
        final float accelerometerX;
        final float accelerometerY;
        final float accelerometerZ;
        final long accelerometerTimestampNanos;
        final float gravityX;
        final float gravityY;
        final float gravityZ;
        final long gravityTimestampNanos;
        final double actualIntervalMs;
        final ComputationDiagnostics diagnostics;
        final SeisMetrics metrics;

        Entry(long timestampNanos, float linearX, float linearY, float linearZ,
                float accelerometerX, float accelerometerY, float accelerometerZ,
                long accelerometerTimestampNanos, float gravityX, float gravityY, float gravityZ,
                long gravityTimestampNanos, double actualIntervalMs,
                ComputationDiagnostics diagnostics, SeisMetrics metrics) {
            this.timestampNanos = timestampNanos;
            this.linearX = linearX;
            this.linearY = linearY;
            this.linearZ = linearZ;
            this.accelerometerX = accelerometerX;
            this.accelerometerY = accelerometerY;
            this.accelerometerZ = accelerometerZ;
            this.accelerometerTimestampNanos = accelerometerTimestampNanos;
            this.gravityX = gravityX;
            this.gravityY = gravityY;
            this.gravityZ = gravityZ;
            this.gravityTimestampNanos = gravityTimestampNanos;
            this.actualIntervalMs = actualIntervalMs;
            this.diagnostics = diagnostics == null ? ComputationDiagnostics.empty() : diagnostics;
            this.metrics = metrics == null ? SeisMetrics.empty() : metrics;
        }

        JSONObject toJson() throws Exception {
            ComputationDiagnostics d = diagnostics;
            JSONObject result = new JSONObject();
            result.put("timestampNanos", timestampNanos);
            result.put("linearAccelerationMps2", array(linearX, linearY, linearZ));
            result.put("linearAccelerationGal", array(linearX * 100.0f, linearY * 100.0f, linearZ * 100.0f));
            result.put("accelerometerMps2", array(accelerometerX, accelerometerY, accelerometerZ));
            result.put("accelerometerTimestampNanos", accelerometerTimestampNanos);
            result.put("gravityMps2", array(gravityX, gravityY, gravityZ));
            result.put("gravityTimestampNanos", gravityTimestampNanos);
            result.put("actualIntervalMs", value(actualIntervalMs));
            result.put("sampleRateHz", value(d.sampleRateHz));
            result.put("filter", new JSONObject()
                    .put("accelerationGal", array(d.filteredAccelerationGal))
                    .put("velocityCmPerSecond", array(d.filteredVelocityCmPerSecond))
                    .put("displacementCm", array(d.filteredDisplacementCm))
                    .put("ringSize", d.ringSize)
                    .put("ringFilled", d.ringFilled));
            result.put("metrics", new JSONObject()
                    .put("pga", value(metrics.pga))
                    .put("pgv", value(metrics.pgv))
                    .put("pgd", value(metrics.pgd))
                    .put("jmaIntensity", value(metrics.jmaIntensity))
                    .put("cnIntensity", value(metrics.cnIntensity)));
            result.put("jma", new JSONObject()
                    .put("requiredSamples", d.jmaRequiredSamples)
                    .put("windowSamples", d.jmaWindowSamples)
                    .put("thresholdAmplitudeGal", value(d.jmaThresholdAmplitudeGal))
                    .put("rawIntensity", value(d.jmaRawIntensity)));
            return result;
        }

        private static JSONArray array(float x, float y, float z) {
            return array(new double[]{x, y, z});
        }

        private static JSONArray array(double[] values) {
            JSONArray result = new JSONArray();
            for (double value : values) {
                result.put(value(value));
            }
            return result;
        }

        private static Object value(double value) {
            return Double.isFinite(value) ? value : JSONObject.NULL;
        }
    }
}
