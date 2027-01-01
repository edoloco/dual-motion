package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

public class ProgressBar extends View {
    protected int max = 100, min = 0, progress;
    protected final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean indeterminate;

    public ProgressBar(Context c) { super(c); }
    public ProgressBar(Context c, Object attrs, int style) { super(c); }

    public synchronized void setMax(int m) { max = Math.max(min + 1, m); progress = Math.min(progress, max); invalidate(); }
    public synchronized int getMax() { return max; }
    public synchronized void setMin(int m) { min = m; invalidate(); }
    public synchronized void setProgress(int v) { setProgressInternal(v, false); }
    public synchronized int getProgress() { return progress; }
    public void setIndeterminate(boolean b) { indeterminate = b; invalidate(); }
    protected void setProgressInternal(int v, boolean user) { progress = Math.max(min, Math.min(max, v)); invalidate(); }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        float d = getResources().getDisplayMetrics().density;
        setMeasuredDimension(resolveSize((int) (200 * d), wSpec), resolveSize((int) (16 * d), hSpec));
    }

    @Override protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float cy = getHeight() / 2f, x0 = getPaddingLeft(), x1 = getWidth() - getPaddingRight();
        p.setStyle(Paint.Style.FILL);
        p.setColor(android.content.res.Skin.rail);
        c.drawRoundRect(new RectF(x0, cy - 2 * d, x1, cy + 2 * d), 2 * d, 2 * d, p);
        p.setColor(android.content.res.Skin.accent);
        float f = indeterminate ? (System.currentTimeMillis() % 1500) / 1500f : (progress - min) / (float) Math.max(1, max - min);
        c.drawRoundRect(new RectF(x0, cy - 2 * d, x0 + (x1 - x0) * f, cy + 2 * d), 2 * d, 2 * d, p);
        if (indeterminate) postInvalidate();
    }
}
