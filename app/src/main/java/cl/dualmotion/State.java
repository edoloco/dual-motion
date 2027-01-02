package cl.dualmotion;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Estado de trabajo que decide el principal (herramienta, colores, capa y fotograma actuales, papel cebolla).
 * Viaja al extendido como {t:"moState", …}.
 */
public final class State {
    public static final int SEL = 0, SUB = 1, FREE = 2, PEN = 3, LINE = 4, RECT = 5, OVAL = 6, PENCIL = 7,
            BRUSH = 8, BUCKET = 9, INK = 10, DROPPER = 11, ERASER = 12, HAND = 13, TEXT = 14;
    public static final String[] NAMES = {"Selección", "Subselección", "Transformación libre", "Pluma", "Línea",
            "Rectángulo", "Óvalo", "Lápiz", "Pincel", "Cubo de pintura", "Bote de tinta", "Cuentagotas", "Borrador",
            "Mano", "Texto"};
    public static final int TOOLS = NAMES.length;
    /** Orden en que se muestran las herramientas (el número de cada una no cambia: va guardado). */
    public static final int[] ORDER = {SEL, SUB, FREE, PEN, TEXT, LINE, RECT, OVAL, PENCIL, BRUSH, BUCKET, INK,
            DROPPER, ERASER, HAND};

    public int tool = PENCIL;
    public int stroke = 0xFF000000, fill = 0xFFF57C1F;
    public float width = 3;
    public int layer, frame;
    public boolean onion;
    /** Cubo de pintura (como el balde de DUAL-Draw): tolerancia de color, huecos a cerrar (px de la mesa) y si
     *  mira todas las capas o solo la actual. */
    public int tol = 40, gap = 2;
    public boolean fillAll;
    /** Modos del pincel y del borrador (ver Brush), como en Flash. */
    public int brushMode, eraseMode;
    /** Lápiz: unir los extremos que quedan cerca y estilizar las figuras reconocidas (ver Trazo). */
    public boolean penJoin, penStyle;
    /**
     * Edición de un símbolo en el lugar: sym = id del símbolo ("" = la escena). layer y frame son entonces los
     * del símbolo; pl, pf, pi dicen dónde está la instancia por la que se entró (capa, fotograma y forma en la
     * escena), para dibujarla en su lugar y volver.
     */
    public String sym = "";
    public int pl, pf, pi;
    /** Dónde está la instancia: "" = la escena, o el id del símbolo que la contiene (símbolo dentro de símbolo). */
    public String psym = "";

    /** Un nivel de afuera cuando se edita un símbolo dentro de otro: el símbolo de ese nivel y dónde estaba su
     *  instancia (en psym: la escena o el símbolo de más afuera). */
    public static final class Level {
        public String sym = "", psym = "";
        public int pl, pf, pi;
    }

    /** Los niveles de afuera, del más externo (en la escena) al de justo afuera del actual. */
    public final java.util.ArrayList<Level> outer = new java.util.ArrayList<>();

    public boolean inSymbol() { return sym != null && !sym.isEmpty(); }

    /** Todos los niveles, del de la escena al símbolo que se edita (vacío en la escena). */
    public java.util.List<Level> chain() {
        java.util.ArrayList<Level> l = new java.util.ArrayList<>(outer);
        if (inSymbol()) {
            Level c = new Level();
            c.sym = sym; c.psym = psym; c.pl = pl; c.pf = pf; c.pi = pi;
            l.add(c);
        }
        return l;
    }

    /** El fotograma de la escena en que se entró al primer símbolo (o el actual, en la escena). */
    public int rootFrame() { return !inSymbol() ? frame : outer.isEmpty() ? pf : outer.get(0).pf; }

    public void setRootFrame(int f) {
        if (!inSymbol()) frame = f;
        else if (outer.isEmpty()) pf = f;
        else outer.get(0).pf = f;
    }

    /** Vuelve a la escena (de cualquier profundidad). */
    public void toScene() {
        if (!inSymbol()) return;
        Level r = outer.isEmpty() ? null : outer.get(0);
        layer = r == null ? pl : r.pl;
        frame = r == null ? pf : r.pf;
        sym = ""; psym = "";
        outer.clear();
    }

    /**
     * Colores tomados con el cuentagotas. Los rellenos del cubo y del pincel no tienen línea (trazo 0, grosor 0): de
     * ellos se toma solo el relleno, para que la pluma y las demás no queden dibujando líneas invisibles.
     */
    public void pick(int stroke, int fill, float width) {
        this.fill = fill;
        if (width <= 0) return;
        this.width = width;
        if (stroke != 0) this.stroke = stroke;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("tool", tool); o.put("sc", stroke); o.put("fc", fill); o.put("sw", (double) width);
            o.put("l", layer); o.put("f", frame); o.put("on", onion); o.put("gap", gap); o.put("tol", tol); o.put("fa", fillAll);
            o.put("bm", brushMode); o.put("em", eraseMode);
            o.put("pj", penJoin); o.put("pst", penStyle);
            o.put("sym", sym); o.put("pl", pl); o.put("pf", pf); o.put("pi", pi); o.put("ps", psym);
            org.json.JSONArray up = new org.json.JSONArray();
            for (Level v : outer) {
                JSONObject u = new JSONObject();
                u.put("sym", v.sym); u.put("ps", v.psym); u.put("pl", v.pl); u.put("pf", v.pf); u.put("pi", v.pi);
                up.put(u);
            }
            o.put("up", up);
        } catch (JSONException ignored) { }
        return o;
    }

    public void from(JSONObject o) {
        tool = o.optInt("tool", tool);
        stroke = o.optInt("sc", stroke);
        fill = o.optInt("fc", fill);
        float w = (float) o.optDouble("sw", width);
        if (w > 0) width = w; // una versión anterior podía mandar 0
        layer = o.optInt("l", layer);
        frame = o.optInt("f", frame);
        onion = o.optBoolean("on", onion);
        gap = o.optInt("gap", gap);
        tol = o.optInt("tol", tol);
        fillAll = o.optBoolean("fa", fillAll);
        brushMode = o.optInt("bm", brushMode);
        eraseMode = o.optInt("em", eraseMode);
        penJoin = o.optBoolean("pj", penJoin);
        penStyle = o.optBoolean("pst", penStyle);
        sym = o.optString("sym", "");
        pl = o.optInt("pl"); pf = o.optInt("pf"); pi = o.optInt("pi");
        psym = o.optString("ps", "");
        outer.clear();
        org.json.JSONArray up = o.optJSONArray("up");
        for (int i = 0; up != null && i < up.length(); i++) {
            JSONObject u = up.optJSONObject(i);
            if (u == null) continue;
            Level v = new Level();
            v.sym = u.optString("sym", ""); v.psym = u.optString("ps", "");
            v.pl = u.optInt("pl"); v.pf = u.optInt("pf"); v.pi = u.optInt("pi");
            outer.add(v);
        }
    }
}
