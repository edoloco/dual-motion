package cl.dualmotion;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Guardar y abrir documentos grandes sin tenerlos enteros en memoria como texto.
 *
 * Escribir: capture() toma en el hilo de la pantalla solo referencias (las formas no se modifican una vez dentro
 * del documento: los cambios se hacen sobre copias) y el texto de las cabeceras; writeTo() escribe después, en
 * otro hilo, pieza por pieza, reusando el JSON de cada forma (Shape.jsonStr).
 *
 * Leer: read() recorre el texto de corrido y arma cada fotograma clave apenas lo lee; nunca construye el árbol
 * JSON del documento entero (con 700 fotogramas eso eran cientos de MB y la app se caía).
 */
final class DocIO {
    private DocIO() { }

    // ================================================================ escribir
    static final class Capture {
        String head;
        final List<LayerCap> layers = new ArrayList<>();
        final List<SymCap> syms = new ArrayList<>();

        void writeTo(Writer w) throws IOException {
            w.write(head, 0, head.length() - 1);
            w.write(",\"layers\":[");
            for (int i = 0; i < layers.size(); i++) { if (i > 0) w.write(','); layers.get(i).writeTo(w); }
            w.write(']');
            if (!syms.isEmpty()) {
                w.write(",\"symbols\":[");
                for (int i = 0; i < syms.size(); i++) {
                    if (i > 0) w.write(',');
                    SymCap s = syms.get(i);
                    w.write(s.head, 0, s.head.length() - 1);
                    w.write(",\"layers\":[");
                    for (int j = 0; j < s.layers.size(); j++) { if (j > 0) w.write(','); s.layers.get(j).writeTo(w); }
                    w.write("]}");
                }
                w.write(']');
            }
            w.write('}');
        }

        String asString() {
            java.io.StringWriter sw = new java.io.StringWriter();
            try { writeTo(sw); } catch (IOException ignored) { }
            return sw.toString();
        }
    }

    static final class LayerCap {
        String head;
        String[] keyHeads;
        MDoc.Shape[][] shapes;

        void writeTo(Writer w) throws IOException {
            w.write(head, 0, head.length() - 1);
            w.write(",\"keys\":[");
            for (int i = 0; i < keyHeads.length; i++) {
                if (i > 0) w.write(',');
                String k = keyHeads[i];
                w.write(k, 0, k.length() - 1);
                w.write(",\"s\":[");
                MDoc.Shape[] ss = shapes[i];
                for (int j = 0; j < ss.length; j++) { if (j > 0) w.write(','); w.write(ss[j].jsonStr()); }
                w.write("]}");
            }
            w.write("]}");
        }
    }

    static final class SymCap {
        String head;
        final List<LayerCap> layers = new ArrayList<>();
    }

    static Capture capture(MDoc d, JSONObject extra) {
        Capture c = new Capture();
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1); o.put("w", d.w); o.put("h", d.h); o.put("fps", d.fps);
            o.put("scene", d.scene); o.put("seq", d.seq);
            if (!d.sounds.isEmpty()) {
                JSONArray ss = new JSONArray();
                for (MDoc.Sound s : d.sounds) ss.put(s.toJson());
                o.put("sounds", ss);
            }
            if (!d.symbols.isEmpty()) o.put("symSeq", d.symSeq);
            if (!d.images.isEmpty()) {
                JSONArray is = new JSONArray();
                for (MDoc.Image m : d.images) is.put(m.toJson());
                o.put("images", is);
            }
            if (extra != null) for (java.util.Iterator<String> it = extra.keys(); it.hasNext(); ) {
                String k = it.next();
                o.put(k, extra.get(k));
            }
            c.head = o.toString();
            for (MDoc.Layer L : d.layers) c.layers.add(capture(L));
            for (MDoc.Symbol S : d.symbols) {
                SymCap sc = new SymCap();
                JSONObject h = new JSONObject();
                h.put("id", S.id); h.put("name", S.name);
                sc.head = h.toString();
                for (MDoc.Layer L : S.layers) sc.layers.add(capture(L));
                c.syms.add(sc);
            }
        } catch (JSONException ignored) { }
        return c;
    }

    private static LayerCap capture(MDoc.Layer L) throws JSONException {
        LayerCap lc = new LayerCap();
        JSONObject o = new JSONObject();
        o.put("name", L.name); o.put("vis", L.vis); o.put("lock", L.lock); o.put("out", L.out);
        o.put("color", L.color); o.put("len", L.len);
        L.fx.putFx(o);
        if (L.audio) {
            o.put("type", "audio");
            if (L.vol != 1) o.put("v", Math.round(L.vol * 100) / 100.0);
            JSONArray cs = new JSONArray();
            for (MDoc.Clip k : L.clips) cs.put(k.toJson());
            o.put("clips", cs);
        }
        lc.head = o.toString();
        int n = L.keys.size(), i = 0;
        lc.keyHeads = new String[n];
        lc.shapes = new MDoc.Shape[n][];
        for (Map.Entry<Integer, MDoc.Key> e : L.keys.entrySet()) {
            JSONObject k = new JSONObject();
            k.put("f", e.getKey());
            e.getValue().toJson(k);
            lc.keyHeads[i] = k.toString();
            lc.shapes[i] = e.getValue().shapes.toArray(new MDoc.Shape[0]);
            i++;
        }
        return lc;
    }

    // ================================================================ leer
    static final class Parsed {
        JSONObject head = new JSONObject();
        final List<MDoc.Layer> layers = new ArrayList<>();
        final List<MDoc.Symbol> symbols = new ArrayList<>();
    }

    static Parsed read(Reader r) throws IOException, JSONException {
        P p = new P(r);
        Parsed out = new Parsed();
        p.expect('{');
        if (p.peekNonWs() == '}') { p.next(); return out; }
        do {
            String name = p.string();
            p.expect(':');
            if ("layers".equals(name)) {
                p.array(() -> out.layers.add(layer(p)));
            } else if ("symbols".equals(name)) {
                p.array(() -> out.symbols.add(symbol(p)));
            } else out.head.put(name, p.value());
        } while (p.comma('}'));
        if (!out.head.has("v") && out.layers.isEmpty()) throw new JSONException("no es un documento");
        return out;
    }

    private static MDoc.Layer layer(P p) throws IOException, JSONException {
        JSONObject head = new JSONObject();
        List<JSONObject> keys = new ArrayList<>();
        MDoc.Layer[] L = {null};
        p.expect('{');
        if (p.peekNonWs() == '}') { p.next(); }
        else do {
            String name = p.string();
            p.expect(':');
            if ("keys".equals(name)) {
                if (L[0] == null) { L[0] = MDoc.Layer.from(head); L[0].keys.clear(); }
                final MDoc.Layer lay = L[0];
                p.array(() -> { // cada clave se arma apenas se lee
                    Object v = p.value();
                    if (!(v instanceof JSONObject)) return;
                    JSONObject ko = (JSONObject) v;
                    int f = Math.max(0, ko.optInt("f"));
                    lay.keys.put(f, MDoc.keyFrom(ko));
                    if (f >= lay.len) lay.len = f + 1;
                });
            } else head.put(name, p.value());
        } while (p.comma('}'));
        MDoc.Layer res;
        if (L[0] == null) res = MDoc.Layer.from(head);
        else { // los campos que vinieran después de "keys"
            MDoc.Layer h = MDoc.Layer.from(head);
            res = L[0];
            res.name = h.name; res.vis = h.vis; res.lock = h.lock; res.out = h.out; res.color = h.color;
            res.audio = h.audio; res.vol = h.vol; res.fx.copyFx(h.fx);
            res.clips.clear(); res.clips.addAll(h.clips);
            res.len = Math.max(res.len, h.len);
        }
        if (!res.keys.containsKey(0)) res.keys.put(0, new MDoc.Key());
        return res;
    }

    private static MDoc.Symbol symbol(P p) throws IOException, JSONException {
        MDoc.Symbol S = new MDoc.Symbol();
        S.name = "Símbolo";
        p.expect('{');
        if (p.peekNonWs() == '}') p.next();
        else do {
            String name = p.string();
            p.expect(':');
            if ("layers".equals(name)) p.array(() -> S.layers.add(layer(p)));
            else {
                Object v = p.value();
                if ("id".equals(name)) S.id = String.valueOf(v);
                else if ("name".equals(name)) S.name = String.valueOf(v);
            }
        } while (p.comma('}'));
        if (S.id == null) S.id = "";
        if (S.layers.isEmpty()) {
            MDoc.Layer L = new MDoc.Layer();
            L.name = "Capa 1";
            L.keys.put(0, new MDoc.Key());
            S.layers.add(L);
        }
        return S;
    }

    interface Elem { void read() throws IOException, JSONException; }

    /** Lector JSON mínimo, de corrido (sin dependencias, también funciona fuera del teléfono para probarlo). */
    static final class P {
        private final Reader r;
        private final char[] buf = new char[1 << 15];
        private int pos, len;
        private final StringBuilder sb = new StringBuilder();

        P(Reader r) { this.r = r; }

        int read() throws IOException {
            if (pos >= len) { len = r.read(buf, 0, buf.length); pos = 0; if (len <= 0) { len = 0; return -1; } }
            return buf[pos++];
        }

        int peekNonWs() throws IOException {
            while (true) {
                if (pos >= len) { len = r.read(buf, 0, buf.length); pos = 0; if (len <= 0) { len = 0; return -1; } }
                char c = buf[pos];
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') { pos++; continue; }
                return c;
            }
        }

        int next() throws IOException { peekNonWs(); return read(); }

        void expect(char c) throws IOException, JSONException {
            int x = next();
            if (x != c) throw new JSONException("se esperaba '" + c + "' y vino " + (x < 0 ? "el final" : "'" + (char) x + "'"));
        }

        /** Después de un elemento: true si sigue otro (','), false si se cerró con close. */
        boolean comma(char close) throws IOException, JSONException {
            int x = next();
            if (x == ',') return true;
            if (x == close) return false;
            throw new JSONException("JSON cortado");
        }

        void array(Elem e) throws IOException, JSONException {
            expect('[');
            if (peekNonWs() == ']') { next(); return; }
            do e.read(); while (comma(']'));
        }

        String string() throws IOException, JSONException {
            expect('"');
            sb.setLength(0);
            while (true) {
                int c = read();
                if (c < 0) throw new JSONException("texto cortado");
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    int e = read();
                    switch (e) {
                        case 'n': sb.append('\n'); break;
                        case 't': sb.append('\t'); break;
                        case 'r': sb.append('\r'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'u': {
                            int v = 0;
                            for (int i = 0; i < 4; i++) v = v * 16 + Character.digit(read(), 16);
                            sb.append((char) v);
                            break;
                        }
                        default: if (e < 0) throw new JSONException("texto cortado"); sb.append((char) e);
                    }
                } else sb.append((char) c);
            }
        }

        Object value() throws IOException, JSONException {
            int c = peekNonWs();
            switch (c) {
                case '{': {
                    next();
                    JSONObject o = new JSONObject();
                    if (peekNonWs() == '}') { next(); return o; }
                    do { String k = string(); expect(':'); o.put(k, value()); } while (comma('}'));
                    return o;
                }
                case '[': {
                    next();
                    JSONArray a = new JSONArray();
                    if (peekNonWs() == ']') { next(); return a; }
                    do a.put(value()); while (comma(']'));
                    return a;
                }
                case '"': return string();
                case 't': word("true"); return Boolean.TRUE;
                case 'f': word("false"); return Boolean.FALSE;
                case 'n': word("null"); return JSONObject.NULL;
                default: return number();
            }
        }

        private void word(String w) throws IOException, JSONException {
            next();
            for (int i = 1; i < w.length(); i++) if (read() != w.charAt(i)) throw new JSONException("palabra rara");
        }

        private Object number() throws IOException, JSONException {
            peekNonWs();
            sb.setLength(0);
            boolean dbl = false;
            while (true) {
                if (pos >= len) { len = r.read(buf, 0, buf.length); pos = 0; if (len <= 0) { len = 0; break; } }
                char c = buf[pos];
                if ((c >= '0' && c <= '9') || c == '-' || c == '+') { sb.append(c); pos++; }
                else if (c == '.' || c == 'e' || c == 'E') { sb.append(c); pos++; dbl = true; }
                else break;
            }
            if (sb.length() == 0) throw new JSONException("valor raro");
            String s = sb.toString();
            try {
                if (!dbl) {
                    long v = Long.parseLong(s);
                    if (v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE) return (int) v;
                    return v;
                }
                return Double.parseDouble(s);
            } catch (NumberFormatException e) { throw new JSONException("número raro: " + s); }
        }
    }
}
