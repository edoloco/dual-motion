package android.app;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;

import java.awt.Dimension;
import java.awt.KeyboardFocusManager;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/**
 * Actividad de escritorio: una ventana (JFrame) con el árbol de vistas, el ciclo de vida de Android (crear,
 * empezar, pausar, detener, destruir), el teclado, los permisos (siempre concedidos) y los selectores de archivo.
 */
public class Activity extends Context {
    public static final int RESULT_OK = -1, RESULT_CANCELED = 0, RESULT_FIRST_USER = 1;

    private JFrame frame;
    private Decor decor;
    private Window window;
    private Intent intent = new Intent();
    private boolean finishing, destroyed, stopped;
    /** Qué hacer al terminar (el lanzador cierra el programa). */
    public static volatile Runnable onFinished;
    /** Abre selectores de archivo y otros "intents" (lo pone el escritorio). */
    public static volatile IntentHandler intents;
    public interface IntentHandler {
        void startActivity(Activity a, Intent i);
        void startActivityForResult(Activity a, Intent i, int code);
    }

    public Activity() { super(); }

    /** La raíz: un FrameLayout que rehace la disposición cuando algo cambia. */
    static final class Decor extends FrameLayout implements View.RootHost {
        private boolean pending;
        Decor(Context c) { super(c); setRootHost(this); }
        @Override public void scheduleLayout() {
            if (pending) return;
            pending = true;
            SwingUtilities.invokeLater(this::layoutNow);
        }
        void layoutNow() {
            pending = false;
            int w = component().getWidth(), h = component().getHeight();
            if (w <= 0 || h <= 0) return;
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            dm.widthPixels = w; // "el ancho de la pantalla" para la app = el de la ventana
            dm.heightPixels = h;
            measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            layout(0, 0, w, h);
            component().repaint();
        }
    }

    /** Escritorio: crea la ventana y corre onCreate → onStart → onResume. */
    public void deskLaunch(String title, Intent i, Bundle saved, Dimension size) {
        if (i != null) intent = i;
        frame = new JFrame(title);
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        decor = new Decor(this);
        window = new Window(decor);
        frame.setContentPane(decor.component());
        decor.component().addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) { decor.layoutNow(); }
        });
        frame.setSize(size);
        frame.setLocationRelativeTo(null);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { requestClose(); }
            @Override public void windowIconified(WindowEvent e) { if (!stopped) { stopped = true; onPause(); onStop(); } }
            @Override public void windowDeiconified(WindowEvent e) { if (stopped) { stopped = false; onStart(); onResume(); } }
            @Override public void windowActivated(WindowEvent e) { onWindowFocusChanged(true); }
            @Override public void windowDeactivated(WindowEvent e) { onWindowFocusChanged(false); }
        });
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(e -> {
            if (frame == null || !frame.isActive()) return false;
            if (e.getID() != java.awt.event.KeyEvent.KEY_PRESSED && e.getID() != java.awt.event.KeyEvent.KEY_RELEASED) return false;
            int code = KeyEvent.fromAwt(e.getKeyCode());
            // con un menú abierto, las flechas, Enter y Esc son del menú; las teclas F lo cierran y actúan (F10 es la
            // que abre y cierra los menús en Windows)
            if (javax.swing.MenuSelectionManager.defaultManager().getSelectedPath().length > 0) {
                if (code < KeyEvent.KEYCODE_F1 || code > KeyEvent.KEYCODE_F12 || code == KeyEvent.KEYCODE_F10) return false;
                if (e.getID() == java.awt.event.KeyEvent.KEY_PRESSED) javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath();
            }
            if (code == KeyEvent.KEYCODE_UNKNOWN) return false;
            boolean typing = getCurrentFocus() instanceof android.widget.EditText;
            if (typing && !e.isControlDown() && code != KeyEvent.KEYCODE_ESCAPE) return false;
            KeyEvent k = new KeyEvent(e.getID() == java.awt.event.KeyEvent.KEY_PRESSED ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP,
                    code, 0, e.isControlDown(), e.isShiftDown(), e.isAltDown(), e.getKeyChar());
            if (dispatchKeyEvent(k)) { e.consume(); return true; }
            if (code == KeyEvent.KEYCODE_ESCAPE && k.getAction() == KeyEvent.ACTION_DOWN) { onBackPressed(); return true; }
            return false;
        });
        onCreate(saved);
        frame.setVisible(true);
        onStart();
        onResume();
    }

    /** La X de la ventana: lo mismo que salir (se guarda al detenerse). */
    protected void requestClose() { finish(); }

    public JFrame frame() { return frame; }
    public void setFrameIcon(java.util.List<java.awt.Image> icons) { if (frame != null) frame.setIconImages(icons); }

    // ---------------------------------------------------------------- ciclo de vida
    protected void onCreate(Bundle b) { }
    protected void onStart() { }
    protected void onResume() { }
    protected void onPause() { }
    protected void onStop() { }
    protected void onDestroy() { }
    protected void onRestart() { }
    protected void onSaveInstanceState(Bundle out) { }
    protected void onActivityResult(int req, int res, Intent data) { }
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) { }
    public void onWindowFocusChanged(boolean hasFocus) { }
    public void onBackPressed() { finish(); }
    public boolean dispatchKeyEvent(KeyEvent e) { return false; }
    public void onUserInteraction() { }

    // ---------------------------------------------------------------- ventana
    public void setContentView(View v) {
        decor.removeAllViews();
        decor.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        decor.scheduleLayout();
    }
    public Window getWindow() { return window; }
    public Intent getIntent() { return intent; }
    public void setIntent(Intent i) { intent = i; }
    public void setTitle(CharSequence t) { if (frame != null) frame.setTitle(String.valueOf(t)); }
    public void setRequestedOrientation(int o) { }
    public void setShowWhenLocked(boolean b) { }
    public void setTurnScreenOn(boolean b) { }
    public boolean isFinishing() { return finishing; }
    public boolean isDestroyed() { return destroyed; }
    public boolean isChangingConfigurations() { return false; }
    public boolean moveTaskToBack(boolean b) { if (frame != null) frame.setState(java.awt.Frame.ICONIFIED); return true; }
    public void overridePendingTransition(int a, int b) { }
    public void recreate() { }
    public void setTheme(int id) { } // los colores los pone Skin
    public android.content.res.Resources.Theme getTheme() { return getResources().newTheme(); }
    public View getCurrentFocus() { return View.of(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()); }
    public void runOnUiThread(Runnable r) { if (SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeLater(r); }

    public void finish() {
        if (finishing) return;
        finishing = true;
        if (!stopped) { onPause(); onStop(); }
        onDestroy();
        destroyed = true;
        if (frame != null) frame.dispose();
        Runnable r = onFinished;
        if (r != null) r.run();
    }
    public void finishAndRemoveTask() { finish(); }

    // ---------------------------------------------------------------- otras pantallas, archivos y permisos
    @Override public void startActivity(Intent i) { IntentHandler h = intents; if (h != null) h.startActivity(this, i); }
    public void startActivityForResult(Intent i, int code) { startActivityForResult(i, code, null); }
    public void startActivityForResult(Intent i, int code, Bundle opts) {
        IntentHandler h = intents;
        if (h != null) h.startActivityForResult(this, i, code);
    }
    /** El escritorio entrega lo elegido como lo haría Android. */
    public void deliverResult(int code, int result, Intent data) { onActivityResult(code, result, data); }

    public void requestPermissions(String[] perms, int code) {
        final int[] r = new int[perms.length]; // todo concedido (0)
        SwingUtilities.invokeLater(() -> onRequestPermissionsResult(code, perms, r));
    }
    public boolean shouldShowRequestPermissionRationale(String p) { return false; }
}
