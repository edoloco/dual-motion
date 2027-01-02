package cl.dualmotion;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;

/**
 * Mandar el proyecto del teléfono al PC (DUAL Motion para Windows) y, si se quiere, dejarlos sincronizados.
 *
 * Cada lado recuerda, por proyecto unido, la huella del CONTENIDO de su propio archivo en la última
 * sincronización (Files.contentHash): así cada uno sabe si cambió desde entonces. Si hay diferencias, el usuario
 * elige cuál queda: el del teléfono o el del PC.
 *
 * Mensajes:
 *   teléfono → PC  {t:"moPrjHi", pid, name, mode:"copy"|"sync", changed}
 *   PC → teléfono  {t:"moPrjSt", pid, exists, changed, name}
 *   teléfono → PC  {t:"moPrjGo", pid, dir:"up"|"down"|"none", name, mode}
 *   los dos        {t:"moPrjF", pid, i, n, len, d}   (el archivo, en trozos)
 *   los dos        {t:"moPrjOk", pid, name, ok}
 *
 * Teléfono: prefs "pcLinks" = {docUri: {pid, h}}.  PC: prefs "pcLinks" = {pid: {path, h, name}}.
 */
final class PcSync {
    private PcSync() { }

    private static final int CHUNK = 150 * 1024;

    // ================================================================ teléfono
    /** Una pasada de "Enviar al PC": conexión propia (aparte de la mesa), se cierra al terminar. */
    static final class Phone implements Net.Listener {
        final MotionActivity a;
        final Handler main = new Handler(Looper.getMainLooper());
        Net net;
        AlertDialog box;
        TextView msg;
        String pid, name, mode, hash;
        Uri uri;          // el archivo del teléfono que se manda (o recibe)
        boolean phoneChanged, busy, done;
        File incoming;
        /** Ya se escribió en un archivo nuevo (no se intenta otra vez). */
        private boolean fresh;
        /** Lo que hay que contarle al final, si el proyecto cambió de archivo. */
        private String note;

        /** Un archivo elegido en la memoria del teléfono (null = el proyecto abierto). */
        final Uri picked;
        /** Va por la conexión de la mesa del PC (LinkService), no por una propia. */
        final boolean viaLink;

        Phone(MotionActivity a) { this(a, null); }

        Phone(MotionActivity a, Uri picked) {
            this.a = a;
            this.picked = picked;
            this.viaLink = picked != null && a.isMesaRole();
        }

        void start() {
            if (picked != null) { // un .dmo de la memoria del teléfono
                uri = picked;
                name = baseName(Files.displayName(a, picked));
                JSONObject link = links(a.prefs()).optJSONObject(picked.toString());
                if (link != null) { pid = link.optString("pid"); mode = "sync"; prepare(); }
                else chooseMode();
                return;
            }
            String du = a.prefs().getString("docUri", null);
            JSONObject link = du == null ? null : links(a.prefs()).optJSONObject(du);
            name = baseName(a.prefs().getString("docName", "Animación"));
            if (link != null) { // ya está unido con el PC: solo sincronizar
                pid = link.optString("pid");
                mode = "sync";
                prepare();
                return;
            }
            chooseMode();
        }

        private void chooseMode() {
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            int p = a.dp(20);
            col.setPadding(p, a.dp(8), p, 0);
            RadioGroup g = new RadioGroup(a);
            RadioButton copy = new RadioButton(a), sync = new RadioButton(a);
            copy.setText("Como copia aparte (con otro nombre)");
            sync.setText("Mantenerlo en los dos y sincronizarlos");
            copy.setId(1); sync.setId(2);
            g.addView(copy); g.addView(sync);
            g.check(2);
            col.addView(Ui.label(a, (viaLink ? "" : "Abre DUAL Motion en el PC (mismo WiFi). ") + "¿Cómo mandas «" + name + "»?", 14, Ui.INK));
            col.addView(g);
            final TextView nl = Ui.label(a, "\nNombre de la copia en el PC:", 13, Ui.INK2);
            final EditText ne = new EditText(a);
            ne.setSingleLine(true);
            ne.setText(name + " (copia)");
            col.addView(nl); col.addView(ne);
            nl.setVisibility(android.view.View.GONE); ne.setVisibility(android.view.View.GONE);
            g.setOnCheckedChangeListener((gr, id) -> {
                int v = id == 1 ? android.view.View.VISIBLE : android.view.View.GONE;
                nl.setVisibility(v); ne.setVisibility(v);
            });
            new AlertDialog.Builder(a, Theme.dialog())
                    .setTitle("Enviar al PC").setView(col)
                    .setPositiveButton("Enviar", (d, w) -> {
                        if (g.getCheckedRadioButtonId() == 1) {
                            mode = "copy";
                            String nn = ne.getText().toString().trim();
                            if (!nn.isEmpty()) name = baseName(nn);
                        } else mode = "sync";
                        pid = Sounds.newId() + Sounds.newId();
                        if (pid.length() > 24) pid = pid.substring(0, 24);
                        prepare();
                    })
                    .setNegativeButton("Cancelar", null).show();
        }

        /** El archivo del teléfono al día (se guarda si hace falta) y su huella; después, a buscar el PC. */
        private void prepare() {
            if (picked != null) { // ya es un archivo: no hay nada que guardar antes
                uri = picked;
                showBox("Leyendo el proyecto…");
                afterWrite(true);
                return;
            }
            String du = a.prefs().getString("docUri", null);
            showBox("Guardando el proyecto…");
            if (du == null) { writeNew(); return; }
            uri = Uri.parse(du);
            if (!a.fileDirtyNow()) { afterWrite(true); return; }
            if (!scenesHere()) return;
            Files.writeFile(a, uri, this::afterWrite);
        }

        /** Con dos teléfonos las escenas están en el extendido: sin conexión, guardar no terminaría nunca. */
        private boolean scenesHere() {
            if (a.missingScenes(a.allSceneIds()).isEmpty() || LinkService.isConnected()) return true;
            fail("Faltan escenas que están en el extendido: conéctalo y vuelve a intentarlo");
            return false;
        }

        /** El proyecto abierto a un archivo nuevo: el suyo si se va a sincronizar, uno de paso si es una copia. */
        private void writeNew() {
            if (!scenesHere()) return;
            final boolean sync = "sync".equals(mode);
            final File f = sync ? uniqueFile(LinkService.projectsDir(a), name) : new File(a.getCacheDir(), "para-el-pc.dmo");
            final String old = a.prefs().getString("docUri", null);
            final long seq = a.fileSeq();
            uri = Uri.fromFile(f);
            fresh = true;
            Files.writeFile(a, uri, ok -> {
                if (ok && sync) { // recién con el archivo escrito pasa a ser el del proyecto
                    a.prefs().edit().putString("docUri", uri.toString()).putString("docName", f.getName()).apply();
                    try { // sigue unido al mismo proyecto del PC
                        JSONObject all = links(a.prefs()), l = old == null ? null : all.optJSONObject(old);
                        if (l != null) a.prefs().edit().putString("pcLinks", all.put(uri.toString(), l).toString()).apply();
                    } catch (JSONException ignored) { }
                    if (seq == a.fileSeq()) a.savedToFile();
                }
                if (ok && old != null) note = sync
                        ? "El archivo que tenía este proyecto ya no se podía usar. Ahora se guarda en «" + f.getName() + "», dentro de DUAL Motion."
                        : "El archivo de este proyecto en el teléfono ya no se puede usar: guárdalo de nuevo con ☰ › Guardar como…";
                afterWrite(ok);
            });
        }

        /**
         * El archivo del proyecto no sirve (se movió, se borró, el teléfono quitó el permiso o está dañado), pero el
         * proyecto está abierto: se escribe entero en otro archivo. El que falla no se toca.
         */
        private boolean rescue() {
            if (done || fresh || picked != null || !a.hasContent()) return false;
            writeNew();
            return true;
        }

        private void afterWrite(boolean ok) {
            if (done) return;
            if (!ok) { if (!rescue()) fail("No se pudo guardar el proyecto en el teléfono"); return; }
            new Thread(() -> {
                String h = Files.contentHash(a, uri);
                String why = Files.lastError;
                main.post(() -> {
                    if (done) return;
                    if (h == null) {
                        if (!rescue()) fail("No se pudo leer «" + name + "»: " + why);
                        return;
                    }
                    hash = h;
                    JSONObject link = links(a.prefs()).optJSONObject(uri.toString());
                    phoneChanged = link == null || !h.equals(link.optString("h"));
                    connect();
                });
            }, "dm-huella").start();
        }

        private void connect() {
            if (viaLink) { // la mesa ya está conectada con el PC
                if (!LinkService.isConnected()) { fail("Sin conexión con el PC"); return; }
                busy = true;
                setMsg("Mandando al PC…");
                send(msg("moPrjHi", "pid", pid, "name", name, "mode", mode, "changed", phoneChanged, "dev", Notice.deviceName(a), "mesa", true));
                return;
            }
            setMsg("Buscando DUAL Motion en el PC…\n(en el mismo WiFi, o el PC en la zona WiFi del teléfono)");
            net = new Net(a, this);
            net.callable = true;
            net.startClient(a.prefs().getString("pcIp", null));
            main.postDelayed(() -> { if (!busy && !done) askIp(); }, 12000);
        }

        private void askIp() {
            if (done || box == null) return;
            final EditText ip = new EditText(a);
            ip.setSingleLine(true);
            ip.setHint("Ej: 192.168.1.20");
            String old = a.prefs().getString("pcIp", null);
            if (old != null) ip.setText(old);
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(a.dp(20), a.dp(8), a.dp(20), 0);
            col.addView(Ui.label(a, "No encuentro el PC solo. Escribe la IP que muestra DUAL Motion en el PC (menú Teléfono › Conexión):", 13, Ui.INK));
            col.addView(ip);
            new AlertDialog.Builder(a, Theme.dialog())
                    .setTitle("Conectar con el PC").setView(col)
                    .setPositiveButton("Conectar", (d, w) -> {
                        String s = ip.getText().toString().trim();
                        if (s.isEmpty()) return;
                        a.prefs().edit().putString("pcIp", s).apply();
                        if (net != null) net.connectTo(s);
                        main.postDelayed(() -> { if (!busy && !done) askIp(); }, 10000);
                    })
                    .setNegativeButton("Cancelar", (d, w) -> close(null)).show();
        }

        @Override public void onState(boolean on, String info) {
            if (done) return;
            if (on) {
                busy = true;
                if (net.peer() != null) a.prefs().edit().putString("pcIp", net.peer()).apply();
                setMsg("Conectado con el PC…");
                send(msg("moPrjHi", "pid", pid, "name", name, "mode", mode, "changed", phoneChanged, "dev", Notice.deviceName(a)));
            } else if (busy) fail("Se cortó la conexión con el PC");
        }

        @Override public void onMessage(JSONObject m) {
            if (done || !pid.equals(m.optString("pid"))) return;
            switch (m.optString("t")) {
                case "moPrjSt": status(m); break;
                case "moPrjF": chunk(m); break;
                case "moPrjOk":
                    if (!m.optBoolean("ok", true)) { fail(m.optString("why", "El PC no pudo abrirlo")); break; }
                    if ("sync".equals(mode)) link(hash);
                    close("Listo: «" + m.optString("name", name) + "» quedó abierto en el PC"
                            + ("sync".equals(mode) ? " y sincronizado." : " como copia aparte."));
                    break;
            }
        }

        private void status(JSONObject m) {
            boolean pcExists = m.optBoolean("exists"), pcChanged = m.optBoolean("changed");
            if ("copy".equals(mode) || !pcExists) { up(); return; }
            if (!phoneChanged && !pcChanged) { // iguales: el PC solo lo abre
                setMsg("Ya están iguales en los dos. Abriéndolo en el PC…");
                send(msg("moPrjGo", "pid", pid, "dir", "none", "name", name, "mode", mode));
                return;
            }
            String why = phoneChanged && pcChanged ? "Cambió en el teléfono y también en el PC."
                    : phoneChanged ? "Cambió en el teléfono (el del PC está como quedó la última vez)."
                    : "Cambió en el PC (el del teléfono está como quedó la última vez).";
            AlertDialog.Builder b = new AlertDialog.Builder(a, Theme.dialog())
                    .setTitle("Hay diferencias")
                    .setMessage(why + "\n\n¿Cuál queda en los dos? El otro se reemplaza.")
                    .setNegativeButton("Cancelar", (d, w) -> close("No se cambió nada"));
            if (phoneChanged || !pcChanged) {
                b.setPositiveButton("El del teléfono", (d, w) -> up());
                b.setNeutralButton("El del PC", (d, w) -> down());
            } else { // lo recomendado primero: lo que cambió
                b.setPositiveButton("El del PC", (d, w) -> down());
                b.setNeutralButton("El del teléfono", (d, w) -> up());
            }
            b.show();
        }

        /** El del teléfono al PC. */
        private void up() {
            setMsg("Mandando «" + name + "» al PC…");
            send(msg("moPrjGo", "pid", pid, "dir", "up", "name", name, "mode", mode));
            final File src = localCopy();
            if (src == null) { fail("No se pudo leer el proyecto"); return; }
            new Thread(() -> {
                Sender out = viaLink ? LinkService::send : m -> { Net nn = net; if (nn != null) nn.send(m); };
                Queue q = viaLink ? LinkService::queued : () -> { Net nn = net; return nn == null ? 0 : nn.queued(); };
                boolean ok = sendFile(src, pid, out, q, (i, n) ->
                        main.post(() -> setMsg("Mandando «" + name + "» al PC… " + (100 * (i + 1) / n) + " %")));
                if (!ok) main.post(() -> fail("No se pudo mandar el archivo"));
                else main.post(() -> setMsg("El PC lo está abriendo…"));
            }, "dm-al-pc").start();
        }

        /** El del PC al teléfono. */
        private void down() {
            setMsg("Trayendo la versión del PC…");
            incoming = new File(a.getCacheDir(), "del-pc.dmo");
            send(msg("moPrjGo", "pid", pid, "dir", "down", "name", name, "mode", mode));
        }

        private void chunk(JSONObject m) {
            if (incoming == null) return;
            int r = FileXfer.receive(incoming, m);
            int i = m.optInt("i"), n = Math.max(1, m.optInt("n"));
            if (r == FileXfer.WAIT) { setMsg("Trayendo la versión del PC… " + (100 * (i + 1) / n) + " %"); return; }
            if (r == FileXfer.BROKEN) { fail("La copia del PC llegó incompleta: inténtalo de nuevo"); return; }
            setMsg("Abriendo la versión del PC…");
            new Thread(() -> {
                boolean ok = Files.copyToUri(a, incoming, uri);
                main.post(() -> {
                    if (!ok) { fail("No se pudo escribir el archivo del teléfono"); return; }
                    if (picked != null) { // un archivo de la memoria: queda reemplazado (la mesa no tiene documento propio)
                        new Thread(() -> {
                            String h = Files.contentHash(a, uri);
                            main.post(() -> {
                                if (h != null) link(h);
                                send(msg("moPrjOk", "pid", pid, "name", name, "ok", true));
                                main.postDelayed(() -> close("Listo: el archivo del teléfono quedó con la versión del PC"), 400);
                            });
                        }).start();
                        return;
                    }
                    Files.openUri(a, uri, opened -> {
                        if (!opened) { fail("No se pudo abrir la versión del PC"); return; }
                        new Thread(() -> {
                            String h = Files.contentHash(a, uri);
                            main.post(() -> {
                                if (h != null) link(h);
                                send(msg("moPrjOk", "pid", pid, "name", name, "ok", true));
                                main.postDelayed(() -> close("Listo: el teléfono quedó con la versión del PC"), 400);
                            });
                        }).start();
                    });
                });
            }, "dm-del-pc").start();
        }

        private File localCopy() {
            if ("file".equals(uri.getScheme()) || uri.getScheme() == null) {
                File f = new File(uri.getPath());
                if (f.isFile()) return f;
            }
            File f = new File(a.getCacheDir(), "para-el-pc.dmo");
            try (InputStream in = a.getContentResolver().openInputStream(uri);
                 java.io.OutputStream o = new java.io.FileOutputStream(f)) {
                if (in == null) return null;
                byte[] b = new byte[1 << 16];
                int n;
                while ((n = in.read(b)) > 0) o.write(b, 0, n);
                return f;
            } catch (Exception e) { return null; }
        }

        private void link(String h) {
            try {
                JSONObject all = links(a.prefs());
                all.put(uri.toString(), new JSONObject().put("pid", pid).put("h", h));
                a.prefs().edit().putString("pcLinks", all.toString()).apply();
            } catch (JSONException ignored) { }
        }

        private void send(JSONObject m) { if (viaLink) LinkService.send(m); else if (net != null) net.send(m); }

        private void showBox(String s) {
            msg = Ui.label(a, s, 14, Ui.INK);
            msg.setPadding(a.dp(22), a.dp(18), a.dp(22), a.dp(8));
            box = new AlertDialog.Builder(a, Theme.dialog())
                    .setTitle("Enviar al PC").setView(msg)
                    .setNegativeButton("Cancelar", (d, w) -> close("Cancelado")).create();
            box.setCancelable(false);
            box.show();
        }

        private void setMsg(String s) { if (msg != null) msg.setText(s); }

        private void fail(String s) {
            if (done) return;
            close(null);
            new AlertDialog.Builder(a, Theme.dialog())
                    .setTitle("Enviar al PC").setMessage(note == null ? s : s + "\n\n" + note).setPositiveButton("OK", null).show();
        }

        private void close(String toast) {
            if (done) return;
            done = true;
            if (box != null) try { box.dismiss(); } catch (Exception ignored) { }
            final Net n = net;
            net = null;
            if (n != null) main.postDelayed(n::stop, 800); // que alcance a salir lo último
            if (toast != null && note != null) new AlertDialog.Builder(a, Theme.dialog())
                    .setTitle("Enviar al PC").setMessage(toast + "\n\n" + note).setPositiveButton("OK", null).show();
            else if (toast != null) Ui.toast(a, toast);
        }
    }

    // ================================================================ PC
    /** Lo que llega al PC desde un teléfono que manda o sincroniza un proyecto. */
    static final class Pc {
        final MotionActivity a;
        final Handler main = new Handler(Looper.getMainLooper());
        String pid, name, mode;
        File incoming, target;
        boolean active;

        Pc(MotionActivity a) { this.a = a; }

        boolean active() { return active; }

        void reset() { active = false; incoming = null; Notice.end("pc", null); }

        void onMessage(JSONObject m) {
            String t = m.optString("t");
            if ("moPrjHi".equals(t)) { hello(m); return; }
            if (pid == null || !pid.equals(m.optString("pid"))) return;
            switch (t) {
                case "moPrjGo": go(m); break;
                case "moPrjF": chunk(m); break;
                case "moPrjOk": // el teléfono quedó con la versión del PC
                    Ui.toast(a, "El teléfono quedó con la versión del PC de «" + name + "»");
                    openTarget(false);
                    break;
            }
        }

        private void hello(JSONObject m) {
            active = true;
            incoming = null;
            pid = m.optString("pid");
            name = baseName(m.optString("name", "Animación"));
            mode = m.optString("mode", "copy");
            JSONObject link = links(a.prefs()).optJSONObject(pid);
            target = link == null ? null : new File(link.optString("path"));
            final boolean exists = "sync".equals(mode) && target != null && target.isFile();
            if (!exists) { reply(false, false); return; }
            // si ese proyecto está abierto aquí con cambios sin guardar, primero se guarda
            Runnable measure = () -> new Thread(() -> {
                String h = Files.contentHash(a, Uri.fromFile(target));
                main.post(() -> reply(true, h == null || !h.equals(link.optString("h"))));
            }).start();
            if (isOpen(target) && a.fileDirtyNow()) Files.writeFile(a, Uri.fromFile(target), ok -> measure.run());
            else measure.run();
        }

        private void reply(boolean exists, boolean changed) {
            JSONObject r = msg("moPrjSt", "pid", pid, "exists", exists, "changed", changed, "name", name);
            LinkService.send(r);
        }

        private void go(JSONObject m) {
            String dir = m.optString("dir");
            name = baseName(m.optString("name", name));
            if ("up".equals(dir)) {
                incoming = new File(a.getCacheDir(), "del-telefono.dmo");
                //noinspection ResultOfMethodCallIgnored
                incoming.delete();
                Ui.toast(a, "Llegando «" + name + "» desde el teléfono…");
                Notice.begin("pc", "Recibiendo «" + name + "» del dual…");
            } else if ("down".equals(dir)) {
                if (target == null || !target.isFile()) { fail("No encuentro el archivo en el PC"); return; }
                final File src = target;
                Notice.begin("pc", "Enviando «" + name + "» al dual…");
                new Thread(() -> {
                    boolean ok = sendFile(src, pid, LinkService::send, LinkService::queued, null);
                    Notice.end("pc", null);
                    if (!ok) main.post(() -> fail("No se pudo mandar el archivo al teléfono"));
                }, "dm-al-telefono").start();
            } else openTarget(true); // iguales: solo abrirlo
        }

        private void chunk(JSONObject m) {
            if (incoming == null) return;
            int r = FileXfer.receive(incoming, m);
            if (r == FileXfer.WAIT) return;
            if (r == FileXfer.BROKEN) { fail("El archivo llegó incompleto: vuelve a mandarlo"); return; }
            File dest = target != null && "sync".equals(mode) ? target : uniqueFile(LinkService.projectsDir(a), name);
            protectCurrent(() -> {
                if (dest.exists() && !dest.delete()) { fail("No se pudo reemplazar " + dest.getName()); return; }
                //noinspection ResultOfMethodCallIgnored
                dest.getParentFile().mkdirs();
                if (!incoming.renameTo(dest)) {
                    try { copy(incoming, dest); } catch (Exception e) { fail("No se pudo guardar " + dest.getName()); return; }
                }
                target = dest;
                openTarget(true);
            });
        }

        /** Abre el archivo del proyecto aquí (si no está ya abierto) y avisa al teléfono. */
        private void openTarget(boolean ack) {
            Notice.end("pc", null);
            final File f = target;
            if (f == null) { if (ack) fail("No encuentro el archivo en el PC"); return; }
            Runnable after = () -> new Thread(() -> {
                String h = Files.contentHash(a, Uri.fromFile(f));
                main.post(() -> {
                    if ("sync".equals(mode) && h != null) link(f, h);
                    if (ack) LinkService.send(msg("moPrjOk", "pid", pid, "name", f.getName(), "ok", true));
                    active = false;
                });
            }).start();
            if (isOpen(f) && !"up".equals(lastDir(f))) { after.run(); return; }
            protectCurrent(() -> Files.openUri(a, Uri.fromFile(f), ok -> {
                if (!ok) { fail("No se pudo abrir " + f.getName()); return; }
                Ui.toast(a, "Abierto: " + f.getName() + ("sync".equals(mode) ? " (sincronizado con el teléfono)" : ""));
                after.run();
            }));
        }

        private String lastDir(File f) { return incoming != null ? "up" : ""; }

        private boolean isOpen(File f) {
            String du = a.prefs().getString("docUri", null);
            return du != null && Uri.parse(du).getPath() != null && new File(Uri.parse(du).getPath()).getAbsolutePath().equals(f.getAbsolutePath());
        }

        /**
         * Antes de abrir otro proyecto: lo abierto aquí queda guardado. Con archivo se guarda en él; sin archivo
         * (y con algo dibujado) se guarda en Documentos › DUAL Motion como "Sin guardar …".
         */
        private void protectCurrent(Runnable then) {
            String du = a.prefs().getString("docUri", null);
            if (du != null) {
                if (a.fileDirtyNow()) Files.writeFile(a, Uri.parse(du), ok -> then.run());
                else then.run();
                return;
            }
            if (!a.hasContent()) { then.run(); return; }
            String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd HHmm", java.util.Locale.US).format(new java.util.Date());
            File f = uniqueFile(LinkService.projectsDir(a), "Sin guardar " + stamp);
            Files.writeFile(a, Uri.fromFile(f), ok -> {
                if (ok) Ui.toast(a, "Lo que tenías abierto quedó en Documentos › DUAL Motion › " + f.getName());
                then.run();
            });
        }

        private void link(File f, String h) {
            try {
                JSONObject all = links(a.prefs());
                all.put(pid, new JSONObject().put("path", f.getAbsolutePath()).put("h", h).put("name", name));
                a.prefs().edit().putString("pcLinks", all.toString()).apply();
            } catch (JSONException ignored) { }
        }

        private void fail(String why) {
            active = false;
            Notice.end("pc", null);
            Ui.toast(a, why);
            LinkService.send(msg("moPrjOk", "pid", pid, "ok", false, "why", why));
        }
    }

    // ================================================================ en común
    interface Sender { void send(JSONObject m); }
    interface Queue { int queued(); }
    interface Progress { void at(int i, int n); }

    /** Manda un archivo en trozos (como FileXfer), esperando que salgan los anteriores. */
    static boolean sendFile(File f, String pid, Sender out, Queue q, Progress pr) {
        try (InputStream in = new FileInputStream(f)) {
            long len = f.length();
            int n = (int) Math.max(1, (len + CHUNK - 1) / CHUNK);
            byte[] b = new byte[CHUNK];
            for (int i = 0; i < n; i++) {
                long t0 = System.currentTimeMillis();
                while (q.queued() > 6) {
                    if (System.currentTimeMillis() - t0 > 60000) return false;
                    Thread.sleep(15);
                }
                int got = 0, r;
                while (got < CHUNK && (r = in.read(b, got, CHUNK - got)) > 0) got += r;
                JSONObject m = new JSONObject();
                m.put("t", "moPrjF"); m.put("pid", pid);
                m.put("i", i); m.put("n", n); m.put("len", len);
                m.put("d", Base64.encodeToString(b, 0, got, Base64.NO_WRAP));
                out.send(m);
                if (pr != null) pr.at(i, n);
            }
            return true;
        } catch (Exception e) { return false; }
    }

    static JSONObject links(SharedPreferences p) {
        try { return new JSONObject(p.getString("pcLinks", "{}")); } catch (JSONException e) { return new JSONObject(); }
    }

    static JSONObject msg(String t, Object... kv) {
        JSONObject m = new JSONObject();
        try {
            m.put("t", t);
            for (int i = 0; i + 1 < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        } catch (JSONException ignored) { }
        return m;
    }

    /** Nombre sin ".dmo" y sin caracteres que Windows no acepta en un archivo. */
    static String baseName(String s) {
        if (s == null) s = "";
        if (s.toLowerCase(java.util.Locale.ROOT).endsWith(".dmo")) s = s.substring(0, s.length() - 4);
        s = s.replaceAll("[\\\\/:*?\"<>|]", "-").trim();
        return s.isEmpty() ? "Animación" : s;
    }

    /** nombre.dmo, o nombre (2).dmo… si ya existe. */
    static File uniqueFile(File dir, String base) {
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File f = new File(dir, base + ".dmo");
        for (int i = 2; f.exists(); i++) f = new File(dir, base + " (" + i + ").dmo");
        return f;
    }

    private static void copy(File from, File to) throws Exception {
        try (InputStream in = new FileInputStream(from); java.io.OutputStream o = new java.io.FileOutputStream(to)) {
            byte[] b = new byte[1 << 16];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
        }
    }
}
