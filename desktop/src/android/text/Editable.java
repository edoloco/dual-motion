package android.text;

public interface Editable extends CharSequence {
    void clear();
    Editable append(CharSequence s);
    Editable replace(int st, int en, CharSequence s);
}
