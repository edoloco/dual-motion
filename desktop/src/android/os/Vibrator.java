package android.os;

/** El PC no vibra: un pitido muy corto no molesta y avisa igual (desactivado: no hace nada). */
public class Vibrator {
    public boolean hasVibrator() { return false; }
    public void vibrate(long ms) { }
    public void vibrate(VibrationEffect e) { }
    public void cancel() { }
}
