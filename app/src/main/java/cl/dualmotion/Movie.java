package cl.dualmotion;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * La película: varias escenas (como en Flash 8) que se reproducen en un orden, más pistas de música que pasan
 * por encima de todas. Solo la escena que se edita está en memoria (es el MDoc de siempre); las demás quedan en
 * archivos (escenas/ID.json) y aquí solo hay su ficha: nombre, largo, peso y los sonidos que trae.
 *
 * El índice (pelicula.json) es chico: lo tiene el dueño del documento (extendido o modo solo) y viaja entero al
 * principal (moProj) cada vez que cambia.
 */
final class Movie {
    static final class Scene {
        String id, name;
        int frames = 1, fps = 24, w = 1280, h = 720;
        /** Memoria estimada de la escena abierta (bytes). */
        long weight;
        /** Sube cada vez que se guarda la escena (para saber si una copia está al día). */
        int rev;
        /** Sonidos de sus capas de audio: [{s, ext, name, dur, at, in, len, v}] (v = volumen del trozo × capa). */
        JSONArray audio = new JSONArray();

        int durMs() { return (int) Math.round(frames * 1000.0 / Math.max(1, fps)); }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("name", name); o.put("frames", frames); o.put("fps", fps);
            o.put("w", w); o.put("h", h); o.put("weight", weight); o.put("rev", rev); o.put("audio", audio);
            return o;
        }

        static Scene from(JSONObject o) {
            Scene s = new Scene();
            s.id = o.optString("id"); s.name = o.optString("name", "Escena");
            s.frames = Math.max(1, o.optInt("frames", 1)); s.fps = Math.max(1, o.optInt("fps", 24));
            s.w = Math.max(16, o.optInt("w", 1280)); s.h = Math.max(16, o.optInt("h", 720));
            s.weight = o.optLong("weight"); s.rev = o.optInt("rev");
            JSONArray a = o.optJSONArray("audio");
            if (a != null) s.audio = a;
            return s;
        }
    }

    /** La escena que se está editando (la que está en memoria). */
    String cur;
    /** Identidad de esta película (cambia con "nueva" o al abrir un archivo): las copias del principal son de una. */
    String uid = "";

    static String newUid() { return Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 46656), 36); }
    int seq = 1;
    /** Todas las escenas (las "disponibles"), en el orden en que se muestran arriba. */
    final ArrayList<Scene> scenes = new ArrayList<>();
    /** La película: ids en el orden en que se reproducen (una escena puede quedar fuera). */
    final ArrayList<String> order = new ArrayList<>();
    /** Pistas de música de la película: [{name, vol, clips:[{s, ext, name, dur, at, in, len, v}]}] (at en ms
     *  desde el comienzo de la película). */
    JSONArray tracks = new JSONArray();

    /** La escena que salió de unir otras (ver Join) y el orden que tenía la película antes, para volver atrás. */
    String joined;
    JSONArray before = new JSONArray();

    boolean isJoined() { return joined != null && scene(joined) != null && order.contains(joined); }

    /** La película vuelve a las escenas separadas (la unida queda entre las disponibles). */
    void unjoin() {
        ArrayList<String> o = new ArrayList<>();
        for (int i = 0; i < before.length(); i++) if (scene(before.optString(i)) != null) o.add(before.optString(i));
        joined = null;
        before = new JSONArray();
        if (o.isEmpty()) return;
        order.clear();
        order.addAll(o);
    }

    Scene scene(String id) {
        for (Scene s : scenes) if (s.id.equals(id)) return s;
        return null;
    }

    Scene current() { return scene(cur); }

    String newId() {
        String id;
        do id = "e" + (seq++); while (scene(id) != null);
        return id;
    }

    /** Ms en que empieza cada escena de la película (y al final, el total). */
    long[] starts() {
        long[] s = new long[order.size() + 1];
        long t = 0;
        for (int i = 0; i < order.size(); i++) {
            s[i] = t;
            Scene sc = scene(order.get(i));
            if (sc != null) t += sc.durMs();
        }
        s[order.size()] = t;
        return s;
    }

    long totalMs() { long[] s = starts(); return s[s.length - 1]; }

    JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("v", 1); o.put("cur", cur); o.put("seq", seq); o.put("uid", uid);
            JSONArray a = new JSONArray();
            for (Scene s : scenes) a.put(s.toJson());
            o.put("scenes", a);
            o.put("order", new JSONArray(order));
            o.put("tracks", tracks);
            if (joined != null) { o.put("joined", joined); o.put("before", before); }
        } catch (JSONException ignored) { }
        return o;
    }

    static Movie from(JSONObject o) {
        Movie m = new Movie();
        m.cur = o.optString("cur", null);
        m.uid = o.optString("uid", "");
        m.seq = Math.max(1, o.optInt("seq", 1));
        JSONArray a = o.optJSONArray("scenes");
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject so = a.optJSONObject(i);
            if (so != null) m.scenes.add(Scene.from(so));
        }
        JSONArray or = o.optJSONArray("order");
        if (or != null) for (int i = 0; i < or.length(); i++) {
            String id = or.optString(i);
            if (m.scene(id) != null) m.order.add(id);
        }
        JSONArray t = o.optJSONArray("tracks");
        if (t != null) m.tracks = t;
        if (o.has("joined")) {
            m.joined = o.optString("joined");
            if (o.optJSONArray("before") != null) m.before = o.optJSONArray("before");
        }
        if (m.scene(m.cur) == null && !m.scenes.isEmpty()) m.cur = m.scenes.get(0).id;
        return m;
    }

    // ---------------------------------------------------------------- archivos (en el dueño del documento)
    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "escenas");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    static File sceneFile(Context c, String id) { return new File(dir(c), id + ".json"); }

    static File thumbFile(Context c, String id) { return new File(dir(c), id + ".jpg"); }

    static File indexFile(Context c) { return new File(c.getFilesDir(), "pelicula.json"); }

    static Movie load(Context c) {
        File f = indexFile(c);
        if (!f.isFile()) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            Movie m = from(new JSONObject(new String(b, 0, n, StandardCharsets.UTF_8)));
            return m.scenes.isEmpty() ? null : m;
        } catch (Exception e) { return null; }
    }

    /** Guarda el índice (texto chico, ya armado en el hilo de la pantalla). */
    static void saveIndex(Context c, String json) {
        try {
            File tmp = new File(c.getFilesDir(), "pelicula.json.tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
            //noinspection ResultOfMethodCallIgnored
            Files.replace(tmp, indexFile(c));
        } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- ficha de una escena abierta
    /** Lo que se sabe de la escena abierta: largo, fps, tamaño, peso y sus sonidos. */
    static void fill(Scene s, MDoc d) {
        s.frames = d.length(); s.fps = d.fps; s.w = d.w; s.h = d.h;
        s.weight = weight(d);
        JSONArray a = new JSONArray();
        try {
            for (MDoc.Layer L : d.layers) {
                if (!L.audio || !L.vis) continue;
                for (MDoc.Clip k : L.clips) {
                    MDoc.Sound snd = d.sound(k.s);
                    if (snd == null) continue;
                    JSONObject o = new JSONObject();
                    o.put("s", snd.id); o.put("ext", snd.ext); o.put("name", snd.name); o.put("dur", snd.dur);
                    o.put("at", k.at); o.put("in", k.in); o.put("len", k.len); o.put("v", (double) (k.vol * L.vol));
                    a.put(o);
                }
            }
        } catch (JSONException ignored) { }
        s.audio = a;
    }

    /**
     * Memoria aproximada de un documento abierto: cada forma (sus números y el objeto), cada clave y lo que
     * agregan al dibujar (caminos). Alcanza para la barra de peso, no necesita ser exacto.
     */
    static long weight(MDoc d) {
        long b = 0;
        for (MDoc.Layer L : d.layers) b += weight(L);
        for (MDoc.Symbol Y : d.symbols) for (MDoc.Layer L : Y.layers) b += weight(L);
        return b;
    }

    private static long weight(MDoc.Layer L) {
        long b = 200;
        for (MDoc.Key k : L.keys.values()) {
            b += 160;
            for (MDoc.Shape s : k.shapes) b += 220 + (s.n == null ? 0 : s.n.length * 4L * 3); // + camino para dibujar
        }
        return b;
    }

    /** Lo que puede pesar una escena en este teléfono: un tercio de la memoria de la app (el resto es para
     *  deshacer, dibujar, abrir la escena siguiente al ver la película y el sistema). */
    static long budget() { return Runtime.getRuntime().maxMemory() / 3; }

    /** 0..1+ : cuánto del presupuesto usa. */
    static float load(long weight) { return weight / (float) Math.max(1, budget()); }

    static int loadColor(float f) { return f < 0.5f ? Ui.OK : f < 0.8f ? 0xFFE0A000 : Ui.DANGER; }

    // ---------------------------------------------------------------- sonido de la película entera
    /**
     * Plan de sonido de toda la película: los sonidos de cada escena corridos a donde empieza esa escena, más las
     * pistas de música. live: la ficha de la escena abierta ya puesta al día. load: decodificar lo que falte
     * (solo en otro hilo).
     */
    static Sounds.Plan plan(Context c, Movie m, boolean load) {
        Sounds.Plan p = new Sounds.Plan();
        long[] st = m.starts();
        for (int i = 0; i < m.order.size(); i++) {
            Scene s = m.scene(m.order.get(i));
            if (s == null) continue;
            long end = st[i] + s.durMs();
            for (int j = 0; j < s.audio.length(); j++) {
                JSONObject o = s.audio.optJSONObject(j);
                if (o == null) continue;
                long at = st[i] + o.optLong("at");
                long len = Math.min(o.optLong("len"), end - at); // lo de una escena no sigue sonando en la otra
                if (len > 0) add(c, p, o, at, len, load);
            }
        }
        for (int t = 0; t < m.tracks.length(); t++) {
            JSONObject tr = m.tracks.optJSONObject(t);
            if (tr == null) continue;
            float tv = (float) tr.optDouble("vol", 1);
            JSONArray cs = tr.optJSONArray("clips");
            for (int j = 0; cs != null && j < cs.length(); j++) {
                JSONObject o = cs.optJSONObject(j);
                if (o == null) continue;
                try { o = new JSONObject(o.toString()).put("v", o.optDouble("v", 1) * tv); } catch (JSONException e) { continue; }
                add(c, p, o, o.optLong("at"), o.optLong("len"), load);
            }
        }
        return p;
    }

    private static void add(Context c, Sounds.Plan p, JSONObject o, long at, long len, boolean load) {
        MDoc.Sound snd = sound(o);
        Sounds.Pcm data = load ? Sounds.pcm(c, snd) : Sounds.cached(snd.id);
        if (data == null || len <= 0) return;
        p.pcm.add(data);
        p.pos.add(new long[]{at * Sounds.RATE / 1000, o.optLong("in") * Sounds.RATE / 1000, len * Sounds.RATE / 1000});
        p.vol.add((float) o.optDouble("v", 1));
    }

    static MDoc.Sound sound(JSONObject o) {
        MDoc.Sound s = new MDoc.Sound();
        s.id = o.optString("s"); s.ext = o.optString("ext", "m4a"); s.name = o.optString("name", "Sonido");
        s.dur = o.optInt("dur");
        return s;
    }

    /** Los sonidos de las pistas (para mandarlos al otro teléfono, guardarlos en el .dmo, cargarlos). */
    List<MDoc.Sound> trackSounds() {
        ArrayList<MDoc.Sound> l = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int t = 0; t < tracks.length(); t++) {
            JSONArray cs = tracks.optJSONObject(t) == null ? null : tracks.optJSONObject(t).optJSONArray("clips");
            for (int j = 0; cs != null && j < cs.length(); j++) {
                JSONObject o = cs.optJSONObject(j);
                if (o != null && seen.add(o.optString("s"))) l.add(sound(o));
            }
        }
        return l;
    }
}
