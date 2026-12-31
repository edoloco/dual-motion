package android.graphics;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;

/** Lee imágenes con ImageIO (PNG, JPG, GIF, BMP). */
public class BitmapFactory {
    public static class Options {
        public boolean inJustDecodeBounds;
        public int inSampleSize = 1, outWidth, outHeight;
        public String outMimeType;
        public Bitmap.Config inPreferredConfig;
        public boolean inMutable;
    }

    public static Bitmap decodeFile(String path) { return decodeFile(path, null); }
    public static Bitmap decodeFile(String path, Options o) {
        try (InputStream in = new java.io.FileInputStream(new File(path))) { return decodeStream(in, null, o); }
        catch (Exception e) { return null; }
    }
    public static Bitmap decodeStream(InputStream in) { return decodeStream(in, null, null); }
    public static Bitmap decodeStream(InputStream in, Rect pad, Options o) {
        try {
            if (o != null && o.inJustDecodeBounds) {
                try (javax.imageio.stream.ImageInputStream iis = javax.imageio.ImageIO.createImageInputStream(in)) {
                    java.util.Iterator<javax.imageio.ImageReader> it = javax.imageio.ImageIO.getImageReaders(iis);
                    if (!it.hasNext()) { o.outWidth = o.outHeight = -1; return null; }
                    javax.imageio.ImageReader r = it.next();
                    r.setInput(iis);
                    o.outWidth = r.getWidth(0);
                    o.outHeight = r.getHeight(0);
                    o.outMimeType = "image/" + r.getFormatName().toLowerCase();
                    r.dispose();
                }
                return null;
            }
            BufferedImage im = javax.imageio.ImageIO.read(in);
            if (im == null) return null;
            Bitmap b = Bitmap.wrap(im);
            int s = o == null ? 1 : Math.max(1, o.inSampleSize);
            if (o != null) { o.outWidth = im.getWidth(); o.outHeight = im.getHeight(); }
            if (s > 1) b = Bitmap.createScaledBitmap(b, Math.max(1, im.getWidth() / s), Math.max(1, im.getHeight() / s), true);
            return b;
        } catch (Exception e) { return null; }
    }
    public static Bitmap decodeByteArray(byte[] d, int off, int len) { return decodeStream(new java.io.ByteArrayInputStream(d, off, len)); }
    public static Bitmap decodeByteArray(byte[] d, int off, int len, Options o) { return decodeStream(new java.io.ByteArrayInputStream(d, off, len), null, o); }
}
