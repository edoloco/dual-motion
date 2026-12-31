package android.widget;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Desplazamiento vertical: el hijo se mide sin límite de alto y se mueve con la rueda o arrastrando la barra. */
public class ScrollView extends FrameLayout {
    public static final int FOCUS_UP = 33, FOCUS_DOWN = 130;
    protected int scroll;
    private boolean fill;

    public ScrollView(Context c) { super(c); }
    public void setFillViewport(boolean b) { fill = b; requestLayout(); }
    public void setVerticalScrollBarEnabled(boolean b) { }
    public void setHorizontalScrollBarEnabled(boolean b) { }
    public void setSmoothScrollingEnabled(boolean b) { }
    public void setOverScrollMode(int m) { }
    public void setScrollbarFadingEnabled(boolean b) { }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int maxW = 0, maxH = 0;
        for (View c : children) {
            if (c.getVisibility() == GONE) continue;
            MarginLayoutParams lp = (MarginLayoutParams) c.getLayoutParams();
            int cw = getChildMeasureSpec(wSpec, getPaddingLeft() + getPaddingRight() + lp.leftMargin + lp.rightMargin, lp.width);
            c.measure(cw, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            maxW = Math.max(maxW, c.getMeasuredWidth() + lp.leftMargin + lp.rightMargin);
            maxH = Math.max(maxH, c.getMeasuredHeight() + lp.topMargin + lp.bottomMargin);
        }
        int w = resolveSize(maxW + getPaddingLeft() + getPaddingRight(), wSpec);
        int h = resolveSize(maxH + getPaddingTop() + getPaddingBottom(), hSpec);
        setMeasuredDimension(w, h);
        if (fill && !children.isEmpty()) {
            View c = children.get(0);
            int vh = h - getPaddingTop() - getPaddingBottom();
            if (c.getMeasuredHeight() < vh)
                c.measure(MeasureSpec.makeMeasureSpec(c.getMeasuredWidth(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(vh, MeasureSpec.EXACTLY));
        }
    }

    private int range() {
        if (children.isEmpty()) return 0;
        return Math.max(0, children.get(0).getMeasuredHeight() - (getHeight() - getPaddingTop() - getPaddingBottom()));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        scroll = Math.max(0, Math.min(scroll, range()));
        for (View c : children) {
            if (c.getVisibility() == GONE) continue;
            MarginLayoutParams lp = (MarginLayoutParams) c.getLayoutParams();
            int x = getPaddingLeft() + lp.leftMargin, y = getPaddingTop() + lp.topMargin - scroll;
            c.layout(x, y, x + c.getMeasuredWidth(), y + c.getMeasuredHeight());
        }
    }

    public void scrollTo(int x, int y) {
        scroll = Math.max(0, Math.min(y, range()));
        onLayout(false, getLeft(), getTop(), getRight(), getBottom());
        invalidate();
    }
    public void scrollBy(int x, int y) { scrollTo(0, scroll + y); }
    public void smoothScrollTo(int x, int y) { scrollTo(x, y); }
    public boolean fullScroll(int dir) { scrollTo(0, dir == FOCUS_DOWN ? Integer.MAX_VALUE / 4 : 0); return true; }
    public int getScrollY() { return scroll; }
    public int getScrollX() { return 0; }

    @Override protected boolean onWheel(float x, float y, float dy, boolean shift) {
        if (range() <= 0) return false;
        int before = scroll;
        scrollBy(0, Math.round(dy));
        return scroll != before || true;
    }

    @Override protected void onDraw(android.graphics.Canvas c) { }

    /** Barra fina a la derecha para ver cuánto queda (encima de los hijos). */
    @Override public void draw(android.graphics.Canvas c) {
        super.draw(c);
    }
}
