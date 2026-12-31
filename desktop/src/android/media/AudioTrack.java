package android.media;

import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/** AudioTrack sobre una línea de Java Sound (16 bits, little endian). */
public class AudioTrack {
    public static final int MODE_STREAM = 1, MODE_STATIC = 0, PLAYSTATE_STOPPED = 1, PLAYSTATE_PAUSED = 2, PLAYSTATE_PLAYING = 3;
    private final SourceDataLine line;
    private final int channels;
    private byte[] bytes = new byte[0];

    public AudioTrack(int stream, int rate, int channelConfig, int encoding, int bufferBytes, int mode) {
        channels = channelConfig == AudioFormat.CHANNEL_OUT_MONO ? 1 : 2;
        javax.sound.sampled.AudioFormat f = new javax.sound.sampled.AudioFormat(rate, 16, channels, true, false);
        try {
            line = AudioSystem.getSourceDataLine(f);
            line.open(f, Math.max(bufferBytes, rate * channels * 2 / 10)); // al menos 100 ms
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public static int getMinBufferSize(int rate, int ch, int enc) { return rate / 20 * 4; }
    public void play() { line.start(); }
    public void pause() { line.stop(); }
    public void flush() { line.flush(); }
    public void stop() { line.stop(); line.flush(); }
    public void release() { line.close(); }
    public int getPlayState() { return line.isRunning() ? PLAYSTATE_PLAYING : PLAYSTATE_STOPPED; }
    public int getPlaybackHeadPosition() { return (int) line.getLongFramePosition(); }
    public void setVolume(float v) { }

    /** Escribe muestras de 16 bits (bloquea hasta que caben, como en Android). */
    public int write(short[] d, int off, int n) {
        if (bytes.length < n * 2) bytes = new byte[n * 2];
        for (int i = 0; i < n; i++) { short v = d[off + i]; bytes[i * 2] = (byte) v; bytes[i * 2 + 1] = (byte) (v >> 8); }
        int w = line.write(bytes, 0, n * 2);
        return w < 0 ? -1 : w / 2;
    }
    public int write(byte[] d, int off, int n) { return line.write(d, off, n); }
}
