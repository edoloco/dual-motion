package cl.dualmotion;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;

import java.util.ArrayList;

/**
 * Pincel y borrador como en Flash:
 *  - El pincel pinta RELLENO (una forma de relleno sin línea, que el cubo puede recolorear y el borrador cortar),
 *    con los modos Normal, Pintar rellenos (queda bajo las líneas), Pintar detrás y Pintar dentro.
 *  - El borrador borra por donde pasa, como un pincel: recorta rellenos y corta líneas. Modos: Normal, Solo
 *    rellenos, Solo líneas (el grifo, que borra la figura entera, lo maneja la mesa).
 * Los rellenos se calculan en una imagen (trazo → máscara) y vuelven a vector con los contornos de Fill.
 */
final class Brush {
    private Brush() { }

    static final int NORMAL = 0, FILLS = 1, BEHIND = 2, INSIDE = 3;          // modos del pincel
    static final String[] BRUSH_MODES = {"Normal", "Pintar rellenos", "Pintar detrás", "Pintar dentro"};
    static final int E_NORMAL = 0, E_FILLS = 1, E_LINES = 2, E_FAUCET = 3;    // modos del borrador
    static final String[] ERASE_MODES = {"Normal", "Solo rellenos", "Solo líneas", "Grifo (figura entera)"};

    private static final int MAX = 1600;

    /** Imagen de trabajo: zona (coordenadas de la capa) y escala. */
    private static final class Grid {
        final RectF area;
        final float sc;
        final int W, H;
        Grid(RectF area, float want) {
            this.area = area;
            float s = Math.min(want, MAX / Math.max(1, Math.max(area.width(), area.height())));
            sc = Math.max(0.05f, s);
            W = Math.max(4, (int) Math.ceil(area.width() * sc));
            H = Math.max(4, (int) Math.ceil(area.height() * sc));
        }
        Canvas canvas(Bitmap bm) {
            Canvas c = new Canvas(bm);
            c.scale(sc, sc);
            c.translate(-area.left, -area.top);
            return c;
        }
        boolean[] read(Bitmap bm) {
            byte[] a = new byte[W * H];
            bm.copyPixelsToBuffer(java.nio.ByteBuffer.wrap(a));
            bm.recycle();
            boolean[] m = new boolean[W * H];
            for (int i = 0; i < a.length; i++) m[i] = (a[i] & 0xFF) > 127;
            return m;
        }
    }

    /** Camino suave por los puntos del dedo. */
    static Path strokePath(ArrayList<float[]> pts) {
        MDoc.Shape s = new MDoc.Shape();
        s.n = Render.smooth(pts, 0.6f);
        if (pts.size() == 1) { float[] p = pts.get(0); s.n = new float[]{p[0], p[1], p[0], p[1], p[0], p[1]}; }
        return Render.path(s);
    }

    // ---------------------------------------------------------------- presión del lápiz
    /** ¿Los puntos traen presión de un lápiz? (tercer valor ≥ 0; con el dedo o el mouse viene -1) */
    static boolean hasPressure(ArrayList<float[]> pts) {
        for (float[] p : pts) if (p.length > 2 && p[2] >= 0) return true;
        return false;
    }

    /** Presión de cada punto, suavizada con los vecinos (el lápiz tiembla un poco). */
    static float[] pressures(ArrayList<float[]> pts) {
        int n = pts.size();
        float[] raw = new float[n], o = new float[n];
        for (int i = 0; i < n; i++) { float[] p = pts.get(i); raw[i] = p.length > 2 && p[2] >= 0 ? p[2] : 1; }
        for (int i = 0; i < n; i++) {
            float s = 0, w = 0;
            for (int j = Math.max(0, i - 2); j <= Math.min(n - 1, i + 2); j++) { float k = j == i ? 2 : 1; s += raw[j] * k; w += k; }
            o[i] = s / w;
        }
        return o;
    }

    /** Ancho del pincel con esa presión: apenas apoyado es fino (15 %), apretado es el ancho elegido. */
    static float widthAt(float width, float pressure) { return Math.max(1, width * (0.15f + 0.85f * pressure)); }

    /** La máscara de un trazo con presión: cada tramo con su ancho. */
    private static boolean[] pressureMask(Grid g, ArrayList<float[]> pts, float width) {
        Bitmap bm = Bitmap.createBitmap(g.W, g.H, Bitmap.Config.ALPHA_8);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0xFF000000);
        android.graphics.Canvas c = g.canvas(bm);
        float[] pr = pressures(pts);
        if (pts.size() == 1) {
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(pts.get(0)[0], pts.get(0)[1], widthAt(width, pr[0]) / 2, p);
        }
        for (int i = 1; i < pts.size(); i++) {
            float[] a = pts.get(i - 1), b = pts.get(i);
            p.setStrokeWidth(widthAt(width, (pr[i - 1] + pr[i]) / 2));
            c.drawLine(a[0], a[1], b[0], b[1], p);
        }
        return g.read(bm);
    }

    private static boolean[] strokeMask(Grid g, Path path, ArrayList<float[]> pts, float width) {
        return hasPressure(pts) ? pressureMask(g, pts, width) : strokeMask(g, path, width);
    }

    private static boolean[] strokeMask(Grid g, Path path, float width) {
        Bitmap bm = Bitmap.createBitmap(g.W, g.H, Bitmap.Config.ALPHA_8);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(width);
        p.setColor(0xFF000000);
        g.canvas(bm).drawPath(path, p);
        return g.read(bm);
    }

    private static boolean[] fillMask(Grid g, MDoc.Shape s) {
        Bitmap bm = Bitmap.createBitmap(g.W, g.H, Bitmap.Config.ALPHA_8);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF000000);
        g.canvas(bm).drawPath(Render.path(s), p);
        return g.read(bm);
    }

    /** Máscara → forma de relleno vectorial (null si quedó vacía). */
    static MDoc.Shape vectorize(boolean[] m, Grid g, int color) {
        int[] px = new int[m.length];
        int n = 0;
        for (int i = 0; i < m.length; i++) if (m[i]) { px[i] = 2; n++; }
        if (n == 0) return null;
        ArrayList<float[]> loops = Fill.trace(px, g.W, g.H);
        ArrayList<Float> nodes = new ArrayList<>();
        ArrayList<Integer> starts = new ArrayList<>();
        for (float[] loop : loops) {
            // el borde de los píxeles es una escalera: se suaviza y se simplifica, y cada punto pasa a ser una
            // curva (manillas tipo Catmull-Rom). Así el trazo es una forma vectorial lisa, sin dientes de sierra.
            float[] simp = Fill.simplify(smoothLoop(loop), 0.6f);
            int c = simp.length / 2;
            if (c < 3) continue;
            if (!nodes.isEmpty()) starts.add(nodes.size() / 6);
            for (int i = 0; i < c; i++) {
                int a = (i + c - 1) % c, b = (i + 1) % c;
                float x = simp[i * 2], y = simp[i * 2 + 1];
                float tx = (simp[b * 2] - simp[a * 2]) / 6f, ty = (simp[b * 2 + 1] - simp[a * 2 + 1]) / 6f;
                // en una punta (giro brusco) la manilla se acorta para que no se pase de largo
                float la = (float) Math.hypot(x - simp[a * 2], y - simp[a * 2 + 1]);
                float lb = (float) Math.hypot(simp[b * 2] - x, simp[b * 2 + 1] - y);
                float tl = (float) Math.hypot(tx, ty), lim = Math.min(la, lb) / 2f;
                if (tl > lim && tl > 0) { tx *= lim / tl; ty *= lim / tl; }
                nodes.add(g.area.left + x / g.sc); nodes.add(g.area.top + y / g.sc);
                nodes.add(g.area.left + (x - tx) / g.sc); nodes.add(g.area.top + (y - ty) / g.sc);
                nodes.add(g.area.left + (x + tx) / g.sc); nodes.add(g.area.top + (y + ty) / g.sc);
            }
        }
        if (nodes.size() < 18) return null;
        MDoc.Shape sh = new MDoc.Shape();
        sh.n = new float[nodes.size()];
        for (int i = 0; i < sh.n.length; i++) sh.n[i] = nodes.get(i);
        if (!starts.isEmpty()) { sh.sub = new int[starts.size()]; for (int i = 0; i < sh.sub.length; i++) sh.sub[i] = starts.get(i); }
        sh.closed = true;
        sh.fill = color;
        sh.stroke = 0;
        sh.width = 0;
        return sh;
    }

    /**
     * Contorno cerrado de esquinas de píxeles → contorno liso: el punto medio de cada tramo (la escalera queda en
     * diagonal) y luego dos pasadas de promedio con los vecinos (1-2-1). Se mueve menos de medio píxel.
     */
    static float[] smoothLoop(float[] p) {
        int n = p.length / 2;
        if (n < 4) return p;
        float[] a = new float[n * 2];
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            a[i * 2] = (p[i * 2] + p[j * 2]) / 2f;
            a[i * 2 + 1] = (p[i * 2 + 1] + p[j * 2 + 1]) / 2f;
        }
        float[] b = new float[n * 2];
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < n; i++) {
                int u = (i + n - 1) % n, v = (i + 1) % n;
                b[i * 2] = (a[u * 2] + 2 * a[i * 2] + a[v * 2]) / 4f;
                b[i * 2 + 1] = (a[u * 2 + 1] + 2 * a[i * 2 + 1] + a[v * 2 + 1]) / 4f;
            }
            float[] t = a; a = b; b = t;
        }
        return a;
    }

    // ---------------------------------------------------------------- pincel
    static final class Paint1 {
        MDoc.Shape shape;
        int at;
        /** Rellenos del mismo color que el trazo tocó: se quitan porque quedan unidos en la forma nueva. */
        final ArrayList<Integer> rm = new ArrayList<>();
        String error;
    }

    /**
     * Pinta con el pincel: el trazo (puntos del dedo, ancho) pasa a ser una forma de RELLENO de color "color".
     * pxPerUnit = píxeles de pantalla por unidad del documento (para la resolución).
     */
    static Paint1 paint(MDoc.Key k, ArrayList<float[]> pts, float width, int color, int mode, float pxPerUnit) {
        Paint1 r = new Paint1();
        Path path = strokePath(pts);
        RectF area = new RectF();
        path.computeBounds(area, true);
        area.inset(-width / 2 - 3, -width / 2 - 3);
        Grid g = new Grid(area, Math.max(2, pxPerUnit * 2f));
        boolean[] m = strokeMask(g, path, pts, width);
        int inside = -1;
        if (mode == INSIDE) { // solo dentro del relleno donde empezó el trazo
            float[] p0 = pts.get(0);
            for (int i = k.shapes.size() - 1; i >= 0; i--) {
                MDoc.Shape s = k.shapes.get(i);
                if (!s.isObj() && s.closed && s.fill != 0 && Render.hit(s, p0[0], p0[1], 0, Render.HIT_INSIDE)) { inside = i; break; }
            }
            if (inside < 0) { r.error = "Pintar dentro: empieza el trazo dentro de un relleno"; return r; }
            boolean[] f = fillMask(g, k.shapes.get(inside));
            for (int i = 0; i < m.length; i++) m[i] = m[i] && f[i];
        }
        // dibujo combinado (como en Flash): los rellenos del mismo color que el trazo toca quedan como UNA forma
        if (mode != INSIDE) {
            ArrayList<Integer> cand = new ArrayList<>();
            RectF reach = new RectF(area);
            reach.inset(-2, -2);
            for (int i = 0; i < k.shapes.size(); i++) if (mergeable(k.shapes.get(i), color) && RectF.intersects(Render.bounds(k.shapes.get(i)), reach)) cand.add(i);
            if (!cand.isEmpty()) {
                RectF all = new RectF(area);
                for (int i : cand) all.union(Render.bounds(k.shapes.get(i)));
                all.inset(-3, -3);
                Grid g2 = new Grid(all, Math.max(2, pxPerUnit * 2f));
                boolean[] m2 = strokeMask(g2, path, pts, width);
                boolean[] near = grow(m2, g2.W, g2.H); // "tocarse" = encimarse o quedar pegados
                for (int i : cand) {
                    boolean[] f = fillMask(g2, k.shapes.get(i));
                    boolean touch = false;
                    for (int j = 0; j < f.length && !touch; j++) if (f[j] && near[j]) touch = true;
                    if (!touch) continue;
                    for (int j = 0; j < f.length; j++) if (f[j]) m2[j] = true;
                    r.rm.add(i);
                }
                if (!r.rm.isEmpty()) { m = m2; g = g2; }
            }
        }
        r.shape = vectorize(m, g, color);
        if (r.shape == null) { r.rm.clear(); r.error = mode == INSIDE ? "El trazo quedó fuera del relleno" : null; return r; }
        int gone = r.rm.size();
        switch (mode) {
            case BEHIND: r.at = 0; break;
            case INSIDE: r.at = inside + 1; break;
            case FILLS: { // bajo las líneas que toca: va justo antes de la primera figura con línea que se cruza
                r.at = k.shapes.size();
                for (int i = 0; i < k.shapes.size(); i++) {
                    MDoc.Shape s = k.shapes.get(i);
                    if (!s.isObj() && s.stroke != 0 && s.width > 0 && RectF.intersects(Render.bounds(s), area)) { r.at = i; break; }
                }
                int below = 0;
                for (int i : r.rm) if (i < r.at) below++;
                r.at -= below; // los índices ya sin las formas que se unieron
                break;
            }
            default: r.at = k.shapes.size() - gone;
        }
        return r;
    }

    /** Un relleno simple (sin línea, sin efectos, no objeto) del color dado: se puede unir con el trazo. */
    private static boolean mergeable(MDoc.Shape s, int color) {
        return !s.isObj() && s.closed && s.fill == color && (s.stroke == 0 || s.width <= 0) && !s.hasFx() && s.count() > 2;
    }

    /** La máscara agrandada un píxel (para saber si algo queda pegado al trazo). */
    private static boolean[] grow(boolean[] m, int W, int H) {
        boolean[] o = new boolean[m.length];
        for (int y = 0; y < H; y++)
            for (int x = 0; x < W; x++) {
                if (!m[y * W + x]) continue;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int X = x + dx, Y = y + dy;
                        if (X >= 0 && Y >= 0 && X < W && Y < H) o[Y * W + X] = true;
                    }
            }
        return o;
    }

    // ---------------------------------------------------------------- borrador
    /** Qué queda de cada figura tocada: índice → formas que la reemplazan (vacío = se borra entera). */
    static final class Cut {
        final ArrayList<Integer> index = new ArrayList<>();
        final ArrayList<ArrayList<MDoc.Shape>> parts = new ArrayList<>();
    }

    static Cut erase(MDoc.Key k, ArrayList<float[]> pts, float width, int mode, float pxPerUnit) {
        Cut cut = new Cut();
        Path path = strokePath(pts);
        RectF eb = new RectF();
        path.computeBounds(eb, true);
        float rad = width / 2;
        eb.inset(-rad - 1, -rad - 1);
        for (int i = 0; i < k.shapes.size(); i++) {
            MDoc.Shape s = k.shapes.get(i);
            if (s.isObj() || s.count() == 0) continue;
            RectF sb = Render.bounds(s);
            if (!RectF.intersects(sb, eb)) continue;
            ArrayList<MDoc.Shape> out = new ArrayList<>();
            boolean changed = false;
            boolean hasFill = s.closed && s.fill != 0;
            boolean hasLine = s.stroke != 0 && s.width > 0;
            // relleno: se le resta el trazo del borrador
            if (hasFill) {
                if (mode == E_LINES) out.add(fillOnly(s));
                else {
                    RectF area = new RectF(sb);
                    area.inset(-2, -2);
                    Grid g = new Grid(area, Math.max(1, pxPerUnit * 1.5f));
                    boolean[] f = fillMask(g, s), e = strokeMask(g, path, width);
                    boolean hit = false;
                    for (int j = 0; j < f.length; j++) if (f[j] && e[j]) { hit = true; f[j] = false; }
                    if (hit) {
                        changed = true;
                        MDoc.Shape rest = vectorize(f, g, s.fill);
                        if (rest != null) out.add(rest);
                    } else out.add(fillOnly(s));
                }
            }
            // línea: se corta donde pasa el borrador
            if (hasLine) {
                if (mode == E_FILLS) out.add(lineOnly(s));
                else {
                    ArrayList<ArrayList<float[]>> runs = new ArrayList<>();
                    boolean hit = cutLine(s, pts, rad + s.width / 2, runs);
                    if (hit) {
                        changed = true;
                        for (ArrayList<float[]> run : runs) {
                            if (run.size() < 2) continue;
                            MDoc.Shape piece = lineOnly(s);
                            piece.n = Render.smooth(run, 0.3f);
                            piece.closed = false;
                            piece.sub = null;
                            piece.dirty();
                            out.add(piece);
                        }
                    } else out.add(lineOnly(s));
                }
            }
            if (changed) { cut.index.add(i); cut.parts.add(out); }
        }
        return cut;
    }

    private static MDoc.Shape fillOnly(MDoc.Shape s) {
        MDoc.Shape f = s.copy();
        f.stroke = 0;
        f.width = 0;
        f.brush = false;
        f.dirty();
        return f;
    }

    private static MDoc.Shape lineOnly(MDoc.Shape s) {
        MDoc.Shape l = s.copy();
        l.fill = 0;
        l.dirty();
        return l;
    }

    /**
     * Recorre la línea de la figura (cada contorno) en pasos cortos y la corta donde queda a menos de "reach" del
     * camino del borrador. Devuelve si cortó algo; los trozos que quedan van en runs.
     */
    private static boolean cutLine(MDoc.Shape s, ArrayList<float[]> eraser, float reach, ArrayList<ArrayList<float[]>> runs) {
        PathMeasure pm = new PathMeasure(Render.path(s), false);
        boolean hit = false;
        float[] pos = new float[2];
        float step = Math.max(0.5f, reach / 4);
        do {
            float len = pm.getLength();
            if (len <= 0) continue;
            ArrayList<float[]> run = new ArrayList<>();
            ArrayList<float[]> first = null;
            boolean closed = pm.isClosed();
            boolean cutHere = false;
            int steps = Math.max(1, (int) Math.ceil(len / step));
            for (int k = 0; k <= steps; k++) {   // incluye justo el final de la línea
                pm.getPosTan(len * k / steps, pos, null);
                boolean gone = near(eraser, pos[0], pos[1], reach);
                if (gone) {
                    hit = true;
                    cutHere = true;
                    if (run.size() >= 2) { if (first == null && closed) first = run; else runs.add(run); }
                    else if (first == null && closed) first = new ArrayList<>();
                    run = new ArrayList<>();
                } else run.add(new float[]{pos[0], pos[1]});
            }
            if (closed && cutHere && first != null) { run.addAll(first); first = null; } // el contorno cerrado se une por la costura
            if (first != null && first.size() >= 2) runs.add(first);
            if (run.size() >= 2) runs.add(run);
            if (!cutHere && run.size() >= 2) { /* contorno sin tocar: queda entero */ }
        } while (pm.nextContour());
        return hit;
    }

    private static boolean near(ArrayList<float[]> poly, float x, float y, float r) {
        float r2 = r * r;
        if (poly.size() == 1) { float[] a = poly.get(0); return (a[0] - x) * (a[0] - x) + (a[1] - y) * (a[1] - y) <= r2; }
        for (int i = 1; i < poly.size(); i++) {
            float[] a = poly.get(i - 1), b = poly.get(i);
            float dx = b[0] - a[0], dy = b[1] - a[1], l2 = dx * dx + dy * dy;
            float t = l2 < 1e-6f ? 0 : Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / l2));
            float px = a[0] + t * dx - x, py = a[1] + t * dy - y;
            if (px * px + py * py <= r2) return true;
        }
        return false;
    }
}
