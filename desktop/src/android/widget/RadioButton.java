package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;

public class RadioButton extends CompoundButton {
    public RadioButton(Context c) { super(c); }
    @Override public void toggle() { if (!checked) setChecked(true); }
    @Override protected void drawButton(Canvas c) {
        float d = getResources().getDisplayMetrics().density, r = 9 * d, cx = 8 * d + r, cy = getHeight() / 2f;
        bp.setStyle(Paint.Style.STROKE);
        bp.setStrokeWidth(2 * d);
        bp.setColor(checked ? android.content.res.Skin.accent : android.content.res.Skin.medium);
        c.drawCircle(cx, cy, r - d, bp);
        if (checked) {
            bp.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, cy, r * 0.5f, bp);
        }
    }
}
