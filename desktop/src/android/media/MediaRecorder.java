package android.media;

import java.io.ByteArrayOutputStream;
import java.io.File;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.TargetDataLine;

/**
 * Grabar del micrófono del PC: se graba PCM con Java Sound y al detener, ffmpeg lo pasa al formato pedido (AAC en
 * .m4a, igual que en el teléfono).
 */
public class MediaRecorder {
    public static final class AudioSource { public static final int DEFAULT = 0, MIC = 1; }
    public static final class OutputFormat { public static final int DEFAULT = 0, THREE_GPP = 1, MPEG_4 = 2, AAC_ADTS = 6; }
    public static final class AudioEncoder { public static final int DEFAULT = 0, AMR_NB = 1, AAC = 3; }

    private int rate = 44100, channels = 1, bitrate = 96000;
    private long maxMs;
    private String out;
    private TargetDataLine line;
    private Thread th;
    private volatile boolean run;
    private final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
    private volatile int peak;

    public void setAudioSource(int s) { }
    public void setOutputFormat(int f) { }
    public void setAudioEncoder(int e) { }
    public void setAudioChannels(int c) { channels = Math.max(1, Math.min(2, c)); }
    public void setAudioSamplingRate(int r) { rate = r; }
    public void setAudioEncodingBitRate(int b) { bitrate = b; }
    public void setMaxDuration(int ms) { maxMs = ms; }
    public void setOutputFile(String path) { out = path; }
    public void setOutputFile(File f) { out = f.getPath(); }

    public void prepare() throws java.io.IOException {
        AudioFormat f = new AudioFormat(rate, 16, channels, true, false);
        try {
            line = AudioSystem.getTargetDataLine(f);
            line.open(f);
        } catch (Exception e) { throw new java.io.IOException("no hay micrófono disponible (" + e.getMessage() + ")"); }
    }

    public void start() {
        if (line == null) throw new IllegalStateException("prepare() primero");
        run = true;
        line.start();
        final long limit = maxMs > 0 ? (long) rate * channels * 2 * maxMs / 1000 : Long.MAX_VALUE;
        th = new Thread(() -> {
            byte[] b = new byte[4096];
            while (run) {
                int n = line.read(b, 0, b.length);
                if (n <= 0) continue;
                int pk = 0;
                for (int i = 0; i + 1 < n; i += 2) { int v = Math.abs((short) ((b[i] & 0xFF) | (b[i + 1] << 8))); if (v > pk) pk = v; }
                if (pk > peak) peak = pk;
                synchronized (pcm) { if (pcm.size() < limit) pcm.write(b, 0, n); }
            }
        }, "dm-grabar");
        th.start();
    }

    /** Lo más fuerte desde la última vez que se preguntó (0..32767). */
    public int getMaxAmplitude() { int p = peak; peak = 0; return p; }

    public void stop() {
        run = false;
        if (line != null) { line.stop(); line.close(); }
        try { if (th != null) th.join(1000); } catch (InterruptedException ignored) { }
        byte[] data;
        synchronized (pcm) { data = pcm.toByteArray(); }
        if (data.length < rate * channels * 2 / 10) throw new RuntimeException("grabación demasiado corta");
        try {
            File wav = new File(out + ".wav");
            AudioFormat f = new AudioFormat(rate, 16, channels, true, false);
            try (AudioInputStream ais = new AudioInputStream(new java.io.ByteArrayInputStream(data), f, data.length / (2L * channels))) {
                AudioSystem.write(ais, javax.sound.sampled.AudioFileFormat.Type.WAVE, wav);
            }
            Process p = new ProcessBuilder(Ffmpeg.find(), "-v", "error", "-y", "-i", wav.getPath(), "-c:a", "aac",
                    "-b:a", String.valueOf(bitrate), "-f", "mp4", out).redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            int code = p.waitFor();
            //noinspection ResultOfMethodCallIgnored
            wav.delete();
            if (code != 0) throw new RuntimeException("no se pudo guardar la grabación (ffmpeg)");
        } catch (RuntimeException e) { throw e; }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    public void reset() { }
    public void release() { run = false; if (line != null) line.close(); }
}
