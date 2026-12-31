package android.os;

import java.util.HashMap;

public class Bundle {
    private final HashMap<String, Object> m = new HashMap<>();
    public void putObject(String k, Object v) { m.put(k, v); }
    public Object get(String k) { return m.get(k); }
    public boolean containsKey(String k) { return m.containsKey(k); }
    public void putString(String k, String v) { m.put(k, v); }
    public String getString(String k) { Object v = m.get(k); return v == null ? null : v.toString(); }
    public String getString(String k, String d) { String v = getString(k); return v == null ? d : v; }
    public void putInt(String k, int v) { m.put(k, v); }
    public int getInt(String k, int d) { Object v = m.get(k); return v instanceof Number ? ((Number) v).intValue() : d; }
    public int getInt(String k) { return getInt(k, 0); }
    public void putBoolean(String k, boolean v) { m.put(k, v); }
    public boolean getBoolean(String k, boolean d) { Object v = m.get(k); return v instanceof Boolean ? (Boolean) v : d; }
    public void putLong(String k, long v) { m.put(k, v); }
    public long getLong(String k, long d) { Object v = m.get(k); return v instanceof Number ? ((Number) v).longValue() : d; }
    public boolean isEmpty() { return m.isEmpty(); }
}
