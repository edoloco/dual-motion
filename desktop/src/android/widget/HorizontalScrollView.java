package android.widget;

import android.content.Context;
import android.view.View;

/** Desplazamiento horizontal (la rueda del mouse también lo mueve). */
public class HorizontalScrollView extends FrameLayout {
    private int scroll;
    private boolean fill;

    public HorizontalScrollView(Context c) { super(c); }
    public void setFillViewport(boolean b) { fill = b; requestLayout(); }
    public void setHorizontalScrollBarEnabled(boolean b) { }
    public void setVerticalScrollBarEnabled(boolean b) { }
    public void setSmoothScrollingEnabled(boolean b) { }
    public void setOverScrollMode(int m) { }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int maxW = 0, maxH = 0;
        for (View c : children) {
            if (c.getVisibility() == GONE) continue;
            MarginLayoutParams lp = (MarginLayoutParams) c.getLayoutParams();
            int ch = getChildMeasureSpec(hSpec, getPaddingTop() + getPaddingBottom() + lp.topMargin + lp.bottomMargin, lp.height);
            c.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), ch);
            maxW = Math.max(maxW, c.getMeasuredWidth() + lp.leftMargin + lp.rightMargin);
            maxH = Math.max(maxH, c.getMeasuredHeight() + lp.topMargin + lp.bottomMargin);
        }
        int w = resolveSize(maxW + getPaddingLeft() + getPaddingRight(), wSpec);
        int h = resolveSize(maxH + getPaddingTop() + getPaddingBottom(), hSpec);
        setMeasuredDimension(w, h);
        if (fill && !children.isEmpty()) {
            View c = children.get(0);
            int vw = w - getPaddingLeft() - getPaddingRight();
            if (c.getMeasuredWidth() < vw)
                c.measure(MeasureSpec.makeMeasureSpec(vw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(c.getMeasuredHeight(), MeasureSpec.EXACTLY));
        }
    }

    private int range() {
        if (children.isEmpty()) return 0;
        return Math.max(0, children.get(0).getMeasuredWidth() - (getWidth() - getPaddingLeft() - getPaddingRight()));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        scroll = Math.max(0, Math.min(scroll, range()));
        for (View c : children) {
            if (c.getVisibility() == GONE) continue;
            MarginLayoutParams lp = (MarginLayoutParams) c.getLayoutParams();
            int x = getPaddingLeft() + lp.leftMargin - scroll, y = getPaddingTop() + lp.topMargin;
            c.layout(x, y, x + c.getMeasuredWidth(), y + c.getMeasuredHeight());
        }
    }

    public void scrollTo(int x, int y) { scroll = Math.max(0, Math.min(x, range())); onLayout(false, getLeft(), getTop(), getRight(), getBottom()); invalidate(); }
    public void smoothScrollTo(int x, int y) { scrollTo(x, y); }
    public int getScrollX() { return scroll; }
    public boolean fullScroll(int dir) { scrollTo(dir == 66 ? Integer.MAX_VALUE / 4 : 0, 0); return true; }

    @Override protected boolean onWheel(float x, float y, float dy, boolean shift) {
        if (range() <= 0) return false;
        scrollTo(scroll + Math.round(dy), 0);
        return true;
    }
}
