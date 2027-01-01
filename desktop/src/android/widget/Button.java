package android.widget;

import android.content.Context;
import android.view.Gravity;

public class Button extends TextView {
    public Button(Context c) {
        super(c);
        setGravity(Gravity.CENTER);
        setClickable(true);
        float d = c.getResources().getDisplayMetrics().density;
        setPadding((int) (16 * d), (int) (8 * d), (int) (16 * d), (int) (8 * d));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(android.content.res.Skin.chip);
        g.setCornerRadius(6 * d);
        setBackground(g);
    }
}
