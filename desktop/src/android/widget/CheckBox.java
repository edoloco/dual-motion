package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

public class CheckBox extends CompoundButton {
    public CheckBox(Context c) { super(c); }
    @Override protected void drawButton(Canvas c) {
        float d = getResources().getDisplayMetrics().density, s = 18 * d, x = 8 * d, y = (getHeight() - s) / 2;
        RectF r = new RectF(x, y, x + s, y + s);
        if (checked) {
            bp.setStyle(Paint.Style.FILL);
            bp.setColor(android.content.res.Skin.accent);
            c.drawRoundRect(r, 3 * d, 3 * d, bp);
            bp.setStyle(Paint.Style.STROKE);
            bp.setStrokeWidth(2.2f * d);
            bp.setStrokeCap(Paint.Cap.ROUND);
            bp.setStrokeJoin(Paint.Join.ROUND);
            bp.setColor(0xFFFFFFFF);
            Path p = new Path();
            p.moveTo(x + s * 0.22f, y + s * 0.52f);
            p.lineTo(x + s * 0.42f, y + s * 0.72f);
            p.lineTo(x + s * 0.78f, y + s * 0.3f);
            c.drawPath(p, bp);
        } else {
            bp.setStyle(Paint.Style.STROKE);
            bp.setStrokeWidth(2 * d);
            bp.setColor(android.content.res.Skin.medium);
            r.inset(d, d);
            c.drawRoundRect(r, 3 * d, 3 * d, bp);
        }
    }
}
