package android.content;

import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;

public class ClipboardManager {
    public void setPrimaryClip(ClipData d) {
        try { Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(d.text), null); } catch (Exception ignored) { }
    }
    public ClipData getPrimaryClip() {
        try { return ClipData.newPlainText("", (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor)); }
        catch (Exception e) { return null; }
    }
    public boolean hasPrimaryClip() { return getPrimaryClip() != null; }
}
