package cl.dualmotion;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;

/**
 * Un solo DUAL Motion abierto por carpeta de datos. El segundo que se abre le deja su pedido al primero (el archivo
 * que traía, o solo "muéstrate") en abrir-pedido.txt y termina. Si el primero se estaba cerrando, espera y sigue él.
 */
final class Single {
    private Single() { }
    @SuppressWarnings("FieldCanBeLocal") private static FileLock lock; // vivo mientras viva el programa

    /** true = este es el único (sigue abriendo); false = ya hay otro y recibió el pedido. */
    static boolean acquire(File dir, File open) {
        File ask = new File(dir, "abrir-pedido.txt");
        try {
            @SuppressWarnings("resource") RandomAccessFile f = new RandomAccessFile(new File(dir, "abierto.lock"), "rw");
            boolean asked = false;
            for (int i = 0; i < 300; i++) { // hasta 60 s: el otro puede estar terminando de guardar
                lock = f.getChannel().tryLock();
                if (lock != null) {
                    //noinspection ResultOfMethodCallIgnored
                    ask.delete();
                    return true;
                }
                if (!asked) {
                    File tmp = new File(dir, "abrir-pedido.tmp");
                    java.nio.file.Files.write(tmp.toPath(), (open == null ? "" : open.getAbsolutePath()).getBytes(StandardCharsets.UTF_8));
                    asked = Files.replace(tmp, ask);
                } else if (!ask.exists()) return false; // lo tomó
                Thread.sleep(200);
            }
            return false;
        } catch (Exception e) { return true; } // sin candado (disco raro): mejor abrir que no abrir
    }

    /** El primero: el pedido de otro que se quiso abrir (un archivo que no existe = solo mostrarse), o null. */
    static File take(File dir) {
        File ask = new File(dir, "abrir-pedido.txt");
        if (!ask.isFile()) return null;
        try {
            String s = new String(java.nio.file.Files.readAllBytes(ask.toPath()), StandardCharsets.UTF_8).trim();
            return ask.delete() ? new File(s.isEmpty() ? "-" : s) : null;
        } catch (Exception e) { return null; }
    }
}
