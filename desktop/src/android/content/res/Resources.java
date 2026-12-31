package android.content.res;

import android.util.DisplayMetrics;

public class Resources {
    private final DisplayMetrics dm = new DisplayMetrics();
    public Resources(float density) {
        java.awt.Dimension sc;
        try { sc = java.awt.Toolkit.getDefaultToolkit().getScreenSize(); } catch (Throwable e) { sc = new java.awt.Dimension(1280, 720); }
        dm.widthPixels = sc.width; dm.heightPixels = sc.height;
        dm.density = density; dm.scaledDensity = density; dm.xdpi = dm.ydpi = 96 * density; dm.densityDpi = Math.round(160 * density); }
    public DisplayMetrics getDisplayMetrics() { return dm; }
    public final class Theme {
        public boolean resolveAttribute(int attr, android.util.TypedValue out, boolean resolveRefs) { out.resourceId = 0; return true; }
    }
    public Theme newTheme() { return new Theme(); }
}
