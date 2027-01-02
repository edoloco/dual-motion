package cl.dualmotion;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Formato propio .dmo (el equivalente al .fla): un ZIP con
 *   documento.json — el documento completo (capas, claves, formas, interpolaciones)
 *   dmo.txt        — marca de formato y versión
 *   sonidos/id.ext — los archivos de sonido de la biblioteca (tal como se importaron)
 *   imagenes/id.png|jpg — las imágenes importadas
 * Más adelante irán aquí los bitmaps (PNG).
 * Se guarda y se abre con el selector de archivos de Android (el usuario elige la carpeta).
 */
final class Files {
    private Files() { }

    static final int REQ_SAVE = 41, REQ_OPEN = 42;

    /** Guardados que están escribiendo un archivo ahora (en el PC, el programa no se cierra hasta que terminen). */
    private static final java.util.concurrent.atomic.AtomicInteger writing = new java.util.concurrent.atomic.AtomicInteger();

    /** Espera (hasta ms) a que terminen los guardados en curso. true si ya no queda ninguno. */
    static boolean awaitWrites(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (writing.get() > 0 && System.currentTimeMillis() < end) {
            try { Thread.sleep(50); } catch (InterruptedException e) { break; }
        }
        return writing.get() == 0;
    }

    /** Corre un guardado en otro hilo, contado (se cuenta YA, antes de que el hilo arranque). */
    private static void writer(Runnable r) {
        writing.incrementAndGet();
        new Thread(() -> { try { r.run(); } finally { writing.decrementAndGet(); } }, "dm-guardar").start();
    }
    static final String DOC_ENTRY = "documento.json", MARK_ENTRY = "dmo.txt";

    /** Guardar (en el mismo archivo si ya tiene uno) o Guardar como… */
    static void save(MotionActivity a, boolean as) {
        String uri = a.prefs().getString("docUri", null);
        if (!as && uri != null) { // si falla, ofrece "Guardar como"
            a.withScenes(a.allSceneIds(), false, () -> write(a, Uri.parse(uri), true));
            return;
        }
        saveAs(a);
    }

    private static void saveAs(MotionActivity a) {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/octet-stream");
        String name = a.prefs().getString("docName", "Animación.dmo");
        if (!name.endsWith(".dmo")) name = "Animación.dmo";
        i.putExtra(Intent.EXTRA_TITLE, name);
        try { a.startActivityForResult(i, REQ_SAVE); }
        catch (Exception e) { a.saveFinished(false); Ui.toast(a, "Este teléfono no tiene selector de archivos"); }
    }

    static void open(MotionActivity a) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { a.startActivityForResult(i, REQ_OPEN); }
        catch (Exception e) { Ui.toast(a, "Este teléfono no tiene selector de archivos"); }
    }

    static final int REQ_AUDIO = 43, REQ_IMAGE = 44, REQ_PROJECT = 45;

    /** Mesa del PC: elegir un .dmo de la memoria del teléfono para mandarlo al PC. */
    static void pickProject(MotionActivity a) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { a.startActivityForResult(i, REQ_PROJECT); }
        catch (Exception e) { Ui.toast(a, "Este teléfono no tiene selector de archivos"); }
    }

    /** Elegir una imagen (PNG, JPG, WebP…). */
    static void pickImage(MotionActivity a) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try { a.startActivityForResult(i, REQ_IMAGE); }
        catch (Exception e) { Ui.toast(a, "Este teléfono no tiene selector de archivos"); }
    }

    /** Elegir un archivo de sonido (mp3, m4a, wav, ogg…). */
    static void pickAudio(MotionActivity a) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("audio/*");
        try { a.startActivityForResult(i, REQ_AUDIO); }
        catch (Exception e) { Ui.toast(a, "Este teléfono no tiene selector de archivos"); }
    }

    static void onResult(MotionActivity a, int req, int res, Intent data) {
        if (req == REQ_IMAGE) {
            if (res == Activity.RESULT_OK && data != null && data.getData() != null) a.importImage(data.getData());
            return;
        }
        if (req == REQ_AUDIO) {
            if (res == Activity.RESULT_OK && data != null && data.getData() != null) a.importSound(data.getData());
            return;
        }
        if (req == REQ_PROJECT) {
            if (res != Activity.RESULT_OK || data == null || data.getData() == null) return;
            try { // para poder sincronizarlo después
                a.getContentResolver().takePersistableUriPermission(data.getData(),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) { }
            a.sendPickedToPc(data.getData());
            return;
        }
        if (req != REQ_SAVE && req != REQ_OPEN) return;
        if (req == REQ_SAVE && (res != Activity.RESULT_OK || data == null || data.getData() == null)) a.saveFinished(false);
        if (res != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        try {
            a.getContentResolver().takePersistableUriPermission(u,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception ignored) { }
        if (req == REQ_SAVE) {
            a.withScenes(a.allSceneIds(), false, () -> write(a, u, false));
        } else {
            Ui.toast(a, "Abriendo…");
            Notice.begin("abrir", "Abriendo " + displayName(a, u) + "…");
            final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            final Context app = a.getApplicationContext();
            new Thread(() -> { // se lee en otro hilo y de corrido: un archivo grande no congela ni llena la memoria
                Opened d = read(app, u);
                main.post(() -> {
                    Notice.end("abrir", null);
                    if (a.isFinishing()) return;
                    if (d == null) { openFailed(a, u); return; }
                    a.loadOpened(d); // antes de remember: la copia de lo anterior lleva SU nombre, no el del nuevo
                    remember(a, u);
                    a.savedToFile(); // recién abierto: igual al archivo
                    Ui.toast(a, "Abierto: " + a.prefs().getString("docName", ""));
                });
            }, "dm-abrir").start();
        }
    }

    private static void remember(MotionActivity a, Uri u) {
        a.prefs().edit().putString("docUri", u.toString()).putString("docName", displayName(a, u)).apply();
    }

    /**
     * Escribe el documento en el archivo, en otro hilo (un documento grande tarda: la pantalla no se congela).
     * quiet: si falla no avisa y ofrece "Guardar como".
     */
    private static void write(MotionActivity a, Uri u, boolean quiet) {
        final DocIO.Capture cap = DocIO.capture(a.doc(), null);
        final java.util.List<String[]> parts = parts(a);
        final String movie = a.movieForSave();
        final Context app = a.getApplicationContext();
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        final long seq = a.fileSeq();
        Notice.begin("guardar", "Guardando " + displayName(a, u) + "…");
        writer(() -> {
            boolean ok;
            try { zip(app, u, cap, parts, movie); ok = true; } catch (Throwable e) { ok = false; }
            final boolean r = ok;
            main.post(() -> {
                Notice.end("guardar", r ? "Guardado: " + displayName(a, u) : null);
                if (r) {
                    Notice.problem("archivo", null);
                    remember(a, u);
                    if (seq == a.fileSeq()) a.savedToFile();
                    Ui.toast(a, "Guardado: " + a.prefs().getString("docName", ""));
                    a.saveFinished(true);
                } else if (quiet) saveAs(a);
                else { a.saveFinished(false); Ui.toast(a, "No se pudo guardar"); }
            });
        });
    }

    /**
     * Guardado automático en el mismo .dmo: el documento se toma aquí (rápido) y el archivo se escribe en otro
     * hilo, sin avisos. done(true) si quedó guardado.
     */
    static void autoWrite(MotionActivity a, java.util.function.Consumer<Boolean> done) {
        String uri = a.prefs().getString("docUri", null);
        if (uri == null) { done.accept(false); return; }
        if (!a.missingScenes(a.allSceneIds()).isEmpty()) { // faltan copias de escenas: se piden y se guarda después
            a.withScenes(a.allSceneIds(), true, () -> { });
            done.accept(false);
            return;
        }
        final DocIO.Capture json = DocIO.capture(a.doc(), null);
        final java.util.List<String[]> parts = parts(a);
        final String movie = a.movieForSave();
        final Context app = a.getApplicationContext();
        final Uri u = Uri.parse(uri);
        final String name = displayName(a, u);
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        Notice.begin("guardar", "Guardando " + name + "…");
        writer(() -> {
            boolean ok;
            try { zip(app, u, json, parts, movie); ok = true; } catch (Throwable e) { ok = false; }
            final boolean r = ok;
            main.post(() -> {
                Notice.end("guardar", r ? "Guardado: " + name : null);
                Notice.problem("archivo", r ? null : "No se pudo guardar en " + name + ": usa Guardar como…");
                done.accept(r);
            });
        });
    }

    /** Archivos que van dentro del .dmo: {nombre en el zip, ruta}. */
    private static java.util.List<String[]> parts(MotionActivity a) {
        java.util.ArrayList<String[]> l = new java.util.ArrayList<>();
        for (MDoc.Sound snd : a.doc().sounds) {
            java.io.File f = Sounds.file(a, snd.id, snd.ext);
            if (f.isFile()) l.add(new String[]{"sonidos/" + snd.id + "." + snd.ext, f.getPath()});
        }
        for (MDoc.Image im : a.doc().images) {
            java.io.File f = Images.file(a, im.id, im.ext);
            if (f.isFile()) l.add(new String[]{"imagenes/" + im.id + "." + im.ext, f.getPath()});
        }
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (MDoc.Sound snd : a.doc().sounds) seen.add(snd.id);
        for (MDoc.Sound snd : a.movie.trackSounds()) { // la música de las pistas
            java.io.File f = Sounds.file(a, snd.id, snd.ext);
            if (seen.add(snd.id) && f.isFile()) l.add(new String[]{"sonidos/" + snd.id + "." + snd.ext, f.getPath()});
        }
        for (Movie.Scene s : a.movie.scenes) { // las otras escenas (la actual va en documento.json)
            java.io.File t = a.thumbSrcFile(s.id);
            if (t.isFile()) l.add(new String[]{"escenas/" + s.id + ".jpg", t.getPath()});
            if (s.id.equals(a.movie.cur)) continue;
            java.io.File f = a.sceneSrcFile(s.id);
            if (f.isFile()) l.add(new String[]{"escenas/" + s.id + ".json", f.getPath()});
        }
        return l;
    }

    /** Uno a la vez (el guardado automático y el de la mano no se pisan). */
    private static synchronized void zip(Context c, Uri u, DocIO.Capture cap, java.util.List<String[]> parts, String movie) throws Exception {
        // un archivo común (el PC, o un proyecto en las carpetas de la app): se escribe aparte y recién al final
        // reemplaza al de verdad. Si algo corta el guardado (cerrar, un corte de luz), queda el anterior entero.
        java.io.File target = fileOf(u);
        if (target != null) {
            java.io.File tmp = new java.io.File(target.getPath() + ".guardando");
            try {
                zipTo(new java.io.FileOutputStream(tmp), cap, parts, movie);
                if (!replace(tmp, target)) throw new java.io.IOException("no se pudo reemplazar " + target.getName());
            } finally {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
            return;
        }
        // un archivo del selector de Android no se puede reemplazar de una: abrirlo para escribir ya lo vacía
        deliver(c, u, o -> zipTo(o, cap, parts, movie));
    }

    // ---------------------------------------------------------------- guardar sin que un corte deje el archivo a medias
    private interface Fill { void to(OutputStream o) throws Exception; }

    /** Solo para pruebas: en el PC, tratar los archivos como los del selector de Android. */
    static boolean likePhone;

    /** El archivo común de u, o null si es del selector de Android (content:). */
    private static java.io.File fileOf(Uri u) {
        return !likePhone && "file".equals(u.getScheme()) && u.getPath() != null ? new java.io.File(u.getPath()) : null;
    }

    private static java.io.File stashDir(Context c) { return new java.io.File(c.getFilesDir(), "guardando"); }

    /**
     * Escribe en u pasando por una copia entera dentro de la app (files/guardando: "x.dmo" y "x.uri", a dónde va). Si
     * Android cierra la app mientras tanto (al actualizarla, por ejemplo), o falló la copia (el archivo viejo sigue
     * entero) o falló el traspaso, y finishSaves lo termina al volver a abrir. Siempre con el candado de Files.
     */
    private static void deliver(Context c, Uri u, Fill fill) throws Exception {
        java.io.File dir = stashDir(c);
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        String id = Integer.toHexString(u.toString().hashCode());
        java.io.File tmp = new java.io.File(dir, id + ".tmp"), full = new java.io.File(dir, id + ".dmo"), to = new java.io.File(dir, id + ".uri");
        try {
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(tmp)) {
                fill.to(new java.io.FilterOutputStream(o) { // el zip la cierra, pero falta pasarla al disco de verdad
                    @Override public void write(byte[] b, int off, int len) throws java.io.IOException { out.write(b, off, len); }
                    @Override public void close() { }
                });
                o.getFD().sync();
            }
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(to)) {
                o.write(u.toString().getBytes(StandardCharsets.UTF_8));
                o.getFD().sync();
            }
            if (!replace(tmp, full)) throw new java.io.IOException("no se pudo guardar la copia");
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
        transfer(c, full, u);
        //noinspection ResultOfMethodCallIgnored
        full.delete();
        //noinspection ResultOfMethodCallIgnored
        to.delete();
    }

    /** La copia entera al archivo de verdad. */
    private static void transfer(Context c, java.io.File full, Uri u) throws Exception {
        OutputStream os;
        try { os = c.getContentResolver().openOutputStream(u, "wt"); }
        catch (Exception e) { os = c.getContentResolver().openOutputStream(u, "w"); }
        if (os == null) throw new java.io.IOException("sin salida");
        try (OutputStream o = os; InputStream in = new java.io.FileInputStream(full)) { pour(in, o); }
    }

    private static void pour(InputStream in, OutputStream o) throws java.io.IOException {
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
    }

    /**
     * Al abrir la app: termina los guardados que quedaron a medio pasar. Si el archivo ya no se puede escribir, la
     * copia queda en Recuperar trabajo.
     */
    static void finishSaves(Context c) {
        writer(() -> { synchronized (Files.class) {
            java.io.File[] fs = stashDir(c).listFiles();
            if (fs != null) for (java.io.File full : fs) {
                if (full.getName().endsWith(".tmp")) { //noinspection ResultOfMethodCallIgnored
                    full.delete(); continue; }
                if (!full.getName().endsWith(".dmo")) continue;
                java.io.File to = new java.io.File(full.getPath().substring(0, full.getPath().length() - 4) + ".uri");
                Uri u = null;
                try {
                    u = Uri.parse(new String(java.nio.file.Files.readAllBytes(to.toPath()), StandardCharsets.UTF_8));
                    transfer(c, full, u);
                    //noinspection ResultOfMethodCallIgnored
                    full.delete();
                } catch (Throwable e) {
                    String n = "Sin guardar";
                    try { if (u != null) n = PcSync.baseName(displayName(c, u)); } catch (Throwable ignored) { }
                    String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss", java.util.Locale.US).format(new java.util.Date(full.lastModified()));
                    //noinspection ResultOfMethodCallIgnored
                    recoverDir(c).mkdirs();
                    if (!replace(full, new java.io.File(recoverDir(c), stamp + " - " + n + ".dmo"))) continue;
                }
                //noinspection ResultOfMethodCallIgnored
                to.delete();
            }
        } });
    }

    /**
     * tmp pasa a ser target, de una (si se puede) o borrando el viejo y renombrando. Usar SIEMPRE esto y no
     * File.renameTo: en Windows renameTo puede fallar (sin aviso) si target ya existe.
     */
    static boolean replace(java.io.File tmp, java.io.File target) {
        try {
            java.nio.file.Files.move(tmp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (Throwable ignored) { }
        for (int i = 0; i < 5; i++) { // en Windows el antivirus puede tener tomado el archivo un momento
            try {
                java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return true;
            } catch (Throwable ignored) { }
            if (!tmp.isFile()) return false;
            try { Thread.sleep(40); } catch (InterruptedException e) { break; }
        }
        // rutas que la API nueva no acepta (letras que el sistema no sabe escribir): a la antigua
        if (tmp.renameTo(target)) return true;
        //noinspection ResultOfMethodCallIgnored
        target.delete();
        return tmp.renameTo(target);
    }

    private static void zipTo(OutputStream os, DocIO.Capture cap, java.util.List<String[]> parts, String movie) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(new java.io.BufferedOutputStream(os, 1 << 16))) {
            z.putNextEntry(new ZipEntry(MARK_ENTRY));
            z.write("DUAL Motion\nformato 1\n".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry(DOC_ENTRY));
            java.io.Writer w = new java.io.BufferedWriter(new java.io.OutputStreamWriter(z, StandardCharsets.UTF_8), 1 << 16);
            cap.writeTo(w); // de corrido, sin armar el texto entero
            w.flush();
            z.closeEntry();
            if (movie != null) { // las escenas y su orden (la película)
                z.putNextEntry(new ZipEntry("pelicula.json"));
                z.write(movie.getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
            byte[] buf = new byte[65536];
            for (String[] p : parts) {
                z.putNextEntry(new ZipEntry(p[0]));
                try (InputStream in = new java.io.FileInputStream(p[1])) {
                    int n;
                    while ((n = in.read(buf)) > 0) z.write(buf, 0, n);
                }
                z.closeEntry();
            }
        }
    }

    // ---------------------------------------------------------------- para mandar y sincronizar con el PC
    /** Escribe el proyecto entero en u (otro hilo) y avisa done(true/false) en la pantalla, sin mensajes. */
    static void writeFile(MotionActivity a, Uri u, java.util.function.Consumer<Boolean> done) {
        a.withScenes(a.allSceneIds(), false, () -> {
            final DocIO.Capture cap = DocIO.capture(a.doc(), null);
            final java.util.List<String[]> parts = parts(a);
            final String movie = a.movieForSave();
            final Context app = a.getApplicationContext();
            final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            final long seq = a.fileSeq();
            final boolean own = u.toString().equals(a.prefs().getString("docUri", null));
            writer(() -> {
                boolean ok;
                try { zip(app, u, cap, parts, movie); ok = true; } catch (Throwable e) { ok = false; }
                final boolean r = ok;
                main.post(() -> {
                    if (r && own && seq == a.fileSeq()) a.savedToFile();
                    done.accept(r);
                });
            });
        });
    }

    /**
     * Huella del CONTENIDO de un .dmo (cada parte por nombre y bytes, en orden; sin las fechas del zip). Volver a
     * guardar lo mismo da la misma huella: así se sabe si un lado cambió desde la última sincronización.
     * Como read: espera el guardado en curso y reintenta. Si no se puede, null y el motivo en lastError.
     */
    static String contentHash(Context c, Uri u) {
        for (int t = 0; t < 3; t++) {
            if (t > 0) try { Thread.sleep(400); } catch (InterruptedException e) { break; }
            String h;
            synchronized (Files.class) { h = hashOnce(c, u); }
            if (h != null) { lastError = null; return h; }
        }
        return null;
    }

    private static String hashOnce(Context c, Uri u) {
        try (InputStream raw = c.getContentResolver().openInputStream(u)) {
            if (raw == null) { lastError = "el teléfono no entregó el archivo"; return null; }
            java.util.TreeMap<String, byte[]> parts = new java.util.TreeMap<>();
            try (ZipInputStream z = new ZipInputStream(new java.io.BufferedInputStream(raw, 1 << 16))) {
                ZipEntry e;
                byte[] buf = new byte[1 << 16];
                while ((e = z.getNextEntry()) != null) {
                    java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
                    int n;
                    while ((n = z.read(buf)) > 0) md.update(buf, 0, n);
                    parts.put(e.getName(), md.digest());
                }
            }
            if (parts.isEmpty()) { lastError = "está vacío o no es un proyecto de DUAL Motion"; return null; }
            java.security.MessageDigest all = java.security.MessageDigest.getInstance("SHA-1");
            for (java.util.Map.Entry<String, byte[]> e : parts.entrySet()) {
                all.update(e.getKey().getBytes(StandardCharsets.UTF_8));
                all.update(e.getValue());
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : all.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (SecurityException e) {
            lastError = "el teléfono ya no da permiso para abrir ese archivo";
        } catch (java.io.FileNotFoundException e) {
            lastError = "el archivo ya no está donde estaba";
        } catch (java.io.EOFException | java.util.zip.ZipException e) {
            lastError = "el archivo está cortado o dañado";
        } catch (Throwable e) { lastError = e.toString(); }
        return null;
    }

    /** Copia un archivo a u (reemplaza lo que había), sin dejarlo a medias si algo lo corta. */
    static boolean copyToUri(Context c, java.io.File from, Uri u) {
        java.io.File target = fileOf(u);
        synchronized (Files.class) {
            if (target == null) {
                try { deliver(c, u, o -> { try (InputStream in = new java.io.FileInputStream(from)) { pour(in, o); } }); return true; }
                catch (Exception e) { return false; }
            }
            java.io.File tmp = new java.io.File(target.getPath() + ".guardando");
            try {
                try (InputStream in = new java.io.FileInputStream(from); OutputStream o = new java.io.FileOutputStream(tmp)) { pour(in, o); }
                return replace(tmp, target);
            } catch (Exception e) { return false; }
            finally { //noinspection ResultOfMethodCallIgnored
                tmp.delete(); }
        }
    }

    /** Abre un .dmo (otro hilo) y lo deja como el archivo actual; after(true) si quedó abierto. */
    static void openUri(MotionActivity a, Uri u, java.util.function.Consumer<Boolean> after) {
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            Opened d = read(app, u);
            main.post(() -> {
                if (a.isFinishing()) return;
                if (d == null) { after.accept(false); return; }
                a.loadOpened(d);
                remember(a, u);
                a.savedToFile(); // recién abierto: igual al archivo
                after.accept(true);
            });
        }, "dm-abrir").start();
    }

    /** Lee un .dmo (o un JSON suelto, por si acaso); los sonidos que trae quedan en la carpeta de sonidos. */
    /** Lo que trae un .dmo: la escena actual, el índice de la película (o null si es de antes) y la carpeta donde
     *  quedaron los archivos de las otras escenas. */
    static final class Opened {
        MDoc doc;
        JSONObject movie;
        java.io.File dir;
    }

    // ---------------------------------------------------------------- trabajo recuperable
    /** Donde quedan las copias de lo que estaba abierto antes de reemplazarlo (abrir otro, nuevo, del teléfono). */
    static java.io.File recoverDir(Context c) { return new java.io.File(c.getFilesDir(), "Recuperados"); }

    private static final int KEEP = 40;

    /**
     * Antes de reemplazar lo abierto: una copia completa en Recuperados (si hay algo hecho). Se escribe YA, en
     * este hilo: lo que viene después borra las escenas de la película actual.
     */
    static void backupNow(MotionActivity a, String why) {
        try {
            if (!a.hasContent()) return;
            java.io.File dir = recoverDir(a);
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            String base = a.prefs().getString("docName", null);
            base = base == null ? "Sin guardar" : base.replaceAll("(?i)\\.dmo$", "");
            base = base.replaceAll("[\\\\/:*?\"<>|]", "-");
            String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss", java.util.Locale.US).format(new java.util.Date());
            java.io.File f = new java.io.File(dir, stamp + " - " + base + ".dmo");
            java.io.File tmp = new java.io.File(dir, stamp + ".guardando");
            synchronized (Files.class) {
                zipTo(new java.io.FileOutputStream(tmp), DocIO.capture(a.doc(), null), parts(a), a.movieForSave());
                if (!replace(tmp, f)) throw new java.io.IOException("sin renombrar");
            }
            // las más viejas se van (quedan las últimas KEEP)
            java.io.File[] all = dir.listFiles((d, n) -> n.endsWith(".dmo"));
            if (all != null && all.length > KEEP) {
                java.util.Arrays.sort(all, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
                for (int i = 0; i < all.length - KEEP; i++) //noinspection ResultOfMethodCallIgnored
                    all[i].delete();
            }
        } catch (Throwable ignored) { }
    }

    /** ☰ › Recuperar trabajo: las copias guardadas, de la más nueva a la más vieja; tocar una la abre. */
    static void recoverDialog(MotionActivity a) {
        java.io.File[] all = recoverDir(a).listFiles((d, n) -> n.endsWith(".dmo"));
        if (all == null || all.length == 0) {
            new android.app.AlertDialog.Builder(a, Theme.dialog())
                    .setTitle("Recuperar trabajo")
                    .setMessage("No hay copias todavía. Cada vez que abres otro archivo, empiezas uno nuevo o llega un "
                            + "proyecto del teléfono, lo que tenías abierto queda aquí, aunque no lo hayas guardado.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        java.util.Arrays.sort(all, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
        final java.io.File[] fs = all;
        String[] names = new String[fs.length];
        final String[] bases = new String[fs.length];
        for (int i = 0; i < fs.length; i++) {
            String n = fs[i].getName().replaceAll("\\.dmo$", "");
            // "2026-12-31 13.05.10 - nombre" → "31-12 13:05  ·  nombre"
            int cut = n.indexOf(" - ");
            bases[i] = cut > 0 ? n.substring(cut + 3) : n;
            names[i] = n.length() >= 19 && n.charAt(4) == '-'
                    ? n.substring(8, 10) + "-" + n.substring(5, 7) + " " + n.substring(11, 13) + ":" + n.substring(14, 16) + "  ·  " + bases[i]
                    : n;
        }
        new android.app.AlertDialog.Builder(a, Theme.dialog())
                .setTitle("Recuperar trabajo (lo que estaba abierto)")
                .setItems(names, (d, w) -> {
                    final java.io.File f = fs[w];
                    Ui.toast(a, "Abriendo la copia…");
                    // se abre como algo nuevo, sin archivo: así no pisa nada; después se guarda con ☰ › Guardar como
                    openUri(a, Uri.fromFile(f), ok -> {
                        if (!ok) { openFailed(a, Uri.fromFile(f)); return; }
                        a.prefs().edit().remove("docUri").putString("docName", bases[w] + " (recuperado).dmo").apply();
                        a.markDirtyAfterRecover();
                        Ui.toast(a, "Recuperado. Guárdalo con " + MotionActivity.where("Archivo", "Guardar como…"));
                    });
                })
                .setNegativeButton("Cerrar", null).show();
    }

    /** Por qué falló la última lectura (para mostrarlo y poder copiarlo). */
    static volatile String lastError;

    /**
     * Lee un .dmo. Espera a que termine un guardado que esté escribiendo ese archivo (el mismo candado que zip:
     * antes, abrir el archivo que se estaba guardando lo leía a medias) y, si falla, reintenta un par de veces
     * (en Windows un archivo recién escrito puede quedar tomado un momento, por ejemplo por el antivirus).
     */
    static Opened read(Context a, Uri u) {
        lastError = null;
        for (int t = 0; t < 3; t++) {
            Opened o;
            synchronized (Files.class) { o = readOnce(a, u); }
            if (o != null) { lastError = null; return o; }
            try { Thread.sleep(400); } catch (InterruptedException e) { break; }
        }
        return null;
    }

    private static Opened readOnce(Context a, Uri u) {
        try (InputStream raw = a.getContentResolver().openInputStream(u)) {
            if (raw == null) { lastError = "no se pudo abrir el archivo para leerlo"; return null; }
            // se lee de corrido (sin cargar el archivo entero): un .dmo con sonidos largos puede pesar mucho
            java.io.BufferedInputStream in = new java.io.BufferedInputStream(raw, 1 << 16);
            in.mark(4);
            int first = in.read();
            in.reset();
            Opened o = new Opened();
            o.dir = new java.io.File(a.getCacheDir(), "abrir");
            java.io.File[] old = o.dir.listFiles();
            if (old != null) for (java.io.File f : old) //noinspection ResultOfMethodCallIgnored
                f.delete();
            //noinspection ResultOfMethodCallIgnored
            o.dir.mkdirs();
            if (first == '{') { o.doc = parse(in); return o; }
            MDoc doc = null;
            try (ZipInputStream z = new ZipInputStream(in)) {
                ZipEntry e;
                while ((e = z.getNextEntry()) != null) {
                    String nm = e.getName();
                    if (DOC_ENTRY.equals(nm)) {
                        doc = parse(new java.io.FilterInputStream(z) { @Override public void close() { } });
                    } else if ("pelicula.json".equals(nm)) {
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = z.read(buf)) > 0) bo.write(buf, 0, n);
                        o.movie = new JSONObject(bo.toString("UTF-8"));
                    } else if (nm.startsWith("escenas/") && nm.substring(8).matches("[a-z0-9]{1,24}\\.(json|jpg)")) {
                        copyTo(z, new java.io.File(o.dir, nm.substring(8)));
                    } else if (nm.startsWith("imagenes/") && nm.substring(9).matches("[a-z0-9]+\\.(png|jpg)")) {
                        java.io.File f = new java.io.File(Images.dir(a), nm.substring(9));
                        if (!f.isFile()) copyTo(z, f);
                    } else if (nm.startsWith("sonidos/") && nm.substring(8).matches("[a-z0-9]+\\.[a-z0-9]{1,5}")) {
                        java.io.File f = new java.io.File(Sounds.dir(a), nm.substring(8));
                        if (!f.isFile()) copyTo(z, f);
                    }
                }
            }
            if (doc == null) { lastError = "el archivo no trae documento.json (¿es un .dmo de DUAL Motion?)"; return null; }
            o.doc = doc;
            return o;
        } catch (Throwable e) {
            StringBuilder sb = new StringBuilder(e.toString());
            StackTraceElement[] st = e.getStackTrace();
            for (int i = 0; i < Math.min(6, st.length); i++) sb.append("\n  en ").append(st[i]);
            lastError = sb.toString();
        }
        return null;
    }

    /** Aviso de que no se pudo abrir, con el motivo y un botón para copiarlo. */
    static void openFailed(MotionActivity a, Uri u) {
        final String why = lastError == null ? "motivo desconocido" : lastError;
        final String name = displayName(a, u);
        new android.app.AlertDialog.Builder(a, Theme.dialog())
                .setTitle("No se pudo abrir " + name)
                .setMessage("Motivo: " + why + "\n\nPuede haber una copia en "
                        + MotionActivity.where("Archivo", "Recuperar trabajo sin guardar") + ".\n\nSi el archivo es de DUAL Motion, copia este detalle y mándalo junto con el archivo.")
                .setPositiveButton("OK", null)
                .setNegativeButton("Ver copias", (d, w) -> recoverDialog(a))
                .setNeutralButton("Copiar detalle", (d, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("DUAL Motion", "Abrir " + name + ": " + why));
                    Ui.toast(a, "Detalle copiado");
                }).show();
    }

    private static MDoc parse(InputStream in) throws Exception {
        MDoc d = new MDoc();
        d.loadStream(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
        return d;
    }

    private static void copyTo(InputStream in, java.io.File f) throws java.io.IOException {
        java.io.File tmp = new java.io.File(f.getPath() + ".tmp");
        try (OutputStream o = new java.io.FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        }
        //noinspection ResultOfMethodCallIgnored
        if (!replace(tmp, f)) throw new java.io.IOException("no se pudo guardar " + f.getName());
    }

    static String displayName(Context a, Uri u) {
        try (Cursor c = a.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String s = c.getString(0);
                if (s != null) return s;
            }
        } catch (Exception ignored) { }
        String s = u.getLastPathSegment();
        return s == null ? "Animación.dmo" : s;
    }
}
