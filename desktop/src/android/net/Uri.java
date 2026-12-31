package android.net;

import java.io.File;

/** En el escritorio un Uri es la ruta de un archivo. */
public final class Uri {
    private final String s;
    private Uri(String s) { this.s = s; }
    public static Uri fromFile(File f) { return new Uri(f.getAbsolutePath()); }
    public static Uri parse(String s) { return new Uri(s.startsWith("file:") ? new File(java.net.URI.create(s)).getAbsolutePath() : s); }
    public String getPath() { return s; }
    public File file() { return new File(s); }
    public String getLastPathSegment() { return new File(s).getName(); }
    public String getScheme() { return "file"; }
    @Override public String toString() { return s; }
    @Override public boolean equals(Object o) { return o instanceof Uri && ((Uri) o).s.equals(s); }
    @Override public int hashCode() { return s.hashCode(); }
}
