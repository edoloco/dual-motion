package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;

/** Lista desplegable: muestra la opción elegida; al tocarla aparece la lista. */
public class Spinner extends AdapterView<SpinnerAdapter> {
    private SpinnerAdapter adapter;
    private int sel;
    private OnItemSelectedListener l;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public Spinner(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        p.setTextSize(16 * d);
        setPadding((int) (8 * d), (int) (10 * d), (int) (28 * d), (int) (10 * d));
        setOnClickListener(v -> open());
    }

    @Override public SpinnerAdapter getAdapter() { return adapter; }
    @Override public void setAdapter(SpinnerAdapter a) { adapter = a; sel = 0; requestLayout(); invalidate(); fireLater(); }
    public void setSelection(int i) { sel = Math.max(0, i); invalidate(); fireLater(); }
    public void setSelection(int i, boolean animate) { setSelection(i); }
    public int getSelectedItemPosition() { return sel; }
    public Object getSelectedItem() { return adapter == null || sel >= adapter.getCount() ? null : adapter.getItem(sel); }
    public void setOnItemSelectedListener(OnItemSelectedListener x) { l = x; fireLater(); }
    public void setPopupBackgroundDrawable(Object d) { }

    private boolean pending;
    private void fireLater() {
        if (pending) return;
        pending = true;
        post(() -> { pending = false; if (l != null && adapter != null && sel < adapter.getCount()) l.onItemSelected(this, this, sel, sel); });
    }

    private void open() {
        if (adapter == null) return;
        JPopupMenu m = new JPopupMenu();
        java.awt.Font f = new java.awt.Font("Segoe UI", java.awt.Font.PLAIN, 12).deriveFont(p.getTextSize());
        for (int i = 0; i < adapter.getCount(); i++) {
            final int k = i;
            JMenuItem it = new JMenuItem(String.valueOf(adapter.getItem(i)));
            it.setFont(f);
            it.addActionListener(e -> { sel = k; invalidate(); if (l != null) l.onItemSelected(this, this, k, k); });
            m.add(it);
        }
        m.show(component(), 0, getHeight());
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        float maxW = 0;
        if (adapter != null) for (int i = 0; i < adapter.getCount(); i++) maxW = Math.max(maxW, p.measureText(String.valueOf(adapter.getItem(i))));
        int w = (int) Math.ceil(maxW) + getPaddingLeft() + getPaddingRight();
        int h = (int) Math.ceil(p.getFontSpacing()) + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(resolveSize(w, wSpec), resolveSize(h, hSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) { }

    @Override protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        Object it = getSelectedItem();
        p.setColor(android.content.res.Skin.strong);
        p.setStyle(Paint.Style.FILL);
        Paint.FontMetrics fm = p.getFontMetrics();
        if (it != null) c.drawText(String.valueOf(it), getPaddingLeft(), (getHeight() - fm.ascent - fm.descent) / 2f, p);
        Path a = new Path();
        float ax = getWidth() - 18 * d, ay = getHeight() / 2f;
        a.moveTo(ax - 5 * d, ay - 2.5f * d); a.lineTo(ax + 5 * d, ay - 2.5f * d); a.lineTo(ax, ay + 3.5f * d); a.close();
        p.setColor(android.content.res.Skin.medium);
        c.drawPath(a, p);
        c.drawRect(getPaddingLeft(), getHeight() - 2 * d, getWidth() - 4 * d, getHeight() - d, p);
    }
}
