package android.graphics;

import java.awt.geom.PathIterator;
import java.util.ArrayList;

/** Mide un camino aplanado en contornos de segmentos rectos (suficiente para muestrear a lo largo). */
public class PathMeasure {
    private final ArrayList<float[]> contours = new ArrayList<>(); // x0,y0,x1,y1,... por contorno
    private final ArrayList<Boolean> closedC = new ArrayList<>();
    private int cur = -1;
    private float[] cum; // largo acumulado del contorno actual
    private boolean forceClosed;

    public PathMeasure() { }
    public PathMeasure(Path path, boolean forceClosed) { setPath(path, forceClosed); }

    public void setPath(Path path, boolean forceClosed) {
        this.forceClosed = forceClosed;
        contours.clear();
        closedC.clear();
        if (path != null) {
            PathIterator it = path.p.getPathIterator(null, 0.05);
            float[] c = new float[6];
            ArrayList<Float> pts = null;
            float sx = 0, sy = 0;
            while (!it.isDone()) {
                int t = it.currentSegment(c);
                if (t == PathIterator.SEG_MOVETO) {
                    if (pts != null && pts.size() >= 4) push(pts, false);
                    pts = new ArrayList<>();
                    pts.add(c[0]); pts.add(c[1]);
                    sx = c[0]; sy = c[1];
                } else if (t == PathIterator.SEG_LINETO) {
                    if (pts == null) { pts = new ArrayList<>(); pts.add(0f); pts.add(0f); }
                    pts.add(c[0]); pts.add(c[1]);
                } else if (t == PathIterator.SEG_CLOSE) {
                    if (pts != null) { pts.add(sx); pts.add(sy); push(pts, true); pts = null; }
                }
                it.next();
            }
            if (pts != null && pts.size() >= 2) push(pts, false);
        }
        cur = -1;
        nextContour();
    }

    private void push(ArrayList<Float> pts, boolean closed) {
        if (forceClosed && !closed && pts.size() >= 4) { pts.add(pts.get(0)); pts.add(pts.get(1)); closed = true; }
        float[] a = new float[pts.size()];
        for (int i = 0; i < a.length; i++) a[i] = pts.get(i);
        contours.add(a);
        closedC.add(closed);
    }

    public boolean nextContour() {
        cur++;
        if (cur >= contours.size()) { cum = new float[]{0}; return false; }
        float[] a = contours.get(cur);
        cum = new float[a.length / 2];
        for (int i = 1; i < cum.length; i++)
            cum[i] = cum[i - 1] + (float) Math.hypot(a[i * 2] - a[i * 2 - 2], a[i * 2 + 1] - a[i * 2 - 1]);
        return true;
    }

    public float getLength() { return cum == null || cum.length == 0 ? 0 : cum[cum.length - 1]; }
    public boolean isClosed() { return cur >= 0 && cur < closedC.size() && closedC.get(cur); }

    public boolean getPosTan(float d, float[] pos, float[] tan) {
        if (cur < 0 || cur >= contours.size()) return false;
        float[] a = contours.get(cur);
        int n = cum.length;
        if (n == 1) { if (pos != null) { pos[0] = a[0]; pos[1] = a[1]; } if (tan != null) { tan[0] = 1; tan[1] = 0; } return true; }
        d = Math.max(0, Math.min(getLength(), d));
        int i = 1;
        while (i < n - 1 && cum[i] < d) i++;
        float seg = cum[i] - cum[i - 1], t = seg <= 0 ? 0 : (d - cum[i - 1]) / seg;
        float x0 = a[i * 2 - 2], y0 = a[i * 2 - 1], x1 = a[i * 2], y1 = a[i * 2 + 1];
        if (pos != null) { pos[0] = x0 + (x1 - x0) * t; pos[1] = y0 + (y1 - y0) * t; }
        if (tan != null) {
            float l = (float) Math.hypot(x1 - x0, y1 - y0);
            tan[0] = l == 0 ? 1 : (x1 - x0) / l; tan[1] = l == 0 ? 0 : (y1 - y0) / l;
        }
        return true;
    }

    public boolean getSegment(float a0, float b0, Path dst, boolean startWithMoveTo) {
        if (cur < 0 || cur >= contours.size() || b0 <= a0) return false;
        float[] q = new float[2];
        getPosTan(a0, q, null);
        if (startWithMoveTo) dst.moveTo(q[0], q[1]); else dst.lineTo(q[0], q[1]);
        float[] a = contours.get(cur);
        for (int i = 0; i < cum.length; i++) if (cum[i] > a0 && cum[i] < b0) dst.lineTo(a[i * 2], a[i * 2 + 1]);
        getPosTan(b0, q, null);
        dst.lineTo(q[0], q[1]);
        return true;
    }
}
