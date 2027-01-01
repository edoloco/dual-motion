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

    /**
     * Todos los envíos van por UNA sola fila: antes cada pedido abría su propio hilo y, si el principal pedía dos
     * veces la misma escena (reproducir la película y enseguida exportar), los trozos de las dos copias se
     * mezclaban en el mismo archivo y llegaba roto ("se esperaba '{' y vino '.'").
     */
    private static final java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newSingleThreadExecutor();
    /** Archivos que ya están en la fila (tipo:id): un segundo pedido no lo manda otra vez. */
    private static final java.util.HashSet<String> queued = new java.util.HashSet<>();

    /** Manda los archivos uno tras otro (en orden) y después corre "after" en el hilo de la pantalla. */
    static void sendAll(final List<Item> items, final Runnable after) {
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        final java.util.ArrayList<Item> todo = new java.util.ArrayList<>();
        synchronized (queued) { for (Item it : items) if (queued.add(it.kind + ":" + it.id)) todo.add(it); }
        ex.execute(() -> {
            for (Item it : todo) {
                try { send(it); }
                finally { synchronized (queued) { queued.remove(it.kind + ":" + it.id); } }
            }
            if (after != null) main.post(after);
        });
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
                m.put("i", i); m.put("n", n); m.put("len", len);
                m.put("d", Base64.encodeToString(b, 0, got, Base64.NO_WRAP));
                LinkService.send(m);
            }
        } catch (Exception ignored) { }
    }

    static final int WAIT = 0, DONE = 1, BROKEN = -1;
    /** Trozo que se espera para cada archivo que va llegando (-1 = esa copia se rompió: se espera un trozo 0). */
    private static final java.util.HashMap<String, Integer> expect = new java.util.HashMap<>();

    /**
     * Un trozo que llegó, escrito en target. DONE cuando el archivo quedó completo y entero; BROKEN si faltó o se
     * desordenó un trozo (no se reemplaza el archivo bueno que hubiera: hay que pedirlo de nuevo); WAIT si faltan.
     */
    static int receive(File target, JSONObject m) {
        int i = m.optInt("i"), n = m.optInt("n");
        long len = m.optLong("len", -1);
        String key = target.getPath();
        File part = new File(key + ".part");
        Integer want = expect.get(key);
        if (i == 0) want = 0;
        if (want == null || want != i) { // trozo fuera de orden: esta copia no sirve
            expect.put(key, -1);
            if (i == n - 1) { expect.remove(key); //noinspection ResultOfMethodCallIgnored
                part.delete(); return BROKEN; }
            return WAIT;
        }
        //noinspection ResultOfMethodCallIgnored
        target.getParentFile().mkdirs();
        try (OutputStream out = new FileOutputStream(part, i > 0)) {
            out.write(Base64.decode(m.optString("d"), Base64.NO_WRAP));
        } catch (Exception e) {
            expect.put(key, -1);
            if (i == n - 1) { expect.remove(key); return BROKEN; }
            return WAIT;
        }
        if (i < n - 1) { expect.put(key, i + 1); return WAIT; }
        expect.remove(key);
        if (len >= 0 && part.length() != len) { //noinspection ResultOfMethodCallIgnored
            part.delete(); return BROKEN; }
        //noinspection ResultOfMethodCallIgnored
        target.delete();
        return Files.replace(part, target) ? DONE : BROKEN;
    }

    static boolean safeId(String id) { return id != null && id.matches("[a-z0-9]{1,24}"); }
}
