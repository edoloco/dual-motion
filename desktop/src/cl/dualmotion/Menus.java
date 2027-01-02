package cl.dualmotion;

import android.content.res.Skin;
import android.view.View;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import javax.swing.plaf.basic.BasicMenuBarUI;
import javax.swing.plaf.basic.BasicMenuItemUI;
import javax.swing.plaf.basic.BasicMenuUI;
import javax.swing.plaf.basic.BasicPopupMenuUI;

/**
 * Barra de menús del PC (Archivo, Edición, Insertar…), debajo de la barra de notificaciones: reemplaza al ☰ de los
 * teléfonos. Cada menú se arma al abrirlo, así lo marcado y lo apagado está siempre al día. Se dibuja aquí mismo, con
 * los colores del tema, y por eso se ve igual en cualquier Windows.
 * Una opción nueva: una línea en su menú. El texto de la derecha es solo un recordatorio: el atajo lo atiende
 * MotionActivity.shortcut.
 */
final class Menus extends View {
    private final MotionActivity a;
    private final float d;
    private final Font font;
    private final JMenuBar bar = new JMenuBar();

    Menus(MotionActivity a) {
        super(a);
        this.a = a;
        d = getResources().getDisplayMetrics().density;
        font = new Font("Segoe UI", Font.PLAIN, 12).deriveFont(13 * d);
        bar.setUI(new BasicMenuBarUI());
        bar.setOpaque(false);
        bar.setBorder(null);
        top("Archivo", this::file);
        top("Edición", this::edit);
        top("Insertar", this::insert);
        top("Ver", this::view);
        top("Reproducir", this::play);
        top("Teléfono", this::phone);
        top("Ayuda", this::help);
        component().add(bar);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        bar.setBounds(0, 0, w, h);
        bar.validate();
    }

    // ---------------------------------------------------------------- las opciones
    private void file(JMenu m) {
        item(m, "Nuevo documento", "", a::newDocument);
        item(m, "Abrir…", "Ctrl+O", () -> Files.open(a));
        item(m, "Recuperar trabajo sin guardar…", "", () -> Files.recoverDialog(a));
        line(m);
        item(m, "Guardar", "Ctrl+S", () -> Files.save(a, false));
        item(m, "Guardar como…", "Ctrl+Mayús+S", () -> Files.save(a, true));
        check(m, "Guardar solo en el archivo .dmo", a.autoFile(), a::toggleAutoFile);
        line(m);
        JMenu in = sub(m, "Importar");
        item(in, "Imagen…", "", a::addImage);
        item(in, "Sonido…", "", a::addSound);
        JMenu out = sub(m, "Exportar");
        item(out, "Video (MP4)…", "", a::exportVideo);
        item(out, "Este fotograma como imagen (PNG)…", "", () -> a.exportPngDialog(a.st().rootFrame()));
        line(m);
        item(m, "Cerrar DUAL Motion", "", a::askQuit);
    }

    private void edit(JMenu m) {
        item(m, "Deshacer", "Ctrl+Z", () -> a.request(a.op("undo")));
        item(m, "Rehacer", "Ctrl+Y", () -> a.request(a.op("redo")));
        line(m);
        item(m, "Cortar", "Ctrl+X", a::editCut); // formas o, si se eligió por su punto, el fotograma
        item(m, "Copiar", "Ctrl+C", a::editCopy);
        item(m, "Pegar", "Ctrl+V", a::editPaste);
        line(m);
        item(m, "Seleccionar todo", "", () -> a.keyTapped(a.st().layer, a.st().frame));
        item(m, "Borrar lo seleccionado", "Supr", () -> a.cmd("delSel")).setEnabled(a.hasSel() || a.hasRange());
        JMenu o = sub(m, "Ordenar lo seleccionado");
        o.setEnabled(a.hasSel());
        item(o, "Traer al frente", "", () -> a.cmd("front"));
        item(o, "Subir un lugar", "", () -> a.cmd("up"));
        item(o, "Bajar un lugar", "", () -> a.cmd("down"));
        item(o, "Enviar al fondo", "", () -> a.cmd("back"));
    }

    private void insert(JMenu m) {
        item(m, "Fotograma", "F5", () -> a.frameOp("frame", false));
        item(m, "Fotograma clave", "F6", () -> a.frameOp("key", false));
        item(m, "Fotograma clave vacío", "F7", () -> a.frameOp("key", true));
        item(m, "Quitar fotograma", "Mayús+F5", () -> a.frameOp("delFrame", false));
        item(m, "Quitar fotograma clave", "Mayús+F6", () -> a.frameOp("clearKey", false));
        line(m);
        item(m, "Convertir en símbolo", "", () -> a.cmd("toSym")).setEnabled(a.hasSel());
        item(m, "Grabar voz…", "", a::recordVoice);
    }

    private void view(JMenu m) {
        item(m, "Escenas de la película…", "", a::openScenes);
        item(m, "Biblioteca (símbolos, imágenes y sonidos)…", "", a::openLibrary);
        line(m);
        item(m, "Ajustar la mesa a la ventana", "", () -> a.cmd("fit"));
        check(m, "Papel cebolla", a.st().onion, a::toggleOnion);
        line(m);
        JMenu t = sub(m, "Tema de la interfaz");
        for (int i = 0; i < Theme.NAMES.length; i++) {
            final int k = i;
            check(t, Theme.NAMES[i] + "  ·  " + Theme.HINTS[i], i == Theme.current, () -> a.useTheme(k));
        }
    }

    private void play(JMenu m) {
        item(m, a.playing() ? "Parar" : "Probar aquí", "Enter", a::playHere);
        item(m, "Vista previa a pantalla completa", "", a::openPreview);
        line(m);
        check(m, "Repetir", a.loop(), a::toggleLoop);
        check(m, "Sonido al mover la aguja", a.prefs().getBoolean("scrub", true), a::toggleScrub);
    }

    private void phone(JMenu m) {
        item(m, "Conexión…", "", a::connectionDialog);
        item(m, "Traer un proyecto del teléfono…", "", a::askPhoneProject);
    }

    private void help(JMenu m) {
        item(m, "Buscar actualización", "", () -> Updater.check(a));
        line(m);
        item(m, "Acerca de DUAL Motion", "", a::about);
    }

    // ---------------------------------------------------------------- armado
    private void top(String name, Consumer<JMenu> fill) {
        JMenu m = menu(name);
        fill.accept(m); // vacío, Swing no lo abriría
        m.addMenuListener(new MenuListener() {
            @Override public void menuSelected(MenuEvent e) { m.removeAll(); fill.accept(m); }
            @Override public void menuDeselected(MenuEvent e) { }
            @Override public void menuCanceled(MenuEvent e) { }
        });
        bar.add(m);
    }

    private JMenu menu(String name) {
        JMenu m = new JMenu(name);
        m.setUI(new SubUI());
        look(m);
        JPopupMenu p = m.getPopupMenu();
        p.setUI(new BasicPopupMenuUI());
        p.setBackground(new Color(Skin.dialog));
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(Ui.FIELD_LINE)),
                BorderFactory.createEmptyBorder(px(4), 0, px(4), 0)));
        return m;
    }

    private JMenu sub(JMenu m, String name) { JMenu s = menu(name); m.add(s); return s; }

    private JMenuItem item(JMenu m, String name, String keys, Runnable r) {
        JMenuItem i = new JMenuItem(name);
        i.setUI(new ItemUI());
        look(i);
        i.putClientProperty("keys", keys);
        // después de que el menú se cierre: varias opciones abren un diálogo que espera
        i.addActionListener(e -> javax.swing.SwingUtilities.invokeLater(r));
        m.add(i);
        return i;
    }

    private void check(JMenu m, String name, boolean on, Runnable r) { item(m, name, "", r).putClientProperty("on", on); }

    private void line(JMenu m) {
        JComponent s = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(new Color(Ui.FIELD_LINE));
                g.fillRect(px(10), getHeight() / 2, getWidth() - px(20), Math.max(1, px(1)));
            }
        };
        s.setPreferredSize(new Dimension(px(40), px(9)));
        m.getPopupMenu().add(s);
    }

    private void look(JMenuItem i) { i.setFont(font); i.setBorder(null); i.setOpaque(false); }

    private int px(float v) { return Math.round(v * d); }

    // ---------------------------------------------------------------- dibujo
    private Dimension size(JMenuItem i) {
        FontMetrics f = i.getFontMetrics(font);
        int w = f.stringWidth(i.getText());
        if (top(i)) return new Dimension(w + px(20), px(26));
        String k = (String) i.getClientProperty("keys");
        return new Dimension(px(30) + w + px(28) + (k == null || k.isEmpty() ? 0 : f.stringWidth(k) + px(16)), px(28));
    }

    private static boolean top(JMenuItem i) { return i.getParent() instanceof JMenuBar; }

    private void paint(Graphics g0, JMenuItem i) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(font);
        FontMetrics f = g.getFontMetrics();
        int w = i.getWidth(), h = i.getHeight(), y = (h - f.getHeight()) / 2 + f.getAscent();
        boolean hot = i.isEnabled() && (i.getModel().isArmed() || i instanceof JMenu && i.getModel().isSelected());
        if (top(i)) { // sobre el fondo de la ventana, donde va siempre letra blanca
            if (hot || i.getModel().isRollover()) {
                g.setColor(new Color(0xFF, 0xFF, 0xFF, hot ? 0x40 : 0x22));
                g.fillRoundRect(0, 0, w, h, px(8), px(8));
            }
            g.setColor(Color.WHITE);
            g.drawString(i.getText(), px(10), y);
            g.dispose();
            return;
        }
        if (hot) { g.setColor(new Color(Ui.GREEN)); g.fillRect(0, 0, w, h); }
        Color ink = hot ? Color.WHITE : new Color(i.isEnabled() ? Skin.title : Skin.weak, !i.isEnabled());
        g.setColor(ink);
        g.drawString(i.getText(), px(30), y);
        g.setStroke(new java.awt.BasicStroke(1.7f * d, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
        int c = h / 2;
        if (Boolean.TRUE.equals(i.getClientProperty("on")))
            g.drawPolyline(new int[]{px(11), px(15), px(21)}, new int[]{c, c + px(4), c - px(4)}, 3);
        if (i instanceof JMenu) g.drawPolyline(new int[]{w - px(15), w - px(11), w - px(15)}, new int[]{c - px(4), c, c + px(4)}, 3);
        String k = (String) i.getClientProperty("keys");
        if (k != null && !k.isEmpty()) {
            if (!hot) g.setColor(new Color(i.isEnabled() ? Skin.medium : Skin.weak, true));
            g.drawString(k, w - px(14) - f.stringWidth(k), y);
        }
        g.dispose();
    }

    private final class ItemUI extends BasicMenuItemUI {
        @Override public void paint(Graphics g, JComponent c) { Menus.this.paint(g, (JMenuItem) c); }
        @Override public void update(Graphics g, JComponent c) { paint(g, c); }
        @Override protected Dimension getPreferredMenuItemSize(JComponent c, Icon check, Icon arrow, int gap) { return size((JMenuItem) c); }
    }

    private final class SubUI extends BasicMenuUI {
        @Override public void paint(Graphics g, JComponent c) { Menus.this.paint(g, (JMenuItem) c); }
        @Override public void update(Graphics g, JComponent c) { paint(g, c); }
        @Override protected Dimension getPreferredMenuItemSize(JComponent c, Icon check, Icon arrow, int gap) { return size((JMenuItem) c); }
        @Override public Dimension getMaximumSize(JComponent c) { return top((JMenuItem) c) ? size((JMenuItem) c) : super.getMaximumSize(c); }
    }
}
