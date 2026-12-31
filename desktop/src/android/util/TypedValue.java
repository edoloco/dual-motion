package android.util;

public class TypedValue {
    public static final int COMPLEX_UNIT_PX = 0, COMPLEX_UNIT_DIP = 1, COMPLEX_UNIT_SP = 2, COMPLEX_UNIT_PT = 3;
    public int resourceId, data, type;
    public static float applyDimension(int unit, float v, DisplayMetrics m) {
        switch (unit) {
            case COMPLEX_UNIT_PX: return v;
            case COMPLEX_UNIT_PT: return v * m.xdpi / 72f;
            case COMPLEX_UNIT_SP: return v * m.scaledDensity;
            default: return v * m.density;
        }
    }
}
