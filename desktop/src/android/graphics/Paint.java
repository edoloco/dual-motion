package android.graphics;

import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.geom.AffineTransform;

/** android.graphics.Paint: color, estilo, trazo, texto y efectos; Canvas lo traduce a Java2D. */
public class Paint {
    public static final int ANTI_ALIAS_FLAG = 1, FILTER_BITMAP_FLAG = 2, DITHER_FLAG = 4;
    public enum Style { FILL, STROKE, FILL_AND_STROKE }
    public enum Cap { BUTT, ROUND, SQUARE }
    public enum Join { MITER, ROUND, BEVEL }
    public enum Align { LEFT, CENTER, RIGHT }

    public static class FontMetrics { public float top, ascent, descent, bottom, leading; }

    int color = 0xFF000000;
    Style style = Style.FILL;
    float strokeWidth, miter = 4, textSize = 12, skewX;
    Cap cap = Cap.BUTT;
    Join join = Join.MITER;
    boolean aa, filter, fakeBold;
    Typeface typeface;
    Align align = Align.LEFT;
    Shader shader;
    MaskFilter mask;
    PathEffect effect;
    Xfermode xfer;

    public Paint() { }
    public Paint(int flags) { setFlags(flags); }
    public Paint(Paint p) { set(p); }

    public void set(Paint p) {
        color = p.color; style = p.style; strokeWidth = p.strokeWidth; miter = p.miter; textSize = p.textSize; skewX = p.skewX;
        cap = p.cap; join = p.join; aa = p.aa; filter = p.filter; fakeBold = p.fakeBold; typeface = p.typeface; align = p.align;
        shader = p.shader; mask = p.mask; effect = p.effect; xfer = p.xfer;
    }
    public void reset() { set(new Paint()); }
    public void setFlags(int f) { aa = (f & ANTI_ALIAS_FLAG) != 0; filter = (f & FILTER_BITMAP_FLAG) != 0; }
    public int getFlags() { return (aa ? ANTI_ALIAS_FLAG : 0) | (filter ? FILTER_BITMAP_FLAG : 0); }
    public void setAntiAlias(boolean b) { aa = b; }
    public boolean isAntiAlias() { return aa; }
    public void setFilterBitmap(boolean b) { filter = b; }
    public void setDither(boolean b) { }
    public void setColor(int c) { color = c; }
    public int getColor() { return color; }
    public void setAlpha(int a) { color = (color & 0x00FFFFFF) | ((a & 0xFF) << 24); }
    public int getAlpha() { return color >>> 24; }
    public void setARGB(int a, int r, int g, int b) { color = (a << 24) | (r << 16) | (g << 8) | b; }
    public void setStyle(Style s) { style = s; }
    public Style getStyle() { return style; }
    public void setStrokeWidth(float w) { strokeWidth = w; }
    public float getStrokeWidth() { return strokeWidth; }
    public void setStrokeMiter(float m) { miter = m; }
    public void setStrokeCap(Cap c) { cap = c; }
    public Cap getStrokeCap() { return cap; }
    public void setStrokeJoin(Join j) { join = j; }
    public Join getStrokeJoin() { return join; }
    public Shader setShader(Shader s) { shader = s; return s; }
    public Shader getShader() { return shader; }
    public MaskFilter setMaskFilter(MaskFilter m) { mask = m; return m; }
    public MaskFilter getMaskFilter() { return mask; }
    public PathEffect setPathEffect(PathEffect e) { effect = e; return e; }
    public PathEffect getPathEffect() { return effect; }
    public Xfermode setXfermode(Xfermode x) { xfer = x; return x; }
    public ColorFilter setColorFilter(ColorFilter f) { return f; }

    public void setTextSize(float s) { textSize = s; }
    public float getTextSize() { return textSize; }
    public Typeface setTypeface(Typeface t) { typeface = t; return t; }
    public Typeface getTypeface() { return typeface; }
    public void setTextAlign(Align a) { align = a; }
    public Align getTextAlign() { return align; }
    public void setFakeBoldText(boolean b) { fakeBold = b; }
    public boolean isFakeBoldText() { return fakeBold; }
    public void setTextSkewX(float s) { skewX = s; }
    public float getTextSkewX() { return skewX; }

    // ---------------------------------------------------------------- texto
    static final FontRenderContext FRC = new FontRenderContext(null, true, true);

    Font font() { return (typeface == null ? Typeface.DEFAULT : typeface).font(Math.max(0.1f, textSize), fakeBold); }

    public float measureText(String s) {
        if (s == null || s.isEmpty()) return 0;
        Font f = font();
        if (f.canDisplayUpTo(s) == -1) return (float) f.getStringBounds(s, FRC).getWidth();
        return new java.awt.font.TextLayout(runs(s, f), FRC).getAdvance();
    }

    // ---- símbolos que la letra no tiene (↶ ⏯ 📋 ♪ …): se dibujan con una letra de símbolos
    private static final String[] FALLBACK = {"Segoe UI Symbol", "Segoe UI Emoji", "Noto Sans Symbols2", "Noto Sans Symbols",
            "Noto Color Emoji", "DejaVu Sans", "Arial Unicode MS", Font.DIALOG};
    private static java.util.List<Font> fallbacks;

    private static synchronized java.util.List<Font> fallbacks() {
        if (fallbacks != null) return fallbacks;
        java.util.HashSet<String> have = new java.util.HashSet<>();
        try { for (String n : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()) have.add(n); }
        catch (Throwable ignored) { }
        java.util.ArrayList<Font> l = new java.util.ArrayList<>();
        for (String n : FALLBACK) if (have.contains(n) || n.equals(Font.DIALOG)) l.add(new Font(n, Font.PLAIN, 12));
        return fallbacks = l;
    }

    /** El texto con cada trozo en una letra que lo tenga. */
    static java.text.AttributedCharacterIterator runs(String s, Font f) {
        java.text.AttributedString as = new java.text.AttributedString(s);
        as.addAttribute(java.awt.font.TextAttribute.FONT, f);
        int i = 0, n = s.length();
        while (i < n) {
            int cp = s.codePointAt(i), len = Character.charCount(cp);
            if (!f.canDisplay(cp) && cp != '\n') {
                for (Font fb : fallbacks()) {
                    if (fb.canDisplay(cp)) {
                        as.addAttribute(java.awt.font.TextAttribute.FONT, fb.deriveFont(f.getStyle(), f.getSize2D()), i, i + len);
                        break;
                    }
                }
            }
            i += len;
        }
        return as.getIterator();
    }
    public float measureText(CharSequence s, int start, int end) { return measureText(s.subSequence(start, end).toString()); }
    public float measureText(char[] t, int i, int n) { return measureText(new String(t, i, n)); }

    public FontMetrics getFontMetrics() { FontMetrics m = new FontMetrics(); getFontMetrics(m); return m; }
    public float getFontMetrics(FontMetrics m) {
        LineMetrics lm = font().getLineMetrics("Ágjy", FRC);
        if (m != null) {
            m.ascent = -lm.getAscent();
            m.descent = lm.getDescent();
            m.top = m.ascent * 1.1f;
            m.bottom = m.descent * 1.1f;
            m.leading = lm.getLeading();
        }
        return lm.getAscent() + lm.getDescent() + lm.getLeading();
    }
    public float getFontSpacing() { return getFontMetrics(null); }
    public float ascent() { return -font().getLineMetrics("Ág", FRC).getAscent(); }
    public float descent() { return font().getLineMetrics("Ág", FRC).getDescent(); }
    public void getTextBounds(String s, int start, int end, Rect out) {
        java.awt.geom.Rectangle2D r = font().createGlyphVector(FRC, s.substring(start, end)).getVisualBounds();
        out.set((int) Math.floor(r.getMinX()), (int) Math.floor(r.getMinY()), (int) Math.ceil(r.getMaxX()), (int) Math.ceil(r.getMaxY()));
    }
    public int breakText(String text, boolean forward, float maxWidth, float[] measured) {
        int n = 0;
        while (n < text.length() && measureText(text.substring(0, n + 1)) <= maxWidth) n++;
        if (measured != null) measured[0] = measureText(text.substring(0, n));
        return n;
    }

    // ---------------------------------------------------------------- trazo
    BasicStroke stroke(float scale) {
        int c = cap == Cap.ROUND ? BasicStroke.CAP_ROUND : cap == Cap.SQUARE ? BasicStroke.CAP_SQUARE : BasicStroke.CAP_BUTT;
        int j = join == Join.ROUND ? BasicStroke.JOIN_ROUND : join == Join.BEVEL ? BasicStroke.JOIN_BEVEL : BasicStroke.JOIN_MITER;
        float w = strokeWidth;
        if (w < 0) w = 0; // ancho 0 = línea finísima (un píxel), como en Android
        if (effect instanceof DashPathEffect) {
            DashPathEffect d = (DashPathEffect) effect;
            float[] iv = d.intervals.clone();
            for (int i = 0; i < iv.length; i++) iv[i] = Math.max(iv[i], 1e-3f);
            return new BasicStroke(w, c, j, Math.max(1, miter), iv, d.phase);
        }
        return new BasicStroke(w, c, j, Math.max(1, miter));
    }

    /** El contorno relleno que deja el trazo de src (para tocar líneas). */
    public boolean getFillPath(Path src, Path dst) {
        Shape s = style == Style.FILL ? src.p : stroke(1).createStrokedShape(src.p);
        dst.reset();
        dst.p.append(s, false);
        if (style == Style.FILL_AND_STROKE) dst.p.append(src.p, false);
        dst.any = src.any;
        return true;
    }

    static AffineTransform skew(float skewX, float x, float y) {
        AffineTransform t = AffineTransform.getTranslateInstance(x, y);
        t.shear(skewX, 0);
        t.translate(-x, -y);
        return t;
    }
}
