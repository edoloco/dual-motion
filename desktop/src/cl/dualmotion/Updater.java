package cl.dualmotion;

import android.app.AlertDialog;
import android.content.Context;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.swing.SwingUtilities;

/**
 * El programa de Windows se actualiza solo: busca la versión nueva en GitHub (Releases), baja el .zip mientras se
 * sigue trabajando, lo revisa y lo deja descomprimido en STAGE, dentro de su carpeta. Al cerrar (o con "Reiniciar
 * ahora") parte la versión nueva desde ahí con --instalar, y ella cambia los archivos: ver Installer.
 */
final class Updater {
    private Updater() { }
    static final String REPO = "edoloco/dual-motion", EXE = "DUAL Motion.exe", STAGE = ".actualizacion";
    /** De dónde se leen las versiones; dm.updates solo para pruebas. */
    private static final String API = System.getProperty("dm.updates", "https://api.github.com/repos/" + REPO + "/releases?per_page=20");

    static final class Release { String tag, url, sha; long size; }

    /** Bajando ahora (con su avance) y versión lista para instalar, o null. */
    private static volatile String busy, ready;
    private static volatile boolean cancel;
    private static Thread cleaner;

    static String installed(Context c) { return System.getProperty("dm.version", "dev"); }

    static String clean(String v) { return v == null ? "" : v.replaceAll("^[vV]", "").trim(); }

    static boolean newer(String latest, String inst) {
        String[] a = clean(latest).split("\\."), b = clean(inst).split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            long x = i < a.length ? num(a[i]) : 0, y = i < b.length ? num(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }
    private static long num(String s) { try { return Long.parseLong(s.replaceAll("[^0-9]", "")); } catch (Exception e) { return 0; } }

    /** Carpeta del programa instalado, o null si no corre desde "DUAL Motion.exe" (pruebas, java -jar). */
    static File home() {
        String p = System.getProperty("jpackage.app-path");
        return p == null || !new File(p).getName().equalsIgnoreCase(EXE) ? null : new File(p).getAbsoluteFile().getParentFile();
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(30000);
        h.setRequestProperty("User-Agent", "DualMotion");
        int code = h.getResponseCode();
        if (code != 200) throw new IOException("GitHub respondió " + code + ". Prueba en un rato.");
        return h;
    }

    /** La versión más nueva que ya trae el .zip de Windows (se publica unos minutos después que el APK). */
    static Release latest() throws IOException {
        String body;
        try (InputStream in = open(API).getInputStream()) { body = new String(in.readAllBytes(), StandardCharsets.UTF_8); }
        try {
            JSONArray rels = new JSONArray(body);
            Release best = null;
            for (int k = 0; k < rels.length(); k++) {
                JSONObject o = rels.getJSONObject(k);
                JSONArray as = o.optJSONArray("assets");
                if (o.optBoolean("draft") || o.optBoolean("prerelease") || as == null) continue;
                for (int i = 0; i < as.length(); i++) {
                    JSONObject a = as.getJSONObject(i);
                    if (!a.optString("name").equals("DualMotion-Windows.zip") || !a.optString("state", "uploaded").equals("uploaded")) continue;
                    Release r = new Release();
                    r.tag = o.optString("tag_name");
                    r.url = a.optString("browser_download_url");
                    r.size = a.optLong("size");
                    String d = a.optString("digest", "");
                    r.sha = d.startsWith("sha256:") ? d.substring(7) : null;
                    if (best == null || newer(r.tag, best.tag)) best = r;
                }
            }
            if (best == null) throw new IOException("No encontré versiones para Windows");
            return best;
        } catch (org.json.JSONException e) { throw new IOException("Respuesta inválida de GitHub"); }
    }

    // ---------------------------------------------------------------- avisos y preguntas
    /** Al abrir (cada 3 h como mucho): si hay una versión nueva, ofrece actualizar. Sin internet no molesta. */
    static void checkQuiet(MotionActivity a) {
        if (home() == null) return;
        android.content.SharedPreferences p = a.prefs();
        if (System.currentTimeMillis() - p.getLong("updAt", 0) < 3 * 3600_000L) return;
        new Thread(() -> {
            try {
                Release r = latest();
                p.edit().putLong("updAt", System.currentTimeMillis()).apply();
                if (newer(r.tag, installed(a))) SwingUtilities.invokeLater(() -> { if (!a.isFinishing() && busy == null && ready == null) offer(a, r); });
            } catch (Exception ignored) { }
        }, "dm-buscar-version").start();
    }

    /** Ayuda › Buscar actualización. */
    static void check(MotionActivity a) {
        if (ready != null) { offerRestart(a); return; }
        if (busy != null) {
            new AlertDialog.Builder(a, Theme.dialog()).setTitle("Actualizando").setMessage(busy + "\n\nPuedes seguir trabajando.")
                    .setNegativeButton("Cancelar la descarga", (d, w) -> cancel = true).setPositiveButton("Listo", null).show();
            return;
        }
        Toast.makeText(a, "Buscando actualización…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Release r = null;
            String err = null;
            try { r = latest(); } catch (Exception e) { err = reason(e); }
            final Release fr = r;
            final String fe = err;
            SwingUtilities.invokeLater(() -> {
                if (a.isFinishing()) return;
                if (fr == null) Toast.makeText(a, "No se pudo revisar: " + fe, Toast.LENGTH_LONG).show();
                else if (!newer(fr.tag, installed(a)))
                    new AlertDialog.Builder(a, Theme.dialog()).setTitle("DUAL Motion está al día").setMessage("Tienes la versión " + installed(a) + ".")
                            .setPositiveButton("Listo", null).show();
                else offer(a, fr);
            });
        }, "dm-buscar-version").start();
    }

    private static void offer(MotionActivity a, Release r) {
        if (home() == null) { manual(a, r, "Este programa no está corriendo desde «" + EXE + "»."); return; }
        new AlertDialog.Builder(a, Theme.dialog()).setTitle("Hay una versión nueva")
                .setMessage("Instalada: " + installed(a) + "\nNueva: " + clean(r.tag) + " (" + Math.max(1, r.size / 1_000_000) + " MB)\n\n"
                        + "Se descarga mientras sigues trabajando y se instala sola. Tus dibujos no se tocan.")
                .setNegativeButton("Ahora no", null)
                .setPositiveButton("Actualizar", (d, w) -> start(a, r)).show();
    }

    private static void offerRestart(MotionActivity a) {
        new AlertDialog.Builder(a, Theme.dialog()).setTitle("Actualización lista")
                .setMessage("La versión " + ready + " ya está descargada. El programa se cierra, se actualiza y se vuelve a abrir solo.\n\n"
                        + "Si prefieres después, se instala cuando cierres DUAL Motion.")
                .setNegativeButton("Al cerrar", null)
                .setPositiveButton("Reiniciar ahora", (d, w) -> restart(a)).show();
    }

    static void restart(MotionActivity a) { a.reopen = true; a.requestClose(); }

    /** No se pudo solo: por qué, y la descarga a mano como antes. */
    private static void manual(MotionActivity a, Release r, String why) {
        new AlertDialog.Builder(a, Theme.dialog()).setTitle("No se pudo actualizar solo")
                .setMessage(why + "\n\nPuedes intentarlo otra vez en Ayuda › Buscar actualización, o descargar el .zip y descomprimirlo encima de la carpeta del programa.")
                .setNegativeButton("Cerrar", null)
                .setPositiveButton("Descargar el .zip", (d, w) -> {
                    try { java.awt.Desktop.getDesktop().browse(new java.net.URI(r.url)); }
                    catch (Exception e) { Toast.makeText(a, "Abre: " + r.url, Toast.LENGTH_LONG).show(); }
                }).show();
    }

    private static String reason(Exception e) {
        if (e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException) return "no hay internet";
        if (e instanceof java.net.SocketTimeoutException) return "internet no responde";
        if (e instanceof java.nio.file.AccessDeniedException) return "Windows no deja escribir en la carpeta del programa";
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    private static void start(MotionActivity a, Release r) {
        if (busy != null || ready != null) return;
        cancel = false;
        bar = a;
        progress("Descargando la versión nueva…", 0);
        new Thread(() -> {
            try {
                prepare(r);
                busy = null;
                Notice.progress("Versión nueva lista: clic aquí para instalarla", 1, () -> offerRestart(a));
                SwingUtilities.invokeLater(() -> { if (!a.isFinishing()) offerRestart(a); });
            } catch (Exception e) {
                boolean stop = cancel;
                try { deleteTree(new File(home(), STAGE)); } catch (IOException ignored) { } // queda para el próximo arranque
                busy = null;
                Notice.progress(null, 0, null);
                Notice.flash(stop ? "Descarga cancelada" : "No se pudo actualizar");
                if (!stop) SwingUtilities.invokeLater(() -> { if (!a.isFinishing()) manual(a, r, "Motivo: " + reason(e) + "."); });
            }
        }, "dm-descarga").start();
    }

    /** La pantalla que pidió la descarga (en las pruebas puede no haber). */
    private static MotionActivity bar;
    /** Parte de la barra de avance que es bajar; lo que queda es descomprimir. */
    private static final float DOWN = 0.85f;

    private static void progress(String s, float f) {
        busy = s;
        MotionActivity a = bar;
        Notice.progress(s, f, a == null ? null : () -> check(a));
    }

    // ---------------------------------------------------------------- bajar y descomprimir
    /** Deja la versión nueva completa y revisada en STAGE/nueva. */
    static void prepare(Release r) throws Exception {
        Thread t = cleaner;
        if (t != null) t.join();
        File home = home(), stage = new File(home, STAGE), zip = new File(stage, "descarga.zip"), fresh = new File(stage, "nueva");
        deleteTree(stage);
        java.nio.file.Files.createDirectories(fresh.toPath());
        // el zip, lo descomprimido y la copia que se instala
        if (home.getUsableSpace() < r.size * 8) throw new IOException("falta espacio en el disco (se necesitan " + r.size * 8 / 1_000_000 + " MB libres)");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        long done = 0, last = 0;
        try (InputStream in = open(r.url).getInputStream(); OutputStream out = new FileOutputStream(zip)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) {
                stopIfCancelled();
                out.write(buf, 0, n);
                md.update(buf, 0, n);
                done += n;
                long now = System.currentTimeMillis();
                if (now - last > 300 && r.size > 0) { last = now; progress("Descargando la versión nueva: " + Math.min(100, done * 100 / r.size) + " %", DOWN * Math.min(1, done / (float) r.size)); }
            }
        }
        if (r.size > 0 && done != r.size) throw new IOException("la descarga quedó incompleta");
        if (r.sha != null && !r.sha.equalsIgnoreCase(java.util.HexFormat.of().formatHex(md.digest()))) throw new IOException("la descarga llegó dañada");
        progress("Preparando la versión nueva…", DOWN);
        unzip(zip, fresh);
        File cfg = new File(fresh, "app/DUAL Motion.cfg");
        if (!new File(fresh, EXE).isFile() || !new File(fresh, "runtime").isDirectory() || !cfg.isFile()
                || !java.nio.file.Files.readString(cfg.toPath()).contains("dm.version=" + clean(r.tag)))
            throw new IOException("el archivo descargado no es la versión " + clean(r.tag));
        java.nio.file.Files.delete(zip.toPath());
        ready = clean(r.tag);
    }

    private static void stopIfCancelled() throws IOException { if (cancel) throw new IOException("cancelado"); }

    /** Descomprime la carpeta del programa (la que trae EXE) directo en dir. */
    private static void unzip(File zip, File dir) throws IOException {
        try (ZipFile z = new ZipFile(zip)) {
            ArrayList<? extends ZipEntry> es = Collections.list(z.entries());
            String root = null;
            for (ZipEntry e : es) {
                String n = e.getName().replace('\\', '/');
                if (n.endsWith("/" + EXE) || n.equals(EXE)) { root = n.substring(0, n.length() - EXE.length()); break; }
            }
            if (root == null) throw new IOException("el archivo descargado no trae el programa");
            java.nio.file.Path base = dir.toPath().toAbsolutePath().normalize();
            int k = 0;
            for (ZipEntry e : es) {
                stopIfCancelled();
                if (++k % 20 == 0) progress("Preparando la versión nueva…", DOWN + (0.99f - DOWN) * k / es.size());
                String n = e.getName().replace('\\', '/');
                if (!n.startsWith(root) || n.length() == root.length()) continue;
                java.nio.file.Path p = base.resolve(n.substring(root.length())).normalize();
                if (!p.startsWith(base)) throw new IOException("el archivo descargado trae rutas raras");
                if (n.endsWith("/")) { java.nio.file.Files.createDirectories(p); continue; }
                java.nio.file.Files.createDirectories(p.getParent());
                try (InputStream in = z.getInputStream(e)) { java.nio.file.Files.copy(in, p); }
            }
        }
    }

    static void deleteTree(File f) throws IOException {
        java.nio.file.Path root = f.toPath();
        if (!java.nio.file.Files.exists(root, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        ArrayList<java.nio.file.Path> all = new ArrayList<>();
        try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.walk(root)) { s.forEach(all::add); } // no sigue enlaces
        Collections.reverse(all);
        for (java.nio.file.Path p : all) {
            //noinspection ResultOfMethodCallIgnored
            p.toFile().setWritable(true); // los archivos de Java vienen de solo lectura
            java.nio.file.Files.delete(p);
        }
    }

    // ---------------------------------------------------------------- al cerrar y al abrir
    /** Última cosa antes de salir, con todo ya guardado: si hay una versión lista, la deja instalándose. */
    static void onExit(boolean reopen) {
        File home = home();
        if (ready == null || home == null) return;
        try {
            File fresh = new File(home, STAGE + "/nueva");
            new ProcessBuilder(new File(fresh, EXE).getPath(), Installer.ARG, home.getPath(),
                    String.valueOf(ProcessHandle.current().pid()), reopen ? "1" : "0").directory(home).start();
        } catch (Exception e) {
            javax.swing.JOptionPane.showMessageDialog(null, "No se pudo instalar la actualización: " + reason(e)
                    + "\nTu trabajo está guardado. Abre DUAL Motion otra vez.", "DUAL Motion", javax.swing.JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Al abrir: cuenta cómo salió la actualización y borra lo que dejó. */
    static void afterStart(MotionActivity a) {
        File home = home();
        if (home == null) return;
        File stage = new File(home, STAGE);
        if (!stage.exists()) return;
        if (new File(stage, Installer.DONE).exists())
            Toast.makeText(a, "DUAL Motion quedó actualizado a la versión " + installed(a), Toast.LENGTH_LONG).show();
        cleaner = new Thread(() -> {
            for (int i = 0; i < 60; i++) { // el instalador puede estar terminando de cerrarse
                try { if (!Installer.running(home)) { deleteTree(stage); return; } } catch (IOException ignored) { }
                try { Thread.sleep(500); } catch (InterruptedException e) { return; }
            }
        }, "dm-limpiar");
        cleaner.setDaemon(true);
        cleaner.start();
    }

    static void fromRemote(Context c) { }
}
