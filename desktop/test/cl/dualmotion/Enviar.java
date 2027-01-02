package cl.dualmotion;

import android.net.Uri;

import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * "Enviar al PC" de verdad, con dos programas: "pc" recibe y "telefono" (-Ddm.phone=true) manda un proyecto abierto cuyo
 * archivo ya no sirve. La corre desktop/test/run.sh. Usa las ayudas de Recuperar.
 */
public final class Enviar {
    public static void main(String[] args) {
        try { if (args[0].equals("pc")) pc(); else phone(new File(args[1])); }
        catch (Throwable e) { e.printStackTrace(System.out); System.out.flush(); Runtime.getRuntime().halt(1); }
    }

    /** El PC: a quien pida conectarse se le acepta (la primera vez; después se conecta sin preguntar). */
    private static void pc() {
        DesktopMain.main(new String[0]);
        new javax.swing.Timer(300, e -> {
            Net n = LinkService.net();
            Net.Dev d = n == null ? null : n.asking();
            if (d != null) n.answer(d.id, true);
        }).start();
    }

    /** Manda lo abierto, unido de antes al proyecto pid del PC, y espera a que termine. */
    private static PcSync.Phone send(File own, String pid) throws Exception {
        MotionActivity a = Recuperar.a;
        PcSync.Phone[] p = new PcSync.Phone[1];
        Recuperar.ui(() -> {
            String u = Uri.fromFile(own).toString();
            a.prefs().edit().putString("docUri", u).putString("docName", own.getName())
                    .putString("pcLinks", new JSONObject().put(u, new JSONObject().put("pid", pid).put("h", "x")).toString()).apply();
            a.savedToFile(); // figura como guardado: no lo vuelve a escribir solo
            p[0] = new PcSync.Phone(a);
            p[0].start();
        });
        wait(p[0]);
        return p[0];
    }

    private static void wait(PcSync.Phone p) throws Exception {
        for (int i = 0; i < 100 && !p.done && p.net == null; i++) Thread.sleep(100);
        Recuperar.ui(() -> { if (p.net != null && p.net.last() == null) p.net.chooseIp("127.0.0.1"); }); // la primera vez se elige el PC
        for (int i = 0; i < 300 && !p.done; i++) Thread.sleep(100);
        Recuperar.ui(() -> { });
    }

    private static int inside(File f) {
        Files.Opened o = f.isFile() ? Files.read(Recuperar.a, Uri.fromFile(f)) : null;
        int n = 0;
        if (o != null) for (MDoc.Layer L : o.doc.layers) for (MDoc.Key k : L.keys.values()) n += k.shapes.size();
        return n;
    }

    private static void phone(File pc) throws Exception {
        File mine = LinkService.projectsDir(null);
        DesktopMain.main(new String[0]);
        for (int i = 0; i < 100 && (DesktopMain.app == null || !MotionActivity.visible); i++) Thread.sleep(100);
        MotionActivity a = Recuperar.a = DesktopMain.app;
        Thread.sleep(1500);
        Recuperar.draw(0);
        Recuperar.draw(1);

        send(new File(mine, "movido.dmo"), "pid1");
        Recuperar.check(inside(new File(pc, "movido.dmo")) == 2, "el archivo se borró: el proyecto abierto llega igual al PC, entero");
        Recuperar.check(inside(new File(Uri.parse(a.prefs().getString("docUri", "")).getPath())) == 2, "y en el teléfono queda con un archivo que sirve");
        Recuperar.check(PcSync.links(a.prefs()).optJSONObject(a.prefs().getString("docUri", "")).optString("pid").equals("pid1"), "sigue unido al mismo proyecto del PC");

        File cut = new File(mine, "cortado.dmo");
        byte[] whole = java.nio.file.Files.readAllBytes(new File(pc, "movido.dmo").toPath());
        byte[] part = java.util.Arrays.copyOf(whole, whole.length / 3);
        java.nio.file.Files.write(cut.toPath(), part);
        send(cut, "pid2");
        Recuperar.check(inside(new File(pc, "cortado.dmo")) == 2, "el archivo está cortado: el proyecto abierto llega igual");
        Recuperar.check(java.util.Arrays.equals(part, java.nio.file.Files.readAllBytes(cut.toPath())), "y el archivo cortado no se toca");

        // un archivo elegido de la memoria que no es un proyecto: no hay de dónde rescatarlo, se dice por qué
        File other = new File(mine, "foto.dmo");
        java.nio.file.Files.write(other.toPath(), "no es un proyecto".getBytes(StandardCharsets.UTF_8));
        PcSync.Phone[] p = new PcSync.Phone[1];
        Recuperar.ui(() -> {
            String u = Uri.fromFile(other).toString();
            a.prefs().edit().putString("pcLinks", new JSONObject().put(u, new JSONObject().put("pid", "pid3")).toString()).apply();
            p[0] = new PcSync.Phone(a, Uri.fromFile(other));
            p[0].start();
        });
        wait(p[0]);
        Recuperar.check(p[0].done && ("" + Files.lastError).contains("no es un proyecto"), "un archivo que no es un proyecto avisa el motivo: " + Files.lastError);
        Recuperar.window("enviar.png");
        Recuperar.halt();
    }
}
