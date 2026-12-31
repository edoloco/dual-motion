// DUAL Motion para Nintendo Switch (homebrew, libnx): pantalla, táctil, Joy-Con, letra del sistema y microSD.
// Toda la interfaz está en app.cpp (que también se prueba en Linux con test/app_test.cpp).
#include <dirent.h>
#include <sys/stat.h>
#include <switch.h>

#include <cstring>
#include <string>
#include <vector>

#include "app.hpp"

using namespace dm;

static uint32_t mapButtons(u64 b) {
    uint32_t r = 0;
    if (b & HidNpadButton_A) r |= B_A;
    if (b & HidNpadButton_B) r |= B_B;
    if (b & HidNpadButton_X) r |= B_X;
    if (b & HidNpadButton_Y) r |= B_Y;
    if (b & HidNpadButton_L) r |= B_L;
    if (b & HidNpadButton_R) r |= B_R;
    if (b & HidNpadButton_ZL) r |= B_ZL;
    if (b & HidNpadButton_ZR) r |= B_ZR;
    if (b & HidNpadButton_Plus) r |= B_PLUS;
    if (b & HidNpadButton_Minus) r |= B_MINUS;
    if (b & HidNpadButton_Left) r |= B_LEFT;
    if (b & HidNpadButton_Right) r |= B_RIGHT;
    if (b & HidNpadButton_Up) r |= B_UP;
    if (b & HidNpadButton_Down) r |= B_DOWN;
    return r;
}

/** Teclado de la consola (solo se puede abrir si DUAL Motion corre como juego, no desde el álbum). */
static bool askText(const std::string& title, const std::string& def, std::string& out) {
    AppletType t = appletGetAppletType();
    if (t != AppletType_Application && t != AppletType_SystemApplication) return false;
    SwkbdConfig kbd;
    if (R_FAILED(swkbdCreate(&kbd, 0))) return false;
    swkbdConfigMakePresetDefault(&kbd);
    swkbdConfigSetHeaderText(&kbd, title.c_str());
    swkbdConfigSetGuideText(&kbd, title.c_str());
    swkbdConfigSetInitialText(&kbd, def.c_str());
    swkbdConfigSetStringLenMax(&kbd, 60);
    char buf[256] = {0};
    Result rc = swkbdShow(&kbd, buf, sizeof buf);
    swkbdClose(&kbd);
    if (R_FAILED(rc)) return false;
    out = buf;
    return true;
}

int main(int argc, char** argv) {
    (void)argc; (void)argv;
    // la letra del sistema (la misma de los menús de la consola)
    plutovg_font_face_t* font = nullptr;
    PlFontData fd;
    if (R_SUCCEEDED(plInitialize(PlServiceType_User)) && R_SUCCEEDED(plGetSharedFontByType(&fd, PlSharedFontType_Standard)))
        font = plutovg_font_face_load_from_data(fd.address, fd.size, 0, nullptr, nullptr);

    padConfigureInput(8, HidNpadStyleSet_NpadStandard);
    PadState pad;
    padInitializeAny(&pad);
    hidInitializeTouchScreen();

    Framebuffer fb;
    framebufferCreate(&fb, nwindowGetDefault(), App::W, App::H, PIXEL_FORMAT_RGBA_8888, 2);
    framebufferMakeLinear(&fb);

    Platform pf;
    pf.dataDir = "sdmc:/switch/DualMotion";
    pf.searchDirs = {pf.dataDir, "sdmc:"};
    pf.now = [] { return armTicksToNs(armGetSystemTick()) / 1e9; };
    pf.askText = askText;
    pf.listDir = [](const std::string& d) {
        std::vector<std::string> v;
        std::string dir = d == "sdmc:" ? "sdmc:/" : d;
        if (DIR* dd = opendir(dir.c_str())) {
            while (dirent* e = readdir(dd)) if (e->d_name[0] != '.') v.push_back(e->d_name);
            closedir(dd);
        }
        return v;
    };
    pf.makeDir = [](const std::string& d) { mkdir("sdmc:/switch", 0777); mkdir(d.c_str(), 0777); };

    App* app = new App(pf, font);
    app->start();

    // dedos: id del sistema → si estaba tocando
    std::vector<u32> prev;
    while (appletMainLoop() && !app->wantsExit()) {
        padUpdate(&pad);
        u64 down = padGetButtonsDown(&pad), held = padGetButtons(&pad);
        app->buttons(mapButtons(down), mapButtons(held));
        HidAnalogStickState ls = padGetStickPos(&pad, 0), rs = padGetStickPos(&pad, 1);
        app->sticks(ls.x / 32767.f, ls.y / 32767.f, rs.x / 32767.f, rs.y / 32767.f);

        HidTouchScreenState ts = {0};
        std::vector<u32> now;
        if (hidGetTouchScreenStates(&ts, 1)) {
            for (s32 i = 0; i < ts.count && i < 2; i++) {
                const HidTouchState& t = ts.touches[i];
                now.push_back(t.finger_id);
                bool was = false;
                for (u32 p : prev) if (p == t.finger_id) was = true;
                if (was) app->touchMove((int)t.finger_id, (float)t.x, (float)t.y);
                else app->touchDown((int)t.finger_id, (float)t.x, (float)t.y);
            }
        }
        for (u32 p : prev) {
            bool still = false;
            for (u32 n : now) if (n == p) still = true;
            if (!still) app->touchUp((int)p);
        }
        prev = now;

        app->tick();
        if (app->draw()) {
            u32 stride;
            u32* dst = (u32*)framebufferBegin(&fb, &stride);
            const u32* src = (const u32*)plutovg_surface_get_data(app->surface());
            int sstride = plutovg_surface_get_stride(app->surface()) / 4;
            u32 dstride = stride / 4;
            // PlutoVG: 0xAARRGGBB → la pantalla: bytes R, G, B, A
            for (int y = 0; y < App::H; y++) {
                const u32* s = src + y * sstride;
                u32* d = dst + y * dstride;
                for (int x = 0; x < App::W; x++) {
                    u32 v = s[x];
                    d[x] = (v & 0xFF00FF00u) | ((v >> 16) & 0xFFu) | ((v & 0xFFu) << 16);
                }
            }
            framebufferEnd(&fb);
        } else {
            svcSleepThread(4000000);  // nada nuevo: no gasta batería
        }
    }
    app->onExit();  // al salir (también desde HOME): todo queda guardado
    delete app;
    framebufferClose(&fb);
    if (font) plutovg_font_face_destroy(font);
    plExit();
    return 0;
}
