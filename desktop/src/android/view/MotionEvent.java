package android.view;

/** Toque sintetizado desde el mouse (o dos "dedos" para zoom y desplazamiento). */
public final class MotionEvent {
    public static final int ACTION_DOWN = 0, ACTION_UP = 1, ACTION_MOVE = 2, ACTION_CANCEL = 3, ACTION_OUTSIDE = 4,
            ACTION_POINTER_DOWN = 5, ACTION_POINTER_UP = 6, ACTION_HOVER_MOVE = 7, ACTION_SCROLL = 8, ACTION_MASK = 0xFF;
    public static final int TOOL_TYPE_UNKNOWN = 0, TOOL_TYPE_FINGER = 1, TOOL_TYPE_STYLUS = 2, TOOL_TYPE_MOUSE = 3, TOOL_TYPE_ERASER = 4;

    private final int action;
    private final float[] xs, ys, rx, ry;
    private final long downTime, eventTime;
    private final int tool;
    private final float pressure;
    private int meta;

    public MotionEvent(int action, float[] xs, float[] ys, float[] rx, float[] ry, long downTime, long eventTime, int tool) {
        this(action, xs, ys, rx, ry, downTime, eventTime, tool, 1);
    }

    public MotionEvent(int action, float[] xs, float[] ys, float[] rx, float[] ry, long downTime, long eventTime, int tool, float pressure) {
        this.action = action; this.xs = xs; this.ys = ys; this.rx = rx; this.ry = ry;
        this.downTime = downTime; this.eventTime = eventTime; this.tool = tool; this.pressure = pressure;
    }
    public static MotionEvent obtain(long downTime, long eventTime, int action, float x, float y, int meta) {
        MotionEvent e = new MotionEvent(action, new float[]{x}, new float[]{y}, new float[]{x}, new float[]{y}, downTime, eventTime, TOOL_TYPE_MOUSE);
        e.meta = meta;
        return e;
    }

    /** Teclas presionadas durante el toque (KeyEvent.META_SHIFT_ON). */
    public int getMetaState() { return meta; }
    void setMeta(int m) { meta = m; }
    public int getAction() { return action; }
    public int getActionMasked() { return action & ACTION_MASK; }
    public int getActionIndex() { return 0; }
    public int getPointerCount() { return xs.length; }
    public int getPointerId(int i) { return i; }
    public float getX() { return xs[0]; }
    public float getY() { return ys[0]; }
    public float getX(int i) { return xs[i]; }
    public float getY(int i) { return ys[i]; }
    public float getRawX() { return rx[0]; }
    public float getRawY() { return ry[0]; }
    public long getDownTime() { return downTime; }
    public long getEventTime() { return eventTime; }
    public int getToolType(int i) { return tool; }
    public float getTouchMajor() { return 1; }
    public float getTouchMajor(int i) { return 1; }
    public float getPressure() { return pressure; }
    public float getPressure(int i) { return i == 0 ? pressure : 1; }
    public float getSize() { return 0; }
    public int getButtonState() { return 1; }
    public int getHistorySize() { return 0; }
    public void recycle() { }
}
