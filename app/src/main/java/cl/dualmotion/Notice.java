package cl.dualmotion;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import java.util.LinkedHashMap;
import java.util.function.Supplier;

/**
 * Lo que la app está haciendo ahora (guardar, abrir, importar, exportar…), contado desde cualquier hilo. En el PC lo
 * muestra la barra de notificaciones de arriba (Bar); en los teléfonos nadie lo mira y no cuesta nada.
 * El estado vive aquí, no en la vista: si la pantalla se rearma (p. ej. al cambiar de tema), la barra sigue igual.
 */
final class Notice {
    private Notice() { }

    private static final Handler main = new Handler(Looper.getMainLooper());
    /** Trabajos en curso: clave → {texto, desde cuándo (ms)}. El último en empezar es el que se muestra. */
    private static final LinkedHashMap<String, Object[]> busy = new LinkedHashMap<>();
    /** Problemas que siguen sin arreglarse: clave → texto. */
    private static final LinkedHashMap<String, String> problems = new LinkedHashMap<>();
    private static String flash;
    private static long flashUntil;
    /** La barra que está a la vista (hilo de la pantalla). */
    private static Bar bar;

    /** Lo mínimo que se ve un trabajo: guardar suele tardar menos que un parpadeo. */
    private static final long MIN_MS = 500;

    /** Empieza un trabajo (o cambia su texto, si ya estaba). */
    static void begin(String key, String text) {
        synchronized (Notice.class) {
            Object[] b = busy.get(key);
            if (b != null) b[0] = text;
            else busy.put(key, new Object[]{text, System.currentTimeMillis()});
        }
        changed();
    }

    /** Terminó; done = qué decir un momento (o null). */
    static void end(String key, String done) {
        final Object[] b;
        synchronized (Notice.class) { b = busy.get(key); }
        if (b == null) { if (done != null) flash(done); return; }
        long left = MIN_MS - (System.currentTimeMillis() - (Long) b[1]);
        Runnable r = () -> {
            synchronized (Notice.class) { if (busy.get(key) == b) busy.remove(key); }
            if (done != null) flash(done); else changed();
        };
        if (left > 0) main.postDelayed(r, left); else r.run();
    }

    /** Un aviso que se va solo. */
    static void flash(String text) {
        synchronized (Notice.class) { flash = text; flashUntil = System.currentTimeMillis() + 4000; }
        changed();
        main.postDelayed(Notice::changed, 4100);
    }

    /** Algo salió mal y sigue mal (text) o ya se arregló (null). */
    static void problem(String key, String text) {
        synchronized (Notice.class) { if (text == null) { if (problems.remove(key) == null) return; } else problems.put(key, text); }
        changed();
    }

    /** Lo que se cortaría si se cierra ahora, o null. */
    static synchronized String running() {
        for (String k : new String[]{"exportar", "voz", "importar", "abrir", "pc"}) if (busy.containsKey(k)) return (String) busy.get(k)[0];
        return null;
    }

    /** Una descarga larga (la versión nueva del programa): texto, cuánto lleva (0 a 1) y qué hacer al tocar la barra. */
    private static String loadText;
    private static float load;
    private static Runnable loadTap;

    /** Avance de la descarga: pinta la barra del naranja al verde. En 1 está lista y la barra queda verde. text null = quitarla. */
    static void progress(String text, float f, Runnable tap) {
        synchronized (Notice.class) { loadText = text; load = Math.max(0, Math.min(1, f)); loadTap = tap; }
        changed();
    }

    /** Tocaron la barra: true si había una descarga que atender. */
    static boolean tapped() {
        Runnable r;
        synchronized (Notice.class) { r = loadText == null ? null : loadTap; }
        if (r != null) r.run();
        return r != null;
    }

    private static void changed() { main.post(() -> { if (bar != null) bar.refresh(); }); }

    /** Nombre de este aparato para mostrarlo en el otro ("Redmi Note 9S"). */
    static String deviceName(Context c) {
        String n = null;
        try { n = android.provider.Settings.Global.getString(c.getContentResolver(), "device_name"); } catch (Exception ignored) { }
        if (n != null && !n.trim().isEmpty()) return n.trim();
        String maker = android.os.Build.MANUFACTURER, model = android.os.Build.MODEL;
        if (maker == null || maker.isEmpty() || model.toLowerCase(java.util.Locale.ROOT).startsWith(maker.toLowerCase(java.util.Locale.ROOT))) return model;
        return maker.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + maker.substring(1) + " " + model;
    }

    /**
     * Barra de notificaciones del PC (en la fila de arriba): a la izquierda qué está haciendo el programa y a la
     * derecha un cuadrito verde con el nombre del aparato conectado en modo dual.
     */
    static final class Bar extends View {
        private static final int GREEN = 0xFF2FA866, AMBER = 0xFFFFC107, RED = 0xFFE53935; // dicen un estado: no cambian con el tema
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Supplier<String> idle, dual;
        private final Supplier<Boolean> pending;
        private final int ink;

        /** idle: qué decir si no pasa nada; pending: hay cambios que no están en un archivo; dual: aparato conectado o null. */
        Bar(Context c, int ink, Supplier<String> idle, Supplier<Boolean> pending, Supplier<String> dual) {
            super(c);
            this.ink = ink;
            this.idle = idle;
            this.pending = pending;
            this.dual = dual;
            bar = this;
        }

        private final Runnable tick = this::refresh;

        void refresh() {
            invalidate();
            removeCallbacks(tick);
            boolean b;
            synchronized (Notice.class) { b = !busy.isEmpty() || loadText != null && load < 1; }
            if (b && bar == this) postDelayed(tick, 80); // gira mientras trabaja
        }

        /** Del naranja (recién empieza) al verde (lista); oscuros, para que la letra blanca se lea. El verde entra hacia el final. */
        static int loadColor(float f) {
            f *= f;
            int a = 0xFFDE640A, b = 0xFF1E8A4F, c = 0xFF;
            for (int sh = 16; sh >= 0; sh -= 8) {
                int x = (a >> sh) & 0xFF, y = (b >> sh) & 0xFF;
                c = c << 8 | Math.round(x + (y - x) * f);
            }
            return c;
        }

        private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

        private String fit(String s, float w) {
            if (p.measureText(s) <= w) return s;
            int n = s.length();
            while (n > 0 && p.measureText(s.substring(0, n) + "…") > w) n--;
            return n == 0 ? "" : s.substring(0, n) + "…";
        }

        @Override protected void onDraw(Canvas c) {
            String job = null, prob = null, fl = null, ld;
            float lf;
            synchronized (Notice.class) {
                for (Object[] b : busy.values()) job = (String) b[0];
                for (String s : problems.values()) prob = s;
                ld = loadText;
                lf = load;
                if (System.currentTimeMillis() < flashUntil) fl = flash;
            }
            float w = getWidth(), h = getHeight(), mid = h / 2;
            r.set(0, 0, w, h);
            p.setStyle(Paint.Style.FILL);
            p.setColor((ink & 0xFFFFFF) | 0x26000000);
            c.drawRoundRect(r, dp(8), dp(8), p);

            // a la derecha: el aparato conectado
            String d = dual.get();
            p.setTextSize(dp(12));
            p.setFakeBoldText(d != null);
            float base = mid + dp(4.3f), m = dp(4);
            String t = fit(d != null ? d : "Sin dual conectado", w * 0.4f);
            float tw = p.measureText(t), left = w - m - tw - dp(16);
            if (d != null) {
                r.set(left, m, w - m, h - m);
                p.setColor(GREEN);
                c.drawRoundRect(r, dp(5), dp(5), p);
                p.setColor(0xFFFFFFFF);
            } else p.setColor((ink & 0xFFFFFF) | 0xAA000000);
            c.drawText(t, left + dp(8), base, p);
            p.setFakeBoldText(false);

            // de fondo, lo que lleva la descarga (hasta donde empieza el nombre del aparato)
            if (ld != null) {
                float end = left - dp(4);
                p.setColor(loadColor(lf));
                c.save();
                c.clipRect(0, 0, end * lf, h);
                r.set(0, 0, end, h);
                c.drawRoundRect(r, dp(8), dp(8), p);
                c.restore();
            }

            // a la izquierda: qué está pasando
            float ic = m + dp(10), rad = dp(5);
            String s;
            if (ld != null && lf < 1) job = ld;
            if (job != null) {
                s = job;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(2));
                p.setColor(ink);
                r.set(ic - rad, mid - rad, ic + rad, mid + rad);
                c.drawArc(r, (System.currentTimeMillis() / 3) % 360, 270, false, p);
                p.setStyle(Paint.Style.FILL);
            } else if (ld != null && prob == null && fl == null) { // lista para instalar
                s = ld;
                p.setColor(0xFFFFFFFF);
                c.drawCircle(ic, mid, dp(4.5f), p);
            } else {
                s = prob != null ? prob : fl != null ? fl : idle.get();
                p.setColor(prob != null ? RED : fl == null && pending.get() ? AMBER : GREEN);
                c.drawCircle(ic, mid, dp(4.5f), p);
            }
            p.setColor(ld != null ? 0xFFFFFFFF : ink);
            p.setTextSize(dp(12.5f));
            float x = ic + dp(12);
            c.drawText(fit(s, left - x - dp(8)), x, base, p);
        }
    }
}
