package android.graphics;

public class Color {
    public static final int BLACK = 0xFF000000, DKGRAY = 0xFF444444, GRAY = 0xFF888888, LTGRAY = 0xFFCCCCCC,
            WHITE = 0xFFFFFFFF, RED = 0xFFFF0000, GREEN = 0xFF00FF00, BLUE = 0xFF0000FF, YELLOW = 0xFFFFFF00,
            CYAN = 0xFF00FFFF, MAGENTA = 0xFFFF00FF, TRANSPARENT = 0;

    public static int alpha(int c) { return c >>> 24; }
    public static int red(int c) { return (c >> 16) & 0xFF; }
    public static int green(int c) { return (c >> 8) & 0xFF; }
    public static int blue(int c) { return c & 0xFF; }
    public static int rgb(int r, int g, int b) { return 0xFF000000 | (r << 16) | (g << 8) | b; }
    public static int argb(int a, int r, int g, int b) { return (a << 24) | (r << 16) | (g << 8) | b; }

    public static void colorToHSV(int c, float[] hsv) { RGBToHSV(red(c), green(c), blue(c), hsv); }
    public static void RGBToHSV(int r, int g, int b, float[] hsv) {
        float[] t = java.awt.Color.RGBtoHSB(r, g, b, null);
        hsv[0] = t[0] * 360f; hsv[1] = t[1]; hsv[2] = t[2];
    }
    public static int HSVToColor(float[] hsv) { return HSVToColor(0xFF, hsv); }
    public static int HSVToColor(int alpha, float[] hsv) {
        float h = ((hsv[0] % 360f) + 360f) % 360f / 360f;
        int rgb = java.awt.Color.HSBtoRGB(h, Math.max(0, Math.min(1, hsv[1])), Math.max(0, Math.min(1, hsv[2])));
        return (alpha << 24) | (rgb & 0xFFFFFF);
    }
    public static int parseColor(String s) {
        if (s.startsWith("#")) {
            long v = Long.parseLong(s.substring(1), 16);
            if (s.length() == 7) v |= 0xFF000000L;
            return (int) v;
        }
        throw new IllegalArgumentException("Unknown color");
    }
}
