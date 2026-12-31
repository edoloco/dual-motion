package android.media;

import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * "Extractor" de escritorio: ffmpeg decodifica el archivo a PCM de 16 bits estéreo 44.1 kHz y entrega ese PCM como
 * si fueran las muestras comprimidas; el MediaCodec de escritorio lo deja pasar tal cual.
 */
public class MediaExtractor {
    private Process proc;
    private InputStream in;
    private final MediaFormat fmt = new MediaFormat();
    private long readBytes;
    private boolean eof;

    public void setDataSource(String path) throws java.io.IOException {
        ProcessBuilder pb = new ProcessBuilder(Ffmpeg.find(), "-v", "error", "-nostdin", "-i", path, "-vn",
                "-f", "s16le", "-acodec", "pcm_s16le", "-ac", "2", "-ar", "44100", "-");
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        proc = pb.start();
        in = new java.io.BufferedInputStream(proc.getInputStream(), 1 << 16);
        in.mark(8);
        int first = in.read();
        if (first < 0) { release(); throw new java.io.IOException("sin audio"); }
        in.reset();
        fmt.setString(MediaFormat.KEY_MIME, "audio/raw");
        fmt.setInteger(MediaFormat.KEY_SAMPLE_RATE, 44100);
        fmt.setInteger(MediaFormat.KEY_CHANNEL_COUNT, 2);
    }
    public int getTrackCount() { return proc == null ? 0 : 1; }
    public MediaFormat getTrackFormat(int i) { return fmt; }
    public void selectTrack(int i) { }
    public int readSampleData(ByteBuffer buf, int offset) {
        if (eof) return -1;
        try {
            buf.clear();
            buf.position(offset);
            byte[] b = new byte[Math.min(buf.remaining(), 1 << 16) & ~3];
            int got = 0;
            while (got < b.length) { int r = in.read(b, got, b.length - got); if (r < 0) break; got += r; }
            if (got == 0) { eof = true; return -1; }
            got &= ~1;
            buf.put(b, 0, got);
            buf.flip();
            buf.position(offset);
            readBytes += got;
            return got;
        } catch (java.io.IOException e) { eof = true; return -1; }
    }
    public long getSampleTime() { return readBytes / 4 * 1_000_000L / 44100; }
    public boolean advance() { return !eof; }
    public void release() {
        try { if (in != null) in.close(); } catch (Exception ignored) { }
        if (proc != null) proc.destroy();
    }
}
