package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;

/** Deslizador: se arrastra con el mouse (o la rueda encima). */
public class SeekBar extends ProgressBar {
    public interface OnSeekBarChangeListener {
        void onProgressChanged(SeekBar s, int progress, boolean fromUser);
        void onStartTrackingTouch(SeekBar s);
        void onStopTrackingTouch(SeekBar s);
    }
    private OnSeekBarChangeListener l;
    private boolean dragging;

    public SeekBar(Context c) { super(c); }
    public void setOnSeekBarChangeListener(OnSeekBarChangeListener x) { l = x; }
    public void setThumb(Object o) { }
    public void setSplitTrack(boolean b) { }
    public void setKeyProgressIncrement(int i) { }

    @Override protected void setProgressInternal(int v, boolean user) {
        int old = progress;
        super.setProgressInternal(v, user);
        if (progress != old && l != null) l.onProgressChanged(this, progress, user);
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        float d = getResources().getDisplayMetrics().density;
        setMeasuredDimension(resolveSize((int) (200 * d), wSpec), resolveSize((int) (32 * d) + getPaddingTop() + getPaddingBottom(), hSpec));
    }

    private float pad() { return 12 * getResources().getDisplayMetrics().density; }

    @Override protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float cy = getPaddingTop() + (getHeight() - getPaddingTop() - getPaddingBottom()) / 2f;
        float x0 = getPaddingLeft() + pad(), x1 = getWidth() - getPaddingRight() - pad();
        float f = (progress - min) / (float) Math.max(1, max - min), x = x0 + (x1 - x0) * f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(isEnabled() ? android.content.res.Skin.rail : android.content.res.Skin.fade(android.content.res.Skin.rail));
        c.drawRoundRect(new RectF(x0, cy - 1.5f * d, x1, cy + 1.5f * d), 2 * d, 2 * d, p);
        p.setColor(isEnabled() ? android.content.res.Skin.accent : android.content.res.Skin.fade(android.content.res.Skin.accent));
        c.drawRoundRect(new RectF(x0, cy - 1.5f * d, x, cy + 1.5f * d), 2 * d, 2 * d, p);
        c.drawCircle(x, cy, (dragging ? 8 : 7) * d, p);
    }

    private void track(float x) {
        float x0 = getPaddingLeft() + pad(), x1 = getWidth() - getPaddingRight() - pad();
        float f = Math.max(0, Math.min(1, (x - x0) / Math.max(1, x1 - x0)));
        setProgressInternal(min + Math.round(f * (max - min)), true);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (l != null) l.onStartTrackingTouch(this);
                track(e.getX());
                return true;
            case MotionEvent.ACTION_MOVE: track(e.getX()); return true;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                if (dragging) { track(e.getX()); dragging = false; invalidate(); if (l != null) l.onStopTrackingTouch(this); }
                return true;
        }
        return true;
    }

    @Override protected boolean onWheel(float x, float y, float dy, boolean shift) {
        if (!isEnabled()) return false;
        if (l != null) l.onStartTrackingTouch(this);
        int step = Math.max(1, (max - min) / 50);
        setProgressInternal(progress + (dy > 0 ? -step : step), true);
        if (l != null) l.onStopTrackingTouch(this);
        return true;
    }
}
