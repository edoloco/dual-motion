package android.media;

import java.util.HashMap;

public class MediaFormat {
    public static final String KEY_MIME = "mime", KEY_SAMPLE_RATE = "sample-rate", KEY_CHANNEL_COUNT = "channel-count",
            KEY_DURATION = "durationUs", KEY_WIDTH = "width", KEY_HEIGHT = "height";
    private final HashMap<String, Object> m = new HashMap<>();
    public String getString(String k) { Object v = m.get(k); return v == null ? null : v.toString(); }
    public int getInteger(String k) { Object v = m.get(k); return v instanceof Number ? ((Number) v).intValue() : 0; }
    public long getLong(String k) { Object v = m.get(k); return v instanceof Number ? ((Number) v).longValue() : 0; }
    public boolean containsKey(String k) { return m.containsKey(k); }
    public void setString(String k, String v) { m.put(k, v); }
    public void setInteger(String k, int v) { m.put(k, v); }
    public void setLong(String k, long v) { m.put(k, v); }
}
