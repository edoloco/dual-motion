package cl.dualmotion;

import android.content.Context;

import org.json.JSONObject;

/**
 * Escritorio: la conexión con un teléfono (opcional) sin servicio de Android. Misma forma que el LinkService del
 * teléfono: una Net, y los mensajes van a la pantalla abierta.
 */
final class LinkService implements Net.Listener {
    private static LinkService inst;
    private static Net.Listener client;
    private static boolean connected;
    private static String info = "";
    private Net net;
    private String role;
    private final Context ctx;

    private LinkService(Context c) { ctx = c; }

    static void start(Context c, String role) {
        if (inst == null) inst = new LinkService(c.getApplicationContext());
        LinkService s = inst;
        if (s.net != null && role.equals(s.role)) return;
        if (s.net != null) s.net.stop();
        s.role = role;
        Net.callTo = Gateways::list; // dónde más buscar (el firewall de Windows bloquea lo que entra)
        s.net = new Net(s.ctx, s);
        s.net.start(role);
    }
    static void stop(Context c) {
        LinkService s = inst;
        if (s != null && s.net != null) s.net.stop();
        if (s != null) s.net = null;
        connected = false;
    }
    static void attach(Net.Listener l) { client = l; if (l != null) l.onState(connected, info); }
    static void detach(Net.Listener l) { if (client == l) client = null; }
    static void send(JSONObject m) { LinkService s = inst; if (s != null && s.net != null) s.net.send(m); }
    static boolean isConnected() { return connected; }

    /** Documentos › DUAL Motion: aquí quedan los proyectos que llegan del teléfono. */
    static java.io.File projectsDir(android.content.Context c) {
        String dir = System.getProperty("dm.projects");
        if (dir != null) return new java.io.File(dir);
        java.io.File home = new java.io.File(System.getProperty("user.home"));
        java.io.File docs = new java.io.File(home, "Documents");
        if (!docs.isDirectory()) docs = new java.io.File(home, "Documentos");
        if (!docs.isDirectory()) docs = home;
        return new java.io.File(docs, "DUAL Motion");
    }
    static boolean connected() { return connected; }
    static int queued() { LinkService s = inst; return s != null && s.net != null ? s.net.queued() : 0; }
    static String peer() { LinkService s = inst; return s != null && s.net != null ? s.net.peer() : null; }
    /** La conexión misma: equipos a la vista, elegir, contestar (Vincular). null si no está andando. */
    static Net net() { LinkService s = inst; return s != null ? s.net : null; }
    static void cancelStageNotice(Context c) { }

    @Override public void onState(boolean on, String inf) {
        connected = on;
        info = inf;
        Net.Listener l = client;
        if (l != null) l.onState(on, inf);
    }

    @Override public void onDevices() { Net.Listener l = client; if (l != null) l.onDevices(); }
    @Override public void onNote(String t) { Net.Listener l = client; if (l != null) l.onNote(t); }

    @Override public void onMessage(JSONObject m) {
        switch (m.optString("t")) {
            case "moSnd": Sounds.onChunk(ctx, m); return;
            case "moSndReq": Sounds.onRequest(ctx, m); return;
            case "moImg": Images.onChunk(ctx, m); return;
            case "moImgReq": Images.onRequest(ctx, m); return;
            case "moUpdate": return;
        }
        Net.Listener l = client;
        if (l != null) l.onMessage(m);
    }
}
