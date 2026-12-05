package cl.dualmotion;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Lector de GIF (animados o no), en Java puro: entrega cada cuadro ya compuesto sobre el lienzo completo (con
 * transparencia y los modos de "desecho" del GIF), uno por uno, sin tener la animación entera en memoria.
 * Sirve para importar un GIF animado a la línea de tiempo (como Flash: un fotograma clave por cuadro).
 */
final class GifReader {
    interface Frame {
        /** argb: el lienzo completo (w×h) con este cuadro ya compuesto; delayMs: lo que dura. false = parar. */
        boolean frame(int index, int[] argb, int w, int h, int delayMs);
    }

    static final class Info { int w, h, frames; }

    private final InputStream in;
    private int w, h;
    private int[] gct;
    private int bg;

    private GifReader(InputStream in) { this.in = new BufferedInputStream(in, 1 << 16); }

    static boolean isGif(byte[] head) {
        return head != null && head.length >= 6 && head[0] == 'G' && head[1] == 'I' && head[2] == 'F' && head[3] == '8';
    }

    /** Recorre el GIF; maxFrames: corta después de tantos cuadros. Devuelve el tamaño y cuántos cuadros vio. */
    static Info read(InputStream in, int maxFrames, Frame cb) throws IOException {
        return new GifReader(in).run(maxFrames, cb);
    }

    private int u8() throws IOException {
        int b = in.read();
        if (b < 0) throw new IOException("GIF cortado");
        return b;
    }

    private int u16() throws IOException { return u8() | (u8() << 8); }

    private void skipBlocks() throws IOException {
        int n;
        while ((n = u8()) > 0) for (int i = 0; i < n; i++) u8();
    }

    private int[] table(int n) throws IOException {
        int[] t = new int[n];
        for (int i = 0; i < n; i++) t[i] = 0xFF000000 | (u8() << 16) | (u8() << 8) | u8();
        return t;
    }

    private Info run(int maxFrames, Frame cb) throws IOException {
        byte[] sig = new byte[6];
        for (int i = 0; i < 6; i++) sig[i] = (byte) u8();
        if (!isGif(sig)) throw new IOException("no es un GIF");
        w = u16(); h = u16();
        if (w <= 0 || h <= 0 || (long) w * h > 16_000_000L) throw new IOException("GIF demasiado grande");
        int flags = u8();
        bg = u8();
        u8(); // proporción
        if ((flags & 0x80) != 0) gct = table(1 << ((flags & 7) + 1));
        int[] canvas = new int[w * h];   // lo que se ve (empieza transparente)
        int[] saved = null;              // para el desecho "volver a lo anterior"
        int delay = 100, transIdx = -1, dispose = 0;
        Info info = new Info();
        info.w = w; info.h = h;
        while (true) {
            int b = in.read();
            if (b < 0 || b == 0x3B) break; // fin
            if (b == 0x21) { // extensión
                int label = u8();
                if (label == 0xF9) { // control de gráficos: tiempo, transparencia, desecho
                    int size = u8();
                    int pf = u8();
                    delay = u16() * 10;
                    int ti = u8();
                    for (int i = 4; i < size; i++) u8();
                    skipBlocks();
                    dispose = (pf >> 2) & 7;
                    transIdx = (pf & 1) != 0 ? ti : -1;
                } else skipBlocks();
                continue;
            }
            if (b != 0x2C) continue; // basura entre bloques: se ignora
            int ix = u16(), iy = u16(), iw = u16(), ih = u16();
            int lf = u8();
            int[] ct = (lf & 0x80) != 0 ? table(1 << ((lf & 7) + 1)) : gct;
            boolean interlace = (lf & 0x40) != 0;
            if (dispose == 3) saved = canvas.clone();
            byte[] idx = lzw(iw * ih);
            // el cuadro, encima de lo que había
            if (ct != null) {
                for (int row = 0; row < ih; row++) {
                    int sy = interlace ? deinterlace(row, ih) : row;
                    int y = iy + sy;
                    if (y < 0 || y >= h) continue;
                    for (int col = 0; col < iw; col++) {
                        int x = ix + col;
                        if (x < 0 || x >= w) continue;
                        int ci = idx[row * iw + col] & 0xFF;
                        if (ci == transIdx || ci >= ct.length) continue;
                        canvas[y * w + x] = ct[ci];
                    }
                }
            }
            info.frames++;
            if (!cb.frame(info.frames - 1, canvas, w, h, delay <= 10 ? 100 : delay)) break;
            if (info.frames >= maxFrames) break;
            // desecho para el siguiente cuadro
            if (dispose == 2) { // borrar el rectángulo a transparente
                for (int y = Math.max(0, iy); y < Math.min(h, iy + ih); y++)
                    for (int x = Math.max(0, ix); x < Math.min(w, ix + iw); x++) canvas[y * w + x] = 0;
            } else if (dispose == 3 && saved != null) {
                canvas = saved;
                saved = null;
            }
            delay = 100; transIdx = -1; dispose = 0;
        }
        return info;
    }

    /** Fila real de la fila "row" de un GIF entrelazado (pasadas 8, 8, 4, 2). */
    private static int deinterlace(int row, int ih) {
        int p1 = (ih + 7) / 8, p2 = (ih + 3) / 8, p3 = (ih + 1) / 4;
        if (row < p1) return row * 8;
        row -= p1;
        if (row < p2) return 4 + row * 8;
        row -= p2;
        if (row < p3) return 2 + row * 4;
        row -= p3;
        return 1 + row * 2;
    }

    /** Descomprime los índices de color de un cuadro (LZW de GIF). */
    private byte[] lzw(int npix) throws IOException {
        int minCode = u8();
        byte[] out = new byte[npix];
        if (minCode < 1 || minCode > 11) { skipBlocks(); return out; }
        int clear = 1 << minCode, eoi = clear + 1;
        short[] prefix = new short[4096];
        byte[] suffix = new byte[4096];
        byte[] stack = new byte[4097];
        int codeSize = minCode + 1, codeMask = (1 << codeSize) - 1, avail = clear + 2, old = -1;
        int first = 0, bits = 0, datum = 0, op = 0, sp = 0;
        for (int i = 0; i < clear; i++) { prefix[i] = 0; suffix[i] = (byte) i; }
        int blockLeft = 0;
        boolean done = false, terminated = false;
        while (op < npix && !done) {
            // juntar bits suficientes para un código
            while (bits < codeSize) {
                if (blockLeft == 0) {
                    blockLeft = u8();
                    if (blockLeft == 0) { done = true; terminated = true; break; }
                }
                datum |= u8() << bits;
                bits += 8;
                blockLeft--;
            }
            if (done) break;
            int code = datum & codeMask;
            datum >>>= codeSize;
            bits -= codeSize;
            if (code == clear) {
                codeSize = minCode + 1; codeMask = (1 << codeSize) - 1; avail = clear + 2; old = -1;
                continue;
            }
            if (code == eoi) { done = true; break; }
            if (old == -1) {
                if (code >= clear) break;
                out[op++] = suffix[code];
                old = code;
                first = code;
                continue;
            }
            int in0 = code;
            if (code >= avail) { stack[sp++] = (byte) first; code = old; }
            while (code >= clear) {
                if (code >= 4096 || sp >= 4096) { done = true; break; }
                stack[sp++] = suffix[code];
                code = prefix[code];
            }
            if (done) break;
            first = suffix[code] & 0xFF;
            stack[sp++] = (byte) first;
            if (avail < 4096) {
                prefix[avail] = (short) old;
                suffix[avail] = (byte) first;
                avail++;
                if ((avail & codeMask) == 0 && avail < 4096) { codeSize++; codeMask = (1 << codeSize) - 1; }
            }
            old = in0;
            while (sp > 0 && op < npix) out[op++] = stack[--sp];
            sp = 0;
        }
        // lo que quede del cuadro, hasta el bloque terminador (si no se leyó ya)
        if (!terminated) {
            for (int i = 0; i < blockLeft; i++) u8();
            skipBlocks();
        }
        return out;
    }
}
