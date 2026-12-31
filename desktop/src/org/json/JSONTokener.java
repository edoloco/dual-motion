package org.json;

/** Lector de texto JSON (números enteros como Integer/Long, decimales como Double, igual que en Android). */
public class JSONTokener {
    private final String in;
    private int pos;

    public JSONTokener(String in) {
        if (in != null && in.startsWith("\ufeff")) in = in.substring(1);
        this.in = in == null ? "" : in;
    }

    public Object nextValue() throws JSONException {
        int c = nextClean();
        switch (c) {
            case -1: throw syntax("End of input");
            case '{': return readObject();
            case '[': return readArray();
            case '\'': case '"': return nextString((char) c);
            default: pos--; return readLiteral();
        }
    }

    private int nextClean() throws JSONException {
        while (pos < in.length()) {
            int c = in.charAt(pos++);
            switch (c) {
                case '\t': case ' ': case '\n': case '\r': continue;
                case '/':
                    if (pos == in.length()) return c;
                    char p = in.charAt(pos);
                    if (p == '*') { pos++; int end = in.indexOf("*/", pos); if (end == -1) throw syntax("Unterminated comment"); pos = end + 2; continue; }
                    if (p == '/') { pos++; skipLine(); continue; }
                    return c;
                case '#': skipLine(); continue;
                default: return c;
            }
        }
        return -1;
    }
    private void skipLine() { for (; pos < in.length(); pos++) { char c = in.charAt(pos); if (c == '\r' || c == '\n') { pos++; break; } } }

    public String nextString(char quote) throws JSONException {
        StringBuilder b = null;
        int start = pos;
        while (pos < in.length()) {
            int c = in.charAt(pos++);
            if (c == quote) {
                if (b == null) return in.substring(start, pos - 1);
                b.append(in, start, pos - 1);
                return b.toString();
            }
            if (c == '\\') {
                if (pos == in.length()) throw syntax("Unterminated escape sequence");
                if (b == null) b = new StringBuilder();
                b.append(in, start, pos - 1);
                b.append(readEscape());
                start = pos;
            }
        }
        throw syntax("Unterminated string");
    }
    private char readEscape() throws JSONException {
        char e = in.charAt(pos++);
        switch (e) {
            case 'u':
                if (pos + 4 > in.length()) throw syntax("Unterminated escape sequence");
                String hex = in.substring(pos, pos + 4);
                pos += 4;
                try { return (char) Integer.parseInt(hex, 16); } catch (NumberFormatException x) { throw syntax("Invalid escape sequence: " + hex); }
            case 't': return '\t';
            case 'b': return '\b';
            case 'n': return '\n';
            case 'r': return '\r';
            case 'f': return '\f';
            default: return e;
        }
    }

    private Object readLiteral() throws JSONException {
        String lit = nextToInternal("{}[]/\\:,=;# \t\f\r\n");
        if (lit.isEmpty()) throw syntax("Expected literal value");
        if ("null".equalsIgnoreCase(lit)) return JSONObject.NULL;
        if ("true".equalsIgnoreCase(lit)) return Boolean.TRUE;
        if ("false".equalsIgnoreCase(lit)) return Boolean.FALSE;
        if (lit.indexOf('.') == -1) {
            int base = 10;
            String num = lit;
            if (num.startsWith("0x") || num.startsWith("0X")) { num = num.substring(2); base = 16; }
            else if (num.startsWith("0") && num.length() > 1) { num = num.substring(1); base = 8; }
            try {
                long l = Long.parseLong(num, base);
                if (l <= Integer.MAX_VALUE && l >= Integer.MIN_VALUE) return (int) l;
                return l;
            } catch (NumberFormatException ignored) { }
        }
        try { return Double.valueOf(lit); } catch (NumberFormatException ignored) { }
        return lit;
    }
    private String nextToInternal(String excluded) {
        int start = pos;
        for (; pos < in.length(); pos++) {
            char c = in.charAt(pos);
            if (c == '\r' || c == '\n' || excluded.indexOf(c) != -1) return in.substring(start, pos);
        }
        return in.substring(start);
    }

    private JSONObject readObject() throws JSONException {
        JSONObject r = new JSONObject();
        int first = nextClean();
        if (first == '}') return r;
        if (first != -1) pos--;
        while (true) {
            Object name = nextValue();
            if (!(name instanceof String)) {
                if (name == null) throw syntax("Names cannot be null");
                throw syntax("Names must be strings, but " + name + " is of type " + name.getClass().getName());
            }
            int sep = nextClean();
            if (sep != ':' && sep != '=') throw syntax("Expected ':' after " + name);
            if (pos < in.length() && in.charAt(pos) == '>') pos++;
            r.put((String) name, nextValue());
            switch (nextClean()) {
                case '}': return r;
                case ';': case ',': continue;
                default: throw syntax("Unterminated object");
            }
        }
    }
    private JSONArray readArray() throws JSONException {
        JSONArray r = new JSONArray();
        boolean hasTrailing = false;
        while (true) {
            switch (nextClean()) {
                case -1: throw syntax("Unterminated array");
                case ']': if (hasTrailing) r.put(JSONObject.NULL); return r;
                case ',': case ';': r.put(JSONObject.NULL); hasTrailing = true; continue;
                default: pos--;
            }
            r.put(nextValue());
            switch (nextClean()) {
                case ']': return r;
                case ',': case ';': hasTrailing = true; continue;
                default: throw syntax("Unterminated array");
            }
        }
    }

    public JSONException syntaxError(String m) { return syntax(m); }
    private JSONException syntax(String m) { return new JSONException(m + " at character " + pos); }
    public boolean more() { return pos < in.length(); }
}
