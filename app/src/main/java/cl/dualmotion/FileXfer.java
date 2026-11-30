package cl.dualmotion;

import android.util.Base64;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/**
 * Archivos de escena (y sus miniaturas) entre los dos teléfonos: en trozos, desde un hilo aparte y de a poco
 * (espera que salgan los anteriores), así un archivo grande no llena la memoria ni congela la pantalla.
 * Mensaje: {t:"moFile", k: tipo, id, rev, i, n, d: base64}.
 */
final class FileXfer {
    private FileXfer() { }

    private static final int CHUNK = 150 * 1024;

    static final class Item {
        final File file;
        final String kind, id;
        final int rev;
        Item(File file, String kind, String id, int rev) { this.file = file; this.kind = kind; this.id = id; this.rev = rev; }
    }

    /** Manda los archivos uno tras otro (en orden) y después corre "after" en el hilo de la pantalla. */
    static void sendAll(final List<Item> items, final Runnable after) {
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        new Thread(() -> {
            for (Item it : items) send(it);
            if (after != null) main.post(after);
        }, "dm-mandar-escenas").start();
    }

    private static void send(Item it) {
        if (!it.file.isFile()) return;
        try (InputStream in = new FileInputStream(it.file)) {
            long len = it.file.length();
            int n = (int) Math.max(1, (len + CHUNK - 1) / CHUNK);
            byte[] b = new byte[CHUNK];
            for (int i = 0; i < n; i++) {
                long t0 = System.currentTimeMillis();
                while (LinkService.queued() > 6) {
                    if (System.currentTimeMillis() - t0 > 60000) return;
                    Thread.sleep(15);
                }
                int got = 0, r;
                while (got < CHUNK && (r = in.read(b, got, CHUNK - got)) > 0) got += r;
                JSONObject m = new JSONObject();
                m.put("t", "moFile"); m.put("k", it.kind); m.put("id", it.id); m.put("rev", it.rev);
                m.put("i", i); m.put("n", n);
                m.put("d", Base64.encodeToString(b, 0, got, Base64.NO_WRAP));
                LinkService.send(m);
            }
        } catch (Exception ignored) { }
    }

    /** Un trozo que llegó, escrito en target. Devuelve true cuando el archivo quedó completo. */
    static boolean receive(File target, JSONObject m) {
        int i = m.optInt("i"), n = m.optInt("n");
        File part = new File(target.getPath() + ".part");
        //noinspection ResultOfMethodCallIgnored
        target.getParentFile().mkdirs();
        try (OutputStream out = new FileOutputStream(part, i > 0)) {
            out.write(Base64.decode(m.optString("d"), Base64.NO_WRAP));
        } catch (Exception e) { return false; }
        if (i < n - 1) return false;
        //noinspection ResultOfMethodCallIgnored
        target.delete();
        return part.renameTo(target);
    }

    static boolean safeId(String id) { return id != null && id.matches("[a-z0-9]{1,24}"); }
}
