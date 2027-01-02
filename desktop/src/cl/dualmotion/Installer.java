package cl.dualmotion;

import java.awt.Font;
import java.awt.Toolkit;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.stream.Stream;

import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;

/**
 * Segunda mitad de la actualización (la primera es Updater). Windows no deja cambiar un programa abierto, así que lo
 * hace la versión NUEVA, corriendo desde .actualizacion/nueva: se copia a "listo", espera que cierre la anterior y
 * cambia las carpetas solo con renombres (un instante); si algo falla, devuelve todo a como estaba. Solo toca lo que
 * trae el programa: lo que la persona haya guardado en esa carpeta queda igual.
 * Los argumentos los manda la versión ANTERIOR: no cambiarlos (--instalar carpeta pid reabrir).
 */
final class Installer {
    private Installer() { }
    static final String ARG = "--instalar", DONE = "hecho", FAILED = "fallo";
    private static final String LOCK = "candado", OPEN = "abrir";
    @SuppressWarnings("FieldCanBeLocal") private static FileLock lock; // vivo hasta que el instalador termina

    private static File stage(File home) { return new File(home, Updater.STAGE); }

    /** ¿Hay un instalador trabajando en esta carpeta? */
    static boolean running(File home) {
        File f = new File(stage(home), LOCK);
        if (!f.exists()) return false;
        try (RandomAccessFile r = new RandomAccessFile(f, "rw"); FileLock l = r.getChannel().tryLock()) { return l == null; }
        catch (IOException e) { return true; }
    }

    /** Al abrir el programa a mitad de una instalación: le pide al instalador que lo abra al terminar. true = salir. */
    static boolean deferOpen(String[] args) {
        File home = Updater.home();
        if (home == null || !running(home)) return false;
        File s = stage(home);
        if (new File(s, DONE).exists() || new File(s, FAILED).exists()) return false; // ya terminó: es él quien abre
        try { Files.write(new File(s, OPEN).toPath(), (args.length > 0 ? args[0] : "").getBytes(StandardCharsets.UTF_8)); return true; }
        catch (IOException e) { return false; }
    }

    static void main(String[] args) {
        File home = new File(args[1]), s = stage(home);
        boolean reopen = args.length > 3 && args[3].equals("1");
        String err = null;
        try {
            @SuppressWarnings("resource") RandomAccessFile f = new RandomAccessFile(new File(s, LOCK), "rw");
            lock = f.getChannel().tryLock();
            if (lock == null) System.exit(0); // ya hay otro
            SwingUtilities.invokeLater(Installer::window);
            File next = new File(s, "listo");
            Updater.deleteTree(next);
            copyTree(new File(s, "nueva").toPath(), next.toPath());
            ProcessHandle old = ProcessHandle.of(Long.parseLong(args[2])).orElse(null);
            if (old != null) old.onExit().get(90, java.util.concurrent.TimeUnit.SECONDS);
            swap(next, home, new File(s, "anterior"), 60_000);
        } catch (Throwable e) { err = e.getMessage() == null ? e.toString() : e.getMessage(); }
        try { Files.createFile(new File(s, err == null ? DONE : FAILED).toPath()); } catch (IOException ignored) { }
        if (err != null) JOptionPane.showMessageDialog(null, "No se pudo instalar la actualización:\n" + err
                + "\n\nSigues con la versión que tenías y tu trabajo está guardado.", "DUAL Motion", JOptionPane.WARNING_MESSAGE);
        String file = "";
        File ask = new File(s, OPEN);
        if (ask.exists()) { reopen = true; try { file = Files.readString(ask.toPath()).trim(); } catch (IOException ignored) { } }
        if (reopen) try {
            ArrayList<String> cmd = new ArrayList<>();
            cmd.add(new File(home, Updater.EXE).getPath());
            if (!file.isEmpty()) cmd.add(file);
            new ProcessBuilder(cmd).directory(home).start();
        } catch (IOException e) {
            JOptionPane.showMessageDialog(null, "Abre DUAL Motion otra vez.", "DUAL Motion", JOptionPane.INFORMATION_MESSAGE);
        }
        System.exit(0);
    }

    /** Pone en home todo lo de next; lo que había con esos nombres pasa a old. Si algo falla, lo deshace. */
    static void swap(File next, File home, File old, long waitMs) throws IOException {
        File[] in = next.listFiles();
        if (in == null || in.length == 0) throw new IOException("falta la versión nueva");
        // "runtime" primero: mientras el programa siga abierto no se puede mover, y así no se alcanza a tocar nada más
        java.util.Arrays.sort(in, java.util.Comparator.comparing((File f) -> !f.getName().equals("runtime")));
        Files.createDirectories(old.toPath());
        ArrayList<File[]> moves = new ArrayList<>();
        try {
            for (File f : in) {
                File dst = new File(home, f.getName()), keep = new File(old, f.getName());
                if (dst.exists()) { move(dst, keep, waitMs); moves.add(new File[]{dst, keep}); }
                move(f, dst, waitMs);
                moves.add(new File[]{f, dst});
            }
        } catch (IOException e) {
            for (int i = moves.size() - 1; i >= 0; i--) move(moves.get(i)[1], moves.get(i)[0], 10_000);
            throw e;
        }
    }

    /** Renombra; reintenta porque Windows (o el antivirus) puede tener el archivo tomado un momento. */
    private static void move(File a, File b, long waitMs) throws IOException {
        for (long end = System.currentTimeMillis() + waitMs; ; ) {
            try { Files.move(a.toPath(), b.toPath()); return; }
            catch (IOException e) {
                if (System.currentTimeMillis() > end) throw new IOException("Windows tiene ocupado «" + a.getName() + "»", e);
                try { Thread.sleep(250); } catch (InterruptedException x) { throw new IOException("interrumpido"); }
            }
        }
    }

    private static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> s = Files.walk(from)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                Path q = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(q); else Files.copy(p, q);
            }
        }
    }

    private static void window() {
        float d = Math.max(1f, Toolkit.getDefaultToolkit().getScreenResolution() / 96f);
        JFrame f = new JFrame("DUAL Motion");
        f.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        JPanel p = new JPanel(new java.awt.BorderLayout(0, Math.round(12 * d)));
        int m = Math.round(22 * d);
        p.setBorder(BorderFactory.createEmptyBorder(m, m, m, m));
        JLabel l = new JLabel("Actualizando DUAL Motion…");
        l.setFont(new Font("Segoe UI", Font.PLAIN, Math.round(15 * d)));
        JProgressBar b = new JProgressBar();
        b.setIndeterminate(true);
        b.setPreferredSize(new java.awt.Dimension(Math.round(300 * d), Math.round(14 * d)));
        p.add(l, java.awt.BorderLayout.NORTH);
        p.add(b, java.awt.BorderLayout.CENTER);
        f.setContentPane(p);
        f.setResizable(false);
        f.pack();
        f.setLocationRelativeTo(null);
        try { f.setIconImage(Icon.make(64)); } catch (Throwable ignored) { }
        f.setVisible(true);
    }
}
