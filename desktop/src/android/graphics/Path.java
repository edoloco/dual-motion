package android.graphics;

import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

/** android.graphics.Path sobre Path2D (los ángulos de los arcos siguen la convención de Android: grados, horario). */
public class Path {
    public enum FillType { WINDING, EVEN_ODD, INVERSE_WINDING, INVERSE_EVEN_ODD }
    public enum Direction { CW, CCW }
    public enum Op { DIFFERENCE, INTERSECT, UNION, XOR, REVERSE_DIFFERENCE }

    Path2D.Float p = new Path2D.Float(Path2D.WIND_NON_ZERO);
    private FillType fill = FillType.WINDING;
    boolean any;

    public Path() { }
    public Path(Path src) { set(src); }

    public Path2D.Float awt() { return p; }
    public void set(Path src) {
        p = new Path2D.Float(src.p);
        fill = src.fill;
        any = src.any;
    }
    public void reset() { p = new Path2D.Float(p.getWindingRule()); any = false; }
    public void rewind() { reset(); }
    public boolean isEmpty() { return !any; }
    public void setFillType(FillType ft) {
        fill = ft;
        p.setWindingRule(ft == FillType.EVEN_ODD || ft == FillType.INVERSE_EVEN_ODD ? Path2D.WIND_EVEN_ODD : Path2D.WIND_NON_ZERO);
    }
    public FillType getFillType() { return fill; }
    public boolean isInverseFillType() { return fill == FillType.INVERSE_WINDING || fill == FillType.INVERSE_EVEN_ODD; }
    public void incReserve(int n) { }

    private void ensureStart() { if (p.getCurrentPoint() == null) p.moveTo(0, 0); }
    public void moveTo(float x, float y) { p.moveTo(x, y); any = true; }
    public void rMoveTo(float dx, float dy) { Point2D c = p.getCurrentPoint(); moveTo((c == null ? 0 : (float) c.getX()) + dx, (c == null ? 0 : (float) c.getY()) + dy); }
    public void lineTo(float x, float y) { ensureStart(); p.lineTo(x, y); any = true; }
    public void rLineTo(float dx, float dy) { ensureStart(); Point2D c = p.getCurrentPoint(); lineTo((float) c.getX() + dx, (float) c.getY() + dy); }
    public void quadTo(float x1, float y1, float x2, float y2) { ensureStart(); p.quadTo(x1, y1, x2, y2); any = true; }
    public void cubicTo(float x1, float y1, float x2, float y2, float x3, float y3) { ensureStart(); p.curveTo(x1, y1, x2, y2, x3, y3); any = true; }
    public void close() { if (p.getCurrentPoint() != null) p.closePath(); }
    public void setLastPoint(float x, float y) { lineTo(x, y); }

    private void add(Shape s) { p.append(s, false); any = true; }
    public void addRect(float l, float t, float r, float b, Direction d) { add(new Rectangle2D.Float(Math.min(l, r), Math.min(t, b), Math.abs(r - l), Math.abs(b - t))); }
    public void addRect(RectF r, Direction d) { addRect(r.left, r.top, r.right, r.bottom, d); }
    public void addOval(float l, float t, float r, float b, Direction d) { add(new Ellipse2D.Float(l, t, r - l, b - t)); }
    public void addOval(RectF r, Direction d) { addOval(r.left, r.top, r.right, r.bottom, d); }
    public void addCircle(float x, float y, float rad, Direction d) { add(new Ellipse2D.Float(x - rad, y - rad, rad * 2, rad * 2)); }
    public void addRoundRect(RectF r, float rx, float ry, Direction d) { add(new RoundRectangle2D.Float(r.left, r.top, r.width(), r.height(), rx * 2, ry * 2)); }
    public void addRoundRect(float l, float t, float r, float b, float rx, float ry, Direction d) { addRoundRect(new RectF(l, t, r, b), rx, ry, d); }
    public void addArc(RectF o, float start, float sweep) { add(new Arc2D.Float(o.left, o.top, o.width(), o.height(), -start, -sweep, Arc2D.OPEN)); }
    public void arcTo(RectF o, float start, float sweep, boolean forceMoveTo) {
        Arc2D.Float a = new Arc2D.Float(o.left, o.top, o.width(), o.height(), -start, -sweep, Arc2D.OPEN);
        p.append(a, !forceMoveTo && p.getCurrentPoint() != null);
        any = true;
    }
    public void arcTo(RectF o, float start, float sweep) { arcTo(o, start, sweep, false); }
    public void addPath(Path src) { p.append(src.p, false); any |= src.any; }
    public void addPath(Path src, float dx, float dy) { p.append(src.p.createTransformedShape(AffineTransform.getTranslateInstance(dx, dy)), false); any |= src.any; }
    public void addPath(Path src, Matrix m) { p.append(src.p.createTransformedShape(m.at), false); any |= src.any; }

    public void offset(float dx, float dy) { p.transform(AffineTransform.getTranslateInstance(dx, dy)); }
    public void offset(float dx, float dy, Path dst) { if (dst == null) { offset(dx, dy); return; } dst.set(this); dst.offset(dx, dy); }
    public void transform(Matrix m) { p.transform(m.at); }
    public void transform(Matrix m, Path dst) { if (dst == null) { transform(m); return; } dst.set(this); dst.transform(m); }

    public void computeBounds(RectF out, boolean exact) {
        if (!any) { out.setEmpty(); return; }
        Rectangle2D r = p.getBounds2D();
        out.set((float) r.getMinX(), (float) r.getMinY(), (float) r.getMaxX(), (float) r.getMaxY());
    }

    public boolean op(Path other, Op op) { return op(this, other, op); }
    public boolean op(Path a, Path b, Op op) {
        Area A = new Area(a.p), B = new Area(b.p);
        switch (op) {
            case DIFFERENCE: A.subtract(B); break;
            case INTERSECT: A.intersect(B); break;
            case UNION: A.add(B); break;
            case XOR: A.exclusiveOr(B); break;
            case REVERSE_DIFFERENCE: B.subtract(A); A = B; break;
        }
        p = new Path2D.Float(A);
        any = !A.isEmpty();
        return true;
    }
    public boolean isRect(RectF r) { return false; }
    public boolean isConvex() { return false; }
}
