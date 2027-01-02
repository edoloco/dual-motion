package cl.dualmotion;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Skin;
import android.net.Uri;
import android.widget.Toast;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FileDialog;
import java.awt.Font;
import java.awt.Toolkit;
import java.io.File;

import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * DUAL Motion para Windows: abre la misma pantalla que el teléfono (MotionActivity) en una ventana, en el modo
 * "un solo teléfono" acostado (herramientas a la izquierda, línea de tiempo y mesa al centro, propiedades a la
 * derecha). Los datos quedan en %APPDATA%\DUAL Motion.
 */
public final class DesktopMain {
    private DesktopMain() { }
    /** La pantalla abierta (para las pruebas de desktop/test). */
    static MotionActivity app;

    public static void main(String[] args) {
        // la escala de Windows la maneja la app (dp): Java no reescala, así todo se ve nítido
        // Sin Direct3D: la imagen va a Windows por GDI y el compositor de Windows la muestra sincronizada con la
        // pantalla. Con Direct3D, a pantalla completa (vista previa) se veía "cortada" en franjas de cuadros
        // distintos (tearing): el dibujo estaba bien, pero se mostraba a medio refrescar.
        if (System.getProperty("sun.java2d.d3d") == null) System.setProperty("sun.java2d.d3d", "false");
        if (System.getProperty("sun.java2d.noddraw") == null) System.setProperty("sun.java2d.noddraw", "true");
        System.setProperty("sun.java2d.uiScale", "1");
        System.setProperty("sun.java2d.uiScale.enabled", "false");
        System.setProperty("awt.useSystemAAFontSettings", "on");
        if (args.length > 2 && args[0].equals(Installer.ARG)) { Installer.main(args); return; } // instalando una actualización
        if (Installer.deferOpen(args)) System.exit(0);
        String appData = System.getenv("APPDATA");
        File data = appData != null ? new File(appData, "DUAL Motion") : new File(System.getProperty("user.home"), ".dualmotion");
        //noinspection ResultOfMethodCallIgnored
        data.mkdirs();
        Context.defaultDir = data;
        // un solo programa por carpeta de datos: dos a la vez se pisaban la copia automática y se perdían dibujos
        if (!Boolean.getBoolean("dm.multi") && !Single.acquire(data, args.length > 0 ? new File(args[0]) : null)) System.exit(0);
        if (System.getProperty("dm.home") == null) {
            try {
                File jar = new File(DesktopMain.class.getProtectionDomain().getCodeSource().getLocation().toURI());
                System.setProperty("dm.home", jar.getParentFile().getParent());
            } catch (Exception ignored) { }
        }
        SwingUtilities.invokeLater(() -> start(args));
    }

    private static void start(String[] args) {
        try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
        float density = Math.max(1f, Toolkit.getDefaultToolkit().getScreenResolution() / 96f);
        String force = System.getProperty("dm.scale");
        if (force != null) try { density = Float.parseFloat(force); } catch (Exception ignored) { }
        Context.defaultDensity = density;
        Font ui = new Font("Segoe UI", Font.PLAIN, Math.round(13 * density));
        for (Object k : UIManager.getLookAndFeelDefaults().keySet())
            if (k != null && k.toString().endsWith(".font")) UIManager.put(k, ui);

        Toast.sink = DesktopMain::toast;
        Theme.onApply = DesktopMain::skin;
        MotionActivity.deskMenu = Menus::new;
        Activity.intents = new Intents();
        MotionActivity.desk = !Boolean.getBoolean("dm.phone"); // dm.phone: solo para probar el lado del teléfono en el PC

        Intent i = new Intent();
        i.putExtra("role", System.getProperty("dm.role", MotionActivity.SOLO)); // dm.role: solo para pruebas
        MotionActivity a = app = new MotionActivity();
        // al cerrar: primero terminan la copia automática, los .dmo y las preferencias (antes se cortaban a medio escribir)
        Activity.onFinished = () -> new Thread(() -> {
            a.awaitDisk(30000);
            Files.awaitWrites(30000);
            android.content.JsonPrefs.flushAll();
            Updater.onExit(a.reopen);
            System.exit(0);
        }, "dm-cerrar").start();
        Dimension s = Toolkit.getDefaultToolkit().getScreenSize();
        a.deskLaunch("DUAL Motion", i, null, new Dimension((int) (s.width * 0.86), (int) (s.height * 0.86)));
        try {
            java.util.ArrayList<java.awt.Image> icons = new java.util.ArrayList<>();
            for (int px : new int[]{16, 24, 32, 48, 64, 128, 256}) icons.add(Icon.make(px));
            a.setFrameIcon(icons);
        } catch (Throwable ignored) { }
        a.frame().setExtendedState(java.awt.Frame.MAXIMIZED_BOTH);
        // tableta digitalizadora (presión y goma) por WinTab; por reflexión: si Java no trae lo necesario, se sigue sin ella
        try { Class.forName("cl.dualmotion.Tablet").getDeclaredMethod("start", java.awt.Frame.class).invoke(null, a.frame()); }
        catch (Throwable ignored) { }
        Updater.afterStart(a);
        // abrir un .dmo con doble clic (o arrastrándolo al programa)
        if (args.length > 0 && new File(args[0]).isFile())
            SwingUtilities.invokeLater(() -> openFile(a, new File(args[0])));
        // si se abre el programa otra vez, ese segundo deja aquí su pedido y se va (Single)
        new javax.swing.Timer(500, e -> {
            if (a.isFinishing()) return; // se está cerrando: el segundo espera y abre él
            File f = Single.take(Context.defaultDir);
            if (f == null) return;
            if ((a.frame().getExtendedState() & java.awt.Frame.ICONIFIED) != 0) a.frame().setExtendedState(java.awt.Frame.MAXIMIZED_BOTH);
            a.frame().toFront();
            if (f.isFile()) openFile(a, f);
        }).start();
    }

    private static void openFile(MotionActivity a, File f) {
        a.deliverResult(Files.REQ_OPEN, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(f)));
    }

    /** Los controles y diálogos del PC siguen el tema elegido. */
    private static void skin() {
        boolean dark = Theme.current == Theme.DARK;
        int k = dark ? 0xFFFFFF : 0;
        Skin.dialog = Ui.DLG; Skin.title = Ui.INK; Skin.message = Ui.DLG_TEXT; Skin.button = Ui.DLG_BTN;
        Skin.accent = dark ? Ui.ORANGE : Ui.GREEN;
        Skin.strong = 0xDE000000 | k; Skin.medium = 0x8A000000 | k; Skin.weak = 0x61000000 | k; Skin.rail = 0x40000000 | k;
        Skin.chip = Ui.CHIP;
    }

    // ---------------------------------------------------------------- avisos cortos
    private static JWindow toastWin;
    private static javax.swing.Timer toastTimer;

    private static void toast(String text, int dur) {
        java.awt.Window owner = null;
        for (java.awt.Window w : java.awt.Window.getWindows()) if (w.isActive()) owner = w;
        if (owner == null) for (java.awt.Frame f : java.awt.Frame.getFrames()) if (f.isShowing()) owner = f;
        if (toastWin != null) toastWin.dispose();
        if (toastTimer != null) toastTimer.stop();
        float d = Context.defaultDensity;
        javax.swing.JLabel l = new javax.swing.JLabel("<html><div style='text-align:center'>" + text.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br>") + "</div></html>");
        l.setFont(new Font("Segoe UI", Font.PLAIN, Math.round(15 * d)));
        l.setForeground(Color.WHITE);
        l.setBorder(javax.swing.BorderFactory.createEmptyBorder(Math.round(10 * d), Math.round(18 * d), Math.round(10 * d), Math.round(18 * d)));
        javax.swing.JPanel p = new javax.swing.JPanel(new java.awt.BorderLayout()) {
            @Override protected void paintComponent(java.awt.Graphics g) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g;
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(new Color(0x30, 0x30, 0x30, 235));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), Math.round(22 * d), Math.round(22 * d));
            }
        };
        p.setOpaque(false);
        p.add(l);
        toastWin = new JWindow(owner);
        toastWin.setBackground(new Color(0, 0, 0, 0));
        toastWin.setContentPane(p);
        toastWin.setFocusableWindowState(false);
        toastWin.pack();
        int maxW = (int) (Toolkit.getDefaultToolkit().getScreenSize().width * 0.5);
        if (toastWin.getWidth() > maxW) {
            l.setText("<html><div style='text-align:center;width:" + (int) (maxW * 0.8) + "px'>" + text.replace("&", "&amp;").replace("<", "&lt;") + "</div></html>");
            toastWin.pack();
        }
        java.awt.Rectangle r = owner != null ? owner.getBounds() : new java.awt.Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
        toastWin.setLocation(r.x + (r.width - toastWin.getWidth()) / 2, r.y + r.height - toastWin.getHeight() - Math.round(70 * d));
        toastWin.setAlwaysOnTop(true);
        toastWin.setVisible(true);
        toastTimer = new javax.swing.Timer(dur == Toast.LENGTH_LONG ? 3800 : 2300, e -> { if (toastWin != null) { toastWin.dispose(); toastWin = null; } });
        toastTimer.setRepeats(false);
        toastTimer.start();
    }

    // ---------------------------------------------------------------- selectores de archivo y abrir archivos
    static final class Intents implements Activity.IntentHandler {
        private static String exts(Intent i) {
            String t = i.getType() == null ? "*/*" : i.getType();
            if (t.startsWith("image/")) return "*.png;*.jpg;*.jpeg;*.gif;*.bmp;*.webp";
            if (t.startsWith("audio/")) return "*.mp3;*.wav;*.ogg;*.m4a;*.aac;*.flac;*.opus;*.wma;*.mp4";
            return "*.dmo;*.*";
        }

        @Override public void startActivityForResult(Activity a, Intent i, int code) {
            String act = i.getAction();
            boolean save = Intent.ACTION_CREATE_DOCUMENT.equals(act);
            if (!save && !Intent.ACTION_OPEN_DOCUMENT.equals(act) && !Intent.ACTION_GET_CONTENT.equals(act)) {
                startActivity(a, i);
                return;
            }
            android.content.SharedPreferences prefs = a.getSharedPreferences("desk", Context.MODE_PRIVATE);
            FileDialog fd = new FileDialog(a.frame(), save ? "Guardar" : "Abrir", save ? FileDialog.SAVE : FileDialog.LOAD);
            String dir = prefs.getString("dir", null);
            if (dir != null) fd.setDirectory(dir);
            if (save) {
                String t = i.getStringExtra(Intent.EXTRA_TITLE);
                fd.setFile(t != null ? t : "Animación.dmo");
            } else fd.setFile(exts(i));
            fd.setVisible(true);
            String f = fd.getFile();
            if (f == null) { SwingUtilities.invokeLater(() -> a.deliverResult(code, Activity.RESULT_CANCELED, null)); return; }
            File file = new File(fd.getDirectory(), f);
            if (save && !f.contains(".")) {
                String t = i.getStringExtra(Intent.EXTRA_TITLE);
                if (t != null && t.contains(".")) file = new File(fd.getDirectory(), f + t.substring(t.lastIndexOf('.')));
            }
            prefs.edit().putString("dir", fd.getDirectory()).apply();
            final File chosen = file;
            SwingUtilities.invokeLater(() -> a.deliverResult(code, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(chosen))));
        }

        @Override public void startActivity(Activity a, Intent i) {
            try {
                if (Intent.ACTION_CHOOSER.equals(i.getAction())) {
                    Intent t = i.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (t != null) startActivity(a, t);
                    return;
                }
                if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) {
                    String s = i.getData().toString();
                    if (s.startsWith("http")) java.awt.Desktop.getDesktop().browse(new java.net.URI(s));
                    else if (i.getData().file().exists()) java.awt.Desktop.getDesktop().open(i.getData().file());
                    return;
                }
                if (Intent.ACTION_SEND.equals(i.getAction())) {
                    Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
                    if (u != null && u.file().exists()) {
                        // "compartir" en el PC: abre la carpeta con el archivo marcado
                        if (System.getProperty("os.name", "").toLowerCase().contains("win"))
                            new ProcessBuilder("explorer.exe", "/select," + u.file().getAbsolutePath()).start();
                        else java.awt.Desktop.getDesktop().open(u.file().getParentFile());
                    }
                }
            } catch (Exception e) { Toast.makeText(a, "No se pudo abrir: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
        }
    }
}
