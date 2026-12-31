package android.media;

import java.io.File;

/** Dónde está ffmpeg (junto al programa, en la carpeta ffmpeg, o en el PATH). */
public final class Ffmpeg {
    private Ffmpeg() { }
    public static volatile String path;

    public static String find() {
        if (path != null) return path;
        String exe = System.getProperty("os.name", "").toLowerCase().contains("win") ? "ffmpeg.exe" : "ffmpeg";
        java.util.ArrayList<File> cands = new java.util.ArrayList<>();
        String home = System.getProperty("dm.home");
        if (home != null) { cands.add(new File(home, exe)); cands.add(new File(home, "ffmpeg/" + exe)); cands.add(new File(home, "app/" + exe)); }
        cands.add(new File(System.getProperty("user.dir"), exe));
        for (File f : cands) if (f.isFile()) return path = f.getAbsolutePath();
        String p = System.getenv("PATH");
        if (p != null) for (String d : p.split(File.pathSeparator)) { File f = new File(d, exe); if (f.isFile()) return path = f.getAbsolutePath(); }
        return exe;
    }
}
