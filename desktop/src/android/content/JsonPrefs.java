package android.content;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Preferencias guardadas en un JSON (escritura en otro hilo, como apply() de Android). */
public final class JsonPrefs implements SharedPreferences {
    private static final HashMap<String, JsonPrefs> open = new HashMap<>();
    private final File file;
    private final HashMap<String, Object> map = new HashMap<>();

    static synchronized JsonPrefs get(File dir, String name) {
        return open.computeIfAbsent(name, n -> new JsonPrefs(new File(dir, "prefs-" + n + ".json")));
    }

    private JsonPrefs(File f) {
        file = f;
        try {
            if (f.isFile()) {
                JSONObject o = new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
                    String k = it.next();
                    Object v = o.get(k);
                    if (v instanceof JSONObject && ((JSONObject) v).has("$set")) {
                        HashSet<String> s = new HashSet<>();
                        JSONArray a = ((JSONObject) v).getJSONArray("$set");
                        for (int i = 0; i < a.length(); i++) s.add(a.getString(i));
                        map.put(k, s);
                    } else if (v instanceof JSONObject && ((JSONObject) v).has("$f")) map.put(k, (float) ((JSONObject) v).getDouble("$f"));
                    else if (v instanceof JSONObject && ((JSONObject) v).has("$l")) map.put(k, ((JSONObject) v).getLong("$l"));
                    else map.put(k, v);
                }
            }
        } catch (Exception ignored) { }
    }

    private synchronized void save() {
        try {
            JSONObject o = new JSONObject();
            for (Map.Entry<String, Object> e : map.entrySet()) {
                Object v = e.getValue();
                if (v instanceof Set) o.put(e.getKey(), new JSONObject().put("$set", new JSONArray((Set<?>) v)));
                else if (v instanceof Float) o.put(e.getKey(), new JSONObject().put("$f", (double) (Float) v));
                else if (v instanceof Long) o.put(e.getKey(), new JSONObject().put("$l", (long) (Long) v));
                else o.put(e.getKey(), v);
            }
            File tmp = new File(file.getPath() + ".tmp");
            java.nio.file.Files.write(tmp.toPath(), o.toString().getBytes(StandardCharsets.UTF_8));
            java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) { }
    }

    /** Al salir del programa: escribe ya lo que apply() dejó para otro hilo. */
    public static synchronized void flushAll() { for (JsonPrefs p : open.values()) p.save(); }

    @Override public synchronized Map<String, ?> getAll() { return new HashMap<>(map); }
    @Override public synchronized String getString(String k, String d) { Object v = map.get(k); return v instanceof String ? (String) v : d; }
    @Override public synchronized int getInt(String k, int d) { Object v = map.get(k); return v instanceof Number ? ((Number) v).intValue() : d; }
    @Override public synchronized long getLong(String k, long d) { Object v = map.get(k); return v instanceof Number ? ((Number) v).longValue() : d; }
    @Override public synchronized float getFloat(String k, float d) { Object v = map.get(k); return v instanceof Number ? ((Number) v).floatValue() : d; }
    @Override public synchronized boolean getBoolean(String k, boolean d) { Object v = map.get(k); return v instanceof Boolean ? (Boolean) v : d; }
    @SuppressWarnings("unchecked")
    @Override public synchronized Set<String> getStringSet(String k, Set<String> d) { Object v = map.get(k); return v instanceof Set ? new HashSet<>((Set<String>) v) : d; }
    @Override public synchronized boolean contains(String k) { return map.containsKey(k); }

    @Override public Editor edit() {
        return new Editor() {
            private final HashMap<String, Object> put = new HashMap<>();
            private final HashSet<String> rm = new HashSet<>();
            private boolean clear;
            @Override public Editor putString(String k, String v) { if (v == null) rm.add(k); else put.put(k, v); return this; }
            @Override public Editor putInt(String k, int v) { put.put(k, v); return this; }
            @Override public Editor putLong(String k, long v) { put.put(k, v); return this; }
            @Override public Editor putFloat(String k, float v) { put.put(k, v); return this; }
            @Override public Editor putBoolean(String k, boolean v) { put.put(k, v); return this; }
            @Override public Editor putStringSet(String k, Set<String> v) { put.put(k, new HashSet<>(v)); return this; }
            @Override public Editor remove(String k) { rm.add(k); return this; }
            @Override public Editor clear() { clear = true; return this; }
            private void merge() {
                synchronized (JsonPrefs.this) {
                    if (clear) map.clear();
                    for (String k : rm) map.remove(k);
                    map.putAll(put);
                }
            }
            @Override public boolean commit() { merge(); save(); return true; }
            @Override public void apply() { merge(); new Thread(JsonPrefs.this::save, "dm-prefs").start(); }
        };
    }
}
