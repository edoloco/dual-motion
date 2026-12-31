package android.os;

public class Build {
    public static final String MANUFACTURER = "PC", BRAND = "PC", MODEL = System.getProperty("os.name", "Windows"),
            DEVICE = "desktop", PRODUCT = "desktop";
    public static class VERSION {
        public static final int SDK_INT = 34;
        public static final String RELEASE = System.getProperty("os.version", "");
    }
    public static class VERSION_CODES { public static final int O = 26, P = 28, Q = 29, R = 30, S = 31, TIRAMISU = 33, UPSIDE_DOWN_CAKE = 34; }
}
