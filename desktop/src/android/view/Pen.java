package android.view;

/**
 * Lo último que contó la tableta digitalizadora (lo llena cl.dualmotion.Tablet en Windows). Si no hay lectura
 * reciente, el mouse sigue siendo un mouse: presión 1.
 */
public final class Pen {
    private Pen() { }

    private static volatile float pressure = 1;
    private static volatile boolean eraser;
    private static volatile long at;

    /** Una lectura de la tableta: presión 0..1 y si es la goma del lápiz. */
    public static void report(float p, boolean isEraser) {
        pressure = Math.max(0, Math.min(1, p));
        eraser = isEraser;
        at = System.currentTimeMillis();
    }

    /** ¿El lápiz de la tableta está cerca? (hubo lecturas hace muy poco) */
    public static boolean near() { return System.currentTimeMillis() - at < 250; }

    public static int tool() { return !near() ? MotionEvent.TOOL_TYPE_MOUSE : eraser ? MotionEvent.TOOL_TYPE_ERASER : MotionEvent.TOOL_TYPE_STYLUS; }

    public static float pressure() { return near() ? pressure : 1; }
}
