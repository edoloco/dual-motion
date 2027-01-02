package cl.dualmotion;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.KeyEvent;
import android.view.MotionEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

import javax.swing.SwingUtilities;

/**
 * Prueba del programa de PC de verdad (ventana incluida): que no se pierdan dibujos. La corre desktop/test/run.sh,
 * un paso por proceso, porque varios terminan "de golpe" (halt), como un corte de luz. Ver cada paso en main.
 */
public final class Recuperar {
    static MotionActivity a;

    interface Job { void run() throws Exception; }
    static void ui(Job j) throws Exception {
        Throwable[] err = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> { try { j.run(); } catch (Throwable e) { err[0] = e; } });
        if (err[0] != null) throw new Exception(err[0]);
    }
    static Object call(String m, Object... args) throws Exception {
        for (Method x : MotionActivity.class.getDeclaredMethods())
            if (x.getName().equals(m) && x.getParameterCount() == args.length) { x.setAccessible(true); return x.invoke(a, args); }
        throw new NoSuchMethodException(m);
    }
    static Object field(String n) throws Exception { Field f = MotionActivity.class.getDeclaredField(n); f.setAccessible(true); return f.get(a); }
    static void check(boolean ok, String what) {
        System.out.println((ok ? "  bien: " : "  MAL: ") + what);
        if (!ok) Runtime.getRuntime().halt(1);
    }
    static int shapes() {
        int n = 0;
        for (MDoc.Layer L : a.doc().layers) for (MDoc.Key k : L.keys.values()) n += k.shapes.size();
        return n;
    }
    static void draw(int i) throws Exception {
        ui(() -> {
            MDoc.Shape s = new MDoc.Shape();
            float x = 100 + i * 90;
            s.n = new float[]{x, 100, x, 100, x, 100, x + 60, 200, x + 60, 200, x + 60, 200};
            s.stroke = 0xFFF57C1F; s.width = 8;
            a.submit(new JSONObject().put("op", "add").put("l", 0).put("f", 0).put("s", s.toJson()));
        });
    }
    static void snap() throws Exception { ui(() -> call("snapshot", false)); a.awaitDisk(5000); }
    static void key(int code) throws Exception { ui(() -> a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code, 0, false, false, false, '\0'))); }
    static Object stageField(String n) throws Exception { Field f = StageView.class.getDeclaredField(n); f.setAccessible(true); return f.get(field("stage")); }
    static void touch(int action, float x, float y) throws Exception { touch(action, x, y, 0); }
    /** Evento del mouse de verdad sobre la mesa (pasa por la ventana, no directo a StageView). */
    static void mouse(int id, float x, float y, boolean shift) throws Exception {
        float s = (Float) stageField("s"), tx = (Float) stageField("tx"), ty = (Float) stageField("ty");
        ui(() -> {
            java.awt.Component c = ((StageView) field("stage")).component();
            int m = java.awt.event.InputEvent.BUTTON1_DOWN_MASK | (shift ? java.awt.event.InputEvent.SHIFT_DOWN_MASK : 0);
            c.dispatchEvent(new java.awt.event.MouseEvent(c, id, System.currentTimeMillis(), m, Math.round(tx + x * s), Math.round(ty + y * s), 1, false, 1));
        });
    }
    static MDoc.Pose live() throws Exception { return (MDoc.Pose) stageField("xfPose"); }
    static boolean near(float a, float b) { return Math.abs(a - b) < 0.03f; }
    /** Toque en la mesa, en coordenadas de la escena. */
    static void touch(int action, float x, float y, int meta) throws Exception {
        float s = (Float) stageField("s"), tx = (Float) stageField("tx"), ty = (Float) stageField("ty");
        long now = System.currentTimeMillis();
        ui(() -> ((StageView) field("stage")).onTouchEvent(MotionEvent.obtain(now, now, action, tx + x * s, ty + y * s, meta)));
    }
    /** Deja una foto de la mesa en desktop/build/test, para mirarla. */
    static void photo(String name) throws Exception {
        ui(() -> {
            StageView v = (StageView) field("stage");
            Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(b));
            javax.imageio.ImageIO.write(b.awt(), "png", new File("desktop/build/test", name));
        });
    }
    /** Foto de la ventana entera, con los menús abiertos. */
    static void window(String name) throws Exception {
        Thread.sleep(700);
        javax.imageio.ImageIO.write(new java.awt.Robot().createScreenCapture(a.frame().getBounds()), "png", new File("desktop/build/test", name));
    }
    static <T> T find(java.awt.Container c, Class<T> k) {
        for (java.awt.Component x : c.getComponents()) {
            if (k.isInstance(x)) return k.cast(x);
            T t = x instanceof java.awt.Container ? find((java.awt.Container) x, k) : null;
            if (t != null) return t;
        }
        return null;
    }
    /** Abre los menús nombrados (como con el mouse) y devuelve la última opción; click = además la aprieta. */
    static javax.swing.JMenuItem menu(boolean click, String... path) throws Exception {
        javax.swing.JMenuItem[] r = new javax.swing.JMenuItem[1];
        ui(() -> {
            javax.swing.JMenuBar bar = find(a.frame().getContentPane(), javax.swing.JMenuBar.class);
            java.util.ArrayList<javax.swing.MenuElement> sel = new java.util.ArrayList<>(java.util.List.of(bar));
            javax.swing.MenuElement at = bar;
            for (String p : path) {
                javax.swing.JMenuItem hit = null;
                for (javax.swing.MenuElement e : at.getSubElements())
                    if (e instanceof javax.swing.JMenuItem && ((javax.swing.JMenuItem) e).getText().equals(p)) hit = (javax.swing.JMenuItem) e;
                if (hit == null) throw new Exception("no está " + p);
                sel.add(hit);
                if (hit instanceof javax.swing.JMenu) { at = ((javax.swing.JMenu) hit).getPopupMenu(); sel.add(at); }
                javax.swing.MenuSelectionManager.defaultManager().setSelectedPath(sel.toArray(new javax.swing.MenuElement[0]));
                r[0] = hit;
            }
            if (click) { javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath(); r[0].doClick(0); }
        });
        ui(() -> { });
        return r[0];
    }
    static void halt() { System.out.flush(); Runtime.getRuntime().halt(0); }

    public static void main(String[] args) throws Exception {
        String step = args[0];
        File data = new File(System.getenv("APPDATA"), "DUAL Motion"), files = new File(data, "files");
        if (step.equals("rename")) { // solo informa: ¿este sistema reemplaza con File.renameTo?
            File x = File.createTempFile("dm-a", null), y = File.createTempFile("dm-b", null);
            System.out.println("  File.renameTo sobre un archivo que ya existe: " + x.renameTo(y));
            return;
        }
        if (step.equals("atascar")) { // como lo dejaban las versiones de antes: la foto nueva quedó en .tmp
            File f = new File(files, "escenas/e1.json"), t = new File(files, "escenas/e1.json.tmp");
            java.nio.file.Files.copy(f.toPath(), t.toPath());
            java.nio.file.Files.write(f.toPath(), "{\"_jgen\":1,\"layers\":[{\"name\":\"Capa 1\",\"len\":1,\"keys\":[]}]}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        DesktopMain.main(new String[0]);
        for (int i = 0; i < 100 && (DesktopMain.app == null || !DesktopMain.app.isFinishing() && !MotionActivity.visible); i++) Thread.sleep(100);
        a = DesktopMain.app;
        Thread.sleep(1500);
        switch (step) {
            case "dibujar": // dos copias automáticas seguidas, algo más solo en el diario y corte de golpe
                check(shapes() == 0, "empieza vacío");
                draw(0); snap();
                draw(1); snap();
                draw(2); a.awaitDisk(5000);
                halt();
                break;
            case "esperan3":
                check(shapes() == 3, "después del corte están los 3 dibujos (hay " + shapes() + ")");
                draw(3);
                Thread.sleep(9000); // la copia automática sale sola
                check(field("autoAt") != null, "copia automática sola, a los segundos de dibujar");
                check(new JSONObject(new String(java.nio.file.Files.readAllBytes(new File(files, "escenas/e1.json").toPath()), StandardCharsets.UTF_8))
                        .toString().split("\"n\":").length - 1 == 4, "el archivo de la copia tiene los 4");
                halt();
                break;
            case "esperan4":
                check(shapes() == 4, "recupera la foto que una versión anterior dejó sin reemplazar (hay " + shapes() + ")");
                halt();
                break;
            case "suprimir":
                ui(() -> call("setTool", State.FREE));
                key(KeyEvent.KEYCODE_FORWARD_DEL);
                check(shapes() == 0, "Suprimir con transformación libre borra");
                ui(() -> call("request", new JSONObject().put("op", "undo")));
                check(shapes() == 4, "y se puede deshacer");
                ui(() -> a.requestClose());
                Thread.sleep(500);
                check(!a.isFinishing(), "cerrar con trabajo sin archivo pregunta en vez de cerrar");
                android.app.AlertDialog d = (android.app.AlertDialog) field("quitDlg");
                check(d != null && d.isShowing(), "se ve el aviso Guardar / No guardar / Cancelar");
                // con archivo: Guardar lo escribe y recién ahí cierra
                File out = new File(data, "prueba.dmo");
                ui(() -> { a.prefs().edit().putString("docUri", android.net.Uri.fromFile(out).toString()).putString("docName", "prueba.dmo").apply();
                    d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); });
                Thread.sleep(20000); // el programa se cierra solo mucho antes
                check(false, "debió cerrarse después de guardar");
                break;
            case "final":
                File f = new File(data, "prueba.dmo");
                check(f.isFile() && Files.read(a, android.net.Uri.fromFile(f)) != null, "el .dmo quedó entero");
                check(shapes() == 4, "al volver a abrir está todo");
                check(!(Boolean) call("unsaved"), "y figura como guardado");
                ui(() -> a.requestClose());
                Thread.sleep(20000);
                check(false, "sin nada pendiente debió cerrar directo");
                break;
            case "seleccion": // con el clave girado, el cuadro de selección sigue derecho
                ui(() -> {
                    a.submit(new JSONObject().put("op", "xf").put("l", 0).put("f", 0).put("r", 45).put("px", 265).put("py", 150));
                    call("setTool", State.SEL);
                });
                // la punta de abajo del último trazo queda en (346, 302): está en la esquina del cuadro, lejos de su diagonal
                touch(MotionEvent.ACTION_DOWN, 330, 390);
                touch(MotionEvent.ACTION_MOVE, 380, 340);
                touch(MotionEvent.ACTION_MOVE, 430, 290);
                photo("seleccion-arrastrando.png");
                touch(MotionEvent.ACTION_UP, 430, 290);
                photo("seleccion-elegida.png");
                check(stageField("sel").toString().equals("[3]"), "el cuadro derecho elige solo lo que toca (eligió " + stageField("sel") + ")");
                halt();
                break;
            case "pluma": // el cuentagotas sobre un relleno sin línea no deja la pluma dibujando invisible
                ui(() -> {
                    a.submit(new JSONObject().put("op", "new"));
                    MDoc.Shape r = new MDoc.Shape(); // como los que deja el cubo: sin línea y con grosor 0
                    r.n = new float[]{100, 100, 100, 100, 100, 100, 200, 100, 200, 100, 200, 100, 200, 200, 200, 200, 200, 200, 100, 200, 100, 200, 100, 200};
                    r.closed = true; r.fill = 0xFFFFD2AD; r.stroke = 0; r.width = 0;
                    a.submit(new JSONObject().put("op", "add").put("l", 0).put("f", 0).put("s", r.toJson()));
                    a.st().stroke = 0xFFE53935; a.st().width = 5;
                    call("setTool", State.DROPPER);
                });
                touch(MotionEvent.ACTION_DOWN, 150, 150);
                touch(MotionEvent.ACTION_UP, 150, 150);
                System.out.println("  tras el cuentagotas: línea " + Integer.toHexString(a.st().stroke) + ", grosor " + a.st().width);
                check(a.st().fill == 0xFFFFD2AD, "toma el color del relleno");
                check(a.st().stroke == 0xFFE53935 && a.st().width == 5, "y no toca el color ni el grosor de la línea");
                ui(() -> { call("setTool", State.PEN); call("setColor", false, 0xFF000000); });
                for (float[] q : new float[][]{{300, 100}, {400, 180}}) {
                    touch(MotionEvent.ACTION_DOWN, q[0], q[1]);
                    touch(MotionEvent.ACTION_UP, q[0], q[1]);
                }
                ui(() -> ((StageView) field("stage")).toolChanged()); // termina el trazo
                MDoc.Shape l = a.doc().layers.get(0).keys.get(0).shapes.get(1);
                check(l.stroke == 0xFF000000 && l.width == 5, "la pluma deja una línea negra que se ve");
                ui(() -> { a.prefs().edit().putFloat("sw", 0).apply(); call("restoreState"); });
                check(a.st().width > 0, "un grosor 0 guardado por una versión anterior se repara al abrir");
                halt();
                break;
            case "proporcion": // transformación libre con Mayús: el objeto no se deforma
                ui(() -> {
                    a.submit(new JSONObject().put("op", "new"));
                    MDoc.Shape r = new MDoc.Shape(); // 200 x 100, centro en (300, 250)
                    r.n = new float[]{200, 200, 200, 200, 200, 200, 400, 200, 400, 200, 400, 200, 400, 300, 400, 300, 400, 300, 200, 300, 200, 300, 200, 300};
                    r.closed = true; r.fill = 0xFFFFD2AD; r.stroke = 0; r.width = 0;
                    a.submit(new JSONObject().put("op", "add").put("l", 0).put("f", 0).put("s", r.toJson()));
                    call("setTool", State.FREE);
                });
                int down = java.awt.event.MouseEvent.MOUSE_PRESSED, drag = java.awt.event.MouseEvent.MOUSE_DRAGGED, up = java.awt.event.MouseEvent.MOUSE_RELEASED;
                mouse(down, 400, 300, false);
                mouse(drag, 500, 300, false);
                check(near(live().sx, 2) && near(live().sy, 1), "sin Mayús la esquina estira libre");
                ui(() -> a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.fromAwt(java.awt.event.KeyEvent.VK_SHIFT), 0, false, true, false, '\0')));
                check(near(live().sx, 1.8f) && near(live().sy, 1.8f), "al apretar Mayús se empareja sin mover el mouse (" + live().sx + ", " + live().sy + ")");
                ui(() -> a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.fromAwt(java.awt.event.KeyEvent.VK_SHIFT), 0, false, false, false, '\0')));
                check(near(live().sx, 2) && near(live().sy, 1), "y al soltarla vuelve a estirar libre");
                mouse(drag, 500, 350, true);
                photo("proporcion.png");
                mouse(up, 500, 350, true);
                MDoc.Key k = a.doc().layers.get(0).keys.get(0);
                check(near(k.sx, 2) && near(k.sy, 2), "esquina con Mayús: crece al doble por igual (" + k.sx + ", " + k.sy + ")");
                mouse(down, 500, 250, true); // el lado derecho, ahora en x = 500
                mouse(drag, 400, 260, true);
                mouse(up, 400, 260, true);
                k = a.doc().layers.get(0).keys.get(0);
                check(near(k.sx, 1) && near(k.sy, 1), "un lado con Mayús: se achica por igual (" + k.sx + ", " + k.sy + ")");
                ui(() -> a.submit(new JSONObject().put("op", "xf").put("l", 0).put("f", 0).put("sx", 2).put("sy", 1).put("r", 90).put("px", 300).put("py", 250)));
                // girado 90° y ya estirado: la esquina de abajo a la derecha quedó en (250, 450)
                mouse(down, 250, 450, true);
                mouse(drag, 275, 350, true);
                mouse(up, 275, 350, true);
                k = a.doc().layers.get(0).keys.get(0);
                check(near(k.sx, 1) && near(k.sy, 0.5f), "girado y estirado: conserva la proporción que tenía (" + k.sx + ", " + k.sy + ")");
                mouse(down, 275, 350, true); // hasta el centro: no desaparece ni se deforma
                mouse(drag, 300, 250, true);
                check(Math.abs(live().sy) > 0.019f && Math.abs(live().sx / live().sy - 2) < 0.01f, "achicado al mínimo sigue en proporción");
                mouse(up, 300, 250, true);
                halt();
                break;
            case "interfaz": // barra de menús, avance de la descarga, versión y efectos
                ui(() -> Notice.progress("Descargando la versión nueva: 30 %", 0.3f, null));
                window("barra-30.png");
                ui(() -> Notice.progress("Descargando la versión nueva: 75 %", 0.75f, null));
                window("barra-75.png");
                boolean[] tap = new boolean[1];
                ui(() -> Notice.progress("Versión nueva lista: clic aquí para instalarla", 1, () -> tap[0] = true));
                window("barra-lista.png");
                ui(() -> ((Notice.Bar) field("noticeBar")).performClick());
                check(tap[0], "tocar la barra con la versión lista ofrece instalarla");
                ui(() -> Notice.progress(null, 0, null));
                check(Notice.Bar.loadColor(0) == 0xFFDE640A && Notice.Bar.loadColor(1) == 0xFF1E8A4F, "la barra va del naranja al verde");

                for (String m : new String[]{"Archivo", "Edición", "Insertar", "Ver", "Reproducir", "Teléfono", "Ayuda"}) {
                    menu(false, m);
                    if (m.equals("Archivo")) { menu(false, "Archivo", "Exportar"); window("menu-archivo.png"); }
                    if (m.equals("Edición")) window("menu-edicion.png");
                }
                key(KeyEvent.KEYCODE_ESCAPE);
                ui(() -> javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath());
                int n = shapes();
                draw(0);
                menu(true, "Edición", "Deshacer");
                check(shapes() == n, "Edición › Deshacer");
                menu(true, "Edición", "Rehacer");
                check(shapes() == n + 1, "Edición › Rehacer");
                check(!menu(false, "Insertar", "Convertir en símbolo").isEnabled(), "sin nada elegido, Convertir en símbolo está apagado");
                ui(() -> javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath());
                menu(true, "Edición", "Seleccionar todo");
                check(a.hasSel(), "Edición › Seleccionar todo");

                java.util.List<?> rows = (java.util.List<?>) field("fxRows");
                android.view.View body = (android.view.View) field("glowBody"), sign = (android.view.View) field("glowSign");
                check(body.getVisibility() == android.view.View.GONE, "los efectos parten minimizados");
                ui(sign::performClick);
                check(body.getVisibility() == android.view.View.VISIBLE, "+ muestra los controles del efecto");
                Thread.sleep(300);
                Field fb = rows.get(0).getClass().getDeclaredField("bar");
                fb.setAccessible(true);
                android.widget.SeekBar bar = (android.widget.SeekBar) fb.get(rows.get(0));
                ui(() -> {
                    float w = bar.getWidth(), h = bar.getHeight() / 2f;
                    bar.touch(MotionEvent.ACTION_DOWN, w * 0.3f, h);
                    bar.touch(MotionEvent.ACTION_MOVE, w * 0.5f, h);
                    bar.touch(MotionEvent.ACTION_UP, w * 0.5f, h);
                });
                MDoc.Shape g = a.doc().layers.get(0).keys.get(0).shapes.get(0);
                check(g.glowC != 0 && Math.abs(g.glowS - 40) < 2, "el deslizador prende el resplandor y cambia su tamaño (" + g.glowS + ")");
                ui(() -> {
                    android.view.View v = sign;
                    while (!(v instanceof android.widget.ScrollView)) v = v.getParentGroup();
                    ((android.widget.ScrollView) v).scrollTo(0, 420);
                });
                window("efectos.png");
                ui(() -> call("request", new JSONObject().put("op", "undo")));
                check(a.doc().layers.get(0).keys.get(0).shapes.get(0).glowC == 0, "y se deshace con un solo paso");
                ui(sign::performClick);
                check(body.getVisibility() == android.view.View.GONE, "− los esconde");
                for (int t : new int[]{Theme.DARK, Theme.FORMAL}) {
                    ui(() -> a.useTheme(t));
                    ui(() -> ((android.view.View) field("glowSign")).performClick());
                    menu(false, "Ver", "Tema de la interfaz");
                    window("tema-" + t + ".png");
                    ui(() -> javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath());
                }
                halt();
                break;
        }
    }
}
