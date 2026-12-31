package android.graphics.drawable;

import android.graphics.Canvas;
import android.graphics.Paint;

public class ColorDrawable extends Drawable {
    private int color;
    private final Paint p = new Paint();
    public ColorDrawable() { }
    public ColorDrawable(int c) { color = c; }
    public void setColor(int c) { color = c; }
    public int getColor() { return color; }
    @Override public void draw(Canvas c) {
        if ((color >>> 24) == 0) return;
        p.setColor(color);
        c.drawRect(bounds.left, bounds.top, bounds.right, bounds.bottom, p);
    }
}
