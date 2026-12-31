package android.widget;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;

/** LinearLayout con el mismo algoritmo de medida que Android (pesos incluidos). */
public class LinearLayout extends ViewGroup {
    public static final int HORIZONTAL = 0, VERTICAL = 1;
    public static final int SHOW_DIVIDER_NONE = 0, SHOW_DIVIDER_MIDDLE = 2;

    public static class LayoutParams extends ViewGroup.MarginLayoutParams {
        public float weight;
        public int gravity = -1;
        public LayoutParams(int w, int h) { super(w, h); }
        public LayoutParams(int w, int h, float weight) { super(w, h); this.weight = weight; }
        public LayoutParams(ViewGroup.LayoutParams s) {
            super(s);
            if (s instanceof LayoutParams) { weight = ((LayoutParams) s).weight; gravity = ((LayoutParams) s).gravity; }
        }
    }

    private int orientation = HORIZONTAL, gravity = Gravity.START | Gravity.TOP;
    private float weightSum = -1;

    public LinearLayout(Context c) { super(c); }

    public void setOrientation(int o) { orientation = o; requestLayout(); }
    public int getOrientation() { return orientation; }
    public void setGravity(int g) { gravity = g; requestLayout(); }
    public void setWeightSum(float w) { weightSum = w; requestLayout(); }
    public void setBaselineAligned(boolean b) { }
    public void setShowDividers(int s) { }
    public void setDividerDrawable(android.graphics.drawable.Drawable d) { }

    @Override protected ViewGroup.LayoutParams generateDefaultLayoutParams() {
        return orientation == VERTICAL ? new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
    @Override protected ViewGroup.LayoutParams convert(ViewGroup.LayoutParams p) { return p instanceof LayoutParams ? p : new LayoutParams(p); }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        if (orientation == VERTICAL) measureVertical(wSpec, hSpec); else measureHorizontal(wSpec, hSpec);
    }

    private void measureVertical(int wSpec, int hSpec) {
        int total = 0, maxW = 0;
        float totalWeight = 0;
        boolean matchW = false, skipped = false;
        int wMode = MeasureSpec.getMode(wSpec), hMode = MeasureSpec.getMode(hSpec);
        for (View c : children) {
            if (c.getVisibility() == GONE) continue;
            LayoutParams lp = (LayoutParams) c.getLayoutParams();
            totalWeight += lp.weight;
            if (hMode == MeasureSpec.EXACTLY && lp.height == 0 && lp.weight > 0) {
                total += lp.topMargin + lp.bottomMargin;
                skipped = true;
            } else {
                int old = lp.height;
                if (lp.height == 0 && lp.weight > 0) lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                measureChildWithMargins(c, wSpec, 0, hSpec, totalWeight == 0 ? total : 0);
                lp.height = old;
                total += c.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
            }
            if (wMode != MeasureSpec.EXACTLY && lp.width == ViewGroup.LayoutParams.MATCH_PARENT) matchW = true;
            maxW = Math.max(maxW, c.getMeasuredWidth() + lp.leftMargin + lp.rightMargin);
        }
        total += getPaddingTop() + getPaddingBottom();
        int hSize = resolveSize(Math.max(total, getSuggestedMinimumHeight()), hSpec);
        int delta = hSize - total;
        if (skipped || (delta != 0 && totalWeight > 0)) {
            float sum = weightSum > 0 ? weightSum : totalWeight;
            total = 0;
            maxW = 0;
            for (View c : children) {
                if (c.getVisibility() == GONE) continue;
                LayoutParams lp = (LayoutParams) c.getLayoutParams();
                if (lp.weight > 0) {
                    int share = sum > 0 ? (int) (lp.weight * delta / sum) : 0;
                    sum -= lp.weight;
                    delta -= share;
                    int ch = (lp.height != 0 || hMode != MeasureSpec.EXACTLY) ? Math.max(0, c.getMeasuredHeight() + share) : Math.max(0, share);
                    int cw = getChildMeasureSpec(wSpec, getPaddingLeft() + getPaddingRight() + lp.leftMargin + lp.rightMargin, lp.width);
                    c.measure(cw, MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY));
                }
                total += c.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
                maxW = Math.max(maxW, c.getMeasuredWidth() + lp.leftMargin + lp.rightMargin);
            }
            total += getPaddingTop() + getPaddingBottom();
        }
        int w = resolveSize(Math.max(maxW + getPaddingLeft() + getPaddingRight(), getSuggestedMinimumWidth()), wSpec);
        setMeasuredDimension(w, hSize);
        if (matchW) {
            int exact = MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY);
            for (View c : children) {
                if (c.getVisibility() == GONE) continue;
                LayoutParams lp = (LayoutParams) c.getLayoutParams();
                if (lp.width == ViewGroup.LayoutParams.MATCH_PARENT) {
                    int oh = lp.height;
                    lp.height = c.getMeasuredHeight();
                    measureChildWithMargins(c, exact, 0, hSpec, 0);
                    lp.height = oh;
                }
            }
        }
    }

    private void measureHorizontal(int wSpec, int hSpec) {
        int total = 0, maxH = 0;
        float totalWeight = 0;
        boolean matchH = false, skipped = false;
        int wMode = MeasureSpec.getMode(wSpec), hMode = MeasureSpec.getMode(hSpec);
        for (View c : children) {
            if (c.getVisibility() == GONE) continue;
            LayoutParams lp = (LayoutParams) c.getLayoutParams();
            totalWeight += lp.weight;
            if (wMode == MeasureSpec.EXACTLY && lp.width == 0 && lp.weight > 0) {
                total += lp.leftMargin + lp.rightMargin;
                skipped = true;
            } else {
                int old = lp.width;
                if (lp.width == 0 && lp.weight > 0) lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                measureChildWithMargins(c, wSpec, totalWeight == 0 ? total : 0, hSpec, 0);
                lp.width = old;
                total += c.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
            }
            if (hMode != MeasureSpec.EXACTLY && lp.height == ViewGroup.LayoutParams.MATCH_PARENT) matchH = true;
            maxH = Math.max(maxH, c.getMeasuredHeight() + lp.topMargin + lp.bottomMargin);
        }
        total += getPaddingLeft() + getPaddingRight();
        int wSize = resolveSize(Math.max(total, getSuggestedMinimumWidth()), wSpec);
        int delta = wSize - total;
        if (skipped || (delta != 0 && totalWeight > 0)) {
            float sum = weightSum > 0 ? weightSum : totalWeight;
            total = 0;
            maxH = 0;
            for (View c : children) {
                if (c.getVisibility() == GONE) continue;
                LayoutParams lp = (LayoutParams) c.getLayoutParams();
                if (lp.weight > 0) {
                    int share = sum > 0 ? (int) (lp.weight * delta / sum) : 0;
                    sum -= lp.weight;
                    delta -= share;
                    int cw = (lp.width != 0 || wMode != MeasureSpec.EXACTLY) ? Math.max(0, c.getMeasuredWidth() + share) : Math.max(0, share);
                    int ch = getChildMeasureSpec(hSpec, getPaddingTop() + getPaddingBottom() + lp.topMargin + lp.bottomMargin, lp.height);
                    c.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), ch);
                }
                total += c.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
                maxH = Math.max(maxH, c.getMeasuredHeight() + lp.topMargin + lp.bottomMargin);
            }
            total += getPaddingLeft() + getPaddingRight();
        }
        int h = resolveSize(Math.max(maxH + getPaddingTop() + getPaddingBottom(), getSuggestedMinimumHeight()), hSpec);
        setMeasuredDimension(wSize, h);
        if (matchH) {
            int exact = MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY);
            for (View c : children) {
                if (c.getVisibility() == GONE) continue;
                LayoutParams lp = (LayoutParams) c.getLayoutParams();
                if (lp.height == ViewGroup.LayoutParams.MATCH_PARENT) {
                    int ow = lp.width;
                    lp.width = c.getMeasuredWidth();
                    measureChildWithMargins(c, wSpec, 0, exact, 0);
                    lp.width = ow;
                }
            }
        }
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t;
        if (orientation == VERTICAL) {
            int content = 0;
            for (View c : children) if (c.getVisibility() != GONE) {
                LayoutParams lp = (LayoutParams) c.getLayoutParams();
                content += c.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
            }
            int space = h - getPaddingTop() - getPaddingBottom();
            int y = getPaddingTop() + (Gravity.v(gravity) == 2 ? space - content : Gravity.v(gravity) == 1 ? (space - content) / 2 : 0);
            for (View c : children) {
                if (c.getVisibility() == GONE) continue;
                LayoutParams lp = (LayoutParams) c.getLayoutParams();
                int g = lp.gravity >= 0 ? lp.gravity : gravity;
                int cw = c.getMeasuredWidth(), avail = w - getPaddingLeft() - getPaddingRight();
                int x = getPaddingLeft() + lp.leftMargin;
                int hg = Gravity.h(g);
                if (hg == 1) x = getPaddingLeft() + (avail - cw) / 2 + lp.leftMargin - lp.rightMargin;
                else if (hg == 2) x = w - getPaddingRight() - lp.rightMargin - cw;
                y += lp.topMargin;
                c.layout(x, y, x + cw, y + c.getMeasuredHeight());
                y += c.getMeasuredHeight() + lp.bottomMargin;
            }
        } else {
            int content = 0;
            for (View c : children) if (c.getVisibility() != GONE) {
                LayoutParams lp = (LayoutParams) c.getLayoutParams();
                content += c.getMeasuredWidth() + lp.leftMargin + lp.rightMargin;
            }
            int space = w - getPaddingLeft() - getPaddingRight();
            int x = getPaddingLeft() + (Gravity.h(gravity) == 2 ? space - content : Gravity.h(gravity) == 1 ? (space - content) / 2 : 0);
            for (View c : children) {
                if (c.getVisibility() == GONE) continue;
                LayoutParams lp = (LayoutParams) c.getLayoutParams();
                int g = lp.gravity >= 0 ? lp.gravity : gravity;
                int ch = c.getMeasuredHeight(), avail = h - getPaddingTop() - getPaddingBottom();
                int y = getPaddingTop() + lp.topMargin;
                int vg = Gravity.v(g);
                if (vg == 1) y = getPaddingTop() + (avail - ch) / 2 + lp.topMargin - lp.bottomMargin;
                else if (vg == 2) y = h - getPaddingBottom() - lp.bottomMargin - ch;
                x += lp.leftMargin;
                c.layout(x, y, x + c.getMeasuredWidth(), y + ch);
                x += c.getMeasuredWidth() + lp.rightMargin;
            }
        }
    }
}
