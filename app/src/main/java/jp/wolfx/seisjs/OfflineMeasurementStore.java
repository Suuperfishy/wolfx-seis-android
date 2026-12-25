package jp.wolfx.seisjs;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;

public final class OfflineMeasurementStore {
    private static final String DIRECTORY_NAME = "offline-measurements";
    private static final String FILE_PREFIX = "offline-measurement-";

    private OfflineMeasurementStore() {
    }

    public static File directory(Context context) {
        return new File(context.getFilesDir(), DIRECTORY_NAME);
    }

    public static File save(Context context, String json, long startedAtMillis) throws IOException {
        File directory = directory(context);
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("unable to create offline measurement directory");
        }
        String timestamp = new java.text.SimpleDateFormat(
                "yyyyMMdd-HHmmss-SSS", java.util.Locale.US)
                .format(new java.util.Date(startedAtMillis));
        File output = new File(directory, FILE_PREFIX + timestamp + ".json");
        int suffix = 1;
        while (output.exists()) {
            output = new File(directory, FILE_PREFIX + timestamp + "-" + suffix + ".json");
            suffix++;
        }
        File temporary = new File(directory, output.getName() + ".tmp");
        try (FileOutputStream stream = new FileOutputStream(temporary)) {
            stream.write(json.getBytes(StandardCharsets.UTF_8));
            stream.flush();
        }
        if (!temporary.renameTo(output)) {
            temporary.delete();
            throw new IOException("unable to finalize offline measurement file");
        }
        return output;
    }

    public static File[] list(Context context) {
        File directory = directory(context);
        File[] files = directory.listFiles(file -> file.isFile()
                && file.getName().startsWith(FILE_PREFIX)
                && file.getName().endsWith(".json"));
        if (files == null) {
            return new File[0];
        }
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        return files;
    }

    public static File latest(Context context) {
        File[] files = list(context);
        return files.length == 0 ? null : files[0];
    }

    public static String read(File file) throws IOException {
        long length = file.length();
        if (length > Integer.MAX_VALUE) {
            throw new IOException("offline measurement file is too large");
        }
        byte[] data = new byte[(int) length];
        try (FileInputStream stream = new FileInputStream(file)) {
            int offset = 0;
            while (offset < data.length) {
                int count = stream.read(data, offset, data.length - offset);
                if (count < 0) {
                    break;
                }
                offset += count;
            }
            if (offset != data.length) {
                throw new IOException("incomplete offline measurement file");
            }
        }
        return new String(data, StandardCharsets.UTF_8);
    }

    public static Uri uriFor(File file) {
        return new Uri.Builder()
                .scheme("content")
                .authority(MainActivity.OFFLINE_FILE_PROVIDER_AUTHORITY)
                .appendPath(DIRECTORY_NAME)
                .appendPath(file.getName())
                .build();
    }

    static String directoryName() {
        return DIRECTORY_NAME;
    }
}
