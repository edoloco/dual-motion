package android.text;

public class TextUtils {
    public enum TruncateAt { START, MIDDLE, END, MARQUEE }
    public static boolean isEmpty(CharSequence s) { return s == null || s.length() == 0; }
    public static String join(CharSequence sep, Iterable<?> items) {
        StringBuilder b = new StringBuilder();
        for (Object o : items) { if (b.length() > 0) b.append(sep); b.append(o); }
        return b.toString();
    }
    public static boolean equals(CharSequence a, CharSequence b) { return a == b || (a != null && b != null && a.toString().equals(b.toString())); }
}
