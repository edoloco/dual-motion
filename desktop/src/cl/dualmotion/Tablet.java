package cl.dualmotion;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_CHAR;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/**
 * Tabletas digitalizadoras en Windows (Wacom, Huion, XP-Pen, Gaomon…): la presión del lápiz y la goma, por
 * WinTab (wintab32.dll, que instala el driver de la tableta). Sin bibliotecas extra: Java llama directo a Windows
 * (API de funciones nativas de Java; en Java 21 va con --enable-preview).
 *
 * El lápiz sigue moviendo el cursor como siempre (contexto del sistema); aquí solo se leen los paquetes y se
 * dejan en android.view.Pen, de donde los toma cada toque. Si no hay driver con WinTab, no pasa nada: el lápiz
 * funciona igual, como un mouse (sin presión).
 */
final class Tablet {
    private Tablet() { }

    private static final int WTI_DEFSYSCTX = 4, WTI_DEVICES = 100, DVC_NPRESSURE = 15;
    private static final int CXO_MESSAGES = 0x0004;
    private static final int PK_STATUS = 0x0002, PK_CURSOR = 0x0020, PK_BUTTONS = 0x0040, PK_NORMAL_PRESSURE = 0x0400;
    private static final int PKT = PK_STATUS | PK_CURSOR | PK_BUTTONS | PK_NORMAL_PRESSURE;
    /** Paquete pedido: status, cursor, buttons, pressure (en el orden de sus bits), 4 bytes cada uno. */
    private static final int PKT_SIZE = 16;
    private static final int TPS_INVERT = 0x0010;
    // LOGCONTEXTA: lcName[40] y luego campos de 4 bytes
    private static final int LC_SIZE = 172, LC_OPTIONS = 40, LC_PKTDATA = 64, LC_PKTMODE = 68, LC_MOVEMASK = 72;

    private static volatile boolean running;
    private static volatile String status = "sin iniciar";

    /** Lo que se sabe de la tableta (se ve en ☰ › Acerca de DUAL Motion). */
    private static void status(String s) { status = s; System.setProperty("dm.tablet", s); }

    /** Arranca la lectura (solo en Windows). Nunca lanza: si algo falla, queda sin presión. */
    static void start(final java.awt.Frame frame) {
        if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win")) { status("no es Windows"); return; }
        Thread t = new Thread(() -> {
            try { run(frame); }
            catch (Throwable e) { status("no se pudo leer la presión (" + e.getClass().getSimpleName() + "); funciona como mouse"); }
        }, "dm-tableta");
        t.setDaemon(true);
        t.start();
    }

    private static void run(java.awt.Frame frame) throws Throwable {
        Linker L = Linker.nativeLinker();
        Arena arena = Arena.global();
        SymbolLookup wt;
        try { wt = SymbolLookup.libraryLookup("wintab32", arena); }
        catch (IllegalArgumentException e) { status("sin driver de tableta (WinTab); funciona como mouse, sin presión"); return; }
        SymbolLookup u32 = SymbolLookup.libraryLookup("user32", arena);
        MethodHandle info = L.downcallHandle(wt.find("WTInfoA").orElseThrow(), FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS));
        MethodHandle open = L.downcallHandle(wt.find("WTOpenA").orElseThrow(), FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_INT));
        MethodHandle get = L.downcallHandle(wt.find("WTPacketsGet").orElseThrow(), FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS));
        MethodHandle overlap = L.downcallHandle(wt.find("WTOverlap").orElseThrow(), FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
        MethodHandle close = L.downcallHandle(wt.find("WTClose").orElseThrow(), FunctionDescriptor.of(JAVA_INT, ADDRESS));
        MethodHandle findWindow = L.downcallHandle(u32.find("FindWindowW").orElseThrow(), FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));

        // invokeExact exige recibir el resultado con su tipo, aunque no se use: si no, WrongMethodTypeException
        if ((int) info.invokeExact(0, 0, MemorySegment.NULL) == 0) { status("no hay una tableta conectada; funciona como mouse, sin presión"); return; }

        // la ventana del programa (WinTab la pide como dueña del contexto)
        MemorySegment hwnd = MemorySegment.NULL;
        for (int tries = 0; tries < 50 && hwnd.address() == 0; tries++) {
            String title = frame.getTitle();
            MemorySegment w = arena.allocate((title.length() + 1) * 2L);
            for (int i = 0; i < title.length(); i++) w.set(JAVA_CHAR, i * 2L, title.charAt(i));
            w.set(JAVA_CHAR, title.length() * 2L, '\0');
            hwnd = (MemorySegment) findWindow.invokeExact(MemorySegment.NULL, w);
            if (hwnd.address() == 0) Thread.sleep(200);
        }

        // presión máxima del lápiz
        MemorySegment axis = arena.allocate(16);
        int axisSize = (int) info.invokeExact(WTI_DEVICES, DVC_NPRESSURE, axis);
        int maxP = axisSize == 0 ? 1023 : Math.max(1, axis.get(JAVA_INT, 4));

        // contexto del sistema (el lápiz sigue moviendo el cursor), sin mensajes: se leen los paquetes acá
        MemorySegment lc = arena.allocate(LC_SIZE + 64);
        if ((int) info.invokeExact(WTI_DEFSYSCTX, 0, lc) == 0) { status("el driver no respondió; funciona como mouse, sin presión"); return; }
        lc.set(JAVA_INT, LC_OPTIONS, lc.get(JAVA_INT, LC_OPTIONS) & ~CXO_MESSAGES);
        lc.set(JAVA_INT, LC_PKTDATA, PKT);
        lc.set(JAVA_INT, LC_PKTMODE, 0);
        lc.set(JAVA_INT, LC_MOVEMASK, PKT);
        MemorySegment ctx = (MemorySegment) open.invokeExact(hwnd, lc, 1);
        if (ctx.address() == 0) { status("el driver no dejó leer la presión; funciona como mouse"); return; }
        status("listo, con presión (" + (maxP + 1) + " niveles)");

        // al volver al programa, el contexto queda arriba (si no, otro programa se queda con la tableta)
        final MemorySegment fctx = ctx;
        frame.addWindowFocusListener(new java.awt.event.WindowAdapter() {
            @Override public void windowGainedFocus(java.awt.event.WindowEvent e) {
                try { int ignored = (int) overlap.invokeExact(fctx, 1); } catch (Throwable ignored) { }
            }
        });
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            running = false;
            try { int ignored = (int) close.invokeExact(fctx); } catch (Throwable ignored) { }
        }));

        MemorySegment buf = arena.allocate((long) PKT_SIZE * 32);
        running = true;
        while (running) {
            int n = (int) get.invokeExact(ctx, 32, buf);
            if (n > 0) {
                long o = (long) (n - 1) * PKT_SIZE; // el más nuevo
                int st = buf.get(JAVA_INT, o);
                int pr = buf.get(JAVA_INT, o + 12);
                // la goma: el driver marca el lápiz "dado vuelta" (los índices de cursor cambian según la marca)
                boolean eraser = (st & TPS_INVERT) != 0;
                android.view.Pen.report(pr / (float) maxP, eraser);
            }
            Thread.sleep(4);
        }
    }
}
