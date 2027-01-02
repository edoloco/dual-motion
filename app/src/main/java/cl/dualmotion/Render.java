package cl.dualmotion;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Region;

import java.util.ArrayList;
import java.util.HashSet;

/** Dibuja formas y fotogramas; también prueba toques sobre formas y suaviza trazos a mano alzada. */
public final class Render {
    private Render() { }

    /** Pinceles por hilo: la pantalla y la exportación a video dibujan al mismo tiempo. */
    private static final class Tools {
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Matrix m = new Matrix();
        /** Documento que se está dibujando (para encontrar los símbolos), cuánto lleva el clave actual y
         *  la profundidad de símbolos dentro de símbolos. */
        MDoc doc;
        int elapsed, depth;
        /** Instancia que no se dibuja (la que se está editando en el lugar). */
        MDoc.Shape skip;
        /** Silueta (para sombra y resplandor): todo de este color opaco y desenfocado; 0 = dibujo normal. */
        int sil;
        /** Silueta de la capa para su sombra (1) o su resplandor (2): sin los objetos que tienen el suyo; 0 = todos. */
        int own;
        final Paint cutP = new Paint();
        final Paint silF = new Paint(Paint.ANTI_ALIAS_FLAG), silS = new Paint(Paint.ANTI_ALIAS_FLAG),
                silB = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        final RectF fxR = new RectF();
        Tools() {
            fill.setStyle(Paint.Style.FILL);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            silF.setStyle(Paint.Style.FILL);
            silS.setStyle(Paint.Style.STROKE);
            silS.setStrokeCap(Paint.Cap.ROUND);
            silS.setStrokeJoin(Paint.Join.ROUND);
            cutP.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT));
        }
    }
    private static final ThreadLocal<Tools> TOOLS = new ThreadLocal<Tools>() {
        @Override protected Tools initialValue() { return new Tools(); }
    };
    /** Documento con que se dibuja en este hilo (los símbolos se buscan ahí). */
    public static void use(MDoc d) { TOOLS.get().doc = d; }

    /** Cuántos fotogramas lleva el clave actual (para tocar o medir instancias fuera del dibujo). */
    public static void at(int elapsed) { TOOLS.get().elapsed = elapsed; }

    public static void skip(MDoc.Shape s) { TOOLS.get().skip = s; }

    public static Path path(MDoc.Shape s) {
        if (s.path != null) return s.path;
        Path p = new Path();
        int c = s.count();
        if (s.sub == null) contour(p, s.n, 0, c, s.closed);
        else { // relleno con huecos: varios contornos, se rellena par-impar
            p.setFillType(Path.FillType.EVEN_ODD);
            int a = 0;
            for (int i = 0; i <= s.sub.length; i++) {
                int b = i < s.sub.length ? s.sub[i] : c;
                if (b > a) contour(p, s.n, a, b, s.closed);
                a = b;
            }
        }
        s.path = p;
        return p;
    }

    /** Un contorno con los nodos [from, to). */
    private static void contour(Path p, float[] n, int from, int to, boolean closed) {
        int c = to - from;
        if (c <= 0) return;
        int o = from * 6;
        p.moveTo(n[o], n[o + 1]);
        if (c == 1) p.lineTo(n[o] + 0.01f, n[o + 1]);
        for (int i = from + 1; i < to; i++) {
            int a = (i - 1) * 6, b = i * 6;
            p.cubicTo(n[a + 4], n[a + 5], n[b + 2], n[b + 3], n[b], n[b + 1]);
        }
        if (closed && c > 2) {
            int a = (to - 1) * 6;
            p.cubicTo(n[a + 4], n[a + 5], n[o + 2], n[o + 3], n[o], n[o + 1]);
            p.close();
        }
    }

    /** Giro y escala propios de un objeto (Shape.m), alrededor de su punto n[0], n[1]. Identidad si no tiene. */
    public static Matrix objMatrix(MDoc.Shape s) {
        Matrix o = new Matrix();
        if (s.m == null || s.n.length < 2) return o;
        float x = s.n[0], y = s.n[1], a = s.m[0], b = s.m[1], c = s.m[2], d = s.m[3];
        o.setValues(new float[]{a, c, x - a * x - c * y, b, d, y - b * x - d * y, 0, 0, 1});
        return o;
    }

    private static float objScale(MDoc.Shape s) {
        return Math.max(0.01f, (float) (Math.hypot(s.m[0], s.m[1]) + Math.hypot(s.m[2], s.m[3])) / 2);
    }

    /** Rectángulo derecho que ocupa la forma en el clave, con su giro y escala propios. */
    public static RectF bounds(MDoc.Shape s) {
        if (s.m == null) return rawBounds(s);
        RectF r = new RectF();
        objMatrix(s).mapRect(r, rawBounds(s));
        return r;
    }

    /** Lo mismo antes de su giro y escala propios. */
    public static RectF rawBounds(MDoc.Shape s) {
        if (s.isInst()) { RectF r = new RectF(); instBounds(s, TOOLS.get().elapsed, r); return r; }
        if (s.isImg()) return imgRect(s, new RectF());
        if (s.isText()) { if (s.bounds == null) s.bounds = textRect(s, new RectF()); return s.bounds; }
        if (s.bounds != null) return s.bounds;
        RectF r = new RectF();
        path(s).computeBounds(r, true);
        float e = s.stroke != 0 ? s.width / 2 : 0;
        r.inset(-e, -e);
        s.bounds = r;
        return r;
    }

    /** Rectángulo derecho (sin girar) que ocupa la forma después de aplicarle m, ajustado a su contorno. */
    public static RectF boundsIn(MDoc.Shape s, Matrix m) {
        RectF r = new RectF();
        if (s.isObj() || s.isText()) {
            Matrix o = objMatrix(s);
            o.postConcat(m);
            o.mapRect(r, rawBounds(s));
            return r;
        }
        Path q = new Path();
        path(s).transform(m, q);
        q.computeBounds(r, true);
        if (s.stroke != 0) { // medio grosor del trazo, también girado y escalado
            float[] v = new float[9];
            m.getValues(v);
            r.inset(-s.width / 2 * (float) Math.hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_X]),
                    -s.width / 2 * (float) Math.hypot(v[Matrix.MSKEW_Y], v[Matrix.MSCALE_Y]));
        }
        return r;
    }

    /**
     * Dibuja una forma. tint != 0: todo de ese color (papel cebolla); outline != 0: solo contorno fino
     * (modo contorno de la capa).
     */
    public static void shape(Canvas c, MDoc.Shape s, int tint, int outline, float hair) {
        Tools t = TOOLS.get();
        if (t.own != 0) { // solo cuenta lo que está directo en la capa; adentro de un símbolo va todo
            int own = t.own;
            if ((own == 1 ? s.shadC : s.glowC) != 0) return;
            t.own = 0;
            try { shape(c, s, tint, outline, hair); } finally { t.own = own; }
            return;
        }
        if (s.hasFx() && tint == 0 && outline == 0 && t.sil == 0 && s != t.skip) effects(c, s, hair);
        if (s.m != null && s != t.skip) { // objeto girado o escalado por su cuenta
            int save = c.save();
            c.concat(objMatrix(s));
            object(c, s, tint, outline, hair / objScale(s));
            c.restoreToCount(save);
            return;
        }
        if (s.isObj()) { object(c, s, tint, outline, hair); return; }
        Path p = path(s);
        if (t.sil != 0) { // silueta: relleno y trazo del mismo color, con el desenfoque puesto
            if (s.fill != 0 && s.closed) c.drawPath(p, t.silF);
            if (s.stroke != 0 && s.width > 0) { t.silS.setStrokeWidth(s.width); c.drawPath(p, t.silS); }
            return;
        }
        Paint fillP = t.fill, strokeP = t.stroke;
        if (outline != 0) {
            strokeP.setColor(outline);
            strokeP.setStrokeWidth(hair);
            c.drawPath(p, strokeP);
            return;
        }
        if (s.fill != 0 && s.closed) {
            fillP.setColor(tint != 0 ? withAlpha(tint, Math.min(0x55, tint >>> 24)) : s.fill);
            c.drawPath(p, fillP);
        }
        if (s.stroke != 0 && s.width > 0) {
            strokeP.setColor(tint != 0 ? tint : s.stroke);
            strokeP.setStrokeWidth(s.width);
            c.drawPath(p, strokeP);
        }
    }

    private static void object(Canvas c, MDoc.Shape s, int tint, int outline, float hair) {
        if (s.isInst()) instance(c, s, tint, outline, hair);
        else if (s.isImg()) image(c, s, tint, outline, hair);
        else text(c, s, tint, outline, hair);
    }

    // ---------------------------------------------------------------- efectos: sombra y resplandor
    /**
     * Sombra paralela y resplandor exterior (como en Photoshop): se dibuja la silueta del objeto entero (una forma,
     * un símbolo con todo lo de adentro o una imagen según su transparencia) de un color, desenfocada, en una capa
     * aparte con la opacidad del efecto. La sombra va corrida según el ángulo de la luz; el resplandor queda solo
     * por fuera (BlurMaskFilter OUTER).
     */
    private static void effects(Canvas c, MDoc.Shape s, float hair) {
        Tools t = TOOLS.get();
        RectF b = t.fxR;
        b.set(bounds(s));
        if (b.isEmpty()) return;
        if (s.shadC != 0 && (s.shadC >>> 24) > 0) {
            double a = Math.toRadians(s.shadA);
            float dx = (float) (-Math.cos(a) * s.shadD), dy = (float) (Math.sin(a) * s.shadD);
            float pad = s.shadS * 3 + 2;
            int save = c.saveLayerAlpha(b.left + dx - pad, b.top + dy - pad, b.right + dx + pad, b.bottom + dy + pad,
                    s.shadC >>> 24);
            c.translate(dx, dy);
            silhouette(c, s, s.shadC | 0xFF000000, s.shadS, android.graphics.BlurMaskFilter.Blur.NORMAL, hair);
            c.restoreToCount(save);
        }
        b.set(bounds(s));
        if (s.glowC != 0 && (s.glowC >>> 24) > 0) {
            float pad = s.glowS * 3 + 2;
            int passes = Math.max(1, (int) Math.ceil(s.glowI));
            int alpha = Math.round((s.glowC >>> 24) * Math.min(1f, s.glowI / passes * (passes > 1 ? 1.2f : 1f)));
            int save = c.saveLayerAlpha(b.left - pad, b.top - pad, b.right + pad, b.bottom + pad, Math.min(255, alpha));
            for (int i = 0; i < passes; i++)
                silhouette(c, s, s.glowC | 0xFF000000, s.glowS, android.graphics.BlurMaskFilter.Blur.OUTER, hair);
            c.restoreToCount(save);
        }
    }

    private static void silhouette(Canvas c, MDoc.Shape s, int color, float blur,
                                   android.graphics.BlurMaskFilter.Blur kind, float hair) {
        Tools t = TOOLS.get();
        android.graphics.MaskFilter mf = blur > 0.3f ? new android.graphics.BlurMaskFilter(blur, kind) : null;
        t.silF.setColor(color); t.silS.setColor(color); t.silB.setColor(color);
        t.silF.setMaskFilter(mf); t.silS.setMaskFilter(mf); t.silB.setMaskFilter(mf);
        t.sil = color;
        try { shape(c, s, 0, 0, hair); } finally { t.sil = 0; }
    }

    /** Lo que se dibuja en una capa, en las coordenadas de la escena (o del símbolo) donde está la capa. */
    interface Art { void draw(Canvas c); }

    /**
     * Sombra y resplandor de una capa, debajo de todo lo que tiene. Se toma la silueta de la capa entera, se desenfoca
     * de una vez y se pinta: donde las figuras se tocan o se enciman no se acumula, y el tamaño, la distancia y el
     * ángulo de la luz son los mismos para todas aunque el clave esté girado o estirado. Un objeto con efecto propio
     * usa el suyo. b = lo que ocupa el dibujo (null = no se sabe, vale todo lo que se ve).
     */
    static void under(Canvas c, MDoc.Fx fx, RectF b, Art art) {
        Matrix m = canvasMatrix(c), inv = new Matrix();
        if (!m.invert(inv)) return;
        RectF view = new RectF(0, 0, c.getWidth(), c.getHeight());
        inv.mapRect(view);
        float[] v = new float[9];
        m.getValues(v);
        float k = (float) Math.sqrt(Math.abs(v[Matrix.MSCALE_X] * v[Matrix.MSCALE_Y] - v[Matrix.MSKEW_X] * v[Matrix.MSKEW_Y]));
        if ((fx.shadC >>> 24) > 0) {
            double a = Math.toRadians(fx.shadA);
            float dx = (float) (-Math.cos(a) * fx.shadD), dy = (float) (Math.sin(a) * fx.shadD);
            layerFx(c, fx.shadC, fx.shadS, dx, dy, 1, fx.shadC >>> 24, view, b, k, art);
        }
        if ((fx.glowC >>> 24) > 0) {
            int passes = Math.max(1, (int) Math.ceil(fx.glowI)); // igual que en un objeto
            int alpha = Math.round((fx.glowC >>> 24) * Math.min(1f, fx.glowI / passes * (passes > 1 ? 1.2f : 1f)));
            layerFx(c, fx.glowC, fx.glowS, 0, 0, -passes, Math.min(255, alpha), view, b, k, art);
        }
    }

    @SuppressWarnings("deprecation")
    private static Matrix canvasMatrix(Canvas c) { return c.getMatrix(); }

    /** Un efecto de la capa; passes < 0 = resplandor: esas pasadas y sin lo que queda debajo del dibujo. */
    private static void layerFx(Canvas c, int color, float blur, float dx, float dy, int passes, int alpha, RectF view,
                                RectF b, float k, Art art) {
        boolean glow = passes < 0;
        float pad = blur * 3 + 2;
        RectF src = new RectF(view); // la parte del dibujo cuyo efecto alcanza a verse
        src.offset(-dx, -dy);
        src.inset(-pad, -pad);
        if (b != null && !src.intersect(b.left - 1, b.top - 1, b.right + 1, b.bottom + 1)) return;
        if (src.isEmpty()) return;
        int solid = color | 0xFF000000, own = glow ? 2 : 1;
        android.graphics.Bitmap soft = null;
        RectF to = null;
        if (blur > 0.3f) {
            // mientras más difuso, menos píxeles hacen falta: se ve igual y cuesta mucho menos
            float r = Math.min(k, 10 / blur);
            r = Math.max(1e-4f, Math.min(r, 2000 / Math.max(src.width(), src.height())));
            int w = Math.max(1, (int) Math.ceil(src.width() * r)), h = Math.max(1, (int) Math.ceil(src.height() * r));
            android.graphics.Bitmap flat = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            Canvas q = new Canvas(flat);
            q.scale(r, r);
            q.translate(-src.left, -src.top);
            flatten(q, solid, own, art);
            Paint p = new Paint();
            p.setMaskFilter(new android.graphics.BlurMaskFilter(blur * r, android.graphics.BlurMaskFilter.Blur.NORMAL));
            int[] off = new int[2];
            soft = flat.extractAlpha(p, off);
            flat.recycle();
            if (soft == null) return;
            to = new RectF(off[0], off[1], off[0] + soft.getWidth(), off[1] + soft.getHeight());
            to.set(src.left + to.left / r, src.top + to.top / r, src.left + to.right / r, src.top + to.bottom / r);
        }
        RectF area = new RectF(src);
        area.inset(-pad, -pad);
        area.offset(dx, dy);
        if (!area.intersect(view)) return;
        int save = c.saveLayerAlpha(area.left, area.top, area.right, area.bottom, alpha);
        c.translate(dx, dy);
        if (soft == null) flatten(c, solid, own, art);
        else {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            p.setColor(solid);
            for (int i = Math.abs(passes); i > 0; i--) c.drawBitmap(soft, null, to, p);
        }
        if (glow) { // solo por fuera: a través de un color transparente no se ve el resplandor
            int in = c.saveLayer(area.left, area.top, area.right, area.bottom, TOOLS.get().cutP);
            flatten(c, solid, own, art);
            c.restoreToCount(in);
        }
        c.restoreToCount(save);
    }

    /** El dibujo de la capa como silueta pareja de un color, sin desenfocar. */
    private static void flatten(Canvas c, int color, int own, Art art) {
        Tools t = TOOLS.get();
        t.silF.setColor(color); t.silS.setColor(color); t.silB.setColor(color);
        t.silF.setMaskFilter(null); t.silS.setMaskFilter(null); t.silB.setMaskFilter(null);
        t.sil = color; t.own = own;
        try { art.draw(c); } finally { t.sil = 0; t.own = 0; }
    }

    /** Hay que dibujar el resplandor o la sombra de la capa (no en contorno, papel cebolla ni dentro de otra silueta). */
    static boolean layerFxOn(MDoc.Layer L, int tint, int outline) {
        return L.fx.hasFx() && tint == 0 && outline == 0 && TOOLS.get().sil == 0;
    }

    /** Solo la transparencia de una imagen (para su silueta), guardada por imagen. */
    private static final java.util.WeakHashMap<android.graphics.Bitmap, android.graphics.Bitmap> alphas = new java.util.WeakHashMap<>();

    private static android.graphics.Bitmap alphaOf(android.graphics.Bitmap b) {
        synchronized (alphas) {
            android.graphics.Bitmap a = alphas.get(b);
            if (a == null) { a = b.extractAlpha(); alphas.put(b, a); }
            return a;
        }
    }

    public static void key(Canvas c, MDoc.Key k, int tint, int outline, float hair) {
        if (k == null) return;
        for (MDoc.Shape s : k.shapes) shape(c, s, tint, outline, hair);
    }

    /** Matriz de la pose: escala y giro alrededor de (px, py), luego traslado. */
    public static Matrix matrix(MDoc.Pose p, Matrix out) {
        if (out == null) out = new Matrix();
        out.reset();
        out.postTranslate(-p.px, -p.py);
        out.postScale(p.sx, p.sy);
        out.postRotate(p.rot);
        out.postTranslate(p.px + p.tx, p.py + p.ty);
        return out;
    }


    /** Dibuja la capa en el fotograma f con su transformación y alfa (interpolados si corresponde). */
    public static void layer(Canvas c, MDoc.Layer L, int f, int tint, int outline, float hair) {
        MDoc.Pose p = MDoc.pose(L, f);
        if (p != null) layer(c, L, p, tint, outline, hair);
    }

    /** La capa con la pose p: primero su resplandor y su sombra, encima el dibujo; el alfa vale para el conjunto. */
    public static void layer(Canvas c, MDoc.Layer L, final MDoc.Pose p, int tint, int outline, final float hair) {
        if (!layerFxOn(L, tint, outline)) { pose(c, p, tint, outline, hair); return; }
        if (p.key.shapes.isEmpty() || p.alpha <= 0) return;
        int save = p.alpha < 1 ? c.saveLayerAlpha(null, Math.round(p.alpha * 255)) : c.save();
        Tools t = TOOLS.get();
        int was = t.elapsed;
        t.elapsed = p.frame - p.keyFrame;
        RectF all = null, r = new RectF();
        Matrix m = matrix(p, null);
        for (MDoc.Shape s : p.key.shapes) {
            r.set(bounds(s));
            m.mapRect(r);
            if (all == null) all = new RectF(r);
            else { // a mano: union() se salta los rectángulos sin alto o sin ancho (una línea derecha)
                all.set(Math.min(all.left, r.left), Math.min(all.top, r.top), Math.max(all.right, r.right), Math.max(all.bottom, r.bottom));
            }
        }
        t.elapsed = was;
        under(c, L.fx, all, q -> pose(q, p, 1, 0, 0, hair));
        pose(c, p, 1, 0, 0, hair);
        c.restoreToCount(save);
    }

    public static void pose(Canvas c, MDoc.Pose p, int tint, int outline, float hair) { pose(c, p, p.alpha, tint, outline, hair); }

    private static void pose(Canvas c, MDoc.Pose p, float alpha, int tint, int outline, float hair) {
        if (p.key.shapes.isEmpty() || alpha <= 0) return;
        int save = alpha < 1 && outline == 0 ? c.saveLayerAlpha(null, Math.round(alpha * 255)) : c.save();
        c.concat(matrix(p, TOOLS.get().m));
        float sc = Math.max(0.01f, (Math.abs(p.sx) + Math.abs(p.sy)) / 2);
        Tools t = TOOLS.get();
        int was = t.elapsed;
        t.elapsed = p.frame - p.keyFrame;
        key(c, p.key, tint, outline, hair / sc);
        t.elapsed = was;
        c.restoreToCount(save);
    }

    // ---------------------------------------------------------------- imágenes
    /** Rectángulo de una imagen (n[0],n[1] – n[2],n[3], en cualquier orden). */
    public static RectF imgRect(MDoc.Shape s, RectF out) {
        out.set(Math.min(s.n[0], s.n[2]), Math.min(s.n[1], s.n[3]), Math.max(s.n[0], s.n[2]), Math.max(s.n[1], s.n[3]));
        return out;
    }

    private static final Paint imgP = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    private static void image(Canvas c, MDoc.Shape s, int tint, int outline, float hair) {
        Tools t = TOOLS.get();
        RectF r = imgRect(s, new RectF());
        if (outline != 0) { // modo contorno: solo el marco
            t.stroke.setColor(outline);
            t.stroke.setStrokeWidth(hair);
            c.drawRect(r, t.stroke);
            return;
        }
        android.graphics.Bitmap b = Images.get(t.doc, s.img);
        if (t.sil != 0) { // silueta de la imagen: su transparencia, de un color
            if (b != null) c.drawBitmap(alphaOf(b), null, r, t.silB);
            else c.drawRect(r, t.silF);
            return;
        }
        if (b == null) { // todavía cargando o llegando: un marco gris
            t.fill.setColor(tint != 0 ? withAlpha(tint, 0x22) : 0x22000000);
            c.drawRect(r, t.fill);
            t.stroke.setColor(tint != 0 ? tint : 0x55000000);
            t.stroke.setStrokeWidth(hair);
            c.drawRect(r, t.stroke);
            return;
        }
        synchronized (imgP) {
            imgP.setAlpha(tint != 0 ? 0x55 : 0xFF);
            c.drawBitmap(b, null, r, imgP);
        }
    }

    // ---------------------------------------------------------------- texto
    public static final String[] FONTS = {"Sin serifa", "Con serifa", "Máquina de escribir", "Manuscrita"};
    private static final String[] FAMILIES = {"sans-serif", "serif", "monospace", "casual"};
    private static final android.graphics.Typeface[][] faces = new android.graphics.Typeface[4][4];

    static android.graphics.Typeface typeface(int font, int style) {
        font = Math.max(0, Math.min(3, font)); style = Math.max(0, Math.min(3, style));
        synchronized (faces) {
            android.graphics.Typeface t = faces[font][style];
            if (t == null) {
                int st = (style & 1) != 0 && (style & 2) != 0 ? android.graphics.Typeface.BOLD_ITALIC
                        : (style & 1) != 0 ? android.graphics.Typeface.BOLD
                        : (style & 2) != 0 ? android.graphics.Typeface.ITALIC : android.graphics.Typeface.NORMAL;
                t = android.graphics.Typeface.create(FAMILIES[font], st);
                faces[font][style] = t;
            }
            return t;
        }
    }

    /** Deja la letra del texto puesta en el pincel (tipo, tamaño, negrita y cursiva aunque la letra no las traiga). */
    static Paint textPaint(MDoc.Shape s, Paint p) {
        android.graphics.Typeface t = typeface(s.tfont, s.tstyle);
        p.setTypeface(t);
        p.setTextSize(Math.max(1, s.tsize));
        int has = t == null ? 0 : t.getStyle();
        p.setFakeBoldText((s.tstyle & 1) != 0 && (has & android.graphics.Typeface.BOLD) == 0);
        p.setTextSkewX((s.tstyle & 2) != 0 && (has & android.graphics.Typeface.ITALIC) == 0 ? -0.22f : 0);
        p.setTextAlign(Paint.Align.LEFT);
        return p;
    }

    private static final Paint measureP = new Paint(Paint.ANTI_ALIAS_FLAG);

    static String[] lines(MDoc.Shape s) { return (s.txt == null ? "" : s.txt).split("\n", -1); }

    /** Rectángulo que ocupa el texto (desde su esquina n[0], n[1]). */
    public static RectF textRect(MDoc.Shape s, RectF out) {
        float w, h;
        synchronized (measureP) {
            textPaint(s, measureP);
            String[] ls = lines(s);
            w = 0;
            for (String l : ls) w = Math.max(w, measureP.measureText(l));
            Paint.FontMetrics fm = measureP.getFontMetrics();
            h = (fm.descent - fm.ascent) + (ls.length - 1) * measureP.getFontSpacing();
            if ((s.tstyle & 2) != 0) w += s.tsize * 0.2f; // la cursiva se sale un poco hacia la derecha
        }
        w = Math.max(w, s.tsize * 0.3f);
        float e = s.stroke != 0 ? s.width / 2 : 0;
        float x = s.n.length > 0 ? s.n[0] : 0, y = s.n.length > 1 ? s.n[1] : 0;
        out.set(x - e, y - e, x + w + e, y + h + e);
        return out;
    }

    private static void text(Canvas c, MDoc.Shape s, int tint, int outline, float hair) {
        Tools t = TOOLS.get();
        if (s.n.length < 2) return;
        if (outline != 0) { // modo contorno: solo el marco
            t.stroke.setColor(outline);
            t.stroke.setStrokeWidth(hair);
            c.drawRect(rawBounds(s), t.stroke);
            return;
        }
        Paint fp, sp;
        if (t.sil != 0) { fp = t.silF; sp = t.silS; }
        else {
            fp = t.fill; sp = t.stroke;
            fp.setColor(tint != 0 ? withAlpha(tint, Math.min(0x99, tint >>> 24)) : s.fill);
            sp.setColor(tint != 0 ? tint : s.stroke);
        }
        textPaint(s, fp);
        textPaint(s, sp);
        Paint.FontMetrics fm = fp.getFontMetrics();
        float y = s.n[1] - fm.ascent, step = fp.getFontSpacing();
        boolean doFill = s.fill != 0 || t.sil != 0 || tint != 0, doStroke = s.stroke != 0 && s.width > 0;
        sp.setStrokeWidth(s.width);
        for (String l : lines(s)) {
            if (doFill) c.drawText(l, s.n[0], y, fp);
            if (doStroke) c.drawText(l, s.n[0], y, sp);
            y += step;
        }
        // el pincel se comparte: se deja como estaba para las demás formas
        for (Paint q : new Paint[]{fp, sp}) { q.setTypeface(null); q.setFakeBoldText(false); q.setTextSkewX(0); }
    }

    // ---------------------------------------------------------------- símbolos gráficos
    /** Dibuja una instancia: la línea de tiempo del símbolo, en el fotograma que le toca (en ciclo). */
    private static void instance(Canvas c, MDoc.Shape s, int tint, int outline, float hair) {
        Tools t = TOOLS.get();
        if (s == t.skip) return;
        MDoc.Symbol Y = t.doc == null ? null : t.doc.symbol(s.sym);
        if (Y == null || t.depth > 8 || s.n.length < 2) return;
        int sf = MDoc.symFrame(s, t.elapsed, MDoc.length(Y.layers));
        int was = t.elapsed;
        c.save();
        c.translate(s.n[0], s.n[1]);
        t.depth++;
        timeline(c, Y.layers, sf, true, outline != 0, tint, hair);
        t.depth--;
        c.restore();
        t.elapsed = was;
    }

    /** Dibuja una línea de tiempo (escena o símbolo) en el fotograma f, de la capa de abajo hacia arriba. */
    public static void timeline(Canvas c, java.util.List<MDoc.Layer> T, int f, boolean respectVis, boolean outlines,
                                int tint, float hair) {
        for (int i = T.size() - 1; i >= 0; i--) {
            MDoc.Layer L = T.get(i);
            if (L.audio || (respectVis && !L.vis)) continue;
            layer(c, L, f, tint, outlines && L.out ? L.color : 0, hair);
        }
    }

    /** Rectángulo que ocupa una instancia (en las coordenadas del clave donde está). */
    public static void instBounds(MDoc.Shape s, int elapsed, RectF out) {
        Tools t = TOOLS.get();
        out.setEmpty();
        MDoc.Symbol Y = t.doc == null ? null : t.doc.symbol(s.sym);
        if (Y == null || t.depth > 8 || s.n.length < 2) { out.set(s.n[0] - 10, s.n[1] - 10, s.n[0] + 10, s.n[1] + 10); return; }
        t.depth++;
        contentBounds(Y.layers, MDoc.symFrame(s, elapsed, MDoc.length(Y.layers)), out);
        t.depth--;
        if (out.isEmpty()) out.set(-10, -10, 10, 10);
        out.offset(s.n[0], s.n[1]);
    }

    /** Lo que ocupa un símbolo en todos sus cuadros (guardado por versión del documento), en las coordenadas de
     *  la instancia. */
    private static final java.util.WeakHashMap<MDoc.Symbol, Object[]> areas = new java.util.WeakHashMap<>();

    private static RectF symbolArea(MDoc.Shape s) {
        Tools t = TOOLS.get();
        MDoc.Symbol Y = t.doc == null ? null : t.doc.symbol(s.sym);
        if (Y == null || t.depth > 8 || s.n.length < 2) return null;
        RectF all;
        synchronized (areas) {
            Object[] c = areas.get(Y);
            if (c != null && (Integer) c[0] == t.doc.version) all = (RectF) c[1];
            else {
                all = new RectF();
                int len = MDoc.length(Y.layers), step = Math.max(1, len / 150);
                RectF r = new RectF();
                t.depth++;
                for (int f = 0; f < len; f += step) {
                    contentBounds(Y.layers, f, r);
                    if (!r.isEmpty()) { if (all.isEmpty()) all.set(r); else all.union(r); }
                }
                t.depth--;
                areas.put(Y, new Object[]{t.doc.version, all});
            }
        }
        if (all.isEmpty()) return null;
        RectF out = new RectF(all);
        out.offset(s.n[0], s.n[1]);
        return out;
    }

    /**
     * Lo que ocupa un símbolo (en sus coordenadas) en su primer cuadro con dibujo; devuelve ese cuadro.
     * Para la biblioteca: centrar la instancia que se pone y dibujar la miniatura.
     */
    public static int symbolBox(MDoc d, MDoc.Symbol Y, RectF out) {
        Tools t = TOOLS.get();
        MDoc was = t.doc;
        t.doc = d;
        t.depth++;
        try {
            out.setEmpty();
            int len = Math.max(1, MDoc.length(Y.layers)), step = Math.max(1, len / 30);
            for (int f = 0; f < len; f += step) {
                contentBounds(Y.layers, f, out);
                if (!out.isEmpty()) return f;
            }
            return 0;
        } finally { t.depth--; t.doc = was; }
    }

    /** Miniatura cuadrada (px × px) de un símbolo, en su primer cuadro con dibujo. Hilo de la pantalla. */
    public static android.graphics.Bitmap symbolThumb(MDoc d, MDoc.Symbol Y, int px) {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888);
        RectF r = new RectF();
        int f = symbolBox(d, Y, r);
        if (r.isEmpty()) return b;
        Tools t = TOOLS.get();
        MDoc was = t.doc;
        int el = t.elapsed;
        t.doc = d;
        t.depth++;
        try {
            Canvas c = new Canvas(b);
            float k = px * 0.88f / Math.max(1e-3f, Math.max(r.width(), r.height()));
            c.translate(px / 2f, px / 2f);
            c.scale(k, k);
            c.translate(-r.centerX(), -r.centerY());
            timeline(c, Y.layers, f, true, false, 0, 1 / k);
        } catch (Throwable ignored) {
        } finally { t.depth--; t.doc = was; t.elapsed = el; }
        return b;
    }

    /** Rectángulo que ocupa todo lo visible de una línea de tiempo en el fotograma f. */
    public static void contentBounds(java.util.List<MDoc.Layer> T, int f, RectF out) {
        Tools t = TOOLS.get();
        int was = t.elapsed;
        RectF r = new RectF();
        Matrix m = new Matrix();
        boolean any = false;
        for (MDoc.Layer L : T) {
            if (L.audio || !L.vis) continue;
            MDoc.Pose p = MDoc.pose(L, f);
            if (p == null) continue;
            t.elapsed = p.frame - p.keyFrame;
            for (MDoc.Shape sh : p.key.shapes) {
                r.set(bounds(sh));
                matrix(p, m).mapRect(r);
                if (!any) { out.set(r); any = true; } else out.union(r);
            }
        }
        t.elapsed = was;
        if (!any) out.setEmpty();
    }

    /**
     * Dibuja el fotograma f completo (de la capa de abajo hacia arriba).
     * respectVis: no dibuja capas ocultas. hair = grosor de las líneas de contorno (en unidades del documento).
     */
    public static void frame(Canvas c, MDoc d, int f, boolean respectVis, boolean outlines, float hair) {
        use(d);
        timeline(c, d.layers, f, respectVis, outlines, 0, hair);
    }

    public static final int ONION_PREV = 0x99E04848, ONION_NEXT = 0x9930A060;

    /**
     * Papel cebolla: fotogramas anteriores y siguientes que se vean distintos del actual, teñidos y
     * transparentes (rojo antes, verde después). Sin interpolación, un tramo se dibuja una sola vez.
     */
    public static void onion(Canvas c, java.util.List<MDoc.Layer> T, int f, int range, float hair) {
        for (int i = T.size() - 1; i >= 0; i--) onionLayer(c, T.get(i), f, range, hair);
    }

    /**
     * Papel cebolla de una capa. Se dibuja justo antes que la capa (encima de las de abajo): si se dibujara todo
     * debajo de todas las capas, un fondo pintado lo tapaba y solo se veía en la capa de más abajo.
     */
    public static void onionLayer(Canvas c, MDoc.Layer L, int f, int range, float hair) {
        {
            if (L.audio || !L.vis) return;
            MDoc.Pose cur = MDoc.pose(L, f);
            HashSet<Integer> done = new HashSet<>();
            if (cur != null && !cur.tweening) done.add(cur.keyFrame);
            for (int k = 1; k <= range; k++) {
                for (int sgn = -1; sgn <= 1; sgn += 2) {
                    MDoc.Pose p = MDoc.pose(L, f + sgn * k);
                    if (p == null) continue;
                    if (!p.tweening && !hasInst(p.key) && !done.add(p.keyFrame)) continue;
                    if (p.tweening && cur != null && cur.tweening && cur.keyFrame == p.keyFrame && same(cur, p) && p.key == cur.key) continue;
                    int a = k == 1 ? 0x99 : 0x55;
                    pose(c, p, withAlpha(sgn < 0 ? ONION_PREV : ONION_NEXT, a), 0, hair);
                }
            }
        }
    }

    private static boolean hasInst(MDoc.Key k) {
        for (MDoc.Shape s : k.shapes) if (s.isInst()) return true;
        return false;
    }

    private static boolean same(MDoc.Pose a, MDoc.Pose b) {
        return a.tx == b.tx && a.ty == b.ty && a.sx == b.sx && a.sy == b.sy && a.rot == b.rot;
    }

    static int withAlpha(int c, int a) { return (c & 0x00FFFFFF) | (a << 24); }

    /** Dibuja el documento ajustado al rectángulo (con fondo blanco del escenario). */
    public static void fitted(Canvas c, MDoc d, int f, RectF box, Paint stageP) {
        float s = Math.min(box.width() / d.w, box.height() / d.h);
        float x = box.centerX() - d.w * s / 2, y = box.centerY() - d.h * s / 2;
        c.save();
        c.translate(x, y);
        c.scale(s, s);
        c.drawRect(0, 0, d.w, d.h, stageP);
        c.clipRect(0, 0, d.w, d.h);
        frame(c, d, f, true, false, 1);
        c.restore();
    }

    // ---------------------------------------------------------------- toques sobre formas
    public static final int HIT_FILL = 1, HIT_STROKE = 2, HIT_INSIDE = 4;
    private static final Paint hitP = new Paint();
    static { hitP.setStyle(Paint.Style.STROKE); hitP.setStrokeCap(Paint.Cap.ROUND); hitP.setStrokeJoin(Paint.Join.ROUND); }

    /** ¿El punto (x, y) toca la forma? tol en unidades del documento. */
    public static boolean hit(MDoc.Shape s, float x, float y, float tol, int mode) {
        if (s.m != null) { // se prueba en sus coordenadas, sin su giro ni su escala
            Matrix i = new Matrix();
            if (!objMatrix(s).invert(i)) return false;
            float[] q = {x, y};
            i.mapPoints(q);
            x = q[0]; y = q[1];
            tol /= objScale(s);
        }
        RectF b = new RectF(rawBounds(s));
        // un símbolo se puede tocar en todo lo que ocupa en cualquiera de sus cuadros (no solo en el que se ve
        // ahora: si ese cuadro está vacío o el dibujo quedó en otra parte, no había cómo tocarlo para editarlo)
        if (s.isInst()) {
            RectF all = symbolArea(s);
            if (all != null) b.union(all);
            float m = Math.max(tol, 12);
            if (b.width() < m * 2 || b.height() < m * 2) b.union(s.n[0] - m, s.n[1] - m, s.n[0] + m, s.n[1] + m);
        }
        b.inset(-tol, -tol);
        if (!b.contains(x, y)) return false;
        if (s.isObj()) return (mode & (HIT_FILL | HIT_STROKE)) != 0; // un símbolo o una imagen se toma por su rectángulo

        Path p = path(s);
        Region clip = new Region((int) Math.floor(b.left) - 2, (int) Math.floor(b.top) - 2,
                (int) Math.ceil(b.right) + 2, (int) Math.ceil(b.bottom) + 2);
        if (s.closed && ((mode & HIT_INSIDE) != 0 || ((mode & HIT_FILL) != 0 && s.fill != 0))) {
            Region r = new Region();
            r.setPath(p, clip);
            if (r.contains(Math.round(x), Math.round(y))) return true;
        }
        if ((mode & HIT_STROKE) != 0) {
            hitP.setStrokeWidth(Math.max(0.5f, Math.max(s.stroke != 0 ? s.width : 0, 1) + tol * 2));
            Path out = new Path();
            hitP.getFillPath(p, out);
            Region r = new Region();
            r.setPath(out, clip);
            if (r.contains(Math.round(x), Math.round(y))) return true;
        }
        return false;
    }

    /** Índice de la forma de más arriba bajo el punto, o -1. */
    public static int hitKey(MDoc.Key k, float x, float y, float tol, int mode) {
        if (k == null) return -1;
        for (int i = k.shapes.size() - 1; i >= 0; i--)
            if (hit(k.shapes.get(i), x, y, tol, mode)) return i;
        return -1;
    }

    // ---------------------------------------------------------------- trazo a mano alzada → curvas
    /** Simplifica los puntos (Douglas-Peucker) y los convierte en nodos Bézier suaves. */
    public static float[] smooth(ArrayList<float[]> pts, float eps) {
        int n = pts.size();
        if (n == 0) return new float[0];
        boolean[] keep = new boolean[n];
        keep[0] = keep[n - 1] = true;
        rdp(pts, 0, n - 1, eps, keep);
        ArrayList<float[]> q = new ArrayList<>();
        for (int i = 0; i < n; i++) if (keep[i]) q.add(pts.get(i));
        int m = q.size();
        float[] out = new float[m * 6];
        for (int i = 0; i < m; i++) {
            float[] p = q.get(i);
            float[] a = q.get(Math.max(0, i - 1)), b = q.get(Math.min(m - 1, i + 1));
            // tangente tipo Catmull-Rom, limitada para no pasarse en tramos cortos
            float tx = (b[0] - a[0]) / 6f, ty = (b[1] - a[1]) / 6f;
            if (i == 0 || i == m - 1) { tx = 0; ty = 0; }
            out[i * 6] = p[0]; out[i * 6 + 1] = p[1];
            out[i * 6 + 2] = p[0] - tx; out[i * 6 + 3] = p[1] - ty;
            out[i * 6 + 4] = p[0] + tx; out[i * 6 + 5] = p[1] + ty;
        }
        return out;
    }

    private static void rdp(ArrayList<float[]> p, int a, int b, float eps, boolean[] keep) {
        if (b <= a + 1) return;
        float[] A = p.get(a), B = p.get(b);
        float dx = B[0] - A[0], dy = B[1] - A[1];
        float len = (float) Math.hypot(dx, dy);
        float best = -1; int bi = -1;
        for (int i = a + 1; i < b; i++) {
            float[] P = p.get(i);
            float d = len < 1e-3f ? (float) Math.hypot(P[0] - A[0], P[1] - A[1])
                    : Math.abs(dy * P[0] - dx * P[1] + B[0] * A[1] - B[1] * A[0]) / len;
            if (d > best) { best = d; bi = i; }
        }
        if (best > eps) {
            keep[bi] = true;
            rdp(p, a, bi, eps, keep);
            rdp(p, bi, b, eps, keep);
        }
    }

    /** Nodo recto (manillas sobre el punto). */
    public static float[] corner(float x, float y) { return new float[]{x, y, x, y, x, y}; }
}
