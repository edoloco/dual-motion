package android.content;

import android.content.res.Resources;

import java.io.File;

/** Contexto de escritorio: carpetas de datos de DUAL Motion y la escala de la pantalla. */
public class Context {
    public static final int MODE_PRIVATE = 0;
    public static final String CLIPBOARD_SERVICE = "clipboard", VIBRATOR_SERVICE = "vibrator", AUDIO_SERVICE = "audio",
            NOTIFICATION_SERVICE = "notification", POWER_SERVICE = "power", INPUT_METHOD_SERVICE = "input_method";
    /** Carpeta de datos y escala de la pantalla de este PC (las fija el lanzador). */
    public static volatile File defaultDir = new File(System.getProperty("user.home"), ".dualmotion");
    public static volatile float defaultDensity = 1f;

    private final File files, cache;
    private final Resources res;
    private final File dataDir;

    protected Context() { this(defaultDir, defaultDensity); }

    public Context(File dataDir, float density) {
        this.dataDir = dataDir;
        files = new File(dataDir, "files");
        cache = new File(dataDir, "cache");
        //noinspection ResultOfMethodCallIgnored
        files.mkdirs();
        //noinspection ResultOfMethodCallIgnored
        cache.mkdirs();
        res = new Resources(density);
    }
    public File getFilesDir() { return files; }
    public File getCacheDir() { return cache; }
    public File getExternalFilesDir(String type) { return files; }
    public Context getApplicationContext() { return this; }
    public Resources getResources() { return res; }
    public String getPackageName() { return "cl.dualmotion"; }
    public static final String WIFI_SERVICE = "wifi";
    private final android.net.wifi.WifiManager wifi = new android.net.wifi.WifiManager();
    private final ClipboardManager clip = new ClipboardManager();
    private final android.os.Vibrator vib = new android.os.Vibrator();
    public Object getSystemService(String name) {
        if (WIFI_SERVICE.equals(name)) return wifi;
        if (CLIPBOARD_SERVICE.equals(name)) return clip;
        if (VIBRATOR_SERVICE.equals(name)) return vib;
        return null;
    }
    public SharedPreferences getSharedPreferences(String name, int mode) { return JsonPrefs.get(dataDir, name); }
    public android.content.pm.PackageManager getPackageManager() { return new android.content.pm.PackageManager(); }
    public String getString(int res) { return ""; }
    public int checkSelfPermission(String p) { return android.content.pm.PackageManager.PERMISSION_GRANTED; }
    public void startActivity(Intent i) { }
    public void sendBroadcast(Intent i) { }
    private final ContentResolver cr = new ContentResolver();
    public ContentResolver getContentResolver() { return cr; }
}
