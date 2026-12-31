package android.graphics;

import java.awt.geom.Area;
import java.awt.geom.Rectangle2D;

/** Región: un área (java.awt.geom.Area), recortada al rectángulo dado. */
public class Region {
    public enum Op { DIFFERENCE, INTERSECT, UNION, XOR, REVERSE_DIFFERENCE, REPLACE }
    private Area a = new Area();

    public Region() { }
    public Region(int l, int t, int r, int b) { a = new Area(new Rectangle2D.Float(l, t, r - l, b - t)); }
    public Region(Region r) { a = new Area(r.a); }

    public boolean setPath(Path path, Region clip) {
        Area x = new Area(path.p);
        if (clip != null) x.intersect(clip.a);
        a = x;
        return !a.isEmpty();
    }
    public boolean set(int l, int t, int r, int b) { a = new Area(new Rectangle2D.Float(l, t, r - l, b - t)); return !a.isEmpty(); }
    public boolean isEmpty() { return a.isEmpty(); }
    /** Un punto está dentro si su píxel (x, y)..(x+1, y+1) lo está, como en Android. */
    public boolean contains(int x, int y) { return a.contains(x + 0.5, y + 0.5); }
    public boolean op(Region r, Op op) {
        switch (op) {
            case DIFFERENCE: a.subtract(r.a); break;
            case INTERSECT: a.intersect(r.a); break;
            case UNION: a.add(r.a); break;
            case XOR: a.exclusiveOr(r.a); break;
            case REPLACE: a = new Area(r.a); break;
            case REVERSE_DIFFERENCE: Area b = new Area(r.a); b.subtract(a); a = b; break;
        }
        return !a.isEmpty();
    }
    public Path getBoundaryPath() { Path p = new Path(); p.p.append(a, false); return p; }
}
