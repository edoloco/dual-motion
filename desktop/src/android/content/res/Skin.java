package android.content.res;

/**
 * Colores de los controles y diálogos del escritorio (en Android los da el tema del sistema). Los pone
 * DesktopMain.skin() según el tema de DUAL Motion; cada control los lee al crearse o al dibujarse.
 */
public final class Skin {
    private Skin() { }
    public static int dialog = 0xFFFAFAFA, title = 0xFF263238, message = 0xFF424242, button = 0xFF1E8A4F, accent = 0xFF2FA866;
    /** Letra y marcas: fuerte, media, tenue, riel de los deslizadores y fondo de los botones. */
    public static int strong = 0xDE000000, medium = 0x8A000000, weak = 0x61000000, rail = 0x40000000, chip = 0x14000000;

    public static int fade(int c) { return (c & 0x00FFFFFF) | ((c >>> 24) / 2 << 24); }
}
