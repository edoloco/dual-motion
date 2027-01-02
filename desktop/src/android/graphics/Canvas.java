package android.graphics;

import java.awt.AlphaComposite;
import java.awt.Composite;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;

/**
 * android.graphics.Canvas sobre Graphics2D. Las coordenadas son píxeles del dispositivo (como en Android): sobre una
 * ventana con escala de Windows, la base quita esa escala y las vistas trabajan en píxeles reales.
 */
public class Canvas {
    private Graphics2D g;
    private Bitmap bmp;
    private int w, h;
    private AffineTransform base = new AffineTransform();
    private final ArrayList<Object[]> stack = new ArrayList<>();

    public Canvas() { }
    public Canvas(Bitmap b) { setBitmap(b); }
    /** Escritorio: dibujar sobre un componente (g ya en píxeles del dispositivo, w × h). */
    public Canvas(Graphics2D g, int w, int h) { attach(g, w, h); }

    private float baseAlpha = 1f;

    public void attach(Graphics2D g, int w, int h) {
        this.g = g; this.w = w; this.h = h; bmp = null;
        baseAlpha = g.getComposite() instanceof AlphaComposite ? ((AlphaComposite) g.getComposite()).getAlpha() : 1f;
        base = g.getTransform();
        stack.clear();
        hints(true);
    }

    public void setBitmap(Bitmap b) {
        if (g != null && bmp != null) g.dispose();
        bmp = b;
        stack.clear();
        if (b == null) { g = null; return; }
        g = b.img.createGraphics();
        w = b.getWidth(); h = b.getHeight();
        base = new AffineTransform();
        hints(true);
    }

    public Graphics2D awt() { return g; }
    public int getWidth() { return w; }
    public int getHeight() { return h; }
    public int getDensity() { return 160; }
    public boolean isHardwareAccelerated() { return false; }

    private boolean aaOn = true;
    private void hints(boolean aa) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa ? RenderingHints.VALUE_ANTIALIAS_ON : RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        aaOn = aa;
    }
    private void aa(boolean on) { if (on != aaOn) hints(on); }

    // ---------------------------------------------------------------- estado
    public int save() { stack.add(new Object[]{g.getTransform(), g.getClip()}); return stack.size(); }
    public int save(int flags) { return save(); }

    /**
     * Capa aparte que al cerrarse (restore) se pega con transparencia alpha: un grupo se ve con una sola
     * transparencia (como saveLayerAlpha de Android).
     */
    public int saveLayerAlpha(float l, float t, float r, float b, int alpha) {
        AffineTransform cur = g.getTransform();
        Rectangle all = base.createTransformedShape(new Rectangle(0, 0, w, h)).getBounds();
        Rectangle db = cur.createTransformedShape(new Rectangle2D.Float(l, t, r - l, b - t)).getBounds().intersection(all);
        if (g.getClip() != null) db = db.intersection(cur.createTransformedShape(g.getClip()).getBounds());
        if (db.isEmpty()) db = new Rectangle(all.x, all.y, 1, 1);
        BufferedImage off = new BufferedImage(db.width, db.height, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D og = off.createGraphics();
        og.translate(-db.x, -db.y);
        og.transform(cur);
        stack.add(new Object[]{cur, g.getClip(), g, off, db, Math.max(0, Math.min(255, alpha)), base, layerMode});
        layerMode = AlphaComposite.SRC_OVER;
        AffineTransform in = AffineTransform.getTranslateInstance(-db.x, -db.y); // getMatrix y las capas de adentro cuentan desde aquí
        in.concatenate(base);
        base = in;
        if (g.getClip() != null) og.setClip(g.getClip());
        g = og;
        hints(aaOn);
        return stack.size();
    }
    public int saveLayerAlpha(RectF r, int alpha) {
        return r == null ? saveLayerAlpha(-1e5f, -1e5f, 1e5f, 1e5f, alpha) : saveLayerAlpha(r.left, r.top, r.right, r.bottom, alpha);
    }
    /** Cómo se pega la próxima capa al cerrarse (el Xfermode del Paint de saveLayer). */
    private int layerMode = AlphaComposite.SRC_OVER;
    public int saveLayer(RectF r, Paint p) {
        return r == null ? saveLayer(-1e5f, -1e5f, 1e5f, 1e5f, p) : saveLayer(r.left, r.top, r.right, r.bottom, p);
    }
    public int saveLayer(float l, float t, float r, float b, Paint p) {
        layerMode = ((AlphaComposite) composite(p)).getRule();
        return saveLayerAlpha(l, t, r, b, p == null ? 255 : p.getAlpha());
    }

    public void restore() {
        if (stack.isEmpty()) return;
        Object[] s = stack.remove(stack.size() - 1);
        if (s.length > 2) { // cerrar una capa: se pega con su transparencia
            g.dispose();
            g = (Graphics2D) s[2];
            hints(aaOn); // adentro pudo cambiar el suavizado: que g y aaOn sigan de acuerdo
            BufferedImage off = (BufferedImage) s[3];
            Rectangle db = (Rectangle) s[4];
            int a = (Integer) s[5];
            g.setTransform(new AffineTransform());
            Composite was = g.getComposite();
            g.setComposite(AlphaComposite.getInstance((Integer) s[7], a / 255f));
            base = (AffineTransform) s[6];
            g.drawImage(off, db.x, db.y, null);
            g.setComposite(was);
        }
        g.setTransform((AffineTransform) s[0]);
        g.setClip((Shape) s[1]);
    }
    public int getSaveCount() { return stack.size() + 1; }
    public void restoreToCount(int n) { while (stack.size() >= Math.max(1, n)) restore(); }

    public void translate(float dx, float dy) { g.translate(dx, dy); }
    public void scale(float sx, float sy) { g.scale(sx, sy); }
    public void scale(float sx, float sy, float px, float py) { g.translate(px, py); g.scale(sx, sy); g.translate(-px, -py); }
    public void rotate(float deg) { g.rotate(Math.toRadians(deg)); }
    public void rotate(float deg, float px, float py) { g.rotate(Math.toRadians(deg), px, py); }
    public void skew(float sx, float sy) { g.shear(sx, sy); }
    public void concat(Matrix m) { if (m != null) g.transform(m.at); }
    public void setMatrix(Matrix m) {
        AffineTransform t = new AffineTransform(base);
        if (m != null) t.concatenate(m.at);
        g.setTransform(t);
    }
    @SuppressWarnings("deprecation")
    public void getMatrix(Matrix out) {
        try { AffineTransform t = base.createInverse(); t.concatenate(g.getTransform()); out.at.setTransform(t); }
        catch (Exception e) { out.reset(); }
    }
    public Matrix getMatrix() { Matrix m = new Matrix(); getMatrix(m); return m; }

    public boolean clipRect(float l, float t, float r, float b) { g.clip(new Rectangle2D.Float(l, t, r - l, b - t)); return true; }
    public boolean clipRect(RectF r) { return clipRect(r.left, r.top, r.right, r.bottom); }
    public boolean clipRect(Rect r) { return clipRect(r.left, r.top, r.right, r.bottom); }
    public boolean clipRect(int l, int t, int r, int b) { return clipRect((float) l, t, r, b); }
    public boolean clipPath(Path p) { g.clip(p.p); return true; }
    public boolean clipOutRect(float l, float t, float r, float b) {
        java.awt.geom.Area a = new java.awt.geom.Area(g.getClip() != null ? g.getClip() : new Rectangle2D.Float(-1e6f, -1e6f, 2e6f, 2e6f));
        a.subtract(new java.awt.geom.Area(new Rectangle2D.Float(l, t, r - l, b - t)));
        g.setClip(a);
        return true;
    }
    public boolean getClipBounds(Rect out) {
        Rectangle r = g.getClipBounds();
        if (r == null) out.set(0, 0, w, h); else out.set(r.x, r.y, r.x + r.width, r.y + r.height);
        return !out.isEmpty();
    }
    public boolean quickReject(RectF r) { return false; }

    // ---------------------------------------------------------------- pintar
    /** Con la transparencia de la vista: SRC_OVER se multiplica por ella. */
    private Composite comp(Composite c, float extra) {
        float a = baseAlpha * extra;
        if (c instanceof AlphaComposite && ((AlphaComposite) c).getRule() == AlphaComposite.SRC_OVER && a < 1f)
            return AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0, Math.min(1, a)));
        return c;
    }

    private static Composite composite(Paint p) {
        if (p != null && p.xfer instanceof PorterDuffXfermode) {
            switch (((PorterDuffXfermode) p.xfer).mode) {
                case CLEAR: return AlphaComposite.Clear;
                case SRC: return AlphaComposite.Src;
                case DST_OUT: return AlphaComposite.DstOut;
                case DST_IN: return AlphaComposite.DstIn;
                case SRC_IN: return AlphaComposite.SrcIn;
                case SRC_ATOP: return AlphaComposite.SrcAtop;
                case DST_OVER: return AlphaComposite.DstOver;
                case XOR: return AlphaComposite.Xor;
                default: return AlphaComposite.SrcOver;
            }
        }
        return AlphaComposite.SrcOver;
    }

    private void setPaint(Graphics2D gg, Paint p) {
        java.awt.Paint sp = p.shader != null ? p.shader.awt() : null;
        if (sp != null) {
            gg.setPaint(sp);
            int a = p.color >>> 24;
            gg.setComposite(a >= 255 ? comp(composite(p), 1f) : comp(AlphaComposite.SrcOver, a / 255f));
        } else {
            gg.setColor(new java.awt.Color(p.color, true));
            gg.setComposite(comp(composite(p), 1f));
        }
    }

    private float devScale() {
        AffineTransform t = g.getTransform();
        return (float) Math.sqrt(Math.abs(t.getDeterminant()));
    }

    /** Pinta una figura según el estilo del Paint (y su desenfoque, si tiene). stroked = siempre como línea. */
    private void shape(Shape s, Paint p, boolean stroked) {
        if (p == null) p = new Paint();
        if (p.mask instanceof BlurMaskFilter && ((BlurMaskFilter) p.mask).radius > 0) {
            final Paint q = p;
            blurred(q, gg -> plain(gg, s, q, stroked), outline(s, p, stroked));
            return;
        }
        plain(g, s, p, stroked);
    }

    private Shape outline(Shape s, Paint p, boolean stroked) {
        if (stroked || p.style == Paint.Style.STROKE) return p.stroke(1).createStrokedShape(s);
        if (p.style == Paint.Style.FILL_AND_STROKE) {
            java.awt.geom.Area a = new java.awt.geom.Area(s);
            a.add(new java.awt.geom.Area(p.stroke(1).createStrokedShape(s)));
            return a;
        }
        return s;
    }

    private void plain(Graphics2D gg, Shape s, Paint p, boolean stroked) {
        if (gg == g) aa(p.aa); else gg.setRenderingHint(RenderingHints.KEY_ANTIALIASING, p.aa ? RenderingHints.VALUE_ANTIALIAS_ON : RenderingHints.VALUE_ANTIALIAS_OFF);
        Composite was = gg.getComposite();
        setPaint(gg, p);
        if (stroked || p.style == Paint.Style.STROKE) {
            gg.setStroke(p.stroke(1));
            gg.draw(s);
        } else {
            gg.fill(s);
            if (p.style == Paint.Style.FILL_AND_STROKE) { gg.setStroke(p.stroke(1)); gg.draw(s); }
        }
        gg.setComposite(was);
    }

    private interface Op { void run(Graphics2D gg); }

    /**
     * Desenfoque (BlurMaskFilter): se dibuja aparte, en píxeles del dispositivo, se desenfoca la transparencia y se
     * pega. El radio sigue la escala del lienzo (como en Android). OUTER deja solo lo que queda por fuera.
     */
    private void blurred(Paint p, Op op, Shape geom) {
        BlurMaskFilter bm = (BlurMaskFilter) p.mask;
        AffineTransform cur = g.getTransform();
        float rad = Math.max(0.5f, bm.radius * devScale() / (float) Math.sqrt(Math.abs(base.getDeterminant())));
        Rectangle db = cur.createTransformedShape(geom).getBounds();
        int pad = (int) Math.ceil(rad * 3) + 2;
        db.grow(pad, pad);
        Rectangle clip = g.getClip() == null ? null : cur.createTransformedShape(g.getClip()).getBounds();
        Rectangle all = base.createTransformedShape(new Rectangle(0, 0, w, h)).getBounds();
        db = db.intersection(all);
        if (clip != null) db = db.intersection(clip);
        if (db.isEmpty() || (long) db.width * db.height > 40_000_000L) return;
        BufferedImage off = new BufferedImage(db.width, db.height, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D og = off.createGraphics();
        og.translate(-db.x, -db.y);
        og.transform(cur);
        Paint solid = new Paint(p);
        solid.mask = null;
        solid.shader = null;
        solid.xfer = null;
        solid.color = 0xFFFFFFFF;
        op.run(og);
        og.dispose();
        int[] px = ((DataBufferInt) off.getRaster().getDataBuffer()).getData();
        int n = px.length;
        float[] a = new float[n], orig = bm.style == BlurMaskFilter.Blur.OUTER || bm.style == BlurMaskFilter.Blur.INNER ? new float[n] : null;
        for (int i = 0; i < n; i++) { a[i] = (px[i] >>> 24) / 255f; if (orig != null) orig[i] = a[i]; }
        blur(a, db.width, db.height, rad);
        int col = p.color, ca = col >>> 24, cr = (col >> 16) & 0xFF, cg = (col >> 8) & 0xFF, cb = col & 0xFF;
        for (int i = 0; i < n; i++) {
            float v = a[i];
            if (bm.style == BlurMaskFilter.Blur.OUTER) v = v * (1 - orig[i]);
            else if (bm.style == BlurMaskFilter.Blur.INNER) v = Math.min(v, orig[i]);
            else if (bm.style == BlurMaskFilter.Blur.SOLID) v = Math.max(v, (px[i] >>> 24) / 255f);
            int al = Math.max(0, Math.min(255, Math.round(v * ca)));
            px[i] = (al << 24) | ((cr * al / 255) << 16) | ((cg * al / 255) << 8) | (cb * al / 255);
        }
        AffineTransform keep = g.getTransform();
        g.setTransform(new AffineTransform());
        Composite was = g.getComposite();
        g.setComposite(comp(composite(p), 1f));
        g.drawImage(off, db.x, db.y, null);
        g.setComposite(was);
        g.setTransform(keep);
    }

    /** Desenfoque de radio rad (en píxeles), como el de BlurMaskFilter. */
    static void blur(float[] a, int w, int h, float rad) {
        float sigma = rad * 0.57735f + 0.5f;
        int box = Math.max(1, (int) Math.round(Math.sqrt(12 * sigma * sigma / 3 + 1)));
        float[] tmp = new float[a.length];
        for (int k = 0; k < 3; k++) { boxH(a, tmp, w, h, box / 2); boxV(tmp, a, w, h, box / 2); }
    }

    private static void boxH(float[] s, float[] d, int W, int H, int r) {
        float inv = 1f / (r * 2 + 1);
        for (int y = 0; y < H; y++) {
            int o = y * W;
            float acc = 0;
            for (int x = -r; x <= r; x++) acc += s[o + Math.max(0, Math.min(W - 1, x))];
            for (int x = 0; x < W; x++) {
                d[o + x] = acc * inv;
                int add = Math.min(W - 1, x + r + 1), sub = Math.max(0, x - r);
                acc += s[o + add] - s[o + sub];
            }
        }
    }
    private static void boxV(float[] s, float[] d, int W, int H, int r) {
        float inv = 1f / (r * 2 + 1);
        for (int x = 0; x < W; x++) {
            float acc = 0;
            for (int y = -r; y <= r; y++) acc += s[Math.max(0, Math.min(H - 1, y)) * W + x];
            for (int y = 0; y < H; y++) {
                d[y * W + x] = acc * inv;
                int add = Math.min(H - 1, y + r + 1), sub = Math.max(0, y - r);
                acc += s[add * W + x] - s[sub * W + x];
            }
        }
    }

    // ---------------------------------------------------------------- figuras
    public void drawRect(float l, float t, float r, float b, Paint p) { shape(new Rectangle2D.Float(Math.min(l, r), Math.min(t, b), Math.abs(r - l), Math.abs(b - t)), p, false); }
    public void drawRect(RectF r, Paint p) { drawRect(r.left, r.top, r.right, r.bottom, p); }
    public void drawRect(Rect r, Paint p) { drawRect(r.left, r.top, r.right, r.bottom, p); }
    public void drawRoundRect(RectF r, float rx, float ry, Paint p) { shape(new RoundRectangle2D.Float(r.left, r.top, r.width(), r.height(), rx * 2, ry * 2), p, false); }
    public void drawRoundRect(float l, float t, float r, float b, float rx, float ry, Paint p) { drawRoundRect(new RectF(l, t, r, b), rx, ry, p); }
    public void drawCircle(float x, float y, float rad, Paint p) { shape(new Ellipse2D.Float(x - rad, y - rad, rad * 2, rad * 2), p, false); }
    public void drawOval(RectF r, Paint p) { shape(new Ellipse2D.Float(r.left, r.top, r.width(), r.height()), p, false); }
    public void drawOval(float l, float t, float r, float b, Paint p) { drawOval(new RectF(l, t, r, b), p); }
    public void drawArc(RectF o, float start, float sweep, boolean useCenter, Paint p) {
        shape(new Arc2D.Float(o.left, o.top, o.width(), o.height(), -start, -sweep, useCenter ? Arc2D.PIE : Arc2D.OPEN), p, false);
    }
    public void drawArc(float l, float t, float r, float b, float start, float sweep, boolean useCenter, Paint p) { drawArc(new RectF(l, t, r, b), start, sweep, useCenter, p); }
    public void drawLine(float x0, float y0, float x1, float y1, Paint p) { shape(new Line2D.Float(x0, y0, x1, y1), p, true); }
    public void drawLines(float[] pts, Paint p) { drawLines(pts, 0, pts.length, p); }
    public void drawLines(float[] pts, int off, int count, Paint p) {
        for (int i = off; i + 3 < off + count; i += 4) drawLine(pts[i], pts[i + 1], pts[i + 2], pts[i + 3], p);
    }
    public void drawPoint(float x, float y, Paint p) {
        float r = Math.max(0.5f, p.strokeWidth / 2);
        Paint q = new Paint(p);
        q.style = Paint.Style.FILL;
        if (p.cap == Paint.Cap.ROUND) shape(new Ellipse2D.Float(x - r, y - r, r * 2, r * 2), q, false);
        else shape(new Rectangle2D.Float(x - r, y - r, r * 2, r * 2), q, false);
    }
    public void drawPoints(float[] pts, Paint p) { for (int i = 0; i + 1 < pts.length; i += 2) drawPoint(pts[i], pts[i + 1], p); }
    public void drawPath(Path path, Paint p) {
        if (path.isInverseFillType()) {
            java.awt.geom.Area a = new java.awt.geom.Area(new Rectangle2D.Float(-1e6f, -1e6f, 2e6f, 2e6f));
            a.subtract(new java.awt.geom.Area(path.p));
            shape(a, p, false);
            return;
        }
        shape(path.p, p, false);
    }

    public void drawColor(int c) { drawColor(c, PorterDuff.Mode.SRC_OVER); }
    public void drawColor(int c, PorterDuff.Mode m) {
        AffineTransform keep = g.getTransform();
        g.setTransform(new AffineTransform());
        Composite was = g.getComposite();
        g.setComposite(m == PorterDuff.Mode.CLEAR ? AlphaComposite.Clear : m == PorterDuff.Mode.SRC ? AlphaComposite.Src : AlphaComposite.SrcOver);
        g.setColor(new java.awt.Color(c, true));
        Rectangle all = base.createTransformedShape(new Rectangle(0, 0, w, h)).getBounds();
        g.fillRect(all.x, all.y, all.width, all.height);
        g.setComposite(was);
        g.setTransform(keep);
    }
    public void drawARGB(int a, int r, int gg, int b) { drawColor((a << 24) | (r << 16) | (gg << 8) | b); }
    public void drawRGB(int r, int gg, int b) { drawColor(0xFF000000 | (r << 16) | (gg << 8) | b); }
    public void drawPaint(Paint p) {
        AffineTransform keep = g.getTransform();
        g.setTransform(new AffineTransform());
        Rectangle all = base.createTransformedShape(new Rectangle(0, 0, w, h)).getBounds();
        plain(g, all, p, false);
        g.setTransform(keep);
    }

    // ---------------------------------------------------------------- texto
    public void drawText(String s, float x, float y, Paint p) {
        if (s == null || s.isEmpty()) return;
        if (p == null) p = new Paint();
        Font f = p.font();
        if (p.align != Paint.Align.LEFT) {
            float wd = p.measureText(s);
            x -= p.align == Paint.Align.CENTER ? wd / 2 : wd;
        }
        boolean simple = p.style == Paint.Style.FILL && p.mask == null && !p.fakeBold && p.skewX == 0 && p.shader == null;
        boolean all = f.canDisplayUpTo(s) == -1;
        if (simple) {
            aa(true);
            Composite was = g.getComposite();
            setPaint(g, p);
            g.setFont(f);
            if (all) g.drawString(s, x, y); else g.drawString(Paint.runs(s, f), x, y);
            g.setComposite(was);
            return;
        }
        Shape out = all ? f.createGlyphVector(Paint.FRC, s).getOutline(x, y)
                : new java.awt.font.TextLayout(Paint.runs(s, f), Paint.FRC).getOutline(AffineTransform.getTranslateInstance(x, y));
        if (p.skewX != 0) out = Paint.skew(p.skewX, x, y).createTransformedShape(out);
        if (p.fakeBold) {
            Paint q = new Paint(p);
            if (q.style == Paint.Style.FILL) { q.style = Paint.Style.FILL_AND_STROKE; q.strokeWidth = p.textSize / 24f; q.join = Paint.Join.ROUND; }
            shape(out, q, false);
        } else shape(out, p, false);
    }
    public void drawText(char[] t, int i, int n, float x, float y, Paint p) { drawText(new String(t, i, n), x, y, p); }
    public void drawText(CharSequence t, int start, int end, float x, float y, Paint p) { drawText(t.subSequence(start, end).toString(), x, y, p); }
    public void drawText(String t, int start, int end, float x, float y, Paint p) { drawText(t.substring(start, end), x, y, p); }

    // ---------------------------------------------------------------- imágenes
    private BufferedImage source(Bitmap b, Paint p) {
        if (b.config != Bitmap.Config.ALPHA_8) return b.img;
        // una máscara se pinta con el color del Paint
        int c = p == null ? 0xFF000000 : p.color;
        BufferedImage t = new BufferedImage(b.getWidth(), b.getHeight(), BufferedImage.TYPE_INT_ARGB_PRE);
        int[] s = ((DataBufferInt) b.img.getRaster().getDataBuffer()).getData(), d = ((DataBufferInt) t.getRaster().getDataBuffer()).getData();
        int cr = (c >> 16) & 0xFF, cg = (c >> 8) & 0xFF, cb = c & 0xFF;
        for (int i = 0; i < s.length; i++) {
            int a = s[i] >>> 24;
            d[i] = (a << 24) | ((cr * a / 255) << 16) | ((cg * a / 255) << 8) | (cb * a / 255);
        }
        return t;
    }

    private void image(Bitmap b, AffineTransform at, Paint p) {
        if (b == null) return;
        final BufferedImage src = source(b, p);
        final Paint q = p;
        Op op = gg -> {
            gg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, q != null && q.filter ? RenderingHints.VALUE_INTERPOLATION_BILINEAR : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            Composite was = gg.getComposite();
            int a = q == null || b.config == Bitmap.Config.ALPHA_8 ? 255 : q.color >>> 24;
            gg.setComposite(a >= 255 ? comp(composite(q), 1f) : comp(AlphaComposite.SrcOver, a / 255f));
            gg.drawImage(src, at, null);
            gg.setComposite(was);
        };
        if (p != null && p.mask instanceof BlurMaskFilter && ((BlurMaskFilter) p.mask).radius > 0)
            blurred(p, op, at.createTransformedShape(new Rectangle(0, 0, b.getWidth(), b.getHeight())));
        else op.run(g);
    }

    public void drawBitmap(Bitmap b, float x, float y, Paint p) { image(b, AffineTransform.getTranslateInstance(x, y), p); }
    public void drawBitmap(Bitmap b, Matrix m, Paint p) { image(b, new AffineTransform(m.at), p); }
    public void drawBitmap(Bitmap b, Rect src, RectF dst, Paint p) {
        if (b == null) return;
        float sl = src == null ? 0 : src.left, st = src == null ? 0 : src.top;
        float sw = src == null ? b.getWidth() : src.width(), sh = src == null ? b.getHeight() : src.height();
        if (sw <= 0 || sh <= 0) return;
        save();
        clipRect(dst);
        AffineTransform at = AffineTransform.getTranslateInstance(dst.left, dst.top);
        at.scale(dst.width() / sw, dst.height() / sh);
        at.translate(-sl, -st);
        image(b, at, p);
        restore();
    }
    public void drawBitmap(Bitmap b, Rect src, Rect dst, Paint p) { drawBitmap(b, src, new RectF(dst), p); }
}
