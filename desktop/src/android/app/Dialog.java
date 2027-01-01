package android.app;

import android.content.Context;
import android.content.DialogInterface;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.event.MouseAdapter;
import java.util.ArrayList;

import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;

/**
 * Diálogo: una ventana aparte que NO detiene el código (como en Android); mientras está abierta, la ventana de
 * atrás no recibe toques.
 */
public class Dialog implements DialogInterface {
    protected final Context ctx;
    protected JDialog jd;
    protected FrameLayout root;
    private boolean showing, cancelable = true;
    private DialogInterface.OnDismissListener dismissL;
    private DialogInterface.OnCancelListener cancelL;
    private DialogInterface.OnShowListener showL;
    private final Window window;
    private java.awt.Window owner;
    private Component blocker;
    static final ArrayList<Dialog> open = new ArrayList<>();

    public Dialog(Context c) { ctx = c; window = new Window(null); }
    public Dialog(Context c, int theme) { this(c); }

    public Context getContext() { return ctx; }
    public Window getWindow() { return window; }
    public boolean isShowing() { return showing; }
    public void setCancelable(boolean b) { cancelable = b; }
    public void setCanceledOnTouchOutside(boolean b) { }
    public void setOnDismissListener(DialogInterface.OnDismissListener l) { dismissL = l; }
    public void setOnCancelListener(DialogInterface.OnCancelListener l) { cancelL = l; }
    public void setOnShowListener(DialogInterface.OnShowListener l) { showL = l; }
    public void setTitle(CharSequence t) { if (jd != null) jd.setTitle(t == null ? "" : t.toString()); title = t; }
    protected CharSequence title;
    public void setContentView(View v) { content = v; }
    protected View content;

    /** Ventana de arriba (la principal o el último diálogo abierto). */
    static java.awt.Window top() {
        for (int i = open.size() - 1; i >= 0; i--) if (open.get(i).jd != null && open.get(i).jd.isShowing()) return open.get(i).jd;
        for (java.awt.Frame f : java.awt.Frame.getFrames()) if (f.isShowing() && f instanceof javax.swing.JFrame) return f;
        return null;
    }

    /** El contenido a mostrar (AlertDialog arma el suyo). */
    protected View build() { return content; }

    /** Ancho del diálogo (px). */
    protected int dialogWidth() {
        float d = ctx.getResources().getDisplayMetrics().density;
        Dimension s = Toolkit.getDefaultToolkit().getScreenSize();
        int want = window.getAttributes().width > 0 ? window.getAttributes().width : (int) (460 * d);
        return Math.min(want, (int) (s.width * 0.92));
    }

    public void show() {
        if (showing) return;
        owner = top();
        jd = new JDialog(owner, title == null ? "" : title.toString(), java.awt.Dialog.ModalityType.MODELESS);
        jd.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        jd.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { if (cancelable) cancel(); }
        });
        View v = build();
        Decor d = new Decor(ctx, this);
        root = d;
        if (v != null) d.addView(v, new FrameLayout.LayoutParams(-1, -2));
        jd.setContentPane(d.component());
        jd.getRootPane().registerKeyboardAction(e -> { if (cancelable) cancel(); },
                javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        onEnter(jd);
        showing = true;
        open.add(this);
        block(true);
        d.fit(true);
        jd.setLocationRelativeTo(owner);
        jd.setVisible(true);
        if (showL != null) showL.onShow(this);
    }

    /** Enter = el botón de aceptar (AlertDialog). */
    protected void onEnter(JDialog jd) { }

    private void block(boolean on) {
        if (!(owner instanceof javax.swing.RootPaneContainer)) return;
        javax.swing.RootPaneContainer rpc = (javax.swing.RootPaneContainer) owner;
        if (on) {
            JComponent g = new JComponent() { };
            g.addMouseListener(new MouseAdapter() { });
            g.addMouseMotionListener(new MouseAdapter() { });
            g.addMouseWheelListener(e -> { });
            blocker = rpc.getGlassPane();
            rpc.setGlassPane(g);
            g.setVisible(true);
        } else if (blocker != null) {
            rpc.getGlassPane().setVisible(false);
            rpc.setGlassPane(blocker);
        }
    }

    @Override public void dismiss() {
        if (!showing) return;
        showing = false;
        open.remove(this);
        block(false);
        if (jd != null) { jd.setVisible(false); jd.dispose(); }
        if (owner != null) owner.toFront();
        if (dismissL != null) dismissL.onDismiss(this);
    }
    @Override public void cancel() {
        if (!showing) return;
        if (cancelL != null) cancelL.onCancel(this);
        dismiss();
    }
    public void hide() { if (jd != null) jd.setVisible(false); }

    /** Raíz del diálogo: mide el contenido y ajusta la ventana a lo que ocupa (sin pasar del 88 % de la pantalla). */
    static final class Decor extends FrameLayout implements View.RootHost {
        private final Dialog dlg;
        private boolean pending;
        Decor(Context c, Dialog d) { super(c); dlg = d; setRootHost(this); setBackgroundColor(android.content.res.Skin.dialog); }
        @Override public void scheduleLayout() {
            if (pending) return;
            pending = true;
            SwingUtilities.invokeLater(() -> { pending = false; fit(false); });
        }
        void fit(boolean first) {
            if (dlg.jd == null) return;
            int w = dlg.dialogWidth();
            int maxH = (int) (Toolkit.getDefaultToolkit().getScreenSize().height * 0.88);
            measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST));
            int h = Math.min(getMeasuredHeight(), maxH);
            java.awt.Insets in = dlg.jd.getInsets();
            Dimension want = new Dimension(w + in.left + in.right, h + in.top + in.bottom);
            if (first || !dlg.jd.getSize().equals(want)) {
                java.awt.Point c = first ? null : dlg.jd.getLocation();
                dlg.jd.setSize(want);
                if (c != null) dlg.jd.setLocation(c);
            }
            measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            layout(0, 0, w, h);
            component().repaint();
        }
    }
}
