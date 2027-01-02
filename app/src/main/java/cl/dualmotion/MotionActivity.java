package cl.dualmotion;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;

/**
 * DUAL Motion: animación en dos pantallas.
 *  - "view"  (principal, arriba): herramientas, línea de tiempo y propiedades; la vista previa se ve aquí a
 *    pantalla completa.
 *  - "edit"  (extendido, abajo): la mesa de trabajo. Es el dueño del documento: aplica cada orden y la reenvía.
 *  - "solo"  (un teléfono): todo junto.
 * Mensajes: mo {op…} (orden aplicada), moFull, moReq (el principal pide una orden), moState (herramienta,
 * colores, capa, fotograma), moPlay / moTick (reproducción), moCmd, moPick, moSel.
 */
public final class MotionActivity extends Activity
        implements StageView.Host, TimelineView.Host, PlayerBar.Host, Net.Listener {

    public static final String VIEW = "view", EDIT = "edit", SOLO = "solo";
    /**
     * "Mesa del PC": este teléfono es la mesa de trabajo de DUAL Motion para Windows (el PC tiene el documento y
     * las herramientas; aquí se dibuja y cada cambio se le pide al PC, como el principal se lo pide al extendido).
     */
    public static final String MESA = "mesa";
    static final String RELEASES = "https://github.com/edoloco/dual-motion/releases";

    private SharedPreferences prefs;
    private String role;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private MDoc doc = new MDoc();
    private final State st = new State();
    /** Pantalla de DUAL Motion a la vista (el servicio lo mira antes de traer la mesa al frente). */
    static volatile boolean visible;
    /** Principal: ¿la mesa del extendido está a la vista? */
    private boolean stageShown;
    /** Principal: no ocultar la mesa al salir (se abrió un selector de archivos o un permiso). */
    private boolean keepStage;
    private boolean connected;
    private int selN;
    /** Símbolo elegido en la mesa (si es lo único seleccionado): nombre y cómo se repite. */
    private String selSym;
    private int selLoop;

    /** Capas de la línea de tiempo en que se trabaja (la escena o el símbolo que se edita). */
    private java.util.List<MDoc.Layer> T() { return doc.timeline(st.sym); }

    private MDoc.Layer lay(int l) {
        java.util.List<MDoc.Layer> t = T();
        return l >= 0 && l < t.size() ? t.get(l) : null;
    }

    @Override public java.util.List<MDoc.Layer> layers() { return T(); }

    private FrameLayout root;
    private StageView stage;
    private TimelineView tl;
    private View mini;
    private TextView connLabel, infoLabel, selLabel, fpsLabel, widthLabel, onionBtn, docLabel;
    private TextView tweenBtn, spinLabel, alphaLabel;
    private SeekBar alphaBar;
    private CurveView curve;
    private SeekBar widthBar;
    private Swatch strokeSw, fillSw;
    private boolean targetFill = true;
    private Ui.ToolButton[] toolBtns;
    private FrameLayout previewLayer;
    private View previewView, previewBar;
    private TextView previewPlay, previewLoop, previewInfo;

    // ================================================================ ciclo de vida
    /** Estado de la edición guardado por Android si cerró la app por memoria (p. ej. mientras se elegía una imagen). */
    private String savedSt;

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (role != null && !isEdit()) out.putString("dmSt", st.toJson().toString());
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        savedSt = b == null ? null : b.getString("dmSt");
        Crash.install(this);
        prefs = getSharedPreferences("dm", MODE_PRIVATE);
        Theme.apply(this, Theme.saved(prefs)); // antes de armar la pantalla
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams wlp = getWindow().getAttributes();
        wlp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        getWindow().setAttributes(wlp);
        String r = getIntent().getStringExtra("role");
        if (r == null) r = prefs.getString("role", null);
        if (r == null) { setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE); chooseRole(); return; }
        start(r);
    }

    private void start(String r) {
        role = r;
        if (EDIT.equals(r)) { setShowWhenLocked(true); setTurnScreenOn(true); }
        fileDirty = prefs.getBoolean("fileDirty", false); // quedaron cambios sin pasar al archivo
        Files.finishSaves(getApplicationContext()); // un guardado que se cortó (al actualizar la app, por ejemplo)
        if (!isView() && !isMesa()) { adoptPendingSnapshots(); loadMovieOwner(); loadAutosave(); afterSceneLoaded(); }
        if (desk) {
            if (prefs.getBoolean("running", false) && hasContent()) Notice.flash("El programa se cerró de golpe: tu trabajo se recuperó");
            else if (unsaved()) Notice.flash("Se recuperó lo que dejaste sin guardar");
            prefs.edit().putBoolean("running", true).apply();
        }
        if (!isEdit() && !isMesa()) restoreState();
        // volvió después de que Android cerrara la app (poca memoria): se sigue en la misma capa y fotograma, y no
        // en el primero (el principal le manda su estado al extendido apenas se conecta)
        if (savedSt != null && !isEdit() && !isMesa()) {
            try { st.from(new JSONObject(savedSt)); } catch (Exception ignored) { }
            if (isSolo()) clampState();
        }
        savedSt = null;
        if (isEdit() || isMesa()) buildEdit(); else buildMain();
        keepClearOfCutout(root);
        // en el PC también: un teléfono se puede conectar como "Mesa del PC" (opcional)
        if (!isSolo() || desk) { LinkService.start(this, role); LinkService.attach(this); }
        // principal o mesa del PC que nunca se ha conectado: con quién, apenas parte
        if ((isView() || isMesa()) && prefs.getString("last:" + role, null) == null)
            ui.postDelayed(() -> { if (visible && !connected && links == null) connectionDialog(); }, 900);
        ui.postDelayed(() -> Crash.showIfAny(this), 800);
        Sounds.onChange = () -> { if (tl != null) tl.invalidate(); };
        Sounds.warm(this, doc);
        Images.init(this);
        Images.onChange = () -> { if (stage != null) stage.invalidate(); if (mini != null) mini.invalidate();
            if (previewView != null) previewView.invalidate(); };
        askPermissions();
        if (!isEdit()) Updater.checkQuiet(this);
        refreshAll();
    }

    /** Avisos (Android 13+) y, en el extendido, "mostrar sobre otras apps" para que la mesa aparezca sola. */
    private void askPermissions() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && !isSolo()
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 5);
        if (isEdit() && xiaomi() && !prefs.getBoolean("miuiAsked", false)) {
            prefs.edit().putBoolean("miuiAsked", true).putBoolean("overlayAsked", true).apply();
            permsDialog();
            return;
        }
        if (isEdit() && !android.provider.Settings.canDrawOverlays(this) && !prefs.getBoolean("overlayAsked", false)) {
            prefs.edit().putBoolean("overlayAsked", true).apply();
            new AlertDialog.Builder(this, Theme.dialog())
                    .setTitle("Mesa automática")
                    .setMessage("Para que la mesa de trabajo aparezca sola cuando abras DUAL Motion en el principal, "
                            + "Android pide permitir \"Mostrar sobre otras apps\" para DUAL Motion en este teléfono.")
                    .setNegativeButton("Ahora no", null)
                    .setPositiveButton("Abrir ajustes", (d, w) -> {
                        try {
                            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception ignored) { }
                    }).show();
        }
    }

    static boolean xiaomi() {
        String m = (android.os.Build.MANUFACTURER + " " + android.os.Build.BRAND).toLowerCase(Locale.ROOT);
        return m.contains("xiaomi") || m.contains("redmi") || m.contains("poco");
    }

    /** Lo que hace falta en este teléfono para que la mesa aparezca sola (y no se corte la conexión). */
    private void permsDialog() {
        boolean mi = xiaomi();
        String msg = (isView() ? "Esto se revisa en el EXTENDIDO (el de la mesa). En este teléfono basta con permitir los avisos.\n\n" : "")
                + "Para que la mesa aparezca sola al abrir DUAL Motion en el principal:\n\n"
                + "• Mostrar sobre otras apps: " + (android.provider.Settings.canDrawOverlays(this) ? "listo ✓" : "falta") + "\n"
                + (mi ? "• Xiaomi: en Otros permisos, activa \"Mostrar ventanas emergentes mientras se ejecuta en segundo plano\" "
                        + "y \"Mostrar en pantalla de bloqueo\".\n• Xiaomi: activa el Inicio automático.\n"
                        + "• Ahorro de batería de la app: Sin restricciones.\n" : "")
                + "\nSi aun así no aparece, en el extendido sale un aviso de DUAL Motion para tocar.";
        AlertDialog.Builder b = new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Permisos para la mesa").setMessage(msg)
                .setNegativeButton("Cerrar", null);
        b.setPositiveButton(mi ? "Otros permisos" : "Mostrar sobre otras apps", (d, w) -> {
            Intent i;
            if (mi) i = new Intent("miui.intent.action.APP_PERM_EDITOR")
                    .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                    .putExtra("extra_pkgname", getPackageName());
            else i = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
            openOr(i);
        });
        b.setNeutralButton(mi ? "Inicio automático" : "Ajustes de la app", (d, w) -> {
            Intent i = mi ? new Intent().setComponent(new android.content.ComponentName("com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity")) : null;
            openOr(i);
        });
        b.show();
    }

    /** Abre ese ajuste; si el teléfono no lo tiene, la ficha de la app. */
    private void openOr(Intent i) {
        try { if (i != null) { startActivity(i); return; } } catch (Exception ignored) { }
        try { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }
        catch (Exception ignored) { }
    }

    private boolean isView() { return VIEW.equals(role); }
    private boolean isEdit() { return EDIT.equals(role); }
    private boolean isSolo() { return SOLO.equals(role); }
    private boolean isMesa() { return MESA.equals(role); }

    /**
     * DUAL Motion para Windows (la misma pantalla, compilada en el escritorio): un solo equipo, pero acostado y con
     * la mesa al centro, en vez de "mitad y mitad". En el teléfono siempre es false.
     */
    static boolean desk;

    /** Un solo teléfono: siempre parado, mitad y mitad (arriba lo del principal, abajo la mesa). */
    private boolean half() { return isSolo() && !desk; }

    @Override protected void onResume() { super.onResume(); hideBars(); keepStage = false; }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        if (role == null) return;
        ui.post(this::onDevices); // si alguien pidió conectarse mientras no se veía
        if (isEdit()) { send("moVis", "on", true); LinkService.cancelStageNotice(this); }
        else if (isView() && connected) askStage();
    }

    /**
     * Principal: pide la mesa al extendido y lo vuelve a pedir si no aparece (en algunos teléfonos la primera vez
     * se bloquea); si tampoco, avisa.
     */
    private void askStage() {
        send("moShow");
        ui.removeCallbacks(stageRetry);
        stageTries = 0;
        ui.postDelayed(stageRetry, 2500);
    }

    /** Botón "⇪ Mesa": trae la mesa al frente en el extendido aunque se haya quedado en el escritorio. */
    private void bringStage() {
        if (!connected) { Ui.toast(this, "Sin conexión con el extendido"); return; }
        send("moShow", "force", true);
        ui.removeCallbacks(stageRetry);
        stageTries = 0;
        stageShown = false;
        ui.postDelayed(stageRetry, 2500);
        Ui.toast(this, "Trayendo la mesa al frente…");
    }

    private int stageTries;
    private final Runnable stageRetry = new Runnable() {
        @Override public void run() {
            if (!visible || !connected || stageShown || !isView()) return;
            if (++stageTries <= 2) { send("moShow"); ui.postDelayed(this, 2500); }
            else Ui.toast(MotionActivity.this, "La mesa no se abrió sola: en el extendido toca el aviso de DUAL Motion (☰ › Permisos en Xiaomi)");
        }
    };

    @Override protected void onStop() {
        super.onStop();
        visible = false;
        if (role == null) return;
        if (!isEdit() && !isMesa()) saveFileNow(true); // a segundo plano: queda guardado en el archivo
        if (isEdit()) send("moVis", "on", false);
        // el principal se fue a segundo plano: la mesa se esconde (no si solo se abrió un selector o un permiso)
        else if (isView() && connected && !keepStage && !isChangingConfigurations()) send("moHide");
    }

    @Override public void startActivityForResult(Intent i, int code, Bundle opts) {
        keepStage = true;
        super.startActivityForResult(i, code, opts);
    }

    @Override public void startActivity(Intent i) {
        keepStage = true;
        super.startActivity(i);
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) hideBars(); }

    @Override protected void onPause() {
        super.onPause();
        if (role == null) return;
        if (!isView() && !isMesa()) snapshot(false);
        if (!isEdit() && !isMesa()) saveState();
        if (recorder != null && recStop != null) recStop.run(); // se fue de la app: se guarda lo grabado
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        stopPlay(false);
        if (links != null) links.close();
        LinkService.detach(this);
    }

    /** Teclado físico: Enter o espacio prueban aquí; "," y "." retroceden y avanzan un fotograma (como Flash). */
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        int k = e.getKeyCode();
        boolean typing = getCurrentFocus() instanceof EditText;
        if (stage != null && (k == android.view.KeyEvent.KEYCODE_SHIFT_LEFT || k == android.view.KeyEvent.KEYCODE_SHIFT_RIGHT))
            stage.shiftKey(e.getAction() == android.view.KeyEvent.ACTION_DOWN);
        // mantener presionado el espacio = la mano (mover la mesa); al soltarlo vuelve la herramienta de antes
        if (k == android.view.KeyEvent.KEYCODE_SPACE && role != null && !isMesa() && !typing && !previewOpen()) {
            if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                if (spaceTool < 0) { spaceTool = st.tool; if (st.tool != State.HAND) setTool(State.HAND); }
            } else if (e.getAction() == android.view.KeyEvent.ACTION_UP && spaceTool >= 0) {
                int back = spaceTool;
                spaceTool = -1;
                if (st.tool == State.HAND && back != State.HAND) setTool(back);
            }
            return true;
        }
        // flechas con algo seleccionado: lo mueven 1 punto (con Mayús, 10). Al mantenerla se repite.
        if (!typing && role != null && !isMesa() && (selN > 0 || st.tool == State.FREE) && e.getAction() == android.view.KeyEvent.ACTION_DOWN
                && k >= android.view.KeyEvent.KEYCODE_DPAD_UP && k <= android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
            int d = e.isShiftPressed() ? 10 : 1;
            int dx = k == android.view.KeyEvent.KEYCODE_DPAD_LEFT ? -d : k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT ? d : 0;
            int dy = k == android.view.KeyEvent.KEYCODE_DPAD_UP ? -d : k == android.view.KeyEvent.KEYCODE_DPAD_DOWN ? d : 0;
            cmd("nudge:" + dx + ":" + dy);
            return true;
        }
        if (!typing && role != null && !isMesa() && e.getAction() == android.view.KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            switch (k) {
                case android.view.KeyEvent.KEYCODE_ENTER:
                case android.view.KeyEvent.KEYCODE_NUMPAD_ENTER:
                case android.view.KeyEvent.KEYCODE_SPACE:
                    if (movieMode) pauseMovie(); else if (previewOpen()) { if (playing) pausePreview(); else resumePreview(); } else playHere();
                    return true;
                case android.view.KeyEvent.KEYCODE_COMMA:
                    if (!isEdit()) { select(st.layer, Math.max(0, st.frame - 1)); return true; }
                    break;
                case android.view.KeyEvent.KEYCODE_PERIOD:
                    if (!isEdit()) { select(st.layer, st.frame + 1); return true; }
                    break;
            }
            if (!isEdit() && shortcut(e)) return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /**
     * Atajos de teclado como en Flash (con teclado: en el PC o un teléfono/tablet con teclado): Ctrl+Z / Ctrl+Y
     * deshacer y rehacer, Ctrl+S guardar, Ctrl+O abrir, Ctrl+X / C / V cortar, copiar y pegar, F5 / Mayús+F5 fotograma, F6 clave, F7 clave vacío, Mayús+F6 quitar clave,
     * Supr borrar lo elegido, Enter probar y las letras de las herramientas (V, A, Q, P, T, N, R, O, Y, B, K, S, I,
     * E, H).
     */
    /** Herramienta que había antes de mantener el espacio (-1 = el espacio no está presionado). */
    private int spaceTool = -1;

    private boolean shortcut(android.view.KeyEvent e) {
        int k = e.getKeyCode();
        if (e.isCtrlPressed()) {
            switch (k) {
                case android.view.KeyEvent.KEYCODE_Z: request(op(e.isShiftPressed() ? "redo" : "undo")); return true;
                case android.view.KeyEvent.KEYCODE_Y: request(op("redo")); return true;
                case android.view.KeyEvent.KEYCODE_S: Files.save(this, e.isShiftPressed()); return true;
                case android.view.KeyEvent.KEYCODE_O: Files.open(this); return true;
                case android.view.KeyEvent.KEYCODE_X: editCut(); return true;
                case android.view.KeyEvent.KEYCODE_C: editCopy(); return true;
                case android.view.KeyEvent.KEYCODE_V: editPaste(); return true;
            }
            return false;
        }
        switch (k) {
            case android.view.KeyEvent.KEYCODE_F5: frameOp(e.isShiftPressed() ? "delFrame" : "frame", false); return true;
            case android.view.KeyEvent.KEYCODE_F6: case android.view.KeyEvent.KEYCODE_F7:
                frameOp(e.isShiftPressed() ? "clearKey" : "key", k == android.view.KeyEvent.KEYCODE_F7);
                return true;
            case android.view.KeyEvent.KEYCODE_FORWARD_DEL: case android.view.KeyEvent.KEYCODE_DEL: cmd("delSel"); return true;
        }
        if (e.isShiftPressed() || e.isAltPressed()) return false;
        int[][] tools = {{android.view.KeyEvent.KEYCODE_V, State.SEL}, {android.view.KeyEvent.KEYCODE_A, State.SUB},
                {android.view.KeyEvent.KEYCODE_Q, State.FREE}, {android.view.KeyEvent.KEYCODE_P, State.PEN},
                {android.view.KeyEvent.KEYCODE_T, State.TEXT}, {android.view.KeyEvent.KEYCODE_N, State.LINE},
                {android.view.KeyEvent.KEYCODE_R, State.RECT}, {android.view.KeyEvent.KEYCODE_O, State.OVAL},
                {android.view.KeyEvent.KEYCODE_Y, State.PENCIL}, {android.view.KeyEvent.KEYCODE_B, State.BRUSH},
                {android.view.KeyEvent.KEYCODE_K, State.BUCKET}, {android.view.KeyEvent.KEYCODE_S, State.INK},
                {android.view.KeyEvent.KEYCODE_I, State.DROPPER}, {android.view.KeyEvent.KEYCODE_E, State.ERASER},
                {android.view.KeyEvent.KEYCODE_H, State.HAND}};
        for (int[] t : tools) if (t[0] == k) { setTool(t[1]); return true; }
        return false;
    }

    @Override public void onBackPressed() {
        if (movieMode) { stopMovie(); return; }
        if (scenesOpen()) { closeScenes(); return; }
        if (playing && !previewOpen() && !isEdit()) { stopHere(); return; }
        if (previewLayer != null && previewLayer.getVisibility() == View.VISIBLE) { closePreview(); return; }
        // en el PC, Esc es el "atrás" del teléfono: cierra lo que esté abierto, pero nunca el programa
        // (se cierra con la X o Archivo › Cerrar, que preguntan)
        if (desk) { if (stage != null) { stage.clearSel(); stage.invalidate(); } return; }
        super.onBackPressed();
    }

    @SuppressWarnings("deprecation")
    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    int dp(float v) { return Ui.dp(this, v); }

    // ================================================================ elegir el papel de este teléfono
    private void chooseRole() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Ui.WORK);
        box.setPadding(dp(24), dp(16), dp(24), dp(16));
        TextView t = Ui.label(this, "DUAL Motion", 30, 0xFFFFFFFF);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        TextView q = Ui.label(this, "¿Qué es este teléfono?", 16, 0xFFFFFFFF);
        q.setGravity(Gravity.CENTER);
        q.setPadding(0, dp(4), 0, dp(16));
        box.addView(q);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        row.addView(roleCard("Principal", "Arriba: herramientas, línea de tiempo y vista previa", VIEW, true));
        row.addView(roleCard("Extendido", "Abajo: la mesa de trabajo para dibujar", EDIT, false));
        row.addView(roleCard("Un solo teléfono", "Parado: arriba herramientas, abajo la mesa", SOLO, false));
        row.addView(roleCard("Mesa del PC", "Dibujar aquí con DUAL Motion abierto en Windows (mismo WiFi)", MESA, false));
        box.addView(row);
        setContentView(box);
    }

    private View roleCard(String title, String sub, final String r, boolean orange) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(16), dp(18), dp(16), dp(18));
        Ui.panel(c, orange ? Ui.orange(this) : Ui.glass(this));
        TextView a = Ui.label(this, title, 20, orange ? 0xFFFFFFFF : Ui.INK);
        a.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        a.setGravity(Gravity.CENTER);
        TextView b = Ui.label(this, sub, 13, orange ? 0xFFFFFFFF : Ui.INK2);
        b.setGravity(Gravity.CENTER);
        c.addView(a);
        c.addView(b);
        c.setOnClickListener(v -> { prefs.edit().putString("role", r).apply(); recreate(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(170), dp(140));
        lp.setMargins(dp(8), 0, dp(8), 0);
        c.setLayoutParams(lp);
        return c;
    }

    // ================================================================ tema de la interfaz
    private void themeMenu() {
        String[] it = new String[Theme.NAMES.length];
        for (int i = 0; i < it.length; i++) it[i] = (i == Theme.current ? "● " : "○ ") + Theme.NAMES[i] + "  ·  " + Theme.HINTS[i];
        new AlertDialog.Builder(this, Theme.dialog()).setTitle("Tema de la interfaz")
                .setItems(it, (d, w) -> useTheme(w))
                .setNegativeButton("Cerrar", null).show();
    }

    /** Cambia el tema y arma de nuevo la pantalla; el documento, lo elegido y el deshacer siguen como estaban. */
    void useTheme(int t) {
        if (t == Theme.current) return;
        if (playing) stopHere();
        Theme.save(prefs, t);
        Theme.apply(this, t);
        StageView old = stage;
        scenesLayer = null; // se arma al abrirlo
        scenesBody = null;
        if (isEdit() || isMesa()) buildEdit(); else buildMain();
        if (old != null && stage != null) stage.takeFrom(old);
        keepClearOfCutout(root);
        hideBars();
        if (tl != null) ui.post(() -> tl.ensureVisible(st.frame));
        refreshAll();
    }

    // ================================================================ armar pantallas
    /** Extendido: solo la mesa de trabajo. */
    private void buildEdit() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.WORK);
        stage = new StageView(this, this);
        root.addView(stage, new FrameLayout.LayoutParams(-1, -1));
        addStageBar(root);
        setContentView(root);
    }

    /**
     * Botonera chica sobre la mesa (a la derecha): deshacer, rehacer, probar aquí, copiar y pegar fotogramas.
     * Así esas acciones están a mano mientras se dibuja, y la barra del principal no se llena.
     */
    private void addStageBar(FrameLayout box) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(4), dp(4), dp(4), dp(4));
        Ui.panel(row, Ui.glass(this));
        int s = isSolo() ? dp(34) : dp(42);
        // columna de lo seleccionado (ordenar y borrar), a la izquierda de la de siempre
        String[][] selItems = {
                {"⏫", "Traer al frente lo seleccionado"}, {"▲", "Subir un lugar lo seleccionado"},
                {"▼", "Bajar un lugar lo seleccionado"}, {"⏬", "Enviar al fondo lo seleccionado"},
                {"🗑", "Borrar lo seleccionado"}};
        Runnable[] selActs = {() -> cmd("front"), () -> cmd("up"), () -> cmd("down"), () -> cmd("back"), () -> cmd("delSel")};
        row.addView(stageColumn(selItems, selActs, s));
        String[][] items = {
                {"↶", "Deshacer"}, {"↷", "Rehacer"},
                {"⏯", "Probar aquí: reproduce en la mesa con sonido; toca otra vez para parar"},
                {"⧉", "Copiar lo seleccionado o, si no hay nada, el fotograma (para varios: mantén presionado un fotograma en la línea de tiempo)"},
                {"📋", "Pegar lo copiado en el fotograma elegido"}};
        Runnable[] acts = {
                () -> request(op("undo")), () -> request(op("redo")), this::playHere,
                this::editCopy, this::editPaste};
        LinearLayout col = stageColumn(items, acts, s);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = dp(4);
        row.addView(col, clp);
        // se pliega a una pestañita AL COSTADO (encima la haría más alta y en pantallas bajas se cortaban ↶ ↷);
        // plegada deja a la vista solo deshacer y rehacer. Si no cabe de alto, se desliza en vez de cortarse.
        final android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(false);
        sv.addView(row);
        final LinearLayout mini = new LinearLayout(this); // lo que queda plegada: ↶ ↷
        mini.setOrientation(LinearLayout.VERTICAL);
        mini.setPadding(dp(4), dp(4), dp(4), dp(4));
        Ui.panel(mini, Ui.glass(this));
        String[][] miniItems = {{"↶", "Deshacer"}, {"↷", "Rehacer"}};
        Runnable[] miniActs = {() -> request(op("undo")), () -> request(op("redo"))};
        mini.addView(stageColumn(miniItems, miniActs, s));
        final LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setGravity(Gravity.CENTER_VERTICAL);
        final TextView fold = Ui.label(this, "", 15, Ui.INK);
        fold.setGravity(Gravity.CENTER);
        Ui.panel(fold, Ui.glass(this));
        wrap.addView(fold, lpMargins(dp(26), dp(48), 0, 0, dp(4), 0));
        wrap.addView(mini, new LinearLayout.LayoutParams(-2, -2));
        wrap.addView(sv, new LinearLayout.LayoutParams(-2, -2));
        final Runnable look = () -> {
            boolean min = prefs.getBoolean("barMin", false);
            sv.setVisibility(min ? View.GONE : View.VISIBLE);
            mini.setVisibility(min ? View.VISIBLE : View.GONE);
            fold.setText(min ? "◂" : "▸");
            fold.setContentDescription(min ? "Mostrar todos los botones de la mesa" : "Plegar los botones de la mesa");
        };
        fold.setOnClickListener(v -> { prefs.edit().putBoolean("barMin", !prefs.getBoolean("barMin", false)).apply(); look.run(); });
        look.run();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL);
        lp.rightMargin = dp(8);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(4);
        box.addView(wrap, lp);
    }

    private LinearLayout stageColumn(String[][] items, Runnable[] acts, int s) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER_HORIZONTAL);
        for (int i = 0; i < items.length; i++) {
            TextView t = Ui.sym(this, items[i][0], items[i][1], acts[i]);
            t.setTextSize(isSolo() ? 16 : 20);
            b.addView(t, lpMargins(s, s, 0, i == 0 ? 0 : dp(4), 0, 0));
        }
        return b;
    }

    /** Principal y modo solo: herramientas | línea de tiempo (+ mesa en solo) | propiedades. */
    private void buildMain() {
        // la orientación va con el modo: "mitad y mitad" parado; lo demás, acostado
        setRequestedOrientation(half() ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        if (half()) { buildHalf(); return; }
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.WORK);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(dp(8), dp(8), dp(8), dp(8));
        root.addView(row, new FrameLayout.LayoutParams(-1, -1));

        row.addView(buildTools(), new LinearLayout.LayoutParams(dp(104), -1));

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -1, 1);
        clp.setMargins(dp(8), 0, dp(8), 0);
        row.addView(center, clp);

        // encabezado: escena, conexión
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(6), 0, dp(6), dp(4));
        docLabel = Ui.label(this, "", 14, 0xFFFFFFFF);
        docLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        docLabel.setSingleLine(true);
        docLabel.setOnClickListener(v -> { if (st.inSymbol()) exitSymbol(); else openScenes(); });
        head.addView(docLabel, new LinearLayout.LayoutParams(0, -2, 1));
        if (desk) { // en el PC, aquí va la barra de notificaciones: qué está haciendo y qué aparato está conectado
            docLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
            noticeBar = new Notice.Bar(this, docLabel.getCurrentTextColor(), this::idleText, this::unsaved, this::dualShown);
            noticeBar.setOnClickListener(v -> { if (!Notice.tapped()) connectionDialog(); });
            head.addView(noticeBar, new LinearLayout.LayoutParams(0, dp(28), 2));
        } else {
            connLabel = Ui.label(this, isSolo() ? "Un solo teléfono" : "Buscando el extendido…", 13, 0xFFFFFFFF);
            connLabel.setOnClickListener(v -> {
                if (isView() && connected && !stageShown) { askStage(); Ui.toast(this, "Mostrando la mesa en el extendido…"); }
                else connectionDialog();
            });
            head.addView(connLabel);
        }
        if (isView()) {
            TextView front = Ui.label(this, "⇪ Mesa", 13, 0xFFFFFFFF);
            front.setGravity(Gravity.CENTER);
            front.setPadding(dp(8), 0, dp(8), 0);
            GradientDrawable fb = new GradientDrawable();
            fb.setColor(0x33FFFFFF);
            fb.setStroke(dp(1), 0x66FFFFFF);
            fb.setCornerRadius(dp(8));
            front.setBackground(fb);
            front.setOnClickListener(v -> bringStage());
            head.addView(front, lpMargins(-2, dp(30), dp(8), 0, 0, 0));
        }
        head.addView(new Ui.AeroClose(this, this::askQuit), lpMargins(dp(34), dp(34), dp(8), 0, 0, 0));
        center.addView(head);
        if (desk && deskMenu != null) center.addView(deskMenu.apply(this), lpMargins(-1, dp(26), 0, 0, 0, dp(4)));

        // línea de tiempo
        tl = new TimelineView(this, this);
        FrameLayout tlBox = new FrameLayout(this);
        Ui.panel(tlBox, Ui.glass(this));
        tlBox.setPadding(dp(2), dp(2), dp(2), dp(2));
        tlBox.addView(tl, new FrameLayout.LayoutParams(-1, -1));
        center.addView(tlBox, new LinearLayout.LayoutParams(-1, 0, isSolo() ? (desk ? 0.3f : 0.42f) : 1));

        // reproducción (como el control de video de ChronOS), encima de las herramientas de fotograma
        player = new PlayerBar(this, this);
        center.addView(player, lpMargins(-1, dp(52), 0, dp(6), 0, 0));
        center.addView(buildControls(), lpMargins(-1, dp(46), 0, dp(6), 0, 0));

        if (isSolo()) {
            stage = new StageView(this, this);
            FrameLayout sBox = new FrameLayout(this);
            Ui.panel(sBox, Ui.glass(this));
            sBox.addView(stage, new FrameLayout.LayoutParams(-1, -1));
            addStageBar(sBox);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, 0, desk ? 0.7f : 0.58f);
            slp.setMargins(0, dp(6), 0, 0);
            center.addView(sBox, slp);
        }

        row.addView(buildProps(), new LinearLayout.LayoutParams(dp(206), -1));

        buildPreview();
        setContentView(root);
    }

    /**
     * Mitad y mitad (un teléfono parado): la mitad de arriba es el principal en angosto (herramientas en una tira,
     * pestañas Línea de tiempo / Propiedades, reproducción y herramientas de fotograma) y la de abajo, la mesa.
     */
    private void buildHalf() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.WORK);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(6), dp(6), dp(6), dp(6));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        col.addView(top, new LinearLayout.LayoutParams(-1, 0, 1));

        // encabezado: escena (tocar = volver de un símbolo), pestañas y cerrar
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(4), 0, dp(4), dp(4));
        docLabel = Ui.label(this, "", 13, 0xFFFFFFFF);
        docLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        docLabel.setSingleLine(true);
        docLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        docLabel.setOnClickListener(v -> { if (st.inSymbol()) exitSymbol(); else openScenes(); });
        head.addView(docLabel, new LinearLayout.LayoutParams(0, -2, 1));
        final TextView tabT = tab("Línea de tiempo"), tabP = tab("Propiedades");
        head.addView(tabT, lpMargins(-2, dp(30), dp(4), 0, 0, 0));
        head.addView(tabP, lpMargins(-2, dp(30), dp(4), 0, 0, 0));
        TextView pan = tab("⤢");
        pan.setTextSize(16);
        pan.setContentDescription("Paneles: elegir cuánto espacio deja a la mesa");
        GradientDrawable pg = new GradientDrawable();
        pg.setCornerRadius(dp(15));
        pg.setColor(0x33FFFFFF);
        pan.setBackground(pg);
        pan.setTextColor(0xFFFFFFFF);
        pan.setOnClickListener(v -> panelsMenu(v));
        head.addView(pan, lpMargins(-2, dp(30), dp(4), 0, 0, 0));
        head.addView(new Ui.AeroClose(this, this::askQuit), lpMargins(dp(34), dp(34), dp(8), 0, 0, 0));
        top.addView(head);

        // herramientas en una tira que se desliza
        android.widget.HorizontalScrollView ts = new android.widget.HorizontalScrollView(this);
        ts.setHorizontalScrollBarEnabled(false);
        Ui.panel(ts, Ui.orange(this));
        LinearLayout strip = new LinearLayout(this);
        strip.setPadding(dp(4), dp(2), dp(4), dp(2));
        ts.addView(strip);
        toolBtns = new Ui.ToolButton[State.TOOLS];
        for (int i = 0; i < State.TOOLS; i++) {
            final int tool = State.ORDER[i];
            Ui.ToolButton tb = new Ui.ToolButton(this, tool);
            tb.setOnClickListener(v -> setTool(tool));
            if (tool == State.BUCKET) tb.setOnLongClickListener(v -> { setTool(State.BUCKET); showProps(true); return true; });
            toolBtns[tool] = tb;
            strip.addView(tb, new LinearLayout.LayoutParams(dp(46), dp(44)));
        }
        top.addView(ts, new LinearLayout.LayoutParams(-1, dp(50)));

        // contenido: línea de tiempo o propiedades
        FrameLayout content = new FrameLayout(this);
        tl = new TimelineView(this, this);
        tlBox = new FrameLayout(this);
        Ui.panel(tlBox, Ui.glass(this));
        tlBox.setPadding(dp(2), dp(2), dp(2), dp(2));
        tlBox.addView(tl, new FrameLayout.LayoutParams(-1, -1));
        content.addView(tlBox, new FrameLayout.LayoutParams(-1, -1));
        propsView = buildProps();
        content.addView(propsView, new FrameLayout.LayoutParams(-1, -1));
        top.addView(content, lpMargins(-1, 0, 0, dp(6), 0, 0));
        ((LinearLayout.LayoutParams) content.getLayoutParams()).weight = 1;
        // en "solo herramientas", tocar una pestaña vuelve a mostrar todo con esa pestaña
        tabT.setOnClickListener(v -> { if (panelLvl != 0) setPanels(0); showProps(false); });
        tabP.setOnClickListener(v -> { if (panelLvl != 0) setPanels(0); showProps(true); });
        tabs = new TextView[]{tabT, tabP};
        halfTop = top;
        halfContent = content;

        player = new PlayerBar(this, this);
        top.addView(player, lpMargins(-1, dp(52), 0, dp(6), 0, 0));
        android.widget.HorizontalScrollView cs = new android.widget.HorizontalScrollView(this);
        cs.setHorizontalScrollBarEnabled(false);
        cs.addView(buildControls());
        top.addView(cs, lpMargins(-1, dp(46), 0, dp(6), 0, 0));
        halfCtl = cs;

        // mitad de abajo: la mesa
        stage = new StageView(this, this);
        FrameLayout sBox = new FrameLayout(this);
        Ui.panel(sBox, Ui.glass(this));
        sBox.addView(stage, new FrameLayout.LayoutParams(-1, -1));
        addStageBar(sBox);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, 0, 1);
        slp.setMargins(0, dp(6), 0, 0);
        col.addView(sBox, slp);
        // mesa completa: un botón flotante en la esquina de la mesa trae los paneles de vuelta
        panelsBack = Ui.label(this, "⤡ Paneles", 13, 0xFFFFFFFF);
        panelsBack.setGravity(Gravity.CENTER);
        panelsBack.setPadding(dp(10), 0, dp(10), 0);
        GradientDrawable bb = new GradientDrawable();
        bb.setCornerRadius(dp(15));
        bb.setColor(0xCC333333);
        panelsBack.setBackground(bb);
        panelsBack.setOnClickListener(v -> panelsMenu(v));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, dp(32), Gravity.TOP | Gravity.START);
        blp.setMargins(dp(8), dp(8), 0, 0);
        sBox.addView(panelsBack, blp);

        showProps(false);
        setPanels(prefs.getInt("panelLvl", 0));
        buildPreview();
        setContentView(root);
    }

    private FrameLayout tlBox;
    private View propsView;
    private TextView[] tabs;

    // ---- paneles a voluntad (un solo teléfono): 0 todo, 1 solo herramientas, 2 mesa completa
    private int panelLvl;
    private LinearLayout halfTop;
    private View halfContent, halfCtl;
    private TextView panelsBack;
    private static final String[] PANEL_NAMES = {"Todo a la vista", "Solo herramientas (más mesa)", "Mesa completa (solo dibujar)"};

    private void panelsMenu(View anchor) {
        android.widget.PopupMenu pm = new android.widget.PopupMenu(this, anchor);
        for (int i = 0; i < 3; i++) pm.getMenu().add(0, i, i, (i == panelLvl ? "● " : "○ ") + PANEL_NAMES[i]);
        pm.setOnMenuItemClickListener(it -> { setPanels(it.getItemId()); return true; });
        pm.show();
    }

    /** Cuánto espacio dejan los paneles a la mesa; se recuerda. */
    private void setPanels(int lvl) {
        if (halfTop == null) return;
        panelLvl = Math.max(0, Math.min(2, lvl));
        prefs.edit().putInt("panelLvl", panelLvl).apply();
        boolean all = panelLvl == 0;
        halfContent.setVisibility(all ? View.VISIBLE : View.GONE);
        player.setVisibility(all ? View.VISIBLE : View.GONE);
        halfCtl.setVisibility(all ? View.VISIBLE : View.GONE);
        halfTop.setVisibility(panelLvl == 2 ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) halfTop.getLayoutParams();
        lp.height = all ? 0 : -2; // arriba: la mitad, o solo lo que ocupe la tira de herramientas
        lp.weight = all ? 1 : 0;
        halfTop.setLayoutParams(lp);
        if (tabs != null) for (TextView t : tabs) t.setAlpha(all ? 1f : 0.75f);
        panelsBack.setVisibility(panelLvl == 2 ? View.VISIBLE : View.GONE);
        if (panelLvl == 2) Ui.toast(this, "Mesa completa: toca \"⤡ Paneles\" para volver");
    }

    private TextView tab(String name) {
        TextView t = Ui.label(this, name, 12, Ui.INK);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), 0, dp(10), 0);
        return t;
    }

    /** Mitad y mitad: muestra las propiedades (colores, grosor, opciones) o la línea de tiempo. */
    private void showProps(boolean on) {
        if (tabs == null) return;
        propsView.setVisibility(on ? View.VISIBLE : View.GONE);
        tlBox.setVisibility(on ? View.GONE : View.VISIBLE);
        for (int i = 0; i < 2; i++) {
            boolean sel = (i == 1) == on;
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(15));
            g.setColor(sel ? Ui.PAPER : 0x33FFFFFF);
            tabs[i].setBackground(g);
            tabs[i].setTextColor(sel ? Ui.INK : 0xFFFFFFFF);
        }
    }

    /**
     * Notch y cámara: el contenido se corre para no quedar debajo; ese espacio queda vacío (solo el fondo).
     * En el modo de un solo teléfono (parado) siempre se deja al menos una franja arriba, porque algunos
     * teléfonos no informan la cámara perforada.
     */
    private void keepClearOfCutout(final View v) {
        if (v == null) return;
        final int bl = v.getPaddingLeft(), bt = v.getPaddingTop(), br = v.getPaddingRight(), bb = v.getPaddingBottom();
        v.setOnApplyWindowInsetsListener((view, in) -> {
            int l = 0, t = 0, r = 0, b = 0;
            android.view.DisplayCutout dc = in.getDisplayCutout();
            if (dc != null) { l = dc.getSafeInsetLeft(); t = dc.getSafeInsetTop(); r = dc.getSafeInsetRight(); b = dc.getSafeInsetBottom(); }
            if (half()) t = Math.max(t, dp(28));
            view.setPadding(bl + l, bt + t, br + r, bb + b);
            return in;
        });
        v.requestApplyInsets();
    }

    private static LinearLayout.LayoutParams lpMargins(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.setMargins(l, t, r, b);
        return lp;
    }

    private View buildTools() {
        ScrollView sv = new ScrollView(this);
        Ui.panel(sv, Ui.orange(this));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(4), dp(6), dp(4), dp(6));
        sv.addView(col);
        toolBtns = new Ui.ToolButton[State.TOOLS];
        LinearLayout line = null;
        for (int i = 0; i < State.TOOLS; i++) {
            if (i % 2 == 0) {
                line = new LinearLayout(this);
                col.addView(line, new LinearLayout.LayoutParams(-1, dp(46)));
            }
            final int tool = State.ORDER[i];
            Ui.ToolButton tb = new Ui.ToolButton(this, tool);
            tb.setOnClickListener(v -> setTool(tool));
            if (tool == State.BUCKET) tb.setOnLongClickListener(v -> { setTool(State.BUCKET); Ui.toast(this, "Opciones del cubo en el panel de la derecha"); return true; });
            toolBtns[tool] = tb;
            line.addView(tb, new LinearLayout.LayoutParams(0, -1, 1));
        }
        if (!desk) return sv;
        // en el PC, al pie y sin llamar la atención: la versión del programa
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(LinearLayout.VERTICAL);
        Ui.panel(all, Ui.orange(this));
        sv.setBackground(null);
        all.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView ver = Ui.label(this, "v" + Updater.installed(this), 10, Ui.TOOL_INK);
        ver.setAlpha(0.6f);
        ver.setGravity(Gravity.CENTER);
        ver.setSingleLine(true);
        ver.setContentDescription("Versión de DUAL Motion");
        ver.setOnClickListener(v -> about());
        all.addView(ver, new LinearLayout.LayoutParams(-1, dp(24)));
        return all;
    }

    /** Cubo de pintura: cerrar huecos (como en Flash). */
    // ---- opciones del cubo (como el balde de DUAL-Draw): tolerancia, huecos y qué capas mira
    private LinearLayout bucketBox;
    private TextView tolL, gapL, allL;

    private View buildBucketBox() {
        bucketBox = new LinearLayout(this);
        bucketBox.setOrientation(LinearLayout.VERTICAL);
        bucketBox.setPadding(0, dp(8), 0, 0);
        LinearLayout r1 = new LinearLayout(this);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        tolL = Ui.label(this, "", 12, Ui.INK2);
        r1.addView(tolL, new LinearLayout.LayoutParams(0, -2, 1));
        addBtn(r1, "−", "Menos tolerancia: solo el mismo color exacto", () -> setFillOpts(st.tol - 8, st.gap, st.fillAll));
        addBtn(r1, "+", "Más tolerancia: acepta colores parecidos", () -> setFillOpts(st.tol + 8, st.gap, st.fillAll));
        bucketBox.addView(r1);
        LinearLayout r2 = new LinearLayout(this);
        r2.setGravity(Gravity.CENTER_VERTICAL);
        r2.setPadding(0, dp(4), 0, 0);
        gapL = Ui.label(this, "", 12, Ui.INK2);
        r2.addView(gapL, new LinearLayout.LayoutParams(0, -2, 1));
        addBtn(r2, "−", "Cerrar huecos más chicos", () -> setFillOpts(st.tol, st.gap - 1, st.fillAll));
        addBtn(r2, "+", "Cerrar huecos más grandes entre las líneas", () -> setFillOpts(st.tol, st.gap + 1, st.fillAll));
        bucketBox.addView(r2);
        allL = Ui.sym(this, "", "Si el cubo mira solo esta capa o todo lo que se ve", () -> setFillOpts(st.tol, st.gap, !st.fillAll));
        allL.setTextSize(12);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, dp(36));
        alp.topMargin = dp(4);
        bucketBox.addView(allL, alp);
        return bucketBox;
    }

    // ---- modos del pincel y del borrador (como en Flash)
    private LinearLayout brushBox, eraseBox;
    private TextView[] brushBtns, eraseBtns;

    private LinearLayout modeBox(String title, String[] names, final boolean brush) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(8), 0, 0);
        box.addView(Ui.label(this, title, 12, Ui.INK2));
        TextView[] btns = new TextView[names.length];
        LinearLayout row = null;
        for (int i = 0; i < names.length; i++) {
            if (i % 2 == 0) { row = new LinearLayout(this); box.addView(row); }
            final int mode = i;
            TextView t = Ui.sym(this, names[i], names[i], () -> {
                if (brush) st.brushMode = mode; else st.eraseMode = mode;
                prefs.edit().putInt(brush ? "brushMode" : "eraseMode", mode).apply();
                stateChanged(null);
            });
            t.setTextSize(11);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(34), 1);
            lp.setMargins(dp(1), dp(3), dp(1), 0);
            row.addView(t, lp);
            btns[i] = t;
        }
        if (brush) brushBtns = btns; else eraseBtns = btns;
        return box;
    }

    // ---- opciones del lápiz
    private LinearLayout pencilBox;
    private TextView joinL, styleL;

    private View buildPencilBox() {
        pencilBox = new LinearLayout(this);
        pencilBox.setOrientation(LinearLayout.VERTICAL);
        pencilBox.setPadding(0, dp(8), 0, 0);
        pencilBox.addView(Ui.label(this, "Opciones del lápiz", 12, Ui.INK2));
        joinL = Ui.sym(this, "", "Une las puntas que quedan cerca: cierra la figura o sigue otra línea", () -> setPencilOpts(!st.penJoin, st.penStyle));
        styleL = Ui.sym(this, "", "Empareja un poco lo dibujado: círculos, óvalos, rectángulos, triángulos y rectas", () -> setPencilOpts(st.penJoin, !st.penStyle));
        for (TextView t : new TextView[]{joinL, styleL}) {
            t.setTextSize(12);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(34));
            lp.topMargin = dp(4);
            pencilBox.addView(t, lp);
        }
        return pencilBox;
    }

    private void setPencilOpts(boolean join, boolean style) {
        st.penJoin = join;
        st.penStyle = style;
        prefs.edit().putBoolean("penJoin", join).putBoolean("penStyle", style).apply();
        stateChanged(null);
    }

    private void setFillOpts(int tol, int gap, boolean all) {
        st.tol = Math.max(0, Math.min(120, tol));
        st.gap = Math.max(0, Math.min(8, gap));
        st.fillAll = all;
        prefs.edit().putInt("fillTol", st.tol).putInt("fillGap", st.gap).putBoolean("fillAll", all).apply();
        stateChanged(null);
    }

    private View buildControls() {
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(dp(6), dp(4), dp(6), dp(4));
        Ui.panel(c, Ui.glass(this));
        // con sus teclas de Flash, para reconocerlos: F6 clave, F7 clave vacío, F5 fotograma, Mayús+F5 quitar
        keyBtn = wide(keyButton(c, false));
        blankBtn = wide(keyButton(c, true));
        wide(addBtn(c, "F5 ＋", "Insertar fotograma (F5): alarga el tramo; más allá del final, extiende la capa hasta ahí",
                () -> frameOp("frame", false)));
        wide(addBtn(c, "F5 －", "Quitar fotograma (Mayús+F5)", () -> frameOp("delFrame", false)));
        addBtn(c, "⏯", "Probar aquí (Enter): reproduce en la mesa con sonido; toca otra vez para parar", this::playHere);
        addBtn(c, "↝", "Crear / quitar interpolación de movimiento", this::toggleTween);
        addBtn(c, "✂", "Cortar el sonido en el cabezal", this::cutClip);
        addBtn(c, "🎙", "Grabar voz en una capa de sonido, desde el cabezal", this::recordVoice);
        addBtn(c, "🖼", "Importar imagen", this::addImage);
        addBtn(c, "📚", "Biblioteca: símbolos, imágenes y sonidos del documento", this::openLibrary);
        // copiar y pegar fotogramas van en la mesa y en el menú del fotograma (mantener presionado)
        if (!half()) { // acostado: todos a la vista, repartiendo el ancho (los anchos valen 1,5)
            for (int i = 0; i < c.getChildCount(); i++) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) c.getChildAt(i).getLayoutParams();
                boolean w = lp.width >= dp(60);
                lp.weight = w ? 1.5f : 1f;
                if (w) ((TextView) c.getChildAt(i)).setTextSize(13);
                lp.width = 0;
            }
        }
        return c;
    }

    /** Botón ancho con texto chico (para "F5 ＋" y parecidos). */
    private TextView wide(TextView t) {
        t.setTextSize(14);
        t.setSingleLine(true);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) t.getLayoutParams();
        lp.width = dp(64);
        t.setLayoutParams(lp);
        return t;
    }

    // ================================================================ PlayerBar.Host
    private PlayerBar player;

    @Override public void play() {
        if (playing && !previewOpen()) { stopHere(); return; }
        openPreview();
    }

    private boolean previewOpen() { return previewLayer != null && previewLayer.getVisibility() == View.VISIBLE; }

    /**
     * Probar aquí (Enter en Flash): reproduce en la mesa y en la línea de tiempo, con sonido, sin abrir la vista
     * previa. Otra vez (o tocar la línea de tiempo) lo detiene y el cabezal queda donde iba.
     */
    @Override public void playHere() {
        if (isEdit() || isMesa()) { send("moCmd", "c", "playHere"); return; }
        if (playing) { if (previewOpen()) pausePreview(); else stopHere(); return; }
        int at = st.rootFrame();
        int from = at >= doc.length() - 1 ? 0 : at;
        startPlay(from);
        sendPlay(true, from);
        refreshAll();
    }

    private void stopHere() {
        stopPlay(true);
        sendPlay(false, st.frame);
        stateChanged(null);
    }
    @Override public boolean loop() { return loop; }
    @Override public void toggleLoop() { loop = !loop; refreshAll(); refreshPreviewBar(); }
    @Override public void toggleOnion() { st.onion = !st.onion; stateChanged(null); }

    @Override public void fpsMenu() {
        final int[] opts = {6, 8, 10, 12, 15, 24, 25, 30, 48, 60};
        String[] items = new String[opts.length];
        for (int i = 0; i < opts.length; i++)
            items[i] = opts[i] + " fotogramas por segundo" + (opts[i] == doc.fps ? "   ✓" : "")
                    + (opts[i] == 12 ? "  (dibujo animado clásico)" : opts[i] == 24 ? "  (cine)" : "");
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Velocidad")
                .setItems(items, (d, w) -> setFps(opts[w]))
                .show();
    }

    private TextView keyBtn, blankBtn;

    /**
     * Botón de fotograma clave (● lleno) o clave vacío (○), con dos variantes como las herramientas agrupadas:
     * en este fotograma, o "→" en el fotograma siguiente (y el cabezal avanza ahí). Mantener presionado elige.
     */
    private TextView keyButton(LinearLayout c, final boolean blank) {
        final TextView t = addBtn(c, "", "", null);
        t.setOnClickListener(v -> frameOp("key", blank));
        t.setOnLongClickListener(v -> {
            String a = blank ? "○" : "●", name = blank ? "clave vacío" : "fotograma clave";
            new AlertDialog.Builder(this, Theme.dialog())
                    .setTitle(blank ? "Fotograma clave vacío" : "Fotograma clave")
                    .setItems(new String[]{a + "   Insertar " + name + " aquí", a + "→  Insertar " + name + " en el fotograma siguiente"},
                            (d, w) -> setKeyNext(blank, w == 1))
                    .show();
            return true;
        });
        return t;
    }

    private void setKeyNext(boolean blank, boolean next) {
        prefs.edit().putBoolean(blank ? "blankNext" : "keyNext", next).apply();
        refreshKeyButtons();
    }

    private void refreshKeyButtons() {
        if (keyBtn == null) return;
        boolean k = prefs.getBoolean("keyNext", false), b = prefs.getBoolean("blankNext", false);
        keyBtn.setText(k ? "●→ F6" : "● F6");
        keyBtn.setTextSize(14);
        keyBtn.setContentDescription(k ? "Insertar fotograma clave en el siguiente" : "Insertar fotograma clave");
        blankBtn.setText(b ? "○→ F7" : "○ F7");
        blankBtn.setTextSize(14);
        blankBtn.setContentDescription(b ? "Insertar clave vacío en el siguiente" : "Insertar fotograma clave vacío");
    }

    private TextView addBtn(LinearLayout parent, String sym, String name, Runnable r) {
        TextView t = Ui.sym(this, sym, name, r);
        parent.addView(t, lpMargins(dp(38), dp(36), dp(2), 0, dp(2), 0));
        return t;
    }

    // ---------------------------------------------------------------- grosores predeterminados
    private TextView[] widthChips;

    /** Los 4 grosores guardados (por defecto 2, 4, 8 y 15). */
    private int[] widthPresets() {
        int[] d = {2, 4, 8, 15};
        String[] p = prefs.getString("widthPresets", "").split(",");
        if (p.length == 4) for (int i = 0; i < 4; i++) {
            try { d[i] = Math.max(1, Math.min(40, Integer.parseInt(p[i].trim()))); } catch (NumberFormatException ignored) { }
        }
        return d;
    }

    /** Toca uno para usarlo; mantén presionado (clic derecho en el PC) para cambiar su valor. */
    private View buildWidthPresets() {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(4), 0, 0);
        widthChips = new TextView[4];
        for (int i = 0; i < 4; i++) {
            final int k = i;
            TextView t = new TextView(this);
            t.setTextSize(13);
            t.setGravity(Gravity.CENTER);
            t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            t.setOnClickListener(v -> {
                st.width = widthPresets()[k];
                refreshProps();
                stateChanged("w");
            });
            t.setOnLongClickListener(v -> { editWidthPreset(k); return true; });
            t.setContentDescription("Grosor predeterminado");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1);
            lp.setMargins(i == 0 ? 0 : dp(3), 0, i == 3 ? 0 : dp(3), 0);
            row.addView(t, lp);
            widthChips[i] = t;
        }
        refreshWidthChips();
        return row;
    }

    private void refreshWidthChips() {
        if (widthChips == null) return;
        int[] w = widthPresets();
        int cur = Math.round(st.width);
        for (int i = 0; i < 4; i++) {
            boolean on = w[i] == cur;
            widthChips[i].setText(String.valueOf(w[i]));
            widthChips[i].setTextColor(on ? 0xFFFFFFFF : Ui.INK);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(on ? Ui.GREEN : Ui.CHIP);
            g.setCornerRadius(dp(Ui.R_BTN));
            widthChips[i].setBackground(g);
        }
    }

    private void editWidthPreset(final int k) {
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(Math.round(st.width)));
        e.selectAll();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(Ui.label(this, "Grosor para este botón (1 a 40). Viene con el grosor que usas ahora.", 13, Ui.INK2));
        box.addView(e);
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Cambiar grosor predeterminado").setView(box)
                .setPositiveButton("Guardar", (d, w) -> {
                    int v;
                    try { v = Integer.parseInt(e.getText().toString().trim()); } catch (NumberFormatException x) { return; }
                    v = Math.max(1, Math.min(40, v));
                    int[] p = widthPresets();
                    p[k] = v;
                    prefs.edit().putString("widthPresets", p[0] + "," + p[1] + "," + p[2] + "," + p[3]).apply();
                    st.width = v;
                    refreshProps();
                    stateChanged("w");
                })
                .setNeutralButton("Volver a 2, 4, 8, 15", (d, w) -> { prefs.edit().remove("widthPresets").apply(); refreshWidthChips(); })
                .setNegativeButton("Cancelar", null).show();
    }

    private void gap(LinearLayout parent) { parent.addView(new View(this), new LinearLayout.LayoutParams(dp(8), 1)); }

    /** Línea que separa dos secciones del panel de propiedades. */
    private void divider(LinearLayout col) {
        View v = new View(this);
        v.setBackgroundColor(Ui.FIELD_LINE);
        col.addView(v, lpMargins(-1, Math.max(1, dp(1)), 0, dp(12), 0, dp(10)));
    }

    private View buildProps() {
        ScrollView sv = new ScrollView(this);
        Ui.panel(sv, Ui.glass(this));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(10), dp(10), dp(10), dp(10));
        sv.addView(col);

        mini = new View(this) {
            final Paint stageP = new Paint();
            final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
            final RectF box = new RectF();
            @Override protected void onDraw(Canvas c) {
                stageP.setColor(0xFFFFFFFF);
                bg.setColor(Ui.MINI);
                box.set(0, 0, getWidth(), getHeight());
                c.drawRoundRect(box, dp(8), dp(8), bg);
                box.inset(dp(4), dp(4));
                Render.fitted(c, doc, shownFrame(), box, stageP);
            }
        };
        mini.setOnClickListener(v -> openPreview());
        col.addView(mini, new LinearLayout.LayoutParams(-1, dp(104)));
        col.addView(buildSoundBox());

        selLabel = Ui.label(this, "", 12, Ui.INK2);
        selLabel.setPadding(0, dp(4), 0, dp(6));
        col.addView(selLabel);

        // trazo y relleno
        LinearLayout colors = new LinearLayout(this);
        colors.setGravity(Gravity.CENTER_VERTICAL);
        strokeSw = new Swatch(this, State.PENCIL);
        fillSw = new Swatch(this, State.BUCKET);
        strokeSw.setOnClickListener(v -> { if (!targetFill) pickColor(false); targetFill = false; refreshProps(); });
        fillSw.setOnClickListener(v -> { if (targetFill) pickColor(true); targetFill = true; refreshProps(); });
        strokeSw.setOnLongClickListener(v -> { Ui.toast(this, "Color del trazo (toca dos veces para elegir)"); return true; });
        fillSw.setOnLongClickListener(v -> { Ui.toast(this, "Color del relleno (toca dos veces para elegir)"); return true; });
        colors.addView(strokeSw, new LinearLayout.LayoutParams(dp(48), dp(48)));
        colors.addView(new View(this), new LinearLayout.LayoutParams(dp(8), 1));
        colors.addView(fillSw, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView swap = Ui.sym(this, "⇄", "Intercambiar trazo y relleno", () -> {
            int a = st.stroke; st.stroke = st.fill; st.fill = a;
            refreshProps();
            stateChanged(null);
        });
        colors.addView(swap, lpMargins(dp(40), dp(40), dp(8), 0, 0, 0));
        col.addView(colors);

        palette = new Palette(this);
        col.addView(palette, lpMargins(-1, dp(84), 0, dp(8), 0, 0));
        TextView palHint = Ui.label(this, "Mantén presionado un color para editarlo · fila de abajo: Mis colores", 10, Ui.INK3);
        col.addView(palHint);
        col.addView(buildBucketBox());
        brushBox = modeBox("Modo del pincel", Brush.BRUSH_MODES, true);
        col.addView(brushBox);
        eraseBox = modeBox("Modo del borrador", Brush.ERASE_MODES, false);
        col.addView(eraseBox);
        col.addView(buildPencilBox());

        divider(col);
        widthLabel = Ui.label(this, "", 12, Ui.INK2);
        col.addView(widthLabel);
        widthBar = new SeekBar(this);
        widthBar.setMax(39);
        widthBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) {
                if (!user) return;
                st.width = v + 1;
                widthLabel.setText("Grosor: " + (v + 1));
                refreshWidthChips();
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { stateChanged("w"); }
        });
        col.addView(widthBar);
        col.addView(buildWidthPresets());

        divider(col);
        LinearLayout edit = new LinearLayout(this);
        addBtn(edit, "↶", "Deshacer", () -> request(op("undo")));
        addBtn(edit, "↷", "Rehacer", () -> request(op("redo")));
        addBtn(edit, "✕", "Borrar lo seleccionado", () -> cmd("delSel"));
        addBtn(edit, "▲", "Traer al frente", () -> cmd("front"));
        col.addView(edit);
        LinearLayout edit2 = new LinearLayout(this);
        edit2.setPadding(0, dp(4), 0, 0);
        addBtn(edit2, "▼", "Enviar al fondo", () -> cmd("back"));
        addBtn(edit2, "△", "Subir un lugar", () -> cmd("up"));
        addBtn(edit2, "▽", "Bajar un lugar", () -> cmd("down"));
        addBtn(edit2, "⤢", "Ajustar la mesa a la pantalla", () -> cmd("fit"));
        if (!isSolo()) addBtn(edit2, "☰", "Menú", this::menu);
        col.addView(edit2);

        // ---- símbolo gráfico
        divider(col);
        TextView symT = Ui.label(this, "Símbolo gráfico", 12, Ui.INK2);
        symT.setPadding(0, 0, 0, dp(4));
        col.addView(symT);
        toSymBtn = Ui.sym(this, "◈  Convertir en símbolo", "Convierte lo seleccionado en un símbolo gráfico", () -> cmd("toSym"));
        toSymBtn.setTextSize(13);
        col.addView(toSymBtn, new LinearLayout.LayoutParams(-1, dp(40)));
        symBox = new LinearLayout(this);
        symBox.setOrientation(LinearLayout.VERTICAL);
        symName = Ui.label(this, "", 13, Ui.PURPLE);
        symName.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        symName.setPadding(0, dp(6), 0, dp(4));
        symBox.addView(symName);
        LinearLayout modes = new LinearLayout(this);
        loopBtns = new TextView[]{
                modeBtn(modes, "Repetir", "La animación del símbolo se repite en ciclo", 0),
                modeBtn(modes, "Una vez", "Se reproduce una vez y queda en el último fotograma", 1),
                modeBtn(modes, "1 foto", "Muestra un solo fotograma", 2)};
        symBox.addView(modes);
        TextView editSym = Ui.sym(this, "✎  Editar el símbolo (o toca dos veces)", "Animar por dentro el símbolo elegido", () -> cmd("editSym"));
        editSym.setTextSize(12);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, dp(36));
        elp.topMargin = dp(4);
        symBox.addView(editSym, elp);
        TextView breakSym = Ui.sym(this, "⤫  Separar (deja de ser símbolo)", "Vuelve a ser dibujo normal, como Modificar › Separar", () -> cmd("breakSym"));
        breakSym.setTextSize(12);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, dp(36));
        blp.topMargin = dp(4);
        symBox.addView(breakSym, blp);
        col.addView(symBox);

        buildFxBox(col);

        // ---- interpolación del clave actual
        divider(col);
        TextView secT = Ui.label(this, "Interpolación", 12, Ui.INK2);
        secT.setPadding(0, 0, 0, dp(4));
        col.addView(secT);
        tweenBtn = Ui.sym(this, "", "Crear o quitar la interpolación de movimiento", this::toggleTween);
        tweenBtn.setTextSize(13);
        col.addView(tweenBtn, new LinearLayout.LayoutParams(-1, dp(40)));
        TextView easeT = Ui.label(this, "Aceleración (arrastra los puntos)", 11, Ui.INK3);
        easeT.setPadding(0, dp(8), 0, dp(2));
        col.addView(easeT);
        curve = new CurveView(this);
        col.addView(curve, new LinearLayout.LayoutParams(-1, dp(130)));
        LinearLayout pre = new LinearLayout(this);
        pre.setPadding(0, dp(4), 0, 0);
        preset(pre, "Lineal", "Velocidad pareja", MDoc.LINEAR);
        preset(pre, "Entrada", "Parte lento y acelera", new float[]{0.42f, 0, 1, 1});
        preset(pre, "Salida", "Parte rápido y frena", new float[]{0, 0, 0.58f, 1});
        preset(pre, "Suave", "Acelera y frena", new float[]{0.42f, 0, 0.58f, 1});
        col.addView(pre);
        LinearLayout spinRow = new LinearLayout(this);
        spinRow.setGravity(Gravity.CENTER_VERTICAL);
        spinRow.setPadding(0, dp(8), 0, 0);
        spinRow.addView(Ui.label(this, "Giros", 12, Ui.INK2), new LinearLayout.LayoutParams(0, -2, 1));
        addBtn(spinRow, "↺", "Un giro más hacia la izquierda", () -> spin(-1));
        spinLabel = Ui.label(this, "0", 13, Ui.INK);
        spinLabel.setGravity(Gravity.CENTER);
        spinRow.addView(spinLabel, new LinearLayout.LayoutParams(dp(40), -2));
        addBtn(spinRow, "↻", "Un giro más hacia la derecha", () -> spin(1));
        col.addView(spinRow);
        alphaLabel = Ui.label(this, "", 12, Ui.INK2);
        alphaLabel.setPadding(0, dp(8), 0, 0);
        col.addView(alphaLabel);
        alphaBar = new SeekBar(this);
        alphaBar.setMax(100);
        alphaBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) alphaLabel.setText("Alfa: " + v + " %"); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                request(op("xf", "l", st.layer, "f", st.frame, "a", s.getProgress() / 100.0));
            }
        });
        col.addView(alphaBar);

        return sv;
    }

    // ================================================================ efectos: resplandor exterior y sombra
    /** Efectos de lo elegido ({glow:{c,s,i}, shadow:{c,s,d,a}}), o null si no hay nada elegido. */
    private JSONObject selFx;
    /** Efectos de la capa actual, igual que selFx (null si es de sonido). */
    private JSONObject layFx;
    /** Lo que cambia el panel: la capa entera (de fábrica) o solo lo elegido. */
    private boolean fxOfSel;
    private LinearLayout fxBox;
    private TextView fxHint, glowBtn, shadBtn, glowSw, shadSw, fxLayBtn, fxSelBtn;
    private final java.util.List<FxRow> fxRows = new java.util.ArrayList<>();

    private void buildFxBox(LinearLayout col) {
        divider(col);
        TextView t = Ui.label(this, "Efectos", 12, Ui.INK2);
        t.setPadding(0, 0, 0, dp(4));
        col.addView(t);
        LinearLayout who = new LinearLayout(this);
        fxLayBtn = Ui.sym(this, "Toda la capa", "El efecto es de la capa: lo lleva parejo todo lo que haya en ella", () -> fxScope(false));
        fxSelBtn = Ui.sym(this, "Solo lo elegido", "El efecto es del objeto elegido y manda sobre el de la capa", () -> fxScope(true));
        fxLayBtn.setTextSize(12);
        fxSelBtn.setTextSize(12);
        who.addView(fxLayBtn, new LinearLayout.LayoutParams(0, dp(36), 1));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, dp(36), 1);
        wlp.leftMargin = dp(4);
        who.addView(fxSelBtn, wlp);
        col.addView(who, lpMargins(-1, -2, 0, 0, 0, dp(6)));
        fxHint = Ui.label(this, "", 11, Ui.INK3);
        fxHint.setPadding(0, 0, 0, dp(6));
        col.addView(fxHint);
        fxBox = new LinearLayout(this);
        fxBox.setOrientation(LinearLayout.VERTICAL);
        fxRows.clear();
        LinearLayout g = fxSection(true, "Resplandor exterior (como en Photoshop): un brillo difuso alrededor");
        fxRows.add(new FxRow(g, true, "s", "Tamaño ", "", 1, 80, 10, 1));
        fxRows.add(new FxRow(g, true, "i", "Intensidad ", " %", 25, 300, 1, 100));
        LinearLayout h = fxSection(false, "Sombra paralela (como en Photoshop): una sombra corrida y difusa");
        fxRows.add(new FxRow(h, false, "s", "Desenfoque ", "", 0, 80, 6, 1));
        fxRows.add(new FxRow(h, false, "d", "Distancia ", "", 0, 200, 8, 1));
        fxRows.add(new FxRow(h, false, "a", "Ángulo de la luz ", "°", 0, 359, 120, 1));
        TextView tip = Ui.label(this, "El color también lleva la opacidad. El de la capa es parejo para todo el dibujo; "
                + "el de un objeto se interpola.", 11, Ui.INK3);
        tip.setPadding(0, dp(6), 0, 0);
        fxBox.addView(tip);
        col.addView(fxBox);
    }

    /** Un efecto: encabezado con + / − (abrir o cerrar sus controles; se recuerda), nombre (prender o apagar) y color. */
    private LinearLayout fxSection(final boolean glow, String hint) {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.CHIP);
        bg.setCornerRadius(dp(Ui.R_BTN));
        head.setBackground(bg);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(4), dp(4), dp(4), dp(4));
        final TextView sign = Ui.label(this, "", 18, Ui.INK);
        sign.setGravity(Gravity.CENTER);
        sign.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        sign.setOnClickListener(v -> openFx(glow, body.getVisibility() != View.VISIBLE));
        head.addView(sign, new LinearLayout.LayoutParams(dp(30), dp(40)));
        TextView name = Ui.sym(this, "", hint, () -> toggleFx(glow));
        name.setBackground(null);
        name.setTextSize(12);
        head.addView(name, new LinearLayout.LayoutParams(0, dp(40), 1));
        TextView sw = swatch(() -> fxColor(glow));
        sw.setContentDescription(glow ? "Color del resplandor" : "Color de la sombra");
        head.addView(sw, lpMargins(dp(30), dp(30), dp(4), 0, dp(5), 0));
        fxBox.addView(head, lpMargins(-1, -2, 0, glow ? 0 : dp(6), 0, 0));
        fxBox.addView(body);
        if (glow) { glowBtn = name; glowSw = sw; glowSign = sign; glowBody = body; }
        else { shadBtn = name; shadSw = sw; shadSign = sign; shadBody = body; }
        openFx(glow, prefs.getBoolean(glow ? "fxGlowOpen" : "fxShadOpen", false));
        return body;
    }

    private TextView glowSign, shadSign;
    private LinearLayout glowBody, shadBody;

    private void openFx(boolean glow, boolean open) {
        prefs.edit().putBoolean(glow ? "fxGlowOpen" : "fxShadOpen", open).apply();
        (glow ? glowBody : shadBody).setVisibility(open ? View.VISIBLE : View.GONE);
        TextView sign = glow ? glowSign : shadSign;
        sign.setText(open ? "−" : "+");
        sign.setContentDescription(open ? "Minimizar" : "Mostrar los controles");
    }

    /** Una medida de un efecto: su valor y un deslizador. El cambio se aplica al soltar (un solo ↶). */
    private final class FxRow implements SeekBar.OnSeekBarChangeListener {
        final boolean glow;
        final String key, name, unit;
        final double def, scale; // valor por defecto; el deslizador va en enteros: valor × scale
        final TextView label;
        final SeekBar bar;
        private boolean moving;

        FxRow(LinearLayout box, boolean glow, String key, String name, String unit, int min, int max, double def, double scale) {
            this.glow = glow; this.key = key; this.name = name; this.unit = unit; this.def = def; this.scale = scale;
            label = Ui.label(MotionActivity.this, "", 12, Ui.INK2);
            label.setPadding(0, dp(4), 0, 0);
            box.addView(label);
            bar = new SeekBar(MotionActivity.this) {
                // PC (View.onWheel): la rueda aquí desplaza el panel, no cambia el efecto al pasar por encima
                protected boolean onWheel(float x, float y, float dy, boolean shift) { return false; }
            };
            bar.setMin(min);
            bar.setMax(max);
            bar.setContentDescription(name.trim());
            bar.setOnSeekBarChangeListener(this);
            box.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        }

        void show(JSONObject part) {
            if (moving) return;
            bar.setProgress((int) Math.round(part.optDouble(key, def) * scale));
            text();
            label.setAlpha(part.optInt("c") != 0 ? 1f : 0.55f);
        }

        private void text() { label.setText(name + bar.getProgress() + unit); }

        @Override public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) text(); }
        @Override public void onStartTrackingTouch(SeekBar s) { moving = true; }
        @Override public void onStopTrackingTouch(SeekBar s) {
            moving = false;
            if (!fxReady()) { refreshFx(); return; }
            JSONObject p = fxPart(glow);
            try {
                p.put(key, s.getProgress() / scale);
                if (p.optInt("c") == 0) p.put("c", fxLast(glow)); // mover un control prende el efecto
            } catch (JSONException ignored) { }
            applyFx();
        }
    }

    /** El último color usado (resplandor amarillo claro y sombra negra al 75 %, como Photoshop). */
    private int fxLast(boolean glow) { return prefs.getInt(glow ? "fxGlowC" : "fxShadC", glow ? 0xBFFFFF8C : 0xBF000000); }

    private TextView swatch(Runnable r) {
        TextView v = new TextView(this);
        v.setOnClickListener(x -> r.run());
        return v;
    }

    private void fxScope(boolean sel) { fxOfSel = sel; refreshFx(); }

    /** Se puede cambiar lo que muestra el panel; si no, avisa por qué. */
    private boolean fxReady() {
        if (fxOfSel) {
            if (selN == 0) { Ui.toast(this, "Elige algo con la flecha"); return false; }
            return true;
        }
        MDoc.Layer L = lay(st.layer);
        if (L == null || L.audio) { Ui.toast(this, "Elige una capa de dibujo"); return false; }
        if (L.lock) { Ui.toast(this, "La capa está bloqueada"); return false; }
        return true;
    }

    private JSONObject fxPart(boolean glow) {
        if (fxOfSel && selFx == null) selFx = new JSONObject();
        if (!fxOfSel && layFx == null) layFx = new JSONObject();
        JSONObject fx = fxOfSel ? selFx : layFx;
        JSONObject p = fx.optJSONObject(glow ? "glow" : "shadow");
        if (p == null) { p = new JSONObject(); try { fx.put(glow ? "glow" : "shadow", p); } catch (JSONException ignored) { } }
        return p;
    }

    /** Prender o apagar: al prender usa el último color y muestra sus controles. */
    private void toggleFx(boolean glow) {
        if (!fxReady()) return;
        JSONObject p = fxPart(glow);
        try {
            if (p.optInt("c") != 0) p.put("c", 0);
            else { p.put("c", fxLast(glow)); openFx(glow, true); }
        } catch (JSONException ignored) { }
        applyFx();
    }

    private void fxColor(final boolean glow) {
        if (!fxReady()) return;
        int cur = fxPart(glow).optInt("c");
        if (cur == 0) cur = fxLast(glow);
        openMixer(cur, glow ? "Color del resplandor" : "Color de la sombra", c -> {
            if ((c >>> 24) == 0) c |= 0xBF000000;
            prefs.edit().putInt(glow ? "fxGlowC" : "fxShadC", c).apply();
            try { fxPart(glow).put("c", c); } catch (JSONException ignored) { }
            applyFx();
        }, null);
    }

    private void applyFx() {
        JSONObject fx;
        try { fx = new JSONObject((fxOfSel ? selFx : layFx).toString()); } catch (Exception e) { return; }
        if (!fxOfSel) { request(op("layer", "l", st.layer, "fx", fx)); return; }
        if (stage != null) stage.setFx(fx);
        else if (!connected) { Ui.toast(this, "Sin conexión con el extendido"); return; }
        else {
            try {
                JSONObject m = new JSONObject();
                m.put("t", "moCmd"); m.put("c", "fx"); m.put("fx", fx);
                sendRaw(m);
            } catch (JSONException ignored) { }
        }
        refreshFx();
    }

    private void refreshFx() {
        if (fxBox == null) return;
        MDoc.Layer L = lay(st.layer);
        layFx = L == null || L.audio ? null : L.fx.fxJson();
        fxLayBtn.setTextColor(fxOfSel ? Ui.INK : Ui.ORANGE);
        fxSelBtn.setTextColor(fxOfSel ? Ui.ORANGE : Ui.INK);
        boolean on = fxOfSel ? selN > 0 : layFx != null;
        boolean own = selN > 0 && (fxPartOn(selFx, "glow") || fxPartOn(selFx, "shadow"));
        fxBox.setVisibility(on ? View.VISIBLE : View.GONE);
        fxHint.setText(fxOfSel ? (on ? "Manda sobre el de la capa, solo en lo elegido" : "Elige algo con la flecha para ponerle su propio efecto")
                : !on ? "Elige una capa de dibujo"
                : own ? "Lo elegido tiene su propio efecto y ese es el que se ve: cámbialo en «Solo lo elegido»"
                : "Para todo lo que hay en «" + L.name + "»");
        if (!on) return;
        JSONObject g = fxPart(true), h = fxPart(false);
        int gc = g.optInt("c"), hc = h.optInt("c");
        glowBtn.setText(gc != 0 ? "☀  Resplandor exterior: sí" : "☀  Resplandor exterior: no");
        glowBtn.setTextColor(gc != 0 ? Ui.ORANGE : Ui.INK);
        shadBtn.setText(hc != 0 ? "▰  Sombra paralela: sí" : "▰  Sombra paralela: no");
        shadBtn.setTextColor(hc != 0 ? Ui.ORANGE : Ui.INK);
        paintSwatch(glowSw, gc != 0 ? gc : fxLast(true));
        paintSwatch(shadSw, hc != 0 ? hc : fxLast(false));
        for (FxRow x : fxRows) x.show(x.glow ? g : h);
    }

    private static boolean fxPartOn(JSONObject fx, String part) {
        JSONObject p = fx == null ? null : fx.optJSONObject(part);
        return p != null && p.optInt("c") != 0;
    }

    private void paintSwatch(TextView v, int c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(c);
        d.setCornerRadius(dp(8));
        d.setStroke(dp(1), Ui.LINE);
        v.setBackground(d);
    }

    private TextView toSymBtn, symName;
    private TextView[] loopBtns;
    private LinearLayout symBox;

    private TextView modeBtn(LinearLayout row, String name, String hint, final int mode) {
        TextView t = Ui.sym(this, name, hint, () -> cmd("loop" + mode));
        t.setTextSize(11);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1);
        lp.setMargins(dp(1), 0, dp(1), 0);
        row.addView(t, lp);
        return t;
    }

    private void preset(LinearLayout row, String name, String hint, final float[] c) {
        TextView t = Ui.sym(this, name, hint, () -> setEase(c));
        t.setTextSize(11);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1);
        lp.setMargins(dp(1), 0, dp(1), 0);
        row.addView(t, lp);
    }

    /** Clave vigente en el fotograma actual de la capa actual (null si la capa ya terminó). */
    private java.util.Map.Entry<Integer, MDoc.Key> curKeyEntry() {
        MDoc.Layer L = lay(st.layer);
        if (L == null || st.frame >= L.len) return null;
        return L.keys.floorEntry(st.frame);
    }

    private void toggleTween() {
        java.util.Map.Entry<Integer, MDoc.Key> e = curKeyEntry();
        if (e == null) { Ui.toast(this, "Elige un fotograma con dibujo"); return; }
        if (!e.getValue().tween && e.getValue().shapes.isEmpty()) { Ui.toast(this, "Este fotograma clave está vacío"); return; }
        if (e.getValue().tween) request(op("tween", "l", st.layer, "f", st.frame, "on", false));
        else createTween(st.layer, st.frame);
    }

    /**
     * Interpolación de movimiento como en Flash 8: va desde el clave del tramo hasta el SIGUIENTE fotograma clave,
     * que es la referencia (lo que se anima hacia él). Si no hay clave siguiente, se crea uno al final del tramo
     * (o un segundo después) y el cabezal se lleva ahí para mover o transformar el objeto.
     */
    private void createTween(int layer, int frame) {
        MDoc.Layer L = lay(layer);
        java.util.Map.Entry<Integer, MDoc.Key> e = L == null || frame >= L.len ? null : L.keys.floorEntry(frame);
        if (e == null) { Ui.toast(this, "Elige un fotograma con dibujo"); return; }
        Integer nk = L.keys.higherKey(e.getKey());
        int end;
        boolean made = nk == null;
        if (!made) end = nk;
        else {
            end = L.len - 1;
            if (end <= e.getKey()) end = e.getKey() + Math.max(1, doc.fps) - 1;
        }
        request(op("tween", "l", layer, "f", frame, "on", true));
        select(layer, end);
        Ui.toast(this, (made ? "Se creó el fotograma clave final en el " : "La interpolación llega al fotograma clave ")
                + (end + 1) + ": mueve o transforma ahí el objeto");
    }

    private void setEase(float[] c) {
        java.util.Map.Entry<Integer, MDoc.Key> e = curKeyEntry();
        if (e == null || !e.getValue().tween) { Ui.toast(this, "Primero crea la interpolación de movimiento"); return; }
        try {
            org.json.JSONArray a = new org.json.JSONArray();
            for (float v : c) a.put((double) v);
            request(op("ease", "l", st.layer, "f", st.frame, "c", a));
        } catch (Exception ignored) { }
    }

    private void spin(int d) {
        java.util.Map.Entry<Integer, MDoc.Key> e = curKeyEntry();
        if (e == null || !e.getValue().tween) { Ui.toast(this, "Primero crea la interpolación de movimiento"); return; }
        request(op("spin", "l", st.layer, "f", st.frame, "n", e.getValue().spin + d));
    }

    // ================================================================ vista previa a pantalla completa (principal)
    private void buildPreview() {
        previewLayer = new FrameLayout(this);
        previewLayer.setBackgroundColor(0xFF000000);
        previewLayer.setVisibility(View.GONE);
        previewView = new View(this) {
            final Paint stageP = new Paint();
            final RectF box = new RectF();
            @Override protected void onDraw(Canvas c) {
                stageP.setColor(0xFFFFFFFF);
                box.set(0, 0, getWidth(), getHeight());
                if (drawMovieFrame(c, box, stageP)) return;
                Render.fitted(c, doc, shownFrame(), box, stageP);
            }
        };
        previewView.setOnClickListener(v ->
                previewBar.setVisibility(previewBar.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        previewLayer.addView(previewView, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), dp(6), dp(10), dp(6));
        Ui.panel(bar, Ui.glass(this));
        addBtn(bar, "✕", "Cerrar la vista previa", this::closePreview);
        previewPlay = addBtn(bar, "❚❚", "Reproducir / pausar", () -> {
            if (movieMode) { pauseMovie(); return; }
            if (playing) pausePreview(); else resumePreview();
        });
        previewLoop = addBtn(bar, "⟲", "Repetir", () -> { loop = !loop; refreshPreviewBar(); });
        previewInfo = Ui.label(this, "", 13, Ui.INK);
        previewInfo.setPadding(dp(10), 0, dp(6), 0);
        bar.addView(previewInfo);
        previewBar = bar;
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, dp(52), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        blp.bottomMargin = dp(14);
        previewLayer.addView(bar, blp);
        root.addView(previewLayer, new FrameLayout.LayoutParams(-1, -1));
    }

    void openPreview() {
        previewLayer.setVisibility(View.VISIBLE);
        previewBar.setVisibility(View.VISIBLE);
        int at = st.rootFrame();
        int from = at >= doc.length() - 1 ? 0 : at;
        startPlay(from);
        sendPlay(true, from);
        refreshPreviewBar();
    }

    private void pausePreview() {
        stopPlay(true);
        sendPlay(false, st.frame);
        stateChanged(null);
        refreshPreviewBar();
    }

    private void resumePreview() {
        int at = st.rootFrame();
        int from = at >= doc.length() - 1 ? 0 : at;
        startPlay(from);
        sendPlay(true, from);
        refreshPreviewBar();
    }

    private void closePreview() {
        if (movieMode) { stopMovie(); return; }
        if (playing) pausePreview();
        previewLayer.setVisibility(View.GONE);
        hideBars();
        refreshAll();
    }

    private void refreshPreviewBar() {
        if (previewPlay == null) return;
        previewLoop.setTextColor(loop ? Ui.LINK : Ui.OFF);
        if (movieMode && playMovie != null) {
            previewPlay.setText(mPaused ? "▶" : "❚❚");
            long ms = movieMs();
            int i = movieIndex(ms);
            Movie.Scene s = playMovie.scene(playMovie.order.get(i));
            String t = "Película · " + (i + 1) + "/" + playMovie.order.size() + " " + (s == null ? "" : s.name)
                    + "  ·  " + clock(ms) + " / " + clock(mStarts[mStarts.length - 1]);
            if (!t.contentEquals(previewInfo.getText())) previewInfo.setText(t);
            return;
        }
        previewPlay.setText(playing ? "❚❚" : "▶");
        int f = shownFrame();
        previewInfo.setText(String.format(Locale.US, "%d / %d  ·  %d fps", f + 1, doc.length(), doc.fps));
    }

    // ================================================================ reproducción
    private boolean playing, loop = true;
    private int pf0, pFrame;
    private long pt0, lastTick;

    private final Sounds.Player audio = new Sounds.Player();
    private final Sounds.Scrub scrubber = new Sounds.Scrub();

    /** Al mover la aguja suena ese fotograma (lo que dura uno, entre 60 y 150 ms). */
    private void scrub(int f) {
        if (isEdit() || st.inSymbol() || !doc.hasAudio() || !prefs.getBoolean("scrub", true)) return;
        int dur = Math.max(60, Math.min(150, 1000 / Math.max(1, doc.fps)));
        scrubber.play(Sounds.plan(this, doc, false), (long) f * 1000 / doc.fps, dur);
    }

    private final Choreographer.FrameCallback tick = new Choreographer.FrameCallback() {
        @Override public void doFrame(long now) {
            if (!playing) return;
            int len = doc.length();
            long el = Math.max(0, now - pt0);
            int f = pf0 + (int) (el * doc.fps / 1_000_000_000L);
            long ams = audio.positionMs();
            if (ams >= 0) { // con sonido, la imagen sigue a lo que ya sonó
                int af = (int) (ams * doc.fps / 1000);
                f = loop ? af : Math.max(af, pf0);
            }
            if (f >= len) {
                if (loop) f %= len;
                else { pFrame = len - 1; stopPlay(true); if (isView()) { sendPlay(false, st.frame); stateChanged(null); } refreshAll(); refreshPreviewBar(); return; }
            }
            if (f != pFrame) { pFrame = f; onPlayFrame(); }
            if (isView() && System.currentTimeMillis() - lastTick > 1000) {
                lastTick = System.currentTimeMillis();
                send("moTick", "f", pFrame);
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private void startPlay(int from) {
        stopPlay(false);
        playing = true;
        pf0 = pFrame = Math.max(0, Math.min(from, doc.length() - 1));
        pt0 = System.nanoTime();
        lastTick = System.currentTimeMillis();
        if (stage != null) stage.toolChanged();
        // el sonido suena en el principal (o en el modo solo), no en la mesa
        if (!isEdit() && doc.hasAudio() && !recMute) {
            Sounds.Plan plan = Sounds.plan(this, doc, false);
            audio.start(plan, (long) pf0 * 1000 / doc.fps, loop ? doc.durationMs() : 0);
        }
        Choreographer.getInstance().postFrameCallback(tick);
        onPlayFrame();
    }

    /** Detiene; keep = el cabezal queda donde se detuvo. */
    private void stopPlay(boolean keep) {
        if (!playing) return;
        playing = false;
        audio.stop();
        Choreographer.getInstance().removeFrameCallback(tick);
        if (keep) st.setRootFrame(pFrame);
        refreshAll();
    }

    private void onPlayFrame() {
        if (previewView != null && previewLayer.getVisibility() == View.VISIBLE) { previewView.invalidate(); refreshPreviewBar(); }
        if (tl != null) { tl.ensureVisible(pFrame); tl.invalidate(); }
        if (mini != null) mini.invalidate();
        if (stage != null) stage.invalidate();
        if (player != null) player.invalidate();
        updateInfo();
    }

    private void sendPlay(boolean on, int f) {
        JSONObject m = new JSONObject();
        try { m.put("t", "moPlay"); m.put("on", on); m.put("f", f); } catch (JSONException ignored) { }
        sendRaw(m);
    }

    // ================================================================ estado y órdenes
    private JSONObject op(String name) {
        JSONObject o = new JSONObject();
        try { o.put("op", name); } catch (JSONException ignored) { }
        return o;
    }

    JSONObject op(String name, Object... kv) {
        JSONObject o = op(name);
        try { for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (JSONException ignored) { }
        return o;
    }

    /** Pide una orden: en solo se aplica aquí; en el principal se le pide al extendido (dueño del documento). */
    private static final java.util.Set<String> DOC_OPS = new java.util.HashSet<>(java.util.Arrays.asList(
            "undo", "redo", "new", "load", "fps", "sndAdd", "symName", "imgName", "sndName"));

    void request(JSONObject o) {
        if (st.inSymbol() && !o.has("sym") && !DOC_OPS.contains(o.optString("op")))
            try { o.put("sym", st.sym); } catch (JSONException ignored) { }
        if (isView() || isMesa()) {
            if (!connected) { Ui.toast(this, isMesa() ? "Sin conexión con el PC" : "Sin conexión con el extendido"); return; }
            JSONObject m = new JSONObject();
            try { m.put("t", "moReq"); m.put("op", o); } catch (JSONException ignored) { }
            sendRaw(m);
        } else {
            if (stage != null && !o.has("fx")) stage.clearSel(); // los efectos de la capa no cambian lo elegido
            submit(o);
        }
    }

    /** StageView y modo solo: aplica la orden y (en el extendido) la reenvía al principal, en orden. */
    /** Si la última orden de submit cambió algo. */
    private boolean lastOk;

    @Override public void submit(JSONObject o) {
        if (isMesa()) { // lo dibujado aquí se le pide al PC; vuelve como "mo" y recién ahí se aplica
            if (!connected) { Ui.toast(this, "Sin conexión con el PC"); lastOk = false; return; }
            JSONObject m = new JSONObject();
            try { m.put("t", "moReq"); m.put("op", o); } catch (JSONException ignored) { }
            sendRaw(m);
            lastOk = true;
            return;
        }
        lastOk = doc.apply(o);
        if (!lastOk) return;
        if (isEdit() || (desk && connected)) {
            try {
                JSONObject m = new JSONObject(o.toString());
                m.put("t", "mo");
                sendRaw(m);
            } catch (JSONException ignored) { }
        }
        journal(o);
        docChanged();
    }

    private void docChanged() {
        markFileDirty();
        if (!doc.sounds.isEmpty()) { Sounds.need(this, doc); Sounds.warm(this, doc); }
        if (!doc.images.isEmpty()) Images.need(this, doc);
        clampState();
        if (tl != null) tl.clearRange(); // los fotogramas elegidos ya no son los mismos
        refreshAll();
    }

    private void clampState() {
        if (st.inSymbol()) { // el símbolo (o uno de afuera) ya no existe: de vuelta a la escena
            boolean gone = doc.symbol(st.sym) == null || (!st.psym.isEmpty() && doc.symbol(st.psym) == null);
            for (State.Level v : st.outer) if (doc.symbol(v.sym) == null) gone = true;
            if (gone) st.toScene();
        }
        st.layer = Math.max(0, Math.min(st.layer, T().size() - 1));
        st.frame = Math.max(0, st.frame);
    }

    /** El principal (o el modo solo) cambió herramienta, color, capa, fotograma…; ap = qué aplicar a la selección. */
    private void stateChanged(String ap) {
        refreshAll();
        if (isSolo()) {
            if (ap != null && stage != null) stage.styleSelection(ap);
            if (desk && connected) { // la mesa del PC sigue la herramienta, los colores y el fotograma
                JSONObject m = st.toJson();
                try { m.put("t", "moState"); if (ap != null) m.put("ap", ap); } catch (JSONException ignored) { }
                sendRaw(m);
            }
            return;
        }
        if (isView()) {
            JSONObject m = st.toJson();
            try { m.put("t", "moState"); if (ap != null) m.put("ap", ap); } catch (JSONException ignored) { }
            sendRaw(m);
        }
    }

    private void setTool(int t) {
        st.tool = t;
        if (stage != null) stage.toolChanged();
        stateChanged(null);
    }

    /**
     * Fotogramas desde el teclado (F5, F6, F7, con o sin Mayús), los botones y el menú Insertar: los tres hacen lo mismo,
     * y si no se puede, se dice por qué (antes la tecla no hacía nada y parecía que no respondía).
     */
    void frameOp(String name, boolean blank) {
        if (previewOpen()) return; // la vista previa tapa la línea de tiempo
        if (playing) stopHere(); // como en Flash: se detiene y actúa donde quedó el cabezal
        MDoc.Layer L = lay(st.layer);
        if (L == null) return;
        if ("delFrame".equals(name) && rangeOp("delFrames")) return;
        if (L.audio) { Ui.toast(this, "Esta capa es de sonido: elige una capa de dibujo"); return; }
        int f = st.frame;
        switch (name) {
            case "key": insertKey(L, blank); return;
            case "delFrame":
                if (f >= L.len) { Ui.toast(this, "Aquí no hay fotograma que quitar: la capa termina antes"); return; }
                break;
            case "clearKey":
                if (f == 0) { Ui.toast(this, "El primer fotograma siempre es clave"); return; }
                if (!L.keys.containsKey(f)) { Ui.toast(this, "Este fotograma no es clave"); return; }
                break;
        }
        request(op(name, "l", st.layer, "f", f));
    }

    /**
     * Clave (o clave vacío) en el cabezal. Si ahí ya hay uno, o el botón está en "→", va en el fotograma siguiente y el
     * cabezal avanza, como en Flash. Nunca reemplaza un clave que ya existe.
     */
    private void insertKey(MDoc.Layer L, boolean blank) {
        int f = st.frame;
        if (L.keys.containsKey(f) || prefs.getBoolean(blank ? "blankNext" : "keyNext", false)) f++;
        if (L.keys.containsKey(f)) Ui.toast(this, "El fotograma " + (f + 1) + " ya es clave");
        else {
            JSONObject o = op("key", "l", st.layer, "f", f);
            if (blank) try { o.put("blank", 1); } catch (JSONException ignored) { }
            request(o);
        }
        if (f != st.frame) select(st.layer, f);
    }

    private void setFps(int v) { request(op("fps", "v", Math.max(1, Math.min(60, v)))); }

    /** Acciones sobre la selección, que vive en la mesa (extendido). */
    void cmd(String c) {
        if (c.startsWith("pick:")) { if (!isEdit() && !isMesa()) pickHere(c.substring(5)); return; }
        if ("library".equals(c)) { if (!isEdit() && !isMesa()) openLibrary(); return; }
        if ("rec".equals(c)) { if (!isEdit() && !isMesa()) recordVoice(); return; }
        if (c.startsWith("nudge:") && stage != null) {
            String[] p = c.split(":");
            try { stage.nudge(Float.parseFloat(p[1]), Float.parseFloat(p[2])); } catch (Exception ignored) { }
            return;
        }
        if ("delSel".equals(c) && (deleteClip() || rangeOp("clearFrames"))) return;
        if (stage != null) {
            switch (c) {
                case "cutSel": stage.copySelection(true); break;
                case "copySel": stage.copySelection(false); break;
                case "pasteSel": pasteShapes(null); break;
                case "delSel": stage.deleteSelection(); break;
                case "front": stage.orderSelection(true); break;
                case "back": stage.orderSelection(false); break;
                case "up": stage.orderSelection("up"); break;
                case "down": stage.orderSelection("down"); break;
                case "fit": stage.fit(); break;
                case "selAll": stage.selectAll(); break;
                case "toSym": stage.convertToSymbol(); break;
                case "editSym": stage.editSelectedSymbol(); break;
                case "loop0": stage.setInstLoop(0, -1); break;
                case "loop1": stage.setInstLoop(1, -1); break;
                case "loop2": stage.setInstLoop(2, -1); break;
                case "breakSym": stage.breakApart(); break;
            }
            if (!"playHere".equals(c) && !"playMovie".equals(c)) return;
        }
        if ("playHere".equals(c)) { if (!isEdit()) playHere(); return; }
        if ("playMovie".equals(c)) { if (!isEdit()) playMovie(); return; }
        if (!connected) { Ui.toast(this, "Sin conexión con el extendido"); return; }
        send("moCmd", "c", c);
    }

    private void setColor(boolean fill, int color) {
        if (fill) st.fill = color; else st.stroke = color;
        refreshProps();
        stateChanged(fill ? "f" : "s");
    }

    // ================================================================ red
    private void sendRaw(JSONObject m) { if (!isSolo() || desk) LinkService.send(m); }

    private void send(String t, Object... kv) {
        JSONObject m = new JSONObject();
        try {
            m.put("t", t);
            for (int i = 0; i + 1 < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        } catch (JSONException ignored) { }
        sendRaw(m);
    }

    @Override public void onState(boolean on, String info) {
        connected = on;
        dualName = null; // llega enseguida, con moHi o moPrjHi
        if (isMesa() && on) send("moHi", "name", Notice.deviceName(this));
        if (desk && isSolo()) { // PC: se conectó (o se fue) un teléfono como mesa
            // se espera un poco: si el teléfono solo viene a mandar un proyecto, no es una mesa
            if (on) ui.postDelayed(() -> {
                if (connected && !syncPeer) { deskSync(); Ui.toast(this, "Teléfono conectado como mesa: dibuja en él"); }
            }, 1200);
            else {
                if (!syncPeer) Ui.toast(this, "El teléfono se desconectó (puedes seguir aquí)");
                syncPeer = false;
                pcSync.reset();
            }
        } else if (isMesa()) {
            Ui.toast(this, on ? "Conectado con DUAL Motion en el PC" : "Sin conexión con el PC");
        }
        if (isEdit()) {
            if (on) {
                JSONObject m = new JSONObject();
                try { m.put("t", "moFull"); m.put("doc", doc.toJson()); } catch (JSONException ignored) { }
                sendRaw(m);
                sendProj();
                send("moVis", "on", visible);
                Sounds.need(this, doc);
            }
        } else if (isView()) {
            if (!on) { stageShown = false; docReady = false; }
            if (on) { stateChanged(null); if (visible) askStage(); }
        }
        refreshAll();
    }

    @Override public void onMessage(JSONObject m) {
        if (isMesa() && "moPickPrj".equals(m.optString("t"))) { pickProjectForPc(); return; } // lo pide el PC
        if (isMesa() && m.optString("t").startsWith("moPrj")) { if (mesaSync != null) mesaSync.onMessage(m); return; }
        if (desk && m.optString("t").startsWith("moPrj")) { // un teléfono manda o sincroniza un proyecto
            // la mesa del PC manda por su misma conexión: sigue siendo mesa
            if ("moPrjHi".equals(m.optString("t"))) {
                if (!m.optBoolean("mesa")) syncPeer = true;
                setDualName(m.optString("dev"));
            }
            pcSync.onMessage(m);
            return;
        }
        switch (m.optString("t")) {
            case "moHi": // el aparato que se conectó dice su nombre
                setDualName(m.optString("name"));
                break;
            // ---- llegan al principal
            case "mo":
                if (doc.apply(m)) docChanged();
                break;
            case "moFull": {
                JSONObject d = m.optJSONObject("doc");
                if (d != null) doc.load(d);
                clampState();
                stateChanged(null);
                docReady = true;
                refreshAll(); // la mesa (o el principal) muestra el documento nuevo al tiro
                if (stage != null) stage.invalidate();
                if (!pendingReady.isEmpty()) {
                    final ArrayList<Runnable> run = new ArrayList<>(pendingReady);
                    pendingReady.clear();
                    ui.postDelayed(() -> { for (Runnable r : run) r.run(); }, 200);
                }
                Sounds.need(this, doc);
                Sounds.warm(this, doc);
                Images.need(this, doc);
                break;
            }
            case "moVis":
                stageShown = m.optBoolean("on");
                refreshProps();
                break;
            case "moMsg":
                Ui.toast(this, m.optString("msg"));
                break;
            case "moHide": // el principal se fue: la mesa se esconde (vuelve lo que había antes)
                if (isEdit() && visible) moveTaskToBack(true);
                break;
            case "moPick":
                st.pick(m.optInt("sc", st.stroke), m.optInt("fc", st.fill), (float) m.optDouble("sw", st.width));
                refreshProps();
                if (desk) stateChanged(null); // la mesa del teléfono también ve los colores nuevos
                break;
            case "moSel":
                selN = m.optInt("n");
                if (selN > 0 && tl != null) tl.clearRange();
                selSym = m.optString("sym", "");
                if (selSym.isEmpty()) selSym = null;
                selLoop = m.optInt("lp");
                selFx = m.optJSONObject("fx");
                if (selFx != null && selFx.length() == 0) selFx = null;
                refreshProps();
                break;
            case "moEnter":
                if (isView() || desk) enterSymbol(m.optInt("l"), m.optInt("f"), m.optInt("i"));
                break;
            case "moText": // la mesa tocó con la herramienta Texto: se escribe aquí, en el principal
                if (isView() || desk) textDialog(m.optInt("i", -1), (float) m.optDouble("x"), (float) m.optDouble("y"),
                        m.optJSONObject("s") == null ? null : MDoc.Shape.from(m.optJSONObject("s")));
                break;
            case "moExit":
                if (isView() || desk) exitSymbol();
                break;
            case "moQuit":
                if (!desk) quit(false); // un teléfono que se va no cierra el programa del PC
                break;
            // ---- llegan al extendido
            // ---- escenas
            case "moScene": if (!isView()) sceneAction(m.optJSONObject("a")); break;
            case "moScnReq": if (!isView()) sendSceneFile(m.optString("id")); break;
            case "moProj": if (isView()) gotProj(m.optJSONObject("p")); break;
            case "moScenesUi": scenesUi(m.optBoolean("on")); break;
            case "moThumb": if (isView()) gotThumb(m.optString("id"), m.optString("d")); break;
            case "moFile": gotFile(m); break;
            case "moReq": {
                JSONObject o = m.optJSONObject("op");
                if (o != null && stage != null) {
                    stage.clearSel();
                    submit(o);
                    if (!lastOk && "add".equals(o.optString("op"))) {
                        MDoc.Layer FL = lay(o.optInt("l", -1));
                        send("moMsg", "msg", FL == null ? "No se pudo poner: esa capa ya no existe"
                                : FL.audio ? "No se pudo poner: la capa elegida es de sonido. Elige una capa de dibujo"
                                : "No se pudo poner en la capa \"" + FL.name + "\"");
                    }
                }
                break;
            }
            case "moState": {
                int oldTool = st.tool;
                String oldSym = st.sym;
                st.from(m);
                if (stage != null) {
                    if (!oldSym.equals(st.sym)) { stage.clearSel(); stage.toolChanged(); }
                    if (oldTool != st.tool) stage.toolChanged();
                    String ap = m.optString("ap", "");
                    if (!ap.isEmpty()) stage.styleSelection(ap);
                }
                refreshAll();
                break;
            }
            case "moPlay":
                if (m.optBoolean("on")) startPlay(m.optInt("f"));
                else { stopPlay(false); st.frame = m.optInt("f", st.frame); refreshAll(); }
                break;
            case "moTick":
                if (playing) {
                    int f = m.optInt("f"), len = doc.length();
                    int diff = ((f - pFrame) % len + len) % len;
                    if (diff > len / 2) diff -= len;
                    if (Math.abs(diff) > 1) { pf0 = f; pt0 = System.nanoTime(); pFrame = f; onPlayFrame(); }
                }
                break;
            case "moCmd":
                if ("fx".equals(m.optString("c"))) { if (stage != null) stage.setFx(m.optJSONObject("fx")); break; }
                cmd(m.optString("c"));
                break;
            case "moClip": // se copiaron fotogramas en el otro teléfono
                clip = m.optJSONObject("c");
                refreshProps();
                break;
        }
    }

    /** PC: lo que llega de un teléfono que manda o sincroniza un proyecto. */
    private final PcSync.Pc pcSync = new PcSync.Pc(this);
    /** PC: el teléfono conectado vino a mandar un proyecto (no es una mesa). */
    private boolean syncPeer;

    boolean fileDirtyNow() { return fileDirty; }

    // ---------------------------------------------------------------- barra de notificaciones del PC
    private Notice.Bar noticeBar;
    /** Arma la barra de menús del PC (Menus, en desktop/src); la pone DesktopMain. */
    static java.util.function.Function<MotionActivity, View> deskMenu;
    /** Nombre del aparato conectado en modo dual (null si no lo ha dicho). */
    private String dualName;
    /** Hora de la última copia automática ("14:32"), o null. */
    private String autoAt;

    private void setDualName(String n) {
        if (n == null || n.trim().isEmpty()) return;
        dualName = n.trim();
        if (noticeBar != null) noticeBar.refresh();
    }

    private String dualShown() {
        return !connected ? null : dualName != null ? dualName : "Dual " + LinkService.peer(); // versión de antes: sin nombre
    }

    /** ¿Hay trabajo que no está en un archivo .dmo? */
    private boolean unsaved() { return prefs.getString("docUri", null) == null ? hasContent() : fileDirty; }

    private String idleText() {
        String auto = autoAt == null ? "" : "Copia automática " + autoAt;
        if (!unsaved()) return prefs.getString("docUri", null) == null ? "Listo" : "Todo guardado";
        if (prefs.getString("docUri", null) == null) return (auto.isEmpty() ? "" : auto + " · ") + "Sin archivo: Ctrl+S para guardar";
        return (auto.isEmpty() ? "" : auto + " · ") + "Hay cambios sin pasar al archivo";
    }

    /** Mesa del PC: el envío de un proyecto que está en curso (por la misma conexión con el PC). */
    PcSync.Phone mesaSync;

    boolean isMesaRole() { return isMesa(); }

    /** Mesa del PC: elegir un .dmo de la memoria del teléfono y mandarlo al PC. */
    void pickProjectForPc() {
        if (!connected) { Ui.toast(this, "Sin conexión con el PC"); return; }
        Files.pickProject(this);
    }

    /** Lo eligió en la memoria del teléfono: se manda por la conexión de la mesa. */
    void sendPickedToPc(android.net.Uri u) {
        mesaSync = new PcSync.Phone(this, u);
        mesaSync.start();
    }

    /** PC: Teléfono › Traer un proyecto. */
    void askPhoneProject() {
        if (connected && !syncPeer) {
            send("moPickPrj");
            Ui.toast(this, "Elige el proyecto en el teléfono (se abrió su lista de archivos)");
            return;
        }
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Traer un proyecto del teléfono")
                .setMessage("Conecta el teléfono: abre DUAL Motion en él (misma red), elige \"Mesa del PC\" "
                        + "(o ☰ › Cambiar el papel › Mesa del PC) y toca este PC en la lista. Después vuelve a esta opción: en el teléfono se abre su "
                        + "lista de archivos para elegir el proyecto.\n\nTambién puedes mandarlo desde el teléfono: "
                        + "☰ › Enviar al PC / sincronizar (lo que tiene abierto) o, como mesa, ☰ › Enviar un proyecto al PC.")
                .setPositiveButton("OK", null).show();
    }

    /** Tras recuperar una copia: queda como trabajo sin guardar (con el aviso del punto). */
    void markDirtyAfterRecover() { setFileDirty(true); refreshDocLabel(); }

    /** Hay algo hecho (dibujos, sonidos o varias escenas): no se puede tirar sin guardar. */
    boolean hasContent() {
        if (movie.scenes.size() > 1 || !doc.sounds.isEmpty() || !doc.images.isEmpty()) return true;
        for (MDoc.Layer L : doc.layers) for (MDoc.Key k : L.keys.values()) if (!k.shapes.isEmpty()) return true;
        return !doc.symbols.isEmpty();
    }

    /** PC: le manda a la mesa del teléfono el documento entero y el estado (al conectarse o al cambiar de escena). */
    private void deskSync() {
        if (!desk || !isSolo() || !connected || syncPeer) return;
        JSONObject m = new JSONObject();
        try { m.put("t", "moFull"); m.put("doc", doc.toJson()); } catch (JSONException ignored) { }
        sendRaw(m);
        stateChanged(null);
    }

    // ================================================================ archivos .dmo
    SharedPreferences prefs() { return prefs; }

    /** Carga un documento abierto (se puede deshacer). En el principal se le pide al extendido. */
    /** Lo abierto desde un archivo (leído de corrido). En un solo teléfono pasa directo, sin armar el JSON. */
    void loadDoc(MDoc nd) {
        if (isSolo()) {
            doc.replaceWith(nd);
            journalN++;
            snapshot(false); // ya: si se sigue dibujando, el diario nuevo no debe mezclarse con el del documento anterior
            clampState();
            docChanged();
            stateChanged(null);
            Sounds.warm(this, doc);
            deskSync();
            return;
        }
        loadDoc(nd.toJson());
    }

    void loadDoc(JSONObject d) {
        if (isView()) { // primero viajan los sonidos que trae el archivo, después la orden
            org.json.JSONArray ss = d.optJSONArray("sounds");
            for (int i = 0; ss != null && i < ss.length(); i++) {
                JSONObject so = ss.optJSONObject(i);
                if (so != null) Sounds.sendFile(this, so.optString("id"), so.optString("ext"));
            }
            org.json.JSONArray is = d.optJSONArray("images");
            for (int i = 0; is != null && i < is.length(); i++) {
                JSONObject io = is.optJSONObject(i);
                if (io != null) Images.sendFile(this, io.optString("id"), io.optString("ext"));
            }
        }
        request(op("load", "doc", d));
    }

    // ================================================================ elegir archivos
    /**
     * Con dos teléfonos, los archivos (sonidos, música, imágenes) se eligen SIEMPRE en el principal: ahí están
     * los del usuario. Si el botón se tocó en el extendido, se le pide al principal que abra el selector.
     * Devuelve true si se mandó a pedir.
     */
    private boolean pickOnPrincipal(String what) {
        if (!isEdit()) return false;
        if (!connected) { Ui.toast(this, "Sin conexión con el principal (los archivos se eligen ahí)"); return true; }
        send("moCmd", "c", "pick:" + what);
        Ui.toast(this, "Elige el archivo en el teléfono de arriba");
        return true;
    }

    /** El selector, abierto aquí (principal o solo). */
    private void pickHere(String what) {
        switch (what) {
            case "audio": addSound(); break;
            case "track": soundForTrack = true; Files.pickAudio(this); break;
            case "image": addImage(); break;
        }
    }

    // ================================================================ sonido
    @Override public void addSound() {
        if (pickOnPrincipal("audio")) return;
        if (isView() && !connected) { Ui.toast(this, "Sin conexión con el extendido"); return; }
        if (st.inSymbol()) { Ui.toast(this, "El sonido va en la escena: sal del símbolo primero"); return; }
        Files.pickAudio(this);
    }

    /** Llegó un archivo de sonido elegido: se importa y se pone en el cabezal (en una capa de sonido). */
    void importSound(Uri u) {
        Ui.toast(this, "Cargando el sonido… (uno de varios minutos puede tardar un rato)");
        Notice.begin("importar", "Cargando el sonido…");
        Sounds.importUri(this, u, (snd, err) -> {
            Notice.end("importar", snd == null ? null : "Sonido cargado: " + snd.name);
            if (snd == null) { Ui.toast(this, "No se pudo cargar el sonido: " + err); return; }
            if (!isSolo()) Sounds.sendFile(this, snd.id, snd.ext); // el archivo viaja al otro teléfono antes que las órdenes
            if (soundForTrack) { soundForTrack = false; addTrack(snd); return; }
            request(op("sndAdd", "id", snd.id, "name", snd.name, "ext", snd.ext, "dur", snd.dur));
            if (st.frame == 0) { placeSound(snd, 0); return; }
            String[] items = {"En el cabezal (fotograma " + (st.frame + 1) + ")", "Al comienzo (fotograma 1) · música de fondo"};
            new AlertDialog.Builder(this, Theme.dialog())
                    .setTitle("¿Dónde empieza \"" + snd.name + "\"?")
                    .setItems(items, (d, w) -> placeSound(snd, w == 0 ? st.frame : 0))
                    .setOnCancelListener(d -> placeSound(snd, st.frame))
                    .show();
        });
    }

    /**
     * Pone el sonido desde el fotograma f. Nunca encima de otro: si la capa de sonido elegida tiene ese tramo libre
     * va ahí; si no, en una capa de sonido nueva (con el nombre del sonido) arriba de la actual, que queda elegida.
     */
    private void placeSound(MDoc.Sound snd, int f) {
        if (st.inSymbol()) { Ui.toast(this, "El sonido va en la escena: sal del símbolo y agrégalo de nuevo"); return; }
        MDoc.Clip c = new MDoc.Clip();
        c.s = snd.id;
        c.at = (int) ((long) f * 1000 / doc.fps);
        c.in = 0;
        c.len = Math.max(1, snd.dur);
        int l = Math.max(0, Math.min(st.layer, doc.layers.size() - 1));
        MDoc.Layer L = lay(l);
        boolean free = L != null && L.audio;
        if (free) for (MDoc.Clip k : L.clips) if (c.at < k.end() && k.at < c.end()) { free = false; break; }
        if (!free) {
            request(op("layerAdd", "at", l, "audio", 1));
            request(op("layer", "l", l, "name", snd.name));
        }
        try { request(op("clipAdd", "l", l, "c", c.toJson())); } catch (JSONException ignored) { }
        st.layer = l;
        st.frame = f;
        if (tl != null) { tl.clearClipSel(); tl.ensureVisible(f); }
        stateChanged(null);
        int anim = doc.durationMs();
        if (c.end() > anim + 500)
            Ui.toast(this, String.format(Locale.US, "Sonido agregado: %s. Dura %.1f s y la animación termina en %.1f s: "
                    + "alarga los fotogramas (F5) para oírlo completo", snd.name, c.end() / 1000f, anim / 1000f));
        else Ui.toast(this, "Sonido agregado: " + snd.name);
    }

    // ================================================================ grabar voz (en el principal)
    private android.media.MediaRecorder recorder;
    private Runnable recStop;
    /** Mientras se graba con la animación andando: sin los otros sonidos (que el micrófono no los recoja). */
    private boolean recMute;

    /**
     * Graba con el micrófono desde el fotograma del cabezal; al detener, la voz queda como un sonido de la
     * biblioteca y se pone en una capa de sonido libre (o nueva) desde ese fotograma. Opcional: la animación
     * avanza mientras se habla, para doblar en sincronía.
     */
    void recordVoice() {
        if (isEdit()) {
            if (!connected) { Ui.toast(this, "Sin conexión con el principal"); return; }
            send("moCmd", "c", "rec");
            Ui.toast(this, "Graba desde el teléfono de arriba (ahí está el micrófono que se usa)");
            return;
        }
        if (isView() && !connected) { Ui.toast(this, "Sin conexión con el extendido"); return; }
        if (st.inSymbol()) { Ui.toast(this, "El sonido va en la escena: sal del símbolo primero"); return; }
        if (recorder != null) return;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            keepStage = true;
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 11);
            return;
        }
        if (playing) stopHere();
        final int from = st.rootFrame();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(6));
        final TextView time = Ui.label(this, "0:00.0", 34, Ui.INK);
        time.setGravity(Gravity.CENTER);
        box.addView(time, new LinearLayout.LayoutParams(-1, -2));
        // nivel del micrófono
        final View level = new View(this);
        level.setBackgroundColor(Ui.GREEN);
        final FrameLayout lvBox = new FrameLayout(this);
        lvBox.setBackgroundColor(Ui.SUNK);
        lvBox.addView(level, new FrameLayout.LayoutParams(0, -1));
        LinearLayout.LayoutParams lvp = new LinearLayout.LayoutParams(-1, dp(8));
        lvp.topMargin = dp(6); lvp.bottomMargin = dp(10);
        box.addView(lvBox, lvp);
        final TextView info = Ui.label(this, "Empieza en el fotograma " + (from + 1) + ". Toca ● Grabar y habla.", 13, Ui.INK2);
        box.addView(info);
        final android.widget.CheckBox play = new android.widget.CheckBox(this);
        play.setText("Reproducir la animación mientras grabo (para doblar)");
        play.setChecked(prefs.getBoolean("recPlay", true));
        box.addView(play);
        final android.widget.CheckBox hear = new android.widget.CheckBox(this);
        hear.setText("Escuchar los otros sonidos (mejor con audífonos)");
        hear.setChecked(prefs.getBoolean("recHear", false));
        box.addView(hear);
        final TextView go = new TextView(this);
        go.setText("●  Grabar");
        go.setTextSize(20);
        go.setGravity(Gravity.CENTER);
        go.setTextColor(0xFFFFFFFF);
        go.setBackgroundColor(0xFFD93025);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, dp(56));
        gp.topMargin = dp(12);
        box.addView(go, gp);

        final AlertDialog dlg = new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("🎙 Grabar voz")
                .setView(box)
                .setNegativeButton("Cancelar", null)
                .setCancelable(false)
                .create();
        final File tmp = new File(getCacheDir(), "voz-" + System.currentTimeMillis() + ".m4a");
        final long[] t0 = {0};
        final boolean[] wasLoop = {false};
        final Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            if (recorder == null) return;
            long ms = System.currentTimeMillis() - t0[0];
            time.setText(String.format(Locale.US, "%d:%02d.%d", ms / 60000, (ms / 1000) % 60, (ms / 100) % 10));
            int amp = 0;
            try { amp = recorder.getMaxAmplitude(); } catch (Exception ignored) { }
            float lv = amp <= 0 ? 0 : (float) Math.min(1, Math.max(0, (20 * Math.log10(amp / 32767.0) + 50) / 50));
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) level.getLayoutParams();
            lp.width = (int) (lvBox.getWidth() * lv);
            level.setLayoutParams(lp);
            level.setBackgroundColor(lv > 0.92f ? 0xFFD93025 : Ui.GREEN);
            ui.postDelayed(tick[0], 80);
        };
        // detener: keep = guardar lo grabado
        final java.util.function.Consumer<Boolean> finish = keep -> {
            if (recorder == null) return;
            android.media.MediaRecorder r = recorder;
            recorder = null;
            recStop = null;
            Notice.end("voz", null);
            long ms = System.currentTimeMillis() - t0[0];
            boolean ok = true;
            try { r.stop(); } catch (Exception e) { ok = false; } // demasiado corta: no hay nada
            r.release();
            if (playing) stopPlay(false);
            recMute = false;
            loop = wasLoop[0];
            st.setRootFrame(from);
            stateChanged(null);
            if (dlg.isShowing()) dlg.dismiss();
            if (!keep || !ok || ms < 300) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                if (keep) Ui.toast(this, "La grabación quedó muy corta");
                return;
            }
            int n = 1;
            for (MDoc.Sound sd : doc.sounds) if (sd.name.startsWith("Voz ")) n++;
            final String name = "Voz " + n;
            Ui.toast(this, "Guardando la voz…");
            Sounds.adoptFile(this, tmp, Sounds.newId(), "m4a", name, (snd, err) -> {
                if (snd == null) { Ui.toast(this, "No se pudo guardar la voz: " + err); return; }
                whenReady(() -> {
                    if (!isSolo()) Sounds.sendFile(this, snd.id, snd.ext); // el archivo viaja antes que las órdenes
                    request(op("sndAdd", "id", snd.id, "name", snd.name, "ext", snd.ext, "dur", snd.dur));
                    placeSound(snd, from);
                });
            });
        };
        go.setOnClickListener(v -> {
            if (recorder != null) { finish.accept(true); return; }
            android.media.MediaRecorder r = new android.media.MediaRecorder();
            try {
                r.setAudioSource(android.media.MediaRecorder.AudioSource.MIC);
                r.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4);
                r.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC);
                r.setAudioChannels(1);
                r.setAudioSamplingRate(44100);
                r.setAudioEncodingBitRate(96000);
                r.setMaxDuration(20 * 60 * 1000);
                r.setOutputFile(tmp.getPath());
                r.prepare();
                r.start();
            } catch (Exception e) {
                r.release();
                Ui.toast(this, "No se pudo usar el micrófono: " + e.getMessage());
                return;
            }
            recorder = r;
            Notice.begin("voz", "Grabando voz…");
            recStop = () -> finish.accept(true);
            t0[0] = System.currentTimeMillis();
            prefs.edit().putBoolean("recPlay", play.isChecked()).putBoolean("recHear", hear.isChecked()).apply();
            play.setEnabled(false);
            hear.setEnabled(false);
            go.setText("■  Detener y poner en la capa de sonido");
            go.setTextSize(16);
            go.setBackgroundColor(0xFF333333);
            info.setText("Grabando desde el fotograma " + (from + 1) + "…");
            if (play.isChecked()) { // la animación avanza junto con la voz (en la mesa y en el principal)
                wasLoop[0] = loop;
                loop = false;
                recMute = !hear.isChecked();
                startPlay(from);
                sendPlay(true, from);
                refreshAll();
            }
            ui.post(tick[0]);
        });
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            if (recorder != null) finish.accept(false);
            else dlg.dismiss();
        }));
        dlg.show();
    }

    // ================================================================ imagen (siempre se elige en el principal)
    void addImage() {
        if (pickOnPrincipal("image")) return;
        if (isView() && !connected) { Ui.toast(this, "Sin conexión con el extendido"); return; }
        Files.pickImage(this); // la capa se revisa al ponerla (drawTarget): si no sirve, se usa otra
    }

    /** Llegó la imagen elegida: va al extendido y queda centrada en la mesa, en la capa y el fotograma actuales. */
    void importImage(Uri u) {
        if (Images.looksGif(this, u)) { importGif(u); return; }
        Ui.toast(this, "Cargando la imagen…");
        Notice.begin("importar", "Cargando la imagen…");
        Images.importUri(this, u, (im, err) -> {
            Notice.end("importar", im == null ? null : "Imagen cargada: " + im.name);
            if (im == null) { Ui.toast(this, "No se pudo cargar la imagen: " + err); return; }
            whenReady(() -> {
                if (isView()) Images.sendFile(this, im.id, im.ext);
                Images.afterSends(() -> { // las órdenes, cuando el archivo ya salió
                    request(op("imgAdd", "id", im.id, "name", im.name, "ext", im.ext, "w", im.w, "h", im.h));
                    placeImage(im);
                });
            });
        });
    }

    // ---- lo que espera a que el documento esté (el principal recién vuelto todavía no lo tiene)
    private boolean docReady;
    private final ArrayList<Runnable> pendingReady = new ArrayList<>();

    /**
     * Corre r ahora o, en el principal sin conexión o sin el documento todavía (p. ej. Android cerró la app
     * mientras se elegía la imagen y recién está volviendo), apenas llegue el documento del extendido.
     */
    private void whenReady(Runnable r) {
        if (!isView() || (connected && docReady)) { r.run(); return; }
        pendingReady.add(r);
        Ui.toast(this, "Se agrega apenas se conecte el extendido");
    }

    /**
     * Capa donde poner algo (imagen, símbolo): la elegida si es de dibujo, visible y sin candado; si no, la
     * primera que sirva (queda elegida); si no hay ninguna, una capa nueva arriba. -1 si no se puede.
     */
    private int drawTarget() {
        java.util.List<MDoc.Layer> t = T();
        MDoc.Layer L = lay(st.layer);
        if (L != null && !L.audio && !L.lock && L.vis) return st.layer;
        for (int i = 0; i < t.size(); i++) {
            MDoc.Layer K = t.get(i);
            if (!K.audio && !K.lock && K.vis) {
                st.layer = i;
                stateChanged(null);
                Ui.toast(this, "Va en la capa \"" + K.name + "\" (la elegida " + (L == null ? "no existe" : L.audio ? "es de sonido" : "está bloqueada u oculta") + ")");
                return i;
            }
        }
        request(op("layerAdd", "at", 0));
        st.layer = 0;
        stateChanged(null);
        Ui.toast(this, "Se creó una capa nueva para ponerlo");
        return 0;
    }

    /** Pone una imagen de la biblioteca en el fotograma actual, centrada y achicada para caber. */
    private void placeImage(MDoc.Image im) {
        // tamaño: el de la imagen, achicado para caber en el 80 % del escenario
        float k = Math.min(1f, Math.min(doc.w * 0.8f / im.w, doc.h * 0.8f / im.h));
        float w = im.w * k, h = im.h * k;
        float cx = doc.w / 2f, cy = doc.h / 2f;
        if (st.inSymbol()) { cx = 0; cy = 0; } // dentro de un símbolo: en su punto de registro
        if (drawTarget() < 0) return;
        MDoc.Layer L = lay(st.layer);
        MDoc.Pose p = L == null ? null : MDoc.pose(L, st.frame);
        if (p != null && !st.inSymbol()) { cx -= p.tx; cy -= p.ty; }
        MDoc.Shape s = new MDoc.Shape();
        s.img = im.id;
        s.n = new float[]{cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, cx - w / 2, cy - h / 2};
        s.stroke = 0;
        s.width = 0;
        try { request(op("add", "l", st.layer, "f", st.frame, "s", s.toJson())); } catch (JSONException ignored) { }
        Ui.toast(this, "Imagen \"" + im.name + "\" en el fotograma " + (st.frame + 1) + ": muévela con Selección o Transformación libre");
    }

    /**
     * GIF animado (como en Flash): cada cuadro queda como un fotograma clave en una capa nueva, encima de la
     * actual, desde el cabezal. Cada cuadro dura lo que duraba en el GIF (a los fps del documento). Un GIF de un
     * solo cuadro entra como imagen normal.
     */
    private void importGif(final Uri u) {
        Ui.toast(this, "Leyendo el GIF…");
        Notice.begin("importar", "Leyendo el GIF…");
        Images.importGif(this, u, (frames, delays, name, err) -> {
            Notice.end("importar", frames == null ? null : "GIF cargado: " + name);
            if (frames == null) { Ui.toast(this, "No se pudo cargar el GIF: " + err); return; }
            whenReady(() -> gifReady(frames, delays, name));
        });
    }

    private void gifReady(java.util.List<MDoc.Image> frames, java.util.List<Integer> delays, String name) {
        {
            if (frames.size() == 1) { // no es animado: una imagen más
                MDoc.Image im = frames.get(0);
                if (isView()) Images.sendFile(this, im.id, im.ext);
                Images.afterSends(() -> {
                    request(op("imgAdd", "id", im.id, "name", name, "ext", im.ext, "w", im.w, "h", im.h));
                    placeImage(im);
                });
                return;
            }
            MDoc.Image im0 = frames.get(0);
            float k = Math.min(1f, Math.min(doc.w * 0.8f / im0.w, doc.h * 0.8f / im0.h));
            float w = im0.w * k, h = im0.h * k;
            float cx = doc.w / 2f, cy = doc.h / 2f;
            if (st.inSymbol()) { cx = 0; cy = 0; }
            try {
                org.json.JSONArray ims = new org.json.JSONArray(), fr = new org.json.JSONArray();
                int o = 0;
                for (int i = 0; i < frames.size(); i++) {
                    MDoc.Image im = frames.get(i);
                    if (!isSolo()) Images.sendFile(this, im.id, im.ext); // los archivos viajan antes que la orden
                    ims.put(new JSONObject().put("id", im.id).put("name", im.name).put("ext", im.ext).put("w", im.w).put("h", im.h));
                    int n = Math.max(1, Math.round(delays.get(i) * doc.fps / 1000f));
                    fr.put(new JSONObject().put("img", im.id).put("o", o).put("n", n));
                    o += n;
                }
                final JSONObject g = op("gifAdd", "images", ims, "frames", fr, "name", name, "at", st.layer, "f", st.frame,
                        "x", cx - w / 2, "y", cy - h / 2, "w", w, "h", h);
                final String msg = "GIF agregado: " + frames.size() + " cuadros en la capa \"" + name + "\" (" + o + " fotogramas)";
                Images.afterSends(() -> { request(g); Ui.toast(this, msg); }); // la orden, después de los cuadros
            } catch (JSONException ignored) { }
        }
    }

    @Override public void clipChange(int layer, int index, MDoc.Clip c) {
        try { request(op("clipSet", "l", layer, "i", index, "c", c.toJson())); } catch (JSONException ignored) { }
    }

    /** Cortar en el cabezal: el trozo seleccionado o el que está bajo el cabezal en la capa de sonido actual. */
    private void cutClip() {
        int t = (int) ((long) st.frame * 1000 / doc.fps);
        int l = tl != null && tl.selClipL >= 0 ? tl.selClipL : st.layer;
        MDoc.Layer L = lay(l);
        if (L == null || !L.audio) { Ui.toast(this, "Elige una capa de sonido (o toca un trozo de sonido)"); return; }
        int i = tl != null && tl.selClipL == l ? tl.selClipI : -1;
        if (i < 0 || i >= L.clips.size() || t <= L.clips.get(i).at || t >= L.clips.get(i).end()) {
            i = -1;
            for (int k = L.clips.size() - 1; k >= 0; k--)
                if (t > L.clips.get(k).at && t < L.clips.get(k).end()) { i = k; break; }
        }
        if (i < 0) { Ui.toast(this, "Pon el cabezal sobre un sonido para cortarlo"); return; }
        request(op("clipSplit", "l", l, "i", i, "t", t));
    }

    /** Borra el trozo de sonido elegido en la línea de tiempo; false = no hay uno (se borra lo elegido en la mesa). */
    private boolean deleteClip() {
        if (tl == null || tl.selClipL != st.layer) return false;
        MDoc.Layer L = lay(tl.selClipL);
        if (L == null || !L.audio || tl.selClipI < 0 || tl.selClipI >= L.clips.size()) return false;
        request(op("clipDel", "l", tl.selClipL, "i", tl.selClipI));
        tl.clearClipSel();
        return true;
    }

    @Override public void clipMenu(final int layer, final int index) {
        MDoc.Layer L = lay(layer);
        if (L == null || index >= L.clips.size()) return;
        final MDoc.Clip c = L.clips.get(index);
        MDoc.Sound snd = doc.sound(c.s);
        String[] items = {"Cortar en el cabezal", "Llevar al cabezal", "Volumen…", "Duplicar", "Borrar este sonido"};
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle(snd != null ? "♪ " + snd.name : "Sonido")
                .setItems(items, (d, w) -> {
                    int t = (int) ((long) st.frame * 1000 / doc.fps);
                    switch (w) {
                        case 0:
                            if (t > c.at && t < c.end()) request(op("clipSplit", "l", layer, "i", index, "t", t));
                            else Ui.toast(this, "El cabezal no está sobre este sonido");
                            break;
                        case 1: { MDoc.Clip k = c.copy(); k.at = t; clipChange(layer, index, k); break; }
                        case 2: volumeDialog(layer, index, c); break;
                        case 3: {
                            MDoc.Clip k = c.copy();
                            k.at = c.end();
                            try { request(op("clipAdd", "l", layer, "c", k.toJson())); } catch (JSONException ignored) { }
                            break;
                        }
                        case 4:
                            request(op("clipDel", "l", layer, "i", index));
                            if (tl != null) tl.clearClipSel();
                            break;
                    }
                }).show();
    }

    private void volumeDialog(final int layer, final int index, final MDoc.Clip c) {
        final SeekBar sb = new SeekBar(this);
        sb.setMax(200);
        sb.setProgress(Math.round(c.vol * 100));
        final TextView lab = Ui.label(this, Math.round(c.vol * 100) + " %", 15, Ui.INK);
        lab.setGravity(Gravity.CENTER);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean u) { lab.setText(v + " %"); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), 0);
        box.addView(lab);
        box.addView(sb);
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Volumen").setView(box)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Listo", (d, w) -> {
                    MDoc.Clip k = c.copy();
                    k.vol = sb.getProgress() / 100f;
                    clipChange(layer, index, k);
                }).show();
    }

    // ================================================================ exportar video
    void exportVideo() {
        if (android.os.Build.VERSION.SDK_INT < 29
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            keepStage = true;
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 9);
            return;
        }
        String base = prefs.getString("docName", "Animación");
        if (base.endsWith(".dmo")) base = base.substring(0, base.length() - 4);
        final String name = base + " " + new java.text.SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(new java.util.Date());
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), 0);
        final TextView t = Ui.label(this, "Preparando…", 14, Ui.INK);
        box.addView(t);
        final android.widget.ProgressBar pb = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(1000);
        box.addView(pb);
        final TextView clock = Ui.label(this, "", 12, Ui.INK3); // tiempo y, si se queda quieto, el aviso
        box.addView(clock);
        final TextView warn = Ui.label(this, "", 13, Ui.DANGER);
        warn.setVisibility(View.GONE);
        warn.setPadding(0, dp(6), 0, 0);
        box.addView(warn);
        // lo que se muestra y cuándo cambió por última vez (lo escriben los pasos desde el hilo de exportar)
        final String[] what = {"Preparando…"};
        final long[] changed = {System.currentTimeMillis()}, started = {System.currentTimeMillis()};
        final String[] lastKey = {""};
        final boolean[] over = {false};
        final java.util.function.BiConsumer<String, String> show = (text, key) -> ui.post(() -> {
            if (over[0]) return;
            t.setText(text);
            Notice.begin("exportar", "Exportando video · " + text);
            what[0] = text;
            if (!key.equals(lastKey[0])) { lastKey[0] = key; changed[0] = System.currentTimeMillis(); }
        });
        final AlertDialog dlg = new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Exportando video").setView(box).setCancelable(false)
                .setNegativeButton("Cancelar", (d, w) -> Export.cancel = true)
                .setNeutralButton("Copiar detalle", null).show();
        // "Copiar detalle": qué hacía, hace cuánto y en qué línea está el hilo de exportar (para reportar el error)
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            StringBuilder sb = new StringBuilder();
            sb.append("DUAL Motion ").append(Updater.installed(this)).append(" · ").append(android.os.Build.MANUFACTURER)
                    .append(' ').append(android.os.Build.MODEL).append(" · Android ").append(android.os.Build.VERSION.RELEASE).append('\n');
            sb.append("Exportando: ").append(what[0]).append('\n');
            sb.append("Sin cambios hace ").append((System.currentTimeMillis() - changed[0]) / 1000).append(" s; total ")
                    .append((System.currentTimeMillis() - started[0]) / 1000).append(" s\n");
            if (!fetching.isEmpty()) sb.append("Escenas que faltan del extendido: ").append(fetching.size()).append('\n');
            for (java.util.Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                if (!e.getKey().getName().startsWith("dm-exportar")) continue;
                sb.append("Hilo ").append(e.getKey().getName()).append(" (").append(e.getKey().getState()).append("):\n");
                StackTraceElement[] tr = e.getValue();
                for (int i = 0; i < Math.min(18, tr.length); i++) sb.append("  at ").append(tr[i]).append('\n');
            }
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("DUAL Motion", sb.toString()));
            Ui.toast(this, "Detalle copiado: pégalo en un mensaje para reportarlo");
        });
        // vigilante: cada segundo el tiempo; si un paso lleva mucho sin avanzar, se dice qué y qué hacer
        final Runnable[] watch = new Runnable[1];
        watch[0] = () -> {
            if (over[0] || !dlg.isShowing()) return;
            long now = System.currentTimeMillis(), still = (now - changed[0]) / 1000, all = (now - started[0]) / 1000;
            clock.setText(String.format(Locale.US, "Tiempo: %d:%02d", all / 60, all % 60));
            if (!fetching.isEmpty() && what[0].startsWith("Trayendo"))
                t.setText("Trayendo las escenas del extendido… (faltan " + fetching.size() + ")");
            int limit = what[0].startsWith("Leyendo") || what[0].startsWith("Codificando el sonido") ? 60 : 25;
            if (still >= limit) {
                warn.setVisibility(View.VISIBLE);
                String why = what[0].startsWith("Trayendo") ? "Revisa que el extendido siga conectado y con DUAL Motion abierto."
                        : what[0].startsWith("Iniciando el codificador") || what[0].startsWith("Iniciando el dibujo")
                        ? "Puede que este teléfono no tenga un codificador de video compatible."
                        : what[0].startsWith("Leyendo") ? "Los audios muy largos tardan; si no cambia en unos minutos, algo anda mal."
                        : "Puede que el teléfono esté sin memoria o que algo se trabó.";
                warn.setText("⚠ Lleva " + still + " s sin avanzar en: " + what[0] + "\n" + why
                        + "\nPuedes esperar, cancelar o tocar \"Copiar detalle\" para reportarlo.");
            } else warn.setVisibility(View.GONE);
            ui.postDelayed(watch[0], 1000);
        };
        ui.postDelayed(watch[0], 1000);
        if (movie.order.isEmpty()) { over[0] = true; try { dlg.dismiss(); } catch (Exception ignored) { } Ui.toast(this, "La película no tiene escenas (Escenas › Agregar a la película)"); return; }
        final java.util.HashMap<String, File> files = new java.util.HashMap<>();
        for (String id : movie.order) files.put(id, sceneSrcFile(id));
        final Movie mv = Movie.from(movie.toJson());
        final Export.Listener lis = new Export.Listener() {
            @Override public void progress(int done, int total) {
                ui.post(() -> pb.setProgress(done * 1000 / Math.max(1, total)));
                show.accept("Dibujando y codificando: fotograma " + done + " de " + total, "f" + done);
            }
            @Override public void step(String w, long n, long total) {
                if (total > 0) {
                    int pct = (int) (n * 100 / total);
                    show.accept(w + " · " + pct + " %", w + pct);
                } else show.accept(w, w);
            }
            @Override public void finished(Uri uri, String error) {
                ui.post(() -> {
                    over[0] = true;
                    Notice.end("exportar", uri == null ? null : "Video exportado");
                    try { dlg.dismiss(); } catch (Exception ignored) { }
                    if (uri == null) {
                        // una copia de escena dañada no debe quedar: la próxima vez se trae de nuevo
                        if (isView() && error != null && !error.startsWith("Cancelado")) dropSceneCopies();
                        Ui.toast(MotionActivity.this, "No se pudo exportar: " + error
                                + (isView() && error != null && !error.startsWith("Cancelado") ? ". Inténtalo de nuevo" : ""));
                        return;
                    }
                    exported(uri, name);
                });
            }
        };
        if (!missingScenes(mv.order).isEmpty()) {
            if (!connected) { over[0] = true; try { dlg.dismiss(); } catch (Exception ignored) { } Ui.toast(this, "Sin conexión con el extendido (ahí están las escenas)"); return; }
            show.accept("Trayendo las escenas del extendido…", "fetch");
        }
        dlg.setOnDismissListener(d -> { over[0] = true; Notice.end("exportar", null); });
        withScenes(new ArrayList<>(mv.order), true, () -> { if (dlg.isShowing()) Export.startMovie(this, mv, doc, files, name, lis); });
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 9 && res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) exportVideo();
        if (code == 11) {
            if (res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) recordVoice();
            else Ui.toast(this, "Sin permiso para el micrófono no se puede grabar");
        }
        if (code == 10 && res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) exportPngDialog(pngFrame);
    }

    // ================================================================ exportar un fotograma como PNG
    private int pngFrame;

    /** Elegir tamaño y fondo, y guardar el fotograma f de la escena en Imágenes › DUAL Motion. */
    void exportPngDialog(final int f) {
        pngFrame = f;
        if (android.os.Build.VERSION.SDK_INT < 29
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            keepStage = true;
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 10);
            return;
        }
        final float[] scales = {1, 2, 4};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(Ui.label(this, "Tamaño", 14, Ui.INK));
        final android.widget.RadioGroup rg = new android.widget.RadioGroup(this);
        String[] names = {"Normal", "Doble", "Cuádruple"};
        for (int i = 0; i < scales.length; i++) {
            int[] wh = Export.pngSize(doc, scales[i]);
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setId(100 + i);
            rb.setText(names[i] + "  ·  " + wh[0] + " × " + wh[1]);
            rg.addView(rb);
        }
        int last = Math.max(0, Math.min(scales.length - 1, prefs.getInt("pngScale", 0)));
        rg.check(100 + last);
        box.addView(rg);
        final android.widget.CheckBox cb = new android.widget.CheckBox(this);
        cb.setText("Fondo transparente (sin el blanco del escenario)");
        cb.setChecked(prefs.getBoolean("pngClear", false));
        box.addView(cb);
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Fotograma " + (f + 1) + " como imagen")
                .setView(box)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Exportar", (d, w) -> {
                    int i = Math.max(0, Math.min(scales.length - 1, rg.getCheckedRadioButtonId() - 100));
                    prefs.edit().putInt("pngScale", i).putBoolean("pngClear", cb.isChecked()).apply();
                    exportPng(f, scales[i], cb.isChecked());
                }).show();
    }

    private void exportPng(int f, float scale, boolean clear) {
        String base = prefs.getString("docName", "Animación");
        if (base.endsWith(".dmo")) base = base.substring(0, base.length() - 4);
        final String name = base + " - fotograma " + (f + 1) + " " + new java.text.SimpleDateFormat("yyyy-MM-dd HHmmss", Locale.US).format(new java.util.Date());
        Ui.toast(this, "Exportando el fotograma " + (f + 1) + "…");
        Notice.begin("png", "Exportando el fotograma " + (f + 1) + "…");
        Export.png(this, doc, f, scale, clear, name, (uri, err) -> {
            Notice.end("png", uri == null ? null : "Imagen exportada");
            if (uri == null) { Ui.toast(this, "No se pudo exportar la imagen: " + err); return; }
            new AlertDialog.Builder(this, Theme.dialog())
                    .setTitle("Imagen lista")
                    .setMessage(name + ".png\nQuedó en Imágenes › DUAL Motion.")
                    .setNegativeButton("Cerrar", null)
                    .setNeutralButton("Compartir", (d, w) -> {
                        try {
                            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("image/png")
                                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Compartir imagen"));
                        } catch (Exception e) { Ui.toast(this, "No se pudo compartir"); }
                    })
                    .setPositiveButton("Ver", (d, w) -> {
                        try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/png")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); }
                        catch (Exception e) { Ui.toast(this, "No hay app para ver la imagen"); }
                    }).show();
        });
    }

    private void exported(final Uri uri, String name) {
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Video listo")
                .setMessage(name + ".mp4\n" + (desk ? "Quedó en Videos › DUAL Motion." : "Quedó en Películas › DUAL Motion."))
                .setNegativeButton("Cerrar", null)
                .setNeutralButton("Compartir", (d, w) -> {
                    try {
                        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("video/mp4")
                                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Compartir video"));
                    } catch (Exception e) { Ui.toast(this, "No se pudo compartir"); }
                })
                .setPositiveButton("Ver", (d, w) -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); }
                    catch (Exception e) { Ui.toast(this, "No hay app para ver el video"); }
                }).show();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        Files.onResult(this, req, res, data);
        hideBars();
        refreshProps();
    }

    // ================================================================ StageView.Host
    @Override public MDoc doc() { return doc; }
    @Override public State st() { return st; }
    @Override public int shownFrame() { return playing ? pFrame : st.frame; }
    @Override public boolean playing() { return playing; }

    @Override public void picked(int stroke, int fill, float width) {
        st.pick(stroke, fill, width);
        if (isEdit() || isMesa()) send("moPick", "sc", st.stroke, "fc", st.fill, "sw", (double) st.width);
        Ui.toast(this, "Colores tomados");
        refreshProps();
    }

    @Override public void selChanged(int n, MDoc.Shape inst, MDoc.Shape first) {
        selN = n;
        if (n > 0 && tl != null) tl.clearRange(); // se eligió algo en la mesa: las teclas son para eso
        MDoc.Symbol Y = inst == null ? null : doc.symbol(inst.sym);
        selSym = Y == null ? null : Y.name;
        selLoop = inst == null ? 0 : inst.loop;
        selFx = first == null ? null : first.fxJson();
        if (isEdit() || isMesa()) send("moSel", "n", n, "sym", selSym == null ? "" : selSym, "lp", selLoop,
                "fx", selFx == null ? new JSONObject() : selFx);
        else refreshProps();
    }

    // ================================================================ editar un símbolo en el lugar
    // ================================================================ biblioteca (como la de Flash)
    private int libTab; // 0 símbolos, 1 imágenes, 2 sonidos

    /**
     * Biblioteca del documento (común a todas las escenas): símbolos, imágenes y sonidos, con buscador. Tocar uno
     * lo pone (símbolo e imagen en el centro de la mesa, en la capa y fotograma actuales; sonido en el cabezal);
     * mantener presionado para cambiarle el nombre. Se abre siempre en el principal.
     */
    void openLibrary() {
        if (isEdit()) {
            if (!connected) { Ui.toast(this, "Sin conexión con el principal"); return; }
            send("moCmd", "c", "library");
            Ui.toast(this, "La biblioteca se abrió en el teléfono de arriba");
            return;
        }
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(6), dp(14), 0);
        final EditText q = new EditText(this);
        q.setHint("🔍 Buscar por nombre");
        q.setSingleLine(true);
        q.setInputType(InputType.TYPE_CLASS_TEXT);
        box.addView(q, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout tabs = new LinearLayout(this);
        box.addView(tabs, new LinearLayout.LayoutParams(-1, dp(40)));
        final ScrollView sc = new ScrollView(this);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sc.addView(list);
        int hgt = (int) (getResources().getDisplayMetrics().heightPixels * (half() ? 0.45f : 0.55f));
        box.addView(sc, new LinearLayout.LayoutParams(-1, hgt));
        final AlertDialog dlg = new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("📚 Biblioteca")
                .setView(box)
                .setNegativeButton("Cerrar", null)
                .setNeutralButton("Importar imagen…", (d, w) -> addImage())
                .create();
        final TextView[] tb = new TextView[3];
        final Runnable[] fill = new Runnable[1];
        String[] names = {"Símbolos", "Imágenes", "Sonidos"};
        int[] counts = {doc.symbols.size(), doc.images.size(), doc.sounds.size()};
        for (int i = 0; i < 3; i++) {
            final int k = i;
            TextView t = new TextView(this);
            t.setText(names[i] + " (" + counts[i] + ")");
            t.setGravity(Gravity.CENTER);
            t.setTextSize(13);
            t.setOnClickListener(v -> { libTab = k; fill[0].run(); });
            tabs.addView(t, new LinearLayout.LayoutParams(0, -1, 1));
            tb[i] = t;
        }
        fill[0] = () -> {
            for (int i = 0; i < 3; i++) {
                boolean on = i == libTab;
                tb[i].setTextColor(on ? 0xFFFFFFFF : Ui.INK);
                tb[i].setBackgroundColor(on ? Ui.FILL : Ui.SUNK);
            }
            fillLibrary(list, libTab, norm(q.getText().toString()), dlg);
            sc.scrollTo(0, 0);
        };
        q.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
            @Override public void onTextChanged(CharSequence a, int b, int c, int d) { }
            @Override public void afterTextChanged(android.text.Editable e) { fill[0].run(); }
        });
        if (counts[libTab] == 0) for (int i = 0; i < 3; i++) if (counts[i] > 0) { libTab = i; break; }
        fill[0].run();
        dlg.show();
    }

    /** Sin mayúsculas ni tildes (para buscar "camion" y encontrar "Camión"). */
    private static String norm(String s) {
        return java.text.Normalizer.normalize(s == null ? "" : s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).trim();
    }

    private void fillLibrary(LinearLayout list, int tab, String query, AlertDialog dlg) {
        list.removeAllViews();
        final int px = dp(52);
        int shown = 0;
        if (tab == 0) {
            java.util.Map<String, Integer> uses = symbolUses();
            for (final MDoc.Symbol Y : doc.symbols) {
                if (!query.isEmpty() && !norm(Y.name).contains(query)) continue;
                int u = uses.containsKey(Y.id) ? uses.get(Y.id) : 0;
                final android.widget.ImageView iv = libRow(list, "◈ " + Y.name,
                        MDoc.length(Y.layers) + " cuadro(s) · " + (u == 0 ? "sin usar en esta escena" : "usado " + u + " vez/veces en esta escena"),
                        () -> { dlg.dismiss(); placeSymbol(Y); },
                        () -> renameLib("symName", Y.id, Y.name, dlg));
                ui.post(() -> { try { iv.setImageBitmap(Render.symbolThumb(doc, Y, px)); } catch (Throwable ignored) { } });
                shown++;
            }
        } else if (tab == 1) {
            for (final MDoc.Image im : doc.images) {
                if (!query.isEmpty() && !norm(im.name).contains(query)) continue;
                final android.widget.ImageView iv = libRow(list, "🖼 " + im.name, im.w + " × " + im.h + " px",
                        () -> { dlg.dismiss(); whenReady(() -> placeImage(im)); },
                        () -> renameLib("imgName", im.id, im.name, dlg));
                final android.content.Context app = getApplicationContext();
                new Thread(() -> {
                    android.graphics.Bitmap b = Images.thumb(app, im, px);
                    if (b != null) ui.post(() -> iv.setImageBitmap(b));
                }, "dm-miniatura").start();
                shown++;
            }
        } else {
            for (final MDoc.Sound sd : doc.sounds) {
                if (!query.isEmpty() && !norm(sd.name).contains(query)) continue;
                android.widget.ImageView iv = libRow(list, "♪ " + sd.name,
                        String.format(Locale.US, "%d:%02d", sd.dur / 60000, (sd.dur / 1000) % 60) + " · tócalo para ponerlo en el cabezal",
                        () -> { dlg.dismiss(); whenReady(() -> placeSound(sd, st.frame)); },
                        () -> renameLib("sndName", sd.id, sd.name, dlg));
                iv.setVisibility(View.GONE);
                shown++;
            }
        }
        if (shown == 0) {
            String[] empty = {"Todavía no hay símbolos: selecciona un dibujo y conviértelo en símbolo (◈).",
                    "Todavía no hay imágenes: impórtalas con 🖼.",
                    "Todavía no hay sonidos: agrégalos con " + where("Archivo", desk ? "Importar › Sonido" : "Agregar sonido") + "."};
            TextView t = Ui.label(this, query.isEmpty() ? empty[tab] : "Nada con ese nombre.", 13, Ui.INK3);
            t.setPadding(dp(4), dp(16), dp(4), dp(16));
            list.addView(t);
        }
    }

    /** Una fila de la biblioteca: miniatura, nombre y detalle. Devuelve la miniatura (se llena después). */
    private android.widget.ImageView libRow(LinearLayout list, String name, String info, Runnable tap, Runnable hold) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(6), dp(4), dp(6));
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        iv.setBackgroundColor(Ui.SUNK);
        row.addView(iv, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, 0, 0);
        TextView n = Ui.label(this, name, 15, Ui.INK);
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(n);
        col.addView(Ui.label(this, info, 12, Ui.INK3));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        row.setOnClickListener(v -> tap.run());
        row.setOnLongClickListener(v -> { hold.run(); return true; });
        list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return iv;
    }

    private void renameLib(final String opName, final String id, String now, final AlertDialog lib) {
        final EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setText(now);
        e.selectAll();
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Cambiar el nombre")
                .setView(e)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Listo", (d, w) -> {
                    String nm = e.getText().toString().trim();
                    if (nm.isEmpty()) return;
                    request(op(opName, "id", id, "name", nm));
                    lib.dismiss();
                    ui.postDelayed(this::openLibrary, 350); // de nuevo, con el nombre nuevo
                }).show();
    }

    /** Cuántas instancias de cada símbolo hay en la escena abierta (y dentro de sus símbolos). */
    private java.util.Map<String, Integer> symbolUses() {
        java.util.Map<String, Integer> u = new java.util.HashMap<>();
        ArrayList<java.util.List<MDoc.Layer>> all = new ArrayList<>();
        all.add(doc.layers);
        for (MDoc.Symbol Y : doc.symbols) all.add(Y.layers);
        for (java.util.List<MDoc.Layer> T : all)
            for (MDoc.Layer L : T) for (MDoc.Key k : L.keys.values()) for (MDoc.Shape sh : k.shapes)
                if (sh.isInst()) u.put(sh.sym, (u.containsKey(sh.sym) ? u.get(sh.sym) : 0) + 1);
        return u;
    }

    /** ¿Y tiene adentro (a cualquier profundidad) una instancia del símbolo id? */
    private boolean symContains(MDoc.Symbol Y, String id, java.util.Set<String> seen) {
        if (Y == null || !seen.add(Y.id)) return false;
        for (MDoc.Layer L : Y.layers) for (MDoc.Key k : L.keys.values()) for (MDoc.Shape sh : k.shapes) {
            if (!sh.isInst()) continue;
            if (sh.sym.equals(id) || symContains(doc.symbol(sh.sym), id, seen)) return true;
        }
        return false;
    }

    /** Pone una instancia del símbolo en el centro de la mesa (dentro de un símbolo: en su punto de registro). */
    private void placeSymbol(MDoc.Symbol Y) {
        if (st.inSymbol() && (Y.id.equals(st.sym) || symContains(Y, st.sym, new java.util.HashSet<>()))) {
            Ui.toast(this, "No se puede: \"" + Y.name + "\" quedaría dentro de sí mismo");
            return;
        }
        whenReady(() -> {
            if (drawTarget() < 0) return;
            RectF r = new RectF();
            Render.symbolBox(doc, Y, r);
            float cx = doc.w / 2f, cy = doc.h / 2f;
            if (st.inSymbol()) { cx = 0; cy = 0; }
            MDoc.Layer L = lay(st.layer);
            MDoc.Pose p = L == null ? null : MDoc.pose(L, st.frame);
            if (p != null && !st.inSymbol()) { cx -= p.tx; cy -= p.ty; }
            if (!r.isEmpty()) { cx -= r.centerX(); cy -= r.centerY(); } // que se vea centrado
            MDoc.Shape s = new MDoc.Shape();
            s.sym = Y.id;
            s.n = new float[]{cx, cy, cx, cy, cx, cy};
            s.stroke = 0;
            s.width = 0;
            try { request(op("add", "l", st.layer, "f", st.frame, "s", s.toJson())); } catch (JSONException ignored) { }
            Ui.toast(this, "Símbolo \"" + Y.name + "\" en el fotograma " + (st.frame + 1));
        });
    }

    // ================================================================ herramienta Texto
    @Override public void textAt(int index, float x, float y) {
        MDoc.Layer L = lay(st.layer);
        MDoc.Key k = L == null ? null : MDoc.shown(L, st.frame);
        MDoc.Shape old = k != null && index >= 0 && index < k.shapes.size() && k.shapes.get(index).isText()
                ? k.shapes.get(index) : null;
        if (old == null) index = -1;
        if (isEdit() || isMesa()) { // en dos equipos se escribe en el principal (ahí está el teclado cómodo)
            if (!connected) { Ui.toast(this, "Sin conexión con el principal"); return; }
            try { send("moText", "i", index, "x", (double) x, "y", (double) y, "s", old == null ? JSONObject.NULL : old.toJson()); }
            catch (JSONException ignored) { }
            Ui.toast(this, old == null ? "Escribe el texto en el principal" : "Cambia el texto en el principal");
            return;
        }
        textDialog(index, x, y, old);
    }

    /**
     * Escribir un texto nuevo (index -1, con su esquina en x, y) o cambiar uno que ya está (index, old): letra,
     * tamaño, negrita y cursiva. Color = el de relleno. Dejarlo vacío borra el texto.
     */
    private void textDialog(final int index, final float x, final float y, final MDoc.Shape old) {
        final int layer = st.layer, frame = st.frame;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setSingleLine(false);
        e.setMinLines(2);
        e.setMaxLines(6);
        e.setHint("Escribe aquí");
        if (old != null) { e.setText(old.txt); e.setSelection(e.getText().length()); }
        box.addView(e, new LinearLayout.LayoutParams(-1, -2));

        final int[] font = {old != null ? old.tfont : prefs.getInt("txtFont", 0)};
        final int[] style = {old != null ? old.tstyle : prefs.getInt("txtStyle", 0)};
        final float[] size = {old != null ? old.tsize : prefs.getFloat("txtSize", Math.max(12, Math.round(doc.h / 15f)))};

        final android.widget.Spinner sp = new android.widget.Spinner(this);
        android.widget.ArrayAdapter<String> ad = new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_item, Render.FONTS);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        sp.setSelection(font[0]);
        box.addView(Ui.label(this, "Letra", 12, Ui.INK2));
        box.addView(sp);

        final TextView sl = Ui.label(this, "", 12, Ui.INK2);
        sl.setPadding(0, dp(8), 0, 0);
        box.addView(sl);
        final SeekBar sb = new SeekBar(this);
        final int MIN = 6, MAX = 300;
        sb.setMax(MAX - MIN);
        sb.setProgress(Math.max(0, Math.min(MAX - MIN, Math.round(size[0]) - MIN)));
        sl.setText("Tamaño: " + Math.round(size[0]));
        box.addView(sb);

        LinearLayout row = new LinearLayout(this);
        final android.widget.CheckBox bold = new android.widget.CheckBox(this), ital = new android.widget.CheckBox(this);
        bold.setText("Negrita");
        ital.setText("Cursiva");
        bold.setChecked((style[0] & 1) != 0);
        ital.setChecked((style[0] & 2) != 0);
        row.addView(bold);
        row.addView(ital);
        box.addView(row);

        // el cuadro de escribir muestra la letra elegida
        final Runnable look = () -> {
            e.setTypeface(Render.typeface(font[0], style[0]));
            e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 22);
        };
        look.run();
        sp.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> a, View v, int pos, long id) { font[0] = pos; look.run(); }
            @Override public void onNothingSelected(android.widget.AdapterView<?> a) { }
        });
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) { size[0] = v + MIN; sl.setText("Tamaño: " + (v + MIN)); }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        bold.setOnCheckedChangeListener((b, on) -> { style[0] = on ? style[0] | 1 : style[0] & ~1; look.run(); });
        ital.setOnCheckedChangeListener((b, on) -> { style[0] = on ? style[0] | 2 : style[0] & ~2; look.run(); });

        AlertDialog.Builder bd = new AlertDialog.Builder(this, Theme.dialog())
                .setTitle(old == null ? "Texto nuevo" : "Cambiar el texto")
                .setView(box)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Listo", (d, w) -> {
                    String t = e.getText().toString();
                    while (t.endsWith("\n")) t = t.substring(0, t.length() - 1);
                    prefs.edit().putInt("txtFont", font[0]).putInt("txtStyle", style[0]).putFloat("txtSize", size[0]).apply();
                    if (t.trim().isEmpty()) {
                        if (old != null) request(op("del", "l", layer, "f", frame, "is", new org.json.JSONArray().put(index)));
                        return;
                    }
                    MDoc.Shape sh = old != null ? old.copy() : new MDoc.Shape();
                    if (old == null) {
                        sh.n = new float[]{x, y, x, y, x, y};
                        sh.fill = st.fill != 0 ? st.fill : (st.stroke != 0 ? st.stroke : 0xFF000000);
                        sh.stroke = 0;
                        sh.width = 1;
                    }
                    sh.txt = t; sh.tfont = font[0]; sh.tstyle = style[0]; sh.tsize = size[0];
                    sh.dirty();
                    try {
                        if (old == null) request(op("add", "l", layer, "f", frame, "s", sh.toJson()));
                        else request(op("set", "l", layer, "f", frame, "is", new org.json.JSONArray().put(index),
                                "ss", new org.json.JSONArray().put(sh.toJson())));
                    } catch (JSONException ignored) { }
                });
        if (old != null) bd.setNeutralButton("Borrar", (d, w) ->
                request(op("del", "l", layer, "f", frame, "is", new org.json.JSONArray().put(index))));
        AlertDialog dlg = bd.create();
        if (dlg.getWindow() != null)
            dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        e.requestFocus();
    }

    @Override public void enterSymbol(int layer, int frame, int index) {
        if (isEdit() || isMesa()) { send("moEnter", "l", layer, "f", frame, "i", index); return; } // lo decide el principal
        java.util.List<MDoc.Layer> ctx = doc.timeline(st.sym); // la escena, o el símbolo que se edita ahora
        MDoc.Layer PL = layer >= 0 && layer < ctx.size() ? ctx.get(layer) : null;
        MDoc.Pose pp = PL == null ? null : MDoc.pose(PL, frame);
        if (pp == null || index < 0 || index >= pp.key.shapes.size() || !pp.key.shapes.get(index).isInst()) return;
        MDoc.Shape inst = pp.key.shapes.get(index);
        MDoc.Symbol Y = doc.symbol(inst.sym);
        if (Y == null) return;
        if (st.inSymbol()) { // símbolo dentro de símbolo: el nivel actual pasa a ser "de afuera"
            if (Y.id.equals(st.sym)) { Ui.toast(this, "Ya estás editando ese símbolo"); return; }
            for (State.Level v : st.outer) if (v.sym.equals(Y.id)) { Ui.toast(this, "Ese símbolo ya está abierto más afuera"); return; }
            State.Level up = new State.Level();
            up.sym = st.sym; up.psym = st.psym; up.pl = st.pl; up.pf = st.pf; up.pi = st.pi;
            st.outer.add(up);
            st.psym = st.sym;
        } else st.psym = "";
        st.pl = layer; st.pf = frame; st.pi = index;
        st.sym = Y.id;
        st.layer = 0;
        // se empieza en el fotograma del símbolo que se estaba viendo
        st.frame = MDoc.symFrame(inst, frame - pp.keyFrame, MDoc.length(Y.layers));
        if (tl != null) { tl.clearClipSel(); tl.ensureVisible(st.frame); }
        if (stage != null) { stage.clearSel(); stage.toolChanged(); }
        Ui.toast(this, "Editando " + Y.name + ": dibuja sus fotogramas. Toca dos veces fuera o ↩ para volver"
                + (st.outer.isEmpty() ? "" : " al símbolo de afuera"));
        stateChanged(null);
    }

    @Override public void exitSymbol() {
        if (isEdit() || isMesa()) { send("moExit"); return; }
        if (!st.inSymbol()) return;
        // un nivel hacia afuera: al símbolo que lo contiene, o a la escena
        st.layer = st.pl;
        st.frame = st.pf;
        st.sym = st.psym;
        if (!st.outer.isEmpty()) {
            State.Level up = st.outer.remove(st.outer.size() - 1);
            st.psym = up.psym; st.pl = up.pl; st.pf = up.pf; st.pi = up.pi;
        } else st.psym = "";
        if (tl != null) { tl.clearClipSel(); tl.ensureVisible(st.frame); }
        if (stage != null) { stage.clearSel(); stage.toolChanged(); }
        stateChanged(null);
    }

    @Override public String status() {
        MDoc.Layer L = lay(st.layer);
        String s = (L == null ? "—" : L.name) + "  ·  Fotograma " + (shownFrame() + 1);
        if (L != null && L.lock) s += "  ·  🔒";
        if (isEdit()) s += connected ? "  ·  ● Principal" : "  ·  ○ Sin principal";
        return s;
    }

    // ================================================================ TimelineView.Host
    @Override public void select(int layer, int frame) {
        if (playing) {
            if (previewOpen() || isEdit()) return;
            stopHere(); // tocar la línea de tiempo mientras se prueba: se detiene (como en Flash)
        }
        st.layer = Math.max(0, Math.min(layer, T().size() - 1));
        if (tl != null && tl.selClipL >= 0 && tl.selClipL != st.layer) tl.clearClipSel(); // el sonido elegido es de otra capa
        if (tl != null) tl.clearRange();
        int old = st.frame;
        st.frame = Math.max(0, frame);
        if (st.frame != old) scrub(st.frame);
        if (tl != null) tl.ensureVisible(st.frame);
        stateChanged(null);
    }

    @Override public void toggle(int layer, String which) {
        MDoc.Layer L = lay(layer);
        if (L == null) return;
        boolean v = "vis".equals(which) ? !L.vis : "lock".equals(which) ? !L.lock : !L.out;
        request(op("layer", "l", layer, which, v));
    }

    @Override public void renameLayer(int layer) { rename(layer); }

    /** Herramienta que había antes de usar la goma del lápiz (-1 = no se está usando). */
    private int penTool = -1;

    @Override public void penEraser(boolean on) {
        if (on) {
            if (penTool < 0) { penTool = st.tool; setTool(State.ERASER); }
        } else if (penTool >= 0) {
            int back = penTool;
            penTool = -1;
            if (st.tool == State.ERASER) setTool(back);
        }
    }
    @Override public void keyTapped(int layer, int frame) {
        // como en Flash, elegir el fotograma selecciona su contenido, pero solo con una herramienta de selección: con las
        // demás (lápiz, pincel…) se sigue con la misma y sin elegir nada, para que cambiar el color no pinte lo ya dibujado
        if (st.tool == State.SEL || st.tool == State.SUB || st.tool == State.FREE) cmd("selAll");
    }
    /** Edición › Seleccionar todo: aquí sí se pide elegir, así que sin una herramienta de selección pasa a la flecha. */
    void selectAll() { toArrow(); cmd("selAll"); }
    @Override public void moveLayer(int from, int to) {
        if (from < 0 || to < 0 || from >= T().size() || to >= T().size() || from == to) return;
        request(op("layerMove", "l", from, "to", to));
        select(to, st.frame);
    }
        @Override public void moveKey(int layer, int from, int to) {
        request(op("moveKey", "l", layer, "f", from, "to", to));
        select(layer, to);
    }

    @Override public void addLayer() { request(op("layerAdd", "at", st.layer)); }

    @Override public void delLayer() {
        if (T().size() <= 1) { Ui.toast(this, "Debe quedar al menos una capa"); return; }
        request(op("layerDel", "l", st.layer));
    }

    @Override public void frameMenu(final int layer, final int frame) {
        MDoc.Layer FL = lay(layer);
        java.util.Map.Entry<Integer, MDoc.Key> ke = FL == null || frame >= FL.len ? null : FL.keys.floorEntry(frame);
        final boolean tw = ke != null && ke.getValue().tween;
        String[] items = {"Insertar fotograma clave", "Insertar fotograma clave vacío", "Insertar fotograma",
                "Quitar fotograma", "Quitar fotograma clave",
                tw ? "Quitar interpolación de movimiento" : "Crear interpolación de movimiento",
                "Copiar fotograma", "Copiar varios fotogramas desde aquí…",
                clip == null ? "Pegar (no hay nada copiado)" : "Pegar " + clipName(),
                "Exportar como imagen (PNG)…"};
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Fotograma " + (frame + 1))
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0: request(op("key", "l", layer, "f", frame)); break;
                        case 1: request(op("key", "l", layer, "f", frame, "blank", 1)); break;
                        case 2: request(op("frame", "l", layer, "f", frame)); break;
                        case 3: request(op("delFrame", "l", layer, "f", frame)); break;
                        case 4: request(op("clearKey", "l", layer, "f", frame)); break;
                        case 5:
                            if (tw) request(op("tween", "l", layer, "f", frame, "on", false));
                            else createTween(layer, frame);
                            break;
                        case 6: copyFrames(layer, frame, 1); break;
                        case 7: copyManyDialog(layer, frame); break;
                        case 8: select(layer, frame); editPaste(); break;
                        // dentro de un símbolo se exporta la escena en el fotograma donde está la instancia
                        case 9: exportPngDialog(st.inSymbol() ? st.rootFrame() : frame); break;
                    }
                }).show();
    }

    // ================================================================ copiar y pegar fotogramas (como en Flash)
    /** Portapapeles: fotogramas {n, keys:[{o, k}]} o formas sueltas {shapes:[…]}; vale entre capas, escenas y símbolos. */
    private JSONObject clip;

    // Cortar, copiar y pegar: lo mismo para el teclado, el botón derecho y los menús
    /** Corta lo elegido (o el contenido del fotograma, si se eligió tocando su punto). */
    void editCut() {
        if (tl == null || tl.range() == null) { cmd("cutSel"); return; }
        if (copyRange() && rangeOp("clearFrames")) Ui.toast(this, "Cortado: " + clipName());
    }
    /** Copia lo elegido; sin nada elegido, o con el fotograma elegido por su punto, copia el fotograma. */
    void editCopy() { if (tl != null && tl.range() != null) copyRange(); else cmd("copySel"); }
    /** Pega lo último que se copió, formas o fotogramas, en la capa y el fotograma actuales. */
    void editPaste() {
        if (clip == null) { Ui.toast(this, "No hay nada copiado"); return; }
        int[] r = tl == null ? null : tl.range();
        if (clip.has("shapes")) { toArrow(); cmd("pasteSel"); }
        else if (r != null) pasteFrames(r[0], r[2]); // desde el primero de los elegidos
        else pasteFrames(st.layer, st.frame);
    }

    // Varios fotogramas elegidos en la línea de tiempo (PC): ver TimelineView.range
    /** Copia los fotogramas elegidos, de una o más capas; false si no había nada. */
    private boolean copyRange() {
        int[] r = tl.range();
        return copied(MDoc.copyRows(T(), r[0], r[1], r[2], r[3] - r[2] + 1));
    }

    /** clearFrames (vaciar) o delFrames (quitar) en los fotogramas elegidos; false = no hay varios elegidos. */
    private boolean rangeOp(String name) {
        int[] r = tl == null ? null : tl.range();
        if (r == null) return false;
        boolean any = false, locked = false;
        for (int l = r[0]; l <= r[1]; l++) {
            MDoc.Layer L = lay(l);
            if (L.audio || r[2] >= L.len) continue;
            if (L.lock) locked = true; else any = true;
        }
        if (!any) { Ui.toast(this, locked ? "La capa está bloqueada" : "Ahí no hay fotogramas"); return true; }
        JSONObject o = op(name, "l", r[0], "l2", r[1], "f", r[2], "n", r[3] - r[2] + 1);
        if (locked) Ui.toast(this, "Las capas bloqueadas quedan igual");
        select(r[0], r[2]);
        request(o);
        return true;
    }

    @Override public void rangeStarted() {
        if (playing && !previewOpen()) stopHere();
        if (stage != null) { stage.clearSel(); stage.invalidate(); }
    }

    /** Menú del botón derecho en la línea de tiempo: para los fotogramas elegidos o, si no hay varios, el del mouse. */
    @Override public void framesMenu(float x, float y) {
        final int[] r = tl.range();
        final int layer = st.layer, frame = st.frame, n = r == null ? 1 : r[3] - r[2] + 1;
        boolean many = r != null && (n > 1 || r[1] > r[0]);
        MDoc.Layer L = lay(layer);
        java.util.Map.Entry<Integer, MDoc.Key> ke = frame >= L.len ? null : L.keys.floorEntry(frame);
        final boolean tw = ke != null && ke.getValue().tween;
        String s = many ? " fotogramas" : " fotograma";
        boolean has = false;
        for (int l = r == null ? layer : r[0]; l <= (r == null ? layer : r[1]); l++)
            has |= !lay(l).audio && (r == null ? frame : r[2]) < lay(l).len;
        android.widget.PopupMenu pm = new android.widget.PopupMenu(this, anchor((android.view.ViewGroup) tl.getParent(), x, y));
        android.view.Menu m = pm.getMenu();
        m.add(0, 0, 0, "Copiar" + s + "\tCtrl+C").setEnabled(has);
        m.add(0, 1, 1, "Cortar" + s + "\tCtrl+X").setEnabled(has);
        m.add(0, 2, 2, (clip == null ? "Pegar" : "Pegar " + clipName()) + "\tCtrl+V").setEnabled(clip != null);
        m.add(0, 3, 3, "Vaciar" + s).setEnabled(has);
        m.add(0, 4, 4, "Quitar" + s + "\tMayús+F5").setEnabled(has);
        if (!many) {
            m.add(0, 5, 5, "Insertar fotograma\tF5");
            m.add(0, 6, 6, "Insertar fotograma clave\tF6");
            m.add(0, 7, 7, "Insertar fotograma clave vacío\tF7");
            m.add(0, 8, 8, "Quitar fotograma clave\tMayús+F6").setEnabled(frame > 0 && L.keys.containsKey(frame));
            m.add(0, 9, 9, tw ? "Quitar interpolación de movimiento" : "Crear interpolación de movimiento");
            m.add(0, 10, 10, "Exportar como imagen (PNG)…");
        }
        pm.setOnMenuItemClickListener(it -> {
            int id = it.getItemId();
            if (id <= 4 && id != 2 && tl.range() == null) tl.pickOne(layer, frame); // lo mismo, con uno solo
            switch (id) {
                case 0: editCopy(); break;
                case 1: editCut(); break;
                case 2: editPaste(); break;
                case 3: rangeOp("clearFrames"); break;
                case 4: rangeOp("delFrames"); break;
                case 5: frameOp("frame", false); break;
                case 6: frameOp("key", false); break;
                case 7: frameOp("key", true); break;
                case 8: frameOp("clearKey", false); break;
                case 9: if (tw) request(op("tween", "l", layer, "f", frame, "on", false)); else createTween(layer, frame); break;
                case 10: exportPngDialog(st.inSymbol() ? st.rootFrame() : frame); break;
            }
            return true;
        });
        pm.show();
    }

    /** Lo elegido solo se ve con una herramienta de selección: si no hay una, pasa a la flecha. */
    private void toArrow() {
        if (!isEdit() && !isMesa() && st.tool != State.SEL && st.tool != State.SUB && st.tool != State.FREE) setTool(State.SEL);
    }

    @Override public void copied(JSONObject c, boolean cut) {
        clip = c;
        if (!isSolo()) send("moClip", "c", c);
        Ui.toast(this, (cut ? "Cortado: " : "Copiado: ") + clipName());
        refreshProps();
    }

    @Override public void copyFrame(boolean cut) {
        copyFrames(st.layer, st.frame, 1);
        if (cut && clip != null) Ui.toast(this, "Cortado: " + clipName());
    }

    /** Pega las formas copiadas; at = punto de la mesa, o null para dejarlas en su mismo lugar. */
    private void pasteShapes(float[] at) {
        org.json.JSONArray ss = clip == null ? null : clip.optJSONArray("shapes");
        if (ss == null || stage == null) return;
        ArrayList<MDoc.Shape> l = new ArrayList<>();
        boolean self = false;
        for (int i = 0; i < ss.length(); i++) {
            MDoc.Shape s = MDoc.Shape.from(ss.optJSONObject(i));
            if (s.isImg() && doc.image(s.img) == null) continue; // copiado en otro proyecto: aquí no está
            if (s.isInst()) {
                MDoc.Symbol Y = doc.symbol(s.sym);
                if (Y == null) continue;
                boolean in = false; // un símbolo no puede quedar dentro de sí mismo
                if (st.inSymbol()) for (State.Level v : st.chain())
                    in |= Y.id.equals(v.sym) || symContains(Y, v.sym, new java.util.HashSet<>());
                if (in) { self = true; continue; }
            }
            l.add(s);
        }
        if (l.size() < ss.length()) Ui.toast(this, self ? "Un símbolo no se puede pegar dentro de sí mismo"
                : "Lo que viene de la biblioteca de otro proyecto no se puede pegar aquí");
        stage.pasteShapes(l, at);
    }

    private View menuAnchor; // un punto invisible donde se tocó: de ahí cuelga el menú

    private View anchor(android.view.ViewGroup box, float x, float y) {
        if (menuAnchor == null || menuAnchor.getParent() != box) {
            menuAnchor = new View(this);
            box.addView(menuAnchor, new FrameLayout.LayoutParams(1, 1));
        }
        menuAnchor.setTranslationX(x);
        menuAnchor.setTranslationY(y);
        return menuAnchor;
    }

    @Override public void contextMenu(float x, float y, boolean any) {
        if (any) toArrow();
        android.widget.PopupMenu pm = new android.widget.PopupMenu(this, anchor((android.view.ViewGroup) stage.getParent(), x, y));
        pm.getMenu().add(0, 0, 0, "Cortar\tCtrl+X").setEnabled(any);
        pm.getMenu().add(0, 1, 1, "Copiar\tCtrl+C").setEnabled(any);
        pm.getMenu().add(0, 2, 2, "Pegar\tCtrl+V").setEnabled(clip != null);
        pm.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 0) editCut();
            else if (it.getItemId() == 1) editCopy();
            else if (clip != null && clip.has("shapes")) { toArrow(); pasteShapes(new float[]{x, y}); } // donde está el mouse
            else editPaste();
            return true;
        });
        pm.show();
    }

    private String clipName() {
        if (clip != null && clip.has("shapes")) {
            int c = clip.optJSONArray("shapes").length();
            return c == 1 ? "1 objeto" : c + " objetos";
        }
        int n = clip == null ? 0 : clip.optInt("n", 1);
        String s = n == 1 ? "1 fotograma" : n + " fotogramas";
        return clip != null && clip.has("rows") ? s + " de " + clip.optJSONArray("rows").length() + " capas" : s;
    }

    void copyFrames(int layer, int frame, int n) {
        copied(MDoc.copyFrames(lay(layer), frame, n));
    }

    private boolean copied(JSONObject c) {
        if (c == null) { Ui.toast(this, "Ahí no hay fotogramas para copiar"); return false; }
        clip = c;
        if (!isSolo()) send("moClip", "c", c); // el mismo portapapeles en los dos teléfonos
        Ui.toast(this, "Copiado: " + clipName() + ". Elige dónde y toca Pegar");
        refreshProps();
        return true;
    }

    private void copyManyDialog(final int layer, final int frame) {
        MDoc.Layer L = lay(layer);
        if (L == null || L.audio || frame >= L.len) { Ui.toast(this, "Ahí no hay fotogramas para copiar"); return; }
        final int max = L.len - frame;
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(max));
        e.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Copiar fotogramas")
                .setMessage("¿Cuántos fotogramas desde el " + (frame + 1) + "? (hasta " + max + ", el final de la capa)")
                .setView(e)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Copiar", (d, w) -> {
                    int n;
                    try { n = Integer.parseInt(e.getText().toString().trim()); } catch (Exception x) { n = max; }
                    copyFrames(layer, frame, Math.max(1, Math.min(max, n)));
                }).show();
    }

    void pasteFrames(int layer, int frame) {
        if (clip == null) { Ui.toast(this, "Primero copia fotogramas"); return; }
        MDoc.Layer L = lay(layer);
        if (L == null || L.audio) { Ui.toast(this, "Elige una capa de dibujo"); return; }
        if (L.lock) { Ui.toast(this, "La capa está bloqueada"); return; }
        try {
            boolean rows = clip.has("rows"); // de varias capas
            JSONObject o = op(rows ? "pasteRows" : "pasteFrames", "l", layer, "f", frame, "n", clip.optInt("n", 1));
            String k = rows ? "rows" : "keys";
            o.put(k, new org.json.JSONArray(clip.getJSONArray(k).toString()));
            request(o);
            Ui.toast(this, "Pegado: " + clipName() + " desde el fotograma " + (frame + 1));
        } catch (JSONException ignored) { }
    }

    @Override public void layerMenu(final int layer) {
        final MDoc.Layer L = lay(layer);
        if (L == null) return;
        select(layer, st.frame);
        String[] items = L.audio
                ? new String[]{"Renombrar", "Eliminar capa", "Insertar capa encima", "Subir", "Bajar",
                        L.vis ? "Silenciar (ocultar)" : "Volver a oír (mostrar)", L.lock ? "Desbloquear" : "Bloquear",
                        "Volumen de la capa… (" + Math.round(L.vol * 100) + " %)"}
                : new String[]{"Renombrar", "Eliminar capa", "Insertar capa encima", "Subir", "Bajar",
                        L.vis ? "Ocultar" : "Mostrar", L.lock ? "Desbloquear" : "Bloquear"};
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle((L.audio ? "♪ " : "") + L.name)
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0: rename(layer); break;
                        case 1:
                            if (T().size() <= 1) { Ui.toast(this, "Debe quedar al menos una capa"); break; }
                            request(op("layerDel", "l", layer));
                            Ui.toast(this, "Capa eliminada (↶ para deshacer)");
                            break;
                        case 2: request(op("layerAdd", "at", layer)); break;
                        case 3: if (layer > 0) { request(op("layerMove", "l", layer, "to", layer - 1)); select(layer - 1, st.frame); } break;
                        case 4: if (layer < T().size() - 1) { request(op("layerMove", "l", layer, "to", layer + 1)); select(layer + 1, st.frame); } break;
                        case 5: toggle(layer, "vis"); break;
                        case 6: toggle(layer, "lock"); break;
                        case 7: layerVolumeDialog(layer); break;
                    }
                }).show();
    }

    private void layerVolumeDialog(final int layer) {
        final MDoc.Layer L = lay(layer);
        if (L == null || !L.audio) return;
        final SeekBar sb = new SeekBar(this);
        sb.setMax(200);
        sb.setProgress(Math.round(L.vol * 100));
        final TextView lab = Ui.label(this, Math.round(L.vol * 100) + " %", 15, Ui.INK);
        lab.setGravity(Gravity.CENTER);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean u) { lab.setText(v + " %"); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), 0);
        box.addView(lab);
        box.addView(sb);
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Volumen de la capa \"" + L.name + "\"").setView(box)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Listo", (d, w) -> request(op("layer", "l", layer, "vol", sb.getProgress() / 100.0)))
                .show();
    }

    // ================================================================ panel de sonido (propiedades)
    private LinearLayout soundBox;
    private TextView sndLayerL, sndClipL;
    private SeekBar sndLayerBar, sndClipBar;
    private LinearLayout sndClipRow;

    /** Volumen de la capa de sonido elegida y del trozo elegido (0 a 200 %), a la vista en propiedades. */
    private View buildSoundBox() {
        soundBox = new LinearLayout(this);
        soundBox.setOrientation(LinearLayout.VERTICAL);
        soundBox.setPadding(0, dp(6), 0, dp(4));
        TextView t = Ui.label(this, "♪ Nivel de audio", 13, Ui.SOUND);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        soundBox.addView(t);
        sndLayerL = Ui.label(this, "", 12, Ui.INK2);
        sndLayerL.setPadding(0, dp(6), 0, 0);
        soundBox.addView(sndLayerL);
        sndLayerBar = volBar(sndLayerL, "Capa", true);
        soundBox.addView(sndLayerBar);
        sndClipRow = new LinearLayout(this);
        sndClipRow.setOrientation(LinearLayout.VERTICAL);
        sndClipL = Ui.label(this, "", 12, Ui.INK2);
        sndClipL.setPadding(0, dp(6), 0, 0);
        sndClipRow.addView(sndClipL);
        sndClipBar = volBar(sndClipL, "Trozo elegido", false);
        sndClipRow.addView(sndClipBar);
        soundBox.addView(sndClipRow);
        TextView hint = Ui.label(this, "Toca un trozo de sonido para su volumen · 100 % = original", 11, Ui.INK3);
        hint.setPadding(0, dp(4), 0, 0);
        soundBox.addView(hint);
        return soundBox;
    }

    private SeekBar volBar(final TextView label, final String what, final boolean layerVol) {
        SeekBar sb = new SeekBar(this);
        sb.setMax(200);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean u) { if (u) label.setText(what + ": " + v + " %"); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                double v = s.getProgress() / 100.0;
                if (layerVol) request(op("layer", "l", st.layer, "vol", v));
                else if (tl != null && tl.selClipL >= 0) {
                    MDoc.Layer L = lay(tl.selClipL);
                    if (L == null || tl.selClipI >= L.clips.size()) return;
                    MDoc.Clip k = L.clips.get(tl.selClipI).copy();
                    k.vol = (float) v;
                    clipChange(tl.selClipL, tl.selClipI, k);
                }
            }
        });
        return sb;
    }

    private void refreshSoundBox() {
        if (soundBox == null) return;
        MDoc.Layer L = lay(st.layer);
        boolean on = L != null && L.audio;
        soundBox.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) return;
        int lv = Math.round(L.vol * 100);
        sndLayerL.setText("Capa \"" + L.name + "\": " + lv + " %");
        if (!sndLayerBar.isPressed()) sndLayerBar.setProgress(lv);
        MDoc.Layer CL = tl != null && tl.selClipL >= 0 ? lay(tl.selClipL) : null;
        boolean clip = CL != null && CL.audio && tl.selClipI < CL.clips.size();
        sndClipRow.setVisibility(clip ? View.VISIBLE : View.GONE);
        if (clip) {
            int cv = Math.round(CL.clips.get(tl.selClipI).vol * 100);
            sndClipL.setText("Trozo elegido: " + cv + " %");
            if (!sndClipBar.isPressed()) sndClipBar.setProgress(cv);
        }
    }

    @Override public void clipSelected() { refreshSoundBox(); }

    private void rename(final int layer) {
        MDoc.Layer L = lay(layer);
        if (L == null) return;
        final EditText e = new EditText(this);
        e.setText(L.name);
        e.setSingleLine(true);
        e.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Nombre de la capa")
                .setView(e)
                .setPositiveButton("Listo", (d, w) -> {
                    String n = e.getText().toString().trim();
                    if (!n.isEmpty()) request(op("layer", "l", layer, "name", n));
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ================================================================ menú
    @Override public void menu() {
        if (isMesa()) {
            new AlertDialog.Builder(this, Theme.dialog())
                    .setTitle("Mesa del PC")
                    .setItems(new String[]{"Enviar un proyecto al PC…", "Conexión con el PC", "Tema de la interfaz…", "Buscar actualización",
                            "Cambiar el papel de este teléfono", "Cerrar DUAL Motion"}, (d, w) -> {
                        if (w == 0) pickProjectForPc();
                        else if (w == 1) connectionDialog();
                        else if (w == 2) themeMenu();
                        else if (w == 3) Updater.check(this);
                        else if (w == 4) { prefs.edit().remove("role").apply(); LinkService.detach(this); LinkService.stop(this); recreate(); }
                        else askQuit();
                    }).show();
            return;
        }
        String[] items = {"Guardar", "Guardar como…", "Abrir…", "Nuevo documento", "Conexión",
                "Cambiar el papel de este teléfono", "Buscar actualización", "Permisos para la mesa",
                "Exportar video (MP4)", "Agregar sonido…", "Cerrar DUAL Motion", "Acerca de DUAL Motion",
                "Importar imagen…", "Traer la mesa al frente",
                "Sonido al mover la aguja: " + (prefs.getBoolean("scrub", true) ? "sí ✓" : "no"),
                "Guardar solo en el archivo .dmo: " + (autoFile() ? "sí ✓" : "no"),
                "Escenas de la película…", "Exportar este fotograma como imagen (PNG)…",
                "Biblioteca (símbolos, imágenes y sonidos)…", "Grabar voz…", "Enviar al PC / sincronizar…",
                "Recuperar trabajo sin guardar…", "",
                "Tema de la interfaz: " + Theme.NAMES[Theme.current] + "…"};
        // el PC no pasa por aquí: tiene su barra de menús (Menus). 22 es solo del PC; 20 y 21 no van en el extendido
        final java.util.List<Integer> shown = new java.util.ArrayList<>();
        for (int i = 0; i < items.length; i++) if (i != 22 && !(isEdit() && (i == 20 || i == 21))) shown.add(i);
        shown.add(shown.indexOf(4) + 1, shown.remove(shown.size() - 1)); // el tema, a la vista: después de Conexión
        String[] vis = new String[shown.size()];
        for (int i = 0; i < vis.length; i++) vis[i] = items[shown.get(i)];
        new AlertDialog.Builder(this, Theme.dialog())
                .setItems(vis, (d, wi) -> {
                    int w = shown.get(wi);
                    switch (w) {
                        case 0: Files.save(this, false); break;
                        case 1: Files.save(this, true); break;
                        case 2: Files.open(this); break;
                        case 3: newDocument(); break;
                        case 4: connectionDialog(); break;
                        case 5:
                            prefs.edit().remove("role").apply();
                            LinkService.detach(this);
                            LinkService.stop(this);
                            recreate();
                            break;
                        case 6: Updater.check(this); break;
                        case 7: permsDialog(); break;
                        case 8: exportVideo(); break;
                        case 9: addSound(); break;
                        case 10: askQuit(); break;
                        case 11: about(); break;
                        case 12: addImage(); break;
                        case 13: if (isView()) bringStage(); else Ui.toast(this, "Se usa desde el principal"); break;
                        case 14: toggleScrub(); break;
                        case 15: toggleAutoFile(); break;
                        case 16: openScenes(); break;
                        case 17: exportPngDialog(st.rootFrame()); break;
                        case 18: openLibrary(); break;
                        case 19: recordVoice(); break;
                        case 20: new PcSync.Phone(this).start(); break;
                        case 21: Files.recoverDialog(this); break;
                        case 23: themeMenu(); break;
                    }
                }).show();
    }

    /** Dónde está una opción, para los textos: en el PC, en la barra de menús (Menus); en el teléfono, en el ☰. */
    static String where(String menu, String item) { return (desk ? menu : "☰") + " › " + item; }

    void newDocument() {
        new AlertDialog.Builder(this, Theme.dialog())
                .setMessage("¿Empezar una película nueva? Lo que tienes abierto queda en "
                        + where("Archivo", "Recuperar trabajo sin guardar") + " (y lo guardado en archivos .dmo no se toca).")
                .setPositiveButton("Nuevo", (a, b) -> {
                    saveFileNow(true); // lo último, a su archivo
                    Files.backupNow(this, "nuevo"); // queda en Recuperar trabajo
                    prefs.edit().remove("docUri").remove("docName").apply();
                    sceneReq(sa("newMovie"));
                })
                .setNegativeButton("Cancelar", null).show();
    }

    void toggleScrub() {
        boolean on = !prefs.getBoolean("scrub", true);
        prefs.edit().putBoolean("scrub", on).apply();
        Ui.toast(this, on ? "Al mover la aguja vas a oír el sonido" : "La aguja se mueve en silencio");
    }

    void toggleAutoFile() {
        boolean on = !autoFile();
        prefs.edit().putBoolean("autoFile", on).apply();
        if (on && prefs.getString("docUri", null) == null)
            Ui.toast(this, "Guárdalo una vez (" + where("Archivo", "Guardar como…") + ") y desde ahí se guarda solo");
        else Ui.toast(this, on ? "Cada cambio se guarda solo en el archivo" : "El archivo se guarda solo cuando tú lo pides");
        if (on) markFileDirty();
    }

    /** ¿Hay formas elegidas en la mesa? */
    boolean hasSel() { return selN > 0; }
    boolean hasRange() { return tl != null && tl.range() != null; }

    // ================================================================ cerrar
    private AlertDialog quitDlg;
    /** Se eligió "Guardar" al cerrar: apenas quede guardado, se cierra. */
    private boolean quitAfterSave;
    /** PC: se cierra para actualizar y hay que volver a abrir (Updater). Si se cancela el cierre, se olvida. */
    boolean reopen;

    /** La X de la ventana del PC (la llama Activity en el escritorio): si falta guardar algo, pregunta. */
    protected void requestClose() {
        if (role == null || (!unsaved() && Notice.running() == null)) { quit(true); return; }
        askQuit();
    }

    /** PC: Guardar / No guardar / Cancelar. */
    private void askQuitDesk() {
        if (quitDlg != null && quitDlg.isShowing()) return;
        String job = Notice.running(), name = prefs.getString("docUri", null) == null ? null : prefs.getString("docName", null);
        String warn = job == null ? "" : "Ojo: todavía está en curso «" + job + "» y se va a cortar.\n\n";
        AlertDialog.Builder b = new AlertDialog.Builder(this, Theme.dialog())
                .setNegativeButton("Cancelar", (d, w) -> reopen = false)
                .setOnCancelListener(d -> reopen = false);
        if (unsaved()) b.setTitle(name == null ? "¿Guardar tu trabajo antes de cerrar?" : "¿Guardar los cambios en «" + name + "»?")
                .setMessage(warn + "Si no guardas, el archivo no cambia, pero la copia automática queda y vas a ver tu trabajo "
                        + "la próxima vez que abras DUAL Motion.")
                .setNeutralButton("No guardar", (d, w) -> { skipFileSave = true; quit(true); })
                .setPositiveButton("Guardar", (d, w) -> { quitAfterSave = true; Files.save(this, false); });
        else b.setTitle("Cerrar DUAL Motion").setMessage(warn + "Tu trabajo está guardado.")
                .setPositiveButton("Cerrar", (d, w) -> quit(true));
        quitDlg = b.show();
    }

    /** Files: terminó (ok) o se canceló un guardado pedido a mano. */
    void saveFinished(boolean ok) {
        boolean q = quitAfterSave;
        quitAfterSave = false;
        if (q && ok) quit(true);
        else if (q) reopen = false;
    }

    void askQuit() {
        if (desk) { askQuitDesk(); return; }
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Cerrar DUAL Motion")
                .setMessage(isSolo() ? "Tu trabajo queda guardado." : "Se cierra en los dos teléfonos. Tu trabajo queda guardado en el extendido.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Cerrar", (d, w) -> quit(true))
                .show();
    }

    /** Guarda, avisa al otro teléfono (tell) y cierra la pantalla y la conexión. */
    void quit(boolean tell) {
        stopPlay(false);
        if (role != null && !isView() && !isMesa()) snapshot(true);
        if (role != null) saveFileNow(true);
        if (tell && !isSolo()) send("moQuit");
        LinkService.detach(this);
        if (desk) prefs.edit().putBoolean("running", false).apply();
        if (!isSolo()) ui.postDelayed(() -> LinkService.stop(getApplicationContext()), tell ? 600 : 0);
        finishAndRemoveTask();
    }

    void about() {
        String v = Updater.installed(this), when = versionDate(v);
        String txt = "DUAL Motion es un programa de animación simple, de pantalla dual.\n\n"
                + "Creado por Edoloco el 31 de octubre de 2026.\n"
                + "Actualización " + v + (when.isEmpty() ? "." : ", del " + when + ".") + "\n\n"
                + (desk ? "Lápiz digital: " + System.getProperty("dm.tablet", "sin revisar") + "."
                        : "Papel de este teléfono: " + roleName() + ".");
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Acerca de DUAL Motion").setMessage(txt)
                .setPositiveButton("Listo", null).show();
    }

    /** El número de actualización lleva su fecha: "0.270101.2314" → "1 de enero de 2027" ("" si no la trae). */
    static String versionDate(String v) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("0\\.(\\d\\d)(\\d\\d)(\\d\\d)\\.\\d+").matcher(v == null ? "" : v);
        if (!m.matches()) return "";
        String[] months = {"enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre",
                "octubre", "noviembre", "diciembre"};
        int mo = Integer.parseInt(m.group(2));
        if (mo < 1 || mo > 12) return "";
        return Integer.parseInt(m.group(3)) + " de " + months[mo - 1] + " de 20" + m.group(1);
    }

    private String roleName() { return isView() ? "Principal" : isEdit() ? "Extendido" : "Un solo teléfono"; }

    /** La lista de equipos de la conexión, si está abierta (Vincular). */
    private Vincular links;

    /** Conexión: con qué equipo, elegir otro, desconectar. */
    void connectionDialog() {
        if (isSolo() && !desk) { Ui.toast(this, "Modo un solo teléfono: no usa conexión"); return; }
        if (links != null) links.close();
        links = Vincular.open(this, LinkService::net, "Conexión");
    }

    @Override public void onDevices() {
        if (links != null) links.refresh();
        Vincular.question(this, LinkService.net());
        if (noticeBar != null) noticeBar.refresh();
    }

    @Override public void onNote(String t) { Ui.toast(this, t); }

    private void pickColor(final boolean fill) {
        openMixer(fill ? st.fill : st.stroke, fill ? "Color del relleno" : "Color del trazo", c -> setColor(fill, c),
                () -> setColor(fill, 0));
    }

    /**
     * Mezclador de colores (como en Flash): cuadro y barras de tono y transparencia, código hexadecimal, muestras
     * clásicas y "guardar en mis colores". onNone != null agrega el botón "Sin color".
     */
    private void openMixer(int start, String title, final java.util.function.IntConsumer onOk, final Runnable onNone) {
        final ColorMixer mx = new ColorMixer(this, start);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        box.addView(mx, new LinearLayout.LayoutParams(dp(330), dp(150)));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, 0);
        row.addView(Ui.label(this, "#", 16, Ui.INK));
        final EditText hex = new EditText(this);
        hex.setSingleLine(true);
        hex.setTextSize(15);
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hex.setText(hexOf(mx.color()));
        row.addView(hex, new LinearLayout.LayoutParams(dp(110), -2));
        final boolean[] typing = {false};
        mx.onChange = c -> { if (!typing[0]) hex.setText(hexOf(c)); };
        hex.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable s) {
                Integer c = parseHex(s.toString());
                if (c == null || !hex.hasFocus()) return;
                typing[0] = true;
                mx.set(c);
                typing[0] = false;
            }
        });
        TextView save = Ui.sym(this, "＋ Mis colores", "Guardar este color en Mis colores", () -> {
            saveMyColor(mx.color());
            Ui.toast(this, "Guardado en Mis colores");
        });
        save.setTextSize(12);
        row.addView(save, lpMargins(0, dp(36), dp(8), 0, 0, 0));
        ((LinearLayout.LayoutParams) save.getLayoutParams()).weight = 1;
        box.addView(row);
        final AlertDialog[] dlg = new AlertDialog[1];
        TextView classic = Ui.sym(this, "Muestras clásicas…", "Los 216 colores de siempre", () -> {
            ColorGrid g = new ColorGrid(this, c -> { mx.set(c); hex.setText(hexOf(c)); });
            FrameLayout gb = new FrameLayout(this);
            gb.setPadding(dp(12), dp(8), dp(12), 0);
            gb.addView(g, new FrameLayout.LayoutParams(dp(18 * 18), dp(18 * 13)));
            new AlertDialog.Builder(this, Theme.dialog())
                    .setTitle("Muestras").setView(gb).setPositiveButton("Listo", null).show();
        });
        classic.setTextSize(12);
        box.addView(classic, lpMargins(-1, dp(36), 0, dp(6), 0, 0));
        AlertDialog.Builder b = new AlertDialog.Builder(this, Theme.dialog())
                .setTitle(title).setView(scrollable(box))
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Listo", (d, w) -> onOk.accept(mx.color()));
        if (onNone != null) b.setNeutralButton("Sin color", (d, w) -> onNone.run());
        dlg[0] = b.show();
    }

    /** Con el teléfono acostado hay poca altura: el contenido del diálogo se puede deslizar. */
    private View scrollable(View v) {
        ScrollView sv = new ScrollView(this);
        sv.addView(v);
        return sv;
    }

    private static String hexOf(int c) {
        return (c >>> 24) == 0xFF ? String.format(Locale.US, "%06X", c & 0xFFFFFF) : String.format(Locale.US, "%08X", c);
    }

    /** "F57C1F" o "80F57C1F" (con transparencia); null si no es un color. */
    private static Integer parseHex(String s) {
        s = s.trim().replace("#", "");
        if (!s.matches("[0-9a-fA-F]{6}|[0-9a-fA-F]{8}")) return null;
        long v = Long.parseLong(s, 16);
        return s.length() == 6 ? (int) (0xFF000000L | v) : (int) v;
    }

    // ---- paleta del panel: 14 colores editables y una fila de "Mis colores" (se guarda en el teléfono)
    static final int EMPTY = 1; // casilla vacía de Mis colores
    static final int[] DEFAULT_COLS = {0, 0xFF000000, 0xFF666666, 0xFFFFFFFF, 0xFFE53935, 0xFFF57C1F, 0xFFFDD835,
            0xFF2FA866, 0xFF00897B, 0xFF2F7BE0, 0xFF3949AB, 0xFF8E44AD, 0xFFEC407A, 0xFF795548,
            EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY, EMPTY};

    private int[] paletteCols() {
        int[] c = DEFAULT_COLS.clone();
        String s = prefs.getString("palette", "");
        if (!s.isEmpty()) {
            String[] p = s.split(",");
            for (int i = 0; i < p.length && i < c.length; i++) try { c[i] = (int) Long.parseLong(p[i]); } catch (Exception ignored) { }
        }
        return c;
    }

    private void savePalette(int[] c) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < c.length; i++) { if (i > 0) b.append(','); b.append(c[i]); }
        prefs.edit().putString("palette", b.toString()).apply();
        if (palette != null) palette.invalidate();
    }

    /** Agrega a Mis colores (la primera casilla vacía; si no hay, se corre la fila y se pierde la más antigua). */
    private void saveMyColor(int color) {
        int[] c = paletteCols();
        int at = -1;
        for (int i = 14; i < c.length; i++) if (c[i] == EMPTY) { at = i; break; }
        if (at < 0) { System.arraycopy(c, 15, c, 14, c.length - 15); at = c.length - 1; }
        c[at] = color;
        savePalette(c);
    }

    private Palette palette;

    // ================================================================ refrescar la interfaz
    private void refreshAll() {
        if (player != null) player.invalidate();
        if (stage != null) stage.invalidate();
        if (tl != null) tl.invalidate();
        if (mini != null) mini.invalidate();
        refreshProps();
        updateInfo();
    }

    private void refreshProps() {
        refreshKeyButtons();
        refreshSoundBox();
        refreshFx();
        if (brushBox != null) {
            brushBox.setVisibility(st.tool == State.BRUSH ? View.VISIBLE : View.GONE);
            eraseBox.setVisibility(st.tool == State.ERASER ? View.VISIBLE : View.GONE);
            for (int i = 0; i < brushBtns.length; i++) brushBtns[i].setTextColor(i == st.brushMode ? Ui.ORANGE : Ui.INK);
            for (int i = 0; i < eraseBtns.length; i++) eraseBtns[i].setTextColor(i == st.eraseMode ? Ui.ORANGE : Ui.INK);
        }
        if (pencilBox != null) {
            pencilBox.setVisibility(st.tool == State.PENCIL ? View.VISIBLE : View.GONE);
            joinL.setText("Unir puntos cercanos: " + (st.penJoin ? "sí" : "no"));
            joinL.setTextColor(st.penJoin ? Ui.ORANGE : Ui.INK);
            styleL.setText("Estilizar figuras: " + (st.penStyle ? "sí" : "no"));
            styleL.setTextColor(st.penStyle ? Ui.ORANGE : Ui.INK);
        }
        if (bucketBox != null) {
            bucketBox.setVisibility(st.tool == State.BUCKET ? View.VISIBLE : View.GONE);
            tolL.setText("Tolerancia " + st.tol);
            gapL.setText("Huecos " + st.gap + " px");
            allL.setText(st.fillAll ? "Mira: todas las capas" : "Mira: solo esta capa");
        }
        refreshDocLabel();
        if (symBox != null) {
            symBox.setVisibility(selSym != null ? View.VISIBLE : View.GONE);
            toSymBtn.setVisibility(selSym == null ? View.VISIBLE : View.GONE);
            if (selSym != null) {
                symName.setText("◈ " + selSym);
                for (int i = 0; i < loopBtns.length; i++) loopBtns[i].setTextColor(i == selLoop ? Ui.PURPLE : Ui.OFF);
            }
        }
        if (tweenBtn != null) {
            java.util.Map.Entry<Integer, MDoc.Key> e = curKeyEntry();
            MDoc.Layer L = lay(st.layer);
            boolean tw = e != null && e.getValue().tween;
            boolean ok = tw && L != null && MDoc.tweenOk(L, e.getKey());
            tweenBtn.setText(e == null ? "—" : tw ? (ok ? "↝ Movimiento (toca para quitar)" : "↝ Falta el clave final")
                    : "Crear interpolación de movimiento");
            tweenBtn.setTextColor(tw ? Ui.PURPLE : Ui.INK);
            curve.set(e == null ? MDoc.LINEAR : e.getValue().ease, tw);
            spinLabel.setText(e == null ? "0" : String.valueOf(e.getValue().spin));
            MDoc.Pose ps = L == null ? null : MDoc.pose(L, st.frame);
            int a = ps == null ? 100 : Math.round(ps.alpha * 100);
            alphaBar.setProgress(a);
            alphaLabel.setText("Alfa: " + a + " %");
        }
        if (toolBtns != null) for (int i = 0; i < toolBtns.length; i++) toolBtns[i].setOn(i == st.tool);
        if (strokeSw != null) {
            strokeSw.set(st.stroke, !targetFill);
            fillSw.set(st.fill, targetFill);
            widthBar.setProgress(Math.round(st.width) - 1);
            widthLabel.setText("Grosor: " + Math.round(st.width));
            refreshWidthChips();
            if (fpsLabel != null) fpsLabel.setText(doc.fps + " fps");
            selLabel.setText(selN == 0 ? State.NAMES[st.tool] : State.NAMES[st.tool] + "  ·  " + selN
                    + (selN == 1 ? " forma seleccionada" : " formas seleccionadas"));
        }
        if (onionBtn != null) onionBtn.setTextColor(st.onion ? Ui.ORANGE : Ui.INK);
        if (connLabel != null && isView())
            connLabel.setText(!connected ? "○ Buscando el extendido…  (toca para ver)"
                    : stageShown ? "● Conectado · mesa a la vista" : "● Conectado · la mesa está oculta (toca para mostrarla)");
    }

    private void updateInfo() {
        if (infoLabel == null) return;
        int f = shownFrame();
        infoLabel.setText(String.format(Locale.US, "%d  ·  %d fps  ·  %.1f s", f + 1, doc.fps, f / (float) doc.fps)
                .replace('.', ','));
    }

    // ================================================================ escenas (la película)
    /*
     * Como las escenas de Flash 8: la película son varias escenas en un orden, más pistas de música encima. Solo
     * la escena que se edita está en memoria (doc); las demás están en archivos (Movie.sceneFile). El dueño del
     * documento (extendido o solo) tiene el índice y los archivos; el principal recibe el índice (moProj), las
     * miniaturas (moThumb) y, cuando hace falta (ver o exportar la película, guardar el .dmo), copias de los
     * archivos (moFile k:"scn"). El administrador (principal o solo) se abre tocando el nombre de la escena.
     */
    Movie movie = new Movie();
    private final java.util.HashMap<String, android.graphics.Bitmap> thumbs = new java.util.HashMap<>();
    private final java.util.HashSet<String> warned = new java.util.HashSet<>();
    private boolean soundForTrack;

    private static JSONObject sa(String a, Object... kv) {
        JSONObject o = new JSONObject();
        try { o.put("a", a); for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); }
        catch (JSONException ignored) { }
        return o;
    }

    /** Pide una acción de escenas: en solo se hace aquí; en el principal, en el extendido. */
    private void sceneReq(JSONObject a) {
        if (isView()) {
            if (!connected) { Ui.toast(this, "Sin conexión con el extendido"); return; }
            send("moScene", "a", a);
        } else sceneAction(a);
    }

    // ---------------------------------------------------------------- dueño del documento
    /** Carga el índice; la primera vez, el trabajo de antes queda como "Escena 1". */
    private void loadMovieOwner() {
        Movie m = Movie.load(this);
        if (m == null) {
            m = new Movie();
            Movie.Scene s = new Movie.Scene();
            s.id = m.newId();
            s.name = doc.scene == null || doc.scene.isEmpty() ? "Escena 1" : doc.scene;
            m.scenes.add(s);
            m.order.add(s.id);
            m.cur = s.id;
            m.uid = Movie.newUid();
            File old = new File(getFilesDir(), "actual.json");
            if (old.isFile()) //noinspection ResultOfMethodCallIgnored
                old.renameTo(Movie.sceneFile(this, s.id));
            Movie.saveIndex(this, m.toJson().toString());
        }
        if (m.uid.isEmpty()) m.uid = Movie.newUid();
        movie = m;
    }

    /** Después de abrir una escena: su nombre y su ficha al día. */
    private void afterSceneLoaded() {
        Movie.Scene cs = movie.current();
        if (cs == null) return;
        doc.scene = cs.name;
        Movie.fill(cs, doc);
        deskSync();
    }

    private void sendProj() {
        if (isEdit()) send("moProj", "p", movie.toJson());
        refreshScenes();
    }

    private void warnIfHeavy(Movie.Scene cs) {
        float ld = Movie.load(cs.weight);
        if (ld < 0.8f || !warned.add(cs.id)) return;
        String msg = "La escena \"" + cs.name + "\" ya está pesada (" + Math.round(ld * 100) + " % de lo que aguanta "
                + "este teléfono). Para que no se ponga lenta, sigue en una escena nueva o usa Escenas › Dividir aquí.";
        if (isEdit()) send("moMsg", "msg", msg); else Ui.toast(this, msg);
    }

    /** Lo que pide el administrador (aquí, o desde el principal). */
    private void sceneAction(JSONObject a) {
        if (a == null) return;
        if (joining && !"thumbs".equals(a.optString("a"))) { msg("Espera un momento: se están uniendo las escenas"); return; }
        String id = a.optString("id");
        try {
            switch (a.optString("a")) {
                case "open": openSceneOwner(id); return;
                case "new": newSceneOwner(); return;
                case "dup": dupSceneOwner(id); break;
                case "del": delSceneOwner(id); break;
                case "join": joinScenesOwner(); return;
                case "unjoin": movie.unjoin(); break;
                case "rename": {
                    Movie.Scene s = movie.scene(id);
                    String n = a.optString("name").trim();
                    if (s == null || n.isEmpty()) return;
                    s.name = n;
                    if (id.equals(movie.cur)) { doc.scene = n; journalN++; ui.postDelayed(snapR, 1500); }
                    break;
                }
                case "sceneSort": { // el orden de las tarjetas de arriba (las disponibles)
                    org.json.JSONArray o = a.optJSONArray("ids");
                    if (o == null) return;
                    ArrayList<Movie.Scene> l = new ArrayList<>();
                    for (int i = 0; i < o.length(); i++) { Movie.Scene x = movie.scene(o.optString(i)); if (x != null && !l.contains(x)) l.add(x); }
                    for (Movie.Scene x : movie.scenes) if (!l.contains(x)) l.add(x);
                    movie.scenes.clear();
                    movie.scenes.addAll(l);
                    break;
                }
                case "order": {
                    org.json.JSONArray o = a.optJSONArray("ids");
                    if (o == null) return;
                    movie.order.clear();
                    for (int i = 0; i < o.length(); i++) if (movie.scene(o.optString(i)) != null) movie.order.add(o.optString(i));
                    break;
                }
                case "split": splitSceneOwner(a.optInt("f")); return;
                case "trackAdd": {
                    JSONObject c = a.optJSONObject("c");
                    if (c == null) return;
                    JSONObject t = new JSONObject();
                    t.put("name", a.optString("name", "Música"));
                    t.put("vol", 1);
                    t.put("clips", new org.json.JSONArray().put(c));
                    movie.tracks.put(t);
                    break;
                }
                case "trackClip": { // mover o cambiar el volumen de un trozo de música
                    JSONObject t = movie.tracks.optJSONObject(a.optInt("t"));
                    JSONObject c = t == null ? null : t.optJSONArray("clips").optJSONObject(a.optInt("i"));
                    if (c == null) return;
                    if (a.has("at")) c.put("at", Math.max(0, a.optLong("at")));
                    if (a.has("v")) c.put("v", Math.max(0, Math.min(2, a.optDouble("v"))));
                    break;
                }
                case "trackDel": {
                    int ti = a.optInt("t");
                    JSONObject t = movie.tracks.optJSONObject(ti);
                    if (t == null) return;
                    movie.tracks.remove(ti);
                    break;
                }
                case "thumbs": // el principal abrió el administrador: le van las miniaturas y el peso al día
                    { Movie.Scene cs = movie.current(); if (cs != null) Movie.fill(cs, doc); }
                    sendProj();
                    makeThumb();
                    if (isEdit()) for (Movie.Scene s : movie.scenes) sendThumb(s.id);
                    return;
                case "adopt": adoptOwner(a.optJSONObject("movie")); return;
                case "newMovie": newMovieOwner(); return;
                default: return;
            }
        } catch (JSONException e) { return; }
        saveIndexSoon();
        sendProj();
    }

    private void saveIndexSoon() {
        final String index = movie.toJson().toString();
        disk.execute(() -> Movie.saveIndex(this, index));
    }

    /** Cambiar de escena: la que se deja se guarda (y su miniatura), la otra se abre de corrido. */
    private void openSceneOwner(String id) {
        Movie.Scene to = movie.scene(id);
        if (to == null) return;
        if (!id.equals(movie.cur)) {
            if (playing) stopPlay(false);
            makeThumb();
            journalN = Math.max(journalN, 1);
            snapshot(true);
            if (!loadSceneDoc(id)) { // si se abriera vacía, el guardado automático taparía lo que quede de ella
                msg("No se abrió \"" + to.name + "\": su archivo está dañado o no alcanza la memoria. No se tocó.");
                return;
            }
        }
        st.sym = ""; st.psym = ""; st.outer.clear(); st.layer = 0; st.frame = 0;
        if (stage != null) stage.clearSel();
        clampState();
        afterSceneLoaded();
        journalN = 1;
        snapshot(false); // guarda la biblioteca común (símbolos, sonidos, imágenes) en esta escena
        if (isEdit()) sendFull();
        sendProj();
        stateChanged(null);
        refreshAll();
    }

    /** Abre el archivo de una escena en doc. Símbolos, sonidos e imágenes son de toda la película: pasan. */
    private boolean loadSceneDoc(String id) {
        ArrayList<MDoc.Symbol> ys = new ArrayList<>(doc.symbols);
        ArrayList<MDoc.Sound> ss = new ArrayList<>(doc.sounds);
        ArrayList<MDoc.Image> is = new ArrayList<>(doc.images);
        int w = doc.w, h = doc.h, fps = doc.fps;
        File f = Movie.sceneFile(this, id);
        boolean ok = false;
        if (f.isFile()) try (java.io.Reader r = new java.io.InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            jgen = Math.max(jgen, doc.loadStream(r).optInt("_jgen", 0));
            ok = true;
        } catch (Throwable e) { return false; } // loadStream lee todo antes de cambiar doc: sigue la de antes
        movie.cur = id;
        if (!ok) { // escena nueva (o perdida): vacía, del mismo tamaño
            doc.apply(op("new"));
            doc.w = w; doc.h = h; doc.fps = fps;
            doc.load(doc.toJson());
        }
        for (MDoc.Symbol Y : ys) { // la versión más nueva de cada símbolo es la de la escena que se dejó
            MDoc.Symbol old = doc.symbol(Y.id);
            if (old != null) doc.symbols.set(doc.symbols.indexOf(old), Y); else doc.symbols.add(Y);
        }
        for (MDoc.Sound s : ss) if (doc.sound(s.id) == null) doc.sounds.add(s);
        for (MDoc.Image m : is) if (doc.image(m.id) == null) doc.images.add(m);
        doc.version++;
        return true;
    }

    private void sendFull() {
        JSONObject m = new JSONObject();
        try { m.put("t", "moFull"); m.put("doc", doc.toJson()); } catch (JSONException ignored) { }
        sendRaw(m);
        Sounds.need(this, doc);
    }

    private String freeName(String base) {
        String n = base;
        int k = 2;
        outer:
        while (true) {
            for (Movie.Scene s : movie.scenes) if (s.name.equalsIgnoreCase(n)) { n = base + " " + k++; continue outer; }
            return n;
        }
    }

    private Movie.Scene addSceneAfter(String afterId, String name) {
        Movie.Scene s = new Movie.Scene();
        s.id = movie.newId();
        s.name = freeName(name);
        s.w = doc.w; s.h = doc.h; s.fps = doc.fps;
        int at = afterId == null ? -1 : movie.scenes.indexOf(movie.scene(afterId));
        movie.scenes.add(at < 0 ? movie.scenes.size() : at + 1, s);
        int ao = afterId == null ? -1 : movie.order.indexOf(afterId);
        movie.order.add(ao < 0 ? movie.order.size() : ao + 1, s.id);
        return s;
    }

    private void newSceneOwner() {
        Movie.Scene s = addSceneAfter(null, "Escena " + (movie.scenes.size() + 1));
        //noinspection ResultOfMethodCallIgnored
        Movie.sceneFile(this, s.id).delete();
        openSceneOwner(s.id);
    }

    private void dupSceneOwner(String id) {
        Movie.Scene src = movie.scene(id);
        if (src == null) return;
        if (id.equals(movie.cur)) { journalN = Math.max(journalN, 1); snapshot(true); makeThumb(); }
        Movie.Scene s = addSceneAfter(id, src.name + " (copia)");
        s.frames = src.frames; s.fps = src.fps; s.weight = src.weight; s.audio = src.audio; s.w = src.w; s.h = src.h;
        copyFile(Movie.sceneFile(this, id), Movie.sceneFile(this, s.id));
        copyFile(Movie.thumbFile(this, id), Movie.thumbFile(this, s.id));
        if (thumbs.containsKey(id)) thumbs.put(s.id, thumbs.get(id));
        sendThumb(s.id);
    }

    private static void copyFile(File a, File b) {
        if (!a.isFile()) return;
        try (FileInputStream in = new FileInputStream(a); FileOutputStream out = new FileOutputStream(b)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (Exception ignored) { }
    }

    private void delSceneOwner(String id) {
        if (movie.scene(id) == null) return;
        if (movie.scenes.size() <= 1) { msg("La película necesita al menos una escena"); return; }
        if (id.equals(movie.cur)) {
            int i = movie.scenes.indexOf(movie.scene(id));
            String other = movie.scenes.get(i + 1 < movie.scenes.size() ? i + 1 : i - 1).id;
            openSceneOwner(other);
            if (id.equals(movie.cur)) return; // la otra no se pudo abrir
        }
        if (id.equals(movie.joined)) movie.unjoin(); // sin la unida, la película vuelve a las separadas
        movie.scenes.remove(movie.scene(id));
        movie.order.remove(id);
        thumbs.remove(id);
        //noinspection ResultOfMethodCallIgnored
        Movie.sceneFile(this, id).delete();
        //noinspection ResultOfMethodCallIgnored
        Movie.thumbFile(this, id).delete();
    }

    private void msg(String m) { if (isEdit()) send("moMsg", "msg", m); else Ui.toast(this, m); }

    /**
     * Dividir aquí: lo que va desde el fotograma f queda en una escena nueva (justo después en la película) y
     * esta escena termina antes de f. Sirve para aliviar una escena pesada sin perder nada.
     */
    private void splitSceneOwner(int f) {
        if (f <= 0 || f >= doc.length()) { msg("Pon el cabezal donde quieres dividir (no en el primer ni el último fotograma)"); return; }
        journalN = Math.max(journalN, 1);
        snapshot(true);
        Movie.Scene cs = movie.current();
        Movie.Scene s = addSceneAfter(movie.cur, cs.name + " (2)");
        // la parte de después: se arma aparte, de corrido, desde el archivo recién guardado
        try {
            MDoc nd = new MDoc();
            try (java.io.Reader r = new java.io.InputStreamReader(new FileInputStream(Movie.sceneFile(this, movie.cur)), StandardCharsets.UTF_8)) {
                nd.loadStream(r);
            }
            nd.dropBefore(f);
            nd.scene = s.name;
            Movie.fill(s, nd);
            try (java.io.Writer w = new java.io.BufferedWriter(new java.io.OutputStreamWriter(
                    new FileOutputStream(Movie.sceneFile(this, s.id)), StandardCharsets.UTF_8), 1 << 16)) {
                DocIO.capture(nd, null).writeTo(w);
            }
            saveThumb(s.id, nd, 0);
        } catch (Throwable e) {
            movie.scenes.remove(s); movie.order.remove(s.id);
            msg("No se pudo dividir: falta memoria");
            return;
        }
        submit(op("trimEnd", "f", f)); // esta escena termina antes de f (se puede deshacer)
        st.frame = Math.min(st.frame, f - 1);
        journalN = Math.max(journalN, 1);
        snapshot(false);
        saveIndexSoon();
        sendProj();
        msg("Listo: desde el fotograma " + (f + 1) + " ahora es \"" + s.name + "\"");
    }

    private boolean joining;

    /**
     * Unir las escenas de la película en una sola línea de tiempo: se arma una escena NUEVA (Join) y la película pasa
     * a ser esa. Las originales no se tocan (solo se leen sus archivos) y quedan en la lista; movie.before guarda el
     * orden para volver. Si algo falla antes de terminar, no cambia nada.
     */
    private void joinScenesOwner() {
        final ArrayList<String> ids = new ArrayList<>(movie.order);
        if (ids.size() < 2) { msg("Para unir hacen falta al menos dos escenas en la película"); return; }
        if (playing) stopPlay(false);
        journalN = Math.max(journalN, 1);
        snapshot(false); // lo último de la escena abierta, a su archivo
        final int gen = jgen;
        long all = 0;
        int fps = 1;
        for (String x : ids) { all += movie.scene(x).weight; fps = Math.max(fps, movie.scene(x).fps); }
        if (all > Movie.budget()) {
            msg("Unidas pesan demasiado para " + (desk ? "la memoria de este equipo" : "este teléfono: hazlo en el PC"));
            return;
        }
        joining = true;
        final Movie mv = movie;
        final String cur = movie.cur, nid = movie.newId(), name = freeName("Película completa");
        final ArrayList<String> names = new ArrayList<>();
        for (String x : ids) names.add(movie.scene(x).name);
        final int vel = fps;
        final AlertDialog wait = isEdit() ? null : new AlertDialog.Builder(this, Theme.dialog()).setTitle("Uniendo las escenas…")
                .setMessage("Un momento. Tus escenas originales no se tocan.").setCancelable(false).show();
        disk.execute(() -> { // en la fila del disco: después de la foto que se acaba de pedir
            MDoc made = null;
            String err = null, at = null;
            try {
                MDoc live = new MDoc(); // la abierta tiene la versión más nueva de los símbolos: va primero
                at = mv.scene(cur).name;
                if (readScene(live, cur) != gen) throw new java.io.IOException("no se pudo guardar");
                Join j = new Join(name, live.w, live.h, vel);
                j.library(live);
                for (int i = 0; i < ids.size(); i++) {
                    at = names.get(i);
                    MDoc d = live;
                    if (!ids.get(i).equals(cur)) { d = new MDoc(); readScene(d, ids.get(i)); }
                    if (d.w != live.w || d.h != live.h) throw new java.io.IOException("tiene otro tamaño de escenario");
                    j.add(d);
                }
                at = null;
                made = j.done();
                if (!writeAutosave(DocIO.capture(made, null), Movie.sceneFile(this, nid))) err = "no se pudo guardar (¿disco lleno?)";
            } catch (OutOfMemoryError e) { err = "no alcanza la memoria"; }
            catch (java.io.FileNotFoundException e) { err = "no está su archivo"; }
            catch (Throwable e) { err = e instanceof java.io.IOException && e.getMessage() != null ? e.getMessage() : "su archivo está dañado"; }
            final MDoc nd = made;
            final String why = err == null ? null : "No se unieron las escenas: " + (at == null ? "" : "\"" + at + "\" ") + err + ". No cambió nada.";
            ui.post(() -> {
                joining = false;
                if (wait != null) try { wait.dismiss(); } catch (Exception ignored) { }
                if (why != null || movie != mv) {
                    //noinspection ResultOfMethodCallIgnored
                    Movie.sceneFile(this, nid).delete();
                    if (why != null) msg(why);
                    return;
                }
                Movie.Scene s = new Movie.Scene();
                s.id = nid; s.name = name;
                Movie.fill(s, nd);
                movie.scenes.add(s);
                movie.joined = nid;
                movie.before = new org.json.JSONArray(ids);
                movie.order.clear();
                movie.order.add(nid);
                saveThumb(nid, nd, 0);
                openSceneOwner(nid);
                saveIndexSoon();
                markFileDirty();
                msg("Listo: \"" + name + "\" tiene las " + ids.size() + " escenas en una sola línea de tiempo. Las originales siguen en Escenas");
            });
        });
    }

    /** Lee el archivo de una escena en d; devuelve el número de su foto. */
    private int readScene(MDoc d, String id) throws Exception {
        try (java.io.Reader r = new java.io.InputStreamReader(new FileInputStream(Movie.sceneFile(this, id)), StandardCharsets.UTF_8)) {
            return d.loadStream(r).optInt("_jgen", 0);
        }
    }

    /** Película abierta desde un archivo (los archivos de escena ya están en su carpeta). */
    private void adoptOwner(JSONObject idx) {
        if (idx == null) return;
        Movie m = Movie.from(idx);
        if (m.scenes.isEmpty()) return;
        m.uid = Movie.newUid();
        java.util.HashSet<String> keep = new java.util.HashSet<>();
        for (Movie.Scene s : m.scenes) { keep.add(s.id + ".json"); keep.add(s.id + ".jpg"); }
        File[] fs = Movie.dir(this).listFiles();
        if (fs != null) for (File f : fs) if (!keep.contains(f.getName())) //noinspection ResultOfMethodCallIgnored
            f.delete();
        movie = m;
        thumbs.clear();
        warned.clear();
        journalN = 1; // la orden "load" que viene después trae la escena actual
        saveIndexSoon();
        sendProj();
    }

    private void newMovieOwner() {
        File[] fs = Movie.dir(this).listFiles();
        if (fs != null) for (File f : fs) //noinspection ResultOfMethodCallIgnored
            f.delete();
        Movie m = new Movie();
        Movie.Scene s = new Movie.Scene();
        s.id = m.newId();
        s.name = "Escena 1";
        m.scenes.add(s); m.order.add(s.id); m.cur = s.id;
        m.uid = Movie.newUid();
        movie = m;
        thumbs.clear();
        warned.clear();
        submit(op("new"));
        doc.scene = s.name;
        journalN = Math.max(journalN, 1);
        snapshot(false);
        sendProj();
    }

    // ---- miniaturas (240×135, JPEG): las hace el dueño
    private void makeThumb() {
        if (isView() || movie.cur == null) return;
        saveThumb(movie.cur, doc, 0);
        sendThumb(movie.cur);
    }

    private void saveThumb(String id, MDoc d, int f) {
        try {
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(240, 135, android.graphics.Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(0xFFDADDE0);
            Paint white = new Paint();
            white.setColor(0xFFFFFFFF);
            Render.fitted(c, d, Math.min(f, d.length() - 1), new RectF(0, 0, 240, 135), white);
            thumbs.put(id, b);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, bo);
            final byte[] bytes = bo.toByteArray();
            final File out = Movie.thumbFile(this, id);
            disk.execute(() -> { try (FileOutputStream o = new FileOutputStream(out)) { o.write(bytes); } catch (Exception ignored) { } });
        } catch (Throwable ignored) { }
    }

    private void sendThumb(String id) {
        if (!isEdit()) { refreshScenes(); return; }
        File f = Movie.thumbFile(this, id);
        android.graphics.Bitmap b = thumbs.get(id);
        byte[] bytes = null;
        if (b != null) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, bo);
            bytes = bo.toByteArray();
        } else if (f.isFile() && f.length() < 200_000) {
            try (FileInputStream in = new FileInputStream(f)) {
                bytes = new byte[(int) f.length()];
                int n = 0, r;
                while (n < bytes.length && (r = in.read(bytes, n, bytes.length - n)) > 0) n += r;
            } catch (Exception e) { bytes = null; }
        }
        if (bytes != null) send("moThumb", "id", id, "d", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP));
    }

    private void sendSceneFile(String id) {
        Movie.Scene s = movie.scene(id);
        if (s == null || id.equals(movie.cur)) return;
        java.util.List<FileXfer.Item> l = new ArrayList<>();
        l.add(new FileXfer.Item(Movie.sceneFile(this, id), "scn", id, s.rev));
        FileXfer.sendAll(l, null);
    }

    // ---------------------------------------------------------------- principal: copias y miniaturas
    private final java.util.HashMap<String, Integer> cachedRev = new java.util.HashMap<>();
    private final java.util.HashSet<String> fetching = new java.util.HashSet<>();
    private final java.util.HashMap<String, Integer> retries = new java.util.HashMap<>();
    private final java.util.HashMap<String, Long> reqAt = new java.util.HashMap<>();

    /** Olvida las copias de escenas del principal (si una llegó rota, la próxima vez se traen de nuevo). */
    private void dropSceneCopies() {
        cachedRev.clear();
        File[] old = sceneCache().listFiles((dir, n) -> n.endsWith(".json") || n.endsWith(".part"));
        if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }
    private Runnable afterFetch;

    private void gotProj(JSONObject p) {
        if (p == null) return;
        String was = movie.cur;
        Movie nm = Movie.from(p);
        if (!nm.uid.equals(movie.uid)) { // otra película: las copias y miniaturas de antes ya no sirven
            cachedRev.clear();
            thumbs.clear();
            File[] old = sceneCache().listFiles();
            if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
                f.delete();
            was = null;
        }
        movie = nm;
        Movie.Scene cs = movie.current();
        if (cs != null) doc.scene = cs.name;
        if (was != null && !was.equals(movie.cur)) { // se cambió de escena: al comienzo, en la escena
            if (playing) stopPlay(false);
            st.sym = ""; st.psym = ""; st.outer.clear(); st.layer = 0; st.frame = 0;
            clampState();
            stateChanged(null);
        }
        refreshDocLabel();
        refreshScenes();
    }

    private void gotThumb(String id, String d) {
        if (!FileXfer.safeId(id)) return;
        try {
            byte[] b = android.util.Base64.decode(d, android.util.Base64.NO_WRAP);
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length);
            if (bm != null) thumbs.put(id, bm);
            File f = new File(sceneCache(), id + ".jpg");
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(b); }
        } catch (Exception ignored) { }
        refreshScenes();
    }

    private File sceneCache() {
        File d = new File(getCacheDir(), "escenas");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** Dónde está el archivo de una escena en este teléfono (en el principal, la copia). */
    File sceneSrcFile(String id) { return isView() ? new File(sceneCache(), id + ".json") : Movie.sceneFile(this, id); }

    File thumbSrcFile(String id) { return isView() ? new File(sceneCache(), id + ".jpg") : Movie.thumbFile(this, id); }

    private void gotFile(JSONObject m) {
        String id = m.optString("id"), k = m.optString("k");
        if (!FileXfer.safeId(id)) return;
        if ("scn".equals(k) && isView()) {
            int got = FileXfer.receive(sceneSrcFile(id), m);
            if (got == FileXfer.BROKEN) { // llegó incompleta: se pide de nuevo (pocas veces)
                int tries = retries.containsKey(id) ? retries.get(id) : 0;
                retries.put(id, tries + 1);
                if (tries < 3 && fetching.contains(id)) send("moScnReq", "id", id);
                else if (fetching.remove(id)) {
                    Ui.toast(this, "Una escena no llegó bien del extendido. Inténtalo otra vez");
                    if (fetching.isEmpty()) afterFetch = null;
                }
            } else if (got == FileXfer.DONE) {
                retries.remove(id);
                cachedRev.put(id, m.optInt("rev"));
                fetching.remove(id);
                if (fetching.isEmpty() && afterFetch != null) { Runnable r = afterFetch; afterFetch = null; r.run(); }
            }
        } else if ("put".equals(k) && !isView()) {
            FileXfer.receive(Movie.sceneFile(this, id), m);
        } else if ("putThumb".equals(k) && !isView()) {
            FileXfer.receive(Movie.thumbFile(this, id), m);
        }
    }

    /** ids de escenas que faltan al día en este teléfono (la actual no cuenta: está en memoria). */
    java.util.List<String> missingScenes(java.util.List<String> ids) {
        ArrayList<String> l = new ArrayList<>();
        if (!isView()) return l;
        for (String id : ids) {
            Movie.Scene s = movie.scene(id);
            if (s == null || id.equals(movie.cur)) continue;
            Integer r = cachedRev.get(id);
            if (r == null || r != s.rev || !sceneSrcFile(id).isFile()) l.add(id);
        }
        return l;
    }

    java.util.List<String> allSceneIds() {
        ArrayList<String> l = new ArrayList<>();
        for (Movie.Scene s : movie.scenes) l.add(s.id);
        return l;
    }

    /** Corre "then" cuando este teléfono tiene al día los archivos de esas escenas (el principal los pide). */
    void withScenes(java.util.List<String> ids, boolean quiet, Runnable then) {
        java.util.List<String> miss = missingScenes(ids);
        if (miss.isEmpty()) { then.run(); return; }
        if (!connected) { if (!quiet) Ui.toast(this, "Sin conexión con el extendido (ahí están las escenas)"); return; }
        java.util.HashSet<String> already = new java.util.HashSet<>(fetching);
        fetching.clear();
        fetching.addAll(miss);
        afterFetch = then;
        if (!quiet) Ui.toast(this, "Trayendo " + miss.size() + (miss.size() == 1 ? " escena" : " escenas") + " del extendido…");
        long now = System.currentTimeMillis();
        for (String id : miss) {
            Long at = reqAt.get(id);
            if (already.contains(id) && at != null && now - at < 20000) continue;
            reqAt.put(id, now);
            retries.remove(id);
            send("moScnReq", "id", id);
        } // la que ya viene, no se pide dos veces
    }

    // ---------------------------------------------------------------- administrador de escenas (principal / solo)
    private FrameLayout scenesLayer;
    private LinearLayout scenesBody;

    /**
     * Abre el administrador. Con dos teléfonos se reparte: en el principal, las escenas disponibles; en el
     * extendido (abajo), la línea de tiempo de la película y las pistas de música (moScenesUi). En un solo
     * teléfono va todo junto.
     */
    void openScenes() {
        if (st.inSymbol() && !isEdit()) exitSymbol();
        if (isView() && connected) send("moScenesUi", "on", true);
        if (scenesLayer == null) {
            scenesLayer = new FrameLayout(this);
            scenesLayer.setBackgroundColor(Ui.SCENES);
            scenesLayer.setClickable(true);
            ScrollView sv = new ScrollView(this);
            scenesBody = new LinearLayout(this);
            scenesBody.setOrientation(LinearLayout.VERTICAL);
            scenesBody.setPadding(dp(20), dp(16), dp(20), dp(28));
            scenesBody.setClipChildren(false);
            sv.addView(scenesBody);
            scenesLayer.addView(sv, new FrameLayout.LayoutParams(-1, -1));
            root.addView(scenesLayer, new FrameLayout.LayoutParams(-1, -1));
            keepClearOfCutout(scenesLayer);
        }
        scenesLayer.setVisibility(View.VISIBLE);
        scenesLayer.bringToFront();
        if (isView()) sceneReq(sa("thumbs"));
        else { makeThumb(); Movie.Scene cs = movie.current(); if (cs != null) Movie.fill(cs, doc); }
        refreshScenes();
    }

    /** Cierra el administrador (en los dos teléfonos). */
    private void closeScenes() { closeScenes(true); }

    private void closeScenes(boolean tell) {
        if (scenesLayer != null) scenesLayer.setVisibility(View.GONE);
        if (tell && !isSolo() && connected) send("moScenesUi", "on", false);
        refreshAll();
    }

    /** El otro teléfono abrió o cerró el administrador. */
    private void scenesUi(boolean on) {
        if (on && isEdit()) { if (!scenesOpen()) openScenes(); }
        else if (!on && scenesOpen()) closeScenes(false);
    }

    /** Qué partes del administrador van en este teléfono. */
    private boolean showScenesTop() { return !isEdit(); }

    private boolean showScenesBottom() { return isSolo() || isEdit() || !connected; }

    private boolean scenesOpen() { return scenesLayer != null && scenesLayer.getVisibility() == View.VISIBLE; }

    private android.graphics.Bitmap thumbFor(String id) {
        android.graphics.Bitmap b = thumbs.get(id);
        if (b == null) {
            File f = thumbSrcFile(id);
            if (f.isFile()) { b = android.graphics.BitmapFactory.decodeFile(f.getPath()); if (b != null) thumbs.put(id, b); }
        }
        return b;
    }

    void refreshScenes() {
        if (!scenesOpen()) return;
        LinearLayout b = scenesBody;
        b.removeAllViews();
        // encabezado: título y resumen, acciones y cerrar
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.label(this, showScenesTop() ? "Escenas" : "Línea de tiempo de la película", 21, Ui.INK);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        tt.addView(title);
        int n = movie.order.size();
        tt.addView(Ui.label(this, (n == 1 ? "1 escena" : n + " escenas") + " en la película  ·  " + clock(movie.totalMs()), 13, Ui.INK3));
        head.addView(tt, new LinearLayout.LayoutParams(0, -2, 1));
        // ver y exportar: en el principal (la vista previa va a pantalla completa arriba)
        LinearLayout acts = new LinearLayout(this);
        if (!isEdit()) {
            acts.addView(action("▶  Ver película", true, this::playMovie), lpMargins(-2, dp(38), 0, 0, dp(8), 0));
            acts.addView(action("Exportar video", false, () -> { closeScenes(); exportVideo(); }), lpMargins(-2, dp(38), 0, 0, dp(8), 0));
            if (movie.isJoined()) acts.addView(action("Volver a las escenas separadas", false, this::askUnjoin), lpMargins(-2, dp(38), 0, 0, dp(8), 0));
            else if (n > 1) acts.addView(action("Unir en una línea de tiempo…", false, this::askJoin), lpMargins(-2, dp(38), 0, 0, dp(8), 0));
        } else acts.addView(action("▶  Ver película (arriba)", true, () -> send("moCmd", "c", "playMovie")), lpMargins(-2, dp(38), 0, 0, dp(8), 0));
        boolean wide = getResources().getDisplayMetrics().widthPixels >= dp(900);
        if (wide) head.addView(acts);
        head.addView(Ui.sym(this, "✕", "Cerrar", this::closeScenes), lpMargins(dp(38), dp(38), dp(4), 0, 0, 0));
        b.addView(head);
        if (!wide) {
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.addView(acts);
            b.addView(hs, lpMargins(-1, -2, 0, dp(10), 0, 0));
        }
        View line = new View(this);
        line.setBackgroundColor(Ui.HAIR);
        b.addView(line, lpMargins(-1, Math.max(1, dp(1)), 0, dp(12), 0, 0));
        if (showScenesTop()) buildScenesTop(b);
        if (showScenesBottom()) buildScenesBottom(b);
        else b.addView(section("Línea de tiempo de la película", "Está abajo, en el extendido: ahí se ordenan las escenas "
                + "y se ponen las pistas de música"));
    }

    private void askJoin() {
        int fps = 0, frames = 0;
        boolean mix = false;
        for (String id : movie.order) {
            Movie.Scene s = movie.scene(id);
            if (fps != 0 && s.fps != fps) mix = true;
            fps = Math.max(fps, s.fps);
        }
        for (String id : movie.order) frames += Math.round(movie.scene(id).frames * fps / (float) movie.scene(id).fps);
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Unir en una sola línea de tiempo")
                .setMessage("Se crea una escena nueva con las " + movie.order.size() + " escenas de la película, una tras otra ("
                        + frames + " fotogramas), y la película pasa a ser esa.\n\nTus escenas originales no se tocan: quedan en la "
                        + "lista y puedes volver a ellas cuando quieras. Lo que cambies después en una no pasa a la otra."
                        + (mix ? "\n\nVan a distinta velocidad: todo queda a " + fps + " fps y cada escena dura lo mismo que ahora." : ""))
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Unir", (d, w) -> sceneReq(sa("join"))).show();
    }

    private void askUnjoin() {
        Movie.Scene s = movie.scene(movie.joined);
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("Volver a las escenas separadas")
                .setMessage("La película vuelve a usar las escenas originales, en el orden que tenían. \"" + s.name
                        + "\" queda en la lista, fuera de la película, con lo que le hayas cambiado.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Volver", (d, w) -> sceneReq(sa("unjoin"))).show();
    }

    private void buildScenesTop(LinearLayout b) {
        // ---- escenas disponibles
        b.addView(section("Escenas disponibles", (desk ? "Clic" : "Toca") + " para editar  ·  ⋯ para más opciones  ·  mantén presionada "
                + "una y arrástrala para ordenarlas"));
        int width = getResources().getDisplayMetrics().widthPixels - dp(40);
        int cols = Math.max(2, width / dp(212));
        int cw = (width - dp(12) * (cols - 1)) / cols;
        LinearLayout row = null;
        int n = 0;
        java.util.List<View> cards = new ArrayList<>();
        for (Movie.Scene s : movie.scenes) cards.add(sceneCard(s, cw));
        final java.util.List<View> sceneCards = new ArrayList<>(cards);
        for (int i = 0; i < sceneCards.size(); i++) // mantener presionada: vibra y se arrastra a otro lugar
            dragToReorder(sceneCards.get(i), sceneCards, i, (from, to) -> {
                ArrayList<String> ids = new ArrayList<>();
                for (Movie.Scene x : movie.scenes) ids.add(x.id);
                ids.add(to, ids.remove(from));
                sceneReq(sa("sceneSort", "ids", new org.json.JSONArray(ids)));
            });
        cards.add(plusCard(cw));
        for (View v : cards) {
            if (n % cols == 0) { row = new LinearLayout(this); row.setClipChildren(false); row.setPadding(0, 0, 0, dp(12)); b.addView(row); }
            row.addView(v, lpMargins(cw, -2, n % cols == 0 ? 0 : dp(12), 0, 0, 0));
            n++;
        }
        // dividir la escena actual
        Movie.Scene cs = movie.current();
        if (cs != null) {
            final int f = st.frame;
            TextView split = action("✂  Dividir \"" + cs.name + "\" en el fotograma " + (f + 1), false, () -> {
                if (f <= 0 || f >= doc.length()) { Ui.toast(this, "Pon el cabezal donde quieres dividir (no en el primer ni el último fotograma)"); return; }
                new AlertDialog.Builder(this, Theme.dialog())
                        .setTitle("Dividir escena")
                        .setMessage("Desde el fotograma " + (f + 1) + " hasta el final pasa a ser una escena nueva, "
                                + "justo después en la película. Sirve para aliviar una escena pesada; no se pierde nada.")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Dividir", (d, w) -> sceneReq(sa("split", "f", f))).show();
            });
            b.addView(split, lpMargins(-2, dp(36), 0, 0, 0, dp(4)));
        }

    }

    private void buildScenesBottom(LinearLayout b) {
        // ---- la película (orden)
        b.addView(section("Línea de tiempo de la película", "Se reproducen en este orden  ·  " + (desk ? "clic en" : "toca")
                + " una para moverla o sacarla"));
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        LinearLayout strip = new LinearLayout(this);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(0, 0, 0, dp(6));
        strip.setClipChildren(false);
        final java.util.List<View> chips = new ArrayList<>();
        for (int i = 0; i < movie.order.size(); i++) {
            View chip = orderChip(i);
            chips.add(chip);
            strip.addView(chip, lpMargins(dp(136), -2, i == 0 ? 0 : dp(4), 0, 0, 0));
        }
        for (int i = 0; i < chips.size(); i++)
            dragToReorder(chips.get(i), chips, i, (from, to) -> {
                ArrayList<String> o = new ArrayList<>(movie.order);
                o.add(to, o.remove(from));
                sceneReq(sa("order", "ids", new org.json.JSONArray(o)));
            });
        if (movie.order.isEmpty()) strip.addView(Ui.label(this, "Ninguna escena en la película: abre el ⋯ de una y elige "
                + "\"Agregar a la película\"", 13, Ui.INK3));
        hs.addView(strip);
        b.addView(hs);

        // ---- pistas de música
        b.addView(section("Pistas de música", "Suenan encima de las escenas, de principio a fin  ·  arrastra un trozo para "
                + "moverlo  ·  " + (desk ? "clic" : "tócalo") + " para el volumen o quitarlo"));
        for (int t = 0; t < movie.tracks.length(); t++) b.addView(trackRow(t));
        b.addView(action("♪  Agregar música", false, () -> {
            if (pickOnPrincipal("track")) return; // se elige arriba, en el principal
            if (isView() && !connected) { Ui.toast(this, "Sin conexión con el extendido"); return; }
            soundForTrack = true;
            Files.pickAudio(this);
        }), lpMargins(-2, dp(36), 0, dp(4), 0, 0));
    }

    interface Drop { void drop(int from, int to); }

    /**
     * Mantener presionado ~0,4 s: el teléfono vibra, la tarjeta se levanta y sigue al dedo; al soltarla queda en
     * el lugar de la tarjeta más cercana. Un toque corto sigue siendo un toque (performClick) y mantener sin mover
     * abre su menú (performLongClick). Mientras no se levanta, la lista se puede deslizar como siempre.
     */
    private void dragToReorder(final View v, final java.util.List<View> group, final int index, final Drop drop) {
        final float slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        v.setOnTouchListener(new View.OnTouchListener() {
            float dx0, dy0;
            boolean lifted, moved;
            int target;
            final float[][] centers = new float[group.size()][];
            final Runnable lift = new Runnable() {
                @Override public void run() {
                    lifted = true;
                    target = index;
                    buzz(v);
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    v.animate().scaleX(1.08f).scaleY(1.08f).alpha(0.92f).setDuration(120).start();
                    v.setTranslationZ(dp(10));
                    int[] loc = new int[2];
                    for (int i = 0; i < group.size(); i++) {
                        group.get(i).getLocationOnScreen(loc);
                        centers[i] = new float[]{loc[0] + group.get(i).getWidth() / 2f, loc[1] + group.get(i).getHeight() / 2f};
                    }
                }
            };

            private void reset() {
                v.removeCallbacks(lift);
                v.animate().scaleX(1f).scaleY(1f).alpha(1f).translationX(0).translationY(0).setDuration(120).start();
                v.setTranslationZ(0);
                for (View o : group) if (o != v) o.animate().scaleX(1f).scaleY(1f).setDuration(80).start();
            }

            @Override public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dx0 = e.getRawX(); dy0 = e.getRawY();
                        lifted = false; moved = false;
                        v.postDelayed(lift, 420);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float mx = e.getRawX() - dx0, my = e.getRawY() - dy0;
                        if (!lifted) {
                            if (Math.hypot(mx, my) > slop) { moved = true; v.removeCallbacks(lift); }
                            return true;
                        }
                        if (Math.hypot(mx, my) > slop) moved = true;
                        v.setTranslationX(mx);
                        v.setTranslationY(my);
                        float best = Float.MAX_VALUE;
                        for (int i = 0; i < centers.length; i++) {
                            float d = (float) Math.hypot(e.getRawX() - centers[i][0], e.getRawY() - centers[i][1]);
                            if (d < best) { best = d; target = i; }
                        }
                        for (int i = 0; i < group.size(); i++) if (group.get(i) != v)
                            group.get(i).animate().scaleX(i == target ? 0.9f : 1f).scaleY(i == target ? 0.9f : 1f).setDuration(80).start();
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        boolean wasLifted = lifted;
                        reset();
                        if (wasLifted) {
                            if (moved && target != index) { buzz(v); drop.drop(index, target); }
                            else if (!moved) v.performLongClick();
                        } else if (!moved) v.performClick();
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        reset();
                        return true;
                }
                return false;
            }
        });
    }

    /** Vibración corta (también si el sistema tiene apagada la "respuesta táctil"). */
    private void buzz(View v) {
        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        try {
            android.os.Vibrator vb = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (vb != null && vb.hasVibrator()) vb.vibrate(android.os.VibrationEffect.createOneShot(35, android.os.VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Exception ignored) { }
    }

    /** Botón de acción del administrador: main = el principal (relleno); los demás, con borde fino. */
    private TextView action(String text, boolean main, Runnable r) {
        TextView t = Ui.label(this, text, 13, main ? 0xFFFFFFFF : Ui.INK);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(main ? Ui.FILL : Ui.PAPER);
        g.setCornerRadius(dp(Ui.R_BTN));
        if (!main) g.setStroke(Math.max(1, dp(1)), Ui.HAIR);
        t.setBackground(g);
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private View section(String title, String hint) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(0, dp(16), 0, dp(8));
        TextView t = Ui.label(this, title, 15, Ui.INK);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        l.addView(t);
        l.addView(Ui.label(this, hint, 12, Ui.INK3));
        return l;
    }

    private static String clock(long ms) {
        long s = Math.round(ms / 1000.0);
        return s >= 60 ? String.format(Locale.US, "%d:%02d", s / 60, s % 60) : String.format(Locale.US, "%.1f s", ms / 1000.0);
    }

    private GradientDrawable cardBg(boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Ui.PAPER);
        g.setCornerRadius(dp(Ui.R_PANEL * 0.75f));
        g.setStroke(on ? dp(2) : Math.max(1, dp(1)), on ? Ui.LINK : Ui.HAIR);
        return g;
    }

    /** Ficha chica de letra blanca sobre una miniatura. */
    private TextView tag(String text, int color) {
        TextView t = Ui.label(this, text, 11, 0xFFFFFFFF);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(Math.min(6, Ui.R_BTN)));
        t.setBackground(g);
        return t;
    }

    private static final int SHADE = 0xB3000000; // fondo de las fichas sobre la miniatura

    private FrameLayout.LayoutParams corner(int w, int h, int gravity) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(w, h, gravity);
        l.setMargins(dp(6), dp(6), dp(6), dp(6));
        return l;
    }

    /** Miniatura de una escena: llena su cuadro, con las esquinas redondeadas. */
    private View thumbView(String id) {
        final android.graphics.Bitmap bm = thumbFor(id);
        return new View(this) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            final RectF r = new RectF();
            final android.graphics.Path clip = new android.graphics.Path();
            @Override protected void onDraw(Canvas c) {
                float q = dp(Ui.R_BTN * 0.8f), h = dp(1);
                r.set(0, 0, getWidth(), getHeight());
                c.save();
                clip.reset();
                clip.addRoundRect(r, q, q, android.graphics.Path.Direction.CW);
                c.clipPath(clip);
                p.setStyle(Paint.Style.FILL);
                p.setColor(Ui.THUMB);
                c.drawRect(r, p);
                if (bm != null) { p.setColor(0xFFFFFFFF); c.drawBitmap(bm, null, r, p); }
                c.restore();
                r.inset(h / 2, h / 2);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(h);
                p.setColor(Ui.HAIR);
                c.drawRoundRect(r, q, q, p);
            }
        };
    }

    private View sceneCard(final Movie.Scene s, int cw) {
        boolean cur = s.id.equals(movie.cur);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(8), dp(8), dp(8), dp(10));
        c.setBackground(cardBg(cur));
        FrameLayout pic = new FrameLayout(this);
        pic.addView(thumbView(s.id), new FrameLayout.LayoutParams(-1, -1));
        TextView more = tag("⋯", SHADE);
        more.setTextSize(15);
        more.setPadding(0, 0, 0, 0);
        more.setContentDescription("Más opciones");
        more.setOnClickListener(v -> sceneMenu(s));
        pic.addView(more, corner(dp(30), dp(26), Gravity.TOP | Gravity.END));
        if (cur) pic.addView(tag("Editando", Ui.FILL), corner(-2, -2, Gravity.TOP | Gravity.START));
        if (!movie.order.contains(s.id)) pic.addView(tag("Fuera de la película", SHADE), corner(-2, -2, Gravity.BOTTOM | Gravity.START));
        pic.addView(tag(clock(s.durMs()), SHADE), corner(-2, -2, Gravity.BOTTOM | Gravity.END));
        c.addView(pic, new LinearLayout.LayoutParams(-1, (cw - dp(16)) * 9 / 16));
        TextView name = Ui.label(this, s.name, 14, Ui.INK);
        name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setPadding(dp(2), dp(8), dp(2), 0);
        c.addView(name);
        // el peso solo se nombra cuando importa
        final float ld = Movie.load(s.weight);
        TextView sub = Ui.label(this, s.frames + (s.frames == 1 ? " fotograma" : " fotogramas"), 12, Ui.INK3);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sub.setPadding(dp(2), dp(1), dp(2), 0);
        c.addView(sub);
        if (ld >= 0.5f) {
            TextView w = Ui.label(this, "Peso " + Math.round(ld * 100) + " %" + (ld >= 0.8f ? ": conviene dividirla" : ""), 12, Movie.loadColor(ld));
            w.setPadding(dp(2), dp(1), dp(2), 0);
            c.addView(w);
        }
        c.setOnClickListener(v -> { closeScenes(); if (!cur) { Ui.toast(this, "Abriendo \"" + s.name + "\"…"); sceneReq(sa("open", "id", s.id)); } });
        c.setOnLongClickListener(v -> { sceneMenu(s); return true; });
        return c;
    }

    private View plusCard(int cw) {
        TextView t = Ui.label(this, "＋  Nueva escena", 14, Ui.LINK);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0);
        g.setCornerRadius(dp(Ui.R_PANEL * 0.75f));
        g.setStroke(Math.max(1, dp(1.5f)), Ui.OFF, dp(6), dp(4));
        t.setBackground(g);
        t.setMinHeight((cw - dp(16)) * 9 / 16 + dp(62));
        t.setOnClickListener(v -> { closeScenes(); Ui.toast(this, "Escena nueva"); sceneReq(sa("new")); });
        return t;
    }

    private void sceneMenu(final Movie.Scene s) {
        final boolean in = movie.order.contains(s.id);
        String[] items = {"Editar", "Renombrar…", "Duplicar", in ? "Sacar de la película" : "Agregar a la película", "Borrar…"};
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle(s.name)
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0: closeScenes(); sceneReq(sa("open", "id", s.id)); break;
                        case 1: {
                            final EditText e = new EditText(this);
                            e.setText(s.name);
                            e.setSelectAllOnFocus(true);
                            new AlertDialog.Builder(this, Theme.dialog())
                                    .setTitle("Nombre de la escena").setView(e)
                                    .setNegativeButton("Cancelar", null)
                                    .setPositiveButton("Listo", (a, b) -> sceneReq(sa("rename", "id", s.id, "name", e.getText().toString())))
                                    .show();
                            break;
                        }
                        case 2: sceneReq(sa("dup", "id", s.id)); break;
                        case 3: {
                            ArrayList<String> o = new ArrayList<>(movie.order);
                            if (in) o.remove(s.id); else o.add(s.id);
                            sceneReq(sa("order", "ids", new org.json.JSONArray(o)));
                            break;
                        }
                        case 4:
                            new AlertDialog.Builder(this, Theme.dialog())
                                    .setTitle("¿Borrar \"" + s.name + "\"?")
                                    .setMessage("La escena se borra del proyecto (no se puede deshacer).")
                                    .setNegativeButton("Cancelar", null)
                                    .setPositiveButton("Borrar", (a, b) -> sceneReq(sa("del", "id", s.id))).show();
                            break;
                    }
                }).show();
    }

    private View orderChip(final int i) {
        final String id = movie.order.get(i);
        Movie.Scene s = movie.scene(id);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(6), dp(6), dp(6), dp(8));
        c.setBackground(cardBg(id.equals(movie.cur)));
        FrameLayout pic = new FrameLayout(this);
        pic.addView(thumbView(id), new FrameLayout.LayoutParams(-1, -1));
        pic.addView(tag(String.valueOf(i + 1), SHADE), corner(-2, -2, Gravity.TOP | Gravity.START));
        if (s != null) pic.addView(tag(clock(s.durMs()), SHADE), corner(-2, -2, Gravity.BOTTOM | Gravity.END));
        c.addView(pic, new LinearLayout.LayoutParams(-1, dp(70)));
        TextView t = Ui.label(this, s == null ? "?" : s.name, 12, Ui.INK);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(dp(2), dp(6), dp(2), 0);
        c.addView(t);
        c.setOnClickListener(v -> {
            String[] items = {"◀  Mover antes", "▶  Mover después", "Sacar de la película", "Editar esta escena"};
            new AlertDialog.Builder(this, Theme.dialog())
                    .setTitle(s == null ? "Escena" : s.name)
                    .setItems(items, (d, w) -> {
                        ArrayList<String> o = new ArrayList<>(movie.order);
                        switch (w) {
                            case 0: if (i > 0) { o.remove(i); o.add(i - 1, id); } break;
                            case 1: if (i < o.size() - 1) { o.remove(i); o.add(i + 1, id); } break;
                            case 2: o.remove(i); break;
                            case 3: closeScenes(); sceneReq(sa("open", "id", id)); return;
                        }
                        sceneReq(sa("order", "ids", new org.json.JSONArray(o)));
                    }).show();
        });
        return c;
    }

    /** Una pista de música: debajo, las escenas de la película; encima, sus trozos (se arrastran). */
    private View trackRow(final int ti) {
        final JSONObject tr = movie.tracks.optJSONObject(ti);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, dp(4), 0, dp(4));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = Ui.label(this, "♪  " + (tr == null ? "Música" : tr.optString("name", "Música")), 13, Ui.INK);
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView del = Ui.label(this, "Quitar", 12, Ui.DANGER);
        del.setPadding(dp(10), dp(4), dp(4), dp(4));
        del.setOnClickListener(v -> new AlertDialog.Builder(this, Theme.dialog())
                .setTitle("¿Quitar esta pista de música?")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Quitar", (d, w) -> sceneReq(sa("trackDel", "t", ti))).show());
        top.addView(del);
        r.addView(top);
        final long total = Math.max(1000, trackScale());
        View tv = new View(this) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            int drag = -1;
            float downX;
            long dragAt;
            boolean moved;

            JSONObject clip(int i) {
                org.json.JSONArray cs = tr == null ? null : tr.optJSONArray("clips");
                return cs == null ? null : cs.optJSONObject(i);
            }

            int count() { org.json.JSONArray cs = tr == null ? null : tr.optJSONArray("clips"); return cs == null ? 0 : cs.length(); }

            float x(long ms) { return ms * (float) getWidth() / total; }

            @Override protected void onDraw(Canvas c) {
                long[] st0 = movie.starts();
                p.setTextSize(dp(10));
                for (int i = 0; i < movie.order.size(); i++) { // las escenas, de fondo
                    p.setColor(i % 2 == 0 ? Ui.TRACK_A : Ui.TRACK_B);
                    c.drawRect(x(st0[i]), 0, x(st0[i + 1]), getHeight(), p);
                    Movie.Scene s = movie.scene(movie.order.get(i));
                    p.setColor(Ui.INK3);
                    if (s != null) c.drawText(s.name, x(st0[i]) + dp(3), getHeight() - dp(4), p);
                }
                for (int i = 0; i < count(); i++) {
                    JSONObject k = clip(i);
                    long at = i == drag ? dragAt : k.optLong("at");
                    float a = x(at), b2 = x(at + k.optLong("len"));
                    p.setColor(i == drag ? 0xFF1565C0 : Ui.BLUE);
                    c.drawRoundRect(a, dp(4), Math.max(a + dp(6), b2), getHeight() - dp(16), dp(5), dp(5), p);
                    p.setColor(0xFFFFFFFF);
                    c.drawText(k.optString("name", "Música") + "  " + Math.round(k.optDouble("v", 1) * 100) + " %", a + dp(5), dp(18), p);
                }
            }

            @Override public boolean onTouchEvent(MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: {
                        drag = -1;
                        for (int i = count() - 1; i >= 0; i--) {
                            JSONObject k = clip(i);
                            if (e.getX() >= x(k.optLong("at")) - dp(8) && e.getX() <= x(k.optLong("at") + k.optLong("len")) + dp(8)) { drag = i; break; }
                        }
                        if (drag < 0) return false;
                        downX = e.getX();
                        dragAt = clip(drag).optLong("at");
                        moved = false;
                        getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    case MotionEvent.ACTION_MOVE:
                        if (drag < 0) return false;
                        if (Math.abs(e.getX() - downX) > dp(6)) moved = true;
                        if (moved) {
                            long ms = clip(drag).optLong("at") + (long) ((e.getX() - downX) * total / getWidth());
                            dragAt = Math.max(0, Math.round(ms / 100.0) * 100);
                            invalidate();
                        }
                        return true;
                    case MotionEvent.ACTION_UP: {
                        int i = drag;
                        drag = -1;
                        if (i < 0) return false;
                        if (moved) sceneReq(sa("trackClip", "t", ti, "i", i, "at", dragAt));
                        else trackClipMenu(ti, i, clip(i));
                        invalidate();
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL: drag = -1; invalidate(); return true;
                }
                return false;
            }
        };
        r.addView(tv, new LinearLayout.LayoutParams(-1, dp(56)));
        return r;
    }

    /** Escala de las pistas: lo que dura la película o, si la música sigue después, hasta donde termina. */
    private long trackScale() {
        long t = movie.totalMs();
        for (int i = 0; i < movie.tracks.length(); i++) {
            org.json.JSONArray cs = movie.tracks.optJSONObject(i) == null ? null : movie.tracks.optJSONObject(i).optJSONArray("clips");
            for (int j = 0; cs != null && j < cs.length(); j++) {
                JSONObject k = cs.optJSONObject(j);
                if (k != null) t = Math.max(t, k.optLong("at") + k.optLong("len"));
            }
        }
        return t;
    }

    private void trackClipMenu(final int ti, final int i, final JSONObject k) {
        if (k == null) return;
        String[] items = {"Volumen…", "Empieza en… (segundos)", "Que empiece con la película"};
        new AlertDialog.Builder(this, Theme.dialog())
                .setTitle(k.optString("name", "Música"))
                .setItems(items, (d, w) -> {
                    if (w == 2) { sceneReq(sa("trackClip", "t", ti, "i", i, "at", 0)); return; }
                    final EditText e = new EditText(this);
                    e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
                    e.setText(w == 0 ? String.valueOf(Math.round(k.optDouble("v", 1) * 100))
                            : String.format(Locale.US, "%.1f", k.optLong("at") / 1000.0));
                    e.setSelectAllOnFocus(true);
                    new AlertDialog.Builder(this, Theme.dialog())
                            .setTitle(w == 0 ? "Volumen (0 a 200 %)" : "Empieza en el segundo…").setView(e)
                            .setNegativeButton("Cancelar", null)
                            .setPositiveButton("Listo", (a, b) -> {
                                double v;
                                try { v = Double.parseDouble(e.getText().toString().replace(',', '.')); } catch (Exception x) { return; }
                                if (w == 0) sceneReq(sa("trackClip", "t", ti, "i", i, "v", v / 100.0));
                                else sceneReq(sa("trackClip", "t", ti, "i", i, "at", Math.round(Math.max(0, v) * 1000)));
                            }).show();
                }).show();
    }

    /** El índice de la película para guardarlo en el .dmo, con la escena actual al día. */
    String movieForSave() {
        Movie m = Movie.from(movie.toJson());
        Movie.Scene cs = m.current();
        if (cs != null) { Movie.fill(cs, doc); cs.name = doc.scene; }
        return m.toJson().toString();
    }

    /** Música elegida para una pista nueva: empieza con la película. */
    private void addTrack(MDoc.Sound snd) {
        try {
            JSONObject c = new JSONObject();
            c.put("s", snd.id); c.put("ext", snd.ext); c.put("name", snd.name); c.put("dur", snd.dur);
            c.put("at", 0); c.put("in", 0); c.put("len", Math.max(1, snd.dur)); c.put("v", 1);
            sceneReq(sa("trackAdd", "c", c, "name", snd.name));
            Ui.toast(this, "Música agregada: " + snd.name);
        } catch (JSONException ignored) { }
    }

    // ---------------------------------------------------------------- ver la película (principal / solo)
    /*
     * Escena por escena, a pantalla completa en el principal: la que suena se dibuja; la siguiente se va abriendo
     * en otro hilo antes de que le toque. Nunca hay más de dos escenas en memoria (más la que se edita), salvo en el
     * PC si caben todas. El reloj y el sonido ESPERAN a que la escena esté abierta (antes seguían corriendo y, si
     * tardaba, se veía negro todo el rato); una que no se puede abrir se salta, diciendo cuál y por qué.
     */
    private boolean movieMode, mPaused;
    private Movie playMovie;
    private long[] mStarts;
    private final java.util.HashMap<String, MDoc> mDocs = new java.util.HashMap<>();
    private final java.util.HashSet<String> mLoading = new java.util.HashSet<>();
    /** Escenas que no se pudieron abrir en esta reproducción. */
    private final java.util.HashSet<String> mBad = new java.util.HashSet<>();
    private Sounds.Plan mPlan;
    /** Comienzo del reloj (ns); mHold >= 0: detenido en ese ms. mRun: número de esta reproducción. */
    private long mT0, mHold = -1;
    private int mIdx = -1, mRun;

    private void playMovie() {
        if (movie.order.isEmpty()) { Ui.toast(this, "La película no tiene escenas"); return; }
        withScenes(new ArrayList<>(movie.order), false, () -> {
            if (previewLayer == null) return;
            closeScenes();
            if (playing) stopPlay(true);
            playMovie = Movie.from(movie.toJson());
            Movie.Scene cs = playMovie.current();
            if (cs != null) Movie.fill(cs, doc);
            mStarts = playMovie.starts();
            mDocs.clear(); mLoading.clear(); mBad.clear();
            mIdx = -1;
            mPaused = false;
            final int run = ++mRun;
            movieMode = true;
            previewLayer.setVisibility(View.VISIBLE);
            previewBar.setVisibility(View.VISIBLE);
            previewLayer.bringToFront();
            final Movie pm = playMovie;
            final Sounds.Plan plan = mPlan = Movie.plan(this, pm, false);
            movieHold(0); // parte cuando la primera escena está abierta
            mFrameMs = 0;
            Choreographer.getInstance().postFrameCallback(movieTick);
            // los sonidos que aún no estaban cargados: se cargan y la música sigue desde donde va
            new Thread(() -> {
                Sounds.Plan full = Movie.plan(this, pm, true);
                ui.post(() -> {
                    if (!movieMode || run != mRun || full.pcm.size() <= plan.pcm.size()) return;
                    mPlan = full;
                    if (mHold < 0) movieRun(movieMs());
                });
            }, "dm-pelicula-sonido").start();
            refreshPreviewBar();
        });
    }

    private long movieMs() {
        if (mHold >= 0) return mHold;
        long a = audio.positionMs();
        return a >= 0 ? a : (System.nanoTime() - mT0) / 1_000_000L;
    }

    private void movieRun(long ms) {
        mHold = -1;
        mT0 = System.nanoTime() - ms * 1_000_000L;
        audio.start(mPlan, ms, 0);
    }

    private void movieHold(long ms) {
        audio.stop();
        mHold = ms;
    }

    private void pauseMovie() {
        mPaused = !mPaused;
        if (mPaused) movieHold(movieMs()); // al seguir, el reloj parte solo (movieTick)
        refreshPreviewBar();
    }

    private void loadMovieScene(int i) {
        if (playMovie == null || i < 0 || i >= playMovie.order.size()) return;
        final String id = playMovie.order.get(i);
        if (id.equals(playMovie.cur) || mDocs.containsKey(id) || mBad.contains(id) || !mLoading.add(id)) return;
        final File f = sceneSrcFile(id);
        final int run = mRun;
        new Thread(() -> {
            MDoc d = new MDoc();
            String why = null;
            try { disk.submit(() -> { }).get(); } catch (Exception ignored) { } // lo que se está guardando, primero
            if (!f.isFile()) why = "no está su archivo";
            else try (java.io.Reader r = new java.io.InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) { d.loadStream(r); }
            catch (OutOfMemoryError e) { why = "no alcanza la memoria"; }
            catch (Throwable e) { why = "su archivo está dañado"; }
            final MDoc dd = d;
            final String bad = why;
            ui.post(() -> {
                if (!movieMode || run != mRun) return;
                mLoading.remove(id);
                if (bad != null) { movieBad(id, bad); return; }
                mDocs.put(id, dd);
                for (MDoc.Image im : dd.images) Images.get(dd, im.id);
                previewView.invalidate();
            });
        }, "dm-pelicula-escena").start();
    }

    private void movieBad(String id, String why) {
        if (!movieMode || !mBad.add(id)) return;
        Movie.Scene s = playMovie.scene(id);
        Ui.toast(this, "La escena \"" + (s == null ? "?" : s.name) + "\" no se puede ver: " + why);
    }

    private final Choreographer.FrameCallback movieTick = new Choreographer.FrameCallback() {
        @Override public void doFrame(long now) {
            if (!movieMode) return;
            long ms = movieMs();
            final int n = playMovie.order.size();
            if (!mPaused && ms >= mStarts[n]) {
                if (!loop) { stopMovie(); return; }
                movieHold(ms = 0);
            }
            int i = movieIndex(ms);
            if (mBad.contains(playMovie.order.get(i))) { // se salta a la próxima que sí se puede ver
                int k = i, seen = 0;
                while (seen < n && mBad.contains(playMovie.order.get(k))) { k = (k + 1) % n; seen++; }
                if (seen == n) {
                    stopMovie();
                    new AlertDialog.Builder(MotionActivity.this, Theme.dialog()).setTitle("No se puede ver la película")
                            .setMessage("No se pudo abrir ninguna de sus escenas: sus archivos faltan o están dañados. Si tienes otra copia del proyecto, ábrela.")
                            .setPositiveButton("OK", null).show();
                    return;
                }
                if (k < i && !loop) { stopMovie(); return; }
                i = k;
                movieHold(ms = mStarts[i]);
            }
            if (i != mIdx) { // cambió de escena: suelta las que ya pasaron y abre la siguiente
                mIdx = i;
                int next = i + 1 < n ? i + 1 : 0;
                long all = 0;
                for (Movie.Scene s : playMovie.scenes) all += s.weight;
                if (!desk || all > Movie.budget()) // en el PC, si caben, quedan todas abiertas
                    mDocs.keySet().retainAll(java.util.Arrays.asList(playMovie.order.get(i), playMovie.order.get(next)));
                loadMovieScene(i);
                loadMovieScene(next);
            }
            String id = playMovie.order.get(i);
            boolean ready = id.equals(playMovie.cur) || mDocs.containsKey(id);
            if (!ready) { loadMovieScene(i); if (mHold < 0) movieHold(ms); }
            else if (!mPaused && mHold >= 0) movieRun(ms);
            mFrameMs = ms;
            previewView.invalidate();
            refreshPreviewBar();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private int movieIndex(long ms) {
        int i = 0;
        while (i + 1 < playMovie.order.size() && ms >= mStarts[i + 1]) i++;
        return i;
    }

    /** Dibuja el cuadro de la película que toca (o "abriendo…" si la escena aún no termina de abrirse). */
    /** La hora de la película en el último cuadro del reloj: cada dibujo de ese cuadro muestra lo mismo. */
    private long mFrameMs;

    private boolean drawMovieFrame(Canvas c, RectF box, Paint stageP) {
        if (!movieMode || playMovie == null) return false;
        long ms = mFrameMs;
        int i = movieIndex(ms);
        String id = playMovie.order.get(i);
        MDoc d = id.equals(playMovie.cur) ? doc : mDocs.get(id);
        if (d == null) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xFFFFFFFF);
            p.setTextSize(dp(16));
            p.setTextAlign(Paint.Align.CENTER);
            Movie.Scene w = playMovie.scene(id);
            c.drawText("Abriendo \"" + (w == null ? "la escena" : w.name) + "\"…", box.centerX(), box.centerY(), p);
            return true;
        }
        Movie.Scene s = playMovie.scene(id);
        int fps = s == null ? d.fps : s.fps;
        int f = (int) ((ms - mStarts[i]) * fps / 1000);
        try { Render.fitted(c, d, Math.max(0, Math.min(f, d.length() - 1)), box, stageP); }
        catch (RuntimeException e) { ui.post(() -> movieBad(id, "no se pudo dibujar (" + e + ")")); }
        return true;
    }

    private void stopMovie() {
        if (!movieMode) return;
        movieMode = false;
        audio.stop();
        Choreographer.getInstance().removeFrameCallback(movieTick);
        mHold = -1;
        mDocs.clear();
        playMovie = null;
        previewLayer.setVisibility(View.GONE);
        hideBars();
        refreshAll();
    }

    // ---------------------------------------------------------------- abrir un .dmo con escenas
    /** Lo abierto desde un archivo: la película entera (sus escenas ya quedaron en una carpeta aparte). */
    void loadOpened(Files.Opened o) {
        if (unsaved() && hasContent()) Notice.flash("Lo que tenías abierto quedó en " + where("Archivo", "Recuperar trabajo sin guardar"));
        saveFileNow(true); // los últimos cambios, a su archivo
        Files.backupNow(this, "abrir"); // lo que estaba abierto no se pierde (Recuperar trabajo)
        JSONObject idx = o.movie;
        if (idx == null) { // archivo de antes (una sola escena)
            try {
                JSONObject sc = new JSONObject().put("id", "e1").put("name", o.doc.scene == null ? "Escena 1" : o.doc.scene);
                idx = new JSONObject().put("cur", "e1").put("seq", 2).put("scenes", new org.json.JSONArray().put(sc))
                        .put("order", new org.json.JSONArray().put("e1"));
            } catch (JSONException e) { return; }
        }
        Movie m = Movie.from(idx);
        if (m.current() != null) o.doc.scene = m.current().name;
        if (isSolo()) {
            File[] fs = o.dir == null ? null : o.dir.listFiles();
            File[] old = Movie.dir(this).listFiles();
            if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
                f.delete();
            if (fs != null) for (File f : fs) //noinspection ResultOfMethodCallIgnored
                Files.replace(f, new File(Movie.dir(this), f.getName()));
            adoptOwner(m.toJson());
            loadDoc(o.doc);
            return;
        }
        // principal: las escenas viajan al extendido, después la película y por último la escena actual
        java.util.List<FileXfer.Item> items = new ArrayList<>();
        File[] fs = o.dir == null ? null : o.dir.listFiles();
        if (fs != null) for (File f : fs) {
            String nm = f.getName();
            if (nm.endsWith(".json")) items.add(new FileXfer.Item(f, "put", nm.substring(0, nm.length() - 5), 0));
            else if (nm.endsWith(".jpg")) items.add(new FileXfer.Item(f, "putThumb", nm.substring(0, nm.length() - 4), 0));
        }
        final JSONObject index = m.toJson();
        final MDoc cur = o.doc;
        if (!items.isEmpty()) Ui.toast(this, "Pasando " + items.size() + " archivos de escenas al extendido…");
        FileXfer.sendAll(items, () -> {
            send("moScene", "a", sa("adopt", "movie", index));
            loadDoc(cur.toJson());
        });
    }

    // ================================================================ guardar
    /*
     * Cada cambio queda grabado sin frenar el dibujo:
     *  - Diario (en el teléfono dueño del documento: extendido o modo solo): cada orden aplicada se agrega como una
     *    línea a diario.jsonl desde un hilo aparte (una orden es chica: escribirla no se nota).
     *  - Foto completa (actual.json): solo de vez en cuando (cada 400 órdenes, al deshacer, al abrir o al irse a
     *    segundo plano) y cuando no se está dibujando (2,5 s quieto); al tomarla, el diario se vacía.
     *  - Al abrir: foto + se repiten las órdenes del diario → queda como estaba aunque la app se haya caído.
     *  - En el principal (o modo solo), si el documento ya tiene archivo .dmo, se guarda solo en él unos segundos
     *    después del último cambio y al salir de la app (el archivo se escribe en otro hilo).
     */
    private final java.util.concurrent.ExecutorService disk = java.util.concurrent.Executors.newSingleThreadExecutor();
    private java.io.Writer journalW; // solo se usa en el hilo de disco
    private int journalWGen = -1;     // (ídem)
    /** Número de la foto actual: su diario es diario-N.jsonl. Así, si la app cae entre la foto y el borrado del
     *  diario anterior, al abrir no se repiten órdenes que ya estaban en la foto. */
    private int jgen;
    private int journalN;
    private long lastOpAt;

    /** La foto de recuperación es el archivo de la escena que se edita. */
    private File autosaveFile() { return Movie.sceneFile(this, movie.cur); }

    private File journalFile(int g) { return new File(getFilesDir(), "diario-" + g + ".jsonl"); }

    /** Graba una orden recién aplicada. */
    private void journal(JSONObject o) {
        if (isView()) return;
        String op = o.optString("op");
        lastOpAt = android.os.SystemClock.uptimeMillis();
        if ("load".equals(op)) { journalN++; snapshot(false); return; } // ya, antes de que se sume algo al diario viejo
        if ("new".equals(op)) { journalN++; return; } // newMovieOwner toma la foto, cuando la escena ya tiene nombre
        final String line = o.toString();
        final int g = jgen;
        journalN++;
        disk.execute(() -> {
            try {
                if (journalW == null || journalWGen != g) {
                    if (journalW != null) try { journalW.close(); } catch (Exception ignored) { }
                    journalW = new java.io.BufferedWriter(new java.io.OutputStreamWriter(
                            new FileOutputStream(journalFile(g), true), StandardCharsets.UTF_8));
                    journalWGen = g;
                }
                journalW.write(line);
                journalW.write('\n');
                journalW.flush();
            } catch (Exception ignored) { }
        });
        if (journalN >= 400 || "undo".equals(op) || "redo".equals(op)) { ui.removeCallbacks(snapR); ui.postDelayed(snapR, 2500); }
        else if (desk && journalN == 1) ui.postDelayed(snapR, snapMs < 300 ? 5000 : 60000); // en el PC, seguido (menos si pesa mucho)
    }

    /** Foto completa cuando no se está dibujando (si se sigue dibujando, espera; con muchísimas órdenes, igual). */
    private final Runnable snapR = new Runnable() {
        @Override public void run() {
            if (journalN == 0) return;
            long quiet = android.os.SystemClock.uptimeMillis() - lastOpAt;
            if (quiet < 2000 && journalN < 3000) { ui.postDelayed(this, 1500); return; }
            snapshot(false);
        }
    };

    private void snapshot(boolean wait) {
        ui.removeCallbacks(snapR);
        if (isView() || journalN == 0) return;
        final int ng = ++jgen;
        final DocIO.Capture cap;
        try { cap = DocIO.capture(doc, new JSONObject().put("_jgen", ng)); } catch (JSONException e) { return; }
        journalN = 0;
        // la ficha de la escena (largo, peso, sonidos) y el índice de la película, al día
        final File target = autosaveFile();
        Movie.Scene cs = movie.current();
        if (cs != null) { Movie.fill(cs, doc); cs.name = doc.scene; cs.rev++; warnIfHeavy(cs); }
        final String index = movie.toJson().toString();
        sendProj();
        if (desk) Notice.begin("auto", "Guardando copia automática…");
        java.util.concurrent.Future<?> f = disk.submit(() -> {
            long t0 = android.os.SystemClock.uptimeMillis();
            final boolean ok = writeAutosave(cap, target);
            snapMs = android.os.SystemClock.uptimeMillis() - t0;
            if (desk) ui.post(() -> {
                if (ok) autoAt = new java.text.SimpleDateFormat("HH:mm", Locale.US).format(new java.util.Date());
                Notice.problem("auto", ok ? null : "No se pudo guardar la copia automática (¿disco lleno?)");
                Notice.end("auto", null);
            });
            Movie.saveIndex(this, index);
            if (!ok) return; // la foto no quedó: los diarios son lo único que hay, no se borran
            if (journalW != null && journalWGen < ng) {
                try { journalW.close(); } catch (Exception ignored) { }
                journalW = null; journalWGen = -1;
            }
            for (int g : journalGens()) if (g < ng) { //noinspection ResultOfMethodCallIgnored
                journalFile(g).delete(); }
        });
        if (wait) try { f.get(3, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) { }
    }

    /** Escribe la foto de corrido (en el hilo de disco): nunca arma el documento entero como texto. */
    private boolean writeAutosave(DocIO.Capture cap, File target) {
        try {
            File tmp = new File(target.getPath() + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp);
                 java.io.Writer w = new java.io.BufferedWriter(new java.io.OutputStreamWriter(o, StandardCharsets.UTF_8), 1 << 16)) {
                cap.writeTo(w);
                w.flush();
                o.getFD().sync(); // en el disco de verdad antes de reemplazar (corte de luz)
            }
            return Files.replace(tmp, target);
        } catch (Throwable e) { return false; }
    }

    /** Cuánto tardó la última foto en escribirse (ms). */
    private volatile long snapMs;

    /**
     * Fotos que quedaron escritas enteras pero sin reemplazar a la anterior (en Windows, las versiones de antes no
     * lograban reemplazar un archivo que ya existía): si son más nuevas, pasan a ser la buena. Se corre al abrir.
     */
    private void adoptPendingSnapshots() {
        File idx = Movie.indexFile(this), it = new File(idx.getPath() + ".tmp");
        if (it.isFile()) {
            try { if (new JSONObject(readText(it)).optJSONArray("scenes") != null) Files.replace(it, idx); } catch (Throwable ignored) { }
        }
        File[] fs = Movie.dir(this).listFiles((d, n) -> n.endsWith(".json.tmp"));
        if (fs != null) for (File t : fs) {
            File f = new File(t.getPath().substring(0, t.getPath().length() - 4));
            int nt = snapGen(t);
            if (nt >= 0 && nt > snapGen(f)) Files.replace(t, f);
        }
    }

    /** Número de la foto que hay en f, o -1 si no está o no está entera. */
    private static int snapGen(File f) {
        if (!f.isFile()) return -1;
        try (java.io.Reader r = new java.io.InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            return new MDoc().loadStream(r).optInt("_jgen", 0);
        } catch (Throwable e) { return -1; }
    }

    private static String readText(File f) throws java.io.IOException {
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    /** Al salir: espera a que termine de escribirse lo que está en la fila del disco. */
    void awaitDisk(long ms) {
        try { disk.submit(() -> { }).get(ms, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (Exception ignored) { }
    }

    /** Números de los diarios que hay en la carpeta, de menor a mayor. */
    private java.util.List<Integer> journalGens() {
        java.util.ArrayList<Integer> l = new java.util.ArrayList<>();
        String[] names = getFilesDir().list();
        if (names != null) for (String nm : names) {
            if (!nm.startsWith("diario-") || !nm.endsWith(".jsonl")) continue;
            try { l.add(Integer.parseInt(nm.substring(7, nm.length() - 6))); } catch (NumberFormatException ignored) { }
        }
        java.util.Collections.sort(l);
        return l;
    }

    private void loadAutosave() {
        File f = autosaveFile();
        int g0 = 0;
        if (f.exists()) try (java.io.Reader in = new java.io.InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            g0 = doc.loadStream(in).optInt("_jgen", 0); // de corrido: un documento enorme no llena la memoria
        } catch (Throwable ignored) { }
        jgen = g0;
        // lo que se hizo después de la última foto (también si la app se cayó), en orden
        int replayed = 0;
        for (int g : journalGens()) {
            if (g < g0) { //noinspection ResultOfMethodCallIgnored
                journalFile(g).delete(); continue; } // ya estaba en la foto
            jgen = Math.max(jgen, g);
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                    new FileInputStream(journalFile(g)), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    try { if (doc.apply(new JSONObject(line))) replayed++; }
                    catch (OutOfMemoryError e) { break; } // mejor abrir con algo menos que no abrir
                    catch (Exception ignored) { } // línea a medias
                }
            } catch (Exception ignored) { }
        }
        //noinspection ResultOfMethodCallIgnored
        new File(getFilesDir(), "diario.jsonl").delete();
        if (replayed > 0) { journalN = replayed; snapshot(false); }
    }

    // ---- guardado automático en el archivo .dmo (principal o modo solo)
    private boolean fileDirty;
    private long fileSeq;

    long fileSeq() { return fileSeq; }

    boolean autoFile() { return prefs.getBoolean("autoFile", true); }

    private void markFileDirty() {
        if (isEdit()) return;
        setFileDirty(true);
        fileSeq++;
        ui.removeCallbacks(fileR);
        if (autoFile() && prefs.getString("docUri", null) != null) ui.postDelayed(fileR, 6000);
    }

    /** Se recuerda entre sesiones: al volver a abrir se sabe si faltaba pasar algo al archivo. */
    private void setFileDirty(boolean d) {
        if (fileDirty == d) return;
        fileDirty = d;
        prefs.edit().putBoolean("fileDirty", d).apply();
    }

    private final Runnable fileR = () -> saveFileNow(false);
    /** Se eligió cerrar sin guardar: no se toca el archivo. */
    private boolean skipFileSave;

    private boolean fileSaving;

    private void saveFileNow(boolean leaving) {
        ui.removeCallbacks(fileR);
        if (skipFileSave || !fileDirty || !autoFile() || prefs.getString("docUri", null) == null) return;
        if (!leaving && (playing || fileSaving)) { ui.postDelayed(fileR, 3000); return; }
        final long seq = fileSeq;
        fileSaving = true;
        Files.autoWrite(this, ok -> {
            fileSaving = false;
            if (ok && seq == fileSeq) { setFileDirty(false); refreshDocLabel(); }
            else if (!ok) ui.postDelayed(fileR, 30000); // quizás el archivo se movió: se reintenta más tarde
        });
    }

    /** Lo llama Files al guardar a mano. */
    void savedToFile() { setFileDirty(false); ui.removeCallbacks(fileR); refreshDocLabel(); }

    private void refreshDocLabel() {
        if (docLabel == null) return;
        MDoc.Symbol Y = st.inSymbol() ? doc.symbol(st.sym) : null;
        String file = prefs.getString("docName", null);
        String mark = file == null ? "" : fileDirty ? "  •" : "  ✓";
        StringBuilder trail = new StringBuilder();
        if (Y != null) for (State.Level v : st.chain()) { MDoc.Symbol Z = doc.symbol(v.sym); trail.append("  ›  ◈ ").append(Z == null ? "?" : Z.name); }
        docLabel.setText(Y != null ? "🎬 " + doc.scene + trail + "   ↩"
                : "🎬 " + doc.scene + " ▾  ·  " + (file == null ? "Sin guardar" : file) + mark);
        if (noticeBar != null) noticeBar.refresh();
    }

    private void saveState() {
        prefs.edit().putInt("tool", st.tool).putInt("sc", st.stroke).putInt("fc", st.fill)
                .putFloat("sw", st.width).putBoolean("onion", st.onion).apply();
    }

    private void restoreState() {
        st.tool = prefs.getInt("tool", st.tool);
        st.stroke = prefs.getInt("sc", st.stroke);
        st.fill = prefs.getInt("fc", st.fill);
        float sw = prefs.getFloat("sw", st.width);
        if (sw > 0) st.width = sw; // una versión anterior podía dejar guardado 0
        st.onion = prefs.getBoolean("onion", false);
        st.tol = prefs.getInt("fillTol", 40);
        st.gap = prefs.getInt("fillGap", 2);
        st.fillAll = prefs.getBoolean("fillAll", false);
        st.brushMode = prefs.getInt("brushMode", 0);
        st.eraseMode = prefs.getInt("eraseMode", 0);
        st.penJoin = prefs.getBoolean("penJoin", false);
        st.penStyle = prefs.getBoolean("penStyle", false);
    }

    // ================================================================ piezas pequeñas
    /** Muestra de color de trazo o relleno; con borde naranja la que está activa. */
    final class Swatch extends View {
        final int iconTool;
        int color;
        boolean target;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF r = new RectF();

        Swatch(Context c, int iconTool) { super(c); this.iconTool = iconTool; }

        void set(int c, boolean t) { color = c; target = t; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            float pad = dp(3);
            r.set(pad, pad, getWidth() - pad, getHeight() - pad);
            drawColorCell(c, r, color, p, dp(8));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(target ? dp(3) : dp(1));
            p.setColor(target ? Ui.ORANGE : Ui.OFF);
            c.drawRoundRect(r, dp(8), dp(8), p);
            // ícono pequeño en la esquina
            float s = dp(16);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.GLASS);
            c.drawCircle(getWidth() - s / 2 - dp(2), getHeight() - s / 2 - dp(2), s / 2 + dp(1), p);
            c.save();
            c.translate(getWidth() - s - dp(2), getHeight() - s - dp(2));
            c.scale(s / 24f, s / 24f);
            Ui.icon(c, iconTool, Ui.INK, p);
            c.restore();
        }
    }

    static void drawColorCell(Canvas c, RectF r, int color, Paint p, float radius) {
        p.setStyle(Paint.Style.FILL);
        if (color == 0) {
            p.setColor(0xFFFFFFFF);
            c.drawRoundRect(r, radius, radius, p);
            p.setColor(Ui.RED);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2, r.width() / 14));
            c.drawLine(r.left + r.width() * 0.2f, r.bottom - r.height() * 0.2f,
                    r.right - r.width() * 0.2f, r.top + r.height() * 0.2f, p);
        } else {
            p.setColor(color);
            c.drawRoundRect(r, radius, radius, p);
        }
    }

    /** Colores rápidos: se aplican al trazo o al relleno, según cuál esté activo. */
    /** Colores rápidos: tocar = usar; mantener = editar (o quitar de Mis colores); casilla "+" = color nuevo. */
    final class Palette extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF r = new RectF();
        int downI = -1;
        boolean longDone;
        final Runnable longPress = () -> { longDone = true; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); cellMenu(downI); };

        Palette(Context c) { super(c); }

        @Override protected void onDraw(Canvas c) {
            int[] cols = paletteCols();
            float cw = getWidth() / 7f, ch = getHeight() / 3f;
            for (int i = 0; i < cols.length; i++) {
                r.set((i % 7) * cw + dp(2), (i / 7) * ch + dp(2), (i % 7 + 1) * cw - dp(2), (i / 7 + 1) * ch - dp(2));
                if (cols[i] == EMPTY) { // casilla libre de Mis colores
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(dp(1));
                    p.setColor(Ui.LINE);
                    p.setPathEffect(new android.graphics.DashPathEffect(new float[]{dp(3), dp(3)}, 0));
                    c.drawRoundRect(r, dp(5), dp(5), p);
                    p.setPathEffect(null);
                    p.setStyle(Paint.Style.FILL);
                    p.setTextSize(dp(14));
                    p.setColor(Ui.INK3);
                    c.drawText("+", r.centerX() - p.measureText("+") / 2, r.centerY() + dp(5), p);
                    continue;
                }
                drawColorCell(c, r, cols[i], p, dp(5));
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(1));
                p.setColor(Ui.EDGE);
                c.drawRoundRect(r, dp(5), dp(5), p);
            }
            p.setStyle(Paint.Style.FILL);
        }

        private int cellAt(float x, float y) {
            int i = (int) (y / (getHeight() / 3f)) * 7 + (int) (x / (getWidth() / 7f));
            return i >= 0 && i < DEFAULT_COLS.length ? i : -1;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downI = cellAt(e.getX(), e.getY());
                    longDone = false;
                    postDelayed(longPress, 450);
                    return true;
                case MotionEvent.ACTION_UP:
                    removeCallbacks(longPress);
                    if (!longDone && downI >= 0 && downI == cellAt(e.getX(), e.getY())) {
                        int c = paletteCols()[downI];
                        if (c == EMPTY) editCell(downI); else setColor(targetFill, c);
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(longPress);
                    return true;
            }
            return true;
        }

        private void cellMenu(final int i) {
            if (i < 0) return;
            final int[] cols = paletteCols();
            if (cols[i] == EMPTY) { editCell(i); return; }
            final boolean mine = i >= 14;
            new AlertDialog.Builder(MotionActivity.this, Theme.dialog())
                    .setItems(new String[]{"Editar este color", mine ? "Quitar de Mis colores" : "Volver al color original"}, (d, w) -> {
                        if (w == 0) editCell(i);
                        else { cols[i] = DEFAULT_COLS[i]; savePalette(cols); }
                    }).show();
        }

        /** Abre el mezclador para esta casilla; al aceptar se guarda ahí y se usa. */
        private void editCell(final int i) {
            int[] cols = paletteCols();
            int start = cols[i] == EMPTY ? (targetFill ? st.fill : st.stroke) : cols[i];
            openMixer(start, i >= 14 ? "Mis colores" : "Editar color", c -> {
                int[] cc = paletteCols();
                cc[i] = c;
                savePalette(cc);
                setColor(targetFill, c);
            }, null);
        }
    }

    /** Editor de la curva de aceleración: Bézier de (0,0) a (1,1) con dos puntos de control. */
    final class CurveView extends View {
        final float[] c = MDoc.LINEAR.clone();
        boolean on;
        int drag = -1;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final android.graphics.Path path = new android.graphics.Path();

        CurveView(Context ctx) { super(ctx); }

        void set(float[] e, boolean enabled) {
            if (drag >= 0) return;
            System.arraycopy(e, 0, c, 0, 4);
            on = enabled;
            invalidate();
        }

        private float pad() { return dp(12); }
        private float X(float v) { return pad() + v * (getWidth() - 2 * pad()); }
        private float Y(float v) { return getHeight() - pad() - (v + 0.25f) / 1.5f * (getHeight() - 2 * pad()); }
        private float vx(float x) { return (x - pad()) / (getWidth() - 2 * pad()); }
        private float vy(float y) { return (getHeight() - pad() - y) / (getHeight() - 2 * pad()) * 1.5f - 0.25f; }

        private float bz(float p1, float p2, float u) { float v = 1 - u; return 3 * v * v * u * p1 + 3 * v * u * u * p2 + u * u * u; }

        @Override protected void onDraw(Canvas cv) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.FIELD);
            cv.drawRoundRect(new RectF(0, 0, getWidth(), getHeight()), dp(8), dp(8), p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(1));
            p.setColor(Ui.FIELD_LINE);
            cv.drawRect(X(0), Y(1), X(1), Y(0), p);
            path.reset();
            for (int i = 0; i <= 48; i++) {
                float u = i / 48f, x = X(bz(c[0], c[2], u)), y = Y(bz(c[1], c[3], u));
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            int ink = on ? Ui.PURPLE : Ui.FIELD_LINE;
            p.setColor(ink);
            p.setStrokeWidth(dp(2.5f));
            cv.drawPath(path, p);
            p.setStrokeWidth(dp(1.2f));
            p.setColor(on ? Ui.OFF : Ui.FIELD_LINE);
            cv.drawLine(X(0), Y(0), X(c[0]), Y(c[1]), p);
            cv.drawLine(X(1), Y(1), X(c[2]), Y(c[3]), p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(on ? Ui.ORANGE : Ui.FIELD_LINE);
            cv.drawCircle(X(c[0]), Y(c[1]), dp(7), p);
            cv.drawCircle(X(c[2]), Y(c[3]), dp(7), p);
            if (!on) {
                p.setColor(Ui.OFF);
                p.setTextSize(dp(11));
                String t = "Sin interpolación";
                cv.drawText(t, getWidth() / 2f - p.measureText(t) / 2, getHeight() / 2f, p);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!on) return false;
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    float d0 = (float) Math.hypot(x - X(c[0]), y - Y(c[1])), d1 = (float) Math.hypot(x - X(c[2]), y - Y(c[3]));
                    drag = Math.min(d0, d1) < dp(30) ? (d0 <= d1 ? 0 : 1) : -1;
                    if (drag >= 0) getParent().requestDisallowInterceptTouchEvent(true);
                    return drag >= 0;
                }
                case MotionEvent.ACTION_MOVE:
                    if (drag < 0) return false;
                    c[drag * 2] = Math.max(0, Math.min(1, vx(x)));
                    c[drag * 2 + 1] = Math.max(-0.25f, Math.min(1.25f, vy(y)));
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (drag >= 0) { drag = -1; setEase(c.clone()); }
                    return true;
            }
            return true;
        }
    }

    /** Cuadrícula de 216 colores (como el panel de muestras clásico) más una fila de grises. */
    static final class ColorGrid extends View {
        interface Pick { void pick(int color); }
        final Pick pick;
        final Paint p = new Paint();

        ColorGrid(Context c, Pick pick) { super(c); this.pick = pick; }

        static int colorAt(int col, int row) {
            if (row == 12) { int v = Math.round(col * 255f / 17f); return 0xFF000000 | (v << 16) | (v << 8) | v; }
            int r = (row / 6) * 3 + col / 6, g = row % 6, b = col % 6;
            return 0xFF000000 | (r * 51 << 16) | (g * 51 << 8) | (b * 51);
        }

        @Override protected void onDraw(Canvas c) {
            float cw = getWidth() / 18f, ch = getHeight() / 13f;
            for (int row = 0; row < 13; row++)
                for (int col = 0; col < 18; col++) {
                    p.setColor(colorAt(col, row));
                    c.drawRect(col * cw, row * ch + (row == 12 ? ch * 0.15f : 0), (col + 1) * cw - 1, (row + 1) * ch - 1, p);
                }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                int col = (int) (e.getX() / (getWidth() / 18f)), row = (int) (e.getY() / (getHeight() / 13f));
                if (col >= 0 && col < 18 && row >= 0 && row < 13) pick.pick(colorAt(col, row));
            }
            return true;
        }
    }
}
