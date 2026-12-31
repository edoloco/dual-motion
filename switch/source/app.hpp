// DUAL Motion para Nintendo Switch: la interfaz y la lógica, sin depender de la consola (se prueba en Linux).
#pragma once
#include <cstdint>
#include <functional>
#include <string>
#include <vector>

#include "core/dmo.hpp"
#include "core/render.hpp"
#include "core/tools.hpp"

namespace dm {

/** Lo que la app le pide a la consola (o a la prueba en Linux). */
struct Platform {
    std::string dataDir;                                   // carpeta de DUAL Motion (sdmc:/switch/DualMotion)
    std::vector<std::string> searchDirs;                   // dónde buscar .dmo para abrir
    std::function<double()> now;                           // segundos
    std::function<bool(const std::string& title, const std::string& def, std::string& out)> askText;  // teclado
    std::function<std::vector<std::string>(const std::string& dir)> listDir;  // nombres de archivo
    std::function<void(const std::string& dir)> makeDir;
};

// Botones (como los de la consola)
enum Btn : uint32_t {
    B_A = 1, B_B = 2, B_X = 4, B_Y = 8, B_L = 16, B_R = 32, B_ZL = 64, B_ZR = 128,
    B_PLUS = 256, B_MINUS = 512, B_LEFT = 1024, B_RIGHT = 2048, B_UP = 4096, B_DOWN = 8192,
};

class App {
  public:
    static const int W = 1280, H = 720;
    App(Platform pf, plutovg_font_face_t* font);
    ~App();

    void start();                      // abre lo último (autoguardado) o un documento nuevo
    void touchDown(int id, float x, float y);
    void touchMove(int id, float x, float y);
    void touchUp(int id);
    void buttons(uint32_t down, uint32_t held);
    void sticks(float lx, float ly, float rx, float ry);   // -1..1
    void tick();                       // una vez por cuadro de pantalla
    /** Dibuja si cambió algo; true si hay que mostrar la imagen nueva. */
    bool draw();
    plutovg_surface_t* surface() const { return surf; }
    bool wantsExit() const { return exitReq; }
    void onExit();                     // guarda todo antes de salir

  private:
    Platform pf;
    plutovg_font_face_t* font;
    plutovg_surface_t* surf;
    plutovg_canvas_t* cv;
    plutovg_surface_t* stageCache = nullptr;
    bool cacheOk = false, dirty = true, exitReq = false;

    Project proj;
    Renderer rend;
    std::string path;          // archivo abierto ("" = sin guardar)
    bool unsaved = false;      // cambios desde el último guardado en el archivo
    double changedAt = -1;     // para el autoguardado

    // estado de trabajo
    int layer = 0, frame = 0;
    int tool = 0;              // 0 lápiz, 1 pincel, 2 borrador, 3 mano
    int32_t color = (int32_t)0xFF000000;
    int width = 3;
    bool onionOn = false, playing = false;
    double playT0 = 0;
    int playF0 = 0;

    // vista de la mesa
    float vs = 1, vx = 0, vy = 0;
    bool viewSet = false;

    // deshacer
    std::vector<std::string> undoS, redoS;

    // toques
    struct Touch { int id; float x, y, x0, y0; bool active; };
    Touch t1{-1, 0, 0, 0, 0, false}, t2{-1, 0, 0, 0, 0, false};
    int dragMode = 0;          // 0 nada, 1 dibujar, 2 mover vista, 3 pellizco, 4 línea de tiempo, 5 botón
    std::vector<Pt> stroke;    // en coordenadas de la capa
    std::vector<Pt> strokeScreen;
    float pinchD0 = 0, pinchS0 = 1, pinchX0 = 0, pinchY0 = 0, pinchVX0 = 0, pinchVY0 = 0;
    bool erasedAny = false;
    int tlScroll = 0, layerScroll = 0;

    // ventanas
    enum Modal { NONE, MENU, OPEN, RECOVER, ABOUT } modal = NONE;
    std::vector<std::string> files;   // rutas para Abrir / Recuperar
    int sel = 0, listScroll = 0;
    std::string toastMsg;
    double toastUntil = 0;

    // ---- acciones
    void toast(const std::string& m);
    void pushUndo();
    void undo();
    void redo();
    void changed();            // el documento cambió
    void newDoc();
    bool openPath(const std::string& p);
    void save(bool as);
    void autosave();
    void backupCurrent();
    bool hasContent() const;
    void setFrame(int f);
    void setLayer(int l);
    void togglePlay();
    void keyframe(bool blank);
    void insertFrame();
    void deleteFrame();
    void addLayer();
    void deleteLayer();
    void showOpen(bool recover);
    void menuPick(int i);

    // ---- vista
    void fitView();
    bool layerInv(float sx, float sy, float& lx, float& ly);
    void endStroke();
    void eraseAt(float sx, float sy);

    // ---- dibujo de la interfaz
    void drawTop();
    void drawTimeline();
    void drawTools();
    void drawRight();
    void drawStage();
    void drawModal();
    void drawToast();
    void text(const std::string& s, float x, float y, float size, uint32_t argb, int align = 0);
    void button(float x, float y, float w, float h, const std::string& label, bool on = false, float size = 17);
    void rect(float x, float y, float w, float h, uint32_t argb, float r = 0);

    // ---- zonas
    struct Zone { float x, y, w, h; int id; };
    std::vector<Zone> zones;
    int zoneAt(float x, float y) const;
    void zone(float x, float y, float w, float h, int id) { zones.push_back({x, y, w, h, id}); }
    void pressZone(int id, float x, float y);
    int pressed = -1;
};

}  // namespace dm
