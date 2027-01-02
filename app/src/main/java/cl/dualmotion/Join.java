package cl.dualmotion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Unir escenas: arma un documento nuevo con varias escenas una tras otra en una sola línea de tiempo. No toca las
 * escenas de origen (se leen de sus archivos y se copian los claves).
 *
 * Las capas que se llaman igual (y están en el mismo orden) siguen en la misma fila; las demás van en filas propias,
 * así lo de adelante y lo de atrás no cambia dentro de ninguna escena. Si una escena va a otra velocidad, sus claves
 * se reparten para que dure lo mismo, y sus símbolos pasan a una copia a la velocidad nueva.
 */
final class Join {
    final MDoc out = new MDoc();
    /** Fotogramas que ya ocupa lo unido. */
    private int end;

    Join(String name, int w, int h, int fps) {
        out.w = w; out.h = h; out.fps = fps; out.scene = name;
        out.layers.clear();
    }

    /** Símbolos, sonidos e imágenes: de cada uno vale el primero que llega (la biblioteca más nueva va primero). */
    void library(MDoc d) {
        for (MDoc.Symbol y : d.symbols) if (out.symbol(y.id) == null) out.symbols.add(y);
        for (MDoc.Sound s : d.sounds) if (out.sound(s.id) == null) out.sounds.add(s);
        for (MDoc.Image m : d.images) if (out.image(m.id) == null) out.images.add(m);
        out.symSeq = Math.max(out.symSeq, d.symSeq);
    }

    /** Pone la escena d a continuación. */
    void add(MDoc d) {
        library(d);
        final double r = out.fps / (double) d.fps;
        final int off = end, len = Math.max(1, scaled(d.length(), r));
        final int offMs = (int) Math.round(off * 1000.0 / out.fps), lenMs = (int) Math.round(len * 1000.0 / out.fps);
        int[] row = rows(d.layers);
        for (int i = 0; i < d.layers.size(); i++) {
            MDoc.Layer a = d.layers.get(i), L = out.layers.get(row[i]);
            if (a.audio) {
                for (MDoc.Clip c : a.clips) {
                    int n = Math.min(c.len, lenMs - c.at); // lo de una escena no sigue sonando en la otra
                    if (n <= 0) continue;
                    MDoc.Clip k = c.copy();
                    k.at += offMs; k.len = n;
                    L.clips.add(k);
                }
                continue;
            }
            if (off > 0) {
                MDoc.Key last = L.keys.lastEntry().getValue();
                last.tween = false; // no interpola hacia la escena siguiente
                if (L.len < off && !last.shapes.isEmpty()) L.keys.put(L.len, new MDoc.Key()); // donde terminaba, deja de verse
            }
            for (Map.Entry<Integer, MDoc.Key> e : a.keys.entrySet()) {
                MDoc.Key k = e.getValue().dup();
                if (r != 1) retime(k, d.fps, r);
                L.keys.put(off + scaled(e.getKey(), r), k);
            }
            L.len = off + Math.max(scaled(a.len, r), 1);
        }
        end += len;
    }

    MDoc done() {
        out.seq = out.layers.size() + 1;
        MDoc.version++;
        return out;
    }

    private static int scaled(int f, double r) { return r == 1 ? f : (int) Math.round(f * r); }

    /** Fila de cada capa de la escena: las de igual nombre, en el mismo orden, comparten (subsecuencia más larga). */
    private int[] rows(List<MDoc.Layer> b) {
        List<MDoc.Layer> a = out.layers;
        int n = a.size(), m = b.size();
        int[][] best = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) for (int j = m - 1; j >= 0; j--)
            best[i][j] = same(a.get(i), b.get(j)) ? best[i + 1][j + 1] + 1 : Math.max(best[i + 1][j], best[i][j + 1]);
        ArrayList<MDoc.Layer> all = new ArrayList<>();
        int[] row = new int[m];
        int i = 0, j = 0;
        while (i < n || j < m) {
            if (i < n && j < m && same(a.get(i), b.get(j))) { row[j++] = all.size(); all.add(a.get(i++)); }
            else if (j >= m || (i < n && best[i + 1][j] >= best[i][j + 1])) all.add(a.get(i++));
            else { row[j] = all.size(); all.add(blank(b.get(j++))); }
        }
        a.clear();
        a.addAll(all);
        return row;
    }

    private static boolean same(MDoc.Layer a, MDoc.Layer b) {
        return a.audio == b.audio && a.vis == b.vis && a.name.equals(b.name) && a.fx.looksLike(b.fx) && (!a.audio || a.vol == b.vol);
    }

    private static MDoc.Layer blank(MDoc.Layer b) {
        MDoc.Layer L = new MDoc.Layer();
        L.name = b.name; L.vis = b.vis; L.lock = b.lock; L.out = b.out; L.color = b.color; L.audio = b.audio; L.vol = b.vol;
        L.fx.copyFx(b.fx);
        L.keys.put(0, new MDoc.Key());
        return L;
    }

    // ---------------------------------------------------------------- escenas a otra velocidad
    /** Las instancias del clave pasan a la copia del símbolo que dura lo mismo a la velocidad nueva. */
    private void retime(MDoc.Key k, int fps, double r) {
        for (int i = 0; i < k.shapes.size(); i++) {
            MDoc.Shape s = k.shapes.get(i);
            if (!s.isInst()) continue;
            MDoc.Shape c = s.copy();
            c.sym = retimed(s.sym, fps, r);
            c.first = scaled(s.first, r);
            k.shapes.set(i, c);
        }
    }

    private final HashMap<String, String> copies = new HashMap<>();

    private String retimed(String id, int fps, double r) {
        MDoc.Symbol y = out.symbol(id);
        if (y == null) return id;
        int len = 0;
        for (MDoc.Layer L : y.layers) len = Math.max(len, L.len);
        if (len <= 1 && !nested(y)) return id; // no se mueve por dentro: sirve el mismo
        String key = id + ":" + fps, had = copies.get(key);
        if (had != null) return had;
        String nid = id + "v" + fps;
        while (out.symbol(nid) != null) nid += "x";
        copies.put(key, nid);
        MDoc.Symbol c = y.dup();
        c.id = nid; c.name = y.name + " (" + fps + " fps)";
        out.symbols.add(c);
        for (MDoc.Layer L : c.layers) {
            TreeMap<Integer, MDoc.Key> ks = new TreeMap<>();
            for (Map.Entry<Integer, MDoc.Key> e : L.keys.entrySet()) { retime(e.getValue(), fps, r); ks.put(scaled(e.getKey(), r), e.getValue()); }
            L.keys.clear();
            L.keys.putAll(ks);
            L.len = Math.max(1, scaled(L.len, r));
        }
        return nid;
    }

    private static boolean nested(MDoc.Symbol y) {
        for (MDoc.Layer L : y.layers) for (MDoc.Key k : L.keys.values()) for (MDoc.Shape s : k.shapes) if (s.isInst()) return true;
        return false;
    }
}
