package android.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;

import java.awt.AlphaComposite;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.HashMap;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * View de Android sobre un componente de Swing ({@link #component()}): mismas medidas y disposición que Android
 * (measure / layout en píxeles de la pantalla), fondo, transparencia, clic y clic largo. El mouse llega como
 * toques: botón izquierdo = un dedo; rueda = desplazar (o zoom en la mesa); botón del medio = desplazar con dos
 * dedos; botón derecho = "mantener presionado" (o desplazar, en la mesa).
 */
public class View {
    public static final int VISIBLE = 0, INVISIBLE = 4, GONE = 8, NO_ID = -1;
    public static final int LAYER_TYPE_NONE = 0, LAYER_TYPE_SOFTWARE = 1, LAYER_TYPE_HARDWARE = 2;
    public static final int SYSTEM_UI_FLAG_VISIBLE = 0, SYSTEM_UI_FLAG_LOW_PROFILE = 1, SYSTEM_UI_FLAG_HIDE_NAVIGATION = 2,
            SYSTEM_UI_FLAG_FULLSCREEN = 4, SYSTEM_UI_FLAG_LAYOUT_STABLE = 256, SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION = 512,
            SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN = 1024, SYSTEM_UI_FLAG_IMMERSIVE = 2048, SYSTEM_UI_FLAG_IMMERSIVE_STICKY = 4096;
    public static final int TEXT_ALIGNMENT_CENTER = 4, TEXT_ALIGNMENT_VIEW_START = 5;

    public interface OnClickListener { void onClick(View v); }
    public interface OnLongClickListener { boolean onLongClick(View v); }
    public interface OnTouchListener { boolean onTouch(View v, MotionEvent e); }
    public interface OnFocusChangeListener { void onFocusChange(View v, boolean hasFocus); }
    public interface OnApplyWindowInsetsListener { WindowInsets onApplyWindowInsets(View v, WindowInsets insets); }
    public interface OnLayoutChangeListener {
        void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob);
    }

    public static class MeasureSpec {
        public static final int UNSPECIFIED = 0, EXACTLY = 1 << 30, AT_MOST = 2 << 30;
        private static final int MASK = 3 << 30;
        public static int makeMeasureSpec(int size, int mode) { return (Math.max(0, size) & ~MASK) | (mode & MASK); }
        public static int getMode(int spec) { return spec & MASK; }
        public static int getSize(int spec) { return spec & ~MASK; }
    }

    private static int nextId = 1;
    public static int generateViewId() { return nextId++; }

    /** Clases de la app que en el escritorio usan la rueda para zoom y el botón derecho para desplazar (la mesa). */
    public static final java.util.HashSet<String> ZOOM_PAN = new java.util.HashSet<>(java.util.Arrays.asList("StageView"));

    private final Context ctx;
    private final Peer peer;
    ViewGroup parent;
    private ViewGroup.LayoutParams lp;
    private int pl, pt, pr, pb;
    private Drawable background;
    private int visibility = VISIBLE;
    private float alpha = 1, tx, ty;
    private OnClickListener clickL;
    private OnLongClickListener longL;
    private OnTouchListener touchL;
    private boolean clickable, longClickable, enabled = true, selected, pressed;
    private int id = NO_ID;
    private Object tag;
    private CharSequence desc;
    private int left, top, right, bottom, mw, mh, minW, minH;
    private final boolean wheelZooms, rightPans;
    /** Raíz de una ventana: quien rehace la disposición. */
    public interface RootHost { void scheduleLayout(); }
    private RootHost host;

    public View(Context c) {
        ctx = c;
        peer = new Peer();
        peer.setOpaque(false);
        peer.setLayout(null);
        peer.putClientProperty("dm.view", this);
        boolean zp = ZOOM_PAN.contains(getClass().getSimpleName());
        wheelZooms = zp;
        rightPans = zp;
        Mouse m = new Mouse();
        peer.addMouseListener(m);
        peer.addMouseMotionListener(m);
        peer.addMouseWheelListener(m);
    }

    public JComponent component() { return peer; }
    public static View of(java.awt.Component c) {
        while (c != null) {
            if (c instanceof JComponent) { Object v = ((JComponent) c).getClientProperty("dm.view"); if (v instanceof View) return (View) v; }
            c = c.getParent();
        }
        return null;
    }
    public Context getContext() { return ctx; }
    public android.content.res.Resources getResources() { return ctx.getResources(); }
    public void setRootHost(RootHost h) { host = h; }

    // ---------------------------------------------------------------- parámetros y medidas
    public ViewGroup.LayoutParams getLayoutParams() { return lp; }
    public void setLayoutParams(ViewGroup.LayoutParams p) {
        if (parent != null && p != null) p = parent.convert(p);
        lp = p;
        requestLayout();
    }
    public ViewParent getParent() { return parent != null ? parent : new ViewParent() { }; }
    public ViewGroup getParentGroup() { return parent; }
    public View getRootView() { View v = this; while (v.parent != null) v = v.parent; return v; }

    public void setPadding(int l, int t, int r, int b) { pl = l; pt = t; pr = r; pb = b; requestLayout(); }
    public void setPaddingRelative(int s, int t, int e, int b) { setPadding(s, t, e, b); }
    public int getPaddingLeft() { return pl; }
    public int getPaddingTop() { return pt; }
    public int getPaddingRight() { return pr; }
    public int getPaddingBottom() { return pb; }
    public int getPaddingStart() { return pl; }
    public int getPaddingEnd() { return pr; }
    public void setMinimumWidth(int w) { minW = w; requestLayout(); }
    public void setMinimumHeight(int h) { minH = h; requestLayout(); }
    public int getMinimumWidth() { return minW; }
    public int getMinimumHeight() { return minH; }
    protected int getSuggestedMinimumWidth() { return minW; }
    protected int getSuggestedMinimumHeight() { return minH; }

    public final void measure(int wSpec, int hSpec) { onMeasure(wSpec, hSpec); }
    protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), wSpec), getDefaultSize(getSuggestedMinimumHeight(), hSpec));
    }
    public static int getDefaultSize(int size, int spec) {
        int m = MeasureSpec.getMode(spec);
        return m == MeasureSpec.UNSPECIFIED ? size : MeasureSpec.getSize(spec);
    }
    public static int resolveSize(int size, int spec) {
        int m = MeasureSpec.getMode(spec), s = MeasureSpec.getSize(spec);
        return m == MeasureSpec.EXACTLY ? s : m == MeasureSpec.AT_MOST ? Math.min(size, s) : size;
    }
    protected final void setMeasuredDimension(int w, int h) { mw = Math.max(0, w); mh = Math.max(0, h); }
    public final int getMeasuredWidth() { return mw; }
    public final int getMeasuredHeight() { return mh; }

    public void layout(int l, int t, int r, int b) {
        boolean changed = l != left || t != top || r != right || b != bottom;
        int ow = right - left, oh = bottom - top;
        left = l; top = t; right = r; bottom = b;
        placePeer();
        if (r - l != ow || b - t != oh) onSizeChanged(r - l, b - t, ow, oh);
        onLayout(changed, l, t, r, b);
    }
    private void placePeer() { peer.setBounds(Math.round(left + tx), Math.round(top + ty), Math.max(0, right - left), Math.max(0, bottom - top)); }
    protected void onLayout(boolean changed, int l, int t, int r, int b) { }
    public void requestLayout() {
        View v = this;
        while (v.parent != null) v = v.parent;
        if (v.host != null) v.host.scheduleLayout();
    }
    public void forceLayout() { requestLayout(); }
    public boolean isLaidOut() { return right > left; }

    public int getWidth() { return right - left; }
    public int getHeight() { return bottom - top; }
    public int getLeft() { return left; }
    public int getTop() { return top; }
    public int getRight() { return right; }
    public int getBottom() { return bottom; }
    public float getX() { return left + tx; }
    public float getY() { return top + ty; }
    public void setX(float x) { setTranslationX(x - left); }
    public void setY(float y) { setTranslationY(y - top); }
    public float getTranslationX() { return tx; }
    public float getTranslationY() { return ty; }
    public void setTranslationX(float v) { tx = v; placePeer(); }
    public void setTranslationY(float v) { ty = v; placePeer(); }
    public void setTranslationZ(float z) { }
    public void setElevation(float e) { }
    public void setScaleX(float s) { }
    public void setScaleY(float s) { }
    public void setRotation(float r) { }
    public void getLocationOnScreen(int[] out) {
        try { Point p = peer.getLocationOnScreen(); out[0] = p.x; out[1] = p.y; } catch (Exception e) { out[0] = out[1] = 0; }
    }
    public void getLocationInWindow(int[] out) {
        Point p = SwingUtilities.convertPoint(peer, 0, 0, SwingUtilities.getRootPane(peer));
        out[0] = p.x; out[1] = p.y;
    }

    // ---------------------------------------------------------------- aspecto
    public void setBackground(Drawable d) { background = d; invalidate(); }
    public void setBackgroundDrawable(Drawable d) { setBackground(d); }
    public Drawable getBackground() { return background; }
    public void setBackgroundColor(int c) { setBackground(new ColorDrawable(c)); }
    public void setBackgroundResource(int r) { if (r == 0) setBackground(null); }
    public void setForeground(Drawable d) { }
    public void setClipToOutline(boolean b) { }
    public void setOutlineProvider(Object o) { }
    public void setAlpha(float a) { alpha = Math.max(0, Math.min(1, a)); invalidate(); }
    public float getAlpha() { return alpha; }
    public void setVisibility(int v) {
        if (v == visibility) return;
        visibility = v;
        peer.setVisible(v == VISIBLE);
        requestLayout();
    }
    public int getVisibility() { return visibility; }
    public boolean isShown() { View v = this; while (v != null) { if (v.visibility != VISIBLE) return false; v = v.parent; } return true; }
    public boolean isAttachedToWindow() { return peer.isDisplayable(); }
    public void setLayerType(int t, android.graphics.Paint p) { }
    public void setSystemUiVisibility(int f) { }
    public void setOnApplyWindowInsetsListener(OnApplyWindowInsetsListener l) { }
    public WindowInsets getRootWindowInsets() { return null; }
    public void requestApplyInsets() { }
    public void setContentDescription(CharSequence s) { desc = s; peer.setToolTipText(s == null ? null : s.toString()); }
    public CharSequence getContentDescription() { return desc; }
    public void setHapticFeedbackEnabled(boolean b) { }
    public boolean performHapticFeedback(int c) { return true; }
    public void setKeepScreenOn(boolean b) { }
    public void setId(int i) { id = i; }
    public int getId() { return id; }
    public void setTag(Object o) { tag = o; }
    public Object getTag() { return tag; }
    public void setEnabled(boolean b) { enabled = b; invalidate(); }
    public boolean isEnabled() { return enabled; }
    public void setSelected(boolean b) { selected = b; invalidate(); }
    public boolean isSelected() { return selected; }
    public void setPressed(boolean b) { pressed = b; invalidate(); }
    public boolean isPressed() { return pressed; }
    public void setFocusable(boolean b) { peer.setFocusable(b); }
    public void setFocusableInTouchMode(boolean b) { peer.setFocusable(b); }
    public boolean requestFocus() { return peer.requestFocusInWindow(); }
    public void clearFocus() { }
    public boolean hasFocus() { return peer.isFocusOwner(); }
    public boolean isFocused() { return peer.isFocusOwner(); }
    public void setOnFocusChangeListener(OnFocusChangeListener l) { }
    public void setOnLayoutChangeListener(OnLayoutChangeListener l) { }
    public void bringToFront() { if (parent != null) parent.bringChildToFront(this); }
    public ViewPropertyAnimator animate() { return new ViewPropertyAnimator(this); }

    public void invalidate() { peer.repaint(); }
    public void postInvalidate() { peer.repaint(); }
    public void postInvalidateOnAnimation() { peer.repaint(); }

    // ---------------------------------------------------------------- dibujo
    protected void onDraw(Canvas c) { }
    protected void dispatchDraw(Canvas c) { }
    public void draw(Canvas c) {
        if (background != null) { background.setBounds(0, 0, getWidth(), getHeight()); background.draw(c); }
        onDraw(c);
    }
    /** Sombreado al presionar algo que se puede tocar (en vez del "ripple" de Android). */
    protected void drawPressed(Canvas c) {
        if (pressed && (clickable || longClickable) && touchL == null) {
            android.graphics.Paint p = new android.graphics.Paint();
            p.setColor(0x22000000);
            c.drawRect(0, 0, getWidth(), getHeight(), p);
        }
    }

    // ---------------------------------------------------------------- tiempos (en el hilo de la pantalla)
    private final HashMap<Runnable, ArrayList<Timer>> timers = new HashMap<>();
    public boolean post(Runnable r) { SwingUtilities.invokeLater(r); return true; }
    public boolean postDelayed(Runnable r, long ms) {
        Timer t = new Timer((int) Math.max(0, ms), null);
        t.setRepeats(false);
        t.addActionListener(e -> {
            ArrayList<Timer> l = timers.get(r);
            if (l != null) { l.remove(t); if (l.isEmpty()) timers.remove(r); }
            r.run();
        });
        timers.computeIfAbsent(r, k -> new ArrayList<>()).add(t);
        t.start();
        return true;
    }
    public boolean removeCallbacks(Runnable r) {
        ArrayList<Timer> l = timers.remove(r);
        if (l != null) for (Timer t : l) t.stop();
        return true;
    }

    // ---------------------------------------------------------------- toques
    public void setOnClickListener(OnClickListener l) { clickL = l; clickable = l != null || clickable; }
    public void setOnLongClickListener(OnLongClickListener l) { longL = l; longClickable = l != null || longClickable; }
    public void setOnTouchListener(OnTouchListener l) { touchL = l; }
    public void setClickable(boolean b) { clickable = b; }
    public void setLongClickable(boolean b) { longClickable = b; }
    public boolean isClickable() { return clickable; }
    public boolean hasOnClickListeners() { return clickL != null; }
    public boolean performClick() { if (clickL != null && enabled) { clickL.onClick(this); return true; } return false; }
    public boolean performLongClick() { return longL != null && enabled && longL.onLongClick(this); }
    public boolean callOnClick() { return performClick(); }

    private static final HashMap<Class<?>, Boolean> overrides = new HashMap<>();
    private boolean customTouch() {
        return overrides.computeIfAbsent(getClass(), k -> {
            try { return k.getMethod("onTouchEvent", MotionEvent.class).getDeclaringClass() != View.class; }
            catch (Exception e) { return false; }
        });
    }
    boolean wantsTouch() { return visibility == VISIBLE && (touchL != null || clickable || longClickable || customTouch()); }
    /** Botón derecho sin arrastrar (en Android existe desde la API 24). true si lo usó. */
    public boolean performContextClick(float x, float y) { return false; }
    private static final HashMap<Class<?>, Boolean> menus = new HashMap<>();
    private boolean ownMenu() {
        return menus.computeIfAbsent(getClass(), k -> {
            try { return k.getMethod("performContextClick", float.class, float.class).getDeclaringClass() != View.class; }
            catch (Exception e) { return false; }
        });
    }
    /** Rueda del mouse (dy en píxeles; shift = horizontal). true si la usó. */
    protected boolean onWheel(float x, float y, float dy, boolean shift) { return false; }

    private boolean longFired;
    private final Runnable longPress = () -> {
        if (pressed && longL != null) { longFired = true; pressed = false; invalidate(); performLongClick(); }
    };

    public boolean onTouchEvent(MotionEvent e) {
        if (!clickable && !longClickable) return false;
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = true; longFired = false; invalidate();
                if (longClickable) postDelayed(longPress, 500);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pressed && (x < -12 || y < -12 || x > getWidth() + 12 || y > getHeight() + 12)) {
                    pressed = false; removeCallbacks(longPress); invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                boolean click = pressed && !longFired;
                pressed = false; invalidate();
                if (click) performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress); pressed = false; invalidate();
                return true;
        }
        return true;
    }

    boolean dispatchTouch(MotionEvent e) {
        if (touchL != null && enabled && touchL.onTouch(this, e)) return true;
        return onTouchEvent(e);
    }

    /** Un toque sintetizado (x, y en coordenadas de esta vista; raw en la pantalla). */
    public void touch(int action, float... xy) {
        int n = xy.length / 2;
        float[] xs = new float[n], ys = new float[n], rx = new float[n], ry = new float[n];
        Point o;
        try { o = peer.getLocationOnScreen(); } catch (Exception ex) { o = new Point(); }
        for (int i = 0; i < n; i++) { xs[i] = xy[i * 2]; ys[i] = xy[i * 2 + 1]; rx[i] = xs[i] + o.x; ry[i] = ys[i] + o.y; }
        long now = System.currentTimeMillis();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) downAt = now;
        // con un dedo y el lápiz de la tableta cerca: es el lápiz, con su presión (Pen, lo llena Tablet)
        int tool = n == 1 ? Pen.tool() : MotionEvent.TOOL_TYPE_MOUSE;
        float pr = n == 1 ? Pen.pressure() : 1;
        MotionEvent e = new MotionEvent(action, xs, ys, rx, ry, downAt, now, tool, pr);
        e.setMeta(meta);
        dispatchTouch(e);
    }
    private long downAt;
    private static int meta; // Mayús en el último evento del mouse

    /** Zoom alrededor de (x, y): un pellizco de dos dedos. */
    public void pinch(float x, float y, float factor) {
        float d = 200;
        touch(MotionEvent.ACTION_POINTER_DOWN, x - d, y, x + d, y); // empieza ya con dos dedos: no dibuja nada
        touch(MotionEvent.ACTION_MOVE, x - d * factor, y, x + d * factor, y);
        touch(MotionEvent.ACTION_UP, x, y);
    }

    private final class Peer extends JComponent {
        @Override public void paint(Graphics g0) {
            if (visibility != VISIBLE) return;
            Graphics2D g = (Graphics2D) g0.create();
            try {
                if (alpha < 1) {
                    float base = g.getComposite() instanceof AlphaComposite ? ((AlphaComposite) g.getComposite()).getAlpha() : 1f;
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, base * alpha));
                }
                super.paint(g);
            } finally { g.dispose(); }
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                Canvas c = new Canvas(g, View.this.getWidth(), View.this.getHeight());
                View.this.draw(c);
                drawPressed(c);
            } finally { g.dispose(); }
        }
        @Override public void addNotify() { super.addNotify(); onAttachedToWindow(); }
        @Override public void removeNotify() { onDetachedFromWindow(); super.removeNotify(); }
    }

    protected void onSizeChanged(int w, int h, int ow, int oh) { }
    protected void onAttachedToWindow() { }
    protected void onDetachedFromWindow() { }

    // ---------------------------------------------------------------- el mouse → toques
    /** Vista que recibe un gesto que empezó en el componente c (la primera hacia arriba que quiere toques). */
    private static View target(View v) { while (v != null && !v.wantsTouch()) v = v.parent; return v; }

    private final class Mouse extends MouseAdapter {
        private View tgt;
        private int mode; // 1 un dedo, 2 desplazar (dos dedos), 3 "mantener presionado"
        private boolean longSent;
        private float[] right; // dónde se apretó el botón derecho, mientras no se arrastre

        private float[] at(MouseEvent e, View v) {
            meta = e.isShiftDown() ? KeyEvent.META_SHIFT_ON : 0;
            Point p = SwingUtilities.convertPoint(peer, e.getPoint(), v.peer);
            return new float[]{p.x, p.y};
        }

        @Override public void mousePressed(MouseEvent e) {
            if (mode != 0) return;
            View t = target(View.this);
            if (t == null || !t.enabled) return;
            float[] p = at(e, t);
            tgt = t;
            if (SwingUtilities.isLeftMouseButton(e) && !e.isAltDown()) {
                mode = 1;
                t.touch(MotionEvent.ACTION_DOWN, p[0], p[1]);
            } else if (SwingUtilities.isMiddleMouseButton(e) || (SwingUtilities.isRightMouseButton(e) && t.rightPans)
                    || (SwingUtilities.isLeftMouseButton(e) && e.isAltDown())) {
                mode = 2;
                right = SwingUtilities.isRightMouseButton(e) ? p : null;
                t.touch(MotionEvent.ACTION_POINTER_DOWN, p[0] - 200, p[1], p[0] + 200, p[1]);
            } else if (SwingUtilities.isRightMouseButton(e) && t.ownMenu()) {
                mode = 4; // su propio menú, al soltar
            } else if (SwingUtilities.isRightMouseButton(e)) {
                if (t.longL != null && t.touchL == null) { t.performLongClick(); tgt = null; return; }
                if (t.customTouch() || t.touchL != null) {
                    mode = 3;
                    longSent = false;
                    t.touch(MotionEvent.ACTION_DOWN, p[0], p[1]);
                    final View fv = t;
                    // los menús de "mantener presionado" se abren a los 500 ms: se suelta apenas pasan
                    Timer tm = new Timer(560, ev -> { if (mode == 3 && !longSent) { longSent = true; fv.touch(MotionEvent.ACTION_UP, p[0], p[1]); mode = 0; tgt = null; } });
                    tm.setRepeats(false);
                    tm.start();
                }
            }
        }
        @Override public void mouseDragged(MouseEvent e) {
            if (tgt == null) return;
            float[] p = at(e, tgt);
            if (right != null) { // un temblor de la mano no es arrastrar
                if (Math.hypot(p[0] - right[0], p[1] - right[1]) < 5) return;
                right = null;
            }
            if (mode == 1) tgt.touch(MotionEvent.ACTION_MOVE, p[0], p[1]);
            else if (mode == 2) tgt.touch(MotionEvent.ACTION_MOVE, p[0] - 200, p[1], p[0] + 200, p[1]);
        }
        @Override public void mouseReleased(MouseEvent e) {
            if (tgt == null) return;
            float[] p = at(e, tgt);
            if (mode == 4) {
                View t = tgt;
                mode = 0;
                tgt = null;
                t.performContextClick(p[0], p[1]);
                return;
            }
            if ((mode == 1 && SwingUtilities.isLeftMouseButton(e)) || mode == 2) {
                View t = tgt;
                float[] menu = right;
                right = null;
                t.touch(MotionEvent.ACTION_UP, p[0], p[1]);
                mode = 0;
                tgt = null;
                if (menu != null) t.performContextClick(menu[0], menu[1]);
            }
        }
        @Override public void mouseWheelMoved(MouseWheelEvent e) {
            double r = e.getPreciseWheelRotation();
            for (View v = View.this; v != null; v = v.parent) {
                Point p = SwingUtilities.convertPoint(peer, e.getPoint(), v.peer);
                if (v.wheelZooms && !e.isShiftDown() && mode == 0) { v.pinch(p.x, p.y, (float) Math.pow(1.12, -r)); return; }
                if (v.onWheel(p.x, p.y, (float) (r * 48 * ctx.getResources().getDisplayMetrics().density), e.isShiftDown())) return;
            }
        }
    }
}
