package android.graphics.drawable;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

/** Fondo con color o degradado, esquinas redondeadas y borde (como GradientDrawable de Android). */
public class GradientDrawable extends Drawable {
    public static final int RECTANGLE = 0, OVAL = 1, LINE = 2, RING = 3, LINEAR_GRADIENT = 0, RADIAL_GRADIENT = 1;
    public enum Orientation { TOP_BOTTOM, TR_BL, RIGHT_LEFT, BR_TL, BOTTOM_TOP, BL_TR, LEFT_RIGHT, TL_BR }

    private int shape = RECTANGLE, color, strokeW, strokeC;
    private int[] colors;
    private Orientation orient = Orientation.TOP_BOTTOM;
    private float radius, dashW, dashGap;
    private float[] radii;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public GradientDrawable() { }
    public GradientDrawable(Orientation o, int[] colors) { orient = o; this.colors = colors; }

    public void setShape(int s) { shape = s; }
    public void setColor(int c) { color = c; colors = null; }
    public void setColors(int[] c) { colors = c; }
    public void setOrientation(Orientation o) { orient = o; }
    public void setGradientType(int t) { }
    public void setCornerRadius(float r) { radius = r; radii = null; }
    public void setCornerRadii(float[] r) { radii = r; }
    public void setStroke(int w, int c) { strokeW = w; strokeC = c; dashW = dashGap = 0; }
    public void setStroke(int w, int c, float dw, float gap) { strokeW = w; strokeC = c; dashW = dw; dashGap = gap; }
    public void setSize(int w, int h) { }

    private Path outline(RectF r) {
        Path path = new Path();
        if (shape == OVAL) { path.addOval(r, Path.Direction.CW); return path; }
        if (radii != null && radii.length >= 8) {
            // esquinas distintas: arriba-izq, arriba-der, abajo-der, abajo-izq (x, y cada una)
            float tl = Math.min(radii[0], Math.min(r.width(), r.height()) / 2), tr = Math.min(radii[2], Math.min(r.width(), r.height()) / 2);
            float br = Math.min(radii[4], Math.min(r.width(), r.height()) / 2), bl = Math.min(radii[6], Math.min(r.width(), r.height()) / 2);
            path.moveTo(r.left + tl, r.top);
            path.lineTo(r.right - tr, r.top);
            if (tr > 0) path.arcTo(new RectF(r.right - tr * 2, r.top, r.right, r.top + tr * 2), -90, 90);
            path.lineTo(r.right, r.bottom - br);
            if (br > 0) path.arcTo(new RectF(r.right - br * 2, r.bottom - br * 2, r.right, r.bottom), 0, 90);
            path.lineTo(r.left + bl, r.bottom);
            if (bl > 0) path.arcTo(new RectF(r.left, r.bottom - bl * 2, r.left + bl * 2, r.bottom), 90, 90);
            path.lineTo(r.left, r.top + tl);
            if (tl > 0) path.arcTo(new RectF(r.left, r.top, r.left + tl * 2, r.top + tl * 2), 180, 90);
            path.close();
            return path;
        }
        float rad = Math.min(radius, Math.min(r.width(), r.height()) / 2);
        path.addRoundRect(r, rad, rad, Path.Direction.CW);
        return path;
    }

    @Override public void draw(Canvas c) {
        if (bounds.isEmpty()) return;
        RectF r = new RectF(bounds.left, bounds.top, bounds.right, bounds.bottom);
        float half = strokeW / 2f;
        RectF in = new RectF(r.left + half, r.top + half, r.right - half, r.bottom - half);
        Path fill = outline(strokeW > 0 ? in : r);
        p.setStyle(Paint.Style.FILL);
        p.setPathEffect(null);
        if (colors != null && colors.length > 0) {
            float x0 = r.left, y0 = r.top, x1 = r.left, y1 = r.bottom;
            switch (orient) {
                case LEFT_RIGHT: x1 = r.right; y1 = r.top; break;
                case RIGHT_LEFT: x0 = r.right; x1 = r.left; y1 = r.top; break;
                case BOTTOM_TOP: y0 = r.bottom; y1 = r.top; break;
                case TL_BR: x1 = r.right; break;
                case BR_TL: x0 = r.right; y0 = r.bottom; y1 = r.top; break;
                case TR_BL: x0 = r.right; break;
                case BL_TR: y0 = r.bottom; x1 = r.right; y1 = r.top; break;
                default: break;
            }
            p.setColor(0xFF000000 | (alpha << 24 >>> 24));
            p.setAlpha(alpha);
            p.setShader(new LinearGradient(x0, y0, x1, y1, colors, null, Shader.TileMode.CLAMP));
            c.drawPath(fill, p);
            p.setShader(null);
        } else if ((color >>> 24) != 0) {
            p.setColor(color);
            if (alpha < 255) p.setAlpha((color >>> 24) * alpha / 255);
            c.drawPath(fill, p);
        }
        if (strokeW > 0 && (strokeC >>> 24) != 0) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(strokeW);
            p.setColor(strokeC);
            if (dashW > 0) p.setPathEffect(new android.graphics.DashPathEffect(new float[]{dashW, dashGap}, 0));
            c.drawPath(outline(in), p);
            p.setPathEffect(null);
        }
    }
}
