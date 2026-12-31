package org.json;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** org.json.JSONObject como el de Android (orden de inserción, mismas conversiones). */
public class JSONObject {
    public static final Object NULL = new Object() {
        @Override public boolean equals(Object o) { return o == this || o == null; }
        @Override public int hashCode() { return 0; }
        @Override public String toString() { return "null"; }
    };

    private final LinkedHashMap<String, Object> map;

    public JSONObject() { map = new LinkedHashMap<>(); }
    public JSONObject(Map<?, ?> copy) {
        this();
        for (Map.Entry<?, ?> e : copy.entrySet()) {
            String k = String.valueOf(e.getKey());
            map.put(k, JSON.wrap(e.getValue()));
        }
    }
    public JSONObject(JSONTokener t) throws JSONException {
        Object o = t.nextValue();
        if (o instanceof JSONObject) map = ((JSONObject) o).map;
        else throw JSON.typeMismatch("input", o, "JSONObject");
    }
    public JSONObject(String json) throws JSONException { this(new JSONTokener(json)); }
    public JSONObject(JSONObject copyFrom, String[] names) throws JSONException {
        this();
        for (String n : names) { Object v = copyFrom.opt(n); if (v != null) map.put(n, v); }
    }

    public int length() { return map.size(); }

    public JSONObject put(String name, boolean v) throws JSONException { map.put(checkName(name), v); return this; }
    public JSONObject put(String name, double v) throws JSONException { map.put(checkName(name), JSON.checkDouble(v)); return this; }
    public JSONObject put(String name, int v) throws JSONException { map.put(checkName(name), v); return this; }
    public JSONObject put(String name, long v) throws JSONException { map.put(checkName(name), v); return this; }
    public JSONObject put(String name, Object v) throws JSONException {
        if (v == null) { map.remove(name); return this; }
        if (v instanceof Number) JSON.checkDouble(((Number) v).doubleValue());
        map.put(checkName(name), v);
        return this;
    }
    public JSONObject putOpt(String name, Object v) throws JSONException { if (name == null || v == null) return this; return put(name, v); }
    public JSONObject accumulate(String name, Object v) throws JSONException {
        Object cur = map.get(checkName(name));
        if (cur == null) return put(name, v);
        if (cur instanceof JSONArray) ((JSONArray) cur).put(v);
        else { JSONArray a = new JSONArray(); a.put(cur); a.put(v); map.put(name, a); }
        return this;
    }
    String checkName(String name) throws JSONException { if (name == null) throw new JSONException("Names must be non-null"); return name; }

    public Object remove(String name) { return map.remove(name); }
    public boolean isNull(String name) { Object v = map.get(name); return v == null || v == NULL; }
    public boolean has(String name) { return map.containsKey(name); }

    public Object get(String name) throws JSONException {
        Object r = map.get(name);
        if (r == null) throw new JSONException("No value for " + name);
        return r;
    }
    public Object opt(String name) { return map.get(name); }

    public boolean getBoolean(String name) throws JSONException {
        Object o = get(name); Boolean r = JSON.toBoolean(o);
        if (r == null) throw JSON.typeMismatch(name, o, "boolean");
        return r;
    }
    public boolean optBoolean(String name) { return optBoolean(name, false); }
    public boolean optBoolean(String name, boolean fb) { Boolean r = JSON.toBoolean(opt(name)); return r != null ? r : fb; }

    public double getDouble(String name) throws JSONException {
        Object o = get(name); Double r = JSON.toDouble(o);
        if (r == null) throw JSON.typeMismatch(name, o, "double");
        return r;
    }
    public double optDouble(String name) { return optDouble(name, Double.NaN); }
    public double optDouble(String name, double fb) { Double r = JSON.toDouble(opt(name)); return r != null ? r : fb; }

    public int getInt(String name) throws JSONException {
        Object o = get(name); Integer r = JSON.toInteger(o);
        if (r == null) throw JSON.typeMismatch(name, o, "int");
        return r;
    }
    public int optInt(String name) { return optInt(name, 0); }
    public int optInt(String name, int fb) { Integer r = JSON.toInteger(opt(name)); return r != null ? r : fb; }

    public long getLong(String name) throws JSONException {
        Object o = get(name); Long r = JSON.toLong(o);
        if (r == null) throw JSON.typeMismatch(name, o, "long");
        return r;
    }
    public long optLong(String name) { return optLong(name, 0L); }
    public long optLong(String name, long fb) { Long r = JSON.toLong(opt(name)); return r != null ? r : fb; }

    public String getString(String name) throws JSONException {
        Object o = get(name); String r = JSON.toString(o);
        if (r == null) throw JSON.typeMismatch(name, o, "String");
        return r;
    }
    public String optString(String name) { return optString(name, ""); }
    public String optString(String name, String fb) { Object o = opt(name); String r = JSON.toString(o); return r != null ? r : fb; }

    public JSONArray getJSONArray(String name) throws JSONException {
        Object o = get(name);
        if (o instanceof JSONArray) return (JSONArray) o;
        throw JSON.typeMismatch(name, o, "JSONArray");
    }
    public JSONArray optJSONArray(String name) { Object o = opt(name); return o instanceof JSONArray ? (JSONArray) o : null; }
    public JSONObject getJSONObject(String name) throws JSONException {
        Object o = get(name);
        if (o instanceof JSONObject) return (JSONObject) o;
        throw JSON.typeMismatch(name, o, "JSONObject");
    }
    public JSONObject optJSONObject(String name) { Object o = opt(name); return o instanceof JSONObject ? (JSONObject) o : null; }

    public JSONArray toJSONArray(JSONArray names) throws JSONException {
        JSONArray r = new JSONArray();
        if (names == null) return null;
        int n = names.length();
        if (n == 0) return null;
        for (int i = 0; i < n; i++) r.put(opt(JSON.toString(names.opt(i))));
        return r;
    }
    public Iterator<String> keys() { return new ArrayList<>(map.keySet()).iterator(); }
    public Set<String> keySet() { return map.keySet(); }
    public JSONArray names() { return map.isEmpty() ? null : new JSONArray(new ArrayList<>(map.keySet())); }

    @Override public String toString() {
        try { StringBuilder b = new StringBuilder(); write(b, 0, 0); return b.toString(); } catch (JSONException e) { return null; }
    }
    public String toString(int indent) throws JSONException { StringBuilder b = new StringBuilder(); write(b, indent, 0); return b.toString(); }

    void write(StringBuilder out, int indent, int level) throws JSONException {
        out.append('{');
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) out.append(',');
            first = false;
            JSON.newline(out, indent, level + 1);
            JSON.quote(out, e.getKey());
            out.append(indent > 0 ? ": " : ":");
            JSON.write(out, e.getValue(), indent, level + 1);
        }
        if (!first) JSON.newline(out, indent, level);
        out.append('}');
    }

    public static String numberToString(Number n) throws JSONException { return JSON.numberToString(n); }
    public static String quote(String s) { if (s == null) return "\"\""; StringBuilder b = new StringBuilder(); JSON.quote(b, s); return b.toString(); }
    public static Object wrap(Object o) { return JSON.wrap(o); }
}
