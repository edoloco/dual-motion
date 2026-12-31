package android.content.pm;

public class PackageManager {
    public static final int PERMISSION_GRANTED = 0, PERMISSION_DENIED = -1, GET_ACTIVITIES = 1;
    public static class NameNotFoundException extends Exception { public NameNotFoundException() { super(); } }
    public PackageInfo getPackageInfo(String pkg, int flags) throws NameNotFoundException {
        PackageInfo p = new PackageInfo();
        p.versionName = System.getProperty("dm.version", "dev");
        return p;
    }
    public PackageInfo getPackageArchiveInfo(String path, int flags) { return null; }
    public boolean canRequestPackageInstalls() { return false; }
}
