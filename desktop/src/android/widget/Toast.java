package android.widget;

import android.content.Context;

/** Aviso corto: lo muestra la ventana (Toast.sink), abajo al centro, por unos segundos. */
public class Toast {
    public static final int LENGTH_SHORT = 0, LENGTH_LONG = 1;
    public static volatile java.util.function.BiConsumer<String, Integer> sink;
    private final String text;
    private final int dur;
    private Toast(String t, int d) { text = t; dur = d; }
    public static Toast makeText(Context c, CharSequence s, int d) { return new Toast(String.valueOf(s), d); }
    public static Toast makeText(Context c, int res, int d) { return new Toast("", d); }
    public void show() {
        java.util.function.BiConsumer<String, Integer> s = sink;
        if (s != null) javax.swing.SwingUtilities.invokeLater(() -> s.accept(text, dur));
        else System.out.println(text);
    }
    public void cancel() { }
}
