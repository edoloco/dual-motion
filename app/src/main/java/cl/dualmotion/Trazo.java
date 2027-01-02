package cl.dualmotion;

import java.util.ArrayList;

/**
 * Lo dibujado a mano alzada (lápiz y pincel), solo geometría, sin nada de Android:
 *  - prepare: quita el temblor de la mano, pero respeta las esquinas hechas a propósito;
 *  - close: une el comienzo con el final si quedaron cerca;
 *  - stylize: acerca el dibujo a la figura que se quiso hacer (círculo, óvalo, rectángulo, triángulo, recta) y le
 *    deja un poco de lo dibujado (KEEP);
 *  - fit: pasa los puntos a pocas curvas Bézier (método de Schneider), con el formato de nodos de MDoc.Shape.
 * Los puntos son {x, y} o {x, y, presión}.
 */
final class Trazo {
    private Trazo() { }

    /** Cuánto queda de lo dibujado al estilizar: 0 = figura perfecta, 1 = tal cual. */
    static final float KEEP = 0.15f;

    /** Una línea de puntos seguidos, a la misma distancia. Cerrada: el último se une con el primero, sin repetirlo. */
    static final class Line {
        ArrayList<float[]> p = new ArrayList<>();
        boolean closed;
        /** Índices de las esquinas, en orden (sin los extremos de una línea abierta). */
        int[] cut = {};
        /** La reconoció stylize como figura cerrada. */
        boolean figure;
    }

    // ---------------------------------------------------------------- quitar el temblor
    /** Puntos parejos y sin temblor. sigma = alcance del suavizado, en unidades del dibujo. */
    static ArrayList<float[]> steady(ArrayList<float[]> raw, float sigma) { return prepare(raw, sigma, 0).p; }

    /** Como steady; si reach > 0 y los extremos quedaron a esa distancia o menos, además cierra la línea. */
    static Line prepare(ArrayList<float[]> raw, float sigma, float reach) {
        Line l = new Line();
        float len = length(raw);
        if (raw.size() < 3 || len <= 0) { l.p = raw; return l; }
        sigma = Math.min(sigma, len / 12);
        float step = Math.max(sigma / 4, len / 4000);
        l.p = resample(spline(raw, step), step);
        if (reach > 0) close(l, reach);
        smooth(l, sigma, step);
        return l;
    }

    static float length(ArrayList<float[]> p) {
        float s = 0;
        for (int i = 1; i < p.size(); i++) s += dist(p.get(i - 1), p.get(i));
        return s;
    }

    private static float dist(float[] a, float[] b) { return (float) Math.hypot(a[0] - b[0], a[1] - b[1]); }

    private static float[] lerp(float[] a, float[] b, float t) {
        float[] o = new float[Math.min(a.length, b.length)];
        for (int i = 0; i < o.length; i++) o[i] = a[i] + (b[i] - a[i]) * t;
        return o;
    }

    /** Curva por todos los puntos (Catmull-Rom centrípeta): un trazo rápido trae pocos puntos y no debe verse quebrado. */
    private static ArrayList<float[]> spline(ArrayList<float[]> raw, float step) {
        int dims = 3; // todos con presión o todos sin ella: lo que sigue supone puntos iguales
        for (float[] p : raw) dims = Math.min(dims, p.length);
        ArrayList<float[]> even = new ArrayList<>(), q = new ArrayList<>();
        for (float[] p : raw) even.add(java.util.Arrays.copyOf(p, dims));
        for (float[] p : even) if (q.isEmpty() || dist(q.get(q.size() - 1), p) > 1e-4f) q.add(p);
        int n = q.size();
        ArrayList<float[]> o = new ArrayList<>();
        o.add(q.get(0));
        for (int i = 0; i + 1 < n; i++) {
            float[] b = q.get(i), c = q.get(i + 1);
            float[] a = i > 0 ? q.get(i - 1) : lerp(c, b, 2), d = i + 2 < n ? q.get(i + 2) : lerp(b, c, 2);
            double t1 = Math.sqrt(dist(a, b)), t2 = Math.sqrt(dist(b, c)), t3 = Math.sqrt(dist(c, d));
            int m = Math.max(1, (int) Math.ceil(dist(b, c) / step));
            for (int k = 1; k <= m; k++) {
                float u = k / (float) m, u2 = u * u, u3 = u2 * u;
                float[] r = lerp(b, c, u);
                for (int j = 0; j < 2; j++) {
                    double m1 = t2 * ((b[j] - a[j]) / t1 - (c[j] - a[j]) / (t1 + t2)) + (c[j] - b[j]);
                    double m2 = t2 * ((d[j] - c[j]) / t3 - (d[j] - b[j]) / (t2 + t3)) + (c[j] - b[j]);
                    r[j] = (float) ((2 * u3 - 3 * u2 + 1) * b[j] + (u3 - 2 * u2 + u) * m1 + (3 * u2 - 2 * u3) * c[j] + (u3 - u2) * m2);
                }
                o.add(r);
            }
        }
        return o;
    }

    private static ArrayList<float[]> resample(ArrayList<float[]> p, float step) {
        float len = length(p);
        int n = Math.max(2, Math.round(len / step));
        ArrayList<float[]> o = new ArrayList<>();
        o.add(p.get(0));
        float at = 0;
        int i = 1;
        for (int k = 1; k < n; k++) {
            float want = len * k / n;
            while (i < p.size() - 1 && at + dist(p.get(i - 1), p.get(i)) < want) { at += dist(p.get(i - 1), p.get(i)); i++; }
            float d = dist(p.get(i - 1), p.get(i));
            o.add(lerp(p.get(i - 1), p.get(i), d <= 0 ? 0 : Math.min(1, (want - at) / d)));
        }
        o.add(p.get(p.size() - 1));
        return o;
    }

    /**
     * Cierra la línea si el comienzo y el final quedaron a "reach" o menos. Si los extremos se cruzaron o se pasaron
     * un poco, se recorta lo que sobra; lo que falta se reparte por toda la línea, para que no se note un quiebre.
     */
    static boolean close(Line l, float reach) {
        ArrayList<float[]> p = l.p;
        int n = p.size();
        float len = length(p), step = len / Math.max(1, n - 1);
        if (l.closed || n < 12 || len < 4 * reach) return false;
        float far = 0;
        for (float[] q : p) far = Math.max(far, dist(q, p.get(0)));
        if (far < 1.5f * reach) return false;
        int tail = Math.min(n / 5, (int) (1.5f * reach / step));
        int bi = 0, bj = n - 1;
        float best = Float.MAX_VALUE;
        for (int i = 0; i <= tail; i++)
            for (int j = n - 1; j >= n - 1 - tail; j--) {
                float d = dist(p.get(i), p.get(j)), cost = d + 0.3f * step * (i + n - 1 - j);
                if (d <= reach && cost < best) { best = cost; bi = i; bj = j; }
            }
        if (best == Float.MAX_VALUE) return false;
        ArrayList<float[]> o = new ArrayList<>(p.subList(bi, bj + 1));
        float[] a = o.get(0), b = o.get(o.size() - 1), mid = lerp(a, b, 0.5f);
        stretch(o, mid, mid);
        o.remove(o.size() - 1);
        l.p = o;
        l.closed = true;
        l.cut = new int[0];
        return true;
    }

    /** Lleva los extremos a "a" y "b" (null = donde están); el cambio se reparte a lo largo. */
    static void stretch(ArrayList<float[]> p, float[] a, float[] b) {
        int n = p.size();
        float[] p0 = p.get(0), p1 = p.get(n - 1);
        float ax = a == null ? 0 : a[0] - p0[0], ay = a == null ? 0 : a[1] - p0[1];
        float bx = b == null ? 0 : b[0] - p1[0], by = b == null ? 0 : b[1] - p1[1];
        for (int i = 0; i < n; i++) {
            float t = n < 2 ? 0 : i / (float) (n - 1);
            float[] q = p.get(i).clone();
            q[0] += ax * (1 - t) + bx * t;
            q[1] += ay * (1 - t) + by * t;
            p.set(i, q);
        }
    }

    private static void smooth(Line l, float sigma, float step) {
        l.cut = new int[0];
        ArrayList<float[]> soft = blur(l, sigma / 3 / step);
        l.cut = corners(soft, l.closed, Math.max(2, Math.round(1.4f * sigma / step)), 60);
        for (int i : l.cut) l.p.set(i, soft.get(i));
        l.p = blur(l, sigma / step);
    }

    /**
     * Esquinas: donde la dirección gira más de "deg" grados y el giro está en un punto. En una curva, el giro medido a
     * la mitad de la distancia es la mitad; en una esquina es casi el mismo.
     */
    static int[] corners(ArrayList<float[]> p, boolean closed, int w, float deg) {
        int n = p.size(), h = Math.max(1, w / 2);
        ArrayList<Integer> out = new ArrayList<>();
        if (n < 2 * w + 2) return new int[0];
        float[] turn = new float[n];
        for (int i = 0; i < n; i++) {
            if (!closed && (i < w || i >= n - w)) continue;
            float t = turn(p, i, w);
            if (t > deg && turn(p, i, h) > 0.7f * t) turn[i] = t;
        }
        for (int i = 0; i < n; i++) {
            if (turn[i] <= 0) continue;
            boolean top = true;
            for (int d = -w; d <= w && top; d++) {
                int j = closed ? Math.floorMod(i + d, n) : i + d;
                if (j < 0 || j >= n || j == i) continue;
                if (turn[j] > turn[i] || turn[j] == turn[i] && j < i) top = false;
            }
            if (top) out.add(i);
        }
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    private static float turn(ArrayList<float[]> p, int i, int w) {
        int n = p.size();
        float[] a = p.get(Math.floorMod(i - w, n)), b = p.get(i), c = p.get(Math.floorMod(i + w, n));
        double x1 = b[0] - a[0], y1 = b[1] - a[1], x2 = c[0] - b[0], y2 = c[1] - b[1];
        return (float) Math.toDegrees(Math.abs(Math.atan2(x1 * y2 - y1 * x2, x1 * x2 + y1 * y2)));
    }

    /** Promedio gaussiano (s en puntos) entre esquina y esquina; los extremos y las esquinas no se mueven. */
    private static ArrayList<float[]> blur(Line l, float s) {
        ArrayList<float[]> out = new ArrayList<>(l.p);
        int n = l.p.size();
        if (l.closed && l.cut.length == 0) {
            float[][] r = new float[n][];
            for (int i = 0; i < n; i++) r[i] = l.p.get(i);
            r = gauss(r, Math.min(s, n / 6f), true);
            for (int i = 0; i < n; i++) out.set(i, r[i]);
            return out;
        }
        for (int[] pc : pieces(l)) {
            int m = pc[1] - pc[0] + 1;
            float[][] r = new float[m][];
            for (int i = 0; i < m; i++) r[i] = l.p.get((pc[0] + i) % n);
            r = gauss(r, Math.min(s, m / 6f), false);
            for (int i = 1; i < m - 1; i++) out.set((pc[0] + i) % n, r[i]);
        }
        return out;
    }

    /** Tramos entre esquinas {desde, hasta}; en una línea cerrada "hasta" puede pasar de la cantidad de puntos. */
    private static ArrayList<int[]> pieces(Line l) {
        ArrayList<int[]> o = new ArrayList<>();
        int n = l.p.size(), c = l.cut.length;
        if (l.closed) {
            for (int i = 0; i < c; i++) o.add(new int[]{l.cut[i], i + 1 < c ? l.cut[i + 1] : l.cut[0] + n});
        } else {
            int a = 0;
            for (int i = 0; i <= c; i++) { int b = i < c ? l.cut[i] : n - 1; if (b > a) o.add(new int[]{a, b}); a = b; }
        }
        return o;
    }

    /** Dos pasadas, la segunda devuelve lo que la primera achicó (2G - G²): un círculo chico no se encoge. */
    private static float[][] gauss(float[][] p, float s, boolean loop) {
        if (s < 0.3f || p.length < 3) return p;
        float[][] a = pass(p, s, loop), b = pass(a, s, loop), o = new float[p.length][];
        for (int i = 0; i < p.length; i++) {
            o[i] = a[i].clone();
            for (int j = 0; j < 2; j++) o[i][j] = 2 * a[i][j] - b[i][j];
        }
        return o;
    }

    private static float[][] pass(float[][] p, float s, boolean loop) {
        int n = p.length, r = Math.min(n - 1, (int) Math.ceil(3 * s));
        float[] w = new float[r + 1];
        for (int i = 0; i <= r; i++) w[i] = (float) Math.exp(-i * i / (2 * s * s));
        float[][] o = new float[n][];
        int dims = p[0].length;
        for (int i = 0; i < n; i++) {
            o[i] = new float[dims];
            for (int j = 0; j < dims; j++) {
                float sum = 0, ws = 0;
                for (int d = -r; d <= r; d++) {
                    int k = i + d;
                    float v;
                    if (loop) v = p[Math.floorMod(k, n)][j];
                    else if (k < 0) v = 2 * p[0][j] - p[-k][j];                  // reflejo: el extremo queda fijo
                    else if (k >= n) v = 2 * p[n - 1][j] - p[2 * n - 2 - k][j];
                    else v = p[k][j];
                    sum += w[Math.abs(d)] * v;
                    ws += w[Math.abs(d)];
                }
                o[i][j] = sum / ws;
            }
            if (dims > 2 && p[i][2] >= 0) o[i][2] = Math.max(0, Math.min(1, o[i][2])); // presión
        }
        return o;
    }

    // ---------------------------------------------------------------- estilizar
    /**
     * Acerca la línea a la figura que parece. min = tamaño desde el que vale la pena. Si es abierta pero casi cerrada
     * y parece una figura, la cierra.
     */
    static Line stylize(Line l, float min) {
        if (l.p.size() < 12 || size(l.p) < min) return l;
        if (l.closed) { Line f = figure(l); return f != null ? f : straighten(l); }
        Line t = new Line();
        t.p = l.p;
        if (close(t, 0.12f * length(l.p))) { Line f = figure(t); if (f != null) return f; }
        return straighten(l);
    }

    private static float size(ArrayList<float[]> p) {
        float x0 = Float.MAX_VALUE, y0 = x0, x1 = -x0, y1 = -x0;
        for (float[] q : p) { x0 = Math.min(x0, q[0]); x1 = Math.max(x1, q[0]); y0 = Math.min(y0, q[1]); y1 = Math.max(y1, q[1]); }
        return Math.max(x1 - x0, y1 - y0);
    }

    private static Line figure(Line l) {
        ArrayList<float[]> p = l.p;
        int n = p.size();
        // área, centro y momentos del contorno
        double A = 0, mx = 0, my = 0, xx = 0, yy = 0, xy = 0, len = 0;
        double ox = p.get(0)[0], oy = p.get(0)[1];
        for (int i = 0; i < n; i++) {
            float[] a = p.get(i), b = p.get((i + 1) % n);
            double ax = a[0] - ox, ay = a[1] - oy, bx = b[0] - ox, by = b[1] - oy, c = ax * by - bx * ay;
            A += c / 2; mx += (ax + bx) * c / 6; my += (ay + by) * c / 6;
            xx += (ax * ax + ax * bx + bx * bx) * c / 12; yy += (ay * ay + ay * by + by * by) * c / 12;
            xy += (ax * by + 2 * ax * ay + 2 * bx * by + bx * ay) * c / 24;
            len += dist(a, b);
        }
        // garabatos, ochos y vueltas repetidas encierran poca área para su largo: no son figuras
        if (Math.abs(A) < 1e-6 || 4 * Math.PI * Math.abs(A) / (len * len) < 0.3) return null;
        mx /= A; my /= A;
        xx = xx / A - mx * mx; yy = yy / A - my * my; xy = xy / A - mx * my;
        double ang = 0.5 * Math.atan2(2 * xy, xx - yy), h = Math.hypot((xx - yy) / 2, xy);
        double ra = 2 * Math.sqrt(Math.max(0, (xx + yy) / 2 + h)), rb = 2 * Math.sqrt(Math.max(0, (xx + yy) / 2 - h));
        if (!(rb > 0)) return null;
        mx += ox; my += oy;
        double R = Math.sqrt(Math.abs(A) / Math.PI);

        double cs = Math.cos(ang), sn = Math.sin(ang), e = 0;
        for (float[] q : p) {
            double u = (q[0] - mx) * cs + (q[1] - my) * sn, v = -(q[0] - mx) * sn + (q[1] - my) * cs;
            double d = Math.hypot(u / ra, v / rb) - 1;
            e += d * d;
        }
        e = Math.sqrt(e / n);
        Line poly = null;
        double best = Math.min(0.07, e);
        for (int k = 3; k <= 4; k++) {
            double[] err = new double[1];
            Line t = polygon(l, k, R, err);
            if (t != null && err[0] < best) { best = err[0]; poly = t; }
        }
        if (poly != null) return poly;
        if (e > 0.1) return null;
        double ia = ra, ib = rb, ga = ang;
        if (rb / ra > 0.82) ia = ib = Math.sqrt(ra * rb); // casi redondo: círculo
        else { // óvalo casi derecho: derecho
            double q = Math.round(ang / (Math.PI / 2)) * (Math.PI / 2);
            if (Math.abs(ang - q) < Math.toRadians(10)) ga = q;
        }
        Line o = new Line();
        o.closed = o.figure = true;
        double gc = Math.cos(ga), gs = Math.sin(ga);
        for (float[] q : p) {
            double u = ((q[0] - mx) * cs + (q[1] - my) * sn) / ra, v = (-(q[0] - mx) * sn + (q[1] - my) * cs) / rb;
            double d = Math.max(1e-6, Math.hypot(u, v));
            u = u / d * ia; v = v / d * ib;
            o.p.add(mix((float) (mx + u * gc - v * gs), (float) (my + u * gs + v * gc), q));
        }
        return o;
    }

    private static float[] mix(float x, float y, float[] drawn) {
        float[] o = drawn.clone();
        o[0] = x + (drawn[0] - x) * KEEP;
        o[1] = y + (drawn[1] - y) * KEEP;
        return o;
    }

    /** Prueba con un polígono de k lados (3 o 4). err = qué tan lejos quedó el dibujo, en proporción a su tamaño. */
    private static Line polygon(Line l, int k, double R, double[] err) {
        ArrayList<float[]> p = l.p;
        int n = p.size();
        float cx = 0, cy = 0;
        for (float[] q : p) { cx += q[0] / n; cy += q[1] / n; }
        float[] c = {cx, cy};
        int a = 0, b = 0;
        for (int i = 0; i < n; i++) if (dist(p.get(i), c) > dist(p.get(a), c)) a = i;
        for (int i = 0; i < n; i++) if (dist(p.get(i), p.get(a)) > dist(p.get(b), p.get(a))) b = i;
        java.util.TreeSet<Integer> set = new java.util.TreeSet<>();
        set.add(a); set.add(b);
        while (set.size() < k) { // se agrega la punta que más se sale de los lados que ya hay
            Integer[] v = set.toArray(new Integer[0]);
            float best = 0; int bi = -1;
            for (int i = 0; i < v.length; i++) {
                int to = i + 1 < v.length ? v[i + 1] : v[0] + n;
                for (int j = v[i] + 1; j < to; j++) {
                    float d = Math.abs(side(p.get(v[i]), p.get(to % n), p.get(j % n)));
                    if (d > best) { best = d; bi = j % n; }
                }
            }
            if (bi < 0) return null;
            set.add(bi);
        }
        Integer[] v = set.toArray(new Integer[0]);
        // la recta de cada lado, medida en su parte del medio (las puntas dibujadas vienen redondeadas)
        double[][] ln = new double[k][];
        for (int i = 0; i < k; i++) {
            int from = v[i], m = (i + 1 < k ? v[i + 1] : v[0] + n) - from;
            if (m < 5) return null;
            double sx = 0, sy = 0, xx = 0, yy = 0, xy = 0; int w = 0;
            for (int j = from + m / 5; j <= from + m - m / 5; j++) { sx += p.get(j % n)[0]; sy += p.get(j % n)[1]; w++; }
            sx /= w; sy /= w;
            for (int j = from + m / 5; j <= from + m - m / 5; j++) {
                double dx = p.get(j % n)[0] - sx, dy = p.get(j % n)[1] - sy;
                xx += dx * dx; yy += dy * dy; xy += dx * dy;
            }
            double t = 0.5 * Math.atan2(2 * xy, xx - yy);
            ln[i] = new double[]{sx, sy, Math.cos(t), Math.sin(t)};
        }
        float[][] q = new float[k][];
        for (int i = 0; i < k; i++) {
            double[] f = ln[(i + k - 1) % k], g = ln[i];
            double det = f[2] * g[3] - f[3] * g[2];
            if (Math.abs(det) < Math.sin(Math.toRadians(25))) return null; // lados casi en línea: no es una punta
            double t = ((g[0] - f[0]) * g[3] - (g[1] - f[1]) * g[2]) / det;
            q[i] = new float[]{(float) (f[0] + t * f[2]), (float) (f[1] + t * f[3])};
            if (dist(q[i], p.get(v[i])) > 0.6 * R) return null;
        }
        double e = 0;
        for (int i = 0; i < k; i++) {
            int to = i + 1 < k ? v[i + 1] : v[0] + n;
            for (int j = v[i]; j < to; j++) { double d = side(q[i], q[(i + 1) % k], p.get(j % n)) / R; e += d * d; }
        }
        err[0] = Math.sqrt(e / n);
        if (k == 4) rectangle(q);
        Line o = new Line();
        o.closed = o.figure = true;
        o.cut = new int[k];
        float[][] r = new float[n][];
        for (int i = 0; i < k; i++) {
            o.cut[i] = v[i];
            line(p, v[i], i + 1 < k ? v[i + 1] : v[0] + n, q[i], q[(i + 1) % k], r);
        }
        for (float[] z : r) o.p.add(z);
        return o;
    }

    /** Pone los puntos [from, to] sobre la recta a-b, con un poco de lo que se apartaban de su propia cuerda. */
    private static void line(ArrayList<float[]> p, int from, int to, float[] a, float[] b, float[][] out) {
        int n = p.size();
        float[] pa = p.get(from % n), pb = p.get(to % n);
        for (int j = from; j <= to; j++) {
            float t = (j - from) / (float) (to - from);
            float[] z = p.get(j % n), d = lerp(pa, pb, t), i = lerp(a, b, t), o = z.clone();
            o[0] = i[0] + (z[0] - d[0]) * KEEP;
            o[1] = i[1] + (z[1] - d[1]) * KEEP;
            out[j % n] = o;
        }
    }

    /** Distancia (con signo) de q a la recta a-b. */
    private static float side(float[] a, float[] b, float[] q) {
        float dx = b[0] - a[0], dy = b[1] - a[1], l = (float) Math.hypot(dx, dy);
        return l < 1e-6f ? dist(a, q) : (dx * (q[1] - a[1]) - dy * (q[0] - a[0])) / l;
    }

    /** Cuatro puntas con ángulos casi rectos → rectángulo (o cuadrado); si no, quedan como están. */
    private static void rectangle(float[][] q) {
        double c4 = 0, s4 = 0;
        for (int i = 0; i < 4; i++) {
            float[] a = q[(i + 3) % 4], b = q[i], c = q[(i + 1) % 4];
            double x1 = a[0] - b[0], y1 = a[1] - b[1], x2 = c[0] - b[0], y2 = c[1] - b[1];
            double an = Math.toDegrees(Math.abs(Math.atan2(x1 * y2 - y1 * x2, x1 * x2 + y1 * y2)));
            if (Math.abs(an - 90) > 17) return;
            double t = Math.atan2(y2, x2), w = Math.hypot(x2, y2);
            c4 += w * Math.cos(4 * t); s4 += w * Math.sin(4 * t);
        }
        double t = Math.atan2(s4, c4) / 4; // inclinación, entre -45 y 45 grados
        if (Math.abs(t) < Math.toRadians(8)) t = 0;
        double cs = Math.cos(t), sn = Math.sin(t), cx = 0, cy = 0, hu = 0, hv = 0;
        for (float[] z : q) { cx += z[0] / 4; cy += z[1] / 4; }
        double[][] s = new double[4][];
        for (int i = 0; i < 4; i++) {
            double u = (q[i][0] - cx) * cs + (q[i][1] - cy) * sn, v = -(q[i][0] - cx) * sn + (q[i][1] - cy) * cs;
            hu += Math.abs(u) / 4; hv += Math.abs(v) / 4;
            s[i] = new double[]{Math.signum(u), Math.signum(v)};
        }
        if (Math.min(hu, hv) / Math.max(hu, hv) > 0.87) hu = hv = (hu + hv) / 2;
        for (int i = 0; i < 4; i++) {
            double u = s[i][0] * hu, v = s[i][1] * hv;
            q[i] = new float[]{(float) (cx + u * cs - v * sn), (float) (cy + u * sn + v * cs)};
        }
    }

    /** No es una figura conocida: los tramos casi rectos quedan rectos y lo demás, como está. */
    private static Line straighten(Line l) {
        int n = l.p.size();
        if (l.closed && l.cut.length == 0) return l;
        l = dropFalse(l);
        float[][] r = new float[n][];
        for (int i = 0; i < n; i++) r[i] = l.p.get(i);
        ArrayList<int[]> pcs = pieces(l);
        for (int[] pc : pcs) {
            float[] a = l.p.get(pc[0] % n), b = l.p.get(pc[1] % n);
            float chord = dist(a, b), off = 0;
            for (int j = pc[0]; j <= pc[1]; j++) off = Math.max(off, Math.abs(side(a, b, l.p.get(j % n))));
            if (pc[1] - pc[0] < 3 || off > 0.05f * chord) continue;
            if (pcs.size() == 1 && !l.closed) { // una sola recta: casi horizontal o vertical = derecha
                float dx = b[0] - a[0], dy = b[1] - a[1], tan = (float) Math.tan(Math.toRadians(4));
                float mx = (a[0] + b[0]) / 2, my = (a[1] + b[1]) / 2;
                if (Math.abs(dy) < tan * Math.abs(dx)) { a = new float[]{a[0], my}; b = new float[]{b[0], my}; }
                else if (Math.abs(dx) < tan * Math.abs(dy)) { a = new float[]{mx, a[1]}; b = new float[]{mx, b[1]}; }
            }
            line(l.p, pc[0], pc[1], a, b, r);
        }
        Line o = new Line();
        o.closed = l.closed;
        o.cut = l.cut;
        for (float[] z : r) o.p.add(z);
        return o;
    }

    /** En una línea abierta, quita las esquinas que no lo son: si sin ellas el tramo sigue casi recto, eran tirones. */
    private static Line dropFalse(Line l) {
        int c = l.cut.length;
        if (l.closed || c == 0) return l;
        int[] at = new int[c + 2];
        System.arraycopy(l.cut, 0, at, 1, c);
        at[c + 1] = l.p.size() - 1;
        int[] keep = new int[c];
        int m = 0;
        for (int a = 0; a < c + 1; ) { // de cada punta, la recta más larga que alcanza
            int b = c + 1;
            while (b > a + 1 && !straight(l, at[a], at[b])) b--;
            if (b <= c) keep[m++] = at[b];
            a = b;
        }
        Line o = new Line();
        o.p = l.p;
        o.cut = java.util.Arrays.copyOf(keep, m);
        return o;
    }

    private static boolean straight(Line l, int a, int b) {
        float[] p = l.p.get(a), q = l.p.get(b);
        float off = 0;
        for (int j = a; j <= b; j++) off = Math.max(off, Math.abs(side(p, q, l.p.get(j))));
        return off <= 0.05f * dist(p, q);
    }

    // ---------------------------------------------------------------- puntos → nodos
    /** Nodos rectos, punto por punto (para mostrar mientras se dibuja o para pintar la máscara del pincel). */
    static float[] nodes(ArrayList<float[]> p) {
        float[] o = new float[p.size() * 6];
        for (int i = 0; i < p.size(); i++)
            for (int j = 0; j < 6; j++) o[i * 6 + j] = p.get(i)[j % 2];
        return o;
    }

    /** Pocas curvas Bézier que pasan a "err" o menos de los puntos; las esquinas (cut) quedan como esquinas. */
    static float[] fit(Line l, float err) {
        int n = l.p.size();
        if (n < 3) return nodes(l.p);
        ArrayList<double[]> segs = new ArrayList<>();
        if (l.closed && l.cut.length == 0) {
            double[][] q = new double[n + 1][];
            for (int i = 0; i <= n; i++) q[i] = xy(l.p.get(i % n));
            double[] t = dir(q[n - 2], q[2]);
            cubic(q, 0, n, t, new double[]{-t[0], -t[1]}, err, segs, 0);
        } else for (int[] pc : pieces(l)) {
            int m = pc[1] - pc[0];
            double[][] q = new double[m + 1][];
            for (int i = 0; i <= m; i++) q[i] = xy(l.p.get((pc[0] + i) % n));
            cubic(q, 0, m, dir(q[0], q[Math.min(2, m)]), dir(q[m], q[Math.max(0, m - 2)]), err, segs, 0);
        }
        int c = segs.size(), m = l.closed ? c : c + 1;
        float[] o = new float[m * 6];
        for (int i = 0; i < m; i++) {
            double[] in = i > 0 ? segs.get(i - 1) : l.closed ? segs.get(c - 1) : null, out = i < c ? segs.get(i) : null;
            double x = out != null ? out[0] : in[6], y = out != null ? out[1] : in[7];
            o[i * 6] = (float) x; o[i * 6 + 1] = (float) y;
            o[i * 6 + 2] = (float) (in != null ? in[4] : x); o[i * 6 + 3] = (float) (in != null ? in[5] : y);
            o[i * 6 + 4] = (float) (out != null ? out[2] : x); o[i * 6 + 5] = (float) (out != null ? out[3] : y);
        }
        return l.closed ? three(o) : o;
    }

    /** Una línea cerrada de menos de tres nodos no se dibuja cerrada (Render.contour): se parten sus curvas, sin cambiarlas. */
    static float[] three(float[] n) {
        while (n.length >= 12 && n.length < 18) {
            int c = n.length / 6;
            float[] o = new float[c * 12];
            for (int i = 0; i < c; i++) {
                int a = i * 6, b = (i + 1) % c * 6, k = i * 12, z = (i + 1) % c * 12;
                for (int j = 0; j < 2; j++) {
                    float p0 = n[a + j], p1 = n[a + 4 + j], p2 = n[b + 2 + j], p3 = n[b + j];
                    float q0 = (p0 + p1) / 2, m = (p1 + p2) / 2, q2 = (p2 + p3) / 2, r0 = (q0 + m) / 2, r1 = (m + q2) / 2;
                    o[k + j] = p0; o[k + 4 + j] = q0;
                    o[k + 6 + j] = (r0 + r1) / 2; o[k + 8 + j] = r0; o[k + 10 + j] = r1;
                    o[z + 2 + j] = q2;
                }
            }
            n = o;
        }
        return n;
    }

    private static double[] xy(float[] p) { return new double[]{p[0], p[1]}; }

    private static double[] dir(double[] a, double[] b) {
        double x = b[0] - a[0], y = b[1] - a[1], l = Math.hypot(x, y);
        return l < 1e-9 ? new double[]{0, 0} : new double[]{x / l, y / l};
    }

    private static void cubic(double[][] p, int a, int b, double[] t1, double[] t2, double err, ArrayList<double[]> out, int depth) {
        double chord = Math.hypot(p[b][0] - p[a][0], p[b][1] - p[a][1]);
        if (b - a < 2 || depth > 40) { out.add(bez(p[a], p[b], t1, t2, chord / 3, chord / 3)); return; }
        double[] u = new double[b - a + 1];
        for (int i = a + 1; i <= b; i++) u[i - a] = u[i - a - 1] + Math.hypot(p[i][0] - p[i - 1][0], p[i][1] - p[i - 1][1]);
        double total = u[b - a];
        if (total < 1e-9) { out.add(bez(p[a], p[b], t1, t2, 0, 0)); return; }
        for (int i = 0; i < u.length; i++) u[i] /= total;
        int split = (a + b) / 2;
        for (int it = 0; it < 5; it++) {
            double[] z = solve(p, a, b, u, t1, t2, chord, total);
            double worst = 0;
            for (int i = a + 1; i < b; i++) {
                double[] q = at(z, u[i - a]);
                double d = Math.hypot(q[0] - p[i][0], q[1] - p[i][1]);
                if (d > worst) { worst = d; split = i; }
            }
            if (worst <= err) { out.add(z); return; }
            if (worst > err * 5) break;
            for (int i = 1; i < u.length - 1; i++) u[i] = newton(z, p[a + i], u[i]);
        }
        split = Math.max(a + 1, Math.min(b - 1, split));
        double[] t = dir(p[Math.min(b, split + 2)], p[Math.max(a, split - 2)]);
        cubic(p, a, split, t1, t, err, out, depth + 1);
        cubic(p, split, b, new double[]{-t[0], -t[1]}, t2, err, out, depth + 1);
    }

    private static double[] bez(double[] p0, double[] p3, double[] t1, double[] t2, double a, double b) {
        return new double[]{p0[0], p0[1], p0[0] + t1[0] * a, p0[1] + t1[1] * a, p3[0] + t2[0] * b, p3[1] + t2[1] * b, p3[0], p3[1]};
    }

    /** Mínimos cuadrados: el largo de las dos manillas. */
    private static double[] solve(double[][] p, int a, int b, double[] u, double[] t1, double[] t2, double chord, double total) {
        double c00 = 0, c01 = 0, c11 = 0, x0 = 0, x1 = 0;
        for (int i = 0; i < u.length; i++) {
            double t = u[i], s = 1 - t, b0 = s * s * s, b1 = 3 * t * s * s, b2 = 3 * t * t * s, b3 = t * t * t;
            double ax = t1[0] * b1, ay = t1[1] * b1, bx = t2[0] * b2, by = t2[1] * b2;
            double dx = p[a + i][0] - p[a][0] * (b0 + b1) - p[b][0] * (b2 + b3), dy = p[a + i][1] - p[a][1] * (b0 + b1) - p[b][1] * (b2 + b3);
            c00 += ax * ax + ay * ay; c01 += ax * bx + ay * by; c11 += bx * bx + by * by;
            x0 += ax * dx + ay * dy; x1 += bx * dx + by * dy;
        }
        double det = c00 * c11 - c01 * c01, l = 0, r = 0;
        if (Math.abs(det) > 1e-12) { l = (x0 * c11 - x1 * c01) / det; r = (c00 * x1 - c01 * x0) / det; }
        double lo = 1e-3 * chord;
        if (l <= lo || r <= lo || l > total || r > total) l = r = chord / 3;
        return bez(p[a], p[b], t1, t2, l, r);
    }

    private static double[] at(double[] z, double t) {
        double s = 1 - t, b0 = s * s * s, b1 = 3 * t * s * s, b2 = 3 * t * t * s, b3 = t * t * t;
        return new double[]{b0 * z[0] + b1 * z[2] + b2 * z[4] + b3 * z[6], b0 * z[1] + b1 * z[3] + b2 * z[5] + b3 * z[7]};
    }

    private static double newton(double[] z, double[] p, double t) {
        double s = 1 - t;
        double[] q = at(z, t);
        double num = 0, den = 0;
        for (int j = 0; j < 2; j++) {
            double d1 = 3 * (s * s * (z[2 + j] - z[j]) + 2 * s * t * (z[4 + j] - z[2 + j]) + t * t * (z[6 + j] - z[4 + j]));
            double d2 = 6 * (s * (z[4 + j] - 2 * z[2 + j] + z[j]) + t * (z[6 + j] - 2 * z[4 + j] + z[2 + j]));
            num += (q[j] - p[j]) * d1;
            den += d1 * d1 + (q[j] - p[j]) * d2;
        }
        return Math.abs(den) < 1e-12 ? t : Math.max(0, Math.min(1, t - num / den));
    }

    // ---------------------------------------------------------------- borde de píxeles → contorno liso
    /**
     * Contorno cerrado de una máscara (solo las esquinas de los píxeles, ver Fill.trace) → nodos Bézier, en píxeles.
     * De cada escalón vale el punto medio; donde se juntan dos lados largos hay una esquina de verdad, que se respeta.
     */
    static float[] outline(float[] loop) {
        int n = loop.length / 2;
        ArrayList<float[]> p = new ArrayList<>();
        float[] prev = {loop[n * 2 - 2], loop[n * 2 - 1]};
        for (int i = 0; i < n; i++) {
            float[] a = {loop[i * 2], loop[i * 2 + 1]}, b = {loop[(i + 1) % n * 2], loop[(i + 1) % n * 2 + 1]};
            if (dist(prev, a) >= 4 && dist(a, b) >= 4) p.add(a);
            p.add(lerp(a, b, 0.5f));
            prev = a;
        }
        if (p.size() < 3) return new float[0];
        p.add(p.get(0));
        float len = length(p);
        Line l = new Line();
        l.closed = true;
        l.p = resample(p, Math.min(1, len / 12));
        l.p.remove(l.p.size() - 1);
        ArrayList<float[]> soft = blur(l, 1);
        l.cut = corners(soft, true, 8, 50);
        for (int i : l.cut) l.p.set(i, soft.get(i));
        l.p = blur(l, 2.5f);
        return fit(l, 0.6f);
    }
}
