package android.os;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Handler del hilo de la pantalla (Swing). */
public class Handler {
    private final java.util.HashMap<Runnable, java.util.ArrayList<Timer>> timers = new java.util.HashMap<>();
    public Handler() { }
    public Handler(Looper l) { }
    public boolean post(Runnable r) { SwingUtilities.invokeLater(r); return true; }
    public synchronized boolean postDelayed(Runnable r, long ms) {
        Timer t = new Timer((int) Math.max(0, ms), null);
        t.setRepeats(false);
        t.addActionListener(e -> {
            synchronized (Handler.this) {
                java.util.ArrayList<Timer> l = timers.get(r);
                if (l != null) { l.remove(t); if (l.isEmpty()) timers.remove(r); }
            }
            r.run();
        });
        timers.computeIfAbsent(r, k -> new java.util.ArrayList<>()).add(t);
        t.start();
        return true;
    }
    public synchronized void removeCallbacks(Runnable r) {
        java.util.ArrayList<Timer> l = timers.remove(r);
        if (l != null) for (Timer t : l) t.stop();
    }
    public synchronized void removeCallbacksAndMessages(Object token) {
        for (java.util.ArrayList<Timer> l : timers.values()) for (Timer t : l) t.stop();
        timers.clear();
    }
    public Looper getLooper() { return Looper.getMainLooper(); }
}
