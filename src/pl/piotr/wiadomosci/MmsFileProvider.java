package pl.piotr.wiadomosci;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Własny odpowiednik FileProvider (framework nie udostępnia go publicznie).
 * Udostępnia wyłącznie pliki z katalogu cache/mms — tam zapisujemy PDU MMS
 * do wysyłki i pobrane PDU, do których dostęp musi mieć usługa MMS systemu
 * (SmsManager.sendMultimediaMessage / downloadMultimediaMessage), oraz
 * nagranie wideo z aplikacji aparatu (intent kamery, bez uprawnienia CAMERA).
 * Provider nie jest eksportowany; dostęp tylko przez grantUriPermission.
 */
public class MmsFileProvider extends ContentProvider {

    public static final String AUTHORITY = "pl.piotr.wiadomosci.mmsfiles";

    public static File mmsDir(android.content.Context ctx) {
        File dir = new File(ctx.getCacheDir(), "mms");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static Uri uriForFile(File file) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(file.getName())
                .build();
    }

    private File fileForUri(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name == null) name = "";
        // Tylko sama nazwa pliku — bez ścieżek i „..”.
        name = new File(name).getName();
        return new File(mmsDir(getContext()), name);
    }

    @Override
    public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = fileForUri(uri);
        int flags;
        if (mode != null && mode.contains("w")) {
            flags = ParcelFileDescriptor.MODE_WRITE_ONLY
                    | ParcelFileDescriptor.MODE_CREATE
                    | ParcelFileDescriptor.MODE_TRUNCATE;
        } else {
            flags = ParcelFileDescriptor.MODE_READ_ONLY;
        }
        return ParcelFileDescriptor.open(file, flags);
    }

    @Override
    public String getType(Uri uri) {
        // Pliki PDU MMS, nagranie z kamery (kamera_*.mp4) oraz zdjęcie
        // przygotowane do udostępnienia (udostepnione_zdjecie.*)
        // — typ zgodny z rozszerzeniem.
        String name = uri.getLastPathSegment();
        if (name != null) {
            String lower = name.toLowerCase(java.util.Locale.ROOT);
            if (lower.endsWith(".mp4")) return "video/mp4";
            if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
            if (lower.endsWith(".png")) return "image/png";
            if (lower.endsWith(".gif")) return "image/gif";
            if (lower.endsWith(".webp")) return "image/webp";
            if (lower.endsWith(".bmp")) return "image/bmp";
        }
        return "application/vnd.wap.mms-message";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File file = fileForUri(uri);
        MatrixCursor c = new MatrixCursor(
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        c.addRow(new Object[]{file.getName(), file.length()});
        return c;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return fileForUri(uri).delete() ? 1 : 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
