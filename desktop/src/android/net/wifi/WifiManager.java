package android.net.wifi;

/** En el escritorio no hace falta pedir el WiFi para recibir difusiones: el bloqueo no hace nada. */
public class WifiManager {
    public class MulticastLock {
        private boolean held;
        public void acquire() { held = true; }
        public void release() { held = false; }
        public boolean isHeld() { return held; }
        public void setReferenceCounted(boolean b) { }
    }
    public MulticastLock createMulticastLock(String tag) { return new MulticastLock(); }
}
