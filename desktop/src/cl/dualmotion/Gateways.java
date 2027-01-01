package cl.dualmotion;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Las puertas de enlace del PC: quién le da internet en cada red. Si es la zona WiFi (o el cable USB) de un teléfono,
 * la puerta de enlace ES el teléfono, y ahí se lo puede llamar.
 */
final class Gateways {
    private Gateways() { }
    private static List<String> last = new ArrayList<>();
    private static long at;

    static synchronized List<String> list() {
        if (System.currentTimeMillis() - at < 8000 && at != 0) return last;
        List<String> r = new ArrayList<>();
        try { if (File.separatorChar == '\\') windows(r); else linux(r); } catch (Exception ignored) { }
        last = r;
        at = System.currentTimeMillis();
        return r;
    }

    /** "route print": las filas de destino 0.0.0.0 (son números, da lo mismo el idioma de Windows). */
    private static void windows(List<String> r) throws Exception {
        String root = System.getenv("SystemRoot");
        Process p = new ProcessBuilder((root == null ? "C:\\Windows" : root) + "\\System32\\route.exe", "print", "-4", "0.0.0.0").redirectErrorStream(true).start();
        p.getOutputStream().close();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String l;
            while ((l = in.readLine()) != null) row(l, r);
        }
        p.waitFor(3, TimeUnit.SECONDS);
    }
    static void row(String line, List<String> r) {
        String[] c = line.trim().split("\\s+");
        if (c.length >= 4 && c[0].equals("0.0.0.0") && c[1].equals("0.0.0.0") && c[2].matches("\\d+(\\.\\d+){3}") && !r.contains(c[2])) r.add(c[2]);
    }

    private static void linux(List<String> r) throws Exception {
        for (String l : Files.readAllLines(new File("/proc/net/route").toPath())) {
            String[] c = l.split("\\s+");
            if (c.length < 3 || !c[1].equals("00000000") || c[2].equals("00000000")) continue;
            long g = Long.parseLong(c[2], 16);
            String ip = (g & 255) + "." + (g >> 8 & 255) + "." + (g >> 16 & 255) + "." + (g >> 24 & 255);
            if (!r.contains(ip)) r.add(ip);
        }
    }
}
