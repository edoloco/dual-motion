package android.provider;

public class Settings {
    public static final String ACTION_APPLICATION_DETAILS_SETTINGS = "settings.details", ACTION_MANAGE_OVERLAY_PERMISSION = "settings.overlay",
            ACTION_APP_NOTIFICATION_SETTINGS = "settings.notifications", EXTRA_APP_PACKAGE = "android.provider.extra.APP_PACKAGE",
            ACTION_MANAGE_UNKNOWN_APP_SOURCES = "settings.unknown", ACTION_WIFI_SETTINGS = "settings.wifi",
            ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS = "settings.battery";
    public static class Global { public static String getString(android.content.ContentResolver r, String k) { return null; } }
    public static boolean canDrawOverlays(android.content.Context c) { return true; }
}
