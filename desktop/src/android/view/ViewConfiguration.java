package android.view;

import android.content.Context;

public class ViewConfiguration {
    private final float d;
    private ViewConfiguration(float d) { this.d = d; }
    public static ViewConfiguration get(Context c) { return new ViewConfiguration(c.getResources().getDisplayMetrics().density); }
    public int getScaledTouchSlop() { return Math.round(4 * d); } // con mouse, un movimiento chico ya cuenta
    public static int getLongPressTimeout() { return 500; }
    public static int getTapTimeout() { return 100; }
    public static int getDoubleTapTimeout() { return 300; }
}
