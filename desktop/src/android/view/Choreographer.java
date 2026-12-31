package android.view;

import java.util.ArrayList;

import javax.swing.Timer;

/** Cuadros de la pantalla (~120 por segundo como máximo) en el hilo de Swing. */
public final class Choreographer {
    public interface FrameCallback { void doFrame(long frameTimeNanos); }
    private static final Choreographer INST = new Choreographer();
    private final ArrayList<FrameCallback> pending = new ArrayList<>();
    private final Timer timer;

    private Choreographer() {
        timer = new Timer(8, e -> {
            ArrayList<FrameCallback> run = new ArrayList<>(pending);
            pending.clear();
            long now = System.nanoTime();
            for (FrameCallback cb : run) cb.doFrame(now);
            if (pending.isEmpty()) ((Timer) e.getSource()).stop();
        });
        timer.setCoalesce(true);
    }
    public static Choreographer getInstance() { return INST; }
    public void postFrameCallback(FrameCallback cb) { if (!pending.contains(cb)) pending.add(cb); if (!timer.isRunning()) timer.start(); }
    public void postFrameCallbackDelayed(FrameCallback cb, long ms) { javax.swing.Timer t = new javax.swing.Timer((int) ms, e -> postFrameCallback(cb)); t.setRepeats(false); t.start(); }
    public void removeFrameCallback(FrameCallback cb) { pending.remove(cb); }
}
