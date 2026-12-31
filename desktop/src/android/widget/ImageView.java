package android.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

public class ImageView extends View {
    public enum ScaleType { MATRIX, FIT_XY, FIT_START, FIT_CENTER, FIT_END, CENTER, CENTER_CROP, CENTER_INSIDE }
    private Bitmap bmp;
    private Drawable dr;
    private ScaleType type = ScaleType.FIT_CENTER;
    private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    public ImageView(Context c) { super(c); }
    public void setImageBitmap(Bitmap b) { bmp = b; dr = null; requestLayout(); invalidate(); }
    public void setImageDrawable(Drawable d) { dr = d; bmp = null; invalidate(); }
    public void setImageResource(int r) { }
    public void setScaleType(ScaleType t) { type = t; invalidate(); }
    public void setAdjustViewBounds(boolean b) { }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int iw = bmp == null ? 0 : bmp.getWidth(), ih = bmp == null ? 0 : bmp.getHeight();
        setMeasuredDimension(resolveSize(iw + getPaddingLeft() + getPaddingRight(), wSpec), resolveSize(ih + getPaddingTop() + getPaddingBottom(), hSpec));
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth() - getPaddingLeft() - getPaddingRight(), h = getHeight() - getPaddingTop() - getPaddingBottom();
        if (dr != null) { dr.setBounds(getPaddingLeft(), getPaddingTop(), (int) (getPaddingLeft() + w), (int) (getPaddingTop() + h)); dr.draw(c); return; }
        if (bmp == null || w <= 0 || h <= 0) return;
        float bw = bmp.getWidth(), bh = bmp.getHeight();
        RectF dst;
        switch (type) {
            case FIT_XY: dst = new RectF(0, 0, w, h); break;
            case CENTER_CROP: {
                float k = Math.max(w / bw, h / bh);
                dst = new RectF((w - bw * k) / 2, (h - bh * k) / 2, (w + bw * k) / 2, (h + bh * k) / 2);
                break;
            }
            case CENTER: dst = new RectF((w - bw) / 2, (h - bh) / 2, (w + bw) / 2, (h + bh) / 2); break;
            default: {
                float k = Math.min(w / bw, h / bh);
                if (type == ScaleType.CENTER_INSIDE) k = Math.min(1, k);
                dst = new RectF((w - bw * k) / 2, (h - bh * k) / 2, (w + bw * k) / 2, (h + bh * k) / 2);
            }
        }
        dst.offset(getPaddingLeft(), getPaddingTop());
        c.save();
        c.clipRect(getPaddingLeft(), getPaddingTop(), getPaddingLeft() + w, getPaddingTop() + h);
        c.drawBitmap(bmp, new Rect(0, 0, (int) bw, (int) bh), dst, p);
        c.restore();
    }
}
