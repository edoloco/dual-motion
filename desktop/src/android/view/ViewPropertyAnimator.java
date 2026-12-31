package android.view;

/** Animaciones cortas: en el escritorio se aplican al final (sin escalar la vista). */
public class ViewPropertyAnimator {
    private final View v;
    private Float a, x, y;
    private Runnable end;
    ViewPropertyAnimator(View v) { this.v = v; }
    public ViewPropertyAnimator alpha(float f) { a = f; return this; }
    public ViewPropertyAnimator translationX(float f) { x = f; return this; }
    public ViewPropertyAnimator translationY(float f) { y = f; return this; }
    public ViewPropertyAnimator scaleX(float f) { return this; }
    public ViewPropertyAnimator scaleY(float f) { return this; }
    public ViewPropertyAnimator rotation(float f) { return this; }
    public ViewPropertyAnimator setDuration(long ms) { return this; }
    public ViewPropertyAnimator setStartDelay(long ms) { return this; }
    public ViewPropertyAnimator setInterpolator(Object o) { return this; }
    public ViewPropertyAnimator withEndAction(Runnable r) { end = r; return this; }
    public void cancel() { }
    public void start() {
        if (a != null) v.setAlpha(a);
        if (x != null) v.setTranslationX(x);
        if (y != null) v.setTranslationY(y);
        if (end != null) v.post(end);
    }
}
