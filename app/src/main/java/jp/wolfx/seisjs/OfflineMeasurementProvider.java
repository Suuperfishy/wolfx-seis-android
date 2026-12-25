package jp.wolfx.seisjs;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

public final class OfflineMeasurementProvider extends ContentProvider {
    private static final String[] COLUMNS = {"_display_name", "_size"};

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return "application/json";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new FileNotFoundException("read-only provider");
        }
        File file = resolve(uri);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) {
        File file;
        try {
            file = resolve(uri);
        } catch (FileNotFoundException exception) {
            return null;
        }
        MatrixCursor result = new MatrixCursor(projection == null ? COLUMNS : projection);
        String[] values = {file.getName(), String.valueOf(file.length())};
        String[] columns = projection == null ? COLUMNS : projection;
        Object[] row = new Object[columns.length];
        for (int index = 0; index < columns.length; index++) {
            row[index] = "_display_name".equals(columns[index])
                    ? values[0] : "_size".equals(columns[index]) ? file.length() : null;
        }
        result.addRow(row);
        return result;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        if (getContext() == null || uri == null
                || !MainActivity.OFFLINE_FILE_PROVIDER_AUTHORITY.equals(uri.getAuthority())
                || uri.getPathSegments().size() != 2
                || !OfflineMeasurementStore.directoryName().equals(uri.getPathSegments().get(0))) {
            throw new FileNotFoundException("invalid offline measurement uri");
        }
        String name = uri.getPathSegments().get(1);
        if (!name.startsWith("offline-measurement-") || !name.endsWith(".json")
                || name.contains("/") || name.contains("\\")) {
            throw new FileNotFoundException("invalid offline measurement name");
        }
        File directory = OfflineMeasurementStore.directory(getContext());
        File file = new File(directory, name);
        try {
            File canonicalDirectory = directory.getCanonicalFile();
            File canonicalFile = file.getCanonicalFile();
            if (!canonicalFile.getParentFile().equals(canonicalDirectory)
                    || !canonicalFile.isFile()) {
                throw new FileNotFoundException("offline measurement file not found");
            }
            return canonicalFile;
        } catch (IOException exception) {
            FileNotFoundException result = new FileNotFoundException(exception.getMessage());
            result.initCause(exception);
            throw result;
        }
    }
}
