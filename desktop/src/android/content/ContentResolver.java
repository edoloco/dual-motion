package android.content;

import android.net.Uri;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class ContentResolver {
    /** Nombre y tamaño de un archivo (lo único que pide la app). */
    public android.database.Cursor query(Uri u, String[] proj, String sel, String[] args, String order) {
        final java.io.File f = u.file();
        return new android.database.Cursor() {
            @Override public boolean moveToFirst() { return true; }
            @Override public int getColumnIndex(String n) { return android.provider.OpenableColumns.DISPLAY_NAME.equals(n) ? 0 : android.provider.OpenableColumns.SIZE.equals(n) ? 1 : -1; }
            @Override public String getString(int i) { return i == 0 ? f.getName() : String.valueOf(f.length()); }
            @Override public long getLong(int i) { return f.length(); }
            @Override public boolean isNull(int i) { return false; }
            @Override public int getCount() { return 1; }
            @Override public void close() { }
        };
    }
    public void takePersistableUriPermission(Uri u, int flags) { }
    public void releasePersistableUriPermission(Uri u, int flags) { }
    public String getType(Uri u) {
        String n = u.getLastPathSegment().toLowerCase();
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".gif")) return "image/gif";
        return "application/octet-stream";
    }
    public InputStream openInputStream(Uri u) throws java.io.FileNotFoundException { return new FileInputStream(u.file()); }
    public OutputStream openOutputStream(Uri u) throws java.io.FileNotFoundException { return new FileOutputStream(u.file()); }
    public OutputStream openOutputStream(Uri u, String mode) throws java.io.FileNotFoundException {
        return new FileOutputStream(u.file(), mode != null && mode.contains("a"));
    }
}
