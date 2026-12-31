package android.graphics;

import java.awt.LinearGradientPaint;
import java.awt.MultipleGradientPaint;
import java.awt.geom.Point2D;

public class LinearGradient extends Shader {
    private final java.awt.Paint p;

    public LinearGradient(float x0, float y0, float x1, float y1, int c0, int c1, TileMode tile) {
        this(x0, y0, x1, y1, new int[]{c0, c1}, null, tile);
    }

    public LinearGradient(float x0, float y0, float x1, float y1, int[] colors, float[] pos, TileMode tile) {
        if (x0 == x1 && y0 == y1) x1 += 0.001f;
        int n = colors.length;
        float[] f = new float[n];
        java.awt.Color[] c = new java.awt.Color[n];
        for (int i = 0; i < n; i++) {
            float v = pos != null ? pos[i] : (n == 1 ? 0 : i / (float) (n - 1));
            if (i > 0 && v <= f[i - 1]) v = Math.min(1f, f[i - 1] + 1e-5f);
            f[i] = v;
            c[i] = new java.awt.Color(colors[i], true);
        }
        MultipleGradientPaint.CycleMethod cm = tile == TileMode.REPEAT ? MultipleGradientPaint.CycleMethod.REPEAT
                : tile == TileMode.MIRROR ? MultipleGradientPaint.CycleMethod.REFLECT : MultipleGradientPaint.CycleMethod.NO_CYCLE;
        p = n == 1 ? c[0] : new LinearGradientPaint(new Point2D.Float(x0, y0), new Point2D.Float(x1, y1), f, c, cm);
    }

    @Override java.awt.Paint awt() { return p; }
}
