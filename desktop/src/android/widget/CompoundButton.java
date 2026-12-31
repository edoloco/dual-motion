package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;

/** Casilla o botón redondo con texto a la derecha. */
public abstract class CompoundButton extends Button {
    public interface OnCheckedChangeListener { void onCheckedChanged(CompoundButton b, boolean checked); }
    protected boolean checked;
    private OnCheckedChangeListener l;
    final java.util.ArrayList<OnCheckedChangeListener> internal = new java.util.ArrayList<>();
    protected final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);

    public CompoundButton(Context c) {
        super(c);
        setBackground(null);
        setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        float d = c.getResources().getDisplayMetrics().density;
        setPadding((int) (34 * d), (int) (8 * d), (int) (4 * d), (int) (8 * d));
        setOnClickListener(v -> toggle());
    }
    public boolean isChecked() { return checked; }
    public void setChecked(boolean b) {
        if (b == checked) return;
        checked = b;
        invalidate();
        if (l != null) l.onCheckedChanged(this, b);
        for (OnCheckedChangeListener x : new java.util.ArrayList<>(internal)) x.onCheckedChanged(this, b);
    }
    public void toggle() { setChecked(!checked); }
    public void setOnCheckedChangeListener(OnCheckedChangeListener x) { l = x; }
    public void setButtonTintList(Object o) { }

    @Override protected void onDraw(Canvas c) {
        drawButton(c);
        super.onDraw(c);
    }
    protected abstract void drawButton(Canvas c);
}
