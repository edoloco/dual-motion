package android.view;

public class Gravity {
    public static final int NO_GRAVITY = 0, LEFT = 3, RIGHT = 5, TOP = 48, BOTTOM = 80, CENTER_HORIZONTAL = 1,
            CENTER_VERTICAL = 16, CENTER = 17, START = 8388611, END = 8388613, FILL = 119, FILL_HORIZONTAL = 7, FILL_VERTICAL = 112,
            HORIZONTAL_GRAVITY_MASK = 7, VERTICAL_GRAVITY_MASK = 112, RELATIVE_HORIZONTAL_GRAVITY_MASK = 8388615;

    /** Gravedad horizontal: 0 izquierda, 1 centro, 2 derecha, 3 llenar. */
    public static int h(int g) {
        if ((g & RELATIVE_HORIZONTAL_GRAVITY_MASK) == END || (g & HORIZONTAL_GRAVITY_MASK) == RIGHT) return 2;
        if ((g & HORIZONTAL_GRAVITY_MASK) == CENTER_HORIZONTAL) return 1;
        if ((g & HORIZONTAL_GRAVITY_MASK) == FILL_HORIZONTAL) return 3;
        return 0;
    }
    /** Gravedad vertical: 0 arriba, 1 centro, 2 abajo, 3 llenar. */
    public static int v(int g) {
        int x = g & VERTICAL_GRAVITY_MASK;
        if (x == BOTTOM) return 2;
        if (x == CENTER_VERTICAL) return 1;
        if (x == FILL_VERTICAL) return 3;
        return 0;
    }
}
