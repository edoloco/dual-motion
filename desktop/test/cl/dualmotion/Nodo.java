package cl.dualmotion;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;

/** Un equipo de la prueba de red (red.py): la conexión sola, sin pantalla. Obedece órdenes y cuenta lo que pasa. */
public final class Nodo {
    public static void main(String[] a) throws Exception {
        Context.defaultDir = new File(a[0]);
        Context.defaultDir.mkdirs();
        if (a[2].equals("pc")) Net.callTo = Gateways::list;
        final Net[] n = new Net[1];
        n[0] = new Net(new android.app.Activity(), new Net.Listener() {
            @Override public void onMessage(JSONObject m) { say("msj " + m.optString("x")); }
            @Override public void onState(boolean on, String i) { say(on ? "conectado " + n[0].peerDev().name : "suelto"); if (on) n[0].send(json("soy " + n[0].myLabel())); }
            @Override public void onDevices() { Net.Dev d = n[0].asking(); say("pide " + (d == null ? "-" : d.name)); }
            @Override public void onNote(String t) { say("nota " + t); }
        });
        n[0].eager = a[1].equals(Net.SEND);
        n[0].start(a[1]);
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        String l;
        while ((l = in.readLine()) != null) {
            String[] c = l.split(" ", 2);
            switch (c[0]) {
                case "elegir": for (Net.Dev d : n[0].devices()) if (d.name.equals(c[1])) { n[0].choose(d); break; } break;
                case "ip": n[0].chooseIp(c[1]); break;
                case "si": n[0].answer(n[0].asking().id, true); break;
                case "no": n[0].answer(n[0].asking().id, false); break;
                case "soltar": n[0].disconnect(); break;
                case "mirar": n[0].looking = true; break;
                case "msj": n[0].send(json(c[1])); break;
                case "ver": {
                    StringBuilder s = new StringBuilder("lista");
                    for (Net.Dev d : n[0].devices()) s.append(" [").append(d.name).append(' ').append(d.ip).append(d.busy == null ? "" : " con " + d.busy).append(']');
                    say(s.toString());
                }
            }
        }
        System.exit(0);
    }
    private static JSONObject json(String x) { try { return new JSONObject().put("t", "prueba").put("x", x); } catch (Exception e) { return null; } }
    private static synchronized void say(String s) { System.out.println(s); System.out.flush(); }
}
