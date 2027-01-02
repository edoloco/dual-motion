package cl.dualmotion;

import android.graphics.Path;
import android.graphics.RectF;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Documento de animación: capas × fotogramas clave con formas vectoriales (nodos Bézier).
 * Todo cambio es una orden JSON {op:…}; los dos teléfonos aplican las mismas órdenes en el mismo orden,
 * así que también tienen la misma pila de deshacer.
 * Capa 0 = la de más arriba (como en la lista de capas).
 */
public final class MDoc {

    // ---------------------------------------------------------------- efectos
    /**
     * Efectos (como Resplandor exterior y Sombra paralela de Photoshop / filtros de Flash 8). Los tiene la capa (valen
     * para todo lo que hay en ella) y los puede tener un objeto: el suyo manda sobre el de la capa. Color 0 = sin
     * efecto (el alfa del color es la opacidad). Resplandor: tamaño (desenfoque) e intensidad (1 = normal,
     * hasta 3). Sombra: tamaño, distancia y ángulo de la luz (120° = luz de arriba a la izquierda).
     */
    public static class Fx {
        public int glowC, shadC;
        public float glowS = 10, glowI = 1, shadS = 6, shadD = 8, shadA = 120;
        public boolean hasFx() { return glowC != 0 || shadC != 0; }

        void copyGlow(Fx o) { glowC = o.glowC; glowS = o.glowS; glowI = o.glowI; }
        void copyShadow(Fx o) { shadC = o.shadC; shadS = o.shadS; shadD = o.shadD; shadA = o.shadA; }
        void copyFx(Fx o) { copyGlow(o); copyShadow(o); }

        /** Se ven iguales (las medidas de un efecto apagado no cuentan). */
        boolean looksLike(Fx o) {
            return glowC == o.glowC && shadC == o.shadC && (glowC == 0 || glowS == o.glowS && glowI == o.glowI)
                    && (shadC == 0 || shadS == o.shadS && shadD == o.shadD && shadA == o.shadA);
        }

        void putFx(JSONObject o) throws JSONException {
            if (glowC != 0) o.put("gl", new JSONArray().put(glowC).put(r2(glowS)).put(r2(glowI)));
            if (shadC != 0) o.put("sh", new JSONArray().put(shadC).put(r2(shadS)).put(r2(shadD)).put(r2(shadA)));
        }

        void readFx(JSONObject o) {
            JSONArray gl = o.optJSONArray("gl"), sh = o.optJSONArray("sh");
            if (gl != null && gl.length() >= 3) {
                glowC = gl.optInt(0); glowS = (float) gl.optDouble(1, 10); glowI = (float) gl.optDouble(2, 1);
            }
            if (sh != null && sh.length() >= 4) {
                shadC = sh.optInt(0); shadS = (float) sh.optDouble(1, 6);
                shadD = (float) sh.optDouble(2, 8); shadA = (float) sh.optDouble(3, 120);
            }
        }

        static double r2(float v) { return Math.round(v * 100) / 100.0; }

        boolean sameFx(Fx o) {
            return glowC == o.glowC && shadC == o.shadC && glowS == o.glowS && glowI == o.glowI
                    && shadS == o.shadS && shadD == o.shadD && shadA == o.shadA;
        }

        /** Los efectos para el panel: {glow:{c,s,i}, shadow:{c,s,d,a}} (c 0 = apagado). */
        public JSONObject fxJson() {
            JSONObject o = new JSONObject();
            try {
                JSONObject g = new JSONObject();
                g.put("c", glowC); g.put("s", (double) glowS); g.put("i", (double) glowI);
                JSONObject h = new JSONObject();
                h.put("c", shadC); h.put("s", (double) shadS); h.put("d", (double) shadD); h.put("a", (double) shadA);
                o.put("glow", g); o.put("shadow", h);
            } catch (JSONException ignored) { }
            return o;
        }

        public void setFx(JSONObject o) {
            JSONObject g = o.optJSONObject("glow"), h = o.optJSONObject("shadow");
            if (g != null) {
                glowC = g.optInt("c", glowC);
                glowS = (float) Math.max(1, Math.min(80, g.optDouble("s", glowS)));
                glowI = (float) Math.max(0.25, Math.min(3, g.optDouble("i", glowI)));
            }
            if (h != null) {
                shadC = h.optInt("c", shadC);
                shadS = (float) Math.max(0, Math.min(80, h.optDouble("s", shadS)));
                shadD = (float) Math.max(0, Math.min(200, h.optDouble("d", shadD)));
                shadA = (float) (((h.optDouble("a", shadA) % 360) + 360) % 360);
            }
        }
    }

    // ---------------------------------------------------------------- forma vectorial
    public static final class Shape extends Fx {
        /** Por nodo: x, y, manilla de entrada (ix, iy), manilla de salida (ox, oy). */
        public float[] n = new float[0];
        public boolean closed, brush;
        /** Colores ARGB; 0 = sin contorno / sin relleno. */
        public int stroke = 0xFF000000, fill;
        public float width = 2;
        /**
         * Instancia de un símbolo gráfico (sym = id del símbolo): se dibuja la línea de tiempo del símbolo en
         * el punto n[0], n[1]. first = fotograma del símbolo con que empieza; loop: 0 repetir, 1 una vez,
         * 2 un solo fotograma.
         */
        public String sym;
        public int first, loop;
        /** Relleno con huecos: índices de nodo donde empieza cada contorno extra (null = un solo contorno). */
        public int[] sub;
        /** Imagen (id de MDoc.Image): se dibuja en el rectángulo n[0],n[1] – n[2],n[3]. */
        public String img;
        public boolean isImg() { return img != null; }
        /**
         * Texto (como la herramienta Texto de Flash): txt (puede tener saltos de línea) desde la esquina de arriba a
         * la izquierda n[0], n[1]; tamaño de letra tsize (unidades del documento), letra tfont (0 sin serifa,
         * 1 con serifa, 2 máquina de escribir, 3 manuscrita), tstyle (1 negrita, 2 cursiva). El color es el de
         * relleno; si tiene trazo, se le dibuja un borde.
         */
        public String txt;
        public float tsize = 32;
        public int tfont, tstyle;
        public boolean isText() { return txt != null; }
        /** Objeto (símbolo o imagen): las herramientas de pintar no lo tocan desde afuera, como en Flash. */
        public boolean isObj() { return sym != null || img != null || txt != null; }
        /**
         * Giro y escala propios de un objeto (símbolo, imagen o texto) alrededor de su punto n[0], n[1]:
         * x' = a·x + c·y, y' = b·x + d·y, guardado {a, b, c, d}; null = tal cual. Lo pone Transformación libre cuando
         * se transforma solo una parte del fotograma. Las formas dibujadas no lo usan: se les mueven los nodos.
         */
        public float[] m;
        transient Path path;
        transient RectF bounds;

        public int count() { return n.length / 6; }
        public void dirty() { path = null; bounds = null; }
        /** Esta forma en JSON (al guardar, en el hilo de disco). No se guarda en la forma: con documentos
         *  enormes eso duplicaba la memoria. */
        String jsonStr() {
            try { return toJson().toString(); } catch (JSONException e) { return "{}"; }
        }
        public boolean isInst() { return sym != null; }

        public Shape copy() {
            Shape s = new Shape();
            s.n = n.clone(); s.closed = closed; s.brush = brush;
            s.stroke = stroke; s.fill = fill; s.width = width;
            s.sym = sym; s.first = first; s.loop = loop;
            s.sub = sub == null ? null : sub.clone();
            s.img = img;
            s.m = m == null ? null : m.clone();
            s.txt = txt; s.tsize = tsize; s.tfont = tfont; s.tstyle = tstyle;
            s.copyFx(this);
            return s;
        }

        public void translate(float dx, float dy) {
            for (int i = 0; i < n.length; i += 2) { n[i] += dx; n[i + 1] += dy; }
            dirty();
        }

        /** Aplica t (mover, escalar, girar): a los nodos de un dibujo o al giro y escala propios de un objeto. */
        public void transform(android.graphics.Matrix t) {
            if (n.length < 2) return;
            float[] v = new float[9];
            t.getValues(v);
            float a = v[android.graphics.Matrix.MSCALE_X], c = v[android.graphics.Matrix.MSKEW_X];
            float b = v[android.graphics.Matrix.MSKEW_Y], d = v[android.graphics.Matrix.MSCALE_Y];
            if (!isObj()) {
                t.mapPoints(n);
                width *= (float) (Math.hypot(a, b) + Math.hypot(c, d)) / 2;
                dirty();
                return;
            }
            float[] q = {n[0], n[1]};
            t.mapPoints(q);
            translate(q[0] - n[0], q[1] - n[1]);
            float[] o = m == null ? new float[]{1, 0, 0, 1} : m;
            m = new float[]{a * o[0] + c * o[1], b * o[0] + d * o[1], a * o[2] + c * o[3], b * o[2] + d * o[3]};
            // lo que se puede decir sin matriz queda como siempre: el tamaño de la letra, el rectángulo de la imagen
            boolean straight = Math.abs(m[1]) < 1e-4f && Math.abs(m[2]) < 1e-4f && m[0] > 0 && m[3] > 0;
            if (straight && img != null && n.length >= 4) {
                n[2] = n[0] + (n[2] - n[0]) * m[0];
                n[3] = n[1] + (n[3] - n[1]) * m[3];
                m = null;
            } else if (straight && txt != null && Math.abs(m[0] - m[3]) < 1e-3f * m[0] && tsize * m[0] >= 2 && tsize * m[0] <= 2000) {
                tsize *= m[0]; width *= m[0];
                m = null;
            } else if (straight && Math.abs(m[0] - 1) < 1e-4f && Math.abs(m[3] - 1) < 1e-4f) m = null;
            dirty();
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            JSONArray a = new JSONArray();
            for (float v : n) a.put(Math.round(v * 100) / 100.0);
            o.put("n", a);
            if (closed) o.put("c", 1);
            if (brush) o.put("b", 1);
            if (stroke != 0) o.put("s", stroke);
            if (fill != 0) o.put("f", fill);
            o.put("w", Math.round(width * 100) / 100.0);
            if (sym != null) { o.put("y", sym); if (first != 0) o.put("ff", first); if (loop != 0) o.put("lp", loop); }
            if (sub != null && sub.length > 0) { JSONArray b = new JSONArray(); for (int v : sub) b.put(v); o.put("sub", b); }
            if (img != null) o.put("im", img);
            if (m != null) { JSONArray q = new JSONArray(); for (float v : m) q.put(Math.round(v * 100000) / 100000.0); o.put("m", q); }
            if (txt != null) { o.put("tx", txt); o.put("tz", r2(tsize)); if (tfont != 0) o.put("tf", tfont); if (tstyle != 0) o.put("tb", tstyle); }
            putFx(o);
            return o;
        }

        public static Shape from(JSONObject o) {
            Shape s = new Shape();
            JSONArray a = o.optJSONArray("n");
            int len = a == null ? 0 : a.length() / 6 * 6;
            s.n = new float[len];
            for (int i = 0; i < len; i++) s.n[i] = (float) a.optDouble(i, 0);
            s.closed = o.optInt("c") == 1;
            s.brush = o.optInt("b") == 1;
            s.stroke = o.optInt("s", 0);
            s.fill = o.optInt("f", 0);
            s.width = (float) o.optDouble("w", 2);
            if (o.has("y")) { s.sym = o.optString("y"); s.first = Math.max(0, o.optInt("ff")); s.loop = clamp(o.optInt("lp"), 0, 2); }
            if (o.has("im")) s.img = o.optString("im");
            JSONArray q = o.optJSONArray("m");
            if (q != null && q.length() == 4) {
                s.m = new float[4];
                for (int i = 0; i < 4; i++) s.m[i] = (float) q.optDouble(i, i == 0 || i == 3 ? 1 : 0);
            }
            if (o.has("tx")) {
                s.txt = o.optString("tx");
                s.tsize = (float) Math.max(2, Math.min(2000, o.optDouble("tz", 32)));
                s.tfont = clamp(o.optInt("tf"), 0, 3);
                s.tstyle = clamp(o.optInt("tb"), 0, 3);
            }
            s.readFx(o);
            JSONArray b = o.optJSONArray("sub");
            if (b != null && b.length() > 0) {
                int cnt = s.count(), k = 0;
                int[] v = new int[b.length()];
                for (int i = 0; i < b.length(); i++) { int x = b.optInt(i); if (x > 0 && x < cnt && (k == 0 || x > v[k - 1])) v[k++] = x; }
                if (k > 0) s.sub = java.util.Arrays.copyOf(v, k);
            }
            return s;
        }
    }

    // ---------------------------------------------------------------- imagen
    /** Imagen de la biblioteca: el archivo vive en cada teléfono (Images), el documento solo la nombra. */
    public static final class Image {
        public String id, name, ext;
        public int w, h; // píxeles
        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("name", name); o.put("ext", ext); o.put("w", w); o.put("h", h);
            return o;
        }
        static Image from(JSONObject o) {
            Image m = new Image();
            m.id = o.optString("id"); m.name = o.optString("name", "Imagen"); m.ext = o.optString("ext", "png");
            m.w = Math.max(1, o.optInt("w", 1)); m.h = Math.max(1, o.optInt("h", 1));
            return m;
        }
    }

    // ---------------------------------------------------------------- símbolo gráfico
    /** Símbolo gráfico: un dibujo con su propia línea de tiempo, que se pone en la escena como instancias. */
    public static final class Symbol {
        public String id, name;
        public final ArrayList<Layer> layers = new ArrayList<>();

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("name", name);
            JSONArray ls = new JSONArray();
            for (Layer L : layers) ls.put(L.toJson());
            o.put("layers", ls);
            return o;
        }

        Symbol dup() {
            Symbol c = new Symbol();
            c.id = id; c.name = name;
            for (Layer L : layers) c.layers.add(L.dup());
            return c;
        }

        static Symbol from(JSONObject o) {
            Symbol S = new Symbol();
            S.id = o.optString("id"); S.name = o.optString("name", "Símbolo");
            JSONArray ls = o.optJSONArray("layers");
            if (ls != null) for (int i = 0; i < ls.length(); i++) {
                JSONObject lo = ls.optJSONObject(i);
                if (lo != null) S.layers.add(Layer.from(lo));
            }
            if (S.layers.isEmpty()) { Layer L = new Layer(); L.name = "Capa 1"; L.keys.put(0, new Key()); S.layers.add(L); }
            return S;
        }
    }

    /** Fotograma del símbolo que muestra una instancia, "elapsed" fotogramas después de su clave. */
    public static int symFrame(Shape inst, int elapsed, int symLen) {
        int n = Math.max(1, symLen);
        if (inst.loop == 2) return Math.min(inst.first, n - 1);
        int f = inst.first + Math.max(0, elapsed);
        return inst.loop == 1 ? Math.min(f, n - 1) : f % n;
    }

    // ---------------------------------------------------------------- fotograma clave y capa
    /**
     * Fotograma clave: sus formas se mueven juntas como un grupo con una transformación propia
     * (posición, escala, giro y alfa, alrededor del punto px, py). Con tween = true se interpola hasta el
     * clave siguiente (interpolación de movimiento), con la curva de aceleración ease y "spin" giros extra.
     */
    public static final class Key {
        public final ArrayList<Shape> shapes = new ArrayList<>();
        public float tx, ty, sx = 1, sy = 1, rot, alpha = 1, px, py;
        public boolean tween;
        /** Curva de aceleración: puntos de control (x1, y1, x2, y2) de una Bézier de (0,0) a (1,1). */
        public float[] ease = LINEAR.clone();
        /** Giros completos extra durante la interpolación (+ horario, − antihorario). */
        public int spin;

        /** Clave nueva con las mismas formas (para deshacer). */
        Key dup() {
            Key k = new Key();
            k.shapes.addAll(shapes);
            k.setPose(this);
            k.tween = tween; k.ease = ease.clone(); k.spin = spin;
            return k;
        }

        Key copy() {
            Key k = new Key();
            for (Shape s : shapes) k.shapes.add(s.copy());
            k.setPose(this);
            k.tween = tween; k.ease = ease.clone(); k.spin = spin;
            return k;
        }

        void setPose(Key o) {
            tx = o.tx; ty = o.ty; sx = o.sx; sy = o.sy; rot = o.rot; alpha = o.alpha; px = o.px; py = o.py;
        }

        public boolean identity() { return tx == 0 && ty == 0 && sx == 1 && sy == 1 && rot == 0; }

        void toJson(JSONObject k) throws JSONException {
            if (!identity() || alpha != 1) {
                JSONArray x = new JSONArray();
                for (float v : new float[]{tx, ty, sx, sy, rot, alpha, px, py}) x.put(Math.round(v * 10000) / 10000.0);
                k.put("x", x);
            }
            if (tween) {
                k.put("tw", 1);
                JSONArray e = new JSONArray();
                for (float v : ease) e.put(Math.round(v * 10000) / 10000.0);
                k.put("ease", e);
                if (spin != 0) k.put("spin", spin);
            }
        }

        void fromJson(JSONObject k) {
            JSONArray x = k.optJSONArray("x");
            if (x != null && x.length() >= 8) {
                tx = (float) x.optDouble(0); ty = (float) x.optDouble(1);
                sx = (float) x.optDouble(2, 1); sy = (float) x.optDouble(3, 1);
                rot = (float) x.optDouble(4); alpha = (float) x.optDouble(5, 1);
                px = (float) x.optDouble(6); py = (float) x.optDouble(7);
            }
            tween = k.optInt("tw") == 1;
            JSONArray e = k.optJSONArray("ease");
            if (e != null && e.length() == 4) for (int i = 0; i < 4; i++) ease[i] = (float) e.optDouble(i);
            spin = k.optInt("spin");
        }
    }

    public static final float[] LINEAR = {0.25f, 0.25f, 0.75f, 0.75f};

    // ---------------------------------------------------------------- pose: cómo se ve una capa en un fotograma
    /** Contenido y transformación de una capa en un fotograma (ya interpolada si hay interpolación). */
    public static final class Pose {
        public Key key;          // formas que se dibujan
        public int keyFrame;     // número del clave de donde vienen
        public int frame;        // fotograma pedido (frame - keyFrame = cuánto lleva el clave: anima los símbolos)
        public boolean tweening; // true si es un fotograma intermedio de una interpolación
        public float tx, ty, sx = 1, sy = 1, rot, alpha = 1, px, py;
    }

    /** Clave sin transformar y sin punto de giro elegido (el punto se toma del centro del dibujo o del otro clave). */
    static boolean noPivot(Key k) { return k.sx == 1 && k.sy == 1 && k.rot == 0 && k.px == 0 && k.py == 0; }

    /**
     * Cambia el punto de giro de un clave a (px, py) sin que el dibujo se mueva: corrige el traslado con la escala
     * y el giro del clave.
     */
    static void setPivot(Key k, float px, float py, float oldPx, float oldPy) {
        float dx = oldPx - px, dy = oldPy - py; // p - p'
        // M(v) = giro(escala(v))
        double a = Math.toRadians(k.rot);
        float vx = dx * k.sx, vy = dy * k.sy;
        float mx = (float) (vx * Math.cos(a) - vy * Math.sin(a)), my = (float) (vx * Math.sin(a) + vy * Math.cos(a));
        k.tx += dx - mx;
        k.ty += dy - my;
        k.px = px;
        k.py = py;
    }

    /** Pose de la capa en f, o null si la capa no tiene nada ahí. */
    public static Pose pose(Layer L, int f) {
        if (f < 0 || f >= L.len) return null;
        Map.Entry<Integer, Key> a = L.keys.floorEntry(f);
        if (a == null) return null;
        Key A = a.getValue();
        Pose p = new Pose();
        p.key = A;
        p.keyFrame = a.getKey();
        p.frame = f;
        p.tx = A.tx; p.ty = A.ty; p.sx = A.sx; p.sy = A.sy; p.rot = A.rot; p.alpha = A.alpha; p.px = A.px; p.py = A.py;
        if (!A.tween || f == a.getKey()) return p;
        Map.Entry<Integer, Key> b = L.keys.higherEntry(f);
        if (b == null) return p; // interpolación rota: no hay clave final
        Key B = b.getValue();
        float t = (f - a.getKey()) / (float) (b.getKey() - a.getKey());
        float e = ease(A.ease, t);
        p.tweening = true;
        p.tx = lerp(A.tx, B.tx, e); p.ty = lerp(A.ty, B.ty, e);
        p.sx = lerp(A.sx, B.sx, e); p.sy = lerp(A.sy, B.sy, e);
        p.rot = lerp(A.rot, B.rot + 360f * A.spin, e);
        p.alpha = lerp(A.alpha, B.alpha, e);
        // un clave sin transformar no tiene punto de giro propio (da lo mismo dónde esté): usa el del otro, así el
        // giro interpolado no se corre desde el rincón 0,0
        float apx = A.px, apy = A.py, bpx = B.px, bpy = B.py;
        if (noPivot(A)) { apx = bpx; apy = bpy; } else if (noPivot(B)) { bpx = apx; bpy = apy; }
        p.px = lerp(apx, bpx, e); p.py = lerp(apy, bpy, e);
        p.key = between(L, A, B, f, e);
        return p;
    }

    /** Cambia con cada orden aplicada: invalida los fotogramas intermedios ya calculados. */
    static volatile int version;

    /**
     * Contenido de un fotograma intermedio, como en Flash: lo que cambió entre el clave inicial y el final se
     * interpola (posición movida con Selección, nodos, grosor y colores), forma por forma, si las dos tienen la
     * misma cantidad de formas y cada par es "la misma" (mismo símbolo, o misma cantidad de nodos).
     * Se guarda en caché para que el mismo fotograma devuelva el mismo objeto (selección, edición en el lugar).
     */
    private static Key between(Layer L, Key A, Key B, int f, float e) {
        if (L.cacheVer != version) { L.cache.clear(); L.cacheVer = version; }
        Key K = L.cache.get(f);
        if (K != null) return K;
        K = A;
        if (A.shapes.size() == B.shapes.size() && !A.shapes.isEmpty()) {
            boolean diff = false;
            Key X = new Key();
            for (int i = 0; i < A.shapes.size(); i++) {
                Shape a = A.shapes.get(i), b = B.shapes.get(i);
                Shape m = lerpShape(a, b, e);
                if (m != a) diff = true;
                X.shapes.add(m);
            }
            if (diff) K = X;
        }
        if (L.cache.size() > 200) L.cache.clear();
        L.cache.put(f, K);
        return K;
    }

    private static Shape lerpShape(Shape a, Shape b, float e) {
        if (a.isInst() != b.isInst()) return a;
        if (!java.util.Objects.equals(a.img, b.img)) return a;
        if (!java.util.Objects.equals(a.txt, b.txt) || a.tfont != b.tfont || a.tstyle != b.tstyle) return a;
        if (a.isInst() && !a.sym.equals(b.sym)) return a;
        if (a.n.length != b.n.length || a.closed != b.closed || !java.util.Arrays.equals(a.sub, b.sub)) return a;
        boolean same = a.width == b.width && a.stroke == b.stroke && a.fill == b.fill && java.util.Arrays.equals(a.n, b.n)
                && a.sameFx(b) && a.tsize == b.tsize && java.util.Arrays.equals(a.m, b.m);
        if (same) return a;
        Shape s = a.copy();
        if (a.isInst()) {
            float x = lerp(a.n[0], b.n[0], e), y = lerp(a.n[1], b.n[1], e);
            s.n = new float[]{x, y, x, y, x, y};
        } else for (int i = 0; i < s.n.length; i++) s.n[i] = lerp(a.n[i], b.n[i], e);
        s.m = lerpTurn(a.m, b.m, e);
        s.width = lerp(a.width, b.width, e);
        s.tsize = lerp(a.tsize, b.tsize, e);
        s.stroke = lerpColor(a.stroke, b.stroke, e);
        s.fill = lerpColor(a.fill, b.fill, e);
        // los efectos también se interpolan (un resplandor que crece, una sombra que se aleja…)
        s.glowC = lerpColor(a.glowC, b.glowC, e);
        s.shadC = lerpColor(a.shadC, b.shadC, e);
        s.glowS = lerp(a.glowS, b.glowS, e); s.glowI = lerp(a.glowI, b.glowI, e);
        s.shadS = lerp(a.shadS, b.shadS, e); s.shadD = lerp(a.shadD, b.shadD, e);
        float da = ((b.shadA - a.shadA + 540) % 360) - 180; // por el camino corto
        s.shadA = a.shadA + da * e;
        s.dirty();
        return s;
    }

    /** Giro y escala propios de un objeto a medio camino: el giro va por el camino corto (no se aplasta al girar). */
    private static float[] lerpTurn(float[] a, float[] b, float e) {
        if (java.util.Arrays.equals(a, b)) return a == null ? null : a.clone();
        double[] p = turn(a), q = turn(b);
        double dr = q[0] - p[0];
        dr -= 2 * Math.PI * Math.round(dr / (2 * Math.PI));
        double r = p[0] + dr * e, sx = p[1] + (q[1] - p[1]) * e, k = p[2] + (q[2] - p[2]) * e, sy = p[3] + (q[3] - p[3]) * e;
        double c = Math.cos(r), s = Math.sin(r);
        return new float[]{(float) (c * sx), (float) (s * sx), (float) (c * k - s * sy), (float) (s * k + c * sy)};
    }

    /** {a, b, c, d} → {giro, escala x, inclinación, escala y}. */
    private static double[] turn(float[] m) {
        if (m == null) return new double[]{0, 1, 0, 1};
        double sx = Math.max(1e-6, Math.hypot(m[0], m[1]));
        return new double[]{Math.atan2(m[1], m[0]), sx, (m[0] * m[2] + m[1] * m[3]) / sx, (m[0] * m[3] - m[1] * m[2]) / sx};
    }

    private static int lerpColor(int a, int b, float e) {
        if (a == b) return a;
        if (a == 0) a = b & 0x00FFFFFF; // sin color → aparece con transparencia
        if (b == 0) b = a & 0x00FFFFFF;
        int r = 0;
        for (int sh = 0; sh <= 24; sh += 8) {
            int x = (a >>> sh) & 0xFF, y = (b >>> sh) & 0xFF;
            r |= (Math.round(x + (y - x) * e) & 0xFF) << sh;
        }
        return r;
    }

    /** Lo que se ve de la capa en f (en un intermedio, el contenido interpolado). */
    static Key shown(Layer L, int f) {
        Pose p = pose(L, f);
        return p == null ? null : p.key;
    }

    /** ¿La interpolación que empieza en este clave tiene clave final? */
    public static boolean tweenOk(Layer L, int keyFrame) {
        Key k = L.keys.get(keyFrame);
        return k != null && k.tween && L.keys.higherKey(keyFrame) != null;
    }

    static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    /** Curva de aceleración: Bézier cúbica de (0,0) a (1,1); devuelve y para x = t. */
    public static float ease(float[] c, float t) {
        if (t <= 0) return 0;
        if (t >= 1) return 1;
        float lo = 0, hi = 1, u = t;
        for (int i = 0; i < 30; i++) {
            u = (lo + hi) / 2;
            float x = bez(c[0], c[2], u);
            if (Math.abs(x - t) < 1e-5f) break;
            if (x < t) lo = u; else hi = u;
        }
        return bez(c[1], c[3], u);
    }

    private static float bez(float p1, float p2, float u) {
        float v = 1 - u;
        return 3 * v * v * u * p1 + 3 * v * u * u * p2 + u * u * u;
    }

    // ---------------------------------------------------------------- sonido
    /** Sonido de la biblioteca: el archivo vive en cada teléfono (Sounds), el documento solo lo nombra. */
    public static final class Sound {
        public String id, name, ext;
        public int dur; // ms
        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("name", name); o.put("ext", ext); o.put("dur", dur);
            return o;
        }
        static Sound from(JSONObject o) {
            Sound s = new Sound();
            s.id = o.optString("id"); s.name = o.optString("name", "Sonido"); s.ext = o.optString("ext", "m4a");
            s.dur = Math.max(0, o.optInt("dur"));
            return s;
        }
    }

    /** Trozo de un sonido puesto en una capa de audio: empieza en "at" (ms de la línea de tiempo), usa el
     *  sonido desde "in" (ms) durante "len" ms, con volumen "vol". */
    public static final class Clip {
        public String s;
        public int at, in, len;
        public float vol = 1;
        public Clip copy() { Clip c = new Clip(); c.s = s; c.at = at; c.in = in; c.len = len; c.vol = vol; return c; }
        public int end() { return at + len; }
        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("s", s); o.put("at", at); o.put("in", in); o.put("len", len);
            if (vol != 1) o.put("v", Math.round(vol * 100) / 100.0);
            return o;
        }
        public static Clip from(JSONObject o) {
            Clip c = new Clip();
            c.s = o.optString("s"); c.at = Math.max(0, o.optInt("at")); c.in = Math.max(0, o.optInt("in"));
            c.len = Math.max(1, o.optInt("len", 1)); c.vol = (float) Math.max(0, Math.min(2, o.optDouble("v", 1)));
            return c;
        }
    }

    public static final class Layer {
        public String name = "Capa";
        public boolean vis = true, lock, out;
        public int color = 0xFF2FA866;
        /** Cantidad de fotogramas de la capa (el último clave se extiende hasta aquí). */
        public int len = 1;
        public final TreeMap<Integer, Key> keys = new TreeMap<>();
        /** Capa de audio: no tiene dibujo, sino trozos de sonido (puede tener varios). */
        public boolean audio;
        public final ArrayList<Clip> clips = new ArrayList<>();
        /** Volumen de toda la capa de sonido (0 a 2; se multiplica por el de cada trozo). */
        public float vol = 1;
        /** Resplandor y sombra de la capa: los lleva todo lo que se dibuje en ella (ver Render.under). */
        public final Fx fx = new Fx();
        /** Fotogramas intermedios de interpolación ya calculados (ver between). */
        transient final java.util.HashMap<Integer, Key> cache = new java.util.HashMap<>();
        transient int cacheVer = -1;

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("name", name); o.put("vis", vis); o.put("lock", lock); o.put("out", out);
            o.put("color", color); o.put("len", len);
            fx.putFx(o);
            if (audio) {
                o.put("type", "audio");
                if (vol != 1) o.put("v", Math.round(vol * 100) / 100.0);
                JSONArray cs = new JSONArray();
                for (Clip c : clips) cs.put(c.toJson());
                o.put("clips", cs);
            }
            JSONArray ks = new JSONArray();
            for (Map.Entry<Integer, Key> e : keys.entrySet()) {
                JSONObject k = new JSONObject();
                k.put("f", e.getKey());
                JSONArray ss = new JSONArray();
                for (Shape s : e.getValue().shapes) ss.put(s.toJson());
                k.put("s", ss);
                e.getValue().toJson(k);
                ks.put(k);
            }
            o.put("keys", ks);
            return o;
        }

        /** Copia para deshacer: claves nuevas que apuntan a las mismas formas (no se modifican una vez dentro). */
        Layer dup() {
            Layer c = new Layer();
            c.name = name; c.vis = vis; c.lock = lock; c.out = out; c.color = color; c.len = len;
            c.audio = audio; c.vol = vol; c.fx.copyFx(fx);
            for (Clip k : clips) c.clips.add(k.copy());
            for (Map.Entry<Integer, Key> e : keys.entrySet()) c.keys.put(e.getKey(), e.getValue().dup());
            return c;
        }

        static Layer from(JSONObject o) {
            Layer L = new Layer();
            L.name = o.optString("name", "Capa");
            L.vis = o.optBoolean("vis", true); L.lock = o.optBoolean("lock"); L.out = o.optBoolean("out");
            L.color = o.optInt("color", 0xFF2FA866);
            L.len = Math.max(1, o.optInt("len", 1));
            L.audio = "audio".equals(o.optString("type"));
            L.vol = (float) Math.max(0, Math.min(2, o.optDouble("v", 1)));
            L.fx.readFx(o);
            JSONArray cs = o.optJSONArray("clips");
            if (L.audio && cs != null) for (int i = 0; i < cs.length(); i++) {
                JSONObject co = cs.optJSONObject(i);
                if (co != null) L.clips.add(Clip.from(co));
            }
            JSONArray ks = o.optJSONArray("keys");
            if (ks != null) for (int i = 0; i < ks.length(); i++) {
                JSONObject k = ks.optJSONObject(i);
                if (k == null) continue;
                Key key = new Key();
                key.fromJson(k);
                JSONArray ss = k.optJSONArray("s");
                if (ss != null) for (int j = 0; j < ss.length(); j++) {
                    JSONObject so = ss.optJSONObject(j);
                    if (so != null) key.shapes.add(Shape.from(so));
                }
                int f = Math.max(0, k.optInt("f"));
                L.keys.put(f, key);
                if (f >= L.len) L.len = f + 1;
            }
            if (!L.keys.containsKey(0)) L.keys.put(0, new Key());
            return L;
        }
    }

    // ---------------------------------------------------------------- documento
    public static final int[] LAYER_COLORS = {0xFF2FA866, 0xFFF57C1F, 0xFF2F7BE0, 0xFFC2185B, 0xFF8E44AD,
            0xFF00897B, 0xFFE0B000, 0xFF6D4C41};

    public int w = 1280, h = 720, fps = 24;
    public String scene = "Escena 1";
    /** Contador para nombrar capas nuevas (parte del documento, para que los dos teléfonos coincidan). */
    public int seq = 1;
    public final ArrayList<Layer> layers = new ArrayList<>();
    /** Biblioteca de sonidos del documento. */
    public final ArrayList<Sound> sounds = new ArrayList<>();
    /** Biblioteca de símbolos gráficos. */
    public final ArrayList<Symbol> symbols = new ArrayList<>();
    public int symSeq = 1;
    /** Biblioteca de imágenes (mapas de bits importados). */
    public final ArrayList<Image> images = new ArrayList<>();

    public Image image(String id) {
        if (id == null) return null;
        for (Image m : images) if (m.id.equals(id)) return m;
        return null;
    }

    public MDoc() { reset(); }

    void reset() {
        w = 1280; h = 720; fps = 24; scene = "Escena 1"; seq = 1;
        layers.clear();
        sounds.clear();
        symbols.clear();
        symSeq = 1;
        images.clear();
        layers.add(newLayer());
        undo.clear(); redo.clear();
    }

    private Layer newLayer() { return newLayer(false); }

    private Layer newLayer(boolean audio) {
        Layer L = new Layer();
        L.audio = audio;
        L.name = (audio ? "Sonido " : "Capa ") + seq;
        L.color = LAYER_COLORS[(seq - 1) % LAYER_COLORS.length];
        seq++;
        L.keys.put(0, new Key());
        return L;
    }

    /** Largo de la animación = la capa de dibujo más larga (el sonido no alarga la animación). */
    public int length() { return length(layers); }

    /** Largo de una línea de tiempo (la escena o la de un símbolo). */
    public static int length(List<Layer> T) {
        int n = 1;
        for (Layer L : T) if (!L.audio) n = Math.max(n, L.len);
        return n;
    }

    public Symbol symbol(String id) {
        if (id == null) return null;
        for (Symbol S : symbols) if (S.id.equals(id)) return S;
        return null;
    }

    /** Capas de la escena (sym vacío) o de un símbolo. */
    public List<Layer> timeline(String sym) {
        if (sym == null || sym.isEmpty()) return layers;
        Symbol S = symbol(sym);
        return S == null ? layers : S.layers;
    }

    /** Duración de la animación en ms. */
    public int durationMs() { return (int) Math.round(length() * 1000.0 / fps); }

    public Sound sound(String id) {
        for (Sound s : sounds) if (s.id.equals(id)) return s;
        return null;
    }

    public boolean hasAudio() {
        for (Layer L : layers) if (L.audio && L.vis && !L.clips.isEmpty()) return true;
        return false;
    }

    /** Clave vigente en el fotograma f (null si la capa ya terminó). */
    public static Key keyAt(Layer L, int f) {
        if (f < 0 || f >= L.len) return null;
        Map.Entry<Integer, Key> e = L.keys.floorEntry(f);
        return e == null ? null : e.getValue();
    }

    /** Número del fotograma clave vigente en f (-1 si no hay). */
    public static int keyIndex(Layer L, int f) {
        if (f < 0 || f >= L.len) return -1;
        Integer k = L.keys.floorKey(f);
        return k == null ? -1 : k;
    }

    public Layer layer(int l) { return l >= 0 && l < layers.size() ? layers.get(l) : null; }

    // ---------------------------------------------------------------- JSON
    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("v", 1); o.put("w", w); o.put("h", h); o.put("fps", fps);
            o.put("scene", scene); o.put("seq", seq);
            JSONArray ls = new JSONArray();
            for (Layer L : layers) ls.put(L.toJson());
            o.put("layers", ls);
            if (!sounds.isEmpty()) {
                JSONArray ss = new JSONArray();
                for (Sound s : sounds) ss.put(s.toJson());
                o.put("sounds", ss);
            }
            if (!symbols.isEmpty()) {
                JSONArray ys = new JSONArray();
                for (Symbol S : symbols) ys.put(S.toJson());
                o.put("symbols", ys);
                o.put("symSeq", symSeq);
            }
            if (!images.isEmpty()) {
                JSONArray is = new JSONArray();
                for (Image m : images) is.put(m.toJson());
                o.put("images", is);
            }
        } catch (JSONException ignored) { }
        return o;
    }

    /** Igual que toJson().toString(), pero rápido (reusa el JSON de cada forma). extra: campos más, o null.
     *  Para documentos grandes, mejor DocIO.capture(…).writeTo(archivo): no arma el texto entero en memoria. */
    public String toJsonString(JSONObject extra) { return DocIO.capture(this, extra).asString(); }

    /** Carga leyendo de corrido (documentos grandes). Devuelve los demás campos de arriba (p. ej. _jgen). */
    public JSONObject loadStream(java.io.Reader r) throws java.io.IOException, JSONException {
        DocIO.Parsed p = DocIO.read(r);
        loadInto(p.head);
        layers.clear();
        layers.addAll(p.layers);
        if (layers.isEmpty()) layers.add(newLayer());
        symbols.clear();
        symbols.addAll(p.symbols);
        seq = Math.max(1, p.head.optInt("seq", 1)); // loadInto pudo crear una capa provisoria (y subir seq)
        undo.clear(); redo.clear();
        version++;
        return p.head;
    }

    /** Pasa a ser el documento d (lo abierto desde un archivo); se puede deshacer. */
    public void replaceWith(MDoc d) {
        push(-1);
        w = d.w; h = d.h; fps = d.fps; scene = d.scene; seq = d.seq; symSeq = d.symSeq;
        layers.clear(); layers.addAll(d.layers);
        symbols.clear(); symbols.addAll(d.symbols);
        sounds.clear(); sounds.addAll(d.sounds);
        images.clear(); images.addAll(d.images);
        version++;
    }

    /** Carga un documento completo (borra la historia de deshacer). */
    public void load(JSONObject o) {
        loadInto(o);
        undo.clear(); redo.clear();
        version++; // si no, la mesa seguía mostrando su imagen guardada (vieja) de las capas
    }

    private void loadInto(JSONObject o) {
        w = Math.max(16, o.optInt("w", 1280));
        h = Math.max(16, o.optInt("h", 720));
        fps = clamp(o.optInt("fps", 24), 1, 60);
        scene = o.optString("scene", "Escena 1");
        seq = Math.max(1, o.optInt("seq", 1));
        layers.clear();
        JSONArray ls = o.optJSONArray("layers");
        if (ls != null) for (int i = 0; i < ls.length(); i++) {
            JSONObject lo = ls.optJSONObject(i);
            if (lo != null) layers.add(Layer.from(lo));
        }
        if (layers.isEmpty()) layers.add(newLayer());
        sounds.clear();
        JSONArray ss = o.optJSONArray("sounds");
        if (ss != null) for (int i = 0; i < ss.length(); i++) {
            JSONObject so = ss.optJSONObject(i);
            if (so != null) sounds.add(Sound.from(so));
        }
        symbols.clear();
        symSeq = Math.max(1, o.optInt("symSeq", 1));
        JSONArray ys = o.optJSONArray("symbols");
        if (ys != null) for (int i = 0; i < ys.length(); i++) {
            JSONObject yo = ys.optJSONObject(i);
            if (yo != null) symbols.add(Symbol.from(yo));
        }
        images.clear();
        JSONArray is = o.optJSONArray("images");
        if (is != null) for (int i = 0; i < is.length(); i++) {
            JSONObject io = is.optJSONObject(i);
            if (io != null) images.add(Image.from(io));
        }
    }

    // ---------------------------------------------------------------- deshacer
    /**
     * Cada paso guarda lo que había antes: una capa (l) o el documento entero (l = -1), como copias de la
     * estructura que apuntan a las mismas formas (las formas no se modifican una vez dentro del documento: los
     * cambios se hacen sobre copias). Así deshacer cuesta lo mismo con 10 que con 1000 fotogramas, y casi no
     * ocupa memoria. (Antes se guardaba el texto JSON: con documentos grandes la app se caía.)
     */
    private static final class Step {
        int l;
        Layer layer;
        int w, h, fps, seq, symSeq;
        String scene;
        ArrayList<Layer> layers;
        ArrayList<Symbol> symbols;
        ArrayList<Sound> sounds;
        ArrayList<Image> images;
    }
    private final ArrayList<Step> undo = new ArrayList<>(), redo = new ArrayList<>();
    private static final int MAX_UNDO = 100;

    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }

    private Step snap(int l) {
        Step s = new Step();
        s.l = l < layers.size() ? l : -1;
        if (s.l >= 0) { s.layer = layers.get(s.l).dup(); return s; }
        s.w = w; s.h = h; s.fps = fps; s.seq = seq; s.symSeq = symSeq; s.scene = scene;
        s.layers = new ArrayList<>();
        for (Layer L : layers) s.layers.add(L.dup());
        s.symbols = new ArrayList<>();
        for (Symbol Y : symbols) s.symbols.add(Y.dup());
        s.sounds = new ArrayList<>(sounds);
        s.images = new ArrayList<>(images);
        return s;
    }

    private void push(int l) {
        undo.add(snap(l));
        if (undo.size() > MAX_UNDO) undo.remove(0);
        redo.clear();
    }

    private void restore(Step s) {
        if (s.l >= 0) { if (s.l < layers.size()) layers.set(s.l, s.layer); return; }
        w = s.w; h = s.h; fps = s.fps; seq = s.seq; symSeq = s.symSeq; scene = s.scene;
        layers.clear(); layers.addAll(s.layers);
        symbols.clear(); symbols.addAll(s.symbols);
        sounds.clear(); sounds.addAll(s.sounds);
        images.clear(); images.addAll(s.images);
    }

    private boolean undoRedo(ArrayList<Step> from, ArrayList<Step> to) {
        if (from.isEmpty()) return false;
        Step s = from.remove(from.size() - 1);
        to.add(snap(s.l));
        restore(s);
        return true;
    }

    // ---------------------------------------------------------------- órdenes
    /** Aplica una orden. Devuelve true si cambió algo. */
    public boolean apply(JSONObject m) {
        version++;
        try { return applyOp(m); } catch (Exception e) { return false; } finally { version++; }
    }

    /**
     * Clave donde se edita lo que se ve en f. En medio de una interpolación (como en Flash) se crea ahí un
     * fotograma clave con lo interpolado, y la interpolación sigue a los dos lados.
     */
    private static Key editAt(Layer L, int f) {
        if (f >= L.len) return editKey(L, f);
        Key k = L.keys.get(f);
        if (k != null) return k;
        Map.Entry<Integer, Key> a = L.keys.floorEntry(f);
        Pose ps = pose(L, f);
        if (ps != null && ps.tweening) {
            Key A = a.getValue();
            k = ps.key.copy();
            poseInto(ps, k);
            advance(k, f - ps.keyFrame);
            k.tween = A.tween;
            k.ease = A.ease.clone();
            k.spin = 0;
            L.keys.put(f, k);
            return k;
        }
        return a.getValue();
    }

    private boolean applyOp(JSONObject m) throws JSONException {
        String op = m.optString("op");
        // las órdenes de capas y fotogramas actúan sobre la escena o, con "sym", sobre la línea de tiempo del símbolo
        String sy = m.optString("sym", "");
        Symbol S = null;
        if (!sy.isEmpty()) { S = symbol(sy); if (S == null) return false; }
        final List<Layer> T = S == null ? layers : S.layers;
        switch (op) {
            case "undo": return undoRedo(undo, redo);
            case "redo": return undoRedo(redo, undo);
            case "new": push(-1); reset(); return true;
            case "trimEnd": { // dividir escena: esta escena termina antes del fotograma f (lo de después pasó a otra)
                int f = m.optInt("f");
                if (!sy.isEmpty() || f <= 0 || f >= length()) return false;
                push(-1);
                trimEnd(f);
                return true;
            }
            case "load": push(-1); loadInto(m.getJSONObject("doc")); return true;
            case "fps": {
                int v = clamp(m.optInt("v", fps), 1, 60);
                if (v == fps) return false;
                push(-1); fps = v; return true;
            }
            case "pasteRows": { // pegar fotogramas de varias capas: cada fila en su capa, de l hacia abajo
                JSONArray rows = m.optJSONArray("rows");
                int f = Math.max(0, m.optInt("f")), l = m.optInt("l", -1);
                if (rows == null || rows.length() == 0 || l < 0 || l >= T.size()) return false;
                push(-1);
                for (int i = 0; i < rows.length(); i++, l++) {
                    while (l < T.size() && (T.get(l).audio || T.get(l).lock)) l++;
                    if (l >= T.size()) { // como en Flash: si faltan capas, se crean
                        Layer nl = newLayer(false);
                        if (S != null) nl.name = "Capa " + (T.size() + 1);
                        T.add(nl);
                        l = T.size() - 1;
                    }
                    JSONObject r = rows.getJSONObject(i);
                    JSONArray ks = r.optJSONArray("keys");
                    if (ks != null && ks.length() > 0) putFrames(T.get(l), f, Math.max(1, r.optInt("n", 1)), ks);
                }
                return true;
            }
            case "clearFrames": // vaciar los fotogramas f a f+n-1 de las capas l a l2 (lo de después queda igual)
            case "delFrames": { // quitarlos: lo que sigue se corre a la izquierda
                int f = Math.max(0, m.optInt("f")), n = Math.max(1, m.optInt("n", 1));
                int l = Math.max(0, m.optInt("l")), l2 = Math.min(T.size() - 1, m.optInt("l2", l));
                ArrayList<Layer> on = new ArrayList<>();
                for (int i = l; i <= l2; i++) {
                    Layer L = T.get(i);
                    if (!L.audio && !L.lock && f < L.len) on.add(L);
                }
                if (on.isEmpty()) return false;
                push(-1);
                for (int i = l; i <= l2; i++) {
                    Layer L = T.get(i);
                    if (L.audio || L.lock || f >= L.len) continue;
                    if (op.equals("clearFrames")) emptyFrames(L, f, Math.min(f + n, L.len));
                    else cutFrames(L, f, Math.min(f + n, L.len));
                }
                return true;
            }
            case "layerAdd": {
                boolean audio = m.optInt("audio") == 1;
                if (audio && S != null) return false; // el sonido va en la escena
                push(-1);
                Layer nl = newLayer(audio);
                if (S != null) nl.name = "Capa " + (T.size() + 1);
                T.add(clamp(m.optInt("at", 0), 0, T.size()), nl);
                return true;
            }
            case "gifAdd": { // GIF animado: sus cuadros a la biblioteca y una capa nueva con un clave por cuadro
                JSONArray ims = m.optJSONArray("images"), fr = m.optJSONArray("frames");
                if (ims == null || fr == null || fr.length() == 0) return false;
                push(-1);
                for (int i = 0; i < ims.length(); i++) {
                    JSONObject io = ims.getJSONObject(i);
                    String id = io.optString("id");
                    if (id.isEmpty() || image(id) != null) continue;
                    Image im = new Image();
                    im.id = id; im.name = io.optString("name", "GIF"); im.ext = io.optString("ext", "png");
                    im.w = Math.max(1, io.optInt("w", 1)); im.h = Math.max(1, io.optInt("h", 1));
                    images.add(im);
                }
                Layer nl = newLayer(false);
                nl.name = m.optString("name", "GIF");
                nl.keys.clear();
                int f0 = Math.max(0, m.optInt("f"));
                if (f0 > 0) nl.keys.put(0, new Key());
                float x = (float) m.optDouble("x"), y = (float) m.optDouble("y"), w = (float) m.optDouble("w", 100), h = (float) m.optDouble("h", 100);
                int end = f0;
                for (int i = 0; i < fr.length(); i++) {
                    JSONObject o = fr.getJSONObject(i);
                    Key k = new Key();
                    Shape s = new Shape();
                    s.img = o.optString("img");
                    s.n = new float[]{x, y, x + w, y + h, x, y};
                    s.stroke = 0; s.width = 0;
                    k.shapes.add(s);
                    int at = f0 + Math.max(0, o.optInt("o"));
                    nl.keys.put(at, k);
                    end = Math.max(end, at + Math.max(1, o.optInt("n", 1)));
                }
                nl.len = Math.max(1, end);
                T.add(clamp(m.optInt("at", 0), 0, T.size()), nl);
                return true;
            }
            case "imgAdd": { // agrega una imagen a la biblioteca (el archivo ya llegó a los dos teléfonos)
                String id = m.optString("id");
                if (id.isEmpty() || image(id) != null) return false;
                push(-1);
                Image im = new Image();
                im.id = id; im.name = m.optString("name", "Imagen"); im.ext = m.optString("ext", "png");
                im.w = Math.max(1, m.optInt("w", 1)); im.h = Math.max(1, m.optInt("h", 1));
                images.add(im);
                return true;
            }
            case "sndAdd": { // agrega un sonido a la biblioteca (el archivo ya llegó a los dos teléfonos)
                String id = m.optString("id");
                if (id.isEmpty() || sound(id) != null) return false;
                push(-1);
                Sound s = new Sound();
                s.id = id; s.name = m.optString("name", "Sonido"); s.ext = m.optString("ext", "m4a");
                s.dur = Math.max(0, m.optInt("dur"));
                sounds.add(s);
                return true;
            }
            case "layerDel": {
                int l = m.optInt("l", -1);
                if (T.size() <= 1 || l < 0 || l >= T.size()) return false;
                push(-1); T.remove(l); return true;
            }
            case "layerMove": {
                int l = m.optInt("l", -1), to = m.optInt("to", -1);
                if (l < 0 || l >= T.size() || to < 0 || to >= T.size() || l == to) return false;
                push(-1); T.add(to, T.remove(l)); return true;
            }
            case "imgName": {
                Image im = image(m.optString("id"));
                String nm = m.optString("name", "").trim();
                if (im == null || nm.isEmpty()) return false;
                push(-1); im.name = nm; return true;
            }
            case "sndName": {
                Sound sd = sound(m.optString("id"));
                String nm = m.optString("name", "").trim();
                if (sd == null || nm.isEmpty()) return false;
                push(-1); sd.name = nm; return true;
            }
            case "symName": {
                Symbol Y = symbol(m.optString("id"));
                if (Y == null) return false;
                push(-1); Y.name = m.optString("name", Y.name); return true;
            }
        }

        int l = m.optInt("l", -1);
        if (l < 0 || l >= T.size()) return false;
        Layer L = T.get(l);
        // deshacer: en la escena basta guardar la capa; dentro de un símbolo se guarda todo
        final int pl = S == null ? l : -1;
        int f = Math.max(0, m.optInt("f", 0));
        boolean clipOp = op.startsWith("clip");
        if (L.audio != clipOp && !"layer".equals(op)) return false; // el audio no se dibuja; el dibujo no tiene clips

        switch (op) {
            case "clipAdd": {
                Clip c = Clip.from(m.getJSONObject("c"));
                if (sound(c.s) == null) return false;
                push(pl);
                L.clips.add(c);
                return true;
            }
            case "clipSet": {
                int i = m.optInt("i", -1);
                if (i < 0 || i >= L.clips.size()) return false;
                push(pl);
                L.clips.set(i, Clip.from(m.getJSONObject("c")));
                return true;
            }
            case "clipDel": {
                int i = m.optInt("i", -1);
                if (i < 0 || i >= L.clips.size()) return false;
                push(pl);
                L.clips.remove(i);
                return true;
            }
            case "clipSplit": { // cortar en t (ms): el trozo queda en dos
                int i = m.optInt("i", -1), t = m.optInt("t");
                if (i < 0 || i >= L.clips.size()) return false;
                Clip c = L.clips.get(i);
                if (t <= c.at || t >= c.end()) return false;
                push(pl);
                Clip b = c.copy();
                int cut = t - c.at;
                c.len = cut;
                b.at = t; b.in = c.in + cut; b.len -= cut;
                L.clips.add(i + 1, b);
                return true;
            }
            case "layer": {
                push(pl);
                if (m.has("name")) L.name = m.optString("name", L.name);
                if (m.has("vis")) L.vis = m.optBoolean("vis");
                if (m.has("lock")) L.lock = m.optBoolean("lock");
                if (m.has("out")) L.out = m.optBoolean("out");
                if (m.optJSONObject("fx") != null && !L.audio) L.fx.setFx(m.optJSONObject("fx"));
                if (m.has("vol")) L.vol = (float) Math.max(0, Math.min(2, m.optDouble("vol", 1)));
                return true;
            }
            case "key": { // F6 (copia la clave anterior) o F7 (blank = clave vacía)
                if (L.keys.containsKey(f)) return false;
                boolean blank = m.optInt("blank") == 1;
                push(pl);
                Map.Entry<Integer, Key> prev = L.keys.floorEntry(f);
                Pose kps = blank || prev == null ? null : pose(L, f);
                if (kps != null && kps.tweening) { editAt(L, f); return true; } // dentro de una interpolación: toma lo interpolado
                Key nk;
                if (blank || prev == null) nk = new Key();
                else {
                    nk = prev.getValue().copy();
                    advance(nk, f - prev.getKey());
                }
                // si el clave nuevo queda al final y no hay otro después, no hay hacia dónde interpolar
                if (nk.tween && L.keys.higherKey(f) == null && f >= L.len - 1) nk.tween = false;
                L.keys.put(f, nk);
                if (f >= L.len) L.len = f + 1;
                return true;
            }
            case "frame": { // F5: inserta un fotograma (lo que sigue se corre a la derecha)
                push(pl);
                if (f >= L.len) L.len = f + 1;
                else { shift(L, f + 1, 1); L.len++; }
                return true;
            }
            case "delFrame": { // Mayús+F5
                if (f >= L.len) return false;
                push(pl);
                if (L.len == 1) { L.keys.clear(); L.keys.put(0, new Key()); return true; }
                Key k = L.keys.remove(f);
                // si se borra un clave que sigue en el fotograma siguiente, su contenido pasa a ese fotograma
                if (k != null && f + 1 < L.len && !L.keys.containsKey(f + 1)) L.keys.put(f + 1, k);
                shift(L, f + 1, -1);
                L.len--;
                if (!L.keys.containsKey(0)) L.keys.put(0, new Key());
                return true;
            }
            case "pasteFrames": { // pegar fotogramas: reemplazan los de f a f+n-1; lo de después queda igual
                if (L.audio) return false;
                int n = Math.max(1, m.optInt("n", 1));
                JSONArray ks = m.optJSONArray("keys");
                if (ks == null || ks.length() == 0) return false;
                push(pl);
                putFrames(L, f, n, ks);
                return true;
            }
            case "moveKey": { // arrastrar un fotograma clave a otro fotograma (si ahí había uno, lo reemplaza)
                int to = m.optInt("to", -1);
                if (to < 0 || to == f || !L.keys.containsKey(f)) return false;
                push(pl);
                Key k = L.keys.remove(f);
                L.keys.put(to, k);
                if (!L.keys.containsKey(0)) L.keys.put(0, new Key()); // antes del primer clave quedan fotogramas vacíos
                if (to >= L.len) L.len = to + 1;
                return true;
            }
            case "clearKey": { // Mayús+F6: el fotograma pasa a extender el clave anterior
                if (f == 0 || !L.keys.containsKey(f)) return false;
                push(pl); L.keys.remove(f); return true;
            }
            case "xf": { // transformación del clave (posición, escala, giro, alfa, punto de giro)
                if (f >= L.len) return false;
                push(pl);
                Key k = editAt(L, f); // en medio de una interpolación: crea ahí un clave (como en Flash)
                if (m.has("x")) k.tx = (float) m.getDouble("x");
                if (m.has("y")) k.ty = (float) m.getDouble("y");
                if (m.has("sx")) k.sx = (float) m.getDouble("sx");
                if (m.has("sy")) k.sy = (float) m.getDouble("sy");
                if (m.has("r")) k.rot = (float) m.getDouble("r");
                if (m.has("a")) k.alpha = Math.max(0, Math.min(1, (float) m.getDouble("a")));
                if (m.has("px")) k.px = (float) m.getDouble("px");
                if (m.has("py")) k.py = (float) m.getDouble("py");
                return true;
            }
            case "pivot": { // punto de giro (la bolita de Transformación libre) en el clave vigente y en los que
                // están unidos a él por interpolación (si no, el giro interpolado se correría): {px, py, cx, cy}
                Map.Entry<Integer, Key> e = f < L.len ? L.keys.floorEntry(f) : null;
                if (e == null || !m.has("px")) return false;
                float px = (float) m.getDouble("px"), py = (float) m.getDouble("py");
                float cx = (float) m.optDouble("cx", px), cy = (float) m.optDouble("cy", py); // centro del dibujo
                push(pl);
                int a = e.getKey(), b = e.getKey();
                for (Map.Entry<Integer, Key> q = L.keys.lowerEntry(a); q != null && q.getValue().tween; q = L.keys.lowerEntry(a)) a = q.getKey();
                for (Map.Entry<Integer, Key> q = L.keys.floorEntry(b); q != null && q.getValue().tween; ) {
                    Map.Entry<Integer, Key> nx = L.keys.higherEntry(q.getKey());
                    if (nx == null) break;
                    b = nx.getKey();
                    q = nx;
                }
                for (Key k : L.keys.subMap(a, true, b, true).values()) {
                    boolean none = noPivot(k);
                    setPivot(k, px, py, none ? cx : k.px, none ? cy : k.py);
                }
                return true;
            }
            case "tween": { // crear / quitar interpolación de movimiento en el clave vigente
                Map.Entry<Integer, Key> e = f < L.len ? L.keys.floorEntry(f) : null;
                if (e == null) return false;
                boolean on = m.optBoolean("on", true);
                if (e.getValue().tween == on) return false;
                push(pl);
                e.getValue().tween = on;
                // Flash: si no hay clave final, se crea uno al final del tramo
                if (on && L.keys.higherKey(e.getKey()) == null) {
                    int end = L.len - 1;
                    if (end <= e.getKey()) { end = e.getKey() + Math.max(1, fps) - 1; L.len = end + 1; }
                    Key b = e.getValue().copy();
                    b.tween = false;
                    advance(b, end - e.getKey()); // un símbolo en ciclo sigue su paso en el clave final
                    L.keys.put(end, b);
                }
                return true;
            }
            case "ease": {
                Map.Entry<Integer, Key> e = f < L.len ? L.keys.floorEntry(f) : null;
                JSONArray c = m.optJSONArray("c");
                if (e == null || c == null || c.length() != 4) return false;
                push(pl);
                for (int i = 0; i < 4; i++) {
                    float v = (float) c.optDouble(i);
                    e.getValue().ease[i] = i % 2 == 0 ? Math.max(0, Math.min(1, v)) : Math.max(-1, Math.min(2, v));
                }
                return true;
            }
            case "spin": {
                Map.Entry<Integer, Key> e = f < L.len ? L.keys.floorEntry(f) : null;
                if (e == null) return false;
                push(pl);
                e.getValue().spin = clamp(m.optInt("n"), -20, 20);
                return true;
            }
            case "add": {
                Shape s = Shape.from(m.getJSONObject("s"));
                if (s.count() == 0) return false;
                push(pl);
                Key ek = editAt(L, f);
                int at = m.optInt("at", -1);
                if (at >= 0 && at <= ek.shapes.size()) ek.shapes.add(at, s); else ek.shapes.add(s);
                return true;
            }
            case "addAll": { // pegar: varias formas de una vez, en un solo paso de deshacer
                JSONArray ss = m.optJSONArray("ss");
                ArrayList<Shape> add = new ArrayList<>();
                if (ss != null) for (int i = 0; i < ss.length(); i++) {
                    Shape s = ss.optJSONObject(i) == null ? null : Shape.from(ss.optJSONObject(i));
                    if (s != null && s.count() > 0) add.add(s);
                }
                if (add.isEmpty()) return false;
                push(pl);
                editAt(L, f).shapes.addAll(add);
                return true;
            }
            case "fillArea": { // cubo: quita los rellenos que la zona reemplaza y pone el relleno nuevo, en un paso
                Key k = shown(L, f);
                Shape ns = Shape.from(m.getJSONObject("s"));
                if (k == null || ns.count() == 0) return false;
                ArrayList<Integer> rm = indices(m.optJSONArray("rm") == null ? new JSONArray() : m.optJSONArray("rm"), k.shapes.size());
                push(pl);
                k = editAt(L, f);
                Collections.sort(rm, Collections.reverseOrder());
                for (int idx : rm) k.shapes.remove(idx);
                int at = clamp(m.optInt("at", 0), 0, k.shapes.size());
                k.shapes.add(at, ns);
                return true;
            }
            case "replace": { // borrador: cada figura tocada se cambia por lo que queda de ella (puede ser nada)
                Key k = shown(L, f);
                JSONArray rep = m.optJSONArray("rep");
                if (k == null || rep == null || rep.length() == 0) return false;
                ArrayList<int[]> order = new ArrayList<>();
                for (int i = 0; i < rep.length(); i++) {
                    JSONObject e = rep.optJSONObject(i);
                    if (e != null && e.optInt("i", -1) >= 0 && e.optInt("i") < k.shapes.size()) order.add(new int[]{e.optInt("i"), i});
                }
                if (order.isEmpty()) return false;
                push(pl);
                k = editAt(L, f);
                Collections.sort(order, (x, y) -> y[0] - x[0]);
                for (int[] o : order) {
                    JSONArray ss = rep.getJSONObject(o[1]).optJSONArray("ss");
                    k.shapes.remove(o[0]);
                    if (ss != null) for (int j = ss.length() - 1; j >= 0; j--) {
                        Shape ns = Shape.from(ss.getJSONObject(j));
                        if (ns.count() > 0) k.shapes.add(o[0], ns);
                    }
                }
                return true;
            }
            case "set": {
                Key k = shown(L, f);
                JSONArray is = m.optJSONArray("is"), ss = m.optJSONArray("ss");
                if (k == null || is == null || ss == null) return false;
                push(pl);
                // si el clave se crea ahora (en medio de una interpolación), los símbolos siguen su ciclo donde iban
                int adv = L.keys.containsKey(f) || f >= L.len ? 0 : f - L.keys.floorKey(f);
                k = editAt(L, f);
                for (int i = 0; i < is.length() && i < ss.length(); i++) {
                    int idx = is.optInt(i, -1);
                    JSONObject so = ss.optJSONObject(i);
                    if (idx < 0 || idx >= k.shapes.size() || so == null) continue;
                    Shape ns = Shape.from(so);
                    if (adv > 0 && ns.isInst() && ns.loop != 2) ns.first += adv;
                    k.shapes.set(idx, ns);
                }
                return true;
            }
            case "del": {
                Key k = shown(L, f);
                JSONArray is = m.optJSONArray("is");
                if (k == null || is == null || is.length() == 0) return false;
                ArrayList<Integer> list = indices(is, k.shapes.size());
                if (list.isEmpty()) return false;
                push(pl);
                k = editAt(L, f);
                Collections.sort(list, Collections.reverseOrder());
                for (int idx : list) k.shapes.remove(idx);
                return true;
            }
            case "breakApart": { // separar: cada instancia elegida se cambia por el dibujo que muestra en ese fotograma
                Key k = shown(L, f);
                JSONArray is = m.optJSONArray("is");
                if (k == null || is == null) return false;
                ArrayList<Integer> list = indices(is, k.shapes.size());
                for (int i = list.size() - 1; i >= 0; i--) if (!k.shapes.get(list.get(i)).isInst()) list.remove(i);
                if (list.isEmpty()) return false;
                push(-1);
                k = editAt(L, f);
                int elapsed = f - L.keys.floorKey(f);
                Collections.sort(list, Collections.reverseOrder());
                for (int idx : list) {
                    Shape inst = k.shapes.remove(idx);
                    ArrayList<Shape> flat = new ArrayList<>();
                    flatten(inst, elapsed, flat, 0);
                    k.shapes.addAll(idx, flat);
                }
                return true;
            }
            case "toSym": { // convertir lo elegido en símbolo gráfico: queda una instancia en su lugar
                Key k = shown(L, f);
                JSONArray is = m.optJSONArray("is");
                String id = m.optString("id");
                if (k == null || is == null || id.isEmpty() || symbol(id) != null) return false;
                ArrayList<Integer> list = indices(is, k.shapes.size());
                if (list.isEmpty()) return false;
                push(-1);
                k = editAt(L, f);
                Collections.sort(list);
                float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
                for (int idx : list) {
                    Shape sh = k.shapes.get(idx);
                    int cnt = sh.isInst() ? 1 : sh.count() * 3;
                    for (int j = 0; j < cnt; j++) {
                        float[] q = {sh.n[j * 2], sh.n[j * 2 + 1]};
                        if (sh.m != null) Render.objMatrix(sh).mapPoints(q);
                        float x = q[0], y = q[1];
                        x0 = Math.min(x0, x); y0 = Math.min(y0, y); x1 = Math.max(x1, x); y1 = Math.max(y1, y);
                    }
                }
                float cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
                Symbol Y = new Symbol();
                Y.id = id;
                Y.name = m.optString("name", "");
                if (Y.name.isEmpty()) Y.name = "Símbolo " + symSeq;
                symSeq++;
                Layer SL = new Layer();
                SL.name = "Capa 1";
                Key k0 = new Key();
                for (int idx : list) { Shape sh = k.shapes.get(idx).copy(); sh.translate(-cx, -cy); k0.shapes.add(sh); }
                SL.keys.put(0, k0);
                Y.layers.add(SL);
                for (int i = list.size() - 1; i >= 0; i--) k.shapes.remove((int) list.get(i));
                Shape inst = new Shape();
                inst.sym = id;
                inst.n = new float[]{cx, cy, cx, cy, cx, cy};
                inst.stroke = 0; inst.width = 0;
                k.shapes.add(Math.min(list.get(0), k.shapes.size()), inst);
                symbols.add(Y);
                return true;
            }
            case "order": { // al frente / atrás / subir o bajar un lugar
                Key k = shown(L, f);
                JSONArray is = m.optJSONArray("is");
                if (k == null || is == null) return false;
                ArrayList<Integer> list = indices(is, k.shapes.size());
                int[] perm = reorder(k.shapes.size(), list, m.optString("to"));
                if (perm == null) return false;
                push(pl);
                k = editAt(L, f);
                if (k.shapes.size() != perm.length) return true;
                ArrayList<Shape> old = new ArrayList<>(k.shapes);
                for (int i = 0; i < perm.length; i++) k.shapes.set(i, old.get(perm[i]));
                return true;
            }
        }
        return false;
    }

    /**
     * El dibujo que muestra una instancia (en el fotograma que le toca), pasado a formas sueltas en las coordenadas
     * del clave donde está: se aplica la pose de cada capa del símbolo y su alfa. Los símbolos dentro quedan como
     * instancias (con su posición, giro y escala).
     */
    private void flatten(Shape inst, int elapsed, List<Shape> out, int depth) {
        Symbol Y = symbol(inst.sym);
        if (Y == null || depth > 8) return;
        int sf = symFrame(inst, elapsed, length(Y.layers));
        for (int i = Y.layers.size() - 1; i >= 0; i--) {   // de la capa de abajo a la de arriba
            Layer SL = Y.layers.get(i);
            if (SL.audio || !SL.vis) continue;
            Pose p = pose(SL, sf);
            if (p == null) continue;
            android.graphics.Matrix full = Render.matrix(p, null);
            full.postTranslate(inst.n[0], inst.n[1]);
            if (inst.m != null) full.postConcat(Render.objMatrix(inst));
            for (Shape s0 : p.key.shapes) {
                Shape s = s0.copy();
                s.transform(full);
                // los efectos de la capa de adentro pasan a cada objeto, salvo que tenga el suyo
                if (s.glowC == 0) s.copyGlow(SL.fx);
                if (s.shadC == 0) s.copyShadow(SL.fx);
                if (s.isInst()) { // queda como símbolo, con su paso y su lugar
                    if (s.loop != 2) s.first += sf - p.keyFrame;
                } else if (p.alpha < 1) { s.stroke = mulAlpha(s.stroke, p.alpha); s.fill = mulAlpha(s.fill, p.alpha); }
                out.add(s);
            }
        }
    }

    private static int mulAlpha(int c, float a) {
        if (c == 0) return 0;
        int al = Math.round((c >>> 24) * a);
        return (c & 0x00FFFFFF) | (al << 24);
    }

    // ---------------------------------------------------------------- copiar y pegar fotogramas
    static JSONObject keyJson(Key k) throws JSONException {
        JSONObject o = new JSONObject();
        JSONArray ss = new JSONArray();
        for (Shape s : k.shapes) ss.put(s.toJson());
        o.put("s", ss);
        k.toJson(o);
        return o;
    }

    static Key keyFrom(JSONObject o) {
        Key k = new Key();
        k.fromJson(o);
        JSONArray ss = o.optJSONArray("s");
        if (ss != null) for (int j = 0; j < ss.length(); j++) {
            JSONObject so = ss.optJSONObject(j);
            if (so != null) k.shapes.add(Shape.from(so));
        }
        return k;
    }

    private static void putFrames(Layer L, int f, int n, JSONArray ks) throws JSONException {
        keepAt(L, f + n);
        if (f + n > L.len) L.len = f + n;
        for (int g = f; g < f + n; g++) L.keys.remove(g);
        for (int i = 0; i < ks.length(); i++) {
            JSONObject e = ks.getJSONObject(i);
            int o = e.optInt("o", -1);
            if (o < 0 || o >= n) continue;
            L.keys.put(f + o, keyFrom(e.getJSONObject("k")));
        }
        if (!L.keys.containsKey(f)) L.keys.put(f, new Key());
        if (!L.keys.containsKey(0)) L.keys.put(0, new Key());
    }

    /** Vacía los fotogramas f a end-1: un clave vacío en f, y en end sigue lo que ya se veía ahí. */
    private static void emptyFrames(Layer L, int f, int end) {
        keepAt(L, end);
        Key blank = new Key();
        Integer before = L.keys.lowerKey(f);
        if (before != null && L.keys.get(before).tween) { // lo que venía moviéndose llega hasta aquí igual que antes
            Pose ps = pose(L, f);
            if (ps != null) poseInto(ps, blank);
        }
        L.keys.subMap(f, end).clear();
        L.keys.put(f, blank);
    }

    /** Quita los fotogramas f a end-1 y corre lo que sigue; en end sigue lo que ya se veía ahí. */
    private static void cutFrames(Layer L, int f, int end) {
        if (!L.keys.subMap(f, end).isEmpty()) keepAt(L, end);
        L.keys.subMap(f, end).clear();
        shift(L, end, f - end);
        L.len = Math.max(1, L.len - (end - f));
        if (!L.keys.containsKey(0)) L.keys.put(0, new Key());
    }

    /** Copiar fotogramas de varias capas (l a l2): {n, rows:[{n, keys}]}, una fila por capa de dibujo; null si no hay nada. */
    public static JSONObject copyRows(List<Layer> T, int l, int l2, int f, int n) {
        JSONArray rows = new JSONArray();
        int max = 0;
        try {
            for (int i = l; i <= l2 && i < T.size(); i++) {
                if (T.get(i).audio) continue;
                JSONObject r = copyFrames(T.get(i), f, n);
                rows.put(r == null ? new JSONObject() : r); // la capa terminaba antes: fila vacía, para no correr las demás
                if (r != null) max = Math.max(max, r.optInt("n"));
            }
            if (max == 0) return null;
            if (rows.length() == 1) return rows.getJSONObject(0);
            return new JSONObject().put("n", max).put("rows", rows);
        } catch (JSONException e) { return null; }
    }

    /**
     * Copiar fotogramas (como en Flash): n fotogramas desde f de la capa. El primero se copia tal como se ve (con
     * lo interpolado), los claves de dentro tal cual. Devuelve {n, keys:[{o, k}]} o null si no hay nada.
     */
    public static JSONObject copyFrames(Layer L, int f, int n) {
        if (L == null || L.audio || f >= L.len) return null;
        n = Math.max(1, Math.min(n, L.len - f));
        try {
            JSONObject c = new JSONObject();
            c.put("n", n);
            JSONArray ks = new JSONArray();
            Key first = L.keys.get(f);
            if (first == null) {
                Pose ps = pose(L, f);
                if (ps == null) return null;
                first = ps.key.copy();
                poseInto(ps, first);
                advance(first, f - ps.keyFrame);
                Key A = L.keys.floorEntry(f).getValue();
                first.tween = A.tween; first.ease = A.ease.clone(); first.spin = 0;
            }
            // si la interpolación sigue después del tramo copiado, al pegar no tiene adónde llegar
            for (int o = 0; o < n; o++) {
                Key k = o == 0 ? first : L.keys.get(f + o);
                if (k == null) continue;
                Key kk = k.copy();
                if (kk.tween && L.keys.higherKey(f + o) != null && L.keys.higherKey(f + o) >= f + n) kk.tween = false;
                JSONObject e = new JSONObject();
                e.put("o", o);
                e.put("k", keyJson(kk));
                ks.put(e);
            }
            c.put("keys", ks);
            return c;
        } catch (JSONException e) { return null; }
    }

    // ---------------------------------------------------------------- dividir una escena en dos
    /** La escena termina antes de f: se borra lo de f en adelante (las interpolaciones cortadas quedan con un
     *  clave en f-1 con lo que se veía, así el final no cambia). Los sonidos se cortan en ese punto. */
    void trimEnd(int f) {
        int ms = (int) ((long) f * 1000 / fps);
        for (Layer L : layers) {
            if (L.audio) {
                for (int i = L.clips.size() - 1; i >= 0; i--) {
                    Clip c = L.clips.get(i);
                    if (c.at >= ms) L.clips.remove(i);
                    else if (c.end() > ms) { Clip n = c.copy(); n.len = ms - c.at; L.clips.set(i, n); }
                }
                continue;
            }
            if (f - 1 < L.len) {
                Pose ps = pose(L, f - 1);
                if (ps != null && ps.tweening) keepAt(L, f - 1);
            }
            while (!L.keys.isEmpty() && L.keys.lastKey() >= f) L.keys.remove(L.keys.lastKey());
            if (L.keys.isEmpty()) L.keys.put(0, new Key());
            L.len = Math.max(1, Math.min(L.len, f));
            Key last = L.keys.lastEntry().getValue();
            last.tween = false; // ya no tiene a qué clave llegar
        }
    }

    /** La escena empieza en f: lo de antes se borra y todo se corre al fotograma 1 (en f queda un clave con lo
     *  que se veía ahí). Los sonidos que ya iban sonando siguen desde ese punto. */
    void dropBefore(int f) {
        if (f <= 0) return;
        int ms = (int) ((long) f * 1000 / fps);
        for (Layer L : layers) {
            if (L.audio) {
                for (int i = L.clips.size() - 1; i >= 0; i--) {
                    Clip c = L.clips.get(i).copy();
                    if (c.end() <= ms) { L.clips.remove(i); continue; }
                    if (c.at < ms) { int d = ms - c.at; c.in += d; c.len -= d; c.at = 0; }
                    else c.at -= ms;
                    L.clips.set(i, c);
                }
                continue;
            }
            if (L.len <= f) { L.keys.clear(); L.keys.put(0, new Key()); L.len = 1; continue; }
            keepAt(L, f);
            TreeMap<Integer, Key> nk = new TreeMap<>();
            for (Map.Entry<Integer, Key> e : L.keys.entrySet()) if (e.getKey() >= f) nk.put(e.getKey() - f, e.getValue());
            L.keys.clear();
            L.keys.putAll(nk);
            if (!L.keys.containsKey(0)) L.keys.put(0, new Key());
            L.len = L.len - f;
        }
        version++;
    }

    /** Clave en g con lo que se ve ahí (si no lo hay), para que lo de después de un pegado no cambie. */
    private static void keepAt(Layer L, int g) {
        if (g >= L.len || L.keys.containsKey(g)) return;
        Pose ps = pose(L, g);
        if (ps == null) return;
        Key k = ps.key.copy();
        poseInto(ps, k);
        advance(k, g - ps.keyFrame);
        Key A = L.keys.floorEntry(g).getValue();
        k.tween = A.tween; k.ease = A.ease.clone(); k.spin = 0;
        L.keys.put(g, k);
    }

    /** Las instancias de un clave copiado "más adelante" siguen su animación donde iba (no vuelven a empezar). */
    private static void advance(Key k, int frames) {
        if (frames <= 0) return;
        for (Shape sh : k.shapes) if (sh.isInst() && sh.loop != 2) sh.first += frames;
    }

    private static void poseInto(Pose p, Key k) {
        k.tx = p.tx; k.ty = p.ty; k.sx = p.sx; k.sy = p.sy; k.rot = p.rot; k.alpha = p.alpha; k.px = p.px; k.py = p.py;
    }

    /**
     * Nuevo orden (de atrás hacia adelante) al mover los elementos sel: "front" / "back" = hasta adelante / hasta
     * atrás; "up" / "down" = un lugar (como Avanzar / Retroceder de Flash). perm[i] = índice viejo que queda en i.
     * null si no cambia nada.
     */
    static int[] reorder(int size, List<Integer> sel, String to) {
        if (sel == null || sel.isEmpty() || size <= 0) return null;
        boolean[] on = new boolean[size];
        for (int i : sel) if (i >= 0 && i < size) on[i] = true;
        ArrayList<Integer> o = new ArrayList<>();
        for (int i = 0; i < size; i++) o.add(i);
        if ("up".equals(to) || "down".equals(to)) {
            boolean up = "up".equals(to);
            if (up) { for (int i = size - 2; i >= 0; i--) if (on[o.get(i)] && !on[o.get(i + 1)]) Collections.swap(o, i, i + 1); }
            else { for (int i = 1; i < size; i++) if (on[o.get(i)] && !on[o.get(i - 1)]) Collections.swap(o, i, i - 1); }
        } else {
            ArrayList<Integer> a = new ArrayList<>(), b = new ArrayList<>();
            for (int i = 0; i < size; i++) (on[i] ? a : b).add(i);
            o.clear();
            if ("back".equals(to)) { o.addAll(a); o.addAll(b); } else { o.addAll(b); o.addAll(a); }
        }
        int[] perm = new int[size];
        boolean same = true;
        for (int i = 0; i < size; i++) { perm[i] = o.get(i); if (perm[i] != i) same = false; }
        return same ? null : perm;
    }

    private static ArrayList<Integer> indices(JSONArray is, int size) {
        ArrayList<Integer> list = new ArrayList<>();
        for (int i = 0; i < is.length(); i++) {
            int idx = is.optInt(i, -1);
            if (idx >= 0 && idx < size && !list.contains(idx)) list.add(idx);
        }
        return list;
    }

    /** Clave donde se dibuja en f: si la capa ya terminó, crea un clave vacío ahí (como en Flash). */
    private static Key editKey(Layer L, int f) {
        if (f >= L.len) {
            Key k = new Key();
            L.keys.put(f, k);
            L.len = f + 1;
            return k;
        }
        return L.keys.floorEntry(f).getValue();
    }

    /** Corre en d los claves desde el fotograma "from". */
    private static void shift(Layer L, int from, int d) {
        TreeMap<Integer, Key> tail = new TreeMap<>(L.keys.tailMap(from, true));
        for (Integer k : tail.keySet()) L.keys.remove(k);
        for (Map.Entry<Integer, Key> e : tail.entrySet()) {
            int nk = e.getKey() + d;
            if (nk >= 0) L.keys.put(nk, e.getValue());
        }
    }

    static int clamp(int v, int a, int b) { return Math.max(a, Math.min(b, v)); }
}
