package cl.dualmotion;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.media.Ffmpeg;
import android.net.Uri;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Escritorio: exportar la película a MP4 (H.264 + AAC) con ffmpeg. Cada fotograma se dibuja con el mismo render
 * que en el teléfono y pasa por una tubería a ffmpeg; el sonido (la mezcla de las capas y pistas) va en un WAV.
 * El archivo queda en Videos › DUAL Motion; los PNG en Imágenes › DUAL Motion.
 */
final class Export {
    private Export() { }

    interface Listener {
        void progress(int done, int total);
        void finished(Uri uri, String error);
        default void step(String what, long n, long total) { }
    }

    private static void step(Listener l, String what) { if (l != null) l.step(what, 0, 0); }

    static volatile boolean cancel;

    static final class Src {
        File file;
        int frames, fps, w, h;
        String name = "";
    }

    static File folder(String kind) {
        File home = new File(System.getProperty("user.home"));
        File base = new File(home, kind.equals("video") ? "Videos" : "Pictures");
        if (!base.isDirectory()) base = new File(home, kind.equals("video") ? "Vídeos" : "Imágenes");
        if (!base.isDirectory()) base = home;
        File d = new File(base, "DUAL Motion");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    private static File unique(File dir, String name, String ext) {
        String safe = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        File f = new File(dir, safe + "." + ext);
        for (int i = 2; f.exists(); i++) f = new File(dir, safe + " (" + i + ")." + ext);
        return f;
    }

    static void start(final Context c, MDoc src, final String name, final Listener l) {
        final Movie m = new Movie();
        Movie.Scene sc = new Movie.Scene();
        sc.id = "x";
        Movie.fill(sc, src);
        m.scenes.add(sc); m.order.add("x"); m.cur = "x";
        startMovie(c, m, src, null, name, l);
    }

    static void startMovie(final Context c, final Movie m, MDoc live, java.util.Map<String, File> files,
                           final String name, final Listener l) {
        cancel = false;
        Images.init(c);
        final File liveFile = new File(c.getCacheDir(), "exportar-escena.json");
        final DocIO.Capture cap = live == null ? null : DocIO.capture(live, null);
        if (live != null) { Movie.Scene cs = m.current(); if (cs != null) Movie.fill(cs, live); }
        final ArrayList<Src> srcs = new ArrayList<>();
        for (String id : m.order) {
            Movie.Scene s = m.scene(id);
            if (s == null) continue;
            Src x = new Src();
            x.file = id.equals(m.cur) || files == null ? liveFile : files.get(id);
            x.frames = s.frames; x.fps = s.fps; x.w = s.w; x.h = s.h; x.name = s.name;
            if (x.file != null) srcs.add(x);
        }
        new Thread(() -> {
            File wav = new File(c.getCacheDir(), "exportar.wav");
            File out = unique(folder("video"), name, "mp4");
            try {
                step(l, "Guardando una copia de la escena abierta…");
                if (cap != null) try (java.io.Writer w = new java.io.BufferedWriter(new java.io.OutputStreamWriter(
                        new FileOutputStream(liveFile), java.nio.charset.StandardCharsets.UTF_8), 1 << 16)) {
                    cap.writeTo(w);
                }
                if (srcs.isEmpty()) throw new Exception("La película no tiene escenas");
                step(l, "Leyendo los sonidos y la música (con audios largos tarda)…");
                Sounds.Plan p = Movie.plan(c, m, true);
                encode(srcs, p, wav, out, l);
                if (cancel) throw new Exception("Cancelado");
                l.finished(Uri.fromFile(out), null);
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                out.delete();
                l.finished(null, e.getMessage() != null ? e.getMessage() : "error al codificar");
            } catch (OutOfMemoryError e) {
                //noinspection ResultOfMethodCallIgnored
                out.delete();
                l.finished(null, "falta memoria (divide la escena más pesada)");
            } finally {
                //noinspection ResultOfMethodCallIgnored
                wav.delete();
                //noinspection ResultOfMethodCallIgnored
                liveFile.delete();
            }
        }, "dm-exportar").start();
    }

    /** La mezcla de sonido completa a un WAV (estéreo 16 bits 44,1 kHz), por partes. */
    private static void writeWav(Sounds.Plan plan, long frames, File f, Listener l) throws Exception {
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(f), 1 << 16)) {
            long bytes = frames * 4;
            ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            h.put("RIFF".getBytes()).putInt((int) Math.min(0xFFFFFFFFL, 36 + bytes)).put("WAVE".getBytes());
            h.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 2).putInt(Sounds.RATE)
                    .putInt(Sounds.RATE * 4).putShort((short) 4).putShort((short) 16);
            h.put("data".getBytes()).putInt((int) Math.min(0xFFFFFFFFL, bytes));
            o.write(h.array());
            int chunk = 8192;
            short[] buf = new short[chunk * 2];
            ByteBuffer bb = ByteBuffer.allocate(chunk * 4).order(ByteOrder.LITTLE_ENDIAN);
            long shown = 0;
            for (long pos = 0; pos < frames && !cancel; pos += chunk) {
                int n = (int) Math.min(chunk, frames - pos);
                Sounds.mix(plan, pos, buf, n);
                bb.clear();
                for (int i = 0; i < n * 2; i++) bb.putShort(buf[i]);
                o.write(bb.array(), 0, n * 4);
                long now = System.currentTimeMillis();
                if (l != null && now - shown > 400) { shown = now; l.step("Mezclando el sonido", pos, frames); }
            }
        }
    }

    private static void encode(List<Src> srcs, Sounds.Plan plan, File wav, File out, Listener l) throws Exception {
        Src s0 = srcs.get(0);
        float sc = Math.min(1f, 1920f / Math.max(s0.w, s0.h));
        int W = Math.max(16, Math.round(s0.w * sc / 2) * 2), H = Math.max(16, Math.round(s0.h * sc / 2) * 2);
        int fps = 1;
        for (Src s : srcs) fps = Math.max(fps, s.fps);
        // a la frecuencia más alta: una escena más lenta repite fotogramas (dura lo mismo)
        int frames = 0;
        long durFrames = 0;
        for (Src s : srcs) { int k = Math.round(s.frames * fps / (float) s.fps); frames += k; durFrames += (long) s.frames * Sounds.RATE / s.fps; }
        boolean audio = !plan.isEmpty();
        if (audio) { step(l, "Mezclando el sonido…"); writeWav(plan, durFrames, wav, l); }
        if (cancel) throw new Exception("Cancelado");
        step(l, "Iniciando ffmpeg…");
        ArrayList<String> cmd = new ArrayList<>();
        cmd.add(Ffmpeg.find());
        cmd.add("-v"); cmd.add("error"); cmd.add("-y");
        cmd.add("-f"); cmd.add("rawvideo"); cmd.add("-pix_fmt"); cmd.add("bgra");
        cmd.add("-s"); cmd.add(W + "x" + H); cmd.add("-r"); cmd.add(String.valueOf(fps)); cmd.add("-i"); cmd.add("-");
        if (audio) { cmd.add("-i"); cmd.add(wav.getPath()); }
        cmd.add("-c:v"); cmd.add("libx264"); cmd.add("-preset"); cmd.add("veryfast"); cmd.add("-crf"); cmd.add("18");
        cmd.add("-pix_fmt"); cmd.add("yuv420p");
        if (audio) { cmd.add("-c:a"); cmd.add("aac"); cmd.add("-b:a"); cmd.add("192k"); }
        cmd.add("-movflags"); cmd.add("+faststart");
        cmd.add(out.getPath());
        Process proc;
        try { proc = new ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).start(); }
        catch (Exception e) { throw new Exception("no se encontró ffmpeg (debería venir junto al programa)"); }
        final StringBuilder err = new StringBuilder();
        Thread errT = new Thread(() -> {
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(proc.getErrorStream()))) {
                String line;
                while ((line = r.readLine()) != null) synchronized (err) { if (err.length() < 4000) err.append(line).append('\n'); }
            } catch (Exception ignored) { }
        }, "dm-ffmpeg-err");
        errT.start();
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        android.graphics.Paint white = new android.graphics.Paint();
        white.setColor(0xFFFFFFFF);
        android.graphics.RectF box = new android.graphics.RectF(0, 0, W, H);
        int[] px = ((java.awt.image.DataBufferInt) bmp.awt().getRaster().getDataBuffer()).getData();
        ByteBuffer bb = ByteBuffer.allocate(W * H * 4).order(ByteOrder.LITTLE_ENDIAN);
        try (OutputStream o = new BufferedOutputStream(proc.getOutputStream(), 1 << 20)) {
            int done = 0;
            for (Src s : srcs) {
                if (cancel) break;
                MDoc d = new MDoc();
                step(l, "Abriendo la escena \"" + s.name + "\"…");
                try (java.io.Reader r = new java.io.InputStreamReader(new java.io.FileInputStream(s.file),
                        java.nio.charset.StandardCharsets.UTF_8)) { d.loadStream(r); }
                catch (Exception e) { throw new Exception("la escena \"" + s.name + "\" no se pudo leer (" + e.getMessage() + ")"); }
                for (int i = 0; i < d.images.size() && !cancel; i++) {
                    if (l != null) l.step("Cargando las imágenes de \"" + s.name + "\"", i, d.images.size());
                    Images.getNow(d, d.images.get(i).id);
                }
                int n = Math.min(s.frames, d.length());
                int outN = Math.round(s.frames * fps / (float) s.fps);
                for (int k = 0; k < outN && !cancel; k++) {
                    int f = Math.min((int) ((long) k * s.fps / fps), Math.max(0, n - 1));
                    c.drawColor(0xFF000000);
                    Render.fitted(c, d, f, box, white);
                    bb.clear();
                    bb.asIntBuffer().put(px);
                    try { o.write(bb.array()); }
                    catch (java.io.IOException e) { throw new Exception("ffmpeg se detuvo: " + tail(err)); }
                    done++;
                    if (l != null && (done % 4 == 0 || done == frames)) l.progress(done, frames);
                }
            }
            if (cancel) { proc.destroy(); throw new Exception("Cancelado"); }
            step(l, "Terminando el video…");
        }
        int code = proc.waitFor();
        errT.join(2000);
        if (code != 0) throw new Exception("ffmpeg no pudo crear el video: " + tail(err));
    }

    private static String tail(StringBuilder b) {
        synchronized (b) {
            String s = b.toString().trim();
            int i = s.lastIndexOf('\n');
            return s.isEmpty() ? "sin detalle" : i >= 0 ? s.substring(i + 1) : s;
        }
    }

    // ---------------------------------------------------------------- un fotograma como imagen PNG
    interface PngDone { void done(Uri uri, String error); }

    static final int PNG_MAX = 4096;

    static int[] pngSize(MDoc d, float scale) {
        float s = Math.min(scale, Math.min(PNG_MAX / (float) Math.max(1, d.w), PNG_MAX / (float) Math.max(1, d.h)));
        return new int[]{Math.max(1, Math.round(d.w * s)), Math.max(1, Math.round(d.h * s))};
    }

    static void png(final Context c, final MDoc d, final int f, final float scale, final boolean transparent,
                    final String name, final PngDone done) {
        Images.init(c);
        final ArrayList<String> ids = new ArrayList<>();
        for (MDoc.Image im : d.images) ids.add(im.id);
        new Thread(() -> {
            for (String id : ids) { try { Images.getNow(d, id); } catch (Throwable ignored) { } }
            javax.swing.SwingUtilities.invokeLater(() -> {
                final Bitmap b;
                try {
                    int[] wh = pngSize(d, scale);
                    b = Bitmap.createBitmap(wh[0], wh[1], Bitmap.Config.ARGB_8888);
                    Canvas cv = new Canvas(b);
                    if (!transparent) cv.drawColor(0xFFFFFFFF);
                    cv.scale(wh[0] / (float) d.w, wh[1] / (float) d.h);
                    cv.clipRect(0, 0, d.w, d.h);
                    Render.frame(cv, d, Math.max(0, f), true, false, 1);
                } catch (Throwable e) {
                    done.done(null, e instanceof OutOfMemoryError ? "falta memoria, prueba un tamaño menor" : String.valueOf(e.getMessage()));
                    return;
                }
                new Thread(() -> {
                    Uri u = null;
                    String err = null;
                    try {
                        File out = unique(folder("image"), name, "png");
                        try (OutputStream o = new FileOutputStream(out)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
                        u = Uri.fromFile(out);
                    } catch (Throwable e) { err = String.valueOf(e.getMessage()); }
                    final Uri fu = u;
                    final String fe = err;
                    javax.swing.SwingUtilities.invokeLater(() -> done.done(fu, fe));
                }, "png").start();
            });
        }, "png-img").start();
    }
}
