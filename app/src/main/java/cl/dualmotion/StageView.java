package cl.dualmotion;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * La mesa de trabajo (escenario): donde se dibuja, se selecciona y se mueve.
 * Va en el extendido (o abajo en modo solo). Un dedo usa la herramienta; dos dedos mueven y hacen zoom.
 */
public final class StageView extends View {

    public interface Host {
        /** La goma del lápiz tocó (true) o se levantó (false): borrador mientras dura. */
        void penEraser(boolean on);
        MDoc doc();
        State st();
        /** Aplica la orden en el documento y la reenvía al otro teléfono. */
        void submit(JSONObject op);
        /** Cuentagotas: colores tomados de una forma. */
        void picked(int stroke, int fill, float width);
        /** Cambió la selección; inst = la instancia de símbolo si es lo único elegido. */
        /** first: el primero de lo elegido (para mostrar sus efectos), o null. */
        void selChanged(int n, MDoc.Shape inst, MDoc.Shape first);
        /** Doble toque en una instancia: editar su símbolo en el lugar. */
        void enterSymbol(int layer, int frame, int index);
        void exitSymbol();
        /** Herramienta Texto: tocar un texto (index) para cambiarlo, o un lugar vacío (index -1) para escribir uno
         *  nuevo con su esquina en x, y (coordenadas del clave). */
        void textAt(int index, float x, float y);
        int shownFrame();
        boolean playing();
        String status();
        void menu();
        /** Se copiaron formas (ver copySelection): quedan en el portapapeles de la app. */
        void copied(JSONObject shapes, boolean cut);
        /** Copiar o cortar con el fotograma entero elegido (su punto en la línea de tiempo), o copiar sin nada elegido. */
        void copyFrame(boolean cut);
        /** Botón derecho en la mesa (x, y en la mesa); any = hay algo elegido. */
        void contextMenu(float x, float y, boolean any);
    }

    private final Host host;
    private final float dp;

    // vista: punto del documento → pantalla = p * s + t
    private float s = 1, tx, ty;
    private boolean fitted;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stageP = new Paint();
    private final Paint shadowP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chipP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textP = new Paint(Paint.ANTI_ALIAS_FLAG);

    public StageView(Context c, Host h) {
        super(c);
        host = h;
        dp = c.getResources().getDisplayMetrics().density;
        stageP.setColor(0xFFFFFFFF);
        shadowP.setColor(0x22000000);
        textP.setTextSize(13 * dp);
        textP.setColor(Ui.INK);
        textP.setFakeBoldText(true);
    }

    // ---------------------------------------------------------------- vista
    public void fit() {
        MDoc d = host.doc();
        if (getWidth() == 0) return;
        float m = 24 * dp;
        s = Math.min((getWidth() - 2 * m) / d.w, (getHeight() - 2 * m - 30 * dp) / d.h);
        tx = (getWidth() - d.w * s) / 2;
        ty = (getHeight() - d.h * s) / 2 + 10 * dp;
        fitted = true;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (!fitted || (ow != 0 && (w > h) != (ow > oh))) fit(); // también al girar el teléfono
    }

    /** Al cambiar de tema se arma otra mesa: sigue con la misma vista, lo elegido y el trazo de la pluma a medias. */
    void takeFrom(StageView o) {
        s = o.s; tx = o.tx; ty = o.ty; fitted = o.fitted && o.getWidth() > 0;
        sel.addAll(o.sel); selL = o.selL; selK = o.selK; selF = o.selF; selN = o.selN; selFrame = o.selFrame;
        pen = o.pen; o.pen = null;
    }

    private float dx(float x) { return (x - tx) / s; }
    private float dy(float y) { return (y - ty) / s; }

    // ---------------------------------------------------------------- selección
    private final ArrayList<Integer> sel = new ArrayList<>();
    private int selL = -1, selK = -1;
    private int selF = -1, selN;  // fotograma y cantidad de formas del clave la última vez que la selección valía
    private boolean selFrame;     // se eligió el fotograma entero, tocando su punto en la línea de tiempo
    private float[] selPv;        // punto de giro elegido para lo seleccionado (coordenadas del clave); null = su centro

    public void clearSel() {
        selFrame = false; selPv = null;
        if (!sel.isEmpty()) { sel.clear(); notifySel(); }
        subIdx = -1; subCopy = null;
        invalidate();
    }

    /** Capas de la línea de tiempo en que se trabaja (la escena o el símbolo que se edita). */
    private List<MDoc.Layer> timeline() { return host.doc().timeline(host.st().sym); }

    private MDoc.Layer curLayer() {
        List<MDoc.Layer> T = timeline();
        int l = host.st().layer;
        return l >= 0 && l < T.size() ? T.get(l) : null;
    }

    private void notifySel() {
        MDoc.Key k = curKey();
        MDoc.Shape inst = null;
        if (sel.size() == 1 && k != null && sel.get(0) < k.shapes.size() && k.shapes.get(sel.get(0)).isInst())
            inst = k.shapes.get(sel.get(0));
        MDoc.Shape first = !sel.isEmpty() && k != null && sel.get(0) < k.shapes.size() ? k.shapes.get(sel.get(0)) : null;
        host.selChanged(sel.size(), inst, first);
    }

    /** Lo que se ve de la capa actual (en un intermedio de interpolación, lo interpolado). */
    private MDoc.Key curKey() {
        MDoc.Layer L = curLayer();
        return L == null ? null : MDoc.shown(L, host.st().frame);
    }

    /** La selección vale solo para el clave donde se hizo. */
    private void validateSel() {
        MDoc.Layer L = curLayer();
        int k = L == null ? -1 : MDoc.keyIndex(L, host.st().frame);
        MDoc.Key key = curKey();
        int n = key == null ? 0 : key.shapes.size(), f = host.st().frame;
        // al editar en medio de una interpolación se crea ahí un clave con las mismas formas: la selección sigue
        if (host.st().layer == selL && k != selK && k == f && f == selF && n == selN) selK = k;
        if (host.st().layer != selL || k != selK) {
            sel.clear(); selL = host.st().layer; selK = k; selFrame = false; selPv = null;
            notifySel();
        }
        selF = f; selN = n;
        for (int i = sel.size() - 1; i >= 0; i--) if (sel.get(i) >= n) sel.remove(i);
    }

    public int selCount() { return sel.size(); }

    private void setSel(ArrayList<Integer> list) {
        sel.clear();
        sel.addAll(list);
        selL = host.st().layer;
        MDoc.Layer L = curLayer();
        selK = L == null ? -1 : MDoc.keyIndex(L, host.st().frame);
        MDoc.Key key = curKey();
        selF = host.st().frame; selN = key == null ? 0 : key.shapes.size();
        selFrame = false; selPv = null;
        notifySel();
    }

    // ---------------------------------------------------------------- órdenes
    private JSONObject op(String name) {
        JSONObject o = new JSONObject();
        try {
            o.put("op", name); o.put("l", host.st().layer); o.put("f", host.st().frame);
            if (host.st().inSymbol()) o.put("sym", host.st().sym);
        } catch (JSONException ignored) { }
        return o;
    }

    private void submitSet(ArrayList<Integer> idx, ArrayList<MDoc.Shape> shapes) {
        if (idx.isEmpty()) return;
        JSONObject o = op("set");
        try {
            JSONArray is = new JSONArray(), ss = new JSONArray();
            for (int i = 0; i < idx.size(); i++) { is.put(idx.get(i)); ss.put(shapes.get(i).toJson()); }
            o.put("is", is); o.put("ss", ss);
        } catch (JSONException ignored) { }
        host.submit(o);
    }

    private void submitAdd(MDoc.Shape sh) {
        JSONObject o = op("add");
        try { o.put("s", sh.toJson()); } catch (JSONException ignored) { }
        host.submit(o);
        // la forma nueva queda en el clave de este fotograma: la selección se recalcula
        validateSel();
    }

    /** Cambia colores/grosor de lo seleccionado (cuando el principal los cambia). which: "s", "f" o "w". */
    public void styleSelection(String which) {
        validateSel();
        MDoc.Key k = curKey();
        if (k == null || sel.isEmpty()) return;
        State st = host.st();
        ArrayList<Integer> idx = new ArrayList<>();
        ArrayList<MDoc.Shape> ss = new ArrayList<>();
        for (int i : sel) {
            MDoc.Shape sh = k.shapes.get(i).copy();
            if (sh.isText()) { // el texto: su color es el de relleno; el trazo le pone un borde
                if ("f".equals(which)) sh.fill = st.fill;
                else if ("s".equals(which)) sh.stroke = st.stroke;
                else if ("w".equals(which)) sh.width = st.width;
                idx.add(i); ss.add(sh);
                continue;
            }
            if (sh.isObj()) continue; // los colores de un símbolo se cambian dentro de él; una imagen no tiene
            if ("s".equals(which)) { if (sh.brush) sh.stroke = st.fill != 0 ? st.fill : st.stroke; else sh.stroke = st.stroke; }
            else if ("f".equals(which)) { if (sh.brush) sh.stroke = st.fill != 0 ? st.fill : sh.stroke; else sh.fill = st.fill; }
            else if ("w".equals(which)) { sh.width = sh.brush ? st.width * 3 + 2 : st.width; }
            idx.add(i); ss.add(sh);
        }
        submitSet(idx, ss);
    }

    /** Selecciona todo lo del fotograma actual de la capa actual (al tocar su punto en la línea de tiempo). */
    public void selectAll() {
        validateSel();
        MDoc.Layer L = curLayer();
        MDoc.Key k = curKey();
        if (L == null || L.audio || k == null) return;
        if (L.lock) { Ui.toast(getContext(), "La capa está bloqueada"); return; }
        ArrayList<Integer> all = new ArrayList<>();
        for (int i = 0; i < k.shapes.size(); i++) all.add(i);
        setSel(all);
        selFrame = true;
        invalidate();
    }

    // ---------------------------------------------------------------- copiar, cortar y pegar
    /**
     * Copia o corta lo elegido. Las formas se guardan en coordenadas de la escena ({shapes:[…]}): al pegarlas en otro
     * fotograma, capa o símbolo quedan en el mismo lugar aunque allá el clave tenga otra pose.
     */
    public void copySelection(boolean cut) {
        if (host.playing()) return;
        validateSel();
        if (sel.isEmpty() && cut) { Ui.toast(getContext(), "Primero elige lo que quieres cortar"); return; }
        if (cut) { blocked = false; if (!editable()) return; }
        if (sel.isEmpty() || selFrame) host.copyFrame(cut);
        else {
            MDoc.Key k = curKey();
            Matrix m = toScene(curPose(), new Matrix());
            ArrayList<Integer> is = new ArrayList<>(sel);
            java.util.Collections.sort(is); // en el orden en que están, de atrás hacia adelante
            JSONObject c = new JSONObject();
            try {
                JSONArray ss = new JSONArray();
                for (int i : is) {
                    MDoc.Shape sh = k.shapes.get(i).copy();
                    sh.transform(m);
                    ss.put(sh.toJson());
                }
                c.put("shapes", ss);
            } catch (JSONException e) { return; }
            host.copied(c, cut);
        }
        if (cut) deleteSelection();
    }

    /** Pega formas copiadas y las deja elegidas: en su mismo lugar o, con at (punto de la mesa), centradas ahí. */
    public void pasteShapes(List<MDoc.Shape> shapes, float[] at) {
        if (host.playing() || shapes.isEmpty()) return;
        validateSel();
        blocked = false;
        if (!editable()) return;
        prepareLocal();
        Matrix m = new Matrix(inv); // escena → clave de destino
        if (at != null) {
            RectF all = null;
            for (MDoc.Shape sh : shapes) {
                RectF b = new RectF(Render.bounds(sh));
                if (all == null) all = b; else all.union(b);
            }
            m.preTranslate(dx(at[0]) - all.centerX(), dy(at[1]) - all.centerY());
        }
        MDoc.Key k = curKey();
        ArrayList<MDoc.Shape> put = new ArrayList<>();
        for (int n = 0; n < 50; n++) { // si ahí mismo ya hay una igual, se corre un poco para que se note
            put.clear();
            for (MDoc.Shape sh : shapes) { MDoc.Shape c = sh.copy(); c.transform(m); put.add(c); }
            if (at != null || !covered(k, put.get(0))) break;
            m.preTranslate(20, 20);
        }
        JSONObject o = op("addAll");
        try {
            JSONArray ss = new JSONArray();
            for (MDoc.Shape sh : put) ss.put(sh.toJson());
            o.put("ss", ss);
        } catch (JSONException e) { return; }
        int had = k == null ? 0 : k.shapes.size();
        host.submit(o);
        k = curKey();
        int now = k == null ? 0 : k.shapes.size();
        ArrayList<Integer> l = new ArrayList<>();
        // en la mesa del PC la orden vuelve después: ahí todavía no hay qué elegir
        if (now > had && now >= put.size()) for (int i = now - put.size(); i < now; i++) l.add(i);
        setSel(l);
        invalidate();
    }

    /** ¿Hay en el clave una forma igual y en el mismo lugar? */
    private static boolean covered(MDoc.Key k, MDoc.Shape s) {
        if (k != null) for (MDoc.Shape o : k.shapes) {
            if (o.n.length != s.n.length || o.fill != s.fill || o.stroke != s.stroke || !java.util.Objects.equals(o.sym, s.sym)
                    || !java.util.Objects.equals(o.img, s.img) || !java.util.Objects.equals(o.txt, s.txt)) continue;
            boolean same = true;
            for (int i = 0; i < s.n.length && same; i++) same = Math.abs(o.n[i] - s.n[i]) < 0.1f;
            if (same) return true;
        }
        return false;
    }

    /** Botón derecho: elige lo que está bajo el mouse (si no estaba elegido) y abre el menú ahí mismo. */
    @Override public boolean performContextClick(float x, float y) {
        if (host.playing() || pen != null) return true;
        validateSel();
        prepareLocal();
        float[] q = local(dx(x), dy(y));
        int i = Render.hitKey(curKey(), q[0], q[1], tol(), Render.HIT_FILL | Render.HIT_STROKE);
        if (i >= 0 && !sel.contains(i)) { ArrayList<Integer> l = new ArrayList<>(); l.add(i); setSel(l); }
        invalidate();
        host.contextMenu(x, y, !sel.isEmpty());
        return true;
    }

    /** Mueve lo seleccionado (flechas del teclado). */
    public void nudge(float dx, float dy) {
        validateSel();
        if (host.st().tool == State.FREE && whole()) { // transformación libre con todo elegido: se corre el dibujo entero del clave (su pose)
            MDoc.Pose p = curPose();
            if (p == null || !editable()) return;
            JSONObject o = op("xf");
            try {
                o.put("x", (double) (p.tx + dx)); o.put("y", (double) (p.ty + dy)); o.put("sx", (double) p.sx); o.put("sy", (double) p.sy);
                o.put("r", (double) p.rot); o.put("px", (double) p.px); o.put("py", (double) p.py);
            } catch (JSONException ignored) { }
            host.submit(o);
            invalidate();
            return;
        }
        if (sel.isEmpty() || !editable()) return;
        MDoc.Key k = curKey();
        if (k == null) return;
        if (selPv != null) { selPv[0] += dx; selPv[1] += dy; }
        ArrayList<MDoc.Shape> ss = new ArrayList<>();
        ArrayList<Integer> idx = new ArrayList<>();
        for (int i : sel) {
            if (i >= k.shapes.size()) continue;
            MDoc.Shape sh = k.shapes.get(i).copy();
            sh.translate(dx, dy);
            idx.add(i); ss.add(sh);
        }
        submitSet(idx, ss);
        invalidate();
    }

    public void deleteSelection() {
        validateSel();
        if (host.st().tool == State.FREE) cancelGesture(); // por si se estaba transformando
        if (sel.isEmpty()) { Ui.toast(getContext(), "No hay nada seleccionado"); return; }
        JSONObject o = op("del");
        try { o.put("is", new JSONArray(sel)); } catch (JSONException ignored) { }
        sel.clear();
        host.submit(o);
        notifySel();
    }

    public void orderSelection(boolean front) { orderSelection(front ? "front" : "back"); }

    /**
     * Ordena lo seleccionado: "front", "back", "up", "down". La selección sigue a los mismos elementos en su nuevo
     * lugar, así se puede tocar varias veces seguidas.
     */
    public void orderSelection(String to) {
        validateSel();
        if (sel.isEmpty()) { Ui.toast(getContext(), "Primero selecciona algo (herramienta Selección)"); return; }
        MDoc.Key k = curKey();
        int[] perm = k == null ? null : MDoc.reorder(k.shapes.size(), sel, to);
        if (perm == null) {
            Ui.toast(getContext(), "up".equals(to) || "front".equals(to) ? "Ya está adelante de todo" : "Ya está atrás de todo");
            return;
        }
        JSONObject o = op("order");
        try { o.put("is", new JSONArray(sel)); o.put("to", to); } catch (JSONException ignored) { }
        ArrayList<Integer> now = new ArrayList<>();
        for (int i = 0; i < perm.length; i++) if (sel.contains(perm[i])) now.add(i);
        host.submit(o);
        validateSel(); // si se creó un clave (intermedio de interpolación) la selección ya no vale
        if (!sel.isEmpty()) { sel.clear(); sel.addAll(now); }
        invalidate();
        notifySel();
    }

    /** Convierte lo seleccionado en un símbolo gráfico (queda una instancia en su lugar). */
    public void convertToSymbol() {
        validateSel();
        if (sel.isEmpty()) { Ui.toast(getContext(), "Selecciona primero lo que será el símbolo (herramienta Selección)"); return; }
        if (!editable()) return;
        JSONObject o = op("toSym");
        try {
            o.put("is", new JSONArray(sel));
            o.put("id", "y" + Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 1296), 36));
        } catch (JSONException ignored) { }
        sel.clear();
        host.submit(o);
        notifySel();
        Ui.toast(getContext(), "Símbolo gráfico creado: toca dos veces para animarlo por dentro");
    }

    /** Cómo se repite el símbolo elegido: 0 repetir, 1 una vez, 2 un solo fotograma. */
    public void setInstLoop(int mode, int first) {
        validateSel();
        MDoc.Key k = curKey();
        if (k == null) return;
        ArrayList<Integer> idx = new ArrayList<>();
        ArrayList<MDoc.Shape> ss = new ArrayList<>();
        for (int i : sel) {
            MDoc.Shape sh = k.shapes.get(i);
            if (!sh.isInst()) continue;
            sh = sh.copy();
            if (mode >= 0) sh.loop = mode;
            if (first >= 0) sh.first = first;
            idx.add(i); ss.add(sh);
        }
        if (idx.isEmpty()) { Ui.toast(getContext(), "Selecciona un símbolo"); return; }
        submitSet(idx, ss);
        notifySel();
    }

    /** Efectos (resplandor y sombra) para todo lo elegido: fx = {glow:{c,s,i}, shadow:{c,s,d,a}}. */
    public void setFx(JSONObject fx) {
        validateSel();
        MDoc.Key k = curKey();
        if (k == null || sel.isEmpty() || fx == null) { Ui.toast(getContext(), "Elige algo con la flecha"); return; }
        if (!editable()) return;
        ArrayList<Integer> idx = new ArrayList<>();
        ArrayList<MDoc.Shape> ss = new ArrayList<>();
        for (int i : sel) {
            if (i >= k.shapes.size()) continue;
            MDoc.Shape sh = k.shapes.get(i).copy();
            sh.setFx(fx);
            idx.add(i); ss.add(sh);
        }
        submitSet(idx, ss);
        notifySel();
    }

    /** Separar (como Modificar › Separar de Flash): el símbolo elegido vuelve a ser dibujo normal. */
    public void breakApart() {
        validateSel();
        MDoc.Key k = curKey();
        ArrayList<Integer> is = new ArrayList<>();
        if (k != null) for (int i : sel) if (k.shapes.get(i).isInst()) is.add(i);
        if (is.isEmpty()) { Ui.toast(getContext(), "Selecciona un símbolo"); return; }
        if (!editable()) return;
        JSONObject o = op("breakApart");
        try { o.put("is", new JSONArray(is)); } catch (JSONException ignored) { }
        sel.clear();
        host.submit(o);
        notifySel();
        Ui.toast(getContext(), "Separado: ahora es dibujo normal (↶ para deshacer)");
    }

    /** Entra a editar el símbolo seleccionado (como el doble toque). */
    public void editSelectedSymbol() {
        validateSel();
        MDoc.Key k = curKey();
        if (k != null && sel.size() == 1 && k.shapes.get(sel.get(0)).isInst()) enter(sel.get(0));
        else Ui.toast(getContext(), "Selecciona un símbolo");
    }

    private void enter(int i) {
        MDoc.Layer L = curLayer();
        int kf = L == null ? -1 : MDoc.keyIndex(L, host.st().frame);
        sel.clear();
        notifySel();
        host.enterSymbol(host.st().layer, host.st().frame, i);
        if (kf < 0) invalidate();
    }

    /** Al cambiar de herramienta: termina el trazado de la pluma. */
    public void toolChanged() {
        if (pen != null) finishPen(false);
        subIdx = -1; subCopy = null;
        if (host.st().tool == State.FREE && !host.playing()) {
            validateSel();
            MDoc.Key k = curKey();
            if (sel.isEmpty() && k != null && !k.shapes.isEmpty())
                Ui.toast(getContext(), "Toca lo que quieres transformar. Para todo el fotograma, toca su punto en la línea de tiempo");
        }
        invalidate();
    }

    // ---------------------------------------------------------------- dibujo
    private final RectF tmp = new RectF();
    private final RectF chipMenu = new RectF(), chipFit = new RectF(), chipDone = new RectF(), chipCancel = new RectF(),
            chipBack = new RectF();

    @Override protected void onDraw(Canvas c) {
        MDoc d = host.doc();
        State st = host.st();
        int f = host.shownFrame();
        boolean playing = host.playing();
        if (!playing) validateSel();
        // capas guardadas como imagen: si nada cambió (solo se mueve el dedo), no se redibuja todo el dibujo
        boolean canCache = !playing && !st.inSymbol() && getWidth() > 0 && getHeight() > 0;
        String key = canCache ? cacheKey(d, st, f) : null;
        if (canCache && key.equals(cacheKey) && backBmp != null) {
            boolean curOk = curCacheable(st);
            c.drawBitmap(backBmp, 0, 0, null);
            if (curOk && curBmp != null) c.drawBitmap(curBmp, 0, 0, null);
            c.save();
            c.translate(tx, ty);
            c.scale(s, s);
            float hair = 1f / s;
            Render.use(d);
            if (!curOk || curBmp == null) {
                int i = st.layer;
                if (i >= 0 && i < d.layers.size()) drawLayer(c, d.layers, i, st, f, false, hair);
            }
            c.restore();
            if (frontBmp != null) c.drawBitmap(frontBmp, 0, 0, null);
            c.save();
            c.translate(tx, ty);
            c.scale(s, s);
            drawOverlayPart(c, d, st, hair);
            drawSelection(c, st, hair);
            c.restore();
            drawChips(c, false);
            return;
        }
        if (canCache) { removeCallbacks(cacheR); postDelayed(cacheR, 120); }
        c.drawColor(Ui.WORK);

        c.save();
        c.translate(tx, ty);
        c.scale(s, s);
        float hair = 1f / s;
        // sombra suave: tres rectángulos transparentes superpuestos
        for (int k = 1; k <= 3; k++)
            c.drawRect(k * 2 * hair, k * 3 * hair, d.w + k * 2 * hair, d.h + k * 3 * hair, shadowP);
        c.drawRect(0, 0, d.w, d.h, stageP);
        Render.use(d);
        boolean inSym = st.inSymbol() && !playing;
        List<MDoc.Layer> T = inSym ? timeline() : d.layers;
        if (inSym) {
            // editar en el lugar: la escena atenuada detrás y el símbolo encima, donde está su instancia
            c.saveLayerAlpha(null, 0x55);
            java.util.List<State.Level> ch = st.chain();
            Render.skip(levelInst(d, ch.get(0)));
            Render.frame(c, d, st.rootFrame(), true, false, hair);
            Render.skip(null);
            if (ch.size() > 1) { // símbolo dentro de símbolo: también el símbolo de afuera, atenuado, sin la instancia
                c.save();
                c.concat(chainMatrix(ch, ch.size() - 1, mtx2));
                State.Level pv = ch.get(ch.size() - 1);
                Render.skip(levelInst(d, pv));
                Render.timeline(c, d.timeline(pv.psym), pv.pf, true, false, 0, hair);
                Render.skip(null);
                c.restore();
            }
            c.restore();
            c.save();
            c.concat(base(mtx2));
        }
        boolean onion = st.onion && !playing;
        for (int i = T.size() - 1; i >= 0; i--) {
            if (onion) Render.onionLayer(c, T.get(i), f, 2, hair); // cada capa, su cebolla justo debajo
            drawLayer(c, T, i, st, f, playing, hair);
        }

        if (!playing) drawOverlayPart(c, d, st, hair);
        if (inSym) {
            // punto de registro del símbolo (su centro)
            p(Paint.Style.STROKE, Ui.MARK, 1.5f * hair);
            c.drawLine(-8 * dp * hair, 0, 8 * dp * hair, 0, p);
            c.drawLine(0, -8 * dp * hair, 0, 8 * dp * hair, p);
            c.restore();
        }
        if (!playing) drawSelection(c, st, hair);
        c.restore();

        drawChips(c, playing);
    }

    private final Matrix mtx = new Matrix(), mtx2 = new Matrix(), inv = new Matrix(), invBase = new Matrix();

    /** Una capa de la mesa; la actual (sin reproducir) con lo que se está moviendo, borrando o editando. */
    private void drawLayer(Canvas c, List<MDoc.Layer> T, int i, State st, int f, boolean playing, float hair) {
        MDoc.Layer L = T.get(i);
        if (!L.vis || L.audio) return;
        MDoc.Pose ps = i == st.layer && !playing ? curPose() : MDoc.pose(L, f);
        if (ps == null) return;
        int outline = L.out ? L.color : 0;
        if (i != st.layer || playing) { Render.layer(c, L, ps, 0, outline, 1.5f * hair); return; }
        int save = ps.alpha < 1 && outline == 0 ? c.saveLayerAlpha(null, Math.round(ps.alpha * 255)) : c.save();
        if (Render.layerFxOn(L, 0, outline) && !ps.key.shapes.isEmpty()) Render.under(c, L.fx, null, q -> drawCurrent(q, ps, outline, hair));
        drawCurrent(c, ps, outline, hair);
        c.restoreToCount(save);
    }

    /** El dibujo de la capa actual (sin el alfa del clave), con lo que se está moviendo, borrando o transformando. */
    private void drawCurrent(Canvas c, MDoc.Pose ps, int outline, float hair) {
        MDoc.Key k = ps.key;
        int save = c.save();
        c.concat(Render.matrix(ps, mtx));
        Render.at(ps.frame - ps.keyFrame);
        float lh = 1.5f * hair / poseScale(ps);
        Matrix xf = xfPose != null && xfSel && xfMode != 4 ? selDelta() : null; // solo se transforma lo elegido
        for (int j = 0; j < k.shapes.size(); j++) {
            MDoc.Shape sh = k.shapes.get(j);
            if (j == subIdx && subCopy != null) sh = subCopy;
            if (xf != null && sel.contains(j)) { sh = sh.copy(); sh.transform(xf); }
            boolean mv = moving && sel.contains(j);
            if (erasing.contains(j)) { c.saveLayerAlpha(null, 0x40); Render.shape(c, sh, 0, outline, lh); c.restore(); continue; }
            if (mv) { c.save(); c.translate(mdx, mdy); }
            Render.shape(c, sh, 0, outline, lh);
            if (mv) c.restore();
        }
        c.restoreToCount(save);
    }

    /** Lo que va encima de la capa actual (trazo en curso, selección, nodos…), en sus coordenadas. */
    private void drawOverlayPart(Canvas c, MDoc d, State st, float hair) {
        MDoc.Pose cp = curPose();
        c.save();
        if (cp != null) { c.concat(Render.matrix(cp, mtx)); Render.at(cp.frame - cp.keyFrame); }
        drawOverlay(c, d, st, hair / poseScale(cp));
        c.restore();
        if (st.tool == State.FREE) drawFreeBox(c, hair);
    }

    // ---------------------------------------------------------------- capas guardadas como imagen
    /*
     * Mientras se dibuja, lo de abajo (fondo, papel cebolla y capas de abajo), la capa actual y las capas de arriba
     * se guardan en tres imágenes del tamaño de la pantalla. Cada cuadro solo pega esas imágenes y dibuja encima lo
     * que se está haciendo con el dedo: con dibujos pesados o con efectos ya no se redibuja todo a cada movimiento.
     * Se rehacen (120 ms después) cuando cambia el documento, el fotograma, la capa, el zoom o llega una imagen.
     */
    private android.graphics.Bitmap backBmp, curBmp, frontBmp;
    private String cacheKey;

    private String cacheKey(MDoc d, State st, int f) {
        return d.version + "|" + f + "|" + st.layer + "|" + tx + "|" + ty + "|" + s + "|" + st.onion + "|"
                + getWidth() + "x" + getHeight() + "|" + Images.gen + "|" + d.layers.size();
    }

    /** La capa actual se puede pegar como imagen si no se está moviendo, borrando ni transformando nada de ella. */
    private boolean curCacheable(State st) {
        return !moving && erasing.isEmpty() && subCopy == null && xfPose == null && st.tool != State.FREE;
    }

    private final Runnable cacheR = this::buildCache;

    private void buildCache() {
        MDoc d = host.doc();
        State st = host.st();
        if (host.playing() || st.inSymbol() || getWidth() <= 0 || getHeight() <= 0) return;
        int f = host.shownFrame();
        String key = cacheKey(d, st, f);
        if (key.equals(cacheKey)) return;
        int w = getWidth(), h = getHeight();
        try {
            backBmp = bmp(backBmp, w, h);
            curBmp = bmp(curBmp, w, h);
            frontBmp = bmp(frontBmp, w, h);
        } catch (OutOfMemoryError e) { dropCache(); return; }
        float hair = 1f / s;
        Render.use(d);
        List<MDoc.Layer> T = d.layers;
        int cur = st.layer;
        // abajo: fondo, sombra del escenario, escenario, papel cebolla y capas de abajo
        Canvas c = new Canvas(backBmp);
        c.drawColor(Ui.WORK);
        c.translate(tx, ty);
        c.scale(s, s);
        for (int k = 1; k <= 3; k++)
            c.drawRect(k * 2 * hair, k * 3 * hair, d.w + k * 2 * hair, d.h + k * 3 * hair, shadowP);
        c.drawRect(0, 0, d.w, d.h, stageP);
        for (int i = T.size() - 1; i > cur; i--) {
            if (st.onion) Render.onionLayer(c, T.get(i), f, 2, hair);
            drawLayer(c, T, i, st, f, false, hair);
        }
        // la cebolla de la capa actual va encima de las de abajo (y debajo de la capa misma)
        if (st.onion && cur >= 0 && cur < T.size()) Render.onionLayer(c, T.get(cur), f, 2, hair);
        // la capa actual, tal como está guardada (sin nada moviéndose)
        curBmp.eraseColor(0);
        c = new Canvas(curBmp);
        c.translate(tx, ty);
        c.scale(s, s);
        if (cur >= 0 && cur < T.size()) {
            MDoc.Layer L = T.get(cur);
            MDoc.Pose ps = L.vis && !L.audio ? MDoc.pose(L, f) : null;
            if (ps != null) Render.layer(c, L, ps, 0, L.out ? L.color : 0, 1.5f * hair);
        }
        // arriba: las capas de encima
        frontBmp.eraseColor(0);
        c = new Canvas(frontBmp);
        c.translate(tx, ty);
        c.scale(s, s);
        for (int i = Math.min(cur, T.size()) - 1; i >= 0; i--) {
            if (st.onion) Render.onionLayer(c, T.get(i), f, 2, hair);
            drawLayer(c, T, i, st, f, false, hair);
        }
        cacheKey = key;
        invalidate();
    }

    private static android.graphics.Bitmap bmp(android.graphics.Bitmap b, int w, int h) {
        if (b != null && b.getWidth() == w && b.getHeight() == h) return b;
        return android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
    }

    private void dropCache() {
        removeCallbacks(cacheR);
        backBmp = curBmp = frontBmp = null;
        cacheKey = null;
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        dropCache();
    }

    /** La instancia de un nivel (en su escena o símbolo de afuera), o null si ya no existe. */
    private static MDoc.Shape levelInst(MDoc d, State.Level v) {
        java.util.List<MDoc.Layer> T = d.timeline(v.psym);
        if (v.pl < 0 || v.pl >= T.size()) return null;
        MDoc.Pose pp = MDoc.pose(T.get(v.pl), v.pf);
        if (pp == null || v.pi < 0 || v.pi >= pp.key.shapes.size()) return null;
        MDoc.Shape sh = pp.key.shapes.get(v.pi);
        return sh.isInst() && v.sym.equals(sh.sym) ? sh : null;
    }

    /** Matriz de los primeros n niveles: coordenadas del símbolo de ese nivel → escena. */
    private Matrix chainMatrix(java.util.List<State.Level> ch, int n, Matrix out) {
        out.reset();
        MDoc d = host.doc();
        Matrix m = new Matrix();
        for (int i = 0; i < n; i++) {
            State.Level v = ch.get(i);
            MDoc.Shape inst = levelInst(d, v);
            if (inst == null) { out.reset(); return out; }
            MDoc.Pose pp = MDoc.pose(d.timeline(v.psym).get(v.pl), v.pf);
            Render.matrix(pp, m);
            m.preConcat(Render.objMatrix(inst));
            m.preTranslate(inst.n[0], inst.n[1]);
            out.preConcat(m);
        }
        return out;
    }

    /** La instancia por la que se entró a editar el símbolo (null si se está en la escena o ya no existe). */
    private MDoc.Shape editInst() {
        State st = host.st();
        if (!st.inSymbol()) return null;
        java.util.List<State.Level> ch = st.chain();
        return levelInst(host.doc(), ch.get(ch.size() - 1));
    }

    /** Matriz del símbolo que se edita en el lugar → escena (identidad si se está en la escena). Con símbolos
     *  dentro de símbolos, encadena las instancias de todos los niveles. */
    private Matrix base(Matrix out) {
        State st = host.st();
        if (!st.inSymbol() || editInst() == null) { out.reset(); return out; }
        java.util.List<State.Level> ch = st.chain();
        return chainMatrix(ch, ch.size(), out);
    }

    /** Punto de la escena → coordenadas del símbolo que se edita (o la escena). */
    private float[] toBase(float x, float y) {
        pt[0] = x; pt[1] = y;
        invBase.mapPoints(pt);
        return pt;
    }
    private final float[] pt = new float[2];

    /** Pose de la capa actual en el fotograma que se ve (o la que se está transformando). */
    private MDoc.Pose curPose() {
        if (xfPose != null && !xfSel) return xfPose;
        MDoc.Layer L = curLayer();
        return L == null ? null : MDoc.pose(L, host.shownFrame());
    }

    private static float poseScale(MDoc.Pose p) {
        return p == null ? 1 : Math.max(0.01f, (Math.abs(p.sx) + Math.abs(p.sy)) / 2);
    }

    /** Punto del documento → coordenadas propias de la capa actual (deshace su transformación). */
    private void prepareLocal() {
        Matrix b = base(mtx2);
        b.invert(invBase);
        MDoc.Pose p = curPose();
        Matrix full = new Matrix();
        if (p != null) Render.matrix(p, full);
        full.postConcat(b);
        full.invert(inv);
        Render.use(host.doc());
        if (p != null) Render.at(p.frame - p.keyFrame);
    }

    private float[] local(float x, float y) {
        pt[0] = x; pt[1] = y;
        inv.mapPoints(pt);
        return pt;
    }

    private void drawOverlay(Canvas c, MDoc d, State st, float hair) {
        MDoc.Key k = curKey();
        if (k != null && st.tool == State.SUB) for (int i : sel) {
            if (i >= k.shapes.size() || k.shapes.get(i).isObj()) continue;
            drawNodes(c, i == subIdx && subCopy != null ? subCopy : k.shapes.get(i), hair, -1);
        }
        if (temp != null && temp.brush && pts != null && Brush.hasPressure(pts)) drawPressurePreview(c);
        else if (temp != null) Render.shape(c, temp, 0, 0, hair);
        drawJoins(c, st, hair);
        if (pen != null) {
            MDoc.Shape ps = penShape(false);
            Render.shape(c, ps, 0, 0, hair);
            drawNodes(c, ps, hair, 0);
        }
    }

    /** Coordenadas propias de la capa actual → escena (su pose y, dentro de un símbolo, la de sus instancias). */
    private Matrix toScene(MDoc.Pose cp, Matrix out) {
        out.reset();
        if (cp != null) Render.matrix(cp, out);
        out.postConcat(base(mtx2));
        return out;
    }

    /**
     * Los cuadros de la selección: el punteado de lo elegido y el que se arrastra para elegir. Van en coordenadas de
     * la escena, para que queden derechos aunque el clave esté girado con Transformación libre.
     */
    private void drawSelection(Canvas c, State st, float hair) {
        MDoc.Key k = curKey();
        if (k != null && !sel.isEmpty() && (st.tool == State.SEL || st.tool == State.SUB)) {
            MDoc.Pose cp = curPose();
            Matrix m = toScene(cp, new Matrix());
            if (moving) m.preTranslate(mdx, mdy);
            if (cp != null) Render.at(cp.frame - cp.keyFrame);
            p.setStyle(Paint.Style.STROKE);
            p.setColor(Ui.BLUE);
            p.setStrokeWidth(1.5f * hair);
            p.setPathEffect(new DashPathEffect(new float[]{5 * hair, 4 * hair}, 0));
            for (int i : sel) {
                if (i >= k.shapes.size()) continue;
                RectF b = Render.boundsIn(i == subIdx && subCopy != null ? subCopy : k.shapes.get(i), m);
                b.inset(-3 * hair, -3 * hair);
                c.drawRect(b, p);
            }
            p.setPathEffect(null);
        }
        if (marquee) {
            RectF r = marqueeRect();
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x222F7BE0);
            c.drawRect(r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setColor(Ui.BLUE);
            p.setStrokeWidth(hair);
            c.drawRect(r, p);
        }
    }

    /** El cuadro que se arrastra para elegir, en la escena. */
    private RectF marqueeRect() {
        return new RectF(Math.min(mqx0, mqx), Math.min(mqy0, mqy), Math.max(mqx0, mqx), Math.max(mqy0, mqy));
    }

    private void drawNodes(Canvas c, MDoc.Shape sh, float hair, int highlight) {
        float r = 4.5f * dp * hair, hr = 3.5f * dp * hair;
        p.setStrokeWidth(hair * 1.2f);
        for (int i = 0; i < sh.count(); i++) {
            float x = sh.n[i * 6], y = sh.n[i * 6 + 1];
            float ix = sh.n[i * 6 + 2], iy = sh.n[i * 6 + 3], ox = sh.n[i * 6 + 4], oy = sh.n[i * 6 + 5];
            p.setStyle(Paint.Style.STROKE);
            p.setColor(Ui.BLUE);
            if (ix != x || iy != y) { c.drawLine(x, y, ix, iy, p); c.drawCircle(ix, iy, hr, p); }
            if (ox != x || oy != y) { c.drawLine(x, y, ox, oy, p); c.drawCircle(ox, oy, hr, p); }
            float rr = i == highlight ? r * 1.6f : r;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            c.drawRect(x - rr, y - rr, x + rr, y + rr, p);
            p.setStyle(Paint.Style.STROKE);
            p.setColor(i == highlight ? Ui.ORANGE : Ui.BLUE);
            c.drawRect(x - rr, y - rr, x + rr, y + rr, p);
        }
    }

    private void chip(Canvas c, RectF r, String text, boolean dark) {
        chipP.setStyle(Paint.Style.FILL);
        chipP.setColor(dark ? Ui.GLASS_ON : Ui.GLASS);
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, chipP);
        chipP.setStyle(Paint.Style.STROKE);
        chipP.setStrokeWidth(dp);
        chipP.setColor(Ui.GLASS_LINE);
        c.drawRoundRect(r, r.height() / 2, r.height() / 2, chipP);
        textP.setColor(dark ? 0xFFFFFFFF : Ui.INK);
        float tw = textP.measureText(text);
        c.drawText(text, r.centerX() - tw / 2, r.centerY() + textP.getTextSize() * 0.35f, textP);
    }

    private void drawChips(Canvas c, boolean playing) {
        float h = 30 * dp, m = 10 * dp;
        String st = host.status();
        float w = textP.measureText(st) + 28 * dp;
        tmp.set(m, m, m + w, m + h);
        chip(c, tmp, st, false);
        if (host.st().inSymbol() && !playing) {
            String b = "↩ " + host.doc().scene;
            float bw = textP.measureText(b) + 28 * dp;
            chipBack.set(m + w + 8 * dp, m, m + w + 8 * dp + bw, m + h);
            chip(c, chipBack, b, true);
        } else chipBack.setEmpty();
        if (!MotionActivity.desk) { // el PC tiene su barra de menús arriba
            chipMenu.set(getWidth() - m - h * 1.4f, m, getWidth() - m, m + h);
            chip(c, chipMenu, "☰", false);
        }
        String z = Math.round(s * 100) + " %";
        float zw = textP.measureText(z) + 28 * dp;
        chipFit.set(getWidth() - m - zw, getHeight() - m - h, getWidth() - m, getHeight() - m);
        chip(c, chipFit, z, false);
        if (pen != null && !playing) {
            float bw = 120 * dp;
            chipDone.set(getWidth() / 2f - bw - 6 * dp, getHeight() - m - h, getWidth() / 2f - 6 * dp, getHeight() - m);
            chipCancel.set(getWidth() / 2f + 6 * dp, getHeight() - m - h, getWidth() / 2f + 6 * dp + bw, getHeight() - m);
            chip(c, chipDone, "✓ Terminar", true);
            chip(c, chipCancel, "✕ Cancelar", false);
        } else { chipDone.setEmpty(); chipCancel.setEmpty(); }
    }

    // ---------------------------------------------------------------- toque
    private boolean pinching, gesture, blocked;
    private float pd0, ps0, pmx, pmy, pdocX, pdocY;
    private float sx, sy, cx, cy;          // inicio y punto actual (documento)
    private float mqx0, mqy0, mqx, mqy;    // inicio y punto actual del cuadro de selección (escena)
    private float lsx, lsy;                // último punto en pantalla (mano)
    private boolean moving, marquee, dragged;
    private float mdx, mdy;
    private MDoc.Shape temp;
    private ArrayList<float[]> pts;
    private final HashSet<Integer> erasing = new HashSet<>();
    private ArrayList<float[]> pen;        // nodos de la pluma en construcción
    private boolean penClosing, penFinishing, penNew;
    private int subIdx = -1, subNode = -1, subPart;
    private long lastTap;
    private boolean ghost;
    private int lastTapI = -2, lastHit = -1;
    private MDoc.Shape subCopy;

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (e.getPointerCount() >= 2) {
            if (!pinching) { cancelGesture(); pinchStart(e); }
            else pinchMove(e);
            return true;
        }
        if (pinching) {
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) pinching = false;
            return true;
        }
        float x = e.getX(), y = e.getY();
        pressure = pressureOf(e);
        shift = (e.getMetaState() & android.view.KeyEvent.META_SHIFT_ON) != 0;
        // la goma del lápiz (tableta o lápiz que la tenga): borra mientras se usa, después vuelve la herramienta
        if (a == MotionEvent.ACTION_DOWN && e.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER && host.st().tool != State.ERASER) {
            host.penEraser(true);
            penErasing = true;
        }
        if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && penErasing) {
            penErasing = false;
            post(() -> host.penEraser(false));
        }
        // toques que no son del usuario dibujando (como en DUAL-Draw): la palma o el canto de la mano (toque muy
        // ancho) y los que empiezan pegados al borde (la unión entre los teléfonos, la mano que los sostiene)
        if (a == MotionEvent.ACTION_DOWN) {
            float mm = getResources().getDisplayMetrics().xdpi / 25.4f;
            boolean finger = e.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER;
            boolean edge = x < 4 * dp || y < 4 * dp || x > getWidth() - 4 * dp || y > getHeight() - 4 * dp;
            ghost = finger && (e.getTouchMajor() > 20 * mm || edge);
        }
        if (ghost) {
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) ghost = false;
            return true;
        }
        mqx = dx(x); mqy = dy(y);
        if (a == MotionEvent.ACTION_DOWN) {
            mqx0 = mqx; mqy0 = mqy;
            if (chipMenu.contains(x, y)) { host.menu(); return true; }
            if (chipFit.contains(x, y)) { fit(); return true; }
            if (chipDone.contains(x, y)) { finishPen(false); return true; }
            if (chipCancel.contains(x, y)) { pen = null; invalidate(); return true; }
            if (host.playing()) return true;
            gesture = true;
            blocked = false;
            lsx = x; lsy = y;
            if (chipBack.contains(x, y)) { host.exitSymbol(); return true; }
            prepareLocal();
            if (host.st().tool == State.FREE) { float[] b = toBase(dx(x), dy(y)); freeDown(b[0], b[1]); invalidate(); return true; }
            float[] q = local(dx(x), dy(y));
            down(q[0], q[1]);
        } else if (!gesture) {
            return true;
        } else if (a == MotionEvent.ACTION_MOVE) {
            if (host.st().tool == State.FREE) { float[] b = toBase(dx(x), dy(y)); freeMove(b[0], b[1]); }
            else { float[] q = local(dx(x), dy(y)); move(q[0], q[1], x, y); }
            lsx = x; lsy = y;
        } else if (a == MotionEvent.ACTION_UP) {
            gesture = false;
            int tool = host.st().tool;
            // un toque cortísimo sin mover el dedo no deja un punto con el lápiz o el pincel (suele ser un roce);
            // para hacer un punto a propósito basta mantener el dedo un instante
            if ((tool == State.PENCIL || tool == State.BRUSH) && !dragged && e.getEventTime() - e.getDownTime() < 120) {
                cancelGesture();
                return true;
            }
            if (tool == State.FREE) freeUp();
            else { float[] q = local(dx(x), dy(y)); up(q[0], q[1]); }
        } else if (a == MotionEvent.ACTION_CANCEL) {
            cancelGesture();
        }
        invalidate();
        return true;
    }

    private void pinchStart(MotionEvent e) {
        pinching = true;
        pd0 = Math.max(1, dist(e));
        ps0 = s;
        pmx = (e.getX(0) + e.getX(1)) / 2;
        pmy = (e.getY(0) + e.getY(1)) / 2;
        pdocX = dx(pmx); pdocY = dy(pmy);
    }

    private void pinchMove(MotionEvent e) {
        float mx = (e.getX(0) + e.getX(1)) / 2, my = (e.getY(0) + e.getY(1)) / 2;
        s = Math.max(0.05f, Math.min(30f, ps0 * dist(e) / pd0));
        tx = mx - pdocX * s;
        ty = my - pdocY * s;
        invalidate();
    }

    private static float dist(MotionEvent e) {
        return (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
    }

    private void cancelGesture() {
        gesture = false;
        moving = marquee = false;
        temp = null; pts = null;
        erasing.clear();
        subCopy = null; subNode = -1;
        xfPose = null; xfMode = 0;
        if (pen != null && penNew && !pen.isEmpty()) pen.remove(pen.size() - 1);
        penNew = penClosing = penFinishing = false;
        invalidate();
    }

    /** ¿Se puede editar la capa actual? Si no, avisa una vez por gesto. */
    private boolean editable() {
        MDoc.Layer L = curLayer();
        if (L != null && L.vis && !L.lock && !L.audio) return true;
        if (!blocked) Ui.toast(getContext(), L == null ? "No hay capa" : L.audio ? "Es una capa de sonido: elige una capa de dibujo"
                : !L.vis ? "La capa está oculta" : "La capa está bloqueada");
        blocked = true;
        return false;
    }

    private float tol() { return 12 * dp / s; }

    private void down(float x, float y) {
        State st = host.st();
        sx = cx = x; sy = cy = y;
        dragged = false;
        switch (st.tool) {
            case State.HAND: return;
            case State.SEL: {
                if (curLayer() == null) return;
                MDoc.Key k = curKey();
                int i = Render.hitKey(k, x, y, tol(), Render.HIT_FILL | Render.HIT_STROKE);
                lastHit = i;
                if (i >= 0) {
                    if (!sel.contains(i)) { ArrayList<Integer> l = new ArrayList<>(); l.add(i); setSel(l); }
                    moving = true; mdx = mdy = 0;
                } else marquee = true;
                return;
            }
            case State.SUB: subDown(x, y); return;
            case State.PEN: penDown(x, y); return;
            case State.LINE: case State.RECT: case State.OVAL:
                if (!editable()) return;
                temp = new MDoc.Shape();
                return;
            case State.PENCIL: case State.BRUSH:
                if (!editable()) return;
                pts = new ArrayList<>();
                pts.add(new float[]{x, y, pressure});
                temp = new MDoc.Shape();
                freehandShape();
                return;
            case State.ERASER:
                if (!editable()) return;
                if (st.eraseMode == Brush.E_FAUCET) { eraseAt(x, y); return; }
                pts = new ArrayList<>();
                pts.add(new float[]{x, y});
                temp = eraserPreview();
                return;
            case State.BUCKET: case State.INK: case State.DROPPER: case State.TEXT:
                return; // actúan al soltar
        }
    }

    private void move(float x, float y, float sxp, float syp) {
        State st = host.st();
        if (Math.hypot((x - sx) * s, (y - sy) * s) > 6 * dp) dragged = true;
        cx = x; cy = y;
        switch (st.tool) {
            case State.HAND:
                tx += sxp - lsx; ty += syp - lsy;
                return;
            case State.SEL:
                if (moving) { mdx = x - sx; mdy = y - sy; }
                return;
            case State.SUB: subMove(x, y); return;
            case State.PEN: penMove(x, y); return;
            case State.LINE: case State.RECT: case State.OVAL:
                if (temp != null) buildPrimitive(st.tool);
                return;
            case State.PENCIL: case State.BRUSH:
                if (pts == null) return;
                float[] last = pts.get(pts.size() - 1);
                if (Math.hypot(x - last[0], y - last[1]) * s >= 2 * dp) { pts.add(new float[]{x, y, pressure}); freehandShape(); }
                return;
            case State.ERASER:
                if (blocked) return;
                if (st.eraseMode == Brush.E_FAUCET) { eraseAt(x, y); return; }
                if (pts == null) return;
                float[] le = pts.get(pts.size() - 1);
                if (Math.hypot(x - le[0], y - le[1]) * s >= 2 * dp) { pts.add(new float[]{x, y}); temp = eraserPreview(); }
        }
    }

    /** Ancho del pincel y del borrador (en unidades del documento). */
    private float brushWidth() { return host.st().width * 3 + 2; }

    /** Presión del lápiz en este toque (0.05 a 1), o -1 si es un dedo o el mouse: entonces el ancho es parejo. */
    private float pressure = -1;
    private boolean penErasing;

    private static float pressureOf(MotionEvent e) {
        int t = e.getToolType(0);
        if (t != MotionEvent.TOOL_TYPE_STYLUS && t != MotionEvent.TOOL_TYPE_ERASER) return -1;
        return Math.max(0.05f, Math.min(1f, e.getPressure()));
    }

    /** Mientras se pinta con presión: el trazo se ve con su ancho de verdad (fino donde se apretó poco). */
    private void drawPressurePreview(Canvas c) {
        float w = brushWidth();
        ArrayList<float[]> pts = Trazo.steady(this.pts, steadyR());
        float[] pr = Brush.pressures(pts);
        p(Paint.Style.STROKE, temp.stroke, 1);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < pts.size(); i++) {
            float[] a = pts.get(Math.max(0, i - 1)), b = pts.get(i);
            p.setStrokeWidth(Brush.widthAt(w, i == 0 ? pr[0] : (pr[i - 1] + pr[i]) / 2));
            c.drawLine(a[0], a[1], b[0], b[1], p);
        }
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    /** Muestra por dónde pasa el borrador (franja translúcida). */
    private MDoc.Shape eraserPreview() {
        MDoc.Shape e = new MDoc.Shape();
        e.n = Render.smooth(pts, 0.6f);
        if (pts.size() == 1) { float[] q = pts.get(0); e.n = new float[]{q[0], q[1], q[0], q[1], q[0], q[1]}; }
        e.stroke = 0x66E53935;
        e.width = brushWidth() + 2;
        e.brush = true;
        e.dirty();
        return e;
    }

    /** Píxeles de pantalla por unidad de la capa (para la resolución del pincel y el borrador). */
    private float pxPerUnit() { return s * poseScale(curPose()); }

    /** Al soltar el cuadro que se arrastra: elige todo lo que toca. */
    private void marqueeUp() {
        marquee = false;
        ArrayList<Integer> l = new ArrayList<>();
        MDoc.Key k = curKey();
        if (dragged && k != null) {
            RectF r = marqueeRect();
            Matrix m = toScene(curPose(), new Matrix());
            for (int i = 0; i < k.shapes.size(); i++)
                if (RectF.intersects(r, Render.boundsIn(k.shapes.get(i), m))) l.add(i);
        }
        setSel(l);
    }

    private void up(float x, float y) {
        State st = host.st();
        cx = x; cy = y;
        switch (st.tool) {
            case State.SEL: {
                long now = System.currentTimeMillis();
                if (!dragged) {
                    int hitI = moving && sel.size() >= 1 ? lastHit : -1;
                    boolean dbl = now - lastTap < 450 && hitI == lastTapI;
                    lastTap = now; lastTapI = hitI;
                    if (dbl) {
                        MDoc.Key k = curKey();
                        if (hitI >= 0 && k != null && hitI < k.shapes.size() && k.shapes.get(hitI).isInst()) {
                            moving = false; enter(hitI); lastTap = 0; return;
                        }
                        if (hitI >= 0 && k != null && hitI < k.shapes.size() && k.shapes.get(hitI).isText() && editable()) {
                            moving = false; lastTap = 0; host.textAt(hitI, x, y); return; // cambiar lo escrito
                        }
                        if (hitI < 0 && host.st().inSymbol()) { marquee = false; lastTap = 0; host.exitSymbol(); return; }
                    }
                }
                if (moving) {
                    moving = false;
                    if (dragged && editable()) {
                        MDoc.Key k = curKey();
                        ArrayList<MDoc.Shape> ss = new ArrayList<>();
                        ArrayList<Integer> idx = new ArrayList<>();
                        if (k != null) for (int i : sel) {
                            MDoc.Shape sh = k.shapes.get(i).copy();
                            sh.translate(mdx, mdy);
                            idx.add(i); ss.add(sh);
                        }
                        submitSet(idx, ss);
                    }
                    mdx = mdy = 0;
                } else if (marquee) {
                    marqueeUp();
                }
                return;
            }
            case State.SUB: subUp(); return;
            case State.PEN: penUp(); return;
            case State.LINE: case State.RECT: case State.OVAL:
                if (temp != null && dragged) { buildPrimitive(st.tool); submitAdd(temp); }
                temp = null;
                return;
            case State.BRUSH:
                if (pts != null) {
                    pts.add(new float[]{x, y, pressure});
                    MDoc.Key bk = curKey();
                    int col = st.fill != 0 ? st.fill : (st.stroke != 0 ? st.stroke : 0xFF000000);
                    Brush.Paint1 r = bk == null ? null : Brush.paint(bk, Trazo.steady(pts, steadyR()), brushWidth(), col, st.brushMode, pxPerUnit());
                    if (r != null && r.shape != null) {
                        JSONObject o = op("fillArea");
                        try { o.put("s", r.shape.toJson()); o.put("at", r.at); o.put("rm", new JSONArray(r.rm)); } catch (JSONException ignored) { }
                        host.submit(o);
                        validateSel();
                    } else if (r != null && r.error != null) Ui.toast(getContext(), r.error);
                }
                pts = null; temp = null;
                return;
            case State.PENCIL:
                if (pts != null) {
                    pts.add(new float[]{x, y, pressure});
                    finishPencil();
                }
                pts = null; temp = null;
                return;
            case State.ERASER:
                if (st.eraseMode != Brush.E_FAUCET) {
                    if (pts != null && !blocked) {
                        pts.add(new float[]{x, y});
                        MDoc.Key ek = curKey();
                        Brush.Cut cut = ek == null ? null : Brush.erase(ek, pts, brushWidth(), st.eraseMode, pxPerUnit());
                        if (cut != null && !cut.index.isEmpty()) {
                            JSONObject o = op("replace");
                            try {
                                JSONArray rep = new JSONArray();
                                for (int j = 0; j < cut.index.size(); j++) {
                                    JSONObject e = new JSONObject();
                                    e.put("i", cut.index.get(j));
                                    JSONArray ss = new JSONArray();
                                    for (MDoc.Shape part : cut.parts.get(j)) ss.put(part.toJson());
                                    e.put("ss", ss);
                                    rep.put(e);
                                }
                                o.put("rep", rep);
                            } catch (JSONException ignored) { }
                            host.submit(o);
                            validateSel();
                        }
                    }
                    pts = null; temp = null;
                    return;
                }
                if (!erasing.isEmpty()) {
                    JSONObject o = op("del");
                    try { o.put("is", new JSONArray(new ArrayList<>(erasing))); } catch (JSONException ignored) { }
                    erasing.clear();
                    host.submit(o);
                }
                return;
            case State.TEXT: {
                if (Math.hypot((x - sx) * s, (y - sy) * s) > 24 * dp || !editable()) return;
                x = sx; y = sy;
                MDoc.Key k = curKey();
                int i = -1;
                if (k != null) for (int j = k.shapes.size() - 1; j >= 0; j--) {
                    MDoc.Shape sh = k.shapes.get(j);
                    if (sh.isText() && Render.hit(sh, x, y, tol(), Render.HIT_FILL)) { i = j; break; }
                }
                host.textAt(i, x, y);
                return;
            }
            case State.BUCKET: {
                // un toque con el dedo siempre se mueve un poco: solo un arrastre largo no pinta
                if (Math.hypot((x - sx) * s, (y - sy) * s) > 24 * dp || !editable()) return;
                x = sx; y = sy; // donde se tocó
                MDoc.Key k = curKey();
                if (k == null) return;
                if (st.fill == 0) { Ui.toast(getContext(), "Elige un color de relleno"); return; }
                // un símbolo no se pinta desde afuera: se edita por dentro (como en Flash)
                int top = Render.hitKey(k, x, y, 0, Render.HIT_FILL | Render.HIT_STROKE | Render.HIT_INSIDE);
                if (top >= 0 && k.shapes.get(top).isImg()) { Ui.toast(getContext(), "Es una imagen: el cubo no la pinta"); return; }
                if (top >= 0 && k.shapes.get(top).isText()) {
                    MDoc.Shape tsh = k.shapes.get(top).copy(); // un texto se pinta entero con el color de relleno
                    tsh.fill = st.fill;
                    one(top, tsh);
                    return;
                }
                if (top >= 0 && k.shapes.get(top).isInst()) {
                    Ui.toast(getContext(), "Es un símbolo: tócalo dos veces con Selección para pintarlo por dentro");
                    return;
                }
                // como el balde de DUAL-Draw: la zona del color tocado (con tolerancia), cerrando huecos
                Fill.Opts fo = new Fill.Opts();
                fo.tol = st.tol;
                fo.gapDoc = st.gap * dp / (s * poseScale(curPose()));
                fo.all = st.fillAll;
                fo.color = st.fill;
                final MDoc.Pose cp = curPose();
                RectF stageR = new RectF(0, 0, host.doc().w, host.doc().h);
                Matrix toLocal = new Matrix();
                {   // escena → coordenadas de esta capa (deshace la pose de la capa y, dentro de un símbolo, su instancia)
                    Matrix full = new Matrix();
                    if (cp != null) Render.matrix(cp, full);
                    full.postConcat(base(new Matrix()));
                    full.invert(toLocal);
                    toLocal.mapRect(stageR);
                }
                final Matrix tl = toLocal;
                Fill.Scene scene = c -> {
                    c.save();
                    c.concat(tl);
                    Render.frame(c, host.doc(), host.st().rootFrame(), true, false, 1);
                    c.restore();
                };
                Fill.Result r = Fill.find(k, x, y, fo, stageR, scene);
                // como "cerrar huecos pequeños" de Flash: un dibujo a mano casi nunca queda cerrado del todo; si la
                // pintura se escapa, se prueba cerrando huecos chicos antes de rendirse
                float userGap = fo.gapDoc, unit = dp / (s * poseScale(curPose()));
                for (float g : new float[]{3, 6, 10}) {
                    if (!r.leaked || g * unit <= userGap) continue;
                    fo.gapDoc = g * unit;
                    r = Fill.find(k, x, y, fo, stageR, scene);
                }
                if (r.recolor >= 0) {
                    MDoc.Shape sh = k.shapes.get(r.recolor).copy();
                    sh.fill = st.fill;
                    one(r.recolor, sh);
                } else if (r.shape != null) {
                    JSONObject o = op("fillArea");
                    try { o.put("s", r.shape.toJson()); o.put("at", r.at); o.put("rm", new JSONArray(r.remove)); } catch (JSONException ignored) { }
                    host.submit(o);
                    validateSel();
                } else if (r.error != null) Ui.toast(getContext(), r.error);
                return;
            }
            case State.INK: {
                if (dragged || !editable()) return;
                MDoc.Key k = curKey();
                int i = Render.hitKey(k, x, y, tol(), Render.HIT_STROKE | Render.HIT_FILL);
                if (i < 0) return;
                MDoc.Shape sh = k.shapes.get(i).copy();
                if (sh.isObj()) return;
                if (st.stroke == 0 && !sh.closed) { Ui.toast(getContext(), "Una línea abierta necesita color de trazo"); return; }
                sh.stroke = st.stroke;
                if (!sh.brush) sh.width = st.width;
                one(i, sh);
                return;
            }
            case State.DROPPER: {
                if (dragged) return;
                MDoc.Key k = curKey();
                int i = Render.hitKey(k, x, y, tol(), Render.HIT_STROKE | Render.HIT_FILL);
                if (i < 0) return;
                MDoc.Shape sh = k.shapes.get(i);
                if (sh.isText()) { host.picked(sh.stroke != 0 ? sh.stroke : st.stroke, sh.fill, sh.stroke != 0 ? sh.width : st.width); return; }
                if (sh.isObj()) return;
                if (sh.brush) host.picked(st.stroke, sh.stroke, Math.max(1, (sh.width - 2) / 3));
                else host.picked(sh.stroke, sh.closed ? sh.fill : st.fill, sh.width);
            }
        }
    }

    private void one(int i, MDoc.Shape sh) {
        ArrayList<Integer> idx = new ArrayList<>(); idx.add(i);
        ArrayList<MDoc.Shape> ss = new ArrayList<>(); ss.add(sh);
        submitSet(idx, ss);
    }

    private boolean instWarned;

    private void eraseAt(float x, float y) {
        MDoc.Key k = curKey();
        if (k == null) return;
        for (int i = 0; i < k.shapes.size(); i++) {
            MDoc.Shape sh = k.shapes.get(i);
            if (erasing.contains(i) || !Render.hit(sh, x, y, 8 * dp / s, Render.HIT_FILL | Render.HIT_STROKE)) continue;
            if (sh.isObj()) { // el borrador no borra símbolos ni imágenes (como en Flash)
                if (!instWarned) Ui.toast(getContext(), "El borrador no borra símbolos ni imágenes: elígelos con Selección y toca ✕");
                instWarned = true;
                continue;
            }
            erasing.add(i);
        }
    }

    // ---------------------------------------------------------------- formas básicas y mano alzada
    private void style(MDoc.Shape sh, boolean closed) {
        State st = host.st();
        sh.closed = closed;
        sh.width = st.width;
        sh.stroke = st.stroke;
        sh.fill = closed ? st.fill : 0;
        if (sh.stroke == 0 && sh.fill == 0) sh.stroke = 0xFF000000;
        sh.dirty();
    }

    private void buildPrimitive(int tool) {
        float cx = this.cx, cy = this.cy;
        if (shift) { float[] q = even(tool); cx = q[0]; cy = q[1]; }
        float x0 = Math.min(sx, cx), y0 = Math.min(sy, cy), x1 = Math.max(sx, cx), y1 = Math.max(sy, cy);
        if (tool == State.LINE) {
            temp.n = concat(Render.corner(sx, sy), Render.corner(cx, cy));
            style(temp, false);
            if (temp.stroke == 0) temp.stroke = 0xFF000000;
        } else if (tool == State.RECT) {
            temp.n = concat(concat(Render.corner(x0, y0), Render.corner(x1, y0)),
                    concat(Render.corner(x1, y1), Render.corner(x0, y1)));
            style(temp, true);
        } else {
            float rx = (x1 - x0) / 2, ry = (y1 - y0) / 2, ox = x0 + rx, oy = y0 + ry, k = 0.5523f;
            temp.n = new float[]{
                    ox, oy - ry, ox - k * rx, oy - ry, ox + k * rx, oy - ry,
                    ox + rx, oy, ox + rx, oy - k * ry, ox + rx, oy + k * ry,
                    ox, oy + ry, ox + k * rx, oy + ry, ox - k * rx, oy + ry,
                    ox - rx, oy, ox - rx, oy + k * ry, ox - rx, oy - k * ry};
            style(temp, true);
        }
        temp.dirty();
    }

    /** Con Mayús: círculo o cuadrado (según lo que se ve, aunque la capa esté estirada) y líneas cada 45°. */
    private float[] even(int tool) {
        float[] v = new float[9];
        toScene(curPose(), new Matrix()).getValues(v);
        float ux = (float) Math.hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_Y]), uy = (float) Math.hypot(v[Matrix.MSKEW_X], v[Matrix.MSCALE_Y]);
        if (ux < 1e-4f || uy < 1e-4f) ux = uy = 1;
        float w = (cx - sx) * ux, h = (cy - sy) * uy;
        if (tool == State.LINE) {
            double a = Math.round(Math.atan2(h, w) / (Math.PI / 4)) * (Math.PI / 4), l = w * Math.cos(a) + h * Math.sin(a);
            w = (float) (l * Math.cos(a)); h = (float) (l * Math.sin(a));
        } else {
            float l = Math.max(Math.abs(w), Math.abs(h));
            w = w < 0 ? -l : l; h = h < 0 ? -l : l;
        }
        return new float[]{sx + w / ux, sy + h / uy};
    }

    /** Alcance del suavizado a mano alzada, en unidades de la capa: el pincel va más liso que el lápiz. */
    private float steadyR() { return (host.st().tool == State.BRUSH ? 9 : 5) * dp / pxPerUnit(); }

    // ---------------------------------------------------------------- lápiz: unir puntas y estilizar
    /** Hasta qué distancia se unen dos puntas (el grosor cuenta: dos líneas gruesas se tocan antes). */
    private float joinR() { return 14 * dp / pxPerUnit() + host.st().width; }

    /** Una punta libre de otra línea: figura, extremo (0 = comienzo, 1 = final) y dónde está. */
    private static final class End { int i, side; float x, y; boolean same; }

    /** La punta libre más cercana a (x, y) en este fotograma, sin contar "not". */
    private End nearEnd(float x, float y, End not) {
        MDoc.Key k = curKey();
        End best = null;
        float d = joinR();
        if (k != null) for (int i = k.shapes.size() - 1; i >= 0; i--) {
            MDoc.Shape sh = k.shapes.get(i);
            if (sh.isObj() || sh.closed || sh.sub != null || sh.count() < 2 || sh.stroke == 0 || sh.width <= 0) continue;
            for (int e = 0; e < 2; e++) {
                int o = e == 0 ? 0 : sh.n.length - 6;
                float q = (float) Math.hypot(sh.n[o] - x, sh.n[o + 1] - y);
                if (q >= d || not != null && not.i == i && not.side == e) continue;
                d = q;
                best = new End();
                best.i = i; best.side = e; best.x = sh.n[o]; best.y = sh.n[o + 1];
                best.same = sh.stroke == temp.stroke && sh.width == temp.width && !sh.brush && !sh.hasFx();
            }
        }
        return best;
    }

    /** Mientras se dibuja: un círculo donde la punta se va a unir si se suelta ahí. */
    private void drawJoins(Canvas c, State st, float hair) {
        if (temp == null || pts == null || pts.size() < 3 || st.tool != State.PENCIL || !st.penJoin) return;
        float[] a = pts.get(0), b = pts.get(pts.size() - 1);
        Trazo.Line l = Trazo.prepare(pts, steadyR(), joinR());
        p(Paint.Style.STROKE, Ui.BLUE, hair * 2);
        float r = temp.width / 2 + 5 * dp / pxPerUnit();
        if (l.closed) { c.drawCircle(l.p.get(0)[0], l.p.get(0)[1], r, p); return; }
        End ea = nearEnd(a[0], a[1], null), eb = nearEnd(b[0], b[1], ea);
        if (ea != null) c.drawCircle(ea.x, ea.y, r, p);
        if (eb != null) c.drawCircle(eb.x, eb.y, r, p);
    }

    /** Termina un trazo del lápiz: lo estiliza y lo une si esas opciones están puestas. Un solo paso de deshacer. */
    private void finishPencil() {
        State st = host.st();
        float u = pxPerUnit(), err = 0.5f * dp / u;
        freehandShape(); // color y grosor
        Trazo.Line l = Trazo.prepare(pts, steadyR(), st.penJoin ? joinR() : 0);
        if (st.penStyle) l = Trazo.stylize(l, 16 * dp / u);
        End ea = null, eb = null;
        if (st.penJoin && !l.closed && l.p.size() > 1) {
            float[] a = l.p.get(0), b = l.p.get(l.p.size() - 1);
            ea = nearEnd(a[0], a[1], null);
            eb = nearEnd(b[0], b[1], ea);
            Trazo.stretch(l.p, ea == null ? null : new float[]{ea.x, ea.y}, eb == null ? null : new float[]{eb.x, eb.y});
        }
        temp.n = Trazo.fit(l, err);
        temp.closed = l.closed;
        temp.dirty();
        if (ea != null && !ea.same) ea = null; // otro color o grosor: las puntas se tocan, pero siguen siendo dos líneas
        if (eb != null && !eb.same) eb = null;
        if (ea == null && eb == null) { submitAdd(temp); return; }
        MDoc.Key k = curKey();
        JSONArray rep = new JSONArray();
        int at = ea != null ? ea.i : eb.i;
        boolean loop = ea != null && eb != null && ea.i == eb.i;
        if (ea != null) { float[] n = k.shapes.get(ea.i).n; temp.n = weld(ea.side == 1 ? n : reverse(n), temp.n); }
        if (eb != null && !loop) { float[] n = k.shapes.get(eb.i).n; temp.n = weld(temp.n, eb.side == 0 ? n : reverse(n)); }
        if (loop) { // las dos puntas llegaron a la misma línea: queda cerrada
            int m = temp.n.length - 6;
            temp.n[2] = temp.n[m + 2]; temp.n[3] = temp.n[m + 3];
            temp.n = java.util.Arrays.copyOf(temp.n, m);
            soften(temp.n, 0);
            temp.n = Trazo.three(temp.n);
            temp.closed = true;
        }
        MDoc.Shape whole = k.shapes.get(at).copy();
        whole.n = temp.n; whole.closed = temp.closed; whole.fill = 0;
        whole.dirty();
        try {
            rep.put(new JSONObject().put("i", at).put("ss", new JSONArray().put(whole.toJson())));
            if (eb != null && eb.i != at) rep.put(new JSONObject().put("i", eb.i).put("ss", new JSONArray()));
            host.submit(op("replace").put("rep", rep));
        } catch (JSONException ignored) { }
        sel.clear(); // cambiaron los lugares de las figuras
        notifySel();
        validateSel();
    }

    /** Los mismos nodos, recorridos al revés. */
    private static float[] reverse(float[] n) {
        float[] o = new float[n.length];
        for (int i = 0, c = n.length / 6; i < c; i++) {
            int a = i * 6, b = (c - 1 - i) * 6;
            o[a] = n[b]; o[a + 1] = n[b + 1]; o[a + 2] = n[b + 4]; o[a + 3] = n[b + 5]; o[a + 4] = n[b + 2]; o[a + 5] = n[b + 3];
        }
        return o;
    }

    /** Une dos líneas: el último nodo de a y el primero de b pasan a ser uno. */
    private static float[] weld(float[] a, float[] b) {
        float[] o = java.util.Arrays.copyOf(a, a.length + b.length - 6);
        System.arraycopy(b, 6, o, a.length, b.length - 6);
        int j = a.length - 6;
        o[j + 4] = b[4]; o[j + 5] = b[5];
        soften(o, j);
        return o;
    }

    /** En la unión, si las dos líneas venían casi en la misma dirección, el nodo queda liso. */
    private static void soften(float[] n, int j) {
        double ax = n[j] - n[j + 2], ay = n[j + 1] - n[j + 3], bx = n[j + 4] - n[j], by = n[j + 5] - n[j + 1];
        double la = Math.hypot(ax, ay), lb = Math.hypot(bx, by);
        if (la < 1e-3 || lb < 1e-3 || (ax * bx + ay * by) / (la * lb) < 0.75) return;
        double tx = ax / la + bx / lb, ty = ay / la + by / lb, t = Math.hypot(tx, ty);
        n[j + 2] = (float) (n[j] - tx / t * la); n[j + 3] = (float) (n[j + 1] - ty / t * la);
        n[j + 4] = (float) (n[j] + tx / t * lb); n[j + 5] = (float) (n[j + 1] + ty / t * lb);
    }

    private void freehandShape() {
        State st = host.st();
        temp.n = Trazo.nodes(Trazo.steady(pts, steadyR()));
        temp.closed = false;
        temp.fill = 0;
        if (st.tool == State.BRUSH) {
            temp.brush = true;
            temp.stroke = st.fill != 0 ? st.fill : (st.stroke != 0 ? st.stroke : 0xFF000000);
            temp.width = st.width * 3 + 2;
        } else {
            temp.stroke = st.stroke != 0 ? st.stroke : 0xFF000000;
            temp.width = st.width;
        }
        temp.dirty();
    }

    private static float[] concat(float[] a, float[] b) {
        float[] r = new float[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    // ---------------------------------------------------------------- pluma (como FreeHand)
    // tocar = punto recto, arrastrar = curva, tocar el primer punto = cerrar, tocar el último = terminar.
    private void penDown(float x, float y) {
        if (!editable()) return;
        if (pen == null) pen = new ArrayList<>();
        penClosing = penFinishing = penNew = false;
        float t = tol();
        if (pen.size() >= 2) {
            float[] f0 = pen.get(0), fl = pen.get(pen.size() - 1);
            if (Math.hypot(x - f0[0], y - f0[1]) < t) { penClosing = true; return; }
            if (Math.hypot(x - fl[0], y - fl[1]) < t) { penFinishing = true; return; }
        }
        pen.add(Render.corner(x, y));
        penNew = true;
    }

    private void penMove(float x, float y) {
        if (pen == null || pen.isEmpty()) return;
        float[] nd = penClosing ? pen.get(0) : penNew ? pen.get(pen.size() - 1) : null;
        if (nd == null || !dragged) return;
        // arrastrar: manilla de salida hacia el dedo, la de entrada en espejo
        nd[4] = x; nd[5] = y;
        nd[2] = 2 * nd[0] - x; nd[3] = 2 * nd[1] - y;
        if (penClosing) { nd[2] = x; nd[3] = y; nd[4] = 2 * nd[0] - x; nd[5] = 2 * nd[1] - y; }
    }

    private void penUp() {
        if (pen == null) return;
        if (penClosing) finishPen(true);
        else if (penFinishing) finishPen(false);
        penNew = penClosing = penFinishing = false;
    }

    private MDoc.Shape penShape(boolean closed) {
        MDoc.Shape sh = new MDoc.Shape();
        float[] n = new float[pen.size() * 6];
        for (int i = 0; i < pen.size(); i++) System.arraycopy(pen.get(i), 0, n, i * 6, 6);
        sh.n = n;
        style(sh, closed);
        if (!closed && sh.stroke == 0) sh.stroke = 0xFF000000;
        return sh;
    }

    private void finishPen(boolean close) {
        if (pen != null && pen.size() >= 2) {
            MDoc.Shape sh = penShape(close && pen.size() >= 3);
            pen = null;
            submitAdd(sh);
        } else pen = null;
        invalidate();
    }

    // ---------------------------------------------------------------- subselección: mover nodos y manillas
    private void subDown(float x, float y) {
        MDoc.Key k = curKey();
        if (k == null) return;
        float t = tol();
        subIdx = -1; subNode = -1;
        for (int si : sel) {
            if (si >= k.shapes.size()) continue;
            MDoc.Shape sh = k.shapes.get(si);
            if (sh.isObj()) continue;
            for (int i = 0; i < sh.count(); i++) {
                float nx = sh.n[i * 6], ny = sh.n[i * 6 + 1];
                for (int part = 1; part <= 2; part++) { // primero las manillas (si están separadas del nodo)
                    float hx = sh.n[i * 6 + part * 2], hy = sh.n[i * 6 + part * 2 + 1];
                    if ((hx != nx || hy != ny) && Math.hypot(x - hx, y - hy) < t) { subStart(si, i, part, sh); return; }
                }
                if (Math.hypot(x - nx, y - ny) < t) { subStart(si, i, 0, sh); return; }
            }
        }
        int i = Render.hitKey(k, x, y, tol(), Render.HIT_FILL | Render.HIT_STROKE);
        ArrayList<Integer> l = new ArrayList<>();
        if (i >= 0) l.add(i);
        setSel(l);
    }

    private void subStart(int si, int node, int part, MDoc.Shape sh) {
        if (!editable()) return;
        subIdx = si; subNode = node; subPart = part;
        subCopy = sh.copy();
    }

    private void subMove(float x, float y) {
        if (subCopy == null || subNode < 0) return;
        float[] n = subCopy.n;
        int b = subNode * 6;
        if (subPart == 0) {
            float ddx = x - n[b], ddy = y - n[b + 1];
            for (int j = 0; j < 6; j += 2) { n[b + j] += ddx; n[b + j + 1] += ddy; }
        } else {
            n[b + subPart * 2] = x; n[b + subPart * 2 + 1] = y;
        }
        subCopy.dirty();
    }

    private void subUp() {
        if (subCopy != null && subNode >= 0 && dragged) one(subIdx, subCopy);
        subCopy = null; subNode = -1;
    }

    // ---------------------------------------------------------------- transformación libre (lo elegido)
    // Con una parte del clave elegida se transforman esas formas (orden "set"). Con todo elegido (el punto del
    // fotograma en la línea de tiempo) se transforma el clave entero (orden "xf"), que es lo que se interpola.
    // Tocar otra forma la elige; arrastrar desde un lugar vacío elige con el cuadro.
    // Dentro del cuadro = mover; manillas de las esquinas = escalar; de los lados = escalar en un sentido;
    // la manija redonda de arriba (⟳) o un poco por fuera de las esquinas = girar (se pega cada 15° al pasar
    // cerca). Escala y giro son alrededor del centro.
    private MDoc.Pose xfPose, xf0;
    private boolean xfSel;  // el cuadro es de una parte del clave, no del clave entero
    private int xfMode; // 1 mover, 2 girar, 3 escalar, 4 mover el punto de giro (la bolita)
    private final float[] pvW = new float[2]; // dónde va la bolita mientras se arrastra (coordenadas de la capa)
    private long pvTap; // último toque en la bolita (doble toque = al centro)

    /** Punto de giro de la pose en coordenadas propias: el elegido o, si no tiene, el centro del dibujo (lb). */
    private float[] pivotOf(MDoc.Pose p) {
        boolean none = p.sx == 1 && p.sy == 1 && p.rot == 0 && p.px == 0 && p.py == 0;
        return none ? new float[]{lb.centerX(), lb.centerY()} : new float[]{p.px, p.py};
    }
    private int xfHx, xfHy;
    private float xfSx, xfSy, xfA0, xfVx, xfVy;
    private boolean shift;      // Mayús presionada: escalar y dibujar figuras conserva la proporción
    private float xfX, xfY;     // último punto del gesto, para rehacer la escala al apretar o soltar Mayús

    /** Mayús se apretó o se soltó: si se está escalando, se nota al tiro, sin esperar a que se mueva el mouse. */
    void shiftKey(boolean on) {
        if (shift == on) return;
        shift = on;
        if (xfPose != null && xfMode == 3 && dragged) { freeMove(xfX, xfY); invalidate(); }
        int t = host.st().tool;
        if (temp != null && dragged && (t == State.LINE || t == State.RECT || t == State.OVAL)) { buildPrimitive(t); invalidate(); }
    }
    private final RectF lb = new RectF();

    /** Rectángulo (en coordenadas propias) que ocupan las formas del clave. */
    private boolean localBounds(MDoc.Key k, RectF out) {
        out.setEmpty();
        boolean any = false;
        for (MDoc.Shape sh : k.shapes) {
            if (!any) { out.set(Render.bounds(sh)); any = true; } else out.union(Render.bounds(sh));
        }
        return any;
    }

    /** ¿Está elegido todo lo del fotograma? */
    private boolean whole() {
        MDoc.Key k = curKey();
        return k != null && !sel.isEmpty() && sel.size() >= k.shapes.size();
    }

    /**
     * El cuadro de Transformación libre: su rectángulo queda en lb y se devuelve la pose que lo lleva a la escena (o al
     * símbolo que se edita). null si no hay nada elegido. Durante un gesto, la pose que se está arrastrando.
     */
    private MDoc.Pose freeBox() {
        if (xfPose != null) return xfPose;
        MDoc.Layer L = curLayer();
        MDoc.Pose kp = L == null || sel.isEmpty() ? null : MDoc.pose(L, host.shownFrame());
        if (kp == null) return null;
        Render.at(kp.frame - kp.keyFrame);
        xfSel = !whole();
        if (!xfSel) return localBounds(kp.key, lb) ? kp : null;
        Matrix K = Render.matrix(kp, new Matrix()), B = K;
        MDoc.Shape one = sel.size() == 1 && sel.get(0) < kp.key.shapes.size() ? kp.key.shapes.get(sel.get(0)) : null;
        boolean own = false;
        if (one != null && one.m != null) { // un objeto ya girado: el cuadro gira con él, así al escalarlo no se inclina
            B = new Matrix(K);
            B.preConcat(Render.objMatrix(one));
            own = poseOf(B, 0, 0) != null;
            if (own) lb.set(Render.rawBounds(one)); else B = K;
        }
        if (!own) {
            boolean any = false;
            for (int i : sel) {
                if (i >= kp.key.shapes.size()) continue;
                RectF b = Render.bounds(kp.key.shapes.get(i));
                if (!any) { lb.set(b); any = true; } else lb.union(b);
            }
            if (!any) return null;
        }
        float[] pv = {lb.centerX(), lb.centerY()};
        if (selPv != null) {
            Matrix i = new Matrix();
            if (B.invert(i)) { pv[0] = selPv[0]; pv[1] = selPv[1]; K.mapPoints(pv); i.mapPoints(pv); }
        }
        MDoc.Pose p = poseOf(B, pv[0], pv[1]);
        if (p != null) { p.key = kp.key; p.keyFrame = kp.keyFrame; p.frame = kp.frame; p.tweening = kp.tweening; }
        return p;
    }

    /** La pose (escala, giro y traslado alrededor de px, py) que hace lo mismo que m, o null si m inclina. */
    private static MDoc.Pose poseOf(Matrix m, float px, float py) {
        float[] v = new float[9];
        m.getValues(v);
        float a = v[Matrix.MSCALE_X], b = v[Matrix.MSKEW_Y], c = v[Matrix.MSKEW_X], d = v[Matrix.MSCALE_Y];
        float sx = (float) Math.hypot(a, b), h = (float) Math.hypot(c, d);
        if (sx < 1e-5f || h < 1e-5f || Math.abs(a * c + b * d) > 2e-3f * sx * h) return null;
        MDoc.Pose p = new MDoc.Pose();
        p.sx = sx;
        p.sy = (a * d - b * c) / sx;
        p.rot = (float) Math.toDegrees(Math.atan2(b, a));
        float[] q = {px, py};
        m.mapPoints(q);
        p.px = px; p.py = py;
        p.tx = q[0] - px; p.ty = q[1] - py;
        return p;
    }

    /** Lo que el gesto les hace a las formas elegidas, en coordenadas del clave. */
    private Matrix selDelta() {
        Matrix K = Render.matrix(MDoc.pose(curLayer(), host.shownFrame()), new Matrix()), i = new Matrix(), t = new Matrix(K);
        Render.matrix(xf0, new Matrix()).invert(i);
        t.postConcat(i);
        t.postConcat(Render.matrix(xfPose, new Matrix()));
        K.invert(i);
        t.postConcat(i);
        return t;
    }

    private float[] corners(MDoc.Pose p, RectF b) {
        float[] q = {b.left, b.top, b.centerX(), b.top, b.right, b.top, b.right, b.centerY(),
                b.right, b.bottom, b.centerX(), b.bottom, b.left, b.bottom, b.left, b.centerY()};
        Render.matrix(p, mtx).mapPoints(q);
        return q;
    }

    private static final int[][] HANDLE = {{-1, -1}, {0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}};

    private static MDoc.Pose copyPose(MDoc.Pose a) {
        MDoc.Pose p = new MDoc.Pose();
        p.key = a.key; p.keyFrame = a.keyFrame; p.frame = a.frame; p.tweening = a.tweening;
        p.tx = a.tx; p.ty = a.ty; p.sx = a.sx; p.sy = a.sy; p.rot = a.rot; p.alpha = a.alpha; p.px = a.px; p.py = a.py;
        return p;
    }

    private void freeDown(float x, float y) {
        sx = x; sy = y; dragged = false; xfMode = 0; xfPivoted = false;
        MDoc.Key k = curKey();
        if (k == null || k.shapes.isEmpty()) { Ui.toast(getContext(), "No hay nada que transformar en este fotograma"); return; }
        if (!editable()) return;
        validateSel();
        float[] lp = {x, y}; // el toque en coordenadas del clave
        Matrix i0 = new Matrix();
        if (Render.matrix(MDoc.pose(curLayer(), host.st().frame), new Matrix()).invert(i0)) i0.mapPoints(lp);
        int hit = Render.hitKey(k, lp[0], lp[1], tol(), Render.HIT_FILL | Render.HIT_STROKE);
        MDoc.Pose p = freeBox();
        if (p != null) grab(p, x, y, hit);
        if (xfMode != 0 || xfPivoted) return;
        // no se tomó el cuadro: se elige lo que se tocó (y ya se puede arrastrar) o se empieza un cuadro de selección
        if (hit < 0) { marquee = true; return; }
        ArrayList<Integer> l = new ArrayList<>();
        l.add(hit);
        setSel(l);
        p = freeBox();
        if (p == null) return;
        xf0 = copyPose(p);
        float[] pv = pivotOf(xf0);
        xf0.px = pv[0]; xf0.py = pv[1];
        xfMode = 1;
        xfPose = copyPose(xf0);
    }

    private boolean xfPivoted; // el toque fue el doble toque que devuelve la bolita al centro

    /** Toma el cuadro por donde se tocó (bolita, manija, esquina o adentro); deja xfMode en 0 si fue afuera. */
    private void grab(MDoc.Pose p, float x, float y, int hit) {
        xf0 = copyPose(p);
        // sin punto de giro elegido: el centro del dibujo (sin giro ni escala, cambiarlo no mueve nada)
        float[] pv0 = pivotOf(xf0);
        xf0.px = pv0[0]; xf0.py = pv0[1];
        float[] q = corners(xf0, lb);
        float t = tol();
        // en una figura chica la bolita se toma solo de cerca: si no, al querer moverla desde el medio se corría la bolita
        float side = (float) Math.min(Math.hypot(q[4] - q[0], q[5] - q[1]), Math.hypot(q[12] - q[0], q[13] - q[1]));
        float ball = Math.min(t * 1.2f, Math.max(5 * dp / s, side * 0.12f));
        float grip = Math.min(t, Math.max(6 * dp / s, side * 0.2f)); // lo mismo con las manijas: que quede por dónde moverla
        // la bolita (punto de giro) primero: está dentro del cuadro y si no, no se podría tomar
        if (Math.hypot(x - (xf0.px + xf0.tx), y - (xf0.py + xf0.ty)) < ball) {
            long now = System.currentTimeMillis();
            if (now - pvTap < 350) {
                pvTap = 0; xfPivoted = true;
                if (xfSel) selPv = null; else submitPivot(lb.centerX(), lb.centerY());
                return;
            }
            pvTap = now;
            xfMode = 4;
            pvW[0] = xf0.px + xf0.tx; pvW[1] = xf0.py + xf0.ty;
            xfPose = copyPose(xf0);
            return;
        }
        float[] rh = rotHandle(q, 1f / s);
        if (Math.hypot(x - rh[0], y - rh[1]) < t * 1.6f) xfMode = 2; // la manija de giro
        else for (int i = 0; i < 8; i++) {
            if (Math.hypot(x - q[i * 2], y - q[i * 2 + 1]) < grip) { xfMode = 3; xfHx = HANDLE[i][0]; xfHy = HANDLE[i][1]; break; }
        }
        Render.matrix(xf0, mtx).invert(inv);
        float[] lp = local(x, y);
        boolean other = hit >= 0 && !sel.contains(hit); // encima hay otra forma: se elige esa
        boolean inside = lb.contains(lp[0], lp[1]) && !other;
        if (xfMode == 0 && !inside && !other) {
            for (int i = 0; i < 8; i += 2)
                if (Math.hypot(x - q[i * 2], y - q[i * 2 + 1]) < t * 3.5f) { xfMode = 2; break; }
        }
        if (xfMode == 0 && inside) xfMode = 1;
        if (xfMode == 0) return;
        float cx0 = xf0.px + xf0.tx, cy0 = xf0.py + xf0.ty;
        xfA0 = (float) Math.atan2(y - cy0, x - cx0);
        float[] v = unrot(x - cx0, y - cy0, xf0.rot);
        xfVx = v[0]; xfVy = v[1]; xfSx = xf0.sx; xfSy = xf0.sy;
        xfPose = copyPose(xf0);
    }

    private static float[] unrot(float vx, float vy, float deg) {
        double a = Math.toRadians(-deg);
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        return new float[]{vx * c - vy * s, vx * s + vy * c};
    }

    private void freeMove(float x, float y) {
        if (xfPose == null && !marquee) return;
        xfX = x; xfY = y;
        if (Math.hypot((x - sx) * s, (y - sy) * s) > 4 * dp) dragged = true;
        if (marquee) return;
        float cx0 = xf0.px + xf0.tx, cy0 = xf0.py + xf0.ty;
        if (xfMode == 4) { // la bolita: se pega a las manijas y al centro del cuadro al pasar cerca
            float[] q = corners(xf0, lb);
            float bx = x, by = y, best = tol() * 1.1f;
            Render.matrix(xf0, mtx);
            float[] c = {lb.centerX(), lb.centerY()};
            mtx.mapPoints(c);
            float[] cand = new float[18];
            System.arraycopy(q, 0, cand, 0, 16);
            cand[16] = c[0]; cand[17] = c[1];
            for (int i = 0; i < 9; i++) {
                float d = (float) Math.hypot(x - cand[i * 2], y - cand[i * 2 + 1]);
                if (d < best) { best = d; bx = cand[i * 2]; by = cand[i * 2 + 1]; }
            }
            pvW[0] = bx; pvW[1] = by;
        } else if (xfMode == 1) { xfPose.tx = xf0.tx + x - sx; xfPose.ty = xf0.ty + y - sy; }
        else if (xfMode == 2) {
            float a = (float) Math.atan2(y - cy0, x - cx0);
            float r = xf0.rot + (float) Math.toDegrees(a - xfA0);
            float near = Math.round(r / 15f) * 15f; // se pega a 0°, 15°, 30°, 45°, 90°… al pasar cerca
            xfPose.rot = Math.abs(r - near) < 3f ? near : r;
        } else if (xfMode == 3) {
            float[] v = unrot(x - cx0, y - cy0, xf0.rot);
            xfPose.sx = xfSx; xfPose.sy = xfSy;
            if (shift) { scaleEven(v[0], v[1]); return; }
            if (xfHx != 0 && Math.abs(xfVx) > 1e-3f) xfPose.sx = xfSx * v[0] / xfVx;
            if (xfHy != 0 && Math.abs(xfVy) > 1e-3f) xfPose.sy = xfSy * v[1] / xfVy;
            if (Math.abs(xfPose.sx) < 0.02f) xfPose.sx = Math.copySign(0.02f, xfPose.sx);
            if (Math.abs(xfPose.sy) < 0.02f) xfPose.sy = Math.copySign(0.02f, xfPose.sy);
        }
    }

    /** Escala con Mayús: el mismo factor a lo ancho y a lo alto, así no se deforma. (vx, vy) = dedo desde el centro, sin giro. */
    private void scaleEven(float vx, float vy) {
        // solo cuenta lo que se avanza en la dirección de la manija: en un lado, su eje; en una esquina, la diagonal
        float hx = xfHx != 0 ? xfVx : 0, hy = xfHy != 0 ? xfVy : 0;
        float len2 = hx * hx + hy * hy;
        if (len2 < 1e-6f) return; // la bolita está justo en esa manija
        float k = (vx * hx + vy * hy) / len2;
        float min = Math.min(1, 0.02f / Math.max(1e-6f, Math.min(Math.abs(xfSx), Math.abs(xfSy))));
        if (Math.abs(k) < min) k = Math.copySign(min, k);
        xfPose.sx = xfSx * k; xfPose.sy = xfSy * k;
    }

    private void freeUp() {
        MDoc.Pose p = xfPose;
        xfPose = null;
        int mode = xfMode;
        xfMode = 0;
        if (marquee) { marqueeUp(); invalidate(); return; }
        if (p == null || mode == 0 || !dragged) { invalidate(); return; }
        if (mode == 4) { // de la capa a coordenadas propias del dibujo
            Render.matrix(xf0, mtx).invert(inv);
            float[] lp = {pvW[0], pvW[1]};
            inv.mapPoints(lp);
            pvTap = 0;
            if (xfSel) { keepPivot(Render.matrix(xf0, new Matrix()), lp); invalidate(); return; }
            submitPivot(lp[0], lp[1]);
            return;
        }
        if (xfSel) { // solo lo elegido: las formas cambian, el clave y las demás quedan como están
            MDoc.Key k = curKey();
            if (k == null) return;
            xfPose = p;
            Matrix t = selDelta();
            xfPose = null;
            if (selPv != null) keepPivot(Render.matrix(p, new Matrix()), new float[]{p.px, p.py});
            ArrayList<Integer> idx = new ArrayList<>();
            ArrayList<MDoc.Shape> ss = new ArrayList<>();
            for (int i : sel) {
                if (i >= k.shapes.size()) continue;
                MDoc.Shape sh = k.shapes.get(i).copy();
                sh.transform(t);
                idx.add(i); ss.add(sh);
            }
            submitSet(idx, ss);
            invalidate();
            return;
        }
        JSONObject o = op("xf");
        try {
            o.put("x", (double) p.tx); o.put("y", (double) p.ty); o.put("sx", (double) p.sx); o.put("sy", (double) p.sy);
            o.put("r", (double) p.rot); o.put("px", (double) p.px); o.put("py", (double) p.py);
        } catch (JSONException ignored) { }
        host.submit(o);
    }

    /** Recuerda el punto de giro de lo elegido: q, en coordenadas del cuadro cuya matriz es box. */
    private void keepPivot(Matrix box, float[] q) {
        float[] v = {q[0], q[1]};
        box.mapPoints(v);
        Matrix i = new Matrix();
        if (!Render.matrix(MDoc.pose(curLayer(), host.st().frame), new Matrix()).invert(i)) return;
        i.mapPoints(v);
        selPv = v;
    }

    /** Nuevo punto de giro (coordenadas propias) para el clave y los unidos a él por interpolación. */
    private void submitPivot(float px, float py) {
        JSONObject o = op("pivot");
        try {
            o.put("px", (double) px); o.put("py", (double) py);
            o.put("cx", (double) lb.centerX()); o.put("cy", (double) lb.centerY());
        } catch (JSONException ignored) { }
        host.submit(o);
        invalidate();
    }

    private void drawFreeBox(Canvas c, float hair) {
        MDoc.Pose p = freeBox();
        if (p == null) return;
        float[] q = corners(p, lb);
        p(Paint.Style.STROKE, Ui.BLUE, 1.5f * hair);
        android.graphics.Path box = new android.graphics.Path();
        box.moveTo(q[0], q[1]); box.lineTo(q[4], q[5]); box.lineTo(q[8], q[9]); box.lineTo(q[12], q[13]); box.close();
        c.drawPath(box, this.p);
        float r = 4.5f * dp * hair;
        for (int i = 0; i < 8; i++) {
            p(Paint.Style.FILL, 0xFFFFFFFF, hair);
            c.drawRect(q[i * 2] - r, q[i * 2 + 1] - r, q[i * 2] + r, q[i * 2 + 1] + r, this.p);
            p(Paint.Style.STROKE, Ui.BLUE, 1.2f * hair);
            c.drawRect(q[i * 2] - r, q[i * 2 + 1] - r, q[i * 2] + r, q[i * 2 + 1] + r, this.p);
        }
        // manija de giro: un palito desde el lado de arriba y un círculo con la flecha
        float[] rh = rotHandle(q, hair);
        p(Paint.Style.STROKE, Ui.BLUE, 1.5f * hair);
        c.drawLine(q[2], q[3], rh[0], rh[1], this.p);
        float rr = 9 * dp * hair;
        p(Paint.Style.FILL, xfMode == 2 && xfPose != null ? Ui.BLUE : 0xFFFFFFFF, hair);
        c.drawCircle(rh[0], rh[1], rr, this.p);
        p(Paint.Style.STROKE, Ui.BLUE, 1.5f * hair);
        c.drawCircle(rh[0], rh[1], rr, this.p);
        p(Paint.Style.STROKE, xfMode == 2 && xfPose != null ? 0xFFFFFFFF : Ui.BLUE, 1.6f * hair);
        RectF arc = new RectF(rh[0] - rr * 0.55f, rh[1] - rr * 0.55f, rh[0] + rr * 0.55f, rh[1] + rr * 0.55f);
        c.drawArc(arc, -60, 270, false, this.p);
        float ax = (float) (rh[0] + rr * 0.55f * Math.cos(Math.toRadians(-60))), ay = (float) (rh[1] + rr * 0.55f * Math.sin(Math.toRadians(-60)));
        c.drawLine(ax, ay, ax - rr * 0.35f, ay - rr * 0.05f, this.p);
        c.drawLine(ax, ay, ax + rr * 0.05f, ay + rr * 0.38f, this.p);
        if (xfMode == 2 && xfPose != null) { // cuántos grados
            p(Paint.Style.FILL, Ui.MARK, hair);
            this.p.setTextSize(13 * dp * hair);
            String deg = Math.round(((p.rot % 360) + 360) % 360) + "°";
            c.drawText(deg, rh[0] + rr * 1.4f, rh[1] + rr * 0.4f, this.p);
        }
        // centro de giro
        float[] pv = pivotOf(p);
        float cx0 = pv[0] + p.tx, cy0 = pv[1] + p.ty;
        boolean moving = xfMode == 4 && xfPose != null;
        if (moving) { cx0 = pvW[0]; cy0 = pvW[1]; }
        float pr = r * 1.35f; // un poco más grande: se toma con el dedo
        p(Paint.Style.FILL, moving ? Ui.BLUE : 0xFFFFFFFF, hair);
        c.drawCircle(cx0, cy0, pr, this.p);
        p(Paint.Style.STROKE, Ui.MARK, 1.2f * hair);
        c.drawCircle(cx0, cy0, pr, this.p);
        c.drawLine(cx0 - pr * 0.5f, cy0, cx0 + pr * 0.5f, cy0, this.p);
        c.drawLine(cx0, cy0 - pr * 0.5f, cx0, cy0 + pr * 0.5f, this.p);
    }

    /** Dónde va la manija de giro: 30 dp hacia afuera desde el medio del lado de arriba (sigue el giro). */
    private float[] rotHandle(float[] q, float hair) {
        float mx = (q[0] + q[8]) / 2, my = (q[1] + q[9]) / 2; // centro del cuadro
        float dx = q[2] - mx, dy = q[3] - my;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1e-3f) { dx = 0; dy = -1; len = 1; }
        float d = 30 * dp * hair;
        return new float[]{q[2] + dx / len * d, q[3] + dy / len * d};
    }

    private void p(Paint.Style st, int color, float w) { p.setStyle(st); p.setColor(color); p.setStrokeWidth(w); }
}
