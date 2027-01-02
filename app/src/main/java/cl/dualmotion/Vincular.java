package cl.dualmotion;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.function.Supplier;

/**
 * Con quién conectarse: la lista de equipos a la vista (nombre · número), elegir uno, desconectar, olvidar; y la pregunta
 * "«X» quiere conectarse" en el equipo elegido. La conexión y las reglas están en Net.
 */
final class Vincular {
    private final Activity a;
    private final Supplier<Net> net;
    private final LinearLayout list;
    private final TextView state;
    private final AlertDialog box;
    private String shown;
    private boolean closed;

    static Vincular open(Activity a, Supplier<Net> net, String title) { return new Vincular(a, net, title); }

    private Vincular(Activity a, Supplier<Net> net, String title) {
        this.a = a;
        this.net = net;
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(a, 20), Ui.dp(a, 6), Ui.dp(a, 20), 0);
        state = Ui.label(a, "", 14, Ui.INK);
        col.addView(state);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sc = new ScrollView(a);
        sc.addView(list);
        // alto fijo: la lista cambia sola y la ventana no salta
        int max = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.42f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.min(Ui.dp(a, 250), max));
        lp.topMargin = Ui.dp(a, 8);
        col.addView(sc, lp);
        box = new AlertDialog.Builder(a, Theme.dialog()).setTitle(title).setView(col)
                .setNegativeButton("Cerrar", null)
                .setNeutralButton("Más…", (d, w) -> more(a, net))
                .create();
        box.setOnDismissListener(d -> { closed = true; Net n = net.get(); if (n != null) n.looking = false; });
        refresh();
        box.show();
        again();
    }

    /** (la primera vez la conexión puede no estar andando todavía) */
    private void again() {
        if (closed) return;
        refresh();
        list.postDelayed(this::again, 1000);
    }

    boolean showing() { return !closed; }
    void close() { if (!closed) try { box.dismiss(); } catch (Exception ignored) { } closed = true; }

    void refresh() {
        if (closed) return;
        Net n = net.get();
        if (n == null) { state.setText("Preparando la conexión…"); return; }
        n.looking = true;
        Net.Dev on = n.peerDev();
        String want = n.choosing();
        List<Net.Dev> all = n.devices();
        // solo se arma de nuevo si algo cambió: así un toque no se pierde a medio camino
        StringBuilder k = new StringBuilder(n.myLabel() + n.role() + want + n.waiting() + (on == null ? "" : on.key()));
        for (Net.Dev d : all) k.append('|').append(d.key()).append(d.label()).append(d.busy).append(n.paired(d.id));
        List<String[]> away = n.away(), gates = n.gateways();
        for (String[] x : away) k.append('/').append(x[0]);
        for (String[] x : gates) k.append('#').append(x[0]).append(x[1]);
        if (k.toString().equals(shown)) return;
        shown = k.toString();

        state.setText("Este equipo se llama «" + n.myLabel() + "»\n" + (on != null ? "Conectado con «" + on.label() + "»"
                : want != null ? n.waiting() ? "Falta que acepten en el otro equipo…" : "Conectando…"
                : "Sin conexión. Elige con quién conectarte:"));
        list.removeAllViews();
        boolean any = false;
        for (Net.Dev d : all) {
            boolean me = on != null && on.key().equals(d.key()), fits = d.old || Net.compat(n.role(), d.role);
            any |= fits;
            String sub = me ? "Conectado · toca para desconectar"
                    : d.old ? "Actualiza DUAL Motion en ese equipo para conectarte"
                    : !fits ? roleName(d.role) + " · no se conecta con " + roleName(n.role())
                    : d.id.equals(want) ? n.waiting() ? "Acepta en ese equipo… · toca para cancelar" : "Conectando… · toca para cancelar"
                    : d.busy != null ? "Ocupado: conectado con «" + d.busy + "»"
                    : (n.paired(d.id) ? "Vinculado" : "Nuevo") + " · " + roleName(d.role) + " · toca para conectar";
            row(d.label(), sub, fits && !d.old, me, () -> {
                if (me) askOff(n, d);
                else if (d.old || !fits) Ui.toast(a, sub);
                else if (d.id.equals(n.choosing())) n.cancel();
                else if (d.busy != null) Ui.toast(a, "«" + d.name + "» está conectado con «" + d.busy + "». Desconéctalo ahí primero");
                else n.choose(d);
            });
        }
        for (String[] x : away) row(x[1], "Vinculado · no está a la vista · toca para olvidarlo", false, false, () -> askForget(n, x));
        if (!any) {
            StringBuilder t = new StringBuilder("Buscando equipos… En el otro, abre DUAL Motion en la misma red (" + hint(n.role()) + ").");
            for (String[] g : gates) if ("nadie".equals(g[1]))
                t.append("\n\nEl equipo que da internet (").append(g[0]).append(") responde, pero no tiene DUAL Motion abierto para conectarse.");
            t.append("\n\nSi no aparece nunca, puede que esa red separe a los equipos entre sí (pasa en redes de invitados y en algunas zonas WiFi): prueba con otra.");
            TextView h = Ui.label(a, t.toString(), 13, Ui.INK2);
            h.setPadding(0, Ui.dp(a, 8), 0, 0);
            list.addView(h);
        }
    }

    private void row(String name, String sub, boolean active, boolean on, Runnable r) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 8));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Ui.FIELD);
        g.setCornerRadius(Ui.dp(a, Ui.R_BTN));
        g.setStroke(Ui.dp(a, on ? 2 : 1), on ? Ui.OK : Ui.FIELD_LINE);
        l.setBackground(g);
        TextView t = Ui.label(a, name, 15, active || on ? Ui.INK : Ui.INK3);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        l.addView(t);
        l.addView(Ui.label(a, sub, 12, active || on ? Ui.INK2 : Ui.INK3));
        l.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(a, 6);
        list.addView(l, lp);
    }

    static String roleName(String r) {
        return "view".equals(r) ? "Principal" : "edit".equals(r) ? "Extendido" : "solo".equals(r) ? "PC" : "mesa".equals(r) ? "Mesa del PC" : "Enviar al PC";
    }
    /** Qué tiene que ser el otro equipo para servirle a este papel. */
    private static String hint(String r) {
        return "view".equals(r) ? "el otro teléfono, como Extendido" : "edit".equals(r) ? "el otro teléfono, como Principal"
                : "solo".equals(r) ? "el teléfono, como Mesa del PC" : "en el PC";
    }

    private void askOff(Net n, Net.Dev d) {
        new AlertDialog.Builder(a, Theme.dialog()).setTitle(d.label())
                .setMessage("Si lo desconectas, queda vinculado: para volver basta con tocarlo en la lista.\nSi lo olvidas, la próxima vez habrá que aceptarlo de nuevo.")
                .setNegativeButton("Cancelar", null)
                .setNeutralButton("Olvidar", (x, w) -> n.forget(d.id))
                .setPositiveButton("Desconectar", (x, w) -> n.disconnect()).show();
    }
    private void askForget(Net n, String[] x) {
        new AlertDialog.Builder(a, Theme.dialog()).setTitle(x[1])
                .setMessage("No está a la vista: ábrelo en la misma red para conectarte.\n¿Olvidarlo? La próxima vez habrá que aceptarlo de nuevo.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Olvidar", (d, w) -> n.forget(x[0])).show();
    }

    /** Lo de menos uso: nombre de este equipo y conectar por IP. */
    private static void more(Activity a, Supplier<Net> net) {
        Net n = net.get();
        if (n == null) return;
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(a, 20), Ui.dp(a, 6), Ui.dp(a, 20), 0);
        col.addView(Ui.label(a, "Nombre de este equipo (así lo ven los demás):", 13, Ui.INK2));
        final String was = Net.myName(a);
        final EditText name = new EditText(a);
        name.setSingleLine(true);
        name.setText(was);
        col.addView(name);
        TextView h = Ui.label(a, "Si el otro no aparece en la lista, escribe aquí su IP (la de este equipo es " + Net.localIp()
                + "). Desde el PC suele funcionar mejor:", 13, Ui.INK2);
        h.setPadding(0, Ui.dp(a, 12), 0, 0);
        col.addView(h);
        final EditText ip = new EditText(a);
        ip.setSingleLine(true);
        ip.setHint("192.168.0.10");
        ip.setInputType(InputType.TYPE_CLASS_PHONE);
        col.addView(ip);
        new AlertDialog.Builder(a, Theme.dialog()).setTitle("Más opciones de conexión").setView(col)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Listo", (d, w) -> {
                    String s = name.getText().toString().trim(), i = ip.getText().toString().trim();
                    if (!s.equals(was)) n.rename(s);
                    if (!i.isEmpty()) { n.chooseIp(i); Ui.toast(a, "Buscando en " + i + "…"); }
                }).show();
    }

    // ---------------------------------------------------------------- alguien pide conectarse aquí
    private static AlertDialog ask;
    private static String askId;
    private static Activity askIn;

    /** Muestra (o quita) la pregunta según lo que diga la conexión. */
    static void question(Activity a, Net n) {
        Net.Dev d = n == null ? null : n.asking();
        String id = d == null ? null : d.id;
        if (ask != null && (id == null || !id.equals(askId) || askIn != a)) {
            AlertDialog old = ask;
            ask = null;
            try { old.dismiss(); } catch (Exception ignored) { }
        }
        if (d == null || ask != null || !MotionActivity.visible || a.isFinishing()) return;
        askId = id;
        askIn = a;
        Net.Dev on = n.peerDev();
        ask = new AlertDialog.Builder(a, Theme.dialog()).setTitle("«" + d.label() + "» quiere conectarse")
                .setMessage((Net.SEND.equals(d.role) ? "Quiere mandar un proyecto a este equipo." : "Viene como «" + roleName(d.role) + "».")
                        + " Acepta solo si lo conoces: después se conectará sin preguntar."
                        + (on == null ? "" : "\n\nSe va a desconectar «" + on.label() + "»."))
                .setNegativeButton("Rechazar", (x, w) -> { ask = null; n.answer(id, false); })
                .setPositiveButton("Aceptar", (x, w) -> { ask = null; n.answer(id, true); })
                .create();
        ask.setCancelable(false);
        ask.show();
    }
}
