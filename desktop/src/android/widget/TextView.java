package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;

import java.util.ArrayList;

/** Texto con ajuste de líneas, puntos suspensivos y gravedad (como TextView de Android). */
public class TextView extends View {
    public enum BufferType { NORMAL, SPANNABLE, EDITABLE }

    protected CharSequence text = "";
    protected CharSequence hint;
    protected final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int color = android.content.res.Skin.strong, hintColor = android.content.res.Skin.weak, gravity = Gravity.TOP | Gravity.START;
    private boolean single, allCaps;
    private int maxLines = Integer.MAX_VALUE, minLines = 0, minWidthPx, maxWidthPx = Integer.MAX_VALUE;
    private TextUtils.TruncateAt ellipsize;
    private float spacingAdd, spacingMult = 1;
    private ArrayList<String> lines = new ArrayList<>();
    private int linesFor = -1;

    public TextView(Context c) {
        super(c);
        paint.setTextSize(14 * c.getResources().getDisplayMetrics().scaledDensity);
        paint.setTypeface(Typeface.DEFAULT);
    }

    public void setText(CharSequence s) { text = s == null ? "" : s; linesFor = -1; requestLayout(); invalidate(); }
    public void setText(CharSequence s, BufferType t) { setText(s); }
    public void setText(int res) { }
    public CharSequence getText() { return text; }
    public void append(CharSequence s) { setText(text.toString() + s); }
    public int length() { return text.length(); }
    public void setHint(CharSequence h) { hint = h; invalidate(); }
    public CharSequence getHint() { return hint; }
    public void setTextColor(int c) { color = c; invalidate(); }
    public int getCurrentTextColor() { return color; }
    public void setHintTextColor(int c) { hintColor = c; }
    public void setTextSize(float sp) { setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); }
    public void setTextSize(int unit, float v) {
        paint.setTextSize(TypedValue.applyDimension(unit, v, getResources().getDisplayMetrics()));
        linesFor = -1;
        requestLayout();
        invalidate();
    }
    public float getTextSize() { return paint.getTextSize(); }
    public void setTypeface(Typeface t) { paint.setTypeface(t); linesFor = -1; requestLayout(); invalidate(); }
    public void setTypeface(Typeface t, int style) { setTypeface(Typeface.create(t, style)); }
    public Typeface getTypeface() { return paint.getTypeface(); }
    public Paint getPaint() { return paint; }
    public void setGravity(int g) { gravity = g; invalidate(); }
    public int getGravity() { return gravity; }
    public void setSingleLine(boolean b) { single = b; if (b) maxLines = 1; else if (maxLines == 1) maxLines = Integer.MAX_VALUE; linesFor = -1; requestLayout(); }
    public void setSingleLine() { setSingleLine(true); }
    public void setMaxLines(int n) { maxLines = Math.max(1, n); linesFor = -1; requestLayout(); }
    public int getMaxLines() { return maxLines; }
    public void setMinLines(int n) { minLines = n; requestLayout(); }
    public void setLines(int n) { minLines = n; maxLines = n; requestLayout(); }
    public void setEllipsize(TextUtils.TruncateAt t) { ellipsize = t; linesFor = -1; requestLayout(); }
    public void setLineSpacing(float add, float mult) { spacingAdd = add; spacingMult = mult; requestLayout(); }
    public void setAllCaps(boolean b) { allCaps = b; linesFor = -1; requestLayout(); }
    public void setMinWidth(int px) { minWidthPx = px; requestLayout(); }
    public void setMaxWidth(int px) { maxWidthPx = px; requestLayout(); }
    public void setMinHeight(int px) { setMinimumHeight(px); }
    public void setMinEms(int n) { }
    public void setIncludeFontPadding(boolean b) { }
    public void setTextAlignment(int a) { }
    public void setShadowLayer(float r, float dx, float dy, int c) { }
    public void setCompoundDrawablePadding(int p) { }
    public void setLetterSpacing(float s) { }
    public void setHorizontallyScrolling(boolean b) { }
    public void setTextIsSelectable(boolean b) { }
    public void setMovementMethod(Object m) { }
    public void setLinkTextColor(int c) { }

    protected String shown() { String s = text.toString(); return allCaps ? s.toUpperCase() : s; }
    protected float lineHeight() { return paint.getFontSpacing() * spacingMult + spacingAdd; }

    /** Parte el texto en líneas para un ancho (palabra por palabra), con "…" si no cabe. */
    protected ArrayList<String> breakLines(String s, int width) {
        ArrayList<String> out = new ArrayList<>();
        if (width <= 0) width = Integer.MAX_VALUE / 4;
        String[] paras = s.split("\n", -1);
        for (String para : paras) {
            if (single) { out.add(para); continue; }
            if (paint.measureText(para) <= width) { out.add(para); continue; }
            StringBuilder line = new StringBuilder();
            for (String word : para.split("(?<= )")) {
                String tryLine = line + word;
                if (line.length() > 0 && paint.measureText(tryLine.trim()) > width) {
                    out.add(line.toString().replaceAll(" +$", ""));
                    line = new StringBuilder();
                }
                // una palabra más ancha que la línea: se corta por letras
                while (paint.measureText(word) > width && word.length() > 1) {
                    int n = word.length();
                    while (n > 1 && paint.measureText(word.substring(0, n)) > width) n--;
                    if (line.length() > 0) { out.add(line.toString()); line = new StringBuilder(); }
                    out.add(word.substring(0, n));
                    word = word.substring(n);
                }
                line.append(word);
            }
            out.add(line.toString().replaceAll(" +$", ""));
        }
        if (single && out.size() > 1) { String j = String.join(" ", out); out.clear(); out.add(j); }
        if (out.size() > maxLines) {
            ArrayList<String> cut = new ArrayList<>(out.subList(0, maxLines));
            if (ellipsize != null) cut.set(maxLines - 1, cut.get(maxLines - 1) + "…");
            out = cut;
        }
        if (ellipsize != null || single) {
            for (int i = 0; i < out.size(); i++) {
                String l = out.get(i);
                if (paint.measureText(l) > width && ellipsize != null) {
                    while (l.length() > 1 && paint.measureText(l + "…") > width) l = l.substring(0, l.length() - 1);
                    out.set(i, l + "…");
                }
            }
        }
        return out;
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int wMode = MeasureSpec.getMode(wSpec), wSize = MeasureSpec.getSize(wSpec);
        int padW = getPaddingLeft() + getPaddingRight(), padH = getPaddingTop() + getPaddingBottom();
        String s = shown();
        int avail = wMode == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE / 4 : Math.min(wSize, maxWidthPx) - padW;
        ArrayList<String> ls = breakLines(s.isEmpty() && hint != null ? hint.toString() : s, avail);
        float maxLine = 0;
        for (String l : ls) maxLine = Math.max(maxLine, paint.measureText(l));
        int w;
        if (wMode == MeasureSpec.EXACTLY) w = wSize;
        else {
            w = (int) Math.ceil(maxLine) + padW;
            w = Math.max(w, Math.max(minWidthPx, getSuggestedMinimumWidth()));
            w = Math.min(w, maxWidthPx);
            if (wMode == MeasureSpec.AT_MOST) w = Math.min(w, wSize);
        }
        lines = breakLines(s, w - padW);
        linesFor = w;
        int n = Math.max(Math.max(lines.size(), minLines), 1);
        int h = (int) Math.ceil(n * lineHeight()) + padH;
        h = Math.max(h, getSuggestedMinimumHeight());
        setMeasuredDimension(w, resolveSize(h, hSpec));
    }

    @Override protected void onDraw(Canvas c) {
        drawText(c);
    }

    protected void drawText(Canvas c) {
        int w = getWidth(), h = getHeight();
        boolean useHint = text.length() == 0 && hint != null;
        String s = useHint ? hint.toString() : shown();
        if (s.isEmpty()) return;
        int cw = w - getPaddingLeft() - getPaddingRight();
        ArrayList<String> ls = linesFor == w && !useHint ? lines : breakLines(s, cw);
        Paint.FontMetrics fm = paint.getFontMetrics();
        float lh = lineHeight(), total = ls.size() * lh;
        int vg = Gravity.v(gravity), hg = Gravity.h(gravity);
        float top = getPaddingTop();
        float ch = h - getPaddingTop() - getPaddingBottom();
        if (vg == 1) top += (ch - total) / 2;
        else if (vg == 2) top += ch - total;
        paint.setColor(useHint ? hintColor : color);
        if (!isEnabled()) paint.setAlpha(paint.getAlpha() / 2);
        c.save();
        c.clipRect(0, 0, w, h);
        for (int i = 0; i < ls.size(); i++) {
            String l = ls.get(i);
            float lw = paint.measureText(l), x = getPaddingLeft();
            if (hg == 1) x += (cw - lw) / 2;
            else if (hg == 2) x += cw - lw;
            c.drawText(l, x, top + i * lh - fm.ascent + (lh - (fm.descent - fm.ascent)) / 2, paint);
        }
        c.restore();
    }
}
