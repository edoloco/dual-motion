package cl.dualmotion;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/** Ícono del programa: el cuadrado naranja de las herramientas con dos pantallas y un trazo. */
final class Icon {
    private Icon() { }

    /** Escribe el ícono de Windows (.ico con imágenes PNG de 16 a 256 px). Uso: Icon archivo.ico */
    public static void main(String[] a) throws Exception {
        int[] sizes = {16, 24, 32, 48, 64, 128, 256};
        java.util.ArrayList<byte[]> pngs = new java.util.ArrayList<>();
        for (int s : sizes) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(make(s), "png", bo);
            pngs.add(bo.toByteArray());
        }
        java.nio.ByteBuffer h = java.nio.ByteBuffer.allocate(6 + 16 * sizes.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        h.putShort((short) 0).putShort((short) 1).putShort((short) sizes.length);
        int off = 6 + 16 * sizes.length;
        for (int i = 0; i < sizes.length; i++) {
            int s = sizes[i];
            h.put((byte) (s >= 256 ? 0 : s)).put((byte) (s >= 256 ? 0 : s)).put((byte) 0).put((byte) 0);
            h.putShort((short) 1).putShort((short) 32).putInt(pngs.get(i).length).putInt(off);
            off += pngs.get(i).length;
        }
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(a[0])) {
            o.write(h.array());
            for (byte[] p : pngs) o.write(p);
        }
    }

    static BufferedImage make(int px) {
        BufferedImage b = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        float s = px / 64f;
        g.scale(s, s);
        g.setPaint(new GradientPaint(0, 0, new Color(0xFF9440), 0, 64, new Color(0xF06A10)));
        g.fill(new RoundRectangle2D.Float(2, 2, 60, 60, 16, 16));
        // dos pantallas (la de arriba y la de abajo, como los dos teléfonos)
        g.setColor(new Color(255, 255, 255, 235));
        g.fill(new RoundRectangle2D.Float(12, 10, 40, 19, 6, 6));
        g.fill(new RoundRectangle2D.Float(12, 34, 40, 21, 6, 6));
        // un trazo de animación en la de abajo
        g.setColor(new Color(0x2F7BE0));
        g.setStroke(new BasicStroke(3.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Path2D.Float p = new Path2D.Float();
        p.moveTo(17, 49); p.curveTo(24, 36, 32, 52, 38, 42); p.curveTo(41, 37, 45, 39, 47, 44);
        g.draw(p);
        // fotogramas en la de arriba
        g.setColor(new Color(0x263238));
        for (int i = 0; i < 4; i++) g.fill(new RoundRectangle2D.Float(16 + i * 9, 15, 6, 9, 2, 2));
        g.dispose();
        return b;
    }
}
