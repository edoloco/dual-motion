package android.widget;

import android.content.Context;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import java.util.ArrayList;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;

/** Menú que aparece junto a una vista (JPopupMenu). */
public class PopupMenu {
    public interface OnMenuItemClickListener { boolean onMenuItemClick(MenuItem item); }
    public interface OnDismissListener { void onDismiss(PopupMenu m); }

    private final Context ctx;
    private final View anchor;
    private final M menu = new M();
    private OnMenuItemClickListener l;
    private OnDismissListener dl;

    public PopupMenu(Context c, View anchor) { ctx = c; this.anchor = anchor; }
    public PopupMenu(Context c, View anchor, int gravity) { this(c, anchor); }
    public Menu getMenu() { return menu; }
    public void setOnMenuItemClickListener(OnMenuItemClickListener x) { l = x; }
    public void setOnDismissListener(OnDismissListener x) { dl = x; }
    public void dismiss() { }

    public void show() {
        JPopupMenu p = new JPopupMenu();
        float d = ctx.getResources().getDisplayMetrics().density;
        java.awt.Font f = new java.awt.Font("Segoe UI", java.awt.Font.PLAIN, 12).deriveFont(15 * d);
        for (I it : menu.items) {
            if (!it.visible) continue;
            String[] t = it.title.toString().split("\t"); // "Cortar\tCtrl+X": el atajo va a la derecha, alineado
            JMenuItem mi = new JMenuItem(t[0]);
            if (t.length > 1) mi.setAccelerator(javax.swing.KeyStroke.getKeyStroke(t[1].replace("Ctrl+", "ctrl ").replace("Mayús+", "shift ").replace("Supr", "DELETE")));
            mi.setFont(f);
            mi.setEnabled(it.enabled);
            mi.addActionListener(e -> { if (l != null) l.onMenuItemClick(it); });
            p.add(mi);
        }
        p.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            @Override public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) { }
            @Override public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) { if (dl != null) dl.onDismiss(PopupMenu.this); }
            @Override public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) { }
        });
        p.show(anchor.component(), 0, anchor.getHeight());
    }

    static final class I implements MenuItem {
        final int group, id, order;
        CharSequence title;
        boolean checkable, checked, enabled = true, visible = true;
        I(int g, int i, int o, CharSequence t) { group = g; id = i; order = o; title = t; }
        @Override public int getItemId() { return id; }
        @Override public int getGroupId() { return group; }
        @Override public int getOrder() { return order; }
        @Override public CharSequence getTitle() { return title; }
        @Override public MenuItem setTitle(CharSequence t) { title = t; return this; }
        @Override public MenuItem setCheckable(boolean b) { checkable = b; return this; }
        @Override public MenuItem setChecked(boolean b) { checked = b; return this; }
        @Override public boolean isChecked() { return checked; }
        @Override public MenuItem setEnabled(boolean b) { enabled = b; return this; }
        @Override public boolean isEnabled() { return enabled; }
        @Override public MenuItem setVisible(boolean b) { visible = b; return this; }
    }

    static final class M implements Menu {
        final ArrayList<I> items = new ArrayList<>();
        @Override public MenuItem add(CharSequence t) { return add(0, 0, items.size(), t); }
        @Override public MenuItem add(int g, int id, int order, CharSequence t) {
            I it = new I(g, id, order, t);
            int at = items.size();
            while (at > 0 && items.get(at - 1).order > order) at--;
            items.add(at, it);
            return it;
        }
        @Override public int size() { return items.size(); }
        @Override public MenuItem getItem(int i) { return items.get(i); }
        @Override public void clear() { items.clear(); }
    }
}
