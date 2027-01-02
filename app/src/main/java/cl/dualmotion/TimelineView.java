package cl.dualmotion;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Línea de tiempo: nombres de capas a la izquierda (ojo, candado, contorno) y la grilla de fotogramas.
 * Punto negro = fotograma clave; círculo vacío = clave vacío; gris = fotogramas con contenido;
 * rectángulo pequeño = fin del tramo. El cabezal rojo marca el fotograma actual.
 */
public final class TimelineView extends View {

    public interface Host {
        MDoc doc();
        State st();
        int shownFrame();
        void select(int layer, int frame);
        void toggle(int layer, String which);
        void addLayer();
        void delLayer();
        void frameMenu(int layer, int frame);
        /** Botón derecho sobre un fotograma (o sobre los elegidos): menú en ese punto de la línea de tiempo. */
        void framesMenu(float x, float y);
        /** Se empezó a elegir fotogramas: lo que estaba elegido en la mesa se suelta. */
        void rangeStarted();
        /** Mantener presionado el nombre: menú de la capa (renombrar, eliminar, subir, bajar…). */
        void layerMenu(int layer);
        /** Capas de la línea de tiempo que se ve (la escena o el símbolo que se edita). */
        java.util.List<MDoc.Layer> layers();
        /** Botón ♪: agregar un sonido. */
        void addSound();
        /** Un trozo de sonido se movió o se recortó. */
        void clipChange(int layer, int index, MDoc.Clip c);
        void clipMenu(int layer, int index);
        /** Se arrastró un fotograma clave a otro fotograma. */
        void moveKey(int layer, int from, int to);
        /** Se arrastró una capa (por su nombre) a otro lugar de la lista. */
        void moveLayer(int from, int to);
        /** Doble toque en el nombre de una capa: cambiarle el nombre. */
        void renameLayer(int layer);
        /** Se tocó el punto de un fotograma clave: seleccionar todo lo que tiene. */
        void keyTapped(int layer, int frame);
        /** Cambió el trozo de sonido elegido (para mostrar su volumen). */
        void clipSelected();
    }

    private final Host host;
    private final float dp;
    private final int headerH, rowH, cellW, nameW, iconW;
    private float scrollX, scrollY;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final int slop;

    public TimelineView(Context c, Host h) {
        super(c);
        host = h;
        dp = c.getResources().getDisplayMetrics().density;
        headerH = Math.round(26 * dp);
        rowH = Math.round(32 * dp);
        cellW = Math.round(15 * dp);
        nameW = Math.round(176 * dp);
        iconW = Math.round(22 * dp);
        tp.setTextSize(13 * dp);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
    }

    // ---------------------------------------------------------------- geometría
    private int gridW() { return Math.max(1, getWidth() - nameW); }
    private int frameAt(float x) { return (int) Math.floor((x - nameW + scrollX) / cellW); }
    private int rowAt(float y) { return (int) Math.floor((y - headerH + scrollY) / rowH); }
    private float cellX(int f) { return nameW + f * cellW - scrollX; }

    private void clampScroll() {
        MDoc d = host.doc();
        int frames = Math.max(MDoc.length(host.layers()), host.st().frame + 1) + 60;
        // en el PC se puede seguir a la derecha sin límite; en los teléfonos, hasta 60 fotogramas después del último
        if (!MotionActivity.desk) scrollX = Math.min(scrollX, frames * cellW - gridW());
        scrollX = Math.max(0, scrollX);
        scrollY = Math.max(0, Math.min(scrollY, host.layers().size() * rowH - (getHeight() - headerH)));
    }

    /** Desplaza la grilla para que se vea el fotograma f. */
    public void ensureVisible(int f) {
        float x0 = f * cellW, x1 = x0 + cellW;
        if (x0 < scrollX) scrollX = Math.max(0, x0 - cellW * 2);
        else if (x1 > scrollX + gridW()) scrollX = x1 - gridW() + cellW * 2;
        clampScroll();
        invalidate();
    }

    // ---------------------------------------------------------------- dibujo
    @Override protected void onDraw(Canvas c) {
        MDoc d = host.doc();
        State st = host.st();
        int cur = host.shownFrame();
        clampScroll();
        range = range();
        int w = getWidth(), h = getHeight();
        c.drawColor(Ui.PAPER);

        int f0 = Math.max(0, (int) (scrollX / cellW)), f1 = f0 + gridW() / cellW + 2;

        // ---- filas
        c.save();
        c.clipRect(0, headerH, w, h);
        java.util.List<MDoc.Layer> T = host.layers();
        if (host.st().inSymbol()) { p.setStyle(Paint.Style.FILL); p.setColor(Ui.TL_SYM); c.drawRect(0, headerH, nameW, h, p); }
        for (int l = 0; l < T.size(); l++) {
            float y = headerH + l * rowH - scrollY;
            if (y > h || y + rowH < headerH) continue;
            MDoc.Layer L = T.get(l);
            if (L.audio) drawAudio(c, L, l, y, f0, f1);
            else drawFrames(c, L, l, y, f0, f1, st, cur);
            drawName(c, L, l == st.layer, y);
            p.setColor(Ui.TL_ROW);
            p.setStrokeWidth(dp);
            c.drawLine(0, y + rowH, w, y + rowH, p);
        }
        c.restore();

        drawKeyDrag(c);
        drawLayerDrag(c);
        // ---- regla de fotogramas y cabezal
        drawRuler(c, f0, f1, cur, w);
        p.setColor(Ui.TL_LINE);
        p.setStrokeWidth(dp);
        c.drawLine(nameW, 0, nameW, h, p);
        float px = cellX(cur) + cellW / 2f;
        if (px >= nameW) {
            p.setColor(Ui.RED);
            p.setStrokeWidth(1.5f * dp);
            c.drawLine(px, headerH, px, h, p);
        }
    }

    private void drawFrames(Canvas c, MDoc.Layer L, int l, float y, int f0, int f1, State st, int cur) {
        c.save();
        c.clipRect(nameW, y, getWidth(), y + rowH);
        for (int f = f0; f <= f1; f++) {
            float x = cellX(f);
            int ki = MDoc.keyIndex(L, f);
            boolean inSpan = ki >= 0;
            MDoc.Key kk = inSpan ? L.keys.get(ki) : null;
            boolean content = kk != null && !kk.shapes.isEmpty();
            boolean tw = kk != null && kk.tween;
            // como en Flash 8: el tramo interpolado va de clave a clave, el clave final incluido (es la referencia)
            Integer pk = L.keys.containsKey(f) ? L.keys.lowerKey(f) : null;
            boolean tweenEnd = pk != null && L.keys.get(pk).tween;
            int bg = inSpan ? (tw || tweenEnd ? Ui.TL_TWEEN : content ? Ui.TL_FILL : Ui.TL_EMPTY)
                    : ((f + 1) % 5 == 0 ? Ui.TL_FIVE : Ui.TL_CELL);
            p.setStyle(Paint.Style.FILL);
            p.setColor(bg);
            c.drawRect(x, y, x + cellW, y + rowH, p);
            boolean selected = range == null ? l == st.layer && f == st.frame
                    : l >= range[0] && l <= range[1] && f >= range[2] && f <= range[3];
            if (selected) { p.setColor(Ui.TL_CUR); c.drawRect(x, y + dp, x + cellW, y + rowH - dp, p); }
            // líneas: en los tramos solo al empezar un clave
            p.setColor(inSpan ? Ui.TL_KEYLINE : Ui.TL_CELLLINE);
            p.setStrokeWidth(dp);
            if (!inSpan || L.keys.containsKey(f)) c.drawLine(x, y, x, y + rowH, p);
            float mx = x + cellW / 2f, my = y + rowH - 9 * dp;
            int ink = selected ? 0xFFFFFFFF : Ui.TL_INK;
            p.setColor(ink);
            p.setStrokeWidth(1.2f * dp);
            p.setStyle(Paint.Style.STROKE);
            if (tw) { // interpolación de movimiento: la flecha sale del punto del clave (punteada si falta el clave final)
                boolean ok = L.keys.higherKey(ki) != null;
                float x0 = f == ki ? mx + 4 * dp : x, x1 = x + cellW;
                if (ok) c.drawLine(x0, my, x1, my, p);
                else for (float xx = x0; xx < x1; xx += 4 * dp) c.drawLine(xx, my, Math.min(xx + 2 * dp, x1), my, p);
            }
            if (tweenEnd) { // y llega con la punta justo al punto del clave final
                float x1 = mx - 4.5f * dp;
                c.drawLine(x, my, x1, my, p);
                c.drawLine(x1, my, x1 - 4 * dp, my - 3 * dp, p);
                c.drawLine(x1, my, x1 - 4 * dp, my + 3 * dp, p);
            }
            if (L.keys.containsKey(f)) {
                p.setColor(ink);
                p.setStyle(content ? Paint.Style.FILL : Paint.Style.STROKE);
                p.setStrokeWidth(1.3f * dp);
                c.drawCircle(mx, my, 3.6f * dp, p);
            } else if (inSpan && !tw && (f == L.len - 1 || L.keys.containsKey(f + 1))) {
                // fin del tramo
                p.setColor(ink);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.1f * dp);
                c.drawRect(mx - 3 * dp, my - 4.5f * dp, mx + 3 * dp, my + 3.5f * dp, p);
            }
            if (f == L.len - 1) { // fin de la capa
                p.setStyle(Paint.Style.FILL);
                p.setColor(Ui.TL_KEYLINE);
                c.drawRect(x + cellW - dp, y, x + cellW, y + rowH, p);
            }
        }
        c.restore();
        p.setStyle(Paint.Style.FILL);
    }

    private void drawName(Canvas c, MDoc.Layer L, boolean selected, float y) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(selected ? Ui.GREEN : Ui.PAPER);
        c.drawRect(0, y, nameW, y + rowH, p);
        int ink = selected ? 0xFFFFFFFF : Ui.INK;
        tp.setColor(ink);
        tp.setFakeBoldText(selected);
        float textMax = nameW - 3 * iconW - 14 * dp, size = tp.getTextSize();
        if (L.fx.hasFx()) { // la capa tiene resplandor o sombra
            tp.setTextSize(size * 0.8f);
            float w = tp.measureText("fx");
            tp.setColor(selected ? 0xFFFFFFFF : Ui.ORANGE);
            c.drawText("fx", nameW - 3 * iconW - w - 2 * dp, y + rowH / 2f + size * 0.35f, tp);
            tp.setTextSize(size);
            tp.setColor(ink);
            textMax -= w + 4 * dp;
        }
        String name = (L.audio ? "♪ " : "") + L.name;
        String full = name;
        while (name.length() > 1 && tp.measureText(name) > textMax) name = name.substring(0, name.length() - 1);
        if (!name.equals(full)) name = name + "…";
        c.drawText(name, 10 * dp, y + rowH / 2f + tp.getTextSize() * 0.35f, tp);
        float cy = y + rowH / 2f;
        float ex = nameW - 3 * iconW + iconW / 2f, lx = ex + iconW, ox = lx + iconW;
        // ojo: punto = visible, ✕ rojo = oculta
        if (L.vis) { p.setColor(ink); c.drawCircle(ex, cy, 2.4f * dp, p); }
        else {
            p.setColor(selected ? 0xFFFFFFFF : Ui.RED);
            p.setStrokeWidth(2 * dp);
            c.drawLine(ex - 4 * dp, cy - 4 * dp, ex + 4 * dp, cy + 4 * dp, p);
            c.drawLine(ex - 4 * dp, cy + 4 * dp, ex + 4 * dp, cy - 4 * dp, p);
        }
        // candado
        if (L.lock) lockIcon(c, lx, cy, ink);
        else { p.setColor(selected ? 0xAAFFFFFF : Ui.OFF); c.drawCircle(lx, cy, 2.4f * dp, p); }
        if (L.audio) { p.setStyle(Paint.Style.FILL); return; }
        // contorno: cuadrado del color de la capa (hueco = modo contorno)
        p.setColor(L.color);
        p.setStyle(L.out ? Paint.Style.STROKE : Paint.Style.FILL);
        p.setStrokeWidth(1.6f * dp);
        r.set(ox - 5 * dp, cy - 5 * dp, ox + 5 * dp, cy + 5 * dp);
        c.drawRect(r, p);
        if (selected) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp); p.setColor(0xFFFFFFFF); c.drawRect(r, p); }
        p.setStyle(Paint.Style.FILL);
    }

    private void lockIcon(Canvas c, float x, float y, int color) {
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        c.drawRect(x - 4.5f * dp, y - 1 * dp, x + 4.5f * dp, y + 5 * dp, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.6f * dp);
        r.set(x - 3 * dp, y - 6 * dp, x + 3 * dp, y + 2 * dp);
        c.drawArc(r, 180, 180, false, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawRuler(Canvas c, int f0, int f1, int cur, int w) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.TL_HEAD);
        c.drawRect(0, 0, w, headerH, p);
        // botones de capas y encabezados de columnas
        tp.setColor(Ui.INK);
        tp.setFakeBoldText(true);
        float ty = headerH / 2f + tp.getTextSize() * 0.38f;
        tp.setTextSize(17 * dp);
        c.drawText("＋", 8 * dp, ty + 2 * dp, tp);
        c.drawText("−", 38 * dp, ty + 2 * dp, tp);
        tp.setColor(Ui.NOTE);
        c.drawText("♪", 68 * dp, ty + 2 * dp, tp);
        tp.setColor(Ui.INK);
        tp.setTextSize(13 * dp);
        float cy = headerH / 2f;
        float ex = nameW - 3 * iconW + iconW / 2f, lx = ex + iconW, ox = lx + iconW;
        Path eye = new Path();
        eye.moveTo(ex - 6 * dp, cy);
        eye.quadTo(ex, cy - 6 * dp, ex + 6 * dp, cy);
        eye.quadTo(ex, cy + 6 * dp, ex - 6 * dp, cy);
        p.setColor(Ui.INK);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.3f * dp);
        c.drawPath(eye, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(ex, cy, 2 * dp, p);
        lockIcon(c, lx, cy, Ui.INK);
        p.setStyle(Paint.Style.STROKE);
        c.drawRect(ox - 5 * dp, cy - 5 * dp, ox + 5 * dp, cy + 5 * dp, p);
        p.setStyle(Paint.Style.FILL);

        c.save();
        c.clipRect(nameW, 0, w, headerH);
        tp.setTextSize(11 * dp);
        tp.setFakeBoldText(false);
        for (int f = f0; f <= f1; f++) {
            float x = cellX(f);
            p.setColor(Ui.TL_LINE);
            p.setStrokeWidth(dp);
            float tick = (f + 1) % 5 == 0 ? 8 * dp : 4 * dp;
            c.drawLine(x, headerH - tick, x, headerH, p);
            if (f == 0 || (f + 1) % 5 == 0) {
                String s = String.valueOf(f + 1);
                tp.setColor(Ui.TL_NUM);
                c.drawText(s, x + cellW / 2f - tp.measureText(s) / 2, headerH - 10 * dp, tp);
            }
        }
        // cabezal
        float x = cellX(cur);
        String s = String.valueOf(cur + 1);
        float tw = Math.max(cellW, tp.measureText(s) + 6 * dp);
        r.set(x + cellW / 2f - tw / 2, 2 * dp, x + cellW / 2f + tw / 2, headerH - 2 * dp);
        p.setColor(Ui.RED);
        c.drawRoundRect(r, 3 * dp, 3 * dp, p);
        tp.setColor(0xFFFFFFFF);
        tp.setFakeBoldText(true);
        c.drawText(s, r.centerX() - tp.measureText(s) / 2, r.centerY() + tp.getTextSize() * 0.36f, tp);
        c.restore();
        tp.setTextSize(13 * dp);
        tp.setFakeBoldText(false);
        p.setColor(Ui.TL_LINE);
        p.setStrokeWidth(dp);
        c.drawLine(0, headerH, w, headerH, p);
    }

    // ---------------------------------------------------------------- toque
    private float downX, downY, lastX, lastY;
    private int zone; // 0 regla, 1 nombres, 2 grilla, 3 botones de capa
    private boolean moved, longDone;
    private final Runnable longPress = this::onLong;

    /**
     * PC: con el cabezal (o un clave) arrastrado hasta el borde derecho, la línea de tiempo sigue avanzando sola
     * aunque el mouse ya no pueda ir más allá.
     */
    private final Runnable edge = this::onEdge;
    private boolean edgeOn;

    private boolean atEdge() {
        if (!MotionActivity.desk || !moved || longDone) return false;
        if (ranging && lastX < nameW && scrollX > 0) return true;
        return (zone == 0 || keyDragL >= 0 || ranging) && lastX >= getWidth() - cellW;
    }

    private void onEdge() {
        edgeOn = atEdge();
        if (!edgeOn) return;
        scrollX += lastX < nameW ? -2 * cellW : 2 * cellW;
        clampScroll();
        if (ranging) rangeTo(lastX, lastY);
        else if (zone == 0) scrub(getWidth() - 1);
        else keyDragTo = frameAt(getWidth() - 1);
        invalidate();
        postDelayed(edge, 40);
    }

    private void stopEdge() { edgeOn = false; removeCallbacks(edge); }

    private void onLong() {
        if (moved) return;
        longDone = true;
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        int l = rowAt(downY);
        if (l < 0 || l >= host.layers().size()) return;
        if (zone == 2 && dragI >= 0) {
            dragClip = null;
            int f = frameAt(downX);
            if (f >= 0) host.select(dragL, f); // el cabezal va donde está el dedo: "Cortar" corta ahí
            host.clipMenu(dragL, dragI);
            invalidate();
            return;
        }
        if (zone == 2) { int f = frameAt(downX); if (f >= 0) { host.select(l, f); host.frameMenu(l, f); } }
        else if (zone == 1) host.layerMenu(l);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_POINTER_DOWN: // PC: el botón del medio (o Alt y arrastrar) desplaza la grilla
                if (!MotionActivity.desk) return true;
                lastX = downX = x; lastY = downY = y;
                moved = longDone = false;
                keyDragL = layerDragL = dragI = -1;
                zone = 4;
                return true;
            case MotionEvent.ACTION_DOWN:
                downX = lastX = x; downY = lastY = y;
                moved = longDone = false;
                zone = y < headerH ? (x < nameW ? 3 : 0) : (x < nameW ? 1 : 2);
                if (zone == 0) scrub(x);
                if (zone == 2) clipDown(x, y);
                // arrastrar el fotograma clave que ya está elegido lo mueve (como en Flash)
                // (en el PC, el que se eligió con un clic: desde cualquier otro, arrastrar elige varios)
                keyDragL = -1;
                ranging = false;
                shift = MotionActivity.desk && (e.getMetaState() & android.view.KeyEvent.META_SHIFT_ON) != 0;
                if (zone == 2 && dragI < 0 && !shift) {
                    int kl = rowAt(y), kf = frameAt(x);
                    MDoc.Layer KL = kl >= 0 && kl < host.layers().size() ? host.layers().get(kl) : null;
                    if (KL != null && !KL.audio && kl == host.st().layer && kf == host.st().frame && KL.keys.containsKey(kf)
                            && (!MotionActivity.desk || range() == null && kl == pickL && kf == pickF)) {
                        keyDragL = kl; keyDragFrom = kf; keyDragTo = kf;
                    }
                }
                // arrastrar el nombre de una capa (no sus íconos) la cambia de lugar
                layerDragL = -1;
                if (zone == 1 && x < nameW - 3 * iconW) {
                    int ll = rowAt(y);
                    if (ll >= 0 && ll < host.layers().size()) { layerDragL = ll; layerDragTo = ll; layerDragY = y; }
                }
                if (zone == 1 || zone == 2) postDelayed(longPress, 500);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!moved && Math.hypot(x - downX, y - downY) > slop) { moved = true; removeCallbacks(longPress); }
                if (moved && !longDone) {
                    if (zone == 0) scrub(x);
                    else if (zone == 2 && dragI >= 0) clipMove(x);
                    else if (ranging || rangeStart()) rangeTo(x, y);
                    else if (keyDragL >= 0) { keyDragTo = Math.max(0, frameAt(x)); invalidate(); }
                    else if (layerDragL >= 0) {
                        // cerca del borde de arriba o de abajo la lista se desplaza sola
                        if (y < headerH + rowH / 2f) scrollY -= rowH / 4f;
                        else if (y > getHeight() - rowH / 2f) scrollY += rowH / 4f;
                        clampScroll();
                        layerDragY = y;
                        layerDragTo = Math.max(0, Math.min(host.layers().size() - 1, rowAt(Math.max(headerH, Math.min(getHeight() - 1, y)))));
                        invalidate();
                    }
                    else if (zone == 1 || zone == 2 || zone == 4) {
                        if (zone != 1) scrollX -= x - lastX;
                        scrollY -= y - lastY;
                        clampScroll();
                        invalidate();
                    }
                }
                lastX = x; lastY = y;
                if (!edgeOn && atEdge()) { edgeOn = true; postDelayed(edge, 40); }
                return true;
            case MotionEvent.ACTION_UP:
                stopEdge();
                removeCallbacks(longPress);
                if (ranging) { ranging = false; invalidate(); return true; }
                if (keyDragL >= 0 && moved && !longDone) {
                    int kl = keyDragL;
                    keyDragL = -1;
                    pickL = kl; pickF = keyDragTo;
                    if (keyDragTo != keyDragFrom) host.moveKey(kl, keyDragFrom, keyDragTo);
                    invalidate();
                    return true;
                }
                keyDragL = -1;
                if (layerDragL >= 0 && moved && !longDone) {
                    int from = layerDragL, to = layerDragTo;
                    layerDragL = -1;
                    if (to != from) host.moveLayer(from, to);
                    invalidate();
                    return true;
                }
                layerDragL = -1;
                if (dragI >= 0 && moved && !longDone && dragClip != null) {
                    host.clipChange(dragL, dragI, dragClip);
                    host.select(dragL, host.st().frame); // sigue elegido: su capa queda como la actual (Supr, ✂)
                }
                else if (!moved && !longDone) tap(x, y);
                dragClip = null;
                dragI = -1;
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                stopEdge();
                removeCallbacks(longPress);
                keyDragL = -1;
                layerDragL = -1;
                ranging = false;
                dragClip = null;
                dragI = -1;
                invalidate();
                return true;
        }
        return true;
    }

    private void scrub(float x) {
        int f = Math.max(0, frameAt(Math.max(nameW, x)));
        if (f != host.st().frame) host.select(host.st().layer, f);
    }

    private void tap(float x, float y) {
        if (zone == 3) {
            if (x < 32 * dp) host.addLayer();
            else if (x < 62 * dp) host.delLayer();
            else if (x < 96 * dp) host.addSound();
            return;
        }
        if (zone == 0 || zone == 4) return;
        int l = rowAt(y);
        if (l < 0 || l >= host.layers().size()) return;
        if (zone == 1) {
            float ex0 = nameW - 3 * iconW;
            if (x >= ex0) {
                int col = (int) ((x - ex0) / iconW);
                host.toggle(l, col == 0 ? "vis" : col == 1 ? "lock" : "out");
            } else {
                long now = android.os.SystemClock.uptimeMillis();
                boolean dbl = l == lastNameTapL && now - lastNameTapT < 400;
                lastNameTapL = dbl ? -1 : l;
                lastNameTapT = now;
                host.select(l, host.st().frame);
                if (dbl) host.renameLayer(l);
            }
            return;
        }
        int f = frameAt(x);
        if (f >= 0) {
            if (shift) { // Mayús + clic: desde el fotograma actual (o donde empezó lo elegido) hasta aquí
                if (range() == null) { ancL = host.st().layer; ancF = host.st().frame; host.rangeStarted(); }
                rangeTo(x, y);
                return;
            }
            host.select(l, f);
            pickL = l; pickF = f;
            MDoc.Layer L = host.layers().get(l);
            if (!L.audio && L.keys.containsKey(f)) host.keyTapped(l, f);
        }
    }

    // ---------------------------------------------------------------- elegir varios fotogramas (PC, como en Flash)
    private int ancL, ancF, endL, endF;              // dónde empezó y hasta dónde llega lo elegido
    private java.util.List<MDoc.Layer> rangeOf;      // la línea de tiempo donde se eligió (null = nada)
    private boolean ranging, shift;
    private int[] range;                             // el de este dibujo
    private int pickL = -1, pickF = -1;              // el fotograma que se eligió con un clic (arrastrarlo lo mueve)

    /** Fotogramas elegidos: {primera capa, última capa, primer fotograma, último fotograma}, o null. */
    int[] range() {
        java.util.List<MDoc.Layer> T = host.layers();
        if (rangeOf == null || rangeOf != T || Math.max(ancL, endL) >= T.size()) return null;
        return new int[]{Math.min(ancL, endL), Math.max(ancL, endL), Math.min(ancF, endF), Math.max(ancF, endF)};
    }

    /** Elige un solo fotograma, como si se hubiera arrastrado dentro de él. */
    void pickOne(int l, int f) { ancL = endL = l; ancF = endF = f; rangeOf = host.layers(); invalidate(); }

    void clearRange() { if (rangeOf != null) { rangeOf = null; invalidate(); } }

    /** ¿Este arrastre elige fotogramas? Solo con el mouse del PC y sobre una capa: con el dedo, arrastrar desplaza. */
    private boolean rangeStart() {
        if (!MotionActivity.desk || zone != 2 || keyDragL >= 0) return false;
        int l = rowAt(downY), f = frameAt(downX);
        if (l < 0 || l >= host.layers().size() || f < 0) return false;
        if (!shift || range() == null) {
            ancL = shift ? host.st().layer : l;
            ancF = shift ? host.st().frame : f;
        }
        ranging = true;
        host.rangeStarted();
        return true;
    }

    /** Lleva lo elegido (y el cabezal) hasta el fotograma que está en ese punto. */
    private void rangeTo(float x, float y) {
        if (ranging) { // más arriba o más abajo de lo que se ve, la lista de capas se desplaza sola
            if (y < headerH) scrollY -= rowH / 4f;
            else if (y > getHeight()) scrollY += rowH / 4f;
            clampScroll();
        }
        int l = Math.max(0, Math.min(host.layers().size() - 1, rowAt(Math.max(headerH, Math.min(getHeight() - 1, y)))));
        int f = Math.max(0, frameAt(Math.max(nameW, Math.min(getWidth() - 1, x))));
        if (rangeOf == host.layers() && l == endL && f == endF) { invalidate(); return; }
        if (l != host.st().layer || f != host.st().frame) host.select(l, f); // suelta lo elegido: se pone después
        endL = l; endF = f;
        rangeOf = host.layers();
        pickL = pickF = -1;
        invalidate();
    }

    /** Botón derecho: sobre lo elegido lo conserva; en otro fotograma, elige ese. Abre el menú ahí mismo. */
    @Override public boolean performContextClick(float x, float y) {
        int l = rowAt(y), f = frameAt(x);
        if (y < headerH || l < 0 || l >= host.layers().size()) return true;
        removeCallbacks(longPress);
        downX = lastX = x; downY = lastY = y;
        moved = false;
        zone = x < nameW ? 1 : 2;
        dragI = -1;
        if (zone == 2) clipDown(x, y);
        if (zone == 1 || host.layers().get(l).audio) onLong();
        else {
            int[] r = range();
            if (r == null || l < r[0] || l > r[1] || f < r[2] || f > r[3]) { clearRange(); host.select(l, f); }
            host.framesMenu(x, y);
        }
        longDone = true;
        dragI = -1;
        return true;
    }

    /** Rueda del mouse (View.onWheel del PC): las capas, si no caben; si caben o con Mayús, los fotogramas. */
    protected boolean onWheel(float x, float y, float dy, boolean sh) {
        if (!sh && host.layers().size() * rowH > getHeight() - headerH) scrollY += dy; else scrollX += dy;
        clampScroll();
        invalidate();
        return true;
    }

    // ---------------------------------------------------------------- mover fotogramas clave
    private int keyDragL = -1, keyDragFrom, keyDragTo;

    /** Mientras se arrastra un clave: su punto en el lugar donde quedará, con un marco naranjo. */
    private void drawKeyDrag(Canvas c) {
        if (keyDragL < 0 || keyDragTo == keyDragFrom) return;
        float y = headerH + keyDragL * rowH - scrollY, x = cellX(keyDragTo);
        c.save();
        c.clipRect(nameW, headerH, getWidth(), getHeight());
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * dp);
        p.setColor(Ui.ORANGE);
        c.drawRect(x + dp, y + dp, x + cellW - dp, y + rowH - dp, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(x + cellW / 2f, y + rowH - 9 * dp, 3.6f * dp, p);
        c.restore();
    }

    // ---------------------------------------------------------------- ordenar capas arrastrando
    private int layerDragL = -1, layerDragTo;
    private int lastNameTapL = -1;
    private long lastNameTapT;
    private float layerDragY;

    /** Mientras se arrastra una capa: una línea naranja donde quedará y su nombre siguiendo el dedo. */
    private void drawLayerDrag(Canvas c) {
        if (layerDragL < 0 || !moved || longDone) return;
        java.util.List<MDoc.Layer> T = host.layers();
        if (layerDragL >= T.size()) return;
        c.save();
        c.clipRect(0, headerH, getWidth(), getHeight());
        // dónde queda: arriba de la fila de destino si sube, abajo si baja
        float ly = headerH + (layerDragTo > layerDragL ? layerDragTo + 1 : layerDragTo) * rowH - scrollY;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.ORANGE);
        c.drawRect(0, ly - 1.5f * dp, getWidth(), ly + 1.5f * dp, p);
        c.drawCircle(4 * dp, ly, 4 * dp, p);
        // la capa "en la mano"
        float top = layerDragY - rowH / 2f;
        p.setColor((Ui.FILL & 0x00FFFFFF) | 0xE6000000);
        r.set(2 * dp, top, nameW - 2 * dp, top + rowH);
        c.drawRoundRect(r, 6 * dp, 6 * dp, p);
        tp.setColor(0xFFFFFFFF);
        tp.setTextSize(13 * dp);
        String nm = T.get(layerDragL).name;
        c.drawText(nm == null ? "" : nm, 12 * dp, top + rowH / 2f + 4.5f * dp, tp);
        c.restore();
    }

    // ---------------------------------------------------------------- capas de sonido
    /** Trozo seleccionado (capa, índice) para cortar o borrar. */
    int selClipL = -1, selClipI = -1;
    private int dragL = -1, dragI = -1, dragMode; // 0 mover, 1 recortar el inicio, 2 recortar el final
    private MDoc.Clip dragClip, dragFrom;

    private float msX(long ms) { return nameW + ms * host.doc().fps / 1000f * cellW - scrollX; }

    private void drawAudio(Canvas c, MDoc.Layer L, int l, float y, int f0, int f1) {
        c.save();
        c.clipRect(nameW, y, getWidth(), y + rowH);
        p.setStyle(Paint.Style.FILL);
        p.setColor(L.vis ? Ui.SND_ROW : Ui.FIELD);
        c.drawRect(nameW, y, getWidth(), y + rowH, p);
        p.setColor(Ui.SND_LINE);
        p.setStrokeWidth(dp);
        for (int f = f0; f <= f1; f++) if ((f + 1) % 5 == 0) { float x = cellX(f) + cellW; c.drawLine(x, y, x, y + rowH, p); }
        for (int i = 0; i < L.clips.size(); i++) {
            MDoc.Clip k = l == dragL && i == dragI && dragClip != null ? dragClip : L.clips.get(i);
            boolean sel = l == selClipL && i == selClipI;
            drawClip(c, k, y, sel, L.vis, L.vol);
        }
        // dónde corta ✂: al comienzo del fotograma del cabezal (línea punteada sobre el sonido)
        if (l == host.st().layer) {
            int cur = host.st().frame;
            long t = (long) cur * 1000 / host.doc().fps;
            for (MDoc.Clip k : L.clips) if (t > k.at && t < k.end()) {
                float x = msX(t);
                p.setColor(Ui.DANGER);
                p.setStrokeWidth(1.5f * dp);
                for (float yy = y + 3 * dp; yy < y + rowH - 3 * dp; yy += 6 * dp) c.drawLine(x, yy, x, Math.min(yy + 3 * dp, y + rowH - 3 * dp), p);
                tp.setColor(Ui.DANGER);
                tp.setTextSize(11 * dp);
                c.drawText("✂", x + 2 * dp, y + rowH - 6 * dp, tp);
                tp.setTextSize(13 * dp);
                break;
            }
        }
        c.restore();
    }

    private void drawClip(Canvas c, MDoc.Clip k, float y, boolean sel, boolean on, float layerVol) {
        float x0 = msX(k.at), x1 = msX(k.end());
        if (x1 < nameW || x0 > getWidth()) return;
        r.set(x0, y + 3 * dp, x1, y + rowH - 3 * dp);
        p.setStyle(Paint.Style.FILL);
        p.setColor(!on ? Ui.SUNK : sel ? Ui.CLIP_SEL : Ui.CLIP);
        c.drawRoundRect(r, 4 * dp, 4 * dp, p);
        // forma de onda (un pico cada 10 ms)
        float[] pk = Sounds.peaks(k.s);
        float pxPerMs = host.doc().fps / 1000f * cellW;
        float mid = r.centerY(), half = r.height() / 2 - 2 * dp;
        p.setColor(on ? Ui.SOUND : Ui.OFF);
        p.setStrokeWidth(Math.max(1, dp));
        if (pk != null) {
            float step = Math.max(1.5f * dp, pxPerMs * Sounds.PEAK_MS);
            for (float x = Math.max(x0, nameW); x < Math.min(x1, getWidth()); x += step) {
                int ms0 = k.in + (int) ((x - x0) / pxPerMs), ms1 = k.in + (int) ((x + step - x0) / pxPerMs);
                float a = 0;
                for (int j = ms0 / Sounds.PEAK_MS; j <= ms1 / Sounds.PEAK_MS && j < pk.length; j++) a = Math.max(a, pk[j]);
                float hh = Math.max(dp * 0.5f, Math.min(1f, a * k.vol * layerVol) * half);
                c.drawLine(x, mid - hh, x, mid + hh, p);
            }
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(sel ? 2.2f * dp : dp);
        p.setColor(sel ? Ui.CLIP_INK : Ui.NOTE);
        c.drawRoundRect(r, 4 * dp, 4 * dp, p);
        if (sel) { // manillas para recortar
            p.setStyle(Paint.Style.FILL);
            c.drawRect(x0, r.top, x0 + 4 * dp, r.bottom, p);
            c.drawRect(x1 - 4 * dp, r.top, x1, r.bottom, p);
        }
        p.setStyle(Paint.Style.FILL);
        MDoc.Sound snd = host.doc().sound(k.s);
        String label = snd == null ? "?" : pk == null ? snd.name + " (cargando…)" : snd.name;
        tp.setTextSize(10 * dp);
        tp.setColor(Ui.CLIP_INK);
        if (x1 - x0 > 30 * dp) {
            c.save();
            c.clipRect(r);
            c.drawText(label, Math.max(x0, nameW) + 5 * dp, r.top + tp.getTextSize() + 1 * dp, tp);
            c.restore();
        }
        tp.setTextSize(13 * dp);
    }

    /** ¿El dedo bajó sobre un trozo de sonido? Lo selecciona y prepara para moverlo o recortarlo. */
    private void clipDown(float x, float y) {
        dragI = -1;
        dragClip = null;
        int l = rowAt(y);
        MDoc.Layer L = l >= 0 && l < host.layers().size() ? host.layers().get(l) : null;
        if (L == null || !L.audio) return;
        for (int i = L.clips.size() - 1; i >= 0; i--) {
            MDoc.Clip k = L.clips.get(i);
            float x0 = msX(k.at), x1 = msX(k.end());
            if (x < x0 - 6 * dp || x > x1 + 6 * dp) continue;
            dragL = l; dragI = i;
            dragFrom = k.copy();
            float edge = Math.min(14 * dp, (x1 - x0) / 3);
            dragMode = x - x0 < edge ? 1 : x1 - x < edge ? 2 : 0;
            selClipL = l; selClipI = i;
            invalidate();
            host.clipSelected();
            return;
        }
        if (selClipL >= 0) { selClipL = selClipI = -1; host.clipSelected(); }
    }

    private void clipMove(float x) {
        MDoc d = host.doc();
        int frameMs = Math.max(1, 1000 / d.fps);
        int df = Math.round((x - downX) / cellW);
        int dms = (int) Math.round(df * 1000.0 / d.fps);
        MDoc.Clip k = dragFrom.copy();
        MDoc.Sound snd = d.sound(k.s);
        int total = snd == null ? k.in + k.len : snd.dur;
        if (dragMode == 0) k.at = Math.max(0, dragFrom.at + dms);
        else if (dragMode == 1) {
            int na = dragFrom.at + dms;
            na = Math.max(na, dragFrom.at - dragFrom.in);       // no antes del comienzo del sonido
            na = Math.max(0, Math.min(na, dragFrom.end() - frameMs));
            k.in = dragFrom.in + (na - dragFrom.at);
            k.len = dragFrom.end() - na;
            k.at = na;
        } else {
            k.len = Math.max(frameMs, Math.min(dragFrom.len + dms, total - dragFrom.in));
        }
        dragClip = k;
        invalidate();
    }

    /** Toque simple en una fila de sonido: también selecciona el trozo (lo hace clipDown). */
    public void clearClipSel() { clearRange(); selClipL = selClipI = -1; invalidate(); host.clipSelected(); }
}
