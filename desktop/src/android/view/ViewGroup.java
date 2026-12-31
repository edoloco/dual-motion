package android.view;

import android.content.Context;
import android.graphics.Canvas;

import java.util.ArrayList;

/** Grupo de vistas: hijos, medidas (como Android) y la disposición la hace cada subclase. */
public abstract class ViewGroup extends View implements ViewParent {
    public static class LayoutParams {
        public static final int MATCH_PARENT = -1, FILL_PARENT = -1, WRAP_CONTENT = -2;
        public int width, height;
        public LayoutParams(int w, int h) { width = w; height = h; }
        public LayoutParams(LayoutParams s) { width = s.width; height = s.height; }
    }
    public static class MarginLayoutParams extends LayoutParams {
        public int leftMargin, topMargin, rightMargin, bottomMargin;
        public MarginLayoutParams(int w, int h) { super(w, h); }
        public MarginLayoutParams(LayoutParams s) {
            super(s);
            if (s instanceof MarginLayoutParams) {
                MarginLayoutParams m = (MarginLayoutParams) s;
                leftMargin = m.leftMargin; topMargin = m.topMargin; rightMargin = m.rightMargin; bottomMargin = m.bottomMargin;
            }
        }
        public void setMargins(int l, int t, int r, int b) { leftMargin = l; topMargin = t; rightMargin = r; bottomMargin = b; }
        public void setMarginStart(int s) { leftMargin = s; }
        public void setMarginEnd(int e) { rightMargin = e; }
    }

    protected final ArrayList<View> children = new ArrayList<>();
    private boolean clipChildren = true;

    public ViewGroup(Context c) { super(c); }

    protected LayoutParams generateDefaultLayoutParams() { return new MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); }
    protected LayoutParams convert(LayoutParams p) { return p instanceof MarginLayoutParams ? p : new MarginLayoutParams(p); }

    public void addView(View v) { addView(v, -1, v.getLayoutParams() != null ? v.getLayoutParams() : generateDefaultLayoutParams()); }
    public void addView(View v, int index) { addView(v, index, v.getLayoutParams() != null ? v.getLayoutParams() : generateDefaultLayoutParams()); }
    public void addView(View v, int w, int h) { LayoutParams p = generateDefaultLayoutParams(); p.width = w; p.height = h; addView(v, -1, p); }
    public void addView(View v, LayoutParams p) { addView(v, -1, p); }
    public void addView(View v, int index, LayoutParams p) {
        if (v.parent != null) throw new IllegalStateException("The specified child already has a parent.");
        v.setLayoutParams(convert(p));
        v.parent = this;
        if (index < 0 || index > children.size()) index = children.size();
        children.add(index, v);
        // en Swing el primero se dibuja arriba: el orden de Android (el último arriba) se invierte
        component().add(v.component(), children.size() - 1 - index);
        requestLayout();
        invalidate();
    }
    public void removeView(View v) {
        if (children.remove(v)) {
            component().remove(v.component());
            v.parent = null;
            requestLayout();
            invalidate();
        }
    }
    public void removeViewAt(int i) { if (i >= 0 && i < children.size()) removeView(children.get(i)); }
    public void removeAllViews() {
        for (View v : new ArrayList<>(children)) { component().remove(v.component()); v.parent = null; }
        children.clear();
        requestLayout();
        invalidate();
    }
    public int getChildCount() { return children.size(); }
    public View getChildAt(int i) { return i >= 0 && i < children.size() ? children.get(i) : null; }
    public int indexOfChild(View v) { return children.indexOf(v); }
    public void bringChildToFront(View v) {
        if (!children.remove(v)) return;
        children.add(v);
        component().setComponentZOrder(v.component(), 0);
        requestLayout();
        invalidate();
    }
    public void setClipChildren(boolean b) { clipChildren = b; }
    public void setClipToPadding(boolean b) { }
    public void requestDisallowInterceptTouchEvent(boolean b) { }
    public void setLayoutTransition(Object o) { }

    // ---------------------------------------------------------------- medidas (como Android)
    public static int getChildMeasureSpec(int spec, int padding, int childDimension) {
        int mode = MeasureSpec.getMode(spec), size = Math.max(0, MeasureSpec.getSize(spec) - padding);
        int rs = 0, rm = 0;
        switch (mode) {
            case MeasureSpec.EXACTLY:
                if (childDimension >= 0) { rs = childDimension; rm = MeasureSpec.EXACTLY; }
                else if (childDimension == LayoutParams.MATCH_PARENT) { rs = size; rm = MeasureSpec.EXACTLY; }
                else { rs = size; rm = MeasureSpec.AT_MOST; }
                break;
            case MeasureSpec.AT_MOST:
                if (childDimension >= 0) { rs = childDimension; rm = MeasureSpec.EXACTLY; }
                else if (childDimension == LayoutParams.MATCH_PARENT) { rs = size; rm = MeasureSpec.AT_MOST; }
                else { rs = size; rm = MeasureSpec.AT_MOST; }
                break;
            default:
                if (childDimension >= 0) { rs = childDimension; rm = MeasureSpec.EXACTLY; }
                else { rs = 0; rm = MeasureSpec.UNSPECIFIED; }
        }
        return MeasureSpec.makeMeasureSpec(rs, rm);
    }

    protected void measureChildWithMargins(View c, int wSpec, int wUsed, int hSpec, int hUsed) {
        MarginLayoutParams lp = (MarginLayoutParams) c.getLayoutParams();
        int cw = getChildMeasureSpec(wSpec, getPaddingLeft() + getPaddingRight() + lp.leftMargin + lp.rightMargin + wUsed, lp.width);
        int ch = getChildMeasureSpec(hSpec, getPaddingTop() + getPaddingBottom() + lp.topMargin + lp.bottomMargin + hUsed, lp.height);
        c.measure(cw, ch);
    }
    protected void measureChild(View c, int wSpec, int hSpec) {
        LayoutParams lp = c.getLayoutParams();
        c.measure(getChildMeasureSpec(wSpec, getPaddingLeft() + getPaddingRight(), lp.width),
                getChildMeasureSpec(hSpec, getPaddingTop() + getPaddingBottom(), lp.height));
    }

    @Override protected void dispatchDraw(Canvas c) { }
}
