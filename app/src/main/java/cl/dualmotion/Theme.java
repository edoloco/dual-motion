package cl.dualmotion;

import android.app.Activity;

import static cl.dualmotion.Ui.*;

/**
 * Temas de la interfaz: chronOS (el de siempre), formal (gris) y oscuro pro (paneles gris oscuro con azul, como los
 * editores de imagen). Solo cambian la interfaz: el escenario, el dibujo y lo que se exporta quedan igual.
 * Cada equipo recuerda el suyo (pref "tema"). Un tema nuevo: un nombre en NAMES, su clave en KEYS y su bloque aquí.
 */
final class Theme {
    private Theme() { }

    static final int CHRONOS = 0, FORMAL = 1, DARK = 2;
    static final String[] NAMES = {"chronOS", "formal", "oscuro pro"};
    static final String[] HINTS = {"cristal blanco, verde y naranja", "gris sobrio", "gris oscuro con azul"};
    private static final String[] KEYS = {"chronos", "formal", "oscuro"};

    static int current = CHRONOS;
    /** El programa de Windows se entera aquí para pintar sus diálogos y controles. */
    static Runnable onApply;

    /** El tema guardado en este equipo. */
    static int saved(android.content.SharedPreferences prefs) {
        String k = prefs.getString("tema", KEYS[CHRONOS]);
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(k)) return i;
        return CHRONOS;
    }

    static void save(android.content.SharedPreferences prefs, int t) { prefs.edit().putString("tema", KEYS[t]).apply(); }

    /** Pone los colores. Lo que ya está armado en pantalla hay que armarlo de nuevo. */
    static void apply(Activity a, int t) {
        current = t;
        if (t == FORMAL) formal(); else if (t == DARK) dark(); else chronos();
        a.setTheme(t == DARK ? R.style.TemaOscuro : t == FORMAL ? R.style.TemaFormal : R.style.Tema);
        if (onApply != null) onApply.run();
    }

    /** Estilo de los diálogos: usar siempre este, no uno fijo de Android (con letra clara no se leería). */
    static int dialog() {
        return current == DARK ? R.style.DialogoOscuro : current == FORMAL ? R.style.DialogoFormal
                : android.R.style.Theme_Material_Light_Dialog_Alert;
    }

    private static void chronos() {
        R_PANEL = 16; R_BTN = 10; GLOSS = true;
        FILL = 0xFFF57C1F; LINK = 0xFF2FA866; EDGE = 0x33000000;
        ORANGE = 0xFFF57C1F; GREEN = 0xFF2FA866; OK = 0xFF2FA866; WORK = 0xFF8C8C8C; INK = 0xFF263238;
        INK2 = 0xFF555555; INK3 = 0xFF777777; OFF = 0xFF9E9E9E; PURPLE = 0xFF5E35B1; SOUND = 0xFF1565C0;
        DANGER = 0xFFD32F2F; PAPER = 0xFFFFFFFF; SUNK = 0xFFEEEEEE; FIELD = 0xFFF4F4F4; FIELD_LINE = 0xFFCFCFCF;
        CHIP = 0x14000000; LINE = 0x55000000; HAIR = 0x22000000; GLASS = 0xEEFFFFFF; GLASS_LINE = 0x992FA866;
        GLASS_ON = 0xEE2FA866; MINI = 0xFFB0B0B0; THUMB = 0xFFDADDE0; SCENES = 0xFFEEF1F4; TRACK_A = 0xFFE3E7EB;
        TRACK_B = 0xFFD5DAE0; TOOLS_TOP = 0xF5FF9440; TOOLS_BOTTOM = 0xF5F06A10; TOOLS_LINE = 0x88FFFFFF;
        TOOL_ON = 0xF2FFFFFF; TOOL_INK = 0xFFFFFFFF; TOOL_ON_INK = 0xFFF57C1F; PL_BG = 0xFF141414;
        PL_CARD = 0xFF2A2A2A; PL_DOWN = 0xFF3D3D3D; PL_TRACK = 0xFF4A4A4A; PL_PLAY = 0xFFFF0033;
        PL_PLAY_DOWN = 0xFFCC0029; TL_SYM = 0xFFF3EEFB; TL_ROW = 0xFFDDDDDD; TL_LINE = 0xFFBDBDBD;
        TL_HEAD = 0xFFEFEFEF; TL_NUM = 0xFF616161; TL_CUR = 0xFF303030; TL_INK = 0xFF000000; TL_TWEEN = 0xFFCDC2F2;
        TL_FILL = 0xFFD9D9D9; TL_EMPTY = 0xFFFFFFFF; TL_FIVE = 0xFFEDEDED; TL_CELL = 0xFFF8F8F8;
        TL_KEYLINE = 0xFF9E9E9E; TL_CELLLINE = 0xFFE3E3E3; NOTE = 0xFF1E88E5; SND_ROW = 0xFFEEF5FD;
        SND_LINE = 0xFFDCE6F0; CLIP = 0xFFBBDEFB; CLIP_SEL = 0xFF90CAF9; CLIP_INK = 0xFF0D47A1; DLG = 0xFFFAFAFA;
        DLG_TEXT = 0xFF424242; DLG_BTN = 0xFF1E8A4F;
    }

    private static void formal() {
        R_PANEL = 6; R_BTN = 4; GLOSS = false;
        FILL = 0xFF3E6C99; LINK = 0xFF3E6C99; EDGE = 0x44202830;
        ORANGE = 0xFF3E6C99; GREEN = 0xFF4F6F8F; OK = 0xFF3E7D5A; WORK = 0xFF70767C; INK = 0xFF24292E;
        INK2 = 0xFF4A5056; INK3 = 0xFF646A70; OFF = 0xFF8D9399; PURPLE = 0xFF55478F; SOUND = 0xFF2F5F8F;
        DANGER = 0xFFB3322B; PAPER = 0xFFF4F5F6; SUNK = 0xFFDDE0E3; FIELD = 0xFFEEF0F1; FIELD_LINE = 0xFFBCC1C6;
        CHIP = 0x18202830; LINE = 0x55202830; HAIR = 0x33202830; GLASS = 0xFFE6E8EA; GLASS_LINE = 0xFFA9AFB5;
        GLASS_ON = 0xFF4F6F8F; MINI = 0xFFB4B9BE; THUMB = 0xFFD3D7DA; SCENES = 0xFFDFE2E5; TRACK_A = 0xFFD3D8DC;
        TRACK_B = 0xFFC6CCD1; TOOLS_TOP = 0xFF6A7178; TOOLS_BOTTOM = 0xFF555C63; TOOLS_LINE = 0xFF454B51;
        TOOL_ON = 0xFFF4F5F6; TOOL_INK = 0xFFFFFFFF; TOOL_ON_INK = 0xFF2E4A66; PL_BG = 0xFF3A4046;
        PL_CARD = 0xFF525960; PL_DOWN = 0xFF6A7178; PL_TRACK = 0xFF646B72; PL_PLAY = 0xFF5E8FBF;
        PL_PLAY_DOWN = 0xFF4A769F; TL_SYM = 0xFFE4E1EC; TL_ROW = 0xFFC9CDD1; TL_LINE = 0xFFA9AFB5;
        TL_HEAD = 0xFFD9DCDF; TL_NUM = 0xFF50565C; TL_CUR = 0xFF2E4A66; TL_INK = 0xFF1E2226; TL_TWEEN = 0xFFC3C0DA;
        TL_FILL = 0xFFC4C9CD; TL_EMPTY = 0xFFF4F5F6; TL_FIVE = 0xFFDDE0E3; TL_CELL = 0xFFEBEDEF;
        TL_KEYLINE = 0xFF8D9399; TL_CELLLINE = 0xFFD3D7DA; NOTE = 0xFF3E6C99; SND_ROW = 0xFFE4EAF0;
        SND_LINE = 0xFFCFD8E0; CLIP = 0xFFBCCCDB; CLIP_SEL = 0xFF9DB6CE; CLIP_INK = 0xFF26435F; DLG = 0xFFF0F1F2;
        DLG_TEXT = 0xFF3A4046; DLG_BTN = 0xFF2F5F8F;
    }

    private static void dark() {
        R_PANEL = 4; R_BTN = 3; GLOSS = false;
        FILL = 0xFF2269B5; LINK = 0xFF7CBCFA; EDGE = 0x55FFFFFF;
        ORANGE = 0xFF4BA3F5; GREEN = 0xFF2269B5; OK = 0xFF5CC48D; WORK = 0xFF282828; INK = 0xFFE6E6E6;
        INK2 = 0xFFC4C4C4; INK3 = 0xFFA6A6A6; OFF = 0xFF8C8C8C; PURPLE = 0xFFC0A8F5; SOUND = 0xFF9CCBFA;
        DANGER = 0xFFFF8A80; PAPER = 0xFF454545; SUNK = 0xFF383838; FIELD = 0xFF3A3A3A; FIELD_LINE = 0xFF666666;
        CHIP = 0x1FFFFFFF; LINE = 0x66FFFFFF; HAIR = 0x26FFFFFF; GLASS = 0xFF454545; GLASS_LINE = 0xFF1F1F1F;
        GLASS_ON = 0xFF2269B5; MINI = 0xFF2B2B2B; THUMB = 0xFF2B2B2B; SCENES = 0xFF323232; TRACK_A = 0xFF3D3D3D;
        TRACK_B = 0xFF4A4A4A; TOOLS_TOP = 0xFF454545; TOOLS_BOTTOM = 0xFF454545; TOOLS_LINE = 0xFF1F1F1F;
        TOOL_ON = 0xFF2269B5; TOOL_INK = 0xFFDADADA; TOOL_ON_INK = 0xFFFFFFFF; PL_BG = 0xFF383838;
        PL_CARD = 0xFF505050; PL_DOWN = 0xFF666666; PL_TRACK = 0xFF5E5E5E; PL_PLAY = 0xFF3B8EEA;
        PL_PLAY_DOWN = 0xFF2269B5; TL_SYM = 0xFF3E3A48; TL_ROW = 0xFF2E2E2E; TL_LINE = 0xFF6E6E6E;
        TL_HEAD = 0xFF3A3A3A; TL_NUM = 0xFFBDBDBD; TL_CUR = 0xFF2269B5; TL_INK = 0xFFF0F0F0; TL_TWEEN = 0xFF655B8C;
        TL_FILL = 0xFF6B6B6B; TL_EMPTY = 0xFF565656; TL_FIVE = 0xFF383838; TL_CELL = 0xFF424242;
        TL_KEYLINE = 0xFF8A8A8A; TL_CELLLINE = 0xFF363636; NOTE = 0xFF64B0F5; SND_ROW = 0xFF39414A;
        SND_LINE = 0xFF2F363E; CLIP = 0xFF35506B; CLIP_SEL = 0xFF44688C; CLIP_INK = 0xFFD6EBFF; DLG = 0xFF4A4A4A;
        DLG_TEXT = 0xFFD6D6D6; DLG_BTN = 0xFF7CBCFA;
    }
}
