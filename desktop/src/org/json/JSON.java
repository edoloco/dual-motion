package org.json;

/** Conversiones como las de org.json de Android. */
final class JSON {
    static double checkDouble(double d) throws JSONException {
        if (Double.isInfinite(d) || Double.isNaN(d)) throw new JSONException("Forbidden numeric value: " + d);
        return d;
    }
    static Boolean toBoolean(Object v) {
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof String) { String s = (String) v; if ("true".equalsIgnoreCase(s)) return true; if ("false".equalsIgnoreCase(s)) return false; }
        return null;
    }
    static Double toDouble(Object v) {
        if (v instanceof Double) return (Double) v;
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) { try { return Double.valueOf((String) v); } catch (NumberFormatException ignored) { } }
        return null;
    }
    static Integer toInteger(Object v) {
        if (v instanceof Integer) return (Integer) v;
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof String) { try { return (int) Double.parseDouble((String) v); } catch (NumberFormatException ignored) { } }
        return null;
    }
    static Long toLong(Object v) {
        if (v instanceof Long) return (Long) v;
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) { try { return (long) Double.parseDouble((String) v); } catch (NumberFormatException ignored) { } }
        return null;
    }
    static String toString(Object v) {
        if (v instanceof String) return (String) v;
        if (v != null) return String.valueOf(v);
        return null;
    }
    static JSONException typeMismatch(Object where, Object actual, String req) {
        if (actual == null) return new JSONException("Value at " + where + " is null.");
        return new JSONException("Value " + actual + " at " + where + " of type " + actual.getClass().getName() + " cannot be converted to " + req);
    }
    static String numberToString(Number n) throws JSONException {
        if (n == null) throw new JSONException("Number must be non-null");
        double d = n.doubleValue();
        checkDouble(d);
        if (n.equals(-0.0d)) return "-0";
        long l = n.longValue();
        if (d == (double) l) return Long.toString(l);
        return n.toString();
    }
    static void quote(StringBuilder out, String s) {
        out.append('"');
        for (int i = 0, n = s.length(); i < n; i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': case '\\': out.append('\\').append(c); break;
                case '/': out.append("\\/"); break;
                case '\t': out.append("\\t"); break;
                case '\b': out.append("\\b"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\f': out.append("\\f"); break;
                default:
                    if (c <= 0x1F) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
            }
        }
        out.append('"');
    }
    static void write(StringBuilder out, Object v, int indent, int level) throws JSONException {
        if (v == null || v == JSONObject.NULL) out.append("null");
        else if (v instanceof JSONObject) ((JSONObject) v).write(out, indent, level);
        else if (v instanceof JSONArray) ((JSONArray) v).write(out, indent, level);
        else if (v instanceof Boolean) out.append(v);
        else if (v instanceof Number) out.append(numberToString((Number) v));
        else if (v instanceof java.util.Collection) new JSONArray((java.util.Collection<?>) v).write(out, indent, level);
        else if (v instanceof java.util.Map) new JSONObject((java.util.Map<?, ?>) v).write(out, indent, level);
        else quote(out, v.toString());
    }
    static void newline(StringBuilder out, int indent, int level) {
        if (indent <= 0) return;
        out.append('\n');
        for (int i = 0; i < indent * level; i++) out.append(' ');
    }
    static Object wrap(Object o) {
        if (o == null) return JSONObject.NULL;
        if (o instanceof JSONArray || o instanceof JSONObject || o == JSONObject.NULL) return o;
        if (o instanceof java.util.Collection) return new JSONArray((java.util.Collection<?>) o);
        if (o.getClass().isArray()) { try { return new JSONArray(o); } catch (JSONException e) { return null; } }
        if (o instanceof java.util.Map) return new JSONObject((java.util.Map<?, ?>) o);
        if (o instanceof Boolean || o instanceof Byte || o instanceof Character || o instanceof Double || o instanceof Float
                || o instanceof Integer || o instanceof Long || o instanceof Short || o instanceof String) return o;
        return o.toString();
    }
}
