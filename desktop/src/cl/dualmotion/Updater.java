package cl.dualmotion;

import android.app.AlertDialog;
import android.content.Context;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Escritorio: revisa en GitHub si hay una versión nueva del programa para Windows y ofrece descargarla. */
final class Updater {
    private Updater() { }
    static final String REPO = "edoloco/dual-motion";

    static String installed(Context c) { return System.getProperty("dm.version", "dev"); }

    static String clean(String v) { return v == null ? "" : v.replaceAll("^[vV]", "").trim(); }

    static boolean newer(String latest, String inst) {
        String[] a = clean(latest).split("\\."), b = clean(inst).split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            long x = i < a.length ? num(a[i]) : 0, y = i < b.length ? num(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }
    private static long num(String s) { try { return Long.parseLong(s.replaceAll("[^0-9]", "")); } catch (Exception e) { return 0; } }

    /** {etiqueta, enlace del zip de Windows o de la página} o null. */
    static String[] latest() throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL("https://api.github.com/repos/" + REPO + "/releases/latest").openConnection();
        h.setConnectTimeout(8000);
        h.setReadTimeout(8000);
        h.setRequestProperty("Accept", "application/vnd.github+json");
        if (h.getResponseCode() != 200) return null;
        String body;
        try (InputStream in = h.getInputStream()) { body = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8); }
        JSONObject o = new JSONObject(body);
        String tag = o.optString("tag_name"), url = o.optString("html_url");
        JSONArray as = o.optJSONArray("assets");
        if (as != null) for (int i = 0; i < as.length(); i++) {
            JSONObject a = as.getJSONObject(i);
            if (a.optString("name").toLowerCase().contains("windows")) { url = a.optString("browser_download_url"); break; }
        }
        return new String[]{tag, url};
    }

    /** Al abrir: si hay una versión nueva, un aviso corto (sin molestar si no hay internet). */
    static void checkQuiet(Context c) {
        new Thread(() -> {
            try {
                String[] r = latest();
                if (r != null && newer(r[0], installed(c)))
                    Toast.makeText(c, "Hay una versión nueva de DUAL Motion (" + r[0] + "): ☰ › Buscar actualización", Toast.LENGTH_LONG).show();
            } catch (Exception ignored) { }
        }, "dm-actualizar").start();
    }

    /** ☰ › Buscar actualización. */
    static void check(Context c) {
        Toast.makeText(c, "Buscando actualización…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String[] r = null;
            String err = null;
            try { r = latest(); } catch (Exception e) { err = e.getMessage(); }
            final String[] fr = r;
            final String fe = err;
            javax.swing.SwingUtilities.invokeLater(() -> {
                if (fr == null) { Toast.makeText(c, "No se pudo revisar: " + (fe == null ? "sin respuesta" : fe), Toast.LENGTH_LONG).show(); return; }
                if (!newer(fr[0], installed(c))) {
                    new AlertDialog.Builder(c).setTitle("DUAL Motion está al día").setMessage("Tienes la versión " + installed(c) + ".")
                            .setPositiveButton("Listo", null).show();
                    return;
                }
                new AlertDialog.Builder(c).setTitle("Versión nueva: " + fr[0])
                        .setMessage("Tienes la " + installed(c) + ". Se descargará el .zip para Windows: descomprímelo encima de la carpeta actual (tus dibujos no se pierden).")
                        .setNegativeButton("Ahora no", null)
                        .setPositiveButton("Descargar", (d, w) -> {
                            try { java.awt.Desktop.getDesktop().browse(new java.net.URI(fr[1])); }
                            catch (Exception e) { Toast.makeText(c, "Abre: " + fr[1], Toast.LENGTH_LONG).show(); }
                        }).show();
            });
        }, "dm-actualizar").start();
    }

    static void fromRemote(Context c) { }
}
