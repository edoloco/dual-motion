package android.widget;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;

public class FrameLayout extends ViewGroup {
    public static class LayoutParams extends ViewGroup.MarginLayoutParams {
        public int gravity = -1;
        public LayoutParams(int w, int h) { super(w, h); }
        public LayoutParams(int w, int h, int gravity) { super(w, h); this.gravity = gravity; }
        public LayoutParams(ViewGroup.LayoutParams s) { super(s); if (s instanceof LayoutParams) gravity = ((LayoutParams) s).gravity; }
    }

    private boolean measureAll;

    public FrameLayout(Context c) { super(c); }
    public void setMeasureAllChildren(boolean b) { measureAll = b; }
    public void setForegroundGravity(int g) { }

    @Override protected ViewGroup.LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }
    @Override protected ViewGroup.LayoutParams convert(ViewGroup.LayoutParams p) { return p instanceof LayoutParams ? p : new LayoutParams(p); }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        boolean exact = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY && MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY;
        int maxW = 0, maxH = 0;
        java.util.ArrayList<View> again = new java.util.ArrayList<>();
        for (View c : children) {
            if (c.getVisibility() == GONE && !measureAll) continue;
            measureChildWithMargins(c, wSpec, 0, hSpec, 0);
            LayoutParams lp = (LayoutParams) c.getLayoutParams();
            maxW = Math.max(maxW, c.getMeasuredWidth() + lp.leftMargin + lp.rightMargin);
            maxH = Math.max(maxH, c.getMeasuredHeight() + lp.topMargin + lp.bottomMargin);
            if (!exact && (lp.width == ViewGroup.LayoutParams.MATCH_PARENT || lp.height == ViewGroup.LayoutParams.MATCH_PARENT)) again.add(c);
        }
        maxW += getPaddingLeft() + getPaddingRight();
        maxH += getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(resolveSize(Math.max(maxW, getSuggestedMinimumWidth()), wSpec),
                resolveSize(Math.max(maxH, getSuggestedMinimumHeight()), hSpec));
        if (again.size() > 1 || (again.size() == 1 && !exact)) {
            for (View c : again) {
                LayoutParams lp = (LayoutParams) c.getLayoutParams();
                int cw = lp.width == ViewGroup.LayoutParams.MATCH_PARENT
                        ? MeasureSpec.makeMeasureSpec(Math.max(0, getMeasuredWidth() - getPaddingLeft() - getPaddingRight() - lp.leftMargin - lp.rightMargin), MeasureSpec.EXACTLY)
                        : getChildMeasureSpec(wSpec, getPaddingLeft() + getPaddingRight() + lp.leftMargin + lp.rightMargin, lp.width);
                int ch = lp.height == ViewGroup.LayoutParams.MATCH_PARENT
                        ? MeasureSpec.makeMeasureSpec(Math.max(0, getMeasuredHeight() - getPaddingTop() - getPaddingBottom() - lp.topMargin - lp.bottomMargin), MeasureSpec.EXACTLY)
                        : getChildMeasureSpec(hSpec, getPaddingTop() + getPaddingBottom() + lp.topMargin + lp.bottomMargin, lp.height);
                c.measure(cw, ch);
            }
        }
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t;
        int pl = getPaddingLeft(), pt = getPaddingTop(), pr = w - getPaddingRight(), pb = h - getPaddingBottom();
        for (View c : children) {
            if (c.getVisibility() == GONE) continue;
            LayoutParams lp = (LayoutParams) c.getLayoutParams();
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            int g = lp.gravity < 0 ? Gravity.TOP | Gravity.START : lp.gravity;
            int x, y;
            switch (Gravity.h(g)) {
                case 1: x = pl + (pr - pl - cw) / 2 + lp.leftMargin - lp.rightMargin; break;
                case 2: x = pr - cw - lp.rightMargin; break;
                default: x = pl + lp.leftMargin;
            }
            switch (Gravity.v(g)) {
                case 1: y = pt + (pb - pt - ch) / 2 + lp.topMargin - lp.bottomMargin; break;
                case 2: y = pb - ch - lp.bottomMargin; break;
                default: y = pt + lp.topMargin;
            }
            c.layout(x, y, x + cw, y + ch);
        }
    }
}
