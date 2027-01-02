package android.view;

/** Tecla del teclado del PC traducida a los códigos de Android. */
public class KeyEvent {
    public static final int ACTION_DOWN = 0, ACTION_UP = 1;
    public static final int KEYCODE_UNKNOWN = 0, KEYCODE_BACK = 4, KEYCODE_0 = 7, KEYCODE_9 = 16, KEYCODE_DPAD_UP = 19,
            KEYCODE_DPAD_DOWN = 20, KEYCODE_DPAD_LEFT = 21, KEYCODE_DPAD_RIGHT = 22, KEYCODE_VOLUME_UP = 24, KEYCODE_VOLUME_DOWN = 25,
            KEYCODE_A = 29, KEYCODE_B = 30, KEYCODE_C = 31, KEYCODE_D = 32, KEYCODE_E = 33, KEYCODE_F = 34, KEYCODE_G = 35,
            KEYCODE_H = 36, KEYCODE_I = 37, KEYCODE_J = 38, KEYCODE_K = 39, KEYCODE_L = 40, KEYCODE_M = 41, KEYCODE_N = 42,
            KEYCODE_O = 43, KEYCODE_P = 44, KEYCODE_Q = 45, KEYCODE_R = 46, KEYCODE_S = 47, KEYCODE_T = 48, KEYCODE_U = 49,
            KEYCODE_V = 50, KEYCODE_W = 51, KEYCODE_X = 52, KEYCODE_Y = 53, KEYCODE_Z = 54, KEYCODE_COMMA = 55, KEYCODE_PERIOD = 56,
            KEYCODE_TAB = 61, KEYCODE_SPACE = 62, KEYCODE_ENTER = 66, KEYCODE_DEL = 67, KEYCODE_MINUS = 69, KEYCODE_EQUALS = 70,
            KEYCODE_PLUS = 81, KEYCODE_MEDIA_PLAY_PAUSE = 85, KEYCODE_PAGE_UP = 92, KEYCODE_PAGE_DOWN = 93, KEYCODE_ESCAPE = 111,
            KEYCODE_FORWARD_DEL = 112, KEYCODE_MOVE_HOME = 122, KEYCODE_MOVE_END = 123, KEYCODE_F1 = 131, KEYCODE_F2 = 132,
            KEYCODE_F3 = 133, KEYCODE_F4 = 134, KEYCODE_F5 = 135, KEYCODE_F6 = 136, KEYCODE_F7 = 137, KEYCODE_F8 = 138,
            KEYCODE_F9 = 139, KEYCODE_F10 = 140, KEYCODE_F11 = 141, KEYCODE_F12 = 142, KEYCODE_NUMPAD_ENTER = 160,
            KEYCODE_BUTTON_A = 96, KEYCODE_BUTTON_B = 97, KEYCODE_SHIFT_LEFT = 59, KEYCODE_SHIFT_RIGHT = 60;
    public static final int META_SHIFT_ON = 1;

    private final int action, code, repeat;
    private final boolean ctrl, shift, alt;
    private final char ch;

    public KeyEvent(int action, int code, int repeat, boolean ctrl, boolean shift, boolean alt, char ch) {
        this.action = action; this.code = code; this.repeat = repeat; this.ctrl = ctrl; this.shift = shift; this.alt = alt; this.ch = ch;
    }
    public KeyEvent(int action, int code) { this(action, code, 0, false, false, false, (char) 0); }

    public int getAction() { return action; }
    public int getKeyCode() { return code; }
    public int getRepeatCount() { return repeat; }
    public boolean isCtrlPressed() { return ctrl; }
    public boolean isShiftPressed() { return shift; }
    public boolean isAltPressed() { return alt; }
    public boolean isMetaPressed() { return false; }
    public int getUnicodeChar() { return ch; }
    public int getMetaState() { return (ctrl ? 0x1000 : 0) | (shift ? 1 : 0) | (alt ? 2 : 0); }

    /** Código de Android para una tecla de Swing. */
    public static int fromAwt(int vk) {
        if (vk >= java.awt.event.KeyEvent.VK_A && vk <= java.awt.event.KeyEvent.VK_Z) return KEYCODE_A + (vk - java.awt.event.KeyEvent.VK_A);
        if (vk >= java.awt.event.KeyEvent.VK_0 && vk <= java.awt.event.KeyEvent.VK_9) return KEYCODE_0 + (vk - java.awt.event.KeyEvent.VK_0);
        if (vk >= java.awt.event.KeyEvent.VK_NUMPAD0 && vk <= java.awt.event.KeyEvent.VK_NUMPAD9) return KEYCODE_0 + (vk - java.awt.event.KeyEvent.VK_NUMPAD0);
        if (vk >= java.awt.event.KeyEvent.VK_F1 && vk <= java.awt.event.KeyEvent.VK_F12) return KEYCODE_F1 + (vk - java.awt.event.KeyEvent.VK_F1);
        switch (vk) {
            case java.awt.event.KeyEvent.VK_ENTER: return KEYCODE_ENTER;
            case java.awt.event.KeyEvent.VK_SPACE: return KEYCODE_SPACE;
            case java.awt.event.KeyEvent.VK_COMMA: return KEYCODE_COMMA;
            case java.awt.event.KeyEvent.VK_PERIOD: return KEYCODE_PERIOD;
            case java.awt.event.KeyEvent.VK_ESCAPE: return KEYCODE_ESCAPE;
            case java.awt.event.KeyEvent.VK_BACK_SPACE: return KEYCODE_DEL;
            case java.awt.event.KeyEvent.VK_DELETE: return KEYCODE_FORWARD_DEL;
            case java.awt.event.KeyEvent.VK_SHIFT: return KEYCODE_SHIFT_LEFT;
            case java.awt.event.KeyEvent.VK_TAB: return KEYCODE_TAB;
            case java.awt.event.KeyEvent.VK_LEFT: return KEYCODE_DPAD_LEFT;
            case java.awt.event.KeyEvent.VK_RIGHT: return KEYCODE_DPAD_RIGHT;
            case java.awt.event.KeyEvent.VK_UP: return KEYCODE_DPAD_UP;
            case java.awt.event.KeyEvent.VK_DOWN: return KEYCODE_DPAD_DOWN;
            case java.awt.event.KeyEvent.VK_MINUS: case java.awt.event.KeyEvent.VK_SUBTRACT: return KEYCODE_MINUS;
            case java.awt.event.KeyEvent.VK_PLUS: case java.awt.event.KeyEvent.VK_ADD: return KEYCODE_PLUS;
            case java.awt.event.KeyEvent.VK_EQUALS: return KEYCODE_EQUALS;
            case java.awt.event.KeyEvent.VK_PAGE_UP: return KEYCODE_PAGE_UP;
            case java.awt.event.KeyEvent.VK_PAGE_DOWN: return KEYCODE_PAGE_DOWN;
            case java.awt.event.KeyEvent.VK_HOME: return KEYCODE_MOVE_HOME;
            case java.awt.event.KeyEvent.VK_END: return KEYCODE_MOVE_END;
            default: return KEYCODE_UNKNOWN;
        }
    }
}
