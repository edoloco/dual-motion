package cl.dualmotion;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.SwingUtilities;

/** La "versión vieja" de la prueba de actualizar (desktop/test/actualizar.sh): abre el programa y aprieta los botones. */
public final class Actualizar {
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("carpetas")) { folders(); return; }
        DesktopMain.main(args);
        while (DesktopMain.app == null || DesktopMain.app.frame() == null || !DesktopMain.app.frame().isShowing()) Thread.sleep(200);
        Thread.sleep(2000);
        MotionActivity a = DesktopMain.app;
        String mode = System.getProperty("dm.prueba");
        Updater.Release r = Updater.latest();
        if (!r.tag.equals("v0.990101.0001") || !Updater.newer(r.tag, Updater.installed(a))) throw new Exception("versión: " + r.tag);
        if (mode.equals("danada")) {
            var m = Updater.class.getDeclaredMethod("start", MotionActivity.class, Updater.Release.class);
            m.setAccessible(true);
            SwingUtilities.invokeAndWait(() -> { try { m.invoke(null, a, r); } catch (Exception e) { e.printStackTrace(); } });
            var busy = Updater.class.getDeclaredField("busy");
            var ready = Updater.class.getDeclaredField("ready");
            busy.setAccessible(true); ready.setAccessible(true);
            while (busy.get(null) != null) Thread.sleep(200);
            if (ready.get(null) == null) Files.writeString(Path.of(System.getenv("APPDATA"), "rechazada.txt"), "ok");
            return;
        }
        Updater.prepare(r);
        System.out.println("lista; cerrando");
        SwingUtilities.invokeAndWait(() -> { if (mode.equals("reabrir")) Updater.restart(a); else a.requestClose(); });
    }

    /** El cambio de carpetas: completo, y deshecho entero si algo está tomado. */
    private static void folders() throws Exception {
        for (boolean busy : new boolean[]{false, true}) {
            File t = Files.createTempDirectory("dm").toFile(), home = new File(t, "home"), next = new File(t, "listo"), old = new File(t, "anterior");
            for (String n : new String[]{"runtime/a", "app/b"}) for (File d : new File[]{home, next}) {
                File f = new File(d, n);
                Files.createDirectories(f.getParentFile().toPath());
                Files.writeString(f.toPath(), d == home ? "vieja" : "nueva");
            }
            Files.writeString(new File(next, "extra").toPath(), "nueva");
            Files.writeString(new File(home, "mio.dmo").toPath(), "mio");
            boolean threw = false;
            try (RandomAccessFile hold = busy ? new RandomAccessFile(new File(home, "app/b"), "rw") : null) { // en Windows impide mover "app"
                Installer.swap(next, home, old, 800);
            } catch (java.io.IOException e) { threw = true; }
            String want = busy ? "vieja" : "nueva";
            boolean ok = threw == busy && Files.readString(new File(home, "runtime/a").toPath()).equals(want)
                    && Files.readString(new File(home, "app/b").toPath()).equals(want)
                    && new File(home, "extra").exists() != busy && Files.readString(new File(home, "mio.dmo").toPath()).equals("mio");
            System.out.println((ok ? "ok: " : "FALLA: ") + (busy ? "archivo tomado, se deshace" : "cambio completo"));
            if (!ok) System.exit(1);
        }
    }
}
