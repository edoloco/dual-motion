package android.content;

public class ClipData {
    final String text;
    private ClipData(String t) { text = t; }
    public static ClipData newPlainText(CharSequence label, CharSequence text) { return new ClipData(text == null ? "" : text.toString()); }
    public int getItemCount() { return 1; }
    public Item getItemAt(int i) { return new Item(text); }
    public static class Item {
        private final String t;
        Item(String t) { this.t = t; }
        public CharSequence getText() { return t; }
        public CharSequence coerceToText(Context c) { return t; }
    }
}
