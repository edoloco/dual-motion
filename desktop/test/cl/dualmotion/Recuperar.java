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
        if (!ok) {
            try { photo("mal.png"); } catch (Exception ignored) { }
            Runtime.getRuntime().halt(1);
        }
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
    // ---- ayudas de "largo"
    static Object tlField(String n) throws Exception { Field f = TimelineView.class.getDeclaredField(n); f.setAccessible(true); return f.get(field("tl")); }
    static int tlCells() throws Exception { return (((TimelineView) field("tl")).getWidth() - (Integer) tlField("nameW")) / (Integer) tlField("cellW"); }
    static int lastFrame() throws Exception { return (int) ((Float) tlField("scrollX") / (Integer) tlField("cellW")) + tlCells(); }
    static void tlTouch(int action, float x, float y) throws Exception {
        long now = System.currentTimeMillis();
        ui(() -> ((TimelineView) field("tl")).onTouchEvent(MotionEvent.obtain(now, now, action, x, y, 0)));
    }
    /** Arrastra la grilla dx píxeles; con hold > 0, lleva el cabezal por la regla hasta el borde y espera ahí esos ms. */
    static void tlDrag(float dx, int hold) throws Exception {
        float w = ((TimelineView) field("tl")).getWidth(), x = hold > 0 ? (Integer) tlField("nameW") + 40 : w - 30, y = hold > 0 ? 5 : (Integer) tlField("headerH") + 60;
        float x2 = hold > 0 ? w - 3 : x + dx;
        tlTouch(MotionEvent.ACTION_DOWN, x, y);
        tlTouch(MotionEvent.ACTION_MOVE, x2, y);
        Thread.sleep(hold);
        tlTouch(MotionEvent.ACTION_UP, x2, y);
    }
    /** Clic en la regla, cerca de la derecha. */
    static void tlClick() throws Exception {
        float w = ((TimelineView) field("tl")).getWidth();
        tlTouch(MotionEvent.ACTION_DOWN, w - 100, 5);
        tlTouch(MotionEvent.ACTION_UP, w - 100, 5);
    }
    // ---- ayudas de "fotogramas"
    /** Mouse de verdad en la línea de tiempo: aprieta en un fotograma, pasa por el medio y suelta en otro (todo desde 0). */
    static void tlMouse(int button, int l, int f, int l2, int f2, boolean shift) throws Exception {
        int nameW = (Integer) tlField("nameW"), cw = (Integer) tlField("cellW"), hh = (Integer) tlField("headerH"), rh = (Integer) tlField("rowH");
        float sx = (Float) tlField("scrollX");
        int x = Math.round(nameW + (f + 0.5f) * cw - sx), y = hh + l * rh + rh / 2, x2 = Math.round(nameW + (f2 + 0.5f) * cw - sx), y2 = hh + l2 * rh + rh / 2;
        int mask = (button == 1 ? java.awt.event.InputEvent.BUTTON1_DOWN_MASK : button == 2 ? java.awt.event.InputEvent.BUTTON2_DOWN_MASK : java.awt.event.InputEvent.BUTTON3_DOWN_MASK)
                | (shift ? java.awt.event.InputEvent.SHIFT_DOWN_MASK : 0);
        int[][] ev = x == x2 && y == y2 ? new int[][]{{501, x, y}, {502, x, y}}
                : new int[][]{{501, x, y}, {506, (x + x2) / 2, (y + y2) / 2}, {506, x2, y2}, {502, x2, y2}};
        ui(() -> {
            java.awt.Component c = ((TimelineView) field("tl")).component();
            for (int[] e : ev) c.dispatchEvent(new java.awt.event.MouseEvent(c, e[0], System.currentTimeMillis(), mask, e[1], e[2], 1, false, button));
        });
        Thread.sleep(250);
    }
    /** Clic en el nombre de una capa. */
    static void tlName(int l) throws Exception {
        int y = (Integer) tlField("headerH") + l * (Integer) tlField("rowH") + (Integer) tlField("rowH") / 2;
        ui(() -> {
            java.awt.Component c = ((TimelineView) field("tl")).component();
            for (int id : new int[]{501, 502})
                c.dispatchEvent(new java.awt.event.MouseEvent(c, id, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 12, y, 1, false, 1));
        });
        Thread.sleep(500); // dos clics seguidos serían "renombrar"
    }
    /**
     * Sin Robot a propósito: solo el último paso ("teclas") lo usa. Después de una tecla de Robot, Windows no pone al frente
     * la ventana del programa que se abre en seguida, y las teclas del paso siguiente se pierden.
     */
    static void shiftF5() throws Exception { ui(() -> a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F5, 0, false, true, false, '\0'))); }
    static String range() throws Exception { return java.util.Arrays.toString(((TimelineView) field("tl")).range()); }
    /** Claves de una capa, con cuántas formas tiene cada uno, y su largo. */
    static String row(int l) {
        MDoc.Layer L = a.doc().layers.get(l);
        StringBuilder b = new StringBuilder();
        for (java.util.Map.Entry<Integer, MDoc.Key> e : L.keys.entrySet()) b.append(e.getKey()).append(':').append(e.getValue().shapes.size()).append(' ');
        return b + "de " + L.len;
    }
    // ---- ayudas de "pelicula"
    static JSONObject op(String n, Object... kv) throws Exception {
        JSONObject o = new JSONObject().put("op", n);
        for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        return o;
    }
    static Movie mv() throws Exception { return (Movie) field("movie"); }
    static int[] pixels(MDoc d, int f) {
        Bitmap b = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
        android.graphics.Paint w = new android.graphics.Paint();
        w.setColor(0xFFFFFFFF);
        Render.fitted(new Canvas(b), d, f, new android.graphics.RectF(0, 0, 320, 180), w);
        return b.awt().getRGB(0, 0, 320, 180, null, 0, 320);
    }
    /** "sí" si en la vista previa se ve un dibujo (algo naranjo sobre el escenario). */
    static String moviePixels() throws Exception {
        android.view.View v = (android.view.View) field("previewView");
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        for (int p : b.awt().getRGB(0, 0, b.getWidth(), b.getHeight(), null, 0, b.getWidth())) if (p == 0xFFF57C1F) return "sí";
        return "";
    }
    static java.util.Map<String, String> scenes(File files) throws Exception {
        java.util.TreeMap<String, String> m = new java.util.TreeMap<>();
        for (String id : new String[]{"e1", "e2", "e3"}) m.put(id, new JSONObject(java.nio.file.Files.readString(new File(files, "escenas/" + id + ".json").toPath())).getJSONArray("layers").toString());
        return m;
    }
    /** La película fotograma a fotograma, a 24 por segundo, desde los archivos de sus escenas. */
    static java.util.List<int[]> frames(File files) throws Exception {
        java.util.ArrayList<int[]> l = new java.util.ArrayList<>();
        for (String id : mv().order) {
            MDoc d = new MDoc();
            try (java.io.Reader r = java.nio.file.Files.newBufferedReader(new File(files, "escenas/" + id + ".json").toPath())) { d.loadStream(r); }
            // a otra velocidad los intermedios nuevos no existen en la original: null
            for (int f = 0; f < d.length() * 24 / d.fps; f++) l.add(f * d.fps % 24 == 0 ? pixels(d, f * d.fps / 24) : null);
        }
        return l;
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
    static MDoc.Layer layer0() { return a.doc().layers.get(0); }
    /** El fotograma 1 a tamaño real. */
    static int[] big(MDoc d) {
        Bitmap b = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFFFFFFFF);
        Render.frame(new Canvas(b), d, 0, true, false, 1);
        return b.awt().getRGB(0, 0, 1280, 720, null, 0, 1280);
    }
    /** La mayor diferencia de color entre dos imágenes. */
    static int gap(int[] p, int[] q) {
        int m = 0;
        for (int i = 0; i < p.length; i++) for (int s = 0; s < 24; s += 8) m = Math.max(m, Math.abs((p[i] >> s & 255) - (q[i] >> s & 255)));
        return m;
    }
    static int pixel(int x, int y) { return big(a.doc())[y * 1280 + x]; }
    static boolean dark(int x, int y) { return pixel(x, y) == 0xFF000000; }
    static MDoc reopen() throws Exception {
        MDoc d = new MDoc();
        d.loadStream(new java.io.StringReader(DocIO.capture(a.doc(), null).asString()));
        return d;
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
    /** Una tecla apretada y soltada de verdad (Robot): pasa por la ventana y los menús. */
    static void press(int vk, boolean shift) throws Exception {
        java.awt.Robot r = new java.awt.Robot();
        if (shift) r.keyPress(java.awt.event.KeyEvent.VK_SHIFT);
        r.keyPress(vk); r.keyRelease(vk);
        if (shift) r.keyRelease(java.awt.event.KeyEvent.VK_SHIFT);
        Thread.sleep(250);
        ui(() -> { });
    }
    /** Claves de la capa 0, su largo y dónde está el cabezal (desde 0). */
    static String keys() { MDoc.Layer L = a.doc().layers.get(0); return L.keys.keySet() + " de " + L.len + ", en " + a.st().frame; }
    static void halt() { System.out.flush(); Runtime.getRuntime().halt(0); }

    /** Si un paso se cae, se ve por qué y termina (con la ventana abierta, el programa quedaba esperando para siempre). */
    public static void main(String[] args) {
        try { run(args); }
        catch (Throwable e) { e.printStackTrace(System.out); System.out.flush(); Runtime.getRuntime().halt(1); }
    }

    private static void run(String[] args) throws Exception {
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
            case "efectos": { // resplandor y sombra de la capa: parejos para todo lo que tenga; los de un objeto siguen valiendo
                ui(() -> {
                    a.submit(op("new"));
                    a.submit(op("add", "l", 0, "f", 0, "s", box(200).toJson()));
                    a.submit(op("add", "l", 0, "f", 0, "s", box(600).toJson()));
                    call("cmd", "selAll");
                });
                android.view.View layB = (android.view.View) field("fxLayBtn"), selB = (android.view.View) field("fxSelBtn");
                ui(() -> call("toggleFx", false));
                check(layer0().fx.shadC != 0 && !layer0().keys.get(0).shapes.get(0).hasFx(), "de fábrica el panel le pone la sombra a la capa, no a los objetos");
                check(a.hasSel(), "y lo elegido sigue elegido");
                ui(() -> a.submit(op("layer", "l", 0, "fx", new JSONObject().put("shadow", new JSONObject().put("c", 0xFF000000).put("s", 0).put("d", 40).put("a", 180)))));
                check(dark(320, 150) && dark(720, 150), "los dos objetos llevan la misma sombra");
                ui(() -> a.submit(op("add", "l", 0, "f", 0, "s", box(1000).toJson())));
                check(dark(1120, 150), "lo que se dibuja después también");
                ui(() -> a.submit(op("xf", "l", 0, "f", 0, "r", 90, "sx", 1, "sy", 1, "px", 650, "py", 150)));
                check(dark(720, 150) && !dark(650, 220), "con el clave girado la sombra cae para el mismo lado");
                ui(() -> { call("request", op("undo")); call("request", op("undo")); });
                check(shapes() == 2 && dark(720, 150), "deshacer no toca el efecto");

                // un objeto con su propia sombra (así vienen los proyectos antiguos)
                ui(() -> {
                    MDoc.Shape own = box(600);
                    own.shadC = 0xFF0000FF; own.shadS = 0; own.shadD = 40; own.shadA = 90;
                    a.submit(op("set", "l", 0, "f", 0, "is", new JSONArray().put(1), "ss", new JSONArray().put(own.toJson())));
                });
                check(dark(320, 150) && !dark(720, 150) && pixel(650, 220) == 0xFF0000FF, "el que tiene su propia sombra usa la suya, sin la de la capa");
                MDoc back = reopen();
                check(back.layers.get(0).fx.sameFx(layer0().fx) && back.layers.get(0).keys.get(0).shapes.get(1).shadC == 0xFF0000FF
                        && java.util.Arrays.equals(big(back), big(a.doc())), "se guarda y se abre igual");
                ui(() -> a.submit(op("layer", "l", 0, "fx", new JSONObject().put("shadow", new JSONObject().put("c", 0)))));
                check(!dark(320, 150) && pixel(650, 220) == 0xFF0000FF, "sin efecto en la capa, el del objeto queda como siempre");

                // resplandor: donde se enciman las figuras no se acumula
                ui(() -> { a.submit(op("new")); a.submit(op("add", "l", 0, "f", 0, "s", box(600).toJson()));
                    a.submit(op("layer", "l", 0, "fx", new JSONObject().put("glow", new JSONObject().put("c", 0xFF0000FF).put("s", 30).put("i", 1)))); });
                int[] one = big(a.doc());
                ui(() -> { for (int i = 0; i < 4; i++) a.submit(op("add", "l", 0, "f", 0, "s", box(600).toJson())); });
                int[] five = big(a.doc());
                check(gap(one, five) <= 10, "cinco figuras encimadas brillan lo mismo que una (diferencia " + gap(one, five) + " de 255)");
                check(pixel(590, 150) != 0xFFFFFFFF && pixel(400, 150) == 0xFFFFFFFF, "y el resplandor se ve alrededor (" + Integer.toHexString(pixel(590, 150)) + ")");
                MDoc.Shape solo = box(600);
                solo.glowC = 0xFF0000FF; solo.glowS = 30;
                MDoc alone = new MDoc();
                alone.apply(op("add", "l", 0, "f", 0, "s", solo.toJson()));
                int worst = gap(big(alone), one);
                check(worst <= 10, "el mismo efecto se ve igual en la capa que en el objeto (diferencia máxima " + worst + " de 255)");

                // dentro de un símbolo y al separarlo
                ui(() -> {
                    a.submit(op("new"));
                    a.submit(op("add", "l", 0, "f", 0, "s", box(600).toJson()));
                    a.submit(op("toSym", "l", 0, "f", 0, "is", new JSONArray().put(0), "id", "sfx"));
                    a.submit(op("layer", "l", 0, "sym", "sfx", "fx", new JSONObject().put("shadow", new JSONObject().put("c", 0xFF000000).put("s", 0).put("d", 40).put("a", 180))));
                });
                check(dark(720, 150), "la capa de un símbolo también puede tener sombra");
                ui(() -> a.submit(op("breakApart", "l", 0, "f", 0, "is", new JSONArray().put(0))));
                check(dark(720, 150), "y al separarlo no se pierde");

                // unir escenas: una capa con sombra y otra sin sombra no comparten fila
                MDoc plain = new MDoc(), lit2 = new MDoc();
                for (MDoc q : new MDoc[]{plain, lit2}) q.apply(op("add", "l", 0, "f", 0, "s", box(600).toJson()));
                lit2.apply(op("layer", "l", 0, "fx", new JSONObject().put("shadow", new JSONObject().put("c", 0xFF000000))));
                Join jn = new Join("unida", 1280, 720, plain.fps);
                jn.add(plain); jn.add(lit2); jn.add(lit2);
                MDoc un = jn.done();
                int withFx = 0;
                for (MDoc.Layer ul : un.layers) if (ul.fx.hasFx()) withFx++;
                check(un.layers.size() == 2 && withFx == 1, "al unir escenas cada capa conserva su efecto");

                // la mesa: lo que se ve mientras se mueve y lo guardado como imagen son iguales
                ui(() -> {
                    a.submit(op("new"));
                    for (int i = 0; i < 4; i++) a.submit(op("add", "l", 0, "f", 0, "s", box(250 + i * 130).toJson()));
                    a.submit(op("layer", "l", 0, "fx", new JSONObject().put("glow", new JSONObject().put("c", 0xC0FF2020).put("s", 30).put("i", 2))
                            .put("shadow", new JSONObject().put("c", 0xBF000000).put("s", 12).put("d", 45).put("a", 120))));
                });
                Bitmap[] shot = new Bitmap[2];
                for (int i = 0; i < 2; i++) { // 0 = recién cambiado (se dibuja en vivo), 1 = ya guardado como imagen
                    final int n2 = i;
                    ui(() -> {
                        StageView v = (StageView) field("stage");
                        if (n2 == 0) { java.lang.reflect.Method dc = StageView.class.getDeclaredMethod("dropCache"); dc.setAccessible(true); dc.invoke(v); }
                        shot[n2] = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
                        v.draw(new Canvas(shot[n2]));
                    });
                    Thread.sleep(600);
                }
                for (int i = 0; i < 2; i++) javax.imageio.ImageIO.write(shot[i].awt(), "png", new File("desktop/build/test", "efectos-mesa-" + i + ".png"));
                int far = 0;
                for (int y = 0; y < shot[0].getHeight(); y += 2) for (int x = 0; x < shot[0].getWidth(); x += 2)
                    for (int s = 0; s < 24; s += 8) far = Math.max(far, Math.abs((shot[0].getPixel(x, y) >> s & 255) - (shot[1].getPixel(x, y) >> s & 255)));
                check(stageField("cacheKey") != null && far <= 12, "la mesa muestra lo mismo en vivo que desde la imagen guardada (diferencia " + far + ")");
                long t0 = System.nanoTime();
                for (int i = 0; i < 20; i++) big(a.doc());
                System.out.println("  un fotograma con los dos efectos: " + (System.nanoTime() - t0) / 20_000_000 + " ms");
                ui(() -> { layB.performClick(); ((android.view.View) field("glowSign")).performClick(); ((android.view.View) field("shadSign")).performClick(); });
                ui(() -> {
                    android.view.View v = layB;
                    while (!(v instanceof android.widget.ScrollView)) v = v.getParentGroup();
                    ((android.widget.ScrollView) v).scrollTo(0, 420);
                });
                window("efectos-capa.png");
                photo("efectos-capa-mesa.png");
                ui(selB::performClick);
                check(!layer0().keys.get(0).shapes.get(0).hasFx(), "cambiar de «capa» a «elegido» no cambia el dibujo");
                halt();
                break;
            }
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

                check("1 de enero de 2027".equals(MotionActivity.versionDate("0.270101.2314")) && MotionActivity.versionDate("dev").isEmpty(),
                        "la fecha de la actualización sale de su número");
                for (String m : new String[]{"Archivo", "Edición", "Insertar", "Ver", "Reproducir", "Teléfono", "Ayuda"}) {
                    menu(false, m);
                    if (m.equals("Archivo")) { menu(false, "Archivo", "Exportar"); window("menu-archivo.png"); }
                    if (m.equals("Edición")) window("menu-edicion.png");
                }
                key(KeyEvent.KEYCODE_ESCAPE);
                ui(() -> javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath());
                ui(() -> a.submit(new JSONObject().put("op", "new"))); // sin lo que dejaron los pasos anteriores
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
                menu(true, "Edición", "Cortar");
                check(shapes() == n, "Edición › Cortar");
                menu(true, "Edición", "Pegar");
                check(shapes() == n + 1, "Edición › Pegar");
                menu(true, "Edición", "Seleccionar todo");

                ui(() -> ((android.view.View) field("fxSelBtn")).performClick()); // el efecto de un objeto, como siempre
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
                MDoc.Shape lit = a.doc().layers.get(0).keys.get(0).shapes.get(0);
                check(lit.glowC != 0 && Math.abs(lit.glowS - 40) < 2, "el deslizador prende el resplandor y cambia su tamaño (" + lit.glowS + ")");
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
            case "dibujo": // Mayús al dibujar figuras, pincel liso y las dos opciones del lápiz
                ui(() -> { a.submit(new JSONObject().put("op", "new")); a.st().stroke = 0xFF000000; a.st().fill = 0xFFFFD2AD; a.st().width = 3; });
                zoom(0.5f, 0, 50); // el mismo zoom en cualquier pantalla: el mouse cae en píxeles enteros
                down = java.awt.event.MouseEvent.MOUSE_PRESSED; drag = java.awt.event.MouseEvent.MOUSE_DRAGGED; up = java.awt.event.MouseEvent.MOUSE_RELEASED;
                for (int t : new int[]{State.OVAL, State.RECT}) {
                    ui(() -> call("setTool", t));
                    mouse(down, 300, 250, true); mouse(drag, 360, 230, true); mouse(drag, 180, 210, true); mouse(up, 180, 210, true);
                    MDoc.Shape q = last();
                    android.graphics.RectF b = Render.bounds(q);
                    check(Math.abs(b.width() - b.height()) < 0.5f && near(b.right - 1.5f, sceneX(300)), State.NAMES[t] + " con Mayús: mismo ancho que alto (" + b.width() + " x " + b.height() + ")");
                    mouse(down, 400, 250, false); mouse(drag, 520, 290, false); mouse(up, 520, 290, false);
                    b = Render.bounds(last());
                    check(b.width() > b.height() * 2, "sin Mayús sigue libre");
                }
                ui(() -> call("setTool", State.LINE));
                mouse(down, 100, 100, true); mouse(drag, 200, 108, true); mouse(up, 200, 108, true);
                check(last().n[1] == last().n[7], "línea con Mayús: derecha");
                ui(() -> call("setTool", State.OVAL));
                mouse(down, 50, 300, false); mouse(drag, 150, 330, false);
                ui(() -> a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.fromAwt(java.awt.event.KeyEvent.VK_SHIFT), 0, false, true, false, '\0')));
                android.graphics.RectF lb = Render.bounds((MDoc.Shape) stageField("temp"));
                check(Math.abs(lb.width() - lb.height()) < 0.5f, "apretar Mayús a medio dibujar se nota al tiro");
                mouse(up, 150, 330, true);
                photo("mayus.png");

                clean(State.BRUSH, 2);
                ui(() -> a.st().fill = 0xFF000000);
                stroke(60, 60, 130, 120, 190, 180, 200, 250, 215, 290);
                stroke(360, 60, 300, 40, 200, 70, 215, 100, 330, 80, 330, 140, 250, 190, 390, 250, 350, 275, 420, 275, 500, 230, 500, 150, 420, 90, 415, 50);
                stroke(100, 165, 170, 165, 245, 140);
                check(shapes() == 2, "el pincel sigue uniendo los trazos del mismo color");
                check(last().count() < 120, "el pincel deja pocos nodos (" + last().count() + ")");
                photo("pincel.png");

                clean(State.RECT, 3);
                mouse(down, 100, 80, false); mouse(drag, 300, 200, false); mouse(up, 300, 200, false);
                ui(() -> { a.st().width = 8; call("setTool", State.ERASER); });
                stroke(140, 60, 260, 220);
                android.graphics.RectF er = new android.graphics.RectF();
                for (MDoc.Shape z : a.doc().layers.get(0).keys.get(0).shapes) if (z.fill != 0) er.union(Render.bounds(z));
                float m = 1 + 0.6f / (Float) stageField("s"); // el mouse cae en píxeles enteros: con la mesa chica, más margen
                check(Math.abs(er.left - 100) < m && Math.abs(er.top - 80) < m && Math.abs(er.right - 300) < m && Math.abs(er.bottom - 200) < m, "borrar por el medio de un rectángulo no le come las esquinas (" + er + ")");
                er = new android.graphics.RectF(200, 140, 200, 140);
                for (MDoc.Shape z : a.doc().layers.get(0).keys.get(0).shapes) er.union(Render.bounds(z));
                check(er.left > 98 - m && er.top > 78 - m && er.right < 302 + m && er.bottom < 202 + m, "ni le deja rulos en el borde (" + er + ")");
                photo("borrar.png");

                clean(State.PENCIL, 12);
                oval(300, 180, 180, 90, 3, 357, 4);
                check(!last().closed, "lápiz sin opciones: la línea queda abierta");
                clean(State.PENCIL, 12);
                ui(() -> call("setPencilOpts", true, false));
                oval(300, 180, 180, 90, 3, 357, 4);
                photo("unir.png");
                check(shapes() == 1 && last().closed && last().fill == 0, "unir puntos: la figura queda cerrada, sin relleno");
                clean(State.PENCIL, 4);
                stroke(100, 300, 200, 100); stroke(204, 104, 300, 300); check(shapes() == 1 && !last().closed, "unir puntos: dos líneas pasan a ser una");
                stroke(304, 296, 106, 303); check(shapes() == 1 && last().closed, "y la tercera cierra el triángulo");
                ui(() -> a.submit(new JSONObject().put("op", "undo")));
                check(shapes() == 1 && !last().closed, "un solo deshacer quita la última línea");
                stroke(500, 100, 600, 200); check(shapes() == 2, "lejos no se une");
                clean(State.PENCIL, 4);
                mouse(down, 200, 100, false); mouse(drag, 300, 100, false); mouse(up, 400, 100, false);
                mouse(down, 400, 100, false); mouse(drag, 300, 190, false); mouse(up, 200, 100, false);
                check(shapes() == 1 && last().closed && last().count() > 2, "una línea y un arco se cierran (" + last().count() + " nodos)");
                photo("triangulo.png");

                clean(State.PENCIL, 5);
                mesa(0.8f, 0, 50); // muy chica en la pantalla, una figura no se estiliza
                ui(() -> call("setPencilOpts", false, true));
                oval(110, 110, 62, 57, 0, 350, 5);
                MDoc.Shape c = last();
                check(c.closed && c.count() > 2 && round(c) < 0.06f, "estilizar: círculo (" + round(c) + ", " + c.count() + " nodos)");
                check(round(c) > 0.0005f, "pero no perfecto");
                stroke(220, 60, 340, 55, 345, 160, 225, 165, 222, 66); check(last().closed && last().count() < 14, "estilizar: cuadrado (" + last().count() + " nodos)");
                stroke(400, 170, 460, 50, 520, 165, 408, 172); check(last().closed && last().count() < 12, "estilizar: triángulo (" + last().count() + " nodos)");
                oval(160, 270, 110, 45, 0, 355, 5); check(last().closed, "estilizar: óvalo");
                stroke(320, 250, 520, 256); float alto = Render.bounds(last()).height() - last().width;
                check(!last().closed && alto < 2, "estilizar: recta (se aparta " + alto + ")");
                stroke(320, 330, 370, 290, 420, 330, 470, 290, 520, 330); check(!last().closed, "un zigzag sigue siendo un zigzag");
                photo("estilizar.png");
                ui(() -> {
                    javax.swing.JFrame w = (javax.swing.JFrame) SwingUtilities.getWindowAncestor(((StageView) field("stage")).component());
                    java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(w.getWidth(), w.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
                    w.getContentPane().paint(im.createGraphics());
                    javax.imageio.ImageIO.write(im, "png", new File("desktop/build/test/ventana.png"));
                });
                // con la mesa chica, media y grande, y todas las opciones: el lápiz no se cae ni pierde el trazo
                for (float z : new float[]{0.15f, 0.5f, 1.2f}) for (int op = 0; op < 4; op++) {
                    boolean j = (op & 1) != 0, e = (op & 2) != 0;
                    clean(State.PENCIL, 4);
                    ui(() -> call("setPencilOpts", j, e));
                    mesa(z, 60, 60);
                    oval(110, 110, 62, 57, 0, 350, 3);
                    stroke(220, 130, 300, 60, 340, 130);
                    check(shapes() == 2 || j && shapes() == 1, "lápiz con la mesa al " + Math.round(z * 100) + " %" + (j ? ", uniendo" : "") + (e ? ", estilizando" : ""));
                }
                halt();
                break;
            case "largo": { // la línea de tiempo del PC no tiene límite de fotogramas
                ui(() -> a.submit(new JSONObject().put("op", "new")));
                ui(() -> a.select(0, 80));
                key(KeyEvent.KEYCODE_F7);
                check(a.doc().length() == 81, "la película llega al fotograma 81");
                for (int i = 0; i < 20; i++) tlDrag(-1000, 0);
                check(lastFrame() > 1000, "arrastrando la línea de tiempo se ve más allá del 141 (se ve hasta el " + lastFrame() + ")");
                window("largo.png");
                tlClick();
                check(a.st().frame > 1000, "y ahí se puede poner el cabezal (" + (a.st().frame + 1) + ")");
                int far = a.st().frame;
                key(KeyEvent.KEYCODE_F7);
                check(a.doc().length() == far + 1, "F7 crea el clave en el fotograma " + (far + 1));
                ui(() -> a.select(0, 0));
                tlDrag(5000, 3000);
                check(a.st().frame > 30 + tlCells(), "con el cabezal en el borde, sigue avanzando solo (" + (a.st().frame + 1) + ")");
                int stop = a.st().frame;
                Thread.sleep(400);
                check(a.st().frame == stop, "y al soltar se detiene");
                halt();
                break;
            }
            case "pelicula": // ver la película desde Escenas (también con una escena dañada) y unir las escenas
                ui(() -> {
                    JSONObject o = new JSONObject();
                    a.submit(op("new"));
                    a.submit(op("fps", "v", 12)); // escena 1, a 12 fps: interpolación, un símbolo que se mueve y una capa oculta
                    a.submit(op("add", "l", 0, "f", 0, "s", box(100).toJson()));
                    a.submit(op("toSym", "l", 0, "f", 0, "is", new JSONArray().put(0), "id", "sprueba"));
                    a.submit(op("key", "l", 0, "f", 4, "sym", "sprueba"));
                    a.submit(op("xf", "l", 0, "f", 4, "x", 0, "y", 200, "sym", "sprueba"));
                    a.submit(op("frame", "l", 0, "f", 6, "sym", "sprueba"));
                    a.submit(op("key", "l", 0, "f", 11));
                    a.submit(op("xf", "l", 0, "f", 11, "x", 600, "y", 0, "r", 40));
                    a.submit(op("tween", "l", 0, "f", 0, "on", true));
                    a.submit(op("layerAdd", "at", 0));
                    a.submit(op("add", "l", 0, "f", 0, "s", box(900).toJson()));
                    a.submit(op("frame", "l", 0, "f", 14));
                    a.submit(op("layer", "l", 0, "vis", false));
                    call("sceneAction", new JSONObject().put("a", "new"));
                    a.submit(op("fps", "v", 24)); // escena 2: dos capas, y la de arriba termina antes
                    a.submit(op("add", "l", 0, "f", 0, "s", box(500).toJson()));
                    a.submit(op("frame", "l", 0, "f", 23));
                    a.submit(op("layerAdd", "at", 0));
                    a.submit(op("layer", "l", 0, "name", "personaje"));
                    a.submit(op("add", "l", 0, "f", 0, "s", box(550).toJson()));
                    a.submit(op("frame", "l", 0, "f", 9));
                    a.submit(op("sndAdd", "id", "sonido1", "name", "Golpe", "dur", 5000));
                    a.submit(op("layerAdd", "at", 0, "audio", 1));
                    a.submit(op("clipAdd", "l", 0, "c", new JSONObject().put("s", "sonido1").put("at", 400).put("in", 100).put("len", 5000)));
                    call("sceneAction", new JSONObject().put("a", "new")); // escena 3
                    a.submit(op("add", "l", 0, "f", 0, "s", box(1000).toJson()));
                    a.submit(op("frame", "l", 0, "f", 11));
                    a.useTheme(2);
                    call("openScenes");
                });
                window("escenas.png");
                check(mv().order.toString().equals("[e1, e2, e3]") && mv().totalMs() == 1250 + 1000 + 500, "tres escenas, " + mv().totalMs() + " ms");
                ui(() -> call("playMovie"));
                java.util.HashSet<Object> seen = new java.util.HashSet<>();
                for (int i = 0; i < 60; i++) { Thread.sleep(50); ui(() -> { if (!moviePixels().isEmpty()) seen.add(field("mIdx") + moviePixels()); }); }
                check(seen.containsAll(java.util.List.of("0sí", "1sí", "2sí")), "la película muestra las tres escenas " + seen);
                ui(() -> a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE, 0, false, false, false, '\0')));
                long stop = (Long) call("movieMs");
                Thread.sleep(300);
                check((Long) call("movieMs") == stop && !(Boolean) field("playing"), "espacio la pausa");
                window("pelicula.png");
                ui(() -> a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE, 0, false, false, false, '\0')));
                Thread.sleep(300);
                check((Long) call("movieMs") != stop, "y sigue");
                ui(() -> call("closePreview"));

                // unir
                a.awaitDisk(5000);
                java.util.Map<String, String> orig = scenes(files);
                java.util.ArrayList<int[]> film = new java.util.ArrayList<>();
                ui(() -> film.addAll(frames(files)));
                ui(() -> call("sceneAction", new JSONObject().put("a", "join")));
                for (int i = 0; i < 100 && (Boolean) field("joining"); i++) Thread.sleep(100);
                Thread.sleep(500);
                check(mv().isJoined() && mv().scenes.size() == 4 && mv().order.size() == 1 && mv().cur.equals(mv().joined), "unidas en una escena nueva, abierta " + mv().order);
                check(a.doc().fps == 24 && a.doc().length() == 30 + 24 + 12, "a 24 fps y del mismo largo (" + a.doc().length() + ")");
                int bad = 0;
                for (int i = 0; i < film.size(); i++) { if (film.get(i) == null) continue; final int fi = i; int[][] got = new int[1][]; ui(() -> got[0] = pixels(a.doc(), fi)); if (!java.util.Arrays.equals(got[0], film.get(i))) { bad++; System.out.println("  distinto el " + i); } }
                check(film.size() == 66 && bad == 0, "cada fotograma se ve igual que en su escena");
                MDoc.Clip snd = null;
                for (MDoc.Layer L2 : a.doc().layers) if (L2.audio) snd = L2.clips.get(0);
                check(snd != null && snd.at == 1650 && snd.in == 100 && snd.len == 600, "el sonido de la escena 2 quedó en su lugar y no sigue sonando en la 3");
                a.awaitDisk(5000);
                java.util.Map<String, String> after = scenes(files);
                check(orig.size() == 3 && after.entrySet().containsAll(orig.entrySet()), "los archivos de las originales no cambiaron");
                window("unida.png");
                ui(() -> call("openScenes"));
                window("escenas-unida.png");
                check(Movie.load(a).isJoined(), "queda anotado para volver");
                ui(() -> call("sceneAction", new JSONObject().put("a", "unjoin")));
                check(mv().order.toString().equals("[e1, e2, e3]") && mv().scenes.size() == 4 && !mv().isJoined(), "volver deja las separadas en la película");

                // una escena dañada (como el archivo cortado del 2-ene-2027) no deja todo en negro ni se pisa
                a.awaitDisk(5000);
                File e1 = new File(files, "escenas/e1.json");
                byte[] cut = java.util.Arrays.copyOf(java.nio.file.Files.readAllBytes(e1.toPath()), 200);
                java.nio.file.Files.write(e1.toPath(), cut);
                ui(() -> call("sceneAction", new JSONObject().put("a", "open").put("id", "e1")));
                a.awaitDisk(5000);
                check(!mv().cur.equals("e1") && java.util.Arrays.equals(cut, java.nio.file.Files.readAllBytes(e1.toPath())), "una escena dañada no se abre vacía ni se sobrescribe");
                ui(() -> call("sceneAction", new JSONObject().put("a", "join")));
                for (int i = 0; i < 100 && (Boolean) field("joining"); i++) Thread.sleep(100);
                check(mv().order.size() == 3 && mv().scenes.size() == 4, "con una dañada no se une nada y todo queda igual");
                ui(() -> call("playMovie"));
                Thread.sleep(700);
                ui(() -> check((Integer) field("mIdx") >= 1 && moviePixels().equals("sí"), "la película salta la dañada y muestra la siguiente"));
                window("escena-danada.png");
                ui(() -> call("closePreview"));
                ui(() -> mv().order.retainAll(java.util.List.of("e1")));
                ui(() -> call("playMovie"));
                Thread.sleep(700);
                check(!(Boolean) field("movieMode"), "si ninguna se puede abrir, avisa y cierra en vez de quedar en negro");
                halt();
                break;
            case "teclas": // F5, F6 y F7 con el teclado de verdad: siempre hacen algo, también la primera vez
                ui(() -> { a.submit(new JSONObject().put("op", "new")); a.select(0, 0); a.frame().toFront(); a.frame().requestFocus(); });
                draw(0);
                Thread.sleep(500);
                press(java.awt.event.KeyEvent.VK_F7, false);
                check(keys().equals("[0, 1] de 2, en 1") && shapes() == 1, "F7 en el primer fotograma: clave vacío en el siguiente " + keys());
                press(java.awt.event.KeyEvent.VK_F6, false);
                check(keys().equals("[0, 1, 2] de 3, en 2"), "F6 sobre un clave: otro en el siguiente " + keys());
                press(java.awt.event.KeyEvent.VK_F5, false);
                check(keys().equals("[0, 1, 2] de 4, en 2"), "F5 agrega un fotograma " + keys());
                press(java.awt.event.KeyEvent.VK_F5, true);
                check(keys().equals("[0, 1, 2] de 3, en 2"), "Mayús+F5 lo quita " + keys());
                press(java.awt.event.KeyEvent.VK_F6, true);
                check(keys().equals("[0, 1] de 3, en 2"), "Mayús+F6 quita el clave " + keys());
                press(java.awt.event.KeyEvent.VK_F7, false);
                check(keys().equals("[0, 1, 2] de 3, en 2"), "F7 en un fotograma que no es clave: ahí mismo " + keys());
                ui(() -> a.select(0, 0));
                press(java.awt.event.KeyEvent.VK_F7, false);
                check(keys().equals("[0, 1, 2] de 3, en 1"), "si el siguiente ya es clave, pasa a él sin borrar nada " + keys());
                ui(() -> a.select(0, 2));
                menu(false, "Insertar");
                press(java.awt.event.KeyEvent.VK_F7, false);
                check(keys().equals("[0, 1, 2, 3] de 4, en 3") && javax.swing.MenuSelectionManager.defaultManager().getSelectedPath().length == 0,
                        "con un menú abierto, F7 lo cierra y actúa " + keys());
                press(java.awt.event.KeyEvent.VK_F10, false);
                press(java.awt.event.KeyEvent.VK_F7, false);
                check(keys().equals("[0, 1, 2, 3, 4] de 5, en 4"), "y después de F10 también " + keys());
                ui(() -> { call("setKeyNext", true, true); a.submit(new JSONObject().put("op", "frame").put("l", 0).put("f", 9)); a.select(0, 6); });
                press(java.awt.event.KeyEvent.VK_F7, false);
                check(keys().equals("[0, 1, 2, 3, 4, 7] de 10, en 7"), "con el botón en \"○→ F7\", la tecla hace lo mismo que el botón " + keys());
                ui(() -> { call("setKeyNext", true, false); a.select(0, 5); });
                ui(() -> a.playHere());
                press(java.awt.event.KeyEvent.VK_F5, false);
                check(!a.playing() && a.doc().layers.get(0).len == 11, "reproduciendo, se detiene y actúa " + keys());
                ui(() -> { a.submit(new JSONObject().put("op", "layerAdd").put("at", 1).put("audio", 1)); a.select(1, 0); });
                int steps = a.doc().layers.get(0).len;
                for (int vk : new int[]{java.awt.event.KeyEvent.VK_F5, java.awt.event.KeyEvent.VK_F6, java.awt.event.KeyEvent.VK_F7}) press(vk, false);
                check(a.doc().layers.get(0).len == steps && a.st().frame == 0, "en una capa de sonido no cambia nada (avisa)");
                window("teclas-aviso.png");
                halt();
                break;
            case "fotogramas": // elegir varios fotogramas arrastrando, botón derecho, copiar, cortar, pegar y quitar
                ui(() -> {
                    a.submit(new JSONObject().put("op", "new"));
                    while (a.doc().layers.size() < 3) a.submit(new JSONObject().put("op", "layerAdd").put("at", 0));
                    for (int cl0 = 0; cl0 < 2; cl0++) for (int kn = 0; kn < 4; kn++) { // claves en 0, 3, 6 y 9 con 1, 2, 3 y 4 figuras
                        if (kn > 0) a.submit(new JSONObject().put("op", "key").put("l", cl0).put("f", kn * 3));
                        a.submit(new JSONObject().put("op", "add").put("l", cl0).put("f", kn * 3).put("s", box(100 + kn * 120).toJson()));
                    }
                    a.submit(new JSONObject().put("op", "frame").put("l", 0).put("f", 11));
                    a.select(0, 0);
                });
                check(row(0).equals("0:1 3:2 6:3 9:4 de 12"), "la película de prueba " + row(0));
                for (int t : new int[]{State.PENCIL, State.BRUSH, State.BUCKET, State.ERASER, State.HAND, State.SUB, State.FREE, State.SEL}) {
                    ui(() -> { a.select(2, 1); call("setTool", t); });
                    for (int cl1 = 1; cl1 >= 0; cl1--) {
                        tlMouse(1, cl1, 3, cl1, 3, false); // un clave de otra capa
                        boolean arrow = t == State.SUB || t == State.FREE || t == State.SEL;
                        check(a.st().tool == t && a.st().layer == cl1 && a.st().frame == 3 && sel().equals(arrow ? "[0, 1]" : "[]"),
                                "elegir la capa " + cl1 + " mantiene la herramienta " + State.NAMES[t] + " " + sel());
                    }
                    tlName(1);
                    check(a.st().tool == t && a.st().layer == 1, "y por su nombre también");
                }
                ui(() -> a.select(0, 0));
                tlMouse(1, 0, 0, 0, 5, false);
                check(range().equals("[0, 0, 0, 5]") && row(0).equals("0:1 3:2 6:3 9:4 de 12"), "arrastrar desde el primer fotograma elige, no lo mueve " + range());
                tlMouse(1, 0, 7, 0, 3, false);
                check(range().equals("[0, 0, 3, 7]"), "arrastrar hacia la izquierda también elige " + range());
                window("fotogramas.png");
                tlMouse(3, 0, 5, 0, 5, false);
                check(range().equals("[0, 0, 3, 7]") && menu().startsWith("[Copiar fotogramas, Cortar fotogramas, Pegar"), "el botón derecho sobre lo elegido lo conserva y abre el menú " + menu());
                screen("fotogramas-menu.png");
                pick(0);
                tlMouse(3, 0, 20, 0, 20, false);
                check(range().equals("null") && a.st().frame == 20 && menu().contains("Pegar 5 fotogramas"), "en otro fotograma elige ese " + menu());
                screen("fotogramas-menu-uno.png");
                pick(2);
                check(row(0).equals("0:1 3:2 6:3 9:4 20:2 23:3 de 25"), "y Pegar los pone ahí " + row(0));
                ctrl(KeyEvent.KEYCODE_Z);
                check(row(0).equals("0:1 3:2 6:3 9:4 de 12"), "un solo Ctrl+Z lo deshace " + row(0));

                tlMouse(1, 0, 3, 1, 7, false);
                check(range().equals("[0, 1, 3, 7]"), "arrastrar por dos capas " + range());
                ctrl(KeyEvent.KEYCODE_C);
                tlMouse(1, 1, 15, 1, 15, false);
                check(range().equals("null"), "un clic suelta lo elegido");
                ctrl(KeyEvent.KEYCODE_V);
                check(row(1).equals("0:1 3:2 6:3 9:4 15:2 18:3 de 20") && row(2).equals("0:0 15:2 18:3 de 20"), "Ctrl+V pega las dos capas " + row(1) + " / " + row(2));
                ctrl(KeyEvent.KEYCODE_Z);
                check(row(1).equals("0:1 3:2 6:3 9:4 de 10") && row(2).equals("0:0 de 1"), "y se deshace de una vez " + row(1));
                tlMouse(1, 2, 2, 2, 2, false);
                ctrl(KeyEvent.KEYCODE_V);
                check(a.doc().layers.size() == 4 && row(3).equals("0:0 2:2 5:3 de 7"), "si falta una capa, la crea");
                ctrl(KeyEvent.KEYCODE_Z);
                check(a.doc().layers.size() == 3, "y deshacer la quita");

                tlMouse(1, 0, 4, 0, 7, false);
                ctrl(KeyEvent.KEYCODE_X);
                check(row(0).equals("0:1 3:2 4:0 8:3 9:4 de 12"), "Ctrl+X los vacía y lo de después queda igual " + row(0));
                ctrl(KeyEvent.KEYCODE_V);
                check(row(0).equals("0:1 3:2 4:2 6:3 8:3 9:4 de 12"), "pegar en el mismo lugar los devuelve " + row(0));
                ctrl(KeyEvent.KEYCODE_Z); ctrl(KeyEvent.KEYCODE_Z);
                tlMouse(1, 0, 4, 0, 7, false);
                key(KeyEvent.KEYCODE_FORWARD_DEL);
                check(row(0).equals("0:1 3:2 4:0 8:3 9:4 de 12"), "Supr los vacía " + row(0));
                ctrl(KeyEvent.KEYCODE_Z);
                tlMouse(1, 0, 4, 0, 7, false);
                shiftF5();
                check(row(0).equals("0:1 3:2 4:3 5:4 de 8"), "Mayús+F5 los quita " + row(0));
                ctrl(KeyEvent.KEYCODE_Z);
                tlMouse(1, 0, 4, 0, 5, false);
                shiftF5();
                check(row(0).equals("0:1 3:2 4:3 7:4 de 10"), "sin claves adentro solo se acorta " + row(0));
                ctrl(KeyEvent.KEYCODE_Z);

                ui(() -> a.submit(new JSONObject().put("op", "layer").put("l", 0).put("lock", true)));
                tlMouse(1, 0, 3, 0, 7, false);
                key(KeyEvent.KEYCODE_FORWARD_DEL);
                check(row(0).equals("0:1 3:2 6:3 9:4 de 12"), "una capa bloqueada no cambia");
                ui(() -> a.submit(new JSONObject().put("op", "layer").put("l", 0).put("lock", false)));

                tlMouse(1, 0, 2, 0, 2, false);
                tlMouse(1, 0, 8, 0, 8, true);
                check(range().equals("[0, 0, 2, 8]"), "clic y Mayús + clic elige todo lo de entremedio " + range());
                tlMouse(1, 0, 6, 0, 6, false);
                tlMouse(1, 0, 6, 0, 14, false);
                check(row(0).equals("0:1 3:2 9:4 14:3 de 15"), "un clave elegido con un clic todavía se arrastra para moverlo " + row(0));
                ctrl(KeyEvent.KEYCODE_Z);
                tlMouse(1, 0, 3, 0, 7, false);
                ui(() -> { a.select(0, 0); a.keyTapped(0, 0); });
                check(range().equals("null") && sel().equals("[0]"), "elegir algo en la mesa suelta los fotogramas");
                tlMouse(2, 0, 12, 0, 2, false);
                check((Float) tlField("scrollX") > 50 && range().equals("null"), "con el botón del medio se desplaza");
                ui(() -> ((TimelineView) field("tl")).onWheel(300, 50, -5000, true));
                check((Float) tlField("scrollX") == 0, "y con la rueda también");
                tlMouse(1, 0, 2, 0, 2, false);
                float wide = ((TimelineView) field("tl")).getWidth(), row0 = (Integer) tlField("headerH") + 10;
                tlTouch(MotionEvent.ACTION_DOWN, (Integer) tlField("nameW") + 100, row0);
                tlTouch(MotionEvent.ACTION_MOVE, wide - 3, row0);
                Thread.sleep(1500);
                tlTouch(MotionEvent.ACTION_UP, wide - 3, row0);
                check(((TimelineView) field("tl")).range()[3] > tlCells() + 10, "en el borde sigue eligiendo solo " + range());
                // en medio de una interpolación: lo que se pega empieza donde se veía
                ui(() -> {
                    a.submit(new JSONObject().put("op", "new"));
                    a.submit(new JSONObject().put("op", "add").put("l", 0).put("f", 0).put("s", box(100).toJson()));
                    a.submit(new JSONObject().put("op", "key").put("l", 0).put("f", 10));
                    a.submit(new JSONObject().put("op", "xf").put("l", 0).put("f", 10).put("x", 100));
                    a.submit(new JSONObject().put("op", "tween").put("l", 0).put("f", 0).put("on", true));
                    a.select(0, 0);
                });
                tlMouse(1, 0, 4, 0, 6, false);
                key(KeyEvent.KEYCODE_FORWARD_DEL);
                MDoc.Layer tw = a.doc().layers.get(0);
                check(row(0).equals("0:1 4:0 7:1 10:1 de 11") && near(MDoc.pose(tw, 2).tx, 20) && near(MDoc.pose(tw, 7).tx, 70),
                        "vaciar en medio de una interpolación no mueve lo de antes ni lo de después " + row(0));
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
            case "cortes": { // guardar en un archivo del selector de Android: un corte en cualquier momento no lo deja a medias
                ui(() -> { a.submit(new JSONObject().put("op", "new")); a.prefs().edit().remove("docUri").apply(); });
                draw(0); draw(1);
                Files.likePhone = true;
                File g = new File(data, "corte.dmo"), st = new File(files, "guardando");
                android.net.Uri gu = android.net.Uri.fromFile(g);
                boolean[] saved = new boolean[1];
                ui(() -> Files.writeFile(a, gu, ok -> saved[0] = ok));
                Files.awaitWrites(5000); ui(() -> { });
                byte[] whole = java.nio.file.Files.readAllBytes(g.toPath());
                check(saved[0] && Files.read(a, gu) != null && st.list().length == 0, "guarda entero y no deja restos");
                String id = Integer.toHexString(gu.toString().hashCode());
                // se cortó haciendo la copia: el archivo viejo sigue entero
                java.nio.file.Files.write(new File(st, id + ".tmp").toPath(), java.util.Arrays.copyOf(whole, 50));
                Files.finishSaves(a); Files.awaitWrites(5000);
                check(java.util.Arrays.equals(whole, java.nio.file.Files.readAllBytes(g.toPath())) && st.list().length == 0, "corte al hacer la copia: el archivo no se toca");
                // se cortó al pasarla: el archivo quedó a medias y se termina al volver a abrir
                java.nio.file.Files.write(g.toPath(), java.util.Arrays.copyOf(whole, whole.length / 3));
                check(Files.read(a, gu) == null, "(un archivo cortado no se puede abrir)");
                java.nio.file.Files.write(new File(st, id + ".dmo").toPath(), whole);
                java.nio.file.Files.write(new File(st, id + ".uri").toPath(), gu.toString().getBytes(StandardCharsets.UTF_8));
                Files.finishSaves(a); Files.awaitWrites(5000);
                check(java.util.Arrays.equals(whole, java.nio.file.Files.readAllBytes(g.toPath())) && st.list().length == 0, "corte al pasarla: se termina sola al volver a abrir");
                // y si el archivo ya no se puede escribir, la copia queda en Recuperar trabajo
                android.net.Uri lost = android.net.Uri.fromFile(new File(data, "no-existe/perdido.dmo"));
                java.nio.file.Files.write(new File(st, "x.dmo").toPath(), whole);
                java.nio.file.Files.write(new File(st, "x.uri").toPath(), lost.toString().getBytes(StandardCharsets.UTF_8));
                Files.finishSaves(a); Files.awaitWrites(5000);
                String[] rec = Files.recoverDir(a).list((d2, nm) -> nm.endsWith("perdido.dmo"));
                check(rec != null && rec.length == 1 && st.list().length == 0, "sin poder escribirlo, queda en Recuperar trabajo");
                check(Files.copyToUri(a, new File(Files.recoverDir(a), rec[0]), gu) && Files.read(a, gu) != null, "traer la versión del PC pasa por lo mismo");
                halt();
                break;
            }
            case "sonido": // un sonido cortado: Suprimir borra el trozo elegido en la línea de tiempo, y solo ese
                ui(() -> {
                    a.submit(new JSONObject().put("op", "new"));
                    a.submit(new JSONObject().put("op", "add").put("l", 0).put("f", 0).put("s", box(100).toJson()));
                    a.submit(new JSONObject().put("op", "sndAdd").put("id", "zprueba").put("name", "Prueba").put("ext", "wav").put("dur", 2000));
                    a.submit(new JSONObject().put("op", "layerAdd").put("at", 1).put("audio", 1));
                    a.submit(new JSONObject().put("op", "clipAdd").put("l", 1).put("c", new JSONObject().put("s", "zprueba").put("at", 0).put("in", 0).put("len", 2000).put("v", 1)));
                    a.select(1, a.doc().fps); // 1 s
                    call("cutClip");
                });
                check(clips().equals("[0-1000, 1000-2000]"), "cortado en dos " + clips());
                clipMouse(1500, 1500);
                window("sonido.png");
                key(KeyEvent.KEYCODE_FORWARD_DEL);
                check(clips().equals("[0-1000]"), "Suprimir borra el trozo elegido " + clips());
                key(KeyEvent.KEYCODE_FORWARD_DEL);
                check(clips().equals("[0-1000]") && shapes() == 1, "y otra vez, sin nada elegido, no borra más");
                ctrl(KeyEvent.KEYCODE_Z);
                check(clips().equals("[0-1000, 1000-2000]"), "se puede deshacer " + clips());
                ui(() -> a.select(0, 0));
                clipMouse(500, 500);
                key(KeyEvent.KEYCODE_DEL);
                check(clips().equals("[1000-2000]"), "Retroceso también, con el primero " + clips());
                ui(() -> a.select(0, 0));
                clipMouse(1500, 2000);
                check(a.st().layer == 1 && clips().equals("[1500-2500]"), "arrastrar un trozo deja elegida su capa " + clips());
                key(KeyEvent.KEYCODE_FORWARD_DEL);
                check(clips().equals("[]"), "y Suprimir lo borra");
                ctrl(KeyEvent.KEYCODE_Z);
                clipMouse(2000, 2000);
                ui(() -> { call("setTool", State.SEL); a.select(0, 0); a.keyTapped(0, 0); });
                key(KeyEvent.KEYCODE_FORWARD_DEL);
                check(shapes() == 0 && clips().equals("[1500-2500]"), "con un dibujo elegido después, borra el dibujo y no el sonido");
                halt();
                break;
        }
    }

    /** Trozos de la capa de sonido (la 1), en ms. */
    static String clips() {
        java.util.List<String> l = new java.util.ArrayList<>();
        for (MDoc.Clip c : a.doc().layers.get(1).clips) l.add(c.at + "-" + c.end());
        return l.toString();
    }
    /** Mouse de verdad sobre la capa de sonido: aprieta en un momento (ms) y suelta en otro. */
    static void clipMouse(int from, int to) throws Exception {
        TimelineView v = (TimelineView) field("tl");
        float[] g = new float[5];
        String[] n = {"nameW", "headerH", "rowH", "scrollX", "scrollY"};
        for (int i = 0; i < 5; i++) { Field f = TimelineView.class.getDeclaredField(n[i]); f.setAccessible(true); g[i] = ((Number) f.get(v)).floatValue(); }
        Field cw = TimelineView.class.getDeclaredField("cellW"); cw.setAccessible(true);
        float w = ((Number) cw.get(v)).floatValue() * a.doc().fps / 1000f;
        int y = Math.round(g[1] + 1.5f * g[2] - g[4]), x0 = Math.round(g[0] + from * w - g[3]), x1 = Math.round(g[0] + to * w - g[3]);
        ui(() -> {
            java.awt.Component c = v.component();
            int[] ids = {java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_DRAGGED, java.awt.event.MouseEvent.MOUSE_RELEASED};
            for (int id : ids) c.dispatchEvent(new java.awt.event.MouseEvent(c, id, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                    id == ids[0] ? x0 : x1, y, 1, false, 1));
        });
        Thread.sleep(300);
    }

    static MDoc.Shape last() { java.util.List<MDoc.Shape> l = a.doc().layers.get(0).keys.get(0).shapes; return l.get(l.size() - 1); }
    /** Dónde queda en la escena un punto después de redondearlo a un píxel del mouse. */
    static float sceneX(float x) throws Exception { float s = (Float) stageField("s"), tx = (Float) stageField("tx"); return (Math.round(tx + x * s) - tx) / s; }
    /** Deja la mesa con ese zoom y en ese lugar. */
    static void mesa(float s, float tx, float ty) throws Exception {
        Object[][] v = {{"s", s}, {"tx", tx}, {"ty", ty}};
        for (Object[] z : v) { Field f = StageView.class.getDeclaredField((String) z[0]); f.setAccessible(true); f.setFloat(field("stage"), (Float) z[1]); }
    }
    static void clean(int tool, float width) throws Exception {
        ui(() -> { a.submit(new JSONObject().put("op", "new")); a.st().width = width; call("setTool", tool); });
    }
    static final java.util.Random rnd = new java.util.Random(Long.getLong("dm.azar", 7));
    /** Un trazo a pulso por esos puntos: el mouse avanza de a poco, tiembla y cae en píxeles enteros. */
    static void stroke(float... p) throws Exception {
        java.util.ArrayList<float[]> q = new java.util.ArrayList<>();
        for (int i = 0; i + 3 < p.length; i += 2) {
            int m = Math.max(1, (int) (Math.hypot(p[i + 2] - p[i], p[i + 3] - p[i + 1]) / 9));
            for (int j = 0; j < m; j++) q.add(new float[]{p[i] + (p[i + 2] - p[i]) * j / m, p[i + 1] + (p[i + 3] - p[i + 1]) * j / m});
        }
        q.add(new float[]{p[p.length - 2], p[p.length - 1]});
        hand(q, 1.6f);
    }
    static void oval(float cx, float cy, float rx, float ry, int from, int to, float shake) throws Exception {
        java.util.ArrayList<float[]> q = new java.util.ArrayList<>();
        for (int g = from; g <= to; g += 6) {
            double t = Math.toRadians(g - 60), w = shake * Math.sin(t * 5);
            q.add(new float[]{(float) (cx + (rx + w) * Math.cos(t)), (float) (cy + (ry + w) * Math.sin(t))});
        }
        hand(q, 1.2f);
    }
    static void hand(java.util.List<float[]> q, float shake) throws Exception {
        for (int i = 0; i < q.size(); i++) {
            float[] z = q.get(i);
            boolean end = i == 0 || i == q.size() - 1;
            float dx = end ? 0 : (float) rnd.nextGaussian() * shake, dy = end ? 0 : (float) rnd.nextGaussian() * shake;
            mouse(i == 0 ? java.awt.event.MouseEvent.MOUSE_PRESSED : java.awt.event.MouseEvent.MOUSE_DRAGGED, z[0] + dx, z[1] + dy, false);
        }
        // se suelta un poco más allá del último movimiento, como pasa con el mouse de verdad
        mouse(java.awt.event.MouseEvent.MOUSE_RELEASED, q.get(q.size() - 1)[0] + 3, q.get(q.size() - 1)[1] + 3, false);
    }
    /** Qué tan lejos está de un círculo (0 = perfecto). */
    static float round(MDoc.Shape s) {
        android.graphics.RectF b = Render.bounds(s);
        float max = 0, min = 1e9f;
        for (int i = 0; i < s.n.length; i += 6) { float d = (float) Math.hypot(s.n[i] - b.centerX(), s.n[i + 1] - b.centerY()); max = Math.max(max, d); min = Math.min(min, d); }
        return (max - min) / max;
    }
}
