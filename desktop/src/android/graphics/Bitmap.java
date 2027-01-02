package android.graphics;

import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.OutputStream;

/**
 * Bitmap sobre BufferedImage (ARGB premultiplicado, como el de Android por dentro). ALPHA_8 se guarda igual, pero
 * al dibujarlo se pinta con el color del Paint (como en Android).
 */
public class Bitmap {
    public enum Config { ALPHA_8, RGB_565, ARGB_4444, ARGB_8888, RGBA_F16, HARDWARE }
    public enum CompressFormat { JPEG, PNG, WEBP, WEBP_LOSSY, WEBP_LOSSLESS }

    BufferedImage img;
    Config config;
    private boolean recycled;

    Bitmap(BufferedImage img, Config cfg) { this.img = img; this.config = cfg; }

    public static Bitmap createBitmap(int w, int h, Config cfg) {
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("width and height must be > 0");
        return new Bitmap(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE), cfg == null ? Config.ARGB_8888 : cfg);
    }
    public static Bitmap createBitmap(Bitmap src) { return src.copy(src.config, true); }
    public static Bitmap createBitmap(Bitmap src, int x, int y, int w, int h) {
        Bitmap b = createBitmap(w, h, src.config);
        Graphics2D g = b.img.createGraphics();
        g.setComposite(AlphaComposite.Src);
        g.drawImage(src.img, -x, -y, null);
        g.dispose();
        return b;
    }
    public static Bitmap createBitmap(int[] colors, int w, int h, Config cfg) {
        Bitmap b = createBitmap(w, h, cfg);
        b.setPixels(colors, 0, w, 0, 0, w, h);
        return b;
    }
    public static Bitmap createScaledBitmap(Bitmap src, int w, int h, boolean filter) {
        Bitmap b = createBitmap(Math.max(1, w), Math.max(1, h), src.config);
        Graphics2D g = b.img.createGraphics();
        if (filter) {
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY);
        }
        g.setComposite(AlphaComposite.Src);
        g.drawImage(src.img, 0, 0, b.getWidth(), b.getHeight(), null);
        g.dispose();
        return b;
    }
    /** Para el escritorio: envuelve una imagen ya cargada. */
    public static Bitmap wrap(BufferedImage im) {
        if (im.getType() == BufferedImage.TYPE_INT_ARGB_PRE) return new Bitmap(im, Config.ARGB_8888);
        BufferedImage b = new BufferedImage(im.getWidth(), im.getHeight(), BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = b.createGraphics();
        g.setComposite(AlphaComposite.Src);
        g.drawImage(im, 0, 0, null);
        g.dispose();
        return new Bitmap(b, Config.ARGB_8888);
    }
    public BufferedImage awt() { return img; }

    public int getWidth() { return img.getWidth(); }
    public int getHeight() { return img.getHeight(); }
    public Config getConfig() { return config; }
    public boolean hasAlpha() { return true; }
    public boolean isMutable() { return true; }
    public int getByteCount() { return getWidth() * getHeight() * (config == Config.ALPHA_8 ? 1 : 4); }
    public int getAllocationByteCount() { return getByteCount(); }
    public int getRowBytes() { return getWidth() * (config == Config.ALPHA_8 ? 1 : 4); }
    public void recycle() { recycled = true; }
    public boolean isRecycled() { return recycled; }
    public int getDensity() { return 160; }
    public void setDensity(int d) { }
    public void prepareToDraw() { }

    public int getPixel(int x, int y) { return img.getRGB(x, y); }
    public void setPixel(int x, int y, int c) { img.setRGB(x, y, c); }
    public void getPixels(int[] px, int offset, int stride, int x, int y, int w, int h) { img.getRGB(x, y, w, h, px, offset, stride); }
    public void setPixels(int[] px, int offset, int stride, int x, int y, int w, int h) { img.setRGB(x, y, w, h, px, offset, stride); }

    public void eraseColor(int c) {
        int[] d = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        int a = c >>> 24;
        int pre = a == 255 ? c : a == 0 ? 0
                : (a << 24) | ((((c >> 16) & 0xFF) * a / 255) << 16) | ((((c >> 8) & 0xFF) * a / 255) << 8) | ((c & 0xFF) * a / 255);
        java.util.Arrays.fill(d, pre);
    }

    /** Solo se usa con ALPHA_8: copia la transparencia de cada píxel (un byte por píxel). */
    public void copyPixelsToBuffer(java.nio.Buffer dst) {
        int[] d = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        if (dst instanceof java.nio.ByteBuffer) {
            java.nio.ByteBuffer bb = (java.nio.ByteBuffer) dst;
            if (config == Config.ALPHA_8) for (int v : d) bb.put((byte) (v >>> 24));
            else for (int v : d) { bb.put((byte) (v >> 16)); bb.put((byte) (v >> 8)); bb.put((byte) v); bb.put((byte) (v >>> 24)); }
        } else if (dst instanceof java.nio.IntBuffer) ((java.nio.IntBuffer) dst).put(d);
    }

    public Bitmap extractAlpha() {
        Bitmap b = createBitmap(getWidth(), getHeight(), Config.ALPHA_8);
        int[] s = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        int[] t = ((DataBufferInt) b.img.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < s.length; i++) { int a = s[i] >>> 24; t[i] = (a << 24) | (a << 16) | (a << 8) | a; }
        return b;
    }

    /** La transparencia con el desenfoque de p; offset = dónde queda respecto de esta imagen (más grande, por el borde). */
    public Bitmap extractAlpha(Paint p, int[] offset) {
        float rad = p != null && p.mask instanceof BlurMaskFilter ? ((BlurMaskFilter) p.mask).radius : 0;
        int pad = rad > 0 ? (int) Math.ceil(rad * 3) + 2 : 0, w = getWidth(), W = w + pad * 2, H = getHeight() + pad * 2;
        if (offset != null) offset[0] = offset[1] = -pad;
        if (pad == 0) return extractAlpha();
        int[] s = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        float[] a = new float[W * H];
        for (int i = 0; i < s.length; i++) a[(i / w + pad) * W + i % w + pad] = (s[i] >>> 24) / 255f;
        Canvas.blur(a, W, H, rad);
        Bitmap b = createBitmap(W, H, Config.ALPHA_8);
        int[] t = ((DataBufferInt) b.img.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < t.length; i++) t[i] = Math.max(0, Math.min(255, Math.round(a[i] * 255))) * 0x01010101;
        return b;
    }

    public Bitmap copy(Config cfg, boolean mutable) {
        Bitmap b = createBitmap(getWidth(), getHeight(), cfg);
        Graphics2D g = b.img.createGraphics();
        g.setComposite(AlphaComposite.Src);
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return b;
    }

    public boolean compress(CompressFormat f, int quality, OutputStream out) {
        try {
            if (f == CompressFormat.JPEG) {
                BufferedImage rgb = new BufferedImage(getWidth(), getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = rgb.createGraphics();
                g.setColor(java.awt.Color.WHITE);
                g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
                g.drawImage(img, 0, 0, null);
                g.dispose();
                javax.imageio.ImageWriter w = javax.imageio.ImageIO.getImageWritersByFormatName("jpeg").next();
                javax.imageio.ImageWriteParam p = w.getDefaultWriteParam();
                p.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
                p.setCompressionQuality(Math.max(0.05f, Math.min(1f, quality / 100f)));
                try (javax.imageio.stream.ImageOutputStream ios = javax.imageio.ImageIO.createImageOutputStream(out)) {
                    w.setOutput(ios);
                    w.write(null, new javax.imageio.IIOImage(rgb, null, null), p);
                }
                w.dispose();
                return true;
            }
            BufferedImage plain = new BufferedImage(getWidth(), getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = plain.createGraphics();
            g.setComposite(AlphaComposite.Src);
            g.drawImage(img, 0, 0, null);
            g.dispose();
            return javax.imageio.ImageIO.write(plain, "png", out);
        } catch (Exception e) { return false; }
    }
}
