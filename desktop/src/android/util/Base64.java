package android.util;

public class Base64 {
    public static final int DEFAULT = 0, NO_PADDING = 1, NO_WRAP = 2, CRLF = 4, URL_SAFE = 8, NO_CLOSE = 16;
    public static String encodeToString(byte[] b, int flags) { return encodeToString(b, 0, b.length, flags); }
    public static String encodeToString(byte[] b, int off, int len, int flags) {
        byte[] part = off == 0 && len == b.length ? b : java.util.Arrays.copyOfRange(b, off, off + len);
        java.util.Base64.Encoder e = (flags & URL_SAFE) != 0 ? java.util.Base64.getUrlEncoder() : java.util.Base64.getEncoder();
        if ((flags & NO_PADDING) != 0) e = e.withoutPadding();
        return e.encodeToString(part);
    }
    public static byte[] encode(byte[] b, int flags) { return encodeToString(b, flags).getBytes(java.nio.charset.StandardCharsets.US_ASCII); }
    public static byte[] decode(String s, int flags) {
        s = s.replaceAll("\\s", "");
        return ((flags & URL_SAFE) != 0 ? java.util.Base64.getUrlDecoder() : java.util.Base64.getDecoder()).decode(s);
    }
    public static byte[] decode(byte[] b, int flags) { return decode(new String(b, java.nio.charset.StandardCharsets.US_ASCII), flags); }
}
