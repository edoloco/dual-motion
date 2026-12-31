// Prueba de la interfaz en Linux: maneja la app con toques y botones simulados y guarda capturas (PNG).
#include <dirent.h>
#include <sys/stat.h>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <string>

#include "../source/app.hpp"

using namespace dm;

static double T = 0;  // reloj simulado
static App* app;

static void shot(const char* name) {
    app->draw();
    std::string p = std::string("/tmp/swapp/") + name + ".png";
    plutovg_surface_write_to_png(app->surface(), p.c_str());
}
static void tap(float x, float y) { app->touchDown(1, x, y); app->touchUp(1); app->tick(); app->draw(); }
static void drag(float x0, float y0, float x1, float y1, int steps = 30) {
    app->touchDown(1, x0, y0);
    for (int i = 1; i <= steps; i++) {
        float t = i / (float)steps;
        // una curva, no una recta
        app->touchMove(1, x0 + (x1 - x0) * t, y0 + (y1 - y0) * t + 40 * sinf(t * 6.28f));
    }
    app->touchUp(1);
    app->tick();
    app->draw();
}
static void btn(uint32_t b) { app->buttons(b, b); app->tick(); app->draw(); }

int main(int argc, char** argv) {
    Platform pf;
    pf.dataDir = "/tmp/swapp/DualMotion";
    pf.searchDirs = {pf.dataDir, "/tmp/swapp"};
    pf.now = [] { return T; };
    pf.askText = [](const std::string&, const std::string& def, std::string& out) { out = def; return true; };
    pf.listDir = [](const std::string& d) {
        std::vector<std::string> v;
        if (DIR* dd = opendir(d.c_str())) { while (dirent* e = readdir(dd)) if (e->d_name[0] != '.') v.push_back(e->d_name); closedir(dd); }
        return v;
    };
    pf.makeDir = [](const std::string& d) { mkdir(d.c_str(), 0777); };
    plutovg_font_face_t* font = plutovg_font_face_load_from_file(argc > 1 ? argv[1] : "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 0);
    app = new App(pf, font);
    app->start();
    shot("a0_inicio");
    // pincel rojo grueso
    tap(56, 192 + 10 + 50 + 20);     // Pincel
    tap(10 + 13 + 32 * 0, 192 + 218 + 32 + 13);  // rojo (fila 2, col 1)
    for (int i = 0; i < 3; i++) tap(112 - 38 + 15, 192 + 218 + 160 + 12 + 29); // grosor +
    drag(400, 400, 900, 450);
    // lápiz azul
    tap(56, 192 + 10 + 20);           // Lápiz
    tap(10 + 13 + 32 * 2, 192 + 218 + 64 + 13);  // azul
    drag(380, 520, 950, 560);
    shot("a1_dibujo");
    // clave en el fotograma 6 y otro dibujo
    for (int i = 0; i < 5; i++) btn(B_R);
    btn(B_X);
    drag(450, 300, 800, 330);
    btn(B_MINUS);  // cebolla
    shot("a2_clave_cebolla");
    // borrar un trazo
    tap(56, 192 + 10 + 100 + 20);    // Borrar
    drag(620, 280, 640, 360, 10);
    shot("a3_borrado");
    // reproducir
    btn(B_A); T += 0.12; app->tick(); shot("a4_reproduciendo"); btn(B_A);
    // menú y guardar
    btn(B_PLUS); shot("a5_menu");
    btn(B_A);    // Guardar (nombre por defecto)
    T += 5; app->tick(); shot("a6_guardado");
    // abrir
    btn(B_PLUS); btn(B_DOWN); btn(B_DOWN); btn(B_A); shot("a7_abrir");
    btn(B_B);
    // nuevo y recuperar
    btn(B_PLUS); for (int i = 0; i < 3; i++) btn(B_DOWN); btn(B_A); shot("a8_nuevo");
    btn(B_PLUS); for (int i = 0; i < 4; i++) btn(B_DOWN); btn(B_A); shot("a9_recuperar");
    btn(B_A); T += 5; app->tick(); shot("b0_recuperado");
    app->onExit();
    delete app;
    printf("listo\n");
    return 0;
}
