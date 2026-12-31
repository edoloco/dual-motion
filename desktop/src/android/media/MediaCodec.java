package android.media;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Solo el "decodificador" de escritorio: deja pasar el PCM que entrega MediaExtractor (que ya decodificó ffmpeg).
 * Exportar video en el escritorio no usa esta clase.
 */
public class MediaCodec {
    public static final int BUFFER_FLAG_END_OF_STREAM = 4, BUFFER_FLAG_KEY_FRAME = 1, BUFFER_FLAG_CODEC_CONFIG = 2,
            INFO_TRY_AGAIN_LATER = -1, INFO_OUTPUT_FORMAT_CHANGED = -2, INFO_OUTPUT_BUFFERS_CHANGED = -3, CONFIGURE_FLAG_ENCODE = 1;

    public static final class BufferInfo {
        public int offset, size, flags;
        public long presentationTimeUs;
        public void set(int o, int s, long t, int f) { offset = o; size = s; presentationTimeUs = t; flags = f; }
    }

    private final ByteBuffer buf = ByteBuffer.allocate(1 << 16).order(ByteOrder.nativeOrder());
    private boolean full, eos;
    private int size;
    private long time;

    public static MediaCodec createDecoderByType(String mime) { return new MediaCodec(); }
    public void configure(MediaFormat f, Object surface, Object crypto, int flags) { }
    public void start() { }
    public void stop() { }
    public void release() { }
    public int dequeueInputBuffer(long timeoutUs) { return full ? -1 : 0; }
    public ByteBuffer getInputBuffer(int i) { return buf; }
    public void queueInputBuffer(int i, int offset, int size, long timeUs, int flags) {
        this.size = size;
        this.time = timeUs;
        if ((flags & BUFFER_FLAG_END_OF_STREAM) != 0) eos = true;
        full = true;
    }
    public int dequeueOutputBuffer(BufferInfo info, long timeoutUs) {
        if (!full) return INFO_TRY_AGAIN_LATER;
        info.set(0, size, time, eos ? BUFFER_FLAG_END_OF_STREAM : 0);
        return 0;
    }
    public ByteBuffer getOutputBuffer(int i) { buf.position(0); buf.limit(size); return buf; }
    public void releaseOutputBuffer(int i, boolean render) { full = false; buf.clear(); }
    public MediaFormat getOutputFormat() { return new MediaFormat(); }
}
