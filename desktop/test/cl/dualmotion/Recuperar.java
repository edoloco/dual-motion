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
    // ---- ayudas de "edicion"
    static void zoom(float s, float tx, float ty) throws Exception {
        float[] v = {s, tx, ty};
        String[] n = {"s", "tx", "ty"};
        for (int i = 0; i < 3; i++) { Field f = StageView.class.getDeclaredField(n[i]); f.setAccessible(true); f.setFloat(field("stage"), v[i]); }
    }
    /** Cuadrado relleno de 100 x 100 con la esquina en (x, 100). */
    static MDoc.Shape box(float x) {
        MDoc.Shape r = new MDoc.Shape();
        float[][] c = {{x, 100}, {x + 100, 100}, {x + 100, 200}, {x, 200}};
        r.n = new float[24];
        for (int i = 0; i < 4; i++) for (int j = 0; j < 3; j++) { r.n[i * 6 + j * 2] = c[i][0]; r.n[i * 6 + j * 2 + 1] = c[i][1]; }
        r.closed = true; r.fill = 0xFFF57C1F; r.stroke = 0; r.width = 0;
        return r;
    }
    static MDoc.Key k0() { Render.use(a.doc()); return a.doc().layers.get(0).keys.get(0); }
    static String sel() throws Exception { return stageField("sel").toString(); }
    static String where(int i) { return "" + Render.bounds(k0().shapes.get(i)); }
    static boolean close(android.graphics.RectF b, float l, float t, float r, float d) {
        return Math.abs(b.left - l) < 2 && Math.abs(b.top - t) < 2 && Math.abs(b.right - r) < 2 && Math.abs(b.bottom - d) < 2;
    }
    static boolean at(int i, float l, float t, float r, float d) { return close(Render.bounds(k0().shapes.get(i)), l, t, r, d); }
    static void click(float x, float y) throws Exception { touch(MotionEvent.ACTION_DOWN, x, y); touch(MotionEvent.ACTION_UP, x, y); Thread.sleep(500); }
    static void drag(float x, float y, float x2, float y2) throws Exception {
        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_MOVE, (x + x2) / 2, (y + y2) / 2);
        touch(MotionEvent.ACTION_MOVE, x2, y2);
        touch(MotionEvent.ACTION_UP, x2, y2);
    }
    static void ctrl(int code) throws Exception { ui(() -> a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code, 0, true, false, false, '\0'))); }
    /** Botón derecho de verdad, apretado en un punto y soltado en otro. */
    static void right(float x, float y, float x2, float y2) throws Exception {
        float s = (Float) stageField("s"), tx = (Float) stageField("tx"), ty = (Float) stageField("ty");
        ui(() -> {
            java.awt.Component c = ((StageView) field("stage")).component();
            int[] ids = {java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_DRAGGED, java.awt.event.MouseEvent.MOUSE_RELEASED};
            for (int id : ids) c.dispatchEvent(new java.awt.event.MouseEvent(c, id, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON3_DOWN_MASK,
                    Math.round(tx + (id == ids[0] ? x : x2) * s), Math.round(ty + (id == ids[0] ? y : y2) * s), 1, false, 3));
        });
        Thread.sleep(300);
    }
    static javax.swing.JPopupMenu popup() {
        for (javax.swing.MenuElement e : javax.swing.MenuSelectionManager.defaultManager().getSelectedPath())
            if (e instanceof javax.swing.JPopupMenu) return (javax.swing.JPopupMenu) e;
        return null;
    }
    static String menu() {
        java.util.ArrayList<String> l = new java.util.ArrayList<>();
        if (popup() != null) for (java.awt.Component c : popup().getComponents()) l.add(((javax.swing.JMenuItem) c).getText());
        return l.toString();
    }
    static void pick(int i) throws Exception {
        ui(() -> ((javax.swing.JMenuItem) popup().getComponent(i)).doClick());
        ui(() -> javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath());
    }
    /** La pantalla entera, con los menús. */
    static void screen(String name) throws Exception {
        java.awt.Rectangle r = new java.awt.Rectangle(java.awt.Toolkit.getDefaultToolkit().getScreenSize());
        javax.imageio.ImageIO.write(new java.awt.Robot().createScreenCapture(r), "png", new File("desktop/build/test", name));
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
                check(shapes() == 4, "Suprimir con transformación libre y nada elegido no borra");
                ui(() -> a.keyTapped(0, 0)); // el punto del fotograma elige todo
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
                    a.keyTapped(0, 0);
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
            case "edicion": // cortar, copiar, pegar, botón derecho y transformar solo lo elegido
                ui(() -> {
                    a.submit(new JSONObject().put("op", "new"));
                    zoom(0.5f, 0, 50); // el mismo zoom en cualquier pantalla: las manijas se toman a tantos píxeles
                    for (int i = 0; i < 3; i++) a.submit(new JSONObject().put("op", "add").put("l", 0).put("f", 0).put("s", box(100 + i * 150).toJson()));
                    call("setTool", State.FREE);
                });
                click(150, 150);
                check(sel().equals("[0]"), "transformación libre: un toque elige solo esa figura (" + sel() + ")");
                photo("edicion-una.png");
                drag(200, 200, 250, 250); // su esquina de abajo a la derecha: del centro (150,150), al doble
                check(at(0, 50, 50, 250, 250), "y escala solo esa " + where(0));
                check(at(1, 250, 100, 350, 200) && at(2, 400, 100, 500, 200) && k0().identity(), "las demás y el fotograma quedan igual");
                ctrl(KeyEvent.KEYCODE_Z);
                check(at(0, 100, 100, 200, 200), "un solo Ctrl+Z lo deshace");
                drag(380, 80, 520, 220); // cuadro desde un lugar vacío
                check(sel().equals("[2]"), "arrastrar desde un lugar vacío elige con el cuadro (" + sel() + ")");
                drag(470, 150, 480, 170);
                check(at(2, 410, 120, 510, 220) && at(1, 250, 100, 350, 200), "adentro del cuadro se mueve solo lo elegido");
                ctrl(KeyEvent.KEYCODE_Z);
                ui(() -> a.keyTapped(0, 0));
                check(sel().equals("[0, 1, 2]"), "el punto del fotograma elige todo");
                photo("edicion-todo.png");
                drag(500, 200, 700, 250);
                check(near(k0().sx, 2) && near(k0().sy, 2), "y ahí se transforma el fotograma entero");
                ctrl(KeyEvent.KEYCODE_Z);

                click(300, 150);
                ctrl(KeyEvent.KEYCODE_X);
                check(k0().shapes.size() == 2 && at(1, 400, 100, 500, 200), "Ctrl+X corta lo elegido");
                ctrl(KeyEvent.KEYCODE_V);
                check(k0().shapes.size() == 3 && at(2, 250, 100, 350, 200) && sel().equals("[2]"), "Ctrl+V lo pega en su lugar y queda elegido");
                ctrl(KeyEvent.KEYCODE_C); ctrl(KeyEvent.KEYCODE_V);
                check(k0().shapes.size() == 4 && at(3, 270, 120, 370, 220), "copiado encima de sí mismo se corre un poco " + where(3));
                ctrl(KeyEvent.KEYCODE_Z); ctrl(KeyEvent.KEYCODE_Z);
                check(k0().shapes.size() == 2, "cada pegado se deshace de una vez");
                ui(() -> a.submit(new JSONObject().put("op", "xf").put("l", 0).put("f", 0).put("x", 40).put("r", 90).put("px", 300).put("py", 150)));
                ctrl(KeyEvent.KEYCODE_V);
                android.graphics.Matrix km = Render.matrix(MDoc.pose(a.doc().layers.get(0), 0), null);
                check(close(Render.boundsIn(k0().shapes.get(2), km), 250, 100, 350, 200), "en un fotograma girado también cae en su lugar");
                ctrl(KeyEvent.KEYCODE_Z); ctrl(KeyEvent.KEYCODE_Z);

                ui(() -> a.keyTapped(0, 0));
                ctrl(KeyEvent.KEYCODE_X);
                check(k0().shapes.isEmpty(), "con el fotograma elegido, Ctrl+X corta su contenido");
                ctrl(KeyEvent.KEYCODE_V);
                check(k0().shapes.size() == 2, "y Ctrl+V pega el fotograma, como antes");

                ui(() -> call("setTool", State.PENCIL));
                right(450, 150, 450, 150);
                check(a.st().tool == State.SEL && sel().equals("[1]"), "el botón derecho elige lo que está bajo el mouse");
                check(menu().equals("[Cortar, Copiar, Pegar]"), "y abre el menú " + menu());
                screen("edicion-menu.png");
                pick(1);
                right(600, 300, 600, 300);
                pick(2);
                check(k0().shapes.size() == 3 && at(2, 550, 250, 650, 350), "Pegar desde el menú lo deja donde está el mouse " + where(2));
                float was = (Float) stageField("tx");
                right(600, 300, 660, 300);
                check(menu().equals("[]") && Math.abs((Float) stageField("tx") - was) > 10, "arrastrar con el botón derecho sigue moviendo la mesa");

                // un objeto (texto) girado: se guarda, se toca y su cuadro gira con él
                ui(() -> {
                    a.submit(new JSONObject().put("op", "new"));
                    MDoc.Shape x = new MDoc.Shape();
                    x.txt = "Hola"; x.tsize = 60; x.fill = 0xFF1565C0; x.stroke = 0; x.n = new float[]{300, 300, 300, 300, 300, 300};
                    a.submit(new JSONObject().put("op", "add").put("l", 0).put("f", 0).put("s", x.toJson()));
                    a.submit(new JSONObject().put("op", "add").put("l", 0).put("f", 0).put("s", box(100).toJson()));
                    call("setTool", State.FREE);
                });
                android.graphics.RectF tb = Render.bounds(k0().shapes.get(0));
                click(tb.centerX(), tb.centerY());
                float hs = (Float) stageField("s"), hd = a.getResources().getDisplayMetrics().density, hy = tb.top - 30 * hd / hs;
                drag(tb.centerX(), hy, tb.centerX() + tb.centerY() - hy, tb.centerY()); // la manija de giro, un cuarto de vuelta
                MDoc.Shape tx = k0().shapes.get(0);
                check(tx.m != null && near(tx.m[1], 1) && near(tx.m[2], -1), "un texto gira solo, sin el resto");
                android.graphics.RectF tr = Render.bounds(tx);
                check(Math.abs(tr.width() - tb.height()) < 1 && Math.abs(tr.centerX() - tb.centerX()) < 1, "alrededor de su centro");
                check(Render.hit(tx, tr.centerX(), tr.top + 5, 0, Render.HIT_FILL) && !Render.hit(tx, tb.left + 3, tb.centerY(), 0, Render.HIT_FILL), "se toca donde se ve");
                MDoc.Shape again = MDoc.Shape.from(new JSONObject(tx.toJson().toString()));
                check(java.util.Arrays.equals(again.m, tx.m), "y el giro queda en el archivo");
                photo("edicion-texto.png");

                // un símbolo girado y estirado por su cuenta: se edita y se separa donde se ve, y no se pega dentro de sí mismo
                ui(() -> {
                    a.submit(new JSONObject().put("op", "new"));
                    for (int i = 0; i < 2; i++) a.submit(new JSONObject().put("op", "add").put("l", 0).put("f", 0).put("s", box(200 + i * 300).toJson()));
                    a.submit(new JSONObject().put("op", "toSym").put("l", 0).put("f", 0).put("is", new JSONArray().put(0)).put("id", "yprueba"));
                    MDoc.Shape in = k0().shapes.get(0).copy();
                    android.graphics.Matrix g = new android.graphics.Matrix();
                    g.setScale(2, 1, 250, 150); g.postRotate(90, 250, 150);
                    in.transform(g);
                    a.submit(new JSONObject().put("op", "set").put("l", 0).put("f", 0).put("is", new JSONArray().put(0)).put("ss", new JSONArray().put(in.toJson())));
                    call("setTool", State.SEL);
                });
                check(at(0, 200, 50, 300, 250), "un símbolo girado y estirado " + where(0));
                click(250, 70);
                ctrl(KeyEvent.KEYCODE_C);
                touch(MotionEvent.ACTION_DOWN, 250, 70); touch(MotionEvent.ACTION_UP, 250, 70);
                touch(MotionEvent.ACTION_DOWN, 250, 70); touch(MotionEvent.ACTION_UP, 250, 70);
                check(a.st().inSymbol(), "doble toque entra a editarlo");
                click(250, 70);
                check(sel().equals("[0]"), "y por dentro se toca donde se ve");
                photo("edicion-simbolo.png");
                ctrl(KeyEvent.KEYCODE_V);
                check(a.doc().symbol("yprueba").layers.get(0).keys.get(0).shapes.size() == 1, "no se puede pegar dentro de sí mismo");
                ui(() -> { a.exitSymbol(); a.submit(new JSONObject().put("op", "breakApart").put("l", 0).put("f", 0).put("is", new JSONArray().put(0))); });
                check(!k0().shapes.get(0).isInst() && at(0, 200, 50, 300, 250), "separado queda igual " + where(0));

                // en medio de una interpolación: se crea el clave y lo elegido sigue elegido
                ui(() -> {
                    a.submit(new JSONObject().put("op", "new"));
                    for (int i = 0; i < 2; i++) a.submit(new JSONObject().put("op", "add").put("l", 0).put("f", 0).put("s", box(100 + i * 200).toJson()));
                    a.submit(new JSONObject().put("op", "key").put("l", 0).put("f", 10));
                    a.submit(new JSONObject().put("op", "xf").put("l", 0).put("f", 10).put("x", 100));
                    a.submit(new JSONObject().put("op", "tween").put("l", 0).put("f", 0).put("on", true));
                    a.select(0, 5);
                });
                click(200, 150);
                drag(170, 130, 170, 180);
                MDoc.Key mid = a.doc().layers.get(0).keys.get(5);
                check(mid != null && sel().equals("[0]") && close(Render.bounds(mid.shapes.get(0)), 100, 150, 200, 250)
                        && close(Render.bounds(mid.shapes.get(1)), 300, 100, 400, 200), "en una interpolación crea ahí el clave y sigue elegido");
                halt();
                break;
        }
    }
}
