package android.view;

public interface WindowManager {
    class LayoutParams {
        public static final int FLAG_KEEP_SCREEN_ON = 128, FLAG_FULLSCREEN = 1024, FLAG_SHOW_WHEN_LOCKED = 524288,
                FLAG_TURN_SCREEN_ON = 2097152, FLAG_DISMISS_KEYGUARD = 4194304, FLAG_NOT_FOCUSABLE = 8, FLAG_LAYOUT_NO_LIMITS = 512,
                LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT = 0, LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES = 1, LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS = 3,
                SOFT_INPUT_STATE_VISIBLE = 4, SOFT_INPUT_STATE_ALWAYS_VISIBLE = 5, SOFT_INPUT_STATE_HIDDEN = 2, SOFT_INPUT_ADJUST_RESIZE = 16,
                SOFT_INPUT_ADJUST_PAN = 32, MATCH_PARENT = -1, WRAP_CONTENT = -2, TYPE_APPLICATION_OVERLAY = 2038;
        public int flags, width = -1, height = -1, gravity, layoutInDisplayCutoutMode, softInputMode, x, y;
        public float dimAmount, screenBrightness = -1;
    }
}
