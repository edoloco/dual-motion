package android.graphics;

import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;

/**
 * android.graphics.Matrix sobre AffineTransform. En Android "post" = aplicar DESPUÉS (M' = T·M) y "pre" = aplicar
 * ANTES (M' = M·T); en AffineTransform eso es preConcatenate y concatenate, respectivamente.
 */
public class Matrix {
    public static final int MSCALE_X = 0, MSKEW_X = 1, MTRANS_X = 2, MSKEW_Y = 3, MSCALE_Y = 4, MTRANS_Y = 5,
            MPERSP_0 = 6, MPERSP_1 = 7, MPERSP_2 = 8;
    final AffineTransform at = new AffineTransform();

    public Matrix() { }
    public Matrix(Matrix src) { if (src != null) at.setTransform(src.at); }

    public AffineTransform awt() { return at; }
    public void set(Matrix src) { if (src == null) at.setToIdentity(); else at.setTransform(src.at); }
    public void setAwt(AffineTransform t) { at.setTransform(t); }
    public void reset() { at.setToIdentity(); }
    public boolean isIdentity() { return at.isIdentity(); }

    public void setTranslate(float dx, float dy) { at.setToTranslation(dx, dy); }
    public void setScale(float sx, float sy) { at.setToScale(sx, sy); }
    public void setScale(float sx, float sy, float px, float py) { at.setToTranslation(px, py); at.scale(sx, sy); at.translate(-px, -py); }
    public void setRotate(float deg) { at.setToRotation(Math.toRadians(deg)); }
    public void setRotate(float deg, float px, float py) { at.setToRotation(Math.toRadians(deg), px, py); }
    public void setConcat(Matrix a, Matrix b) { AffineTransform t = new AffineTransform(a.at); t.concatenate(b.at); at.setTransform(t); }

    public boolean preTranslate(float dx, float dy) { at.translate(dx, dy); return true; }
    public boolean preScale(float sx, float sy) { at.scale(sx, sy); return true; }
    public boolean preScale(float sx, float sy, float px, float py) { at.translate(px, py); at.scale(sx, sy); at.translate(-px, -py); return true; }
    public boolean preRotate(float deg) { at.rotate(Math.toRadians(deg)); return true; }
    public boolean preRotate(float deg, float px, float py) { at.rotate(Math.toRadians(deg), px, py); return true; }
    public boolean preConcat(Matrix m) { at.concatenate(m.at); return true; }

    public boolean postTranslate(float dx, float dy) { at.preConcatenate(AffineTransform.getTranslateInstance(dx, dy)); return true; }
    public boolean postScale(float sx, float sy) { at.preConcatenate(AffineTransform.getScaleInstance(sx, sy)); return true; }
    public boolean postScale(float sx, float sy, float px, float py) {
        AffineTransform t = AffineTransform.getTranslateInstance(px, py); t.scale(sx, sy); t.translate(-px, -py);
        at.preConcatenate(t); return true;
    }
    public boolean postRotate(float deg) { at.preConcatenate(AffineTransform.getRotateInstance(Math.toRadians(deg))); return true; }
    public boolean postRotate(float deg, float px, float py) { at.preConcatenate(AffineTransform.getRotateInstance(Math.toRadians(deg), px, py)); return true; }
    public boolean postConcat(Matrix m) { at.preConcatenate(m.at); return true; }

    public boolean invert(Matrix inverse) {
        try { inverse.at.setTransform(at.createInverse()); return true; }
        catch (NoninvertibleTransformException e) { return false; }
    }

    public void mapPoints(float[] pts) { at.transform(pts, 0, pts, 0, pts.length / 2); }
    public void mapPoints(float[] dst, float[] src) { at.transform(src, 0, dst, 0, src.length / 2); }
    public void mapPoints(float[] dst, int dstIndex, float[] src, int srcIndex, int count) { at.transform(src, srcIndex, dst, dstIndex, count); }
    public void mapVectors(float[] v) {
        double[] d = new double[v.length];
        for (int i = 0; i < v.length; i++) d[i] = v[i];
        at.deltaTransform(d, 0, d, 0, v.length / 2);
        for (int i = 0; i < v.length; i++) v[i] = (float) d[i];
    }
    public float mapRadius(float r) {
        double sx = Math.hypot(at.getScaleX(), at.getShearY()), sy = Math.hypot(at.getShearX(), at.getScaleY());
        return (float) (r * Math.sqrt(Math.abs(sx * sy)));
    }
    public boolean mapRect(RectF dst, RectF src) {
        float[] p = {src.left, src.top, src.right, src.top, src.right, src.bottom, src.left, src.bottom};
        mapPoints(p);
        float l = Math.min(Math.min(p[0], p[2]), Math.min(p[4], p[6])), r = Math.max(Math.max(p[0], p[2]), Math.max(p[4], p[6]));
        float t = Math.min(Math.min(p[1], p[3]), Math.min(p[5], p[7])), b = Math.max(Math.max(p[1], p[3]), Math.max(p[5], p[7]));
        dst.set(l, t, r, b);
        return at.getShearX() == 0 && at.getShearY() == 0;
    }
    public boolean mapRect(RectF r) { return mapRect(r, r); }

    public void getValues(float[] v) {
        v[MSCALE_X] = (float) at.getScaleX(); v[MSKEW_X] = (float) at.getShearX(); v[MTRANS_X] = (float) at.getTranslateX();
        v[MSKEW_Y] = (float) at.getShearY(); v[MSCALE_Y] = (float) at.getScaleY(); v[MTRANS_Y] = (float) at.getTranslateY();
        v[6] = 0; v[7] = 0; v[8] = 1;
    }
    public void setValues(float[] v) { at.setTransform(v[0], v[3], v[1], v[4], v[2], v[5]); }
    @Override public boolean equals(Object o) { return o instanceof Matrix && ((Matrix) o).at.equals(at); }
    @Override public int hashCode() { return at.hashCode(); }
    @Override public String toString() { return "Matrix" + at; }
}
