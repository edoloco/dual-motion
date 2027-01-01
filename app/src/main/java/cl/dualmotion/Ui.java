package cl.dualmotion;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

/** Estética común (los colores dependen del tema, ver Theme): paneles, botones con un símbolo grande, íconos. */
public final class Ui {
    private Ui() { }

    // Colores del tema: los cambia Theme.apply (chronOS, formal, oscuro pro). Son variables: se leen al dibujar o al
    // armar la pantalla; no copiarlos a constantes ni escribir colores de la interfaz a mano.
    // Colores de siempre
    public static int ORANGE = 0xFFF57C1F; // acento: lo activo
    public static int GREEN = 0xFF2FA866; // lo elegido (fila de la capa, botones), con letra blanca
    public static int FILL = 0xFFF57C1F; // acento de fondo, con letra blanca encima
    public static int LINK = 0xFF2FA866; // acento como letra o línea sobre un panel
    public static int OK = 0xFF2FA866; // todo bien (peso de una escena)
    public static int WORK = 0xFF8C8C8C; // fondo de la mesa y de la ventana; encima va letra blanca
    public static int INK = 0xFF263238; // letra
    public static int INK2 = 0xFF555555; // letra de los rótulos
    public static int INK3 = 0xFF777777; // letra de las ayudas
    public static int OFF = 0xFF9E9E9E; // apagado
    public static int PURPLE = 0xFF5E35B1; // interpolación y símbolos
    public static int SOUND = 0xFF1565C0; // sonido
    public static int DANGER = 0xFFD32F2F; // borrar, avisos
    // Paneles, tarjetas y botones
    public static int PAPER = 0xFFFFFFFF; // superficies
    public static int SUNK = 0xFFEEEEEE; // superficies hundidas
    public static int FIELD = 0xFFF4F4F4; // recuadros
    public static int FIELD_LINE = 0xFFCFCFCF; // líneas de los recuadros
    public static int CHIP = 0x14000000; // fondo de los botones
    public static int LINE = 0x55000000; // borde de las muestras de color
    public static int EDGE = 0x33000000; // borde de los colores de la paleta
    public static int HAIR = 0x22000000; // borde fino
    public static int GLASS = 0xEEFFFFFF; // paneles
    public static int GLASS_LINE = 0x992FA866; // borde de los paneles
    public static int GLASS_ON = 0xEE2FA866; // ficha encendida sobre la mesa
    public static int MINI = 0xFFB0B0B0; // marco de la vista chica
    public static int THUMB = 0xFFDADDE0; // fondo de las miniaturas
    public static int SCENES = 0xFFEEF1F4; // administrador de escenas
    public static int TRACK_A = 0xFFE3E7EB; // pistas de música
    public static int TRACK_B = 0xFFD5DAE0;
    // Panel de herramientas
    public static int TOOLS_TOP = 0xF5FF9440;
    public static int TOOLS_BOTTOM = 0xF5F06A10;
    public static int TOOLS_LINE = 0x88FFFFFF;
    public static int TOOL_ON = 0xF2FFFFFF;
    public static int TOOL_INK = 0xFFFFFFFF;
    public static int TOOL_ON_INK = 0xFFF57C1F;
    // Barra de reproducción (siempre oscura)
    public static int PL_BG = 0xFF141414;
    public static int PL_CARD = 0xFF2A2A2A;
    public static int PL_DOWN = 0xFF3D3D3D;
    public static int PL_TRACK = 0xFF4A4A4A;
    public static int PL_PLAY = 0xFFFF0033;
    public static int PL_PLAY_DOWN = 0xFFCC0029;
    // Línea de tiempo
    public static int TL_SYM = 0xFFF3EEFB; // nombres dentro de un símbolo
    public static int TL_ROW = 0xFFDDDDDD;
    public static int TL_LINE = 0xFFBDBDBD;
    public static int TL_HEAD = 0xFFEFEFEF;
    public static int TL_NUM = 0xFF616161;
    public static int TL_CUR = 0xFF303030; // cuadro elegido, con letra blanca
    public static int TL_INK = 0xFF000000;
    public static int TL_TWEEN = 0xFFCDC2F2;
    public static int TL_FILL = 0xFFD9D9D9;
    public static int TL_EMPTY = 0xFFFFFFFF;
    public static int TL_FIVE = 0xFFEDEDED;
    public static int TL_CELL = 0xFFF8F8F8;
    public static int TL_KEYLINE = 0xFF9E9E9E;
    public static int TL_CELLLINE = 0xFFE3E3E3;
    public static int NOTE = 0xFF1E88E5;
    public static int SND_ROW = 0xFFEEF5FD;
    public static int SND_LINE = 0xFFDCE6F0;
    public static int CLIP = 0xFFBBDEFB;
    public static int CLIP_SEL = 0xFF90CAF9;
    public static int CLIP_INK = 0xFF0D47A1;
    // Diálogos
    public static int DLG = 0xFFFAFAFA;
    public static int DLG_TEXT = 0xFF424242;
    public static int DLG_BTN = 0xFF1E8A4F;
    /** Iguales en todos los temas: marcas sobre el dibujo (el escenario siempre es claro). */
    public static final int BLUE = 0xFF2F7BE0, RED = 0xFFE53935, MARK = 0xFF263238;
    /** Esquinas (dp) de paneles y botones, y botón de cerrar con brillo o plano. */
    public static float R_PANEL = 16, R_BTN = 10;
    public static boolean GLOSS = true;

    public static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    /** Panel común (en chronOS, cristal blanco con borde verde). */
    public static GradientDrawable glass(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(GLASS);
        g.setCornerRadius(dp(c, R_PANEL));
        g.setStroke(dp(c, 1.5f), GLASS_LINE);
        return g;
    }

    /** Panel de las herramientas (naranja en chronOS). */
    public static GradientDrawable orange(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{TOOLS_TOP, TOOLS_BOTTOM});
        g.setCornerRadius(dp(c, R_PANEL));
        g.setStroke(dp(c, 1.5f), TOOLS_LINE);
        return g;
    }

    public static void panel(View v, GradientDrawable bg) {
        v.setBackground(bg);
        v.setElevation(dp(v.getContext(), 6));
        v.setClipToOutline(true);
    }

    /** Botón con un símbolo grande; el nombre aparece al mantenerlo presionado. */
    public static TextView sym(Context c, String symbol, final String name, final Runnable r) {
        final TextView t = new TextView(c);
        t.setText(symbol);
        t.setTextSize(20);
        t.setTextColor(INK);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable g = new GradientDrawable();
        g.setColor(CHIP);
        g.setCornerRadius(dp(c, R_BTN));
        t.setBackground(g);
        t.setOnClickListener(v -> { if (r != null) r.run(); });
        t.setOnLongClickListener(v -> { toast(c, name); return true; });
        t.setContentDescription(name);
        return t;
    }

    public static TextView label(Context c, String s, float size, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    public static void toast(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_SHORT).show(); }

    // ---------------------------------------------------------------- íconos de herramientas
    /** Botón de herramienta: ícono dibujado en código. */
    public static final class ToolButton extends View {
        final int tool;
        boolean on;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        public ToolButton(Context c, int tool) {
            super(c);
            this.tool = tool;
            setContentDescription(State.NAMES[tool]);
            setOnLongClickListener(v -> { toast(c, State.NAMES[tool]); return true; });
        }

        public void setOn(boolean b) { if (on != b) { on = b; invalidate(); } }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float pad = dp(getContext(), 3);
            r.set(pad, pad, w - pad, h - pad);
            if (on) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(TOOL_ON);
                c.drawRoundRect(r, dp(getContext(), R_BTN), dp(getContext(), R_BTN), p);
            }
            float s = Math.min(w, h) * 0.62f;
            c.save();
            c.translate(w / 2 - s / 2, h / 2 - s / 2);
            c.scale(s / 24f, s / 24f);
            icon(c, tool, on ? TOOL_ON_INK : TOOL_INK, p);
            c.restore();
        }
    }

    /** Dibuja el ícono de la herramienta en una caja de 24 × 24. */
    public static void icon(Canvas c, int tool, int color, Paint p) {
        p.setColor(color);
        p.setStrokeWidth(1.8f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Path a = new Path();
        switch (tool) {
            case State.SEL:
            case State.SUB:
                a.moveTo(6, 3); a.lineTo(6, 19); a.lineTo(10, 15); a.lineTo(13, 21); a.lineTo(15.5f, 20);
                a.lineTo(12.5f, 14); a.lineTo(18, 14); a.close();
                p.setStyle(tool == State.SEL ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
                c.drawPath(a, p);
                break;
            case State.FREE: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.4f);
                p.setPathEffect(new android.graphics.DashPathEffect(new float[]{2.2f, 1.8f}, 0));
                c.drawRect(5, 7, 17, 19, p);
                p.setPathEffect(null);
                p.setStyle(Paint.Style.FILL);
                for (float[] q : new float[][]{{5, 7}, {17, 7}, {5, 19}, {17, 19}, {11, 7}, {11, 19}, {5, 13}, {17, 13}})
                    c.drawRect(q[0] - 1.6f, q[1] - 1.6f, q[0] + 1.6f, q[1] + 1.6f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.6f);
                c.drawArc(new RectF(15, 1.5f, 23, 9.5f), 200, 160, false, p);
                break;
            }
            case State.PEN:
                a.moveTo(12, 2.5f); a.lineTo(18, 13); a.lineTo(14.5f, 20.5f); a.lineTo(9.5f, 20.5f); a.lineTo(6, 13); a.close();
                p.setStyle(Paint.Style.STROKE); c.drawPath(a, p);
                c.drawLine(12, 2.5f, 12, 11, p);
                p.setStyle(Paint.Style.FILL); c.drawCircle(12, 13, 1.8f, p);
                break;
            case State.LINE:
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.2f); c.drawLine(5, 19, 19, 5, p);
                break;
            case State.RECT:
                p.setStyle(Paint.Style.STROKE); c.drawRect(4.5f, 6.5f, 19.5f, 17.5f, p);
                break;
            case State.OVAL:
                p.setStyle(Paint.Style.STROKE); c.drawOval(new RectF(3.5f, 6, 20.5f, 18), p);
                break;
            case State.PENCIL:
                a.moveTo(5, 19); a.lineTo(6, 15); a.lineTo(16, 5); a.lineTo(19, 8); a.lineTo(9, 18); a.close();
                p.setStyle(Paint.Style.STROKE); c.drawPath(a, p);
                c.drawLine(14, 7, 17, 10, p);
                break;
            case State.BRUSH:
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.4f); c.drawLine(19.5f, 4.5f, 12, 12, p);
                p.setStyle(Paint.Style.FILL);
                a.moveTo(11.5f, 11); a.lineTo(13.5f, 13); a.cubicTo(12, 18, 8, 20, 4.5f, 20);
                a.cubicTo(6, 17, 7, 12.5f, 11.5f, 11); a.close();
                c.drawPath(a, p);
                break;
            case State.BUCKET:
                a.moveTo(4.5f, 11); a.lineTo(11.5f, 4); a.lineTo(18.5f, 11); a.lineTo(11.5f, 18); a.close();
                p.setStyle(Paint.Style.STROKE); c.drawPath(a, p);
                p.setStyle(Paint.Style.FILL);
                Path d = new Path(); d.moveTo(19.5f, 14); d.cubicTo(21.5f, 17, 21.5f, 19.5f, 19.5f, 19.5f);
                d.cubicTo(17.5f, 19.5f, 17.5f, 17, 19.5f, 14); d.close(); c.drawPath(d, p);
                break;
            case State.INK:
                p.setStyle(Paint.Style.STROKE);
                c.drawRoundRect(new RectF(7, 10, 17, 20.5f), 2, 2, p);
                c.drawRect(9.5f, 5.5f, 14.5f, 10, p);
                p.setStyle(Paint.Style.FILL); c.drawRect(7, 15, 17, 20.5f, p);
                break;
            case State.DROPPER:
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.6f); c.drawLine(5, 19, 14, 10, p);
                p.setStyle(Paint.Style.FILL); c.drawCircle(16.5f, 7.5f, 3.6f, p);
                break;
            case State.ERASER:
                a.moveTo(4.5f, 15); a.lineTo(12.5f, 7); a.lineTo(19.5f, 14); a.lineTo(11.5f, 22); a.close();
                p.setStyle(Paint.Style.STROKE); c.drawPath(a, p);
                Path half = new Path(); half.moveTo(4.5f, 15); half.lineTo(8.5f, 11); half.lineTo(15.5f, 18);
                half.lineTo(11.5f, 22); half.close();
                p.setStyle(Paint.Style.FILL); c.drawPath(half, p);
                break;
            case State.TEXT: { // una T con serifas
                p.setStyle(Paint.Style.FILL);
                c.drawRect(4.5f, 4, 19.5f, 7, p);      // barra de arriba
                c.drawRect(10.5f, 4, 13.5f, 20, p);    // palo
                c.drawRect(8, 18, 16, 20.5f, p);       // pie
                c.drawRect(4.5f, 4, 6.5f, 9.5f, p);    // remates
                c.drawRect(17.5f, 4, 19.5f, 9.5f, p);
                break;
            }
            case State.HAND:
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.2f);
                c.drawLine(8.5f, 12, 8.5f, 6, p); c.drawLine(11, 11, 11, 4, p);
                c.drawLine(13.5f, 11, 13.5f, 4.5f, p); c.drawLine(16, 12, 16, 6.5f, p);
                c.drawLine(7.5f, 15, 4.5f, 12, p);
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(new RectF(7.2f, 11, 17.3f, 20.5f), 4, 4, p);
                break;
        }
    }

    // ---------------------------------------------------------------- botón cerrar (estilo Frutiger Aero)
    /** Cuadrado rojo brillante con una X blanca, dibujado (no depende de la letra del teléfono). */
    public static final class AeroClose extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private boolean down;

        public AeroClose(Context c, Runnable onTap) {
            super(c);
            setContentDescription("Cerrar DUAL Motion");
            setOnClickListener(v -> onTap.run());
            setOnLongClickListener(v -> { toast(c, "Cerrar DUAL Motion"); return true; });
        }

        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) { down = true; invalidate(); }
            else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) { down = false; invalidate(); }
            return super.onTouchEvent(e);
        }

        /** Temas sobrios: cuadrado plano con la X. */
        private void flat(Canvas c, float s, float d) {
            float q = dp(getContext(), R_BTN), m = s * 0.33f;
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(down ? 0xFFC42B1C : PL_CARD);
            c.drawRoundRect(r, q, q, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(1.8f * d);
            p.setColor(0xFFFFFFFF);
            c.drawLine(r.left + m, r.top + m, r.right - m, r.bottom - m, p);
            c.drawLine(r.right - m, r.top + m, r.left + m, r.bottom - m, p);
            p.setStyle(Paint.Style.FILL);
        }

        @Override protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float s = Math.min(getWidth(), getHeight()) - 4 * d;
            float x0 = (getWidth() - s) / 2f, y0 = (getHeight() - s) / 2f, rad = s * 0.24f;
            r.set(x0, y0, x0 + s, y0 + s);
            if (!GLOSS) { flat(c, s, d); return; }
            // sombra suave
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            p.setColor(0x33000000);
            c.drawRoundRect(r.left, r.top + 1.5f * d, r.right, r.bottom + 1.5f * d, rad, rad, p);
            // cuerpo: rojo brillante con degradado
            p.setShader(new android.graphics.LinearGradient(0, r.top, 0, r.bottom,
                    down ? new int[]{0xFFE04848, 0xFFB00000, 0xFF8A0000} : new int[]{0xFFFF7A6E, 0xFFE31B12, 0xFFB80A05},
                    new float[]{0, 0.55f, 1}, android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(r, rad, rad, p);
            // brillo de vidrio en la mitad de arriba
            RectF g = new RectF(r.left + s * 0.08f, r.top + s * 0.05f, r.right - s * 0.08f, r.top + s * 0.5f);
            p.setShader(new android.graphics.LinearGradient(0, g.top, 0, g.bottom, 0xCCFFFFFF, 0x10FFFFFF,
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(g, rad * 0.8f, rad * 0.8f, p);
            p.setShader(null);
            // borde
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.2f * d);
            p.setColor(0xFF7A0000);
            c.drawRoundRect(r, rad, rad, p);
            // X blanca con una sombrita
            float m = s * 0.3f;
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(s * 0.11f);
            p.setColor(0x55600000);
            c.drawLine(r.left + m, r.top + m + d, r.right - m, r.bottom - m + d, p);
            c.drawLine(r.right - m, r.top + m + d, r.left + m, r.bottom - m + d, p);
            p.setColor(0xFFFFFFFF);
            c.drawLine(r.left + m, r.top + m, r.right - m, r.bottom - m, p);
            c.drawLine(r.right - m, r.top + m, r.left + m, r.bottom - m, p);
            p.setStyle(Paint.Style.FILL);
        }
    }
}
