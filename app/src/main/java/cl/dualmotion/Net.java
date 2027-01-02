package cl.dualmotion;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.ConnectException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Conexión entre dos equipos por el WiFi local (TCP, una línea JSON por mensaje), con VINCULACIÓN: cada equipo tiene
 * nombre e identidad, se ven en una lista, uno elige al otro, el otro acepta y desde ahí se recuerdan con una clave.
 * Nunca se conecta con un equipo que nadie eligió.
 *
 * Encontrarse: todos se anuncian por UDP cada 2 s (difusión, y directo a los equipos conocidos y a la puerta de enlace).
 * Si el UDP no pasa, se pregunta por TCP (lkWho) en esas mismas direcciones.
 * Windows bloquea lo que entra en redes "públicas" (así clasifica las redes nuevas y la zona WiFi de un teléfono), pero
 * deja pasar las respuestas a lo que él mandó: por eso al anuncio de un PC se le contesta directo, y si un teléfono no
 * logra llamar al PC le pide en su anuncio (want) que llame él.
 *
 * Saludo (q = quien llamó):  q→ lkHi   ←lkHi {p, ask}   q→ lkAu {p, ask}   y cada lado, cuando consiente, lkOk {h}.
 *   p = prueba de que conoce la clave; ask = lo eligió la persona. Además: lkWait (se está preguntando), lkNo {why},
 *   lkBye (desconectar a propósito), lkWho (¿quién eres?, contesta y corta).
 * Con los dos lkOk queda conectado: recién ahí pasan los mensajes del programa, todos por UNA sola fila, en orden.
 *
 * DUAL Draw y DUAL Motion llevan el mismo Net: solo cambian las constantes de "propio de cada programa" y compat().
 */
public final class Net {
    // ---------------------------------------------------------------- propio de cada programa
    /** Puertos propios para no chocar con ChronOS (47820/47821) ni con DUAL Draw (47832/47833). */
    public static final int PORT = 47830, BEACON = 47831;
    /** Puerto donde las versiones de antes esperaban la llamada del PC (0 = no había): solo para reconocerlas. */
    private static final int OLD_CALL = 47834;
    private static final String HELLO = "DUALMOTION", PREFS = "dm";
    /** Cómo avisarle a una versión de antes que hay que actualizar. */
    private static final String OLD_MSG = "moMsg";

    /** Papeles: principal con extendido; el PC con un teléfono que es su mesa o que viene a mandarle un proyecto. */
    static boolean compat(String a, String b) {
        return pair(a, b, "view", "edit") || pair(a, b, "solo", "mesa") || pair(a, b, "solo", SEND);
    }

    // ---------------------------------------------------------------- en común
    /** Papel de paso: se conecta, manda un proyecto y se va. No cuenta como "el último equipo usado". */
    static final String SEND = "envio";
    private static boolean pair(String a, String b, String x, String y) { return x.equals(a) && y.equals(b) || y.equals(a) && x.equals(b); }

    public interface Listener {
        void onMessage(JSONObject m);
        void onState(boolean connected, String info);
        /** Cambió la lista de equipos, el estado o las solicitudes (asking). */
        default void onDevices() { }
        /** Algo que la persona debe saber (rechazó, está ocupado, no se pudo). */
        default void onNote(String text) { }
    }

    /** Un equipo a la vista. */
    static final class Dev {
        String id, name, role, ver, ip, busy, want;
        int port;
        boolean pc, old, wantAsk;   // old: versión de antes, sin vinculación; wantAsk: lo eligió la persona
        long at, first, dialAt;
        String key() { return id + "/" + role; }
        /** Nombre y número: hay muchos teléfonos del mismo modelo. */
        String label() { return old ? "Equipo con versión anterior (" + ip + ")" : name + " · " + code(id); }
    }

    /** PC: las puertas de enlace (si el teléfono le da internet al PC, ahí está). En los teléfonos es null. */
    static volatile java.util.function.Supplier<List<String>> callTo;

    private static final long SEEN = 9000, ASK = 60000, TRY = 20000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService out = Executors.newSingleThreadExecutor();
    private final Listener listener;
    private final WifiManager.MulticastLock lock;
    private final SharedPreferences prefs;
    private final String ver, myId;

    private final Object sync = new Object();
    private final Map<String, Dev> seen = new HashMap<>();
    private final List<Hand> hands = new ArrayList<>();
    private final Map<String, Long> muted = new HashMap<>();
    /** Resultado de preguntar por TCP en una dirección: "ok", "nadie" (responde, pero el programa no está) o "nada". */
    private final Map<String, String> probes = new HashMap<>();
    private final Map<String, Long> probeAt = new HashMap<>();

    private volatile boolean running, auto = true;
    private volatile int gen;
    private volatile String role = "";
    private volatile Hand linked;
    private volatile ServerSocket server;
    private volatile DatagramSocket udp;
    /** El equipo que eligió la persona (id), desde cuándo, y a quién se le pide que llame él. */
    private volatile String chosen, want, typed;
    private volatile long chosenAt, pause;
    private String shown = "";
    /** Conectarse al último equipo usado cuenta como haberlo elegido (Enviar al PC). */
    volatile boolean eager;
    /** La persona está mirando la lista: se pregunta también dirección por dirección (sweep). */
    volatile boolean looking;
    private long sweepAt;

    public Net(Context c, Listener l) {
        Context ctx = c.getApplicationContext();
        listener = l;
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        myId = id(ctx);
        String v = "";
        try { v = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName; } catch (Exception ignored) { }
        ver = v == null ? "" : v;
        WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
        lock = wm != null ? wm.createMulticastLock("dual") : null;
        if (lock != null) lock.setReferenceCounted(false);
        this.ctx = ctx;
    }
    private final Context ctx;

    // ---------------------------------------------------------------- identidad de este equipo
    private static synchronized String id(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String s = p.getString("devId", null);
        if (s == null) { s = random(8); p.edit().putString("devId", s).apply(); }
        return s;
    }
    static String myName(Context c) {
        String n = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("devName", "");
        if (!n.trim().isEmpty()) return n.trim();
        n = System.getenv("COMPUTERNAME");   // Windows
        if (n != null && !n.trim().isEmpty()) return n.trim();
        try { n = android.provider.Settings.Global.getString(c.getContentResolver(), "device_name"); } catch (Exception ignored) { }
        if (n != null && !n.trim().isEmpty()) return n.trim();
        String maker = android.os.Build.MANUFACTURER, model = android.os.Build.MODEL;
        if (maker == null || maker.isEmpty() || model.toLowerCase(java.util.Locale.ROOT).startsWith(maker.toLowerCase(java.util.Locale.ROOT))) return model;
        return maker.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + maker.substring(1) + " " + model;
    }
    /** Nombre propio para este equipo ("" = el del sistema). */
    void rename(String n) { prefs.edit().putString("devName", clean(n)).apply(); changed(); }
    String myLabel() { return myName(ctx) + " · " + code(myId); }
    /** Número corto para distinguir equipos con el mismo nombre. */
    static String code(String id) { return String.format(java.util.Locale.ROOT, "%03d", (id.hashCode() & 0x7fffffff) % 1000); }
    private static String clean(String s) {
        if (s == null) return "";
        s = s.replaceAll("\\p{Cntrl}", " ").trim();
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    // ---------------------------------------------------------------- equipos vinculados (prefs "peers": {id: {name, key, ip, port}})
    private JSONObject peers() {
        try { return new JSONObject(prefs.getString("peers", "{}")); } catch (Exception e) { return new JSONObject(); }
    }
    private String key(String id) {
        JSONObject p = peers().optJSONObject(id);
        String k = p == null ? "" : p.optString("key");
        return k.isEmpty() ? null : k;
    }
    boolean paired(String id) { return key(id) != null; }
    /** Vinculados que ahora no están a la vista: {id, nombre}. */
    List<String[]> away() {
        List<String[]> r = new ArrayList<>();
        JSONObject p = peers();
        Hand l = linked;
        for (Iterator<String> it = p.keys(); it.hasNext(); ) {
            String id = it.next();
            boolean here = l != null && l.dev.id.equals(id);
            synchronized (sync) { for (Dev d : seen.values()) if (d.id.equals(id)) here = true; }
            if (!here) r.add(new String[]{id, p.optJSONObject(id).optString("name") + " · " + code(id)});
        }
        return r;
    }
    private void remember(Hand h) {
        synchronized (Net.class) {
            try {
                JSONObject p = peers(), o = p.optJSONObject(h.dev.id);
                if (o == null) o = new JSONObject();
                if (!h.known) o.put("key", h.mine.compareTo(h.theirs) < 0 ? sha(h.mine + h.theirs) : sha(h.theirs + h.mine));
                o.put("name", h.dev.name).put("ip", h.dev.ip).put("port", h.dev.port);
                p.put(h.dev.id, o);
                SharedPreferences.Editor e = prefs.edit().putString("peers", p.toString());
                if (!SEND.equals(h.dev.role)) e.putString("last:" + role, h.dev.id);
                e.apply();
            } catch (Exception ignored) { }
        }
    }
    void forget(String id) {
        Hand l = linked;
        if (l != null && l.dev.id.equals(id)) disconnect();
        synchronized (Net.class) {
            JSONObject p = peers();
            p.remove(id);
            SharedPreferences.Editor e = prefs.edit().putString("peers", p.toString());
            for (String r : new String[]{"view", "edit", "solo", "mesa", SEND}) if (id.equals(prefs.getString("last:" + r, null))) e.remove("last:" + r);
            e.apply();
        }
        changed();
    }
    /** El último equipo usado con este papel: con él se conecta solo. */
    String last() { return prefs.getString("last:" + role, null); }

    // ---------------------------------------------------------------- lo que ve la pantalla
    /** Equipos a la vista: primero los que sirven para este papel. */
    List<Dev> devices() {
        List<Dev> r = new ArrayList<>();
        long now = System.currentTimeMillis();
        Hand l = linked;
        synchronized (sync) {
            for (Dev d : seen.values()) if (now - d.at < SEEN) r.add(d);
        }
        if (l != null) {
            boolean in = false;
            for (Dev d : r) if (d.key().equals(l.dev.key())) in = true;
            if (!in) r.add(l.dev);
        }
        Collections.sort(r, (a, b) -> {
            boolean x = a.old || compat(role, a.role), y = b.old || compat(role, b.role);
            return x != y ? (x ? -1 : 1) : a.label().compareToIgnoreCase(b.label());
        });
        return r;
    }
    public boolean connected() { return linked != null; }
    Dev peerDev() { Hand l = linked; return l == null ? null : l.dev; }
    public String peer() { Hand l = linked; return l == null ? null : l.dev.ip; }
    String role() { return role; }
    /** El equipo al que se le está pidiendo conectarse, o null. */
    String choosing() { return chosen; }
    /** ¿El otro ya está mostrando la pregunta? */
    boolean waiting() {
        synchronized (sync) { for (Hand h : hands) if (h.dev != null && h.dev.id.equals(chosen) && h.waiting) return true; }
        return false;
    }
    /** Quien está pidiendo conectarse (falta contestarle), o null. */
    Dev asking() {
        synchronized (sync) { for (Hand h : hands) if (h.asking) return h.dev; }
        return null;
    }
    /** PC: qué pasa con las puertas de enlace donde no apareció ningún equipo: {ip, "nadie"|"nada"}. */
    List<String[]> gateways() {
        List<String[]> r = new ArrayList<>();
        java.util.function.Supplier<List<String>> g = callTo;
        if (g == null) return r;
        for (String ip : g.get()) synchronized (sync) {
            String p = probes.get(ip);
            if (p != null && !p.equals("ok") && !seenAt(ip)) r.add(new String[]{ip, p});
        }
        return r;
    }

    // ---------------------------------------------------------------- arrancar / detener
    public void start(String myRole) {
        stop();
        role = myRole;
        running = true;
        auto = true;
        final int g = ++gen;
        if (lock != null) lock.acquire();
        state(false, "");
        new Thread(() -> acceptLoop(g), "dual-espera").start();
        new Thread(() -> udpLoop(g), "dual-oye").start();
        new Thread(() -> tickLoop(g), "dual-busca").start();
        main.postDelayed(beat, 3000);
    }

    public void stop() {
        running = false;
        gen++;
        main.removeCallbacks(beat);
        chosen = want = typed = null;
        List<Hand> all;
        synchronized (sync) { all = new ArrayList<>(hands); seen.clear(); muted.clear(); probes.clear(); probeAt.clear(); }
        Hand l = linked;
        linked = null;
        if (l != null) l.close();
        for (Hand h : all) h.close();
        try { if (server != null) server.close(); } catch (Exception ignored) { }
        try { if (udp != null) udp.close(); } catch (Exception ignored) { }
        server = null; udp = null;
        if (lock != null) try { lock.release(); } catch (Exception ignored) { }
    }
    private boolean on(int g) { return running && gen == g; }

    // ---------------------------------------------------------------- lo que pide la persona
    /** Conectarse con este equipo: si no están vinculados, al otro le sale la pregunta. */
    void choose(Dev d) {
        leave();
        auto = true;
        typed = null;
        chosenAt = System.currentTimeMillis();
        want = d.pc ? d.id : null;   // (por si su firewall no deja entrar: que llame él)
        chosen = d.id;
        changed();
        bg(() -> dial(d.ip, d.port, d.id, false));
    }
    /** Conectarse a una IP escrita a mano. */
    public void chooseIp(String ip) {
        leave();
        auto = true;
        chosen = null;
        typed = ip;
        changed();
        bg(() -> {
            String r = dial(ip, PORT, null, true);
            if (r != null && ip.equals(typed)) {
                typed = null;
                note("nadie".equals(r) ? "En " + ip + " hay un equipo, pero no tiene el programa abierto para conectarse"
                        : "No hubo respuesta en " + ip + ". Revisa la IP y que los dos estén en la misma red");
                changed();
            }
        });
    }
    /** Ya no se quiere conectar con el que eligió. */
    void cancel() {
        String c = chosen;
        chosen = want = typed = null;
        auto = false;
        for (Hand h : handsOf(c)) h.no("cancel", null);
        changed();
    }
    /** Desconectar a propósito: ninguno de los dos vuelve a llamar solo hasta que alguien elija. */
    void disconnect() { auto = false; leave(); chosen = want = null; changed(); }
    private void leave() {
        Hand l = linked;
        if (l == null) return;
        l.write(msg("lkBye"));
        l.closeSoon();
        unlink(l);
    }
    /** Contestar a quien pide conectarse. */
    void answer(String id, boolean yes) {
        for (Hand h : handsOf(id)) {
            if (!h.asking) continue;
            h.asking = false;
            if (yes) { if (linked != null) leave(); h.ok(); }
            else { synchronized (sync) { muted.put(id, System.currentTimeMillis() + 120000); } h.no("no", null); }
        }
        changed();
    }
    private List<Hand> handsOf(String id) {
        List<Hand> r = new ArrayList<>();
        synchronized (sync) { for (Hand h : hands) if (h.dev != null && h.dev.id.equals(id)) r.add(h); }
        return r;
    }

    // ---------------------------------------------------------------- enviar
    private final AtomicInteger queued = new AtomicInteger();

    /** Mensajes esperando salir (para que un archivo grande se mande de a poco y no llene la memoria). */
    public int queued() { return queued.get(); }

    public void send(JSONObject m) {
        final String line = m.toString();
        queued.incrementAndGet();
        out.execute(() -> {
            try {
                Hand l = linked;
                if (l != null) l.raw(line);
            } finally {
                queued.decrementAndGet();
            }
        });
    }

    /** Latido: mantiene viva la conexión, detecta cuando se corta y limpia los saludos que quedaron a medias. */
    private final Runnable beat = new Runnable() {
        @Override public void run() {
            if (!running) return;
            long now = System.currentTimeMillis();
            List<Hand> all;
            synchronized (sync) { all = new ArrayList<>(hands); }
            Hand l = linked;
            if (l != null) all.add(l);
            for (Hand h : all) {
                boolean late = h != l && now - h.at > (h.asking || h.waiting ? ASK + 5000 : 10000);
                if (h.asking && now - h.at > ASK) { h.asking = false; h.no("time", null); changed(); }
                else if (now - h.lastRead > 12000 || late) h.close();
                else h.write(msg("hb"));
            }
            main.postDelayed(this, 3000);
        }
    };

    // ---------------------------------------------------------------- encontrarse
    private JSONObject me() {
        JSONObject m = new JSONObject();
        Hand l = linked;
        ServerSocket ss = server;
        try {
            m.put("id", myId).put("name", myName(ctx)).put("role", role).put("ver", ver).put("pc", callTo != null)
                    .put("port", ss == null ? PORT : ss.getLocalPort());
            if (l != null) m.put("busy", l.dev.name);
            if (want != null) m.put("want", want).put("ask", chosen != null);
        } catch (Exception ignored) { }
        return m;
    }
    private static Dev dev(JSONObject m, String ip) {
        Dev d = new Dev();
        d.id = m.optString("id");
        d.name = clean(m.optString("name"));
        if (d.name.isEmpty()) d.name = "Equipo";
        d.role = m.optString("role");
        d.ver = m.optString("ver");
        d.pc = m.optBoolean("pc");
        d.port = m.optInt("port", PORT);
        d.busy = m.has("busy") ? clean(m.optString("busy")) : null;
        d.want = m.has("want") ? m.optString("want") : null;
        d.wantAsk = m.optBoolean("ask");
        d.ip = ip;
        return d.id.length() < 8 || d.id.length() > 40 || d.port < 1 || d.port > 65535 ? null : d;
    }
    private void saw(Dev d) {
        if (d == null || d.id.equals(myId)) return;
        d.at = System.currentTimeMillis();
        boolean isNew;
        synchronized (sync) {
            Dev b = seen.get(d.key());
            isNew = b == null;
            d.first = b == null || d.at - b.at > SEEN ? d.at : b.first;
            d.dialAt = b == null ? 0 : b.dialAt;
            if (isNew && seen.size() > 200) return;
            seen.put(d.key(), d);
        }
        if (isNew) changed();
    }
    private void sawOld(String ip) {
        Dev d = new Dev();
        d.id = "old:" + ip; d.name = d.role = d.ver = ""; d.ip = ip; d.port = PORT; d.old = true;
        saw(d);
    }
    private boolean seenAt(String ip) {
        long now = System.currentTimeMillis();
        for (Dev d : seen.values()) if (d.ip.equals(ip) && now - d.at < SEEN) return true;
        return false;
    }

    private void udpLoop(int g) {
        while (on(g)) {
            try (DatagramSocket ds = new DatagramSocket(null)) {
                ds.setReuseAddress(true);
                ds.setBroadcast(true);
                try { ds.bind(new InetSocketAddress(BEACON)); } catch (Exception e) { ds.bind(new InetSocketAddress(0)); }
                udp = ds;
                if (!on(g)) return;
                byte[] buf = new byte[2048];
                while (on(g)) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    ds.receive(p);
                    heard(ds, p);
                }
            } catch (Exception e) {
                if (on(g)) nap(2000);
            }
        }
    }
    private void heard(DatagramSocket ds, DatagramPacket p) {
        try {
            String s = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8), ip = p.getAddress().getHostAddress();
            if (HELLO.equals(s)) { sawOld(ip); return; }
            if (!s.startsWith(HELLO + "2 ")) return;
            JSONObject m = new JSONObject(s.substring(HELLO.length() + 2));
            Dev d = dev(m, ip);
            if (d == null || d.id.equals(myId)) return;
            saw(d);
            if (myId.equals(d.want)) bg(this::call);
            // al PC se le contesta directo (su firewall solo deja pasar respuestas), y también a quien preguntó directo
            if (m.optBoolean("q") && (d.pc || m.optBoolean("u"))) {
                byte[] b = beacon(false, false);
                ds.send(new DatagramPacket(b, b.length, p.getSocketAddress()));
            }
        } catch (Exception ignored) { }
    }
    private byte[] beacon(boolean q, boolean u) {
        JSONObject m = me();
        try { if (q) m.put("q", true); if (u) m.put("u", true); } catch (Exception ignored) { }
        return (HELLO + "2 " + m).getBytes(StandardCharsets.UTF_8);
    }

    /** Cada 2 s: anunciarse, preguntar donde no se ve a nadie y llamar a quien corresponda. */
    private void tickLoop(int g) {
        nap(150);   // que alcancen a abrirse los puertos
        while (on(g)) {
            try { announce(); } catch (Exception ignored) { }
            try { sweep(); } catch (Exception ignored) { }
            try { ask(); } catch (Exception ignored) { }
            try { call(); } catch (Exception ignored) { }
            expire();
            nap(2000);
        }
    }
    /** Direcciones donde puede haber alguien aunque no se oigan sus anuncios. */
    private LinkedHashSet<String> places() {
        LinkedHashSet<String> r = new LinkedHashSet<>();
        JSONObject p = peers();
        for (Iterator<String> it = p.keys(); it.hasNext(); ) {
            String ip = p.optJSONObject(it.next()).optString("ip");
            if (!ip.isEmpty()) r.add(ip);
        }
        java.util.function.Supplier<List<String>> more = callTo;
        if (more != null) r.addAll(more.get());
        return r;
    }
    private void announce() {
        DatagramSocket ds = udp;
        if (ds == null) return;
        byte[] b = beacon(true, false), u = beacon(true, true);
        for (InetAddress a : broadcasts()) try { ds.send(new DatagramPacket(b, b.length, a, BEACON)); } catch (Exception ignored) { }
        for (String ip : places()) try { ds.send(new DatagramPacket(u, u.length, InetAddress.getByName(ip), BEACON)); } catch (Exception ignored) { }
    }
    /**
     * Si nadie contestó la difusión (hay zonas WiFi que no la pasan, y firewalls que no dejan entrar ni las respuestas a
     * una difusión), un saludo chico a cada dirección de la red (las 254 de este tramo). Solo con la lista abierta o si
     * falta el último equipo usado.
     */
    private void sweep() throws Exception {
        long now = System.currentTimeMillis();
        String l = last();
        if (linked != null || !looking && (l == null || !auto || find(l) != null) || now - sweepAt < (looking ? 8000 : 30000)) return;
        if (looking) for (Dev d : devices()) if (compat(role, d.role)) return;
        sweepAt = now;
        DatagramSocket ds = udp;
        byte[] u = beacon(true, true);
        if (ds == null) return;
        for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!ni.isUp() || ni.isLoopback() || ni.isPointToPoint() || cellular(ni)) continue;
            for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                if (!(ia.getAddress() instanceof Inet4Address) || !ia.getAddress().isSiteLocalAddress()) continue;
                byte[] a = ia.getAddress().getAddress();
                int self = a[3] & 255;
                for (int i = 1; i < 255; i++) {
                    if (i == self) continue;
                    a[3] = (byte) i;
                    try { ds.send(new DatagramPacket(u, u.length, InetAddress.getByAddress(a), BEACON)); } catch (Exception ignored) { }
                    if (i % 32 == 0) nap(15);
                }
            }
        }
    }
    /** Si el UDP no pasa: preguntar por TCP. */
    private void ask() {
        if (linked != null) return;
        long now = System.currentTimeMillis();
        for (String ip : places()) {
            synchronized (sync) {
                Long t = probeAt.get(ip);
                if (t != null && now - t < 5500) continue;
                boolean byTcp = "ok".equals(probes.get(ip));
                if (seenAt(ip) && !byTcp) continue;
                probeAt.put(ip, now);
            }
            bg(() -> probe(ip));
        }
    }
    private void probe(String ip) {
        String r = "nada";
        int g = gen;
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, PORT), 2500);
            s.setSoTimeout(3000);
            s.getOutputStream().write("{\"t\":\"lkWho\"}\n".getBytes(StandardCharsets.UTF_8));
            String line = limited(new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)));
            r = "nadie";
            if (line != null && on(g)) {
                JSONObject m = new JSONObject(line);
                if ("lkHi".equals(m.optString("t"))) { saw(dev(m, ip)); r = "ok"; }
            }
        } catch (ConnectException e) {
            // (rechazado = hay un equipo ahí; también llega como ConnectException cuando no hay ruta)
            r = refused(e) ? "nadie" : "nada";
            if (r.equals("nadie") && OLD_CALL > 0 && callTo != null) try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(ip, OLD_CALL), 1500);
                if (on(g)) sawOld(ip);
                r = "ok";
            } catch (Exception ignored) { }
        } catch (Exception ignored) { }
        boolean diff;
        synchronized (sync) { diff = !r.equals(probes.put(ip, r)); }
        if (diff && on(g)) changed();
    }
    private static boolean refused(Exception e) {
        String m = String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT);
        return m.contains("refused");   // (Java y Android lo dicen en inglés; en otro idioma cae en "nada")
    }

    /** A quién llamar ahora. */
    private synchronized void call() {
        long now = System.currentTimeMillis();
        String c = chosen;
        if (c != null) {
            if (!handsOf(c).isEmpty()) return;
            Dev d = find(c);
            if (now - chosenAt > TRY) {
                chosen = want = null;
                note(d != null && d.pc ? "No se pudo llegar a «" + d.name + "». Elige este teléfono desde el PC, o revisa que la red no separe a los equipos"
                        : "No se pudo llegar a " + (d == null ? "ese equipo" : "«" + d.name + "»") + ". Revisa que los dos estén en la misma red");
                changed();
                return;
            }
            if (d != null) redial(d, 4000);
            return;
        }
        List<Dev> all = devices();
        for (Dev d : all) if (myId.equals(d.want) && (auto || d.wantAsk) && compat(role, d.role)) redial(d, 4000);   // no logra llamarnos: llamamos nosotros (ocupado también: para avisarle)
        if (linked != null) return;
        String l = last();
        if (!auto || l == null || typed != null || now < pause) return;
        for (Dev d : all) {
            if (!d.id.equals(l) || d.busy != null || !compat(role, d.role)) continue;
            // llama uno: el PC, o entre teléfonos el que no es extendido. El otro espera un poco por si no llega
            boolean first = callTo != null || !d.pc && !"edit".equals(role);
            if (first || now - d.first > 5000) redial(d, 4000);
        }
    }
    private void redial(Dev d, long every) {
        long now = System.currentTimeMillis();
        if (now - d.dialAt < every || !handsOf(d.id).isEmpty()) return;
        d.dialAt = now;
        bg(() -> dial(d.ip, d.port, d.id, false));
    }
    private Dev find(String id) {
        for (Dev d : devices()) if (d.id.equals(id) && compat(role, d.role)) return d;
        return null;
    }
    private void expire() {
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        synchronized (sync) {
            for (Iterator<Dev> it = seen.values().iterator(); it.hasNext(); ) if (now - it.next().at > SEEN) it.remove();
        }
        for (Dev d : devices()) sb.append(d.key()).append(d.name).append(d.busy).append(d.ip).append('|');
        String s = sb.toString();
        if (!s.equals(shown)) { shown = s; changed(); }
    }

    private static ArrayList<InetAddress> broadcasts() {
        ArrayList<InetAddress> to = new ArrayList<>();
        try {
            to.add(InetAddress.getByName("255.255.255.255"));
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses())
                    if (ia.getBroadcast() != null && !to.contains(ia.getBroadcast())) to.add(ia.getBroadcast());
            }
        } catch (Exception ignored) { }
        return to;
    }

    // ---------------------------------------------------------------- llamar y recibir
    private void acceptLoop(int g) {
        while (on(g)) {
            try (ServerSocket ss = new ServerSocket()) {
                ss.setReuseAddress(true);
                // ocupado (otra conexión de este mismo programa): cualquier puerto, va en el anuncio
                try { ss.bind(new InetSocketAddress(PORT)); } catch (Exception e) { ss.bind(new InetSocketAddress(0)); }
                server = ss;
                while (on(g)) {
                    Socket s = ss.accept();
                    int n;
                    synchronized (sync) { n = hands.size(); }
                    if (!on(g) || n > 24) { s.close(); continue; }
                    try { new Hand(s, false, false).begin(); } catch (Exception e) { s.close(); }
                }
            } catch (Exception e) {
                if (on(g)) nap(2000);
            }
        }
    }

    /** Llama a una dirección. Devuelve null si alguien contestó, o "nadie" / "nada". */
    private String dial(String ip, int port, String expect, boolean byHand) {
        int g = gen;
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(ip, port), 3000);
            if (!on(g)) { s.close(); return null; }
            Hand h = new Hand(s, true, byHand);
            h.expect = expect;
            h.begin();
            return null;
        } catch (Exception e) {
            try { s.close(); } catch (Exception ignored) { }
            // no se puede entrar al PC (firewall): que llame él
            Dev d = expect == null ? null : find(expect);
            if (on(g) && d != null && d.pc && linked == null && (expect.equals(chosen) || auto && chosen == null && expect.equals(last()))) want = expect;
            return refused(e) ? "nadie" : "nada";
        }
    }

    /** Una conexión: primero se saludan y consienten; después es "la" conexión (linked). */
    private final class Hand {
        final Socket s;
        final boolean dialer, byHand;
        final BufferedWriter w;
        final String nonce = random(12), ip;
        final long at = System.currentTimeMillis();
        volatile long lastRead = at;
        volatile Dev dev;
        volatile boolean asking, waiting, up;
        boolean known, theyAsk, sentOk, closed;
        String expect, other = "", mine = "", theirs;

        Hand(Socket s, boolean dialer, boolean byHand) throws Exception {
            this.s = s; this.dialer = dialer; this.byHand = byHand;
            s.setTcpNoDelay(true);
            s.setSoTimeout(15000);
            ip = s.getInetAddress().getHostAddress();
            w = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));
        }
        void begin() {
            synchronized (sync) { hands.add(this); }
            if (dialer) write(hi());
            new Thread(this::read, "dual-lee").start();
        }
        private JSONObject hi() {
            JSONObject m = me();
            try { m.put("t", "lkHi").put("n", nonce); } catch (Exception ignored) { }
            return m;
        }

        // ---- escribir (todo sale por la misma fila)
        void raw(String line) {
            try { w.write(line); w.write('\n'); w.flush(); } catch (Exception e) { close(); }
        }
        void write(JSONObject m) { String line = m.toString(); out.execute(() -> raw(line)); }
        void closeSoon() { out.execute(this::close); }
        void no(String why, String with) { write(msg("lkNo", "why", why, "with", with)); closeSoon(); }

        void close() {
            synchronized (sync) { if (closed) return; closed = true; hands.remove(this); }
            try { s.close(); } catch (Exception ignored) { }
            unlink(this);
            if (asking || waiting) { asking = waiting = false; changed(); }
        }

        private void read() {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = up ? r.readLine() : limited(r)) != null) {
                    lastRead = System.currentTimeMillis();
                    final JSONObject m;
                    try { m = new JSONObject(line); } catch (Exception e) { continue; }
                    String t = m.optString("t");
                    if ("hb".equals(t)) continue;
                    if ("lkBye".equals(t) && up) { auto = false; break; }
                    if (up) main.post(() -> listener.onMessage(m));
                    else if (!greet(t, m)) break;
                }
            } catch (Exception ignored) { }
            closeSoon();   // (después de lo que falte mandar)
        }

        /** Un mensaje del saludo; false = cortar. */
        private boolean greet(String t, JSONObject m) {
            switch (t) {
                case "lkWho": { write(hi()); return false; }
                case "lkHi": {
                    if (dev != null) return false;
                    Dev d = Net.dev(m, ip);
                    if (d == null || d.id.equals(myId)) return false;
                    if (!dialer) d.ip = ip;
                    dev = d;
                    other = m.optString("n");
                    if (expect != null && !expect.equals(d.id)) return false;   // esa IP ahora es de otro
                    if (byHand && ip.equals(typed)) { typed = null; chosenAt = System.currentTimeMillis(); chosen = d.id; }
                    if (!compat(role, d.role)) {
                        if (d.id.equals(chosen)) { chosen = want = null; note("«" + d.name + "» tiene un papel que no sirve para conectarse con este equipo"); changed(); }
                        no("role", null);
                        return false;
                    }
                    if (!admit(this)) return false;
                    if (dialer) { proof(m); write(auth("lkAu")); decide(); }
                    else { JSONObject a = auth("lkHi"); write(merge(hi(), a)); }
                    return true;
                }
                case "lkAu":
                    if (dev == null || dialer) return false;
                    proof(m);
                    decide();
                    return true;
                case "lkWait":
                    waiting = true;
                    changed();
                    return true;
                case "lkOk":
                    if (dev == null) return false;
                    theirs = m.optString("h");
                    if (theirs.length() < 16) return false;
                    ready();
                    return true;
                case "lkNo": refusedBy(m); return false;
                default:   // una versión de antes: no conoce el saludo
                    if (dev != null) return false;
                    sawOld(ip);
                    Long q;
                    synchronized (sync) { q = muted.get(ip); if (q == null || q < System.currentTimeMillis()) muted.put(ip, System.currentTimeMillis() + 300000); }
                    if (q == null || q < System.currentTimeMillis()) {
                        write(msg(OLD_MSG, "msg", "Para conectarte, actualiza el programa también en este equipo"));
                        note("Un equipo (" + ip + ") tiene una versión anterior: actualízalo para conectarse");
                    }
                    if (byHand && ip.equals(typed)) { typed = null; changed(); }
                    return false;
            }
        }
        private JSONObject auth(String t) {
            JSONObject m = msg(t, "ask", picked());
            String k = key(dev.id);
            try { if (k != null) m.put("p", sha(k + "|" + other + "|" + myId)); } catch (Exception ignored) { }
            return m;
        }
        private void proof(JSONObject m) {
            String k = key(dev.id);
            known = k != null && MessageDigest.isEqual(sha(k + "|" + nonce + "|" + dev.id).getBytes(StandardCharsets.UTF_8),
                    m.optString("p").getBytes(StandardCharsets.UTF_8));
            theyAsk = m.optBoolean("ask");
        }
        /** ¿Lo eligió la persona de este lado? */
        private boolean picked() { return dev.id.equals(chosen) || eager && dev.id.equals(last()); }

        private void decide() {
            Hand l = linked;
            Long mute;
            synchronized (sync) { mute = muted.get(dev.id); }
            String last = last();
            if (l != null && !(l.dev.key().equals(dev.key()) && known)) no("busy", l.dev.name);
            else if (picked() || known && (theyAsk || auto && (last == null || last.equals(dev.id)))) ok();
            else if (!theyAsk) no("new", null);
            else if (mute != null && mute > System.currentTimeMillis()) no("no", null);
            else { asking = true; write(msg("lkWait")); changed(); }
        }
        void ok() {
            synchronized (this) { if (sentOk) return; mine = random(16); }
            write(msg("lkOk", "h", mine));
            synchronized (this) { sentOk = true; }
            ready();
        }
        private void ready() {
            synchronized (this) { if (!sentOk || theirs == null || up) return; }
            link(this);
        }
        private void refusedBy(JSONObject m) {
            if (dev == null) return;
            String why = m.optString("why"), n = "«" + dev.name + "»";
            boolean picked = dev.id.equals(chosen);
            if (asking) { asking = false; changed(); }   // el que pedía se arrepintió
            if (dev.id.equals(want)) want = null;
            if (!picked) {
                pause = System.currentTimeMillis() + 30000;   // que no insista solo
                if (!eager) return;
            }
            chosen = null;
            if (why.equals("busy")) note(n + " está conectado con «" + clean(m.optString("with")) + "». Desconéctalo ahí primero");
            else if (why.equals("no")) note(n + " no aceptó la conexión");
            else if (why.equals("time")) note("Nadie contestó en " + n);
            else if (why.equals("role")) note(n + " tiene un papel que no sirve para conectarse con este equipo");
            else if (!why.equals("cancel")) note("No se pudo conectar con " + n + ". Elígelo otra vez");
            changed();
        }
    }

    /** Dos conexiones con el mismo equipo (se llamaron a la vez): queda la que llamó el de id menor, igual en los dos lados. */
    private boolean admit(Hand h) {
        List<Hand> drop = new ArrayList<>();
        boolean yes = true;
        synchronized (sync) {
            Hand l = linked;
            if (l != null && l.dev.key().equals(h.dev.key()) && l.dialer != h.dialer && System.currentTimeMillis() - l.lastRead < 5000) return false;
            for (Hand o : hands) {
                if (o == h || o.dev == null || !o.dev.key().equals(h.dev.key())) continue;
                if (o.dialer == h.dialer) { drop.add(o); continue; }
                boolean keepDialer = myId.compareTo(h.dev.id) < 0;
                if (h.dialer == keepDialer) drop.add(o); else yes = false;
            }
        }
        for (Hand o : drop) o.close();
        return yes;
    }

    private void link(Hand h) {
        Hand before;
        synchronized (sync) {
            if (!running || h.closed || h.up) return;
            before = linked;
            h.up = true;
            h.asking = h.waiting = false;
            hands.remove(h);
            linked = h;
            for (Dev d : seen.values()) if (d.id.equals(h.dev.id)) d.want = null;   // ya se cumplió
        }
        if (before != null) before.close();
        remember(h);
        chosen = want = typed = null;
        auto = true;
        pause = 0;
        state(true, h.dev.ip);
        changed();
    }
    private void unlink(Hand h) {
        synchronized (sync) { if (linked != h) return; linked = null; }
        if (running) state(false, "");
        changed();
    }

    private void state(boolean on, String info) { main.post(() -> listener.onState(on, info)); }
    private void changed() { main.post(listener::onDevices); }
    private void note(String s) { main.post(() -> listener.onNote(s)); }

    // ---------------------------------------------------------------- utilidades
    private static void bg(Runnable r) { new Thread(r, "dual-llama").start(); }
    private static void nap(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }
    private static JSONObject msg(String t, Object... kv) {
        JSONObject m = new JSONObject();
        try {
            m.put("t", t);
            for (int i = 0; i + 1 < kv.length; i += 2) if (kv[i + 1] != null) m.put((String) kv[i], kv[i + 1]);
        } catch (Exception ignored) { }
        return m;
    }
    private static JSONObject merge(JSONObject a, JSONObject b) {
        try { for (Iterator<String> it = b.keys(); it.hasNext(); ) { String k = it.next(); a.put(k, b.get(k)); } } catch (Exception ignored) { }
        return a;
    }
    /** Una línea corta: antes de aceptar a alguien no se le lee cualquier cosa. */
    private static String limited(BufferedReader r) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = r.read()) >= 0) {
            if (c == '\n') return sb.toString();
            if (sb.length() > 4000) return null;
            sb.append((char) c);
        }
        return null;
    }
    private static String random(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        return hex(b);
    }
    private static String sha(String s) {
        try { return hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16));
        return sb.toString();
    }

    /** Los datos móviles: ahí no hay equipos de la casa. */
    private static boolean cellular(NetworkInterface ni) { return ni.getName().startsWith("rmnet") || ni.getName().startsWith("ccmni"); }

    /** IP de este equipo en el WiFi (para escribirla en el otro); si está en varias redes, todas. */
    public static String localIp() {
        StringBuilder sb = new StringBuilder();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || cellular(ni)) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses()))
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && !a.isLinkLocalAddress()) sb.append(sb.length() > 0 ? " · " : "").append(a.getHostAddress());
            }
        } catch (Exception ignored) { }
        return sb.length() > 0 ? sb.toString() : "?";
    }
}
