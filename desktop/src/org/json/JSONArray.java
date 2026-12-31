package org.json;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** org.json.JSONArray como el de Android. */
public class JSONArray {
    private final List<Object> values;

    public JSONArray() { values = new ArrayList<>(); }
    public JSONArray(Collection<?> copy) { this(); if (copy != null) for (Object o : copy) values.add(JSON.wrap(o)); }
    public JSONArray(JSONTokener t) throws JSONException {
        Object o = t.nextValue();
        if (o instanceof JSONArray) values = ((JSONArray) o).values;
        else throw JSON.typeMismatch("input", o, "JSONArray");
    }
    public JSONArray(String json) throws JSONException { this(new JSONTokener(json)); }
    public JSONArray(Object array) throws JSONException {
        if (!array.getClass().isArray()) throw new JSONException("Not a primitive array: " + array.getClass());
        int n = Array.getLength(array);
        values = new ArrayList<>(n);
        for (int i = 0; i < n; i++) put(JSON.wrap(Array.get(array, i)));
    }

    public int length() { return values.size(); }
    public JSONArray put(boolean v) { values.add(v); return this; }
    public JSONArray put(double v) throws JSONException { values.add(JSON.checkDouble(v)); return this; }
    public JSONArray put(int v) { values.add(v); return this; }
    public JSONArray put(long v) { values.add(v); return this; }
    public JSONArray put(Object v) { values.add(v); return this; }
    public JSONArray put(int index, boolean v) throws JSONException { return put(index, (Object) v); }
    public JSONArray put(int index, double v) throws JSONException { return put(index, (Object) JSON.checkDouble(v)); }
    public JSONArray put(int index, int v) throws JSONException { return put(index, (Object) v); }
    public JSONArray put(int index, long v) throws JSONException { return put(index, (Object) v); }
    public JSONArray put(int index, Object v) throws JSONException {
        if (v instanceof Number) JSON.checkDouble(((Number) v).doubleValue());
        while (values.size() <= index) values.add(null);
        values.set(index, v);
        return this;
    }
    public boolean isNull(int i) { Object v = opt(i); return v == null || v == JSONObject.NULL; }
    public Object get(int i) throws JSONException {
        try {
            Object v = values.get(i);
            if (v == null) throw new JSONException("Value at " + i + " is null.");
            return v;
        } catch (IndexOutOfBoundsException e) { throw new JSONException("Index " + i + " out of range [0.." + values.size() + ")"); }
    }
    public Object opt(int i) { return i < 0 || i >= values.size() ? null : values.get(i); }
    public Object remove(int i) { return i < 0 || i >= values.size() ? null : values.remove(i); }

    public boolean getBoolean(int i) throws JSONException { Object o = get(i); Boolean r = JSON.toBoolean(o); if (r == null) throw JSON.typeMismatch(i, o, "boolean"); return r; }
    public boolean optBoolean(int i) { return optBoolean(i, false); }
    public boolean optBoolean(int i, boolean fb) { Boolean r = JSON.toBoolean(opt(i)); return r != null ? r : fb; }
    public double getDouble(int i) throws JSONException { Object o = get(i); Double r = JSON.toDouble(o); if (r == null) throw JSON.typeMismatch(i, o, "double"); return r; }
    public double optDouble(int i) { return optDouble(i, Double.NaN); }
    public double optDouble(int i, double fb) { Double r = JSON.toDouble(opt(i)); return r != null ? r : fb; }
    public int getInt(int i) throws JSONException { Object o = get(i); Integer r = JSON.toInteger(o); if (r == null) throw JSON.typeMismatch(i, o, "int"); return r; }
    public int optInt(int i) { return optInt(i, 0); }
    public int optInt(int i, int fb) { Integer r = JSON.toInteger(opt(i)); return r != null ? r : fb; }
    public long getLong(int i) throws JSONException { Object o = get(i); Long r = JSON.toLong(o); if (r == null) throw JSON.typeMismatch(i, o, "long"); return r; }
    public long optLong(int i) { return optLong(i, 0L); }
    public long optLong(int i, long fb) { Long r = JSON.toLong(opt(i)); return r != null ? r : fb; }
    public String getString(int i) throws JSONException { Object o = get(i); String r = JSON.toString(o); if (r == null) throw JSON.typeMismatch(i, o, "String"); return r; }
    public String optString(int i) { return optString(i, ""); }
    public String optString(int i, String fb) { String r = JSON.toString(opt(i)); return r != null ? r : fb; }
    public JSONArray getJSONArray(int i) throws JSONException { Object o = get(i); if (o instanceof JSONArray) return (JSONArray) o; throw JSON.typeMismatch(i, o, "JSONArray"); }
    public JSONArray optJSONArray(int i) { Object o = opt(i); return o instanceof JSONArray ? (JSONArray) o : null; }
    public JSONObject getJSONObject(int i) throws JSONException { Object o = get(i); if (o instanceof JSONObject) return (JSONObject) o; throw JSON.typeMismatch(i, o, "JSONObject"); }
    public JSONObject optJSONObject(int i) { Object o = opt(i); return o instanceof JSONObject ? (JSONObject) o : null; }

    public String join(String sep) throws JSONException {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < values.size(); i++) { if (i > 0) b.append(sep); JSON.write(b, values.get(i), 0, 0); }
        return b.toString();
    }

    @Override public String toString() {
        try { StringBuilder b = new StringBuilder(); write(b, 0, 0); return b.toString(); } catch (JSONException e) { return null; }
    }
    public String toString(int indent) throws JSONException { StringBuilder b = new StringBuilder(); write(b, indent, 0); return b.toString(); }

    void write(StringBuilder out, int indent, int level) throws JSONException {
        out.append('[');
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) out.append(',');
            JSON.newline(out, indent, level + 1);
            JSON.write(out, values.get(i), indent, level + 1);
        }
        if (!values.isEmpty()) JSON.newline(out, indent, level);
        out.append(']');
    }
    @Override public boolean equals(Object o) { return o instanceof JSONArray && ((JSONArray) o).values.equals(values); }
    @Override public int hashCode() { return values.hashCode(); }
}
