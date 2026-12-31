#include "app.hpp"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <ctime>

namespace dm {

// ---------------------------------------------------------------- medidas de la pantalla (1280×720)
static const float TOP_H = 52;                 // barra de arriba
static const float TL_Y = TOP_H, TL_H = 140;   // línea de tiempo
static const float TL_HEAD = 24, ROW_H = 29, NAME_W = 190, CELL_W = 16;
static const float LEFT_W = 112, RIGHT_W = 120;
static const float SX0 = LEFT_W, SY0 = TL_Y + TL_H, SX1 = App::W - RIGHT_W, SY1 = App::H;

static const uint32_t BG = 0xFF8A8A8A, PANEL = 0xFFF4F4F4, INK = 0xFF222222, GREEN = 0xFF2FA866, ORANGE = 0xFFF57C1F,
                      RED = 0xFFE53935, LINE = 0xFFD0D0D0;

static const int32_t PALETTE[15] = {(int32_t)0xFF000000, (int32_t)0xFFFFFFFF, (int32_t)0xFF757575, (int32_t)0xFFE53935,
                                    (int32_t)0xFFF57C1F, (int32_t)0xFFFDD835, (int32_t)0xFF43A047, (int32_t)0xFF00897B,
                                    (int32_t)0xFF1E88E5, (int32_t)0xFF3949AB, (int32_t)0xFF8E24AA, (int32_t)0xFFEC407A,
                                    (int32_t)0xFF6D4C41, (int32_t)0xFFFFCCBC, (int32_t)0xFFB3E5FC};

static const char* TOOL_NAMES[4] = {"Lápiz", "Pincel", "Borrar", "Mano"};
static const char* RIGHT_NAMES[9] = {"Clave", "Vacía", "+ Fotog.", "- Fotog.", "+ Capa", "- Capa", "Deshacer", "Rehacer", "Cebolla"};
static const char* RIGHT_KEYS[9] = {"X", "", "", "", "", "", "B", "Y", "-"};
static const char* MENU_ITEMS[7] = {"Guardar", "Guardar como…", "Abrir…", "Nuevo documento", "Recuperar trabajo sin guardar…",
                                    "Acerca de DUAL Motion", "Salir"};

// ids de las zonas tocables
enum { Z_TOOL = 100, Z_COLOR = 200, Z_WMINUS = 300, Z_WPLUS = 301, Z_RIGHT = 400, Z_MENU = 500, Z_FIRST = 501, Z_PREV = 502,
       Z_PLAY = 503, Z_NEXT = 504, Z_LAST = 505, Z_LAYER = 600, Z_EYE = 700, Z_FRAMES = 800, Z_ITEM = 900, Z_CLOSE = 990,
       Z_MITEM = 1000 };

App::App(Platform p, plutovg_font_face_t* f) : pf(std::move(p)), font(f) {
    surf = plutovg_surface_create(W, H);
    cv = plutovg_canvas_create(surf);
    rend.font = font;
}

App::~App() {
    rend.reset(nullptr);
    if (stageCache) plutovg_surface_destroy(stageCache);
    plutovg_canvas_destroy(cv);
    plutovg_surface_destroy(surf);
}

// ---------------------------------------------------------------- inicio, guardar, abrir
static std::string baseName(const std::string& p) {
    size_t s = p.find_last_of('/');
    std::string n = s == std::string::npos ? p : p.substr(s + 1);
    if (n.size() > 4 && n.substr(n.size() - 4) == ".dmo") n = n.substr(0, n.size() - 4);
    return n;
}

static bool fileExists(const std::string& p) {
    FILE* f = fopen(p.c_str(), "rb");
    if (!f) return false;
    fclose(f);
    return true;
}

void App::start() {
    pf.makeDir(pf.dataDir);
    pf.makeDir(pf.dataDir + "/Recuperados");
    std::string auto_ = pf.dataDir + "/autoguardado.dmo";
    std::string state = pf.dataDir + "/estado.txt";
    std::string last;
    bool lastUnsaved = false;
    if (FILE* f = fopen(state.c_str(), "rb")) {
        char buf[1024];
        if (fgets(buf, sizeof buf, f)) { last = buf; while (!last.empty() && (last.back() == '\n' || last.back() == '\r')) last.pop_back(); }
        if (fgets(buf, sizeof buf, f)) lastUnsaved = buf[0] == '1';
        fclose(f);
    }
    std::string err;
    if (fileExists(auto_) && readDmo(auto_, proj, err)) {  // lo último en que se trabajó, aunque no se haya guardado
        path = last;
        unsaved = lastUnsaved;
    } else if (!last.empty() && readDmo(last, proj, err)) {
        path = last;
    } else {
        proj = Project();
        path.clear();
    }
    rend.reset(&proj);
    layer = 0;
    frame = 0;
    viewSet = false;
    dirty = true;
    cacheOk = false;
}

void App::toast(const std::string& m) {
    toastMsg = m;
    toastUntil = pf.now() + 2.8;
    dirty = true;
}

void App::pushUndo() {
    undoS.push_back(proj.doc.toJson().dump());
    if (undoS.size() > 40) undoS.erase(undoS.begin());
    redoS.clear();
}

void App::undo() {
    if (undoS.empty()) { toast("No hay nada para deshacer"); return; }
    redoS.push_back(proj.doc.toJson().dump());
    bool ok;
    proj.doc.load(Json::parse(undoS.back(), &ok));
    undoS.pop_back();
    setLayer(layer);
    changed();
}

void App::redo() {
    if (redoS.empty()) { toast("No hay nada para rehacer"); return; }
    undoS.push_back(proj.doc.toJson().dump());
    bool ok;
    proj.doc.load(Json::parse(redoS.back(), &ok));
    redoS.pop_back();
    setLayer(layer);
    changed();
}

void App::changed() {
    unsaved = true;
    changedAt = pf.now();
    cacheOk = false;
    dirty = true;
}

bool App::hasContent() const {
    if (!proj.doc.symbols.empty() || !proj.parts.empty()) return true;
    for (auto& L : proj.doc.layers)
        for (auto& k : L.keys) if (!k.second.shapes.empty()) return true;
    return false;
}

/** Lo que estaba abierto queda en Recuperados antes de reemplazarlo (como en el teléfono y el PC). */
void App::backupCurrent() {
    if (!hasContent()) return;
    char stamp[32];
    time_t t = time(nullptr);
    strftime(stamp, sizeof stamp, "%Y-%m-%d %H.%M.%S", localtime(&t));
    std::string name = path.empty() ? "Sin guardar" : baseName(path);
    std::string err;
    writeDmo(pf.dataDir + "/Recuperados/" + stamp + " - " + name + ".dmo", proj, err);
    // quedan las últimas 40
    std::vector<std::string> all;
    for (auto& f : pf.listDir(pf.dataDir + "/Recuperados")) if (f.size() > 4 && f.substr(f.size() - 4) == ".dmo") all.push_back(f);
    std::sort(all.begin(), all.end());
    for (size_t i = 0; i + 40 < all.size(); i++) remove((pf.dataDir + "/Recuperados/" + all[i]).c_str());
}

void App::newDoc() {
    backupCurrent();
    proj = Project();
    rend.reset(&proj);
    path.clear();
    unsaved = false;
    undoS.clear(); redoS.clear();
    layer = 0; frame = 0;
    viewSet = false;
    changed();
    unsaved = false;
    toast("Documento nuevo (lo anterior quedó en Recuperar trabajo)");
}

bool App::openPath(const std::string& p) {
    Project np;
    std::string err;
    if (!readDmo(p, np, err)) { toast("No se pudo abrir: " + err); return false; }
    backupCurrent();
    proj = std::move(np);
    rend.reset(&proj);
    path = p;
    unsaved = false;
    undoS.clear(); redoS.clear();
    layer = 0; frame = 0;
    viewSet = false;
    cacheOk = false;
    dirty = true;
    changedAt = pf.now();  // el autoguardado pasa a ser este
    toast("Abierto: " + baseName(p));
    return true;
}

void App::save(bool as) {
    std::string target = path;
    if (target.empty() || as) {
        std::string def = path.empty() ? "Animacion" : baseName(path) + (as ? " (copia)" : "");
        std::string name;
        if (!pf.askText("Nombre del proyecto", def, name) || name.empty()) {
            // sin teclado (modo applet): un nombre con la fecha
            char stamp[40];
            time_t t = time(nullptr);
            strftime(stamp, sizeof stamp, "Animacion %Y-%m-%d %H.%M", localtime(&t));
            name = stamp;
        }
        for (auto& ch : name) if (std::string("\\/:*?\"<>|").find(ch) != std::string::npos) ch = '-';
        target = pf.dataDir + "/" + name + ".dmo";
        for (int i = 2; fileExists(target); i++) target = pf.dataDir + "/" + name + " (" + std::to_string(i) + ").dmo";
    }
    std::string err;
    if (!writeDmo(target, proj, err)) { toast("No se pudo guardar: " + err); return; }
    path = target;
    unsaved = false;
    autosave();
    toast("Guardado: " + baseName(path) + ".dmo");
}

void App::autosave() {
    std::string err;
    writeDmo(pf.dataDir + "/autoguardado.dmo", proj, err);
    if (FILE* f = fopen((pf.dataDir + "/estado.txt").c_str(), "wb")) {
        fprintf(f, "%s\n%d\n", path.c_str(), unsaved ? 1 : 0);
        fclose(f);
    }
    changedAt = -1;
}

void App::onExit() {
    if (dragMode == 1) endStroke();
    autosave();
}

// ---------------------------------------------------------------- fotogramas y capas
void App::setFrame(int f) {
    frame = std::max(0, std::min(1999, f));
    cacheOk = false;
    dirty = true;
}

void App::setLayer(int l) {
    layer = std::max(0, std::min((int)proj.doc.layers.size() - 1, l));
    cacheOk = false;
    dirty = true;
}

void App::togglePlay() {
    playing = !playing;
    if (playing) {
        playT0 = pf.now();
        playF0 = frame >= timelineLength(proj.doc.layers) - 1 ? 0 : frame;
        frame = playF0;
    }
    cacheOk = false;
    dirty = true;
}

void App::keyframe(bool blank) {
    pushUndo();
    if (!proj.doc.key(layer, frame, blank)) { undoS.pop_back(); toast("Ya hay un clave aquí"); return; }
    changed();
}

void App::insertFrame() { pushUndo(); proj.doc.frame(layer, frame); changed(); }

void App::deleteFrame() {
    pushUndo();
    if (!proj.doc.delFrame(layer, frame)) { undoS.pop_back(); return; }
    changed();
}

void App::addLayer() {
    pushUndo();
    setLayer(proj.doc.addLayer(layer));
    changed();
}

void App::deleteLayer() {
    if (proj.doc.layers.size() <= 1) { toast("Tiene que quedar al menos una capa"); return; }
    pushUndo();
    proj.doc.delLayer(layer);
    setLayer(layer);
    changed();
}

// ---------------------------------------------------------------- vista de la mesa
void App::fitView() {
    float w = SX1 - SX0 - 40, h = SY1 - SY0 - 40;
    vs = std::min(w / proj.doc.w, h / proj.doc.h);
    vx = SX0 + (SX1 - SX0 - proj.doc.w * vs) / 2;
    vy = SY0 + (SY1 - SY0 - proj.doc.h * vs) / 2;
    viewSet = true;
    cacheOk = false;
}

/** Pantalla → coordenadas del clave de la capa actual (sin su transformación). */
bool App::layerInv(float sx, float sy, float& lx, float& ly) {
    float dx = (sx - vx) / vs, dy = (sy - vy) / vs;
    lx = dx; ly = dy;
    if (layer >= (int)proj.doc.layers.size()) return false;
    Pose p;
    if (pose(proj.doc.layers[layer], frame, p)) {
        plutovg_matrix_t m = poseMatrix(p), inv;
        if (plutovg_matrix_invert(&m, &inv)) {
            lx = inv.a * dx + inv.c * dy + inv.e;
            ly = inv.b * dx + inv.d * dy + inv.f;
        }
    }
    return true;
}

void App::endStroke() {
    if (stroke.empty()) { dragMode = 0; return; }
    Layer& L = proj.doc.layers[layer];
    if (tool == 0) {
        Shape s;
        s.n = smooth(stroke, 1.2f / vs);
        s.stroke = color;
        s.width = (float)width;
        pushUndo();
        proj.doc.addShape(layer, frame, s);
        changed();
    } else if (tool == 1) {
        Shape s;
        if (brushShape(stroke, width * 3.f + 2, color, s)) {
            pushUndo();
            proj.doc.addShape(layer, frame, s);
            changed();
        }
    }
    (void)L;
    stroke.clear();
    strokeScreen.clear();
    dragMode = 0;
    dirty = true;
}

void App::eraseAt(float sx, float sy) {
    float lx, ly;
    layerInv(sx, sy, lx, ly);
    Layer& L = proj.doc.layers[layer];
    Pose p;
    if (!pose(L, frame, p)) return;
    std::vector<int> hit;
    for (size_t i = 0; i < p.key.shapes.size(); i++)
        if (hitShape(p.key.shapes[i], lx, ly, 7 / vs)) hit.push_back((int)i);
    if (hit.empty()) return;
    if (!erasedAny) { pushUndo(); erasedAny = true; }
    proj.doc.removeShapes(layer, frame, hit);
    changed();
}

// ---------------------------------------------------------------- toques
int App::zoneAt(float x, float y) const {
    for (int i = (int)zones.size() - 1; i >= 0; i--) {
        const Zone& z = zones[i];
        if (x >= z.x && x < z.x + z.w && y >= z.y && y < z.y + z.h) return z.id;
    }
    return -1;
}

static bool inStage(float x, float y) { return x >= SX0 && x < SX1 && y >= SY0 && y < SY1; }

void App::touchDown(int id, float x, float y) {
    if (!t1.active) {
        t1 = {id, x, y, x, y, true};
        if (modal != NONE) { pressed = zoneAt(x, y); dragMode = 6; return; }
        if (playing && inStage(x, y)) { togglePlay(); dragMode = 0; return; }
        int z = zoneAt(x, y);
        if (z == Z_FRAMES) {
            dragMode = 4;
            int l = layerScroll + (int)((y - TL_Y - TL_HEAD) / ROW_H);
            if (l >= 0 && l < (int)proj.doc.layers.size()) setLayer(l);
            setFrame(tlScroll + (int)((x - NAME_W) / CELL_W));
            return;
        }
        if (z >= 0) { dragMode = 5; pressed = z; dirty = true; return; }
        if (inStage(x, y)) {
            if (tool == 3) { dragMode = 2; pinchVX0 = vx; pinchVY0 = vy; return; }
            if (proj.doc.layers[layer].lock) { toast("La capa está bloqueada"); dragMode = 0; return; }
            if (proj.doc.layers[layer].audio) { toast("Es una capa de sonido"); dragMode = 0; return; }
            dragMode = 1;
            erasedAny = false;
            if (tool == 2) { eraseAt(x, y); strokeScreen = {{x, y}}; return; }
            float lx, ly;
            layerInv(x, y, lx, ly);
            stroke = {{lx, ly}};
            strokeScreen = {{x, y}};
            dirty = true;
        }
        return;
    }
    if (!t2.active && id != t1.id) {
        t2 = {id, x, y, x, y, true};
        if (dragMode == 1 || dragMode == 2) {  // dos dedos en la mesa: acercar y mover
            if (dragMode == 1 && tool == 2 && erasedAny) { /* lo borrado queda */ }
            stroke.clear(); strokeScreen.clear();
            dragMode = 3;
            pinchD0 = std::hypot(t2.x - t1.x, t2.y - t1.y);
            pinchS0 = vs;
            pinchX0 = (t1.x + t2.x) / 2; pinchY0 = (t1.y + t2.y) / 2;
            pinchVX0 = vx; pinchVY0 = vy;
            dirty = true;
        }
    }
}

void App::touchMove(int id, float x, float y) {
    Touch* t = id == t1.id ? &t1 : id == t2.id ? &t2 : nullptr;
    if (!t || !t->active) return;
    t->x = x; t->y = y;
    switch (dragMode) {
        case 1: {
            if (tool == 2) { eraseAt(x, y); strokeScreen.push_back({x, y}); dirty = true; break; }
            Pt last = strokeScreen.back();
            if (std::hypot(x - last.x, y - last.y) < 2) break;
            float lx, ly;
            layerInv(x, y, lx, ly);
            stroke.push_back({lx, ly});
            strokeScreen.push_back({x, y});
            dirty = true;
            break;
        }
        case 2:
            vx = pinchVX0 + (t1.x - t1.x0);
            vy = pinchVY0 + (t1.y - t1.y0);
            cacheOk = false; dirty = true;
            break;
        case 3: {
            if (!t2.active) break;
            float d = std::hypot(t2.x - t1.x, t2.y - t1.y);
            float ns = std::max(0.05f, std::min(20.f, pinchS0 * d / std::max(10.f, pinchD0)));
            float cx = (t1.x + t2.x) / 2, cy = (t1.y + t2.y) / 2;
            // el punto bajo los dedos se queda quieto
            float docX = (pinchX0 - pinchVX0) / pinchS0, docY = (pinchY0 - pinchVY0) / pinchS0;
            vs = ns;
            vx = cx - docX * ns;
            vy = cy - docY * ns;
            cacheOk = false; dirty = true;
            break;
        }
        case 4: {
            setFrame(tlScroll + (int)((x - NAME_W) / CELL_W));
            break;
        }
        case 6:
            if (modal == OPEN || modal == RECOVER) {
                int d = (int)((t1.y0 - y) / 46);
                if (std::fabs(t1.y0 - y) > 20) { pressed = -1; }
                if (d != 0) { listScroll = std::max(0, std::min((int)files.size() - 1, listScroll + d)); t1.y0 = y; dirty = true; }
            }
            break;
    }
}

void App::touchUp(int id) {
    if (id == t2.id) { t2.active = false; t2.id = -1; if (dragMode == 3) dragMode = 7; return; }
    if (id != t1.id) return;
    t1.active = false; t1.id = -1;
    int mode = dragMode;
    dragMode = 0;
    if (mode == 1) { if (tool == 2) { strokeScreen.clear(); dirty = true; } else { dragMode = 1; endStroke(); } }
    else if (mode == 5 || mode == 6) {
        int z = zoneAt(t1.x, t1.y);
        if (z == pressed && z >= 0) pressZone(z, t1.x, t1.y);
        else if (mode == 6 && pressed < 0 && z < 0 && modal != NONE && std::hypot(t1.x - t1.x0, t1.y - t1.y0) < 12) { modal = NONE; }
        pressed = -1;
        dirty = true;
    }
    if (t2.active) { t2.active = false; t2.id = -1; }
}

void App::pressZone(int z, float x, float y) {
    (void)x; (void)y;
    if (modal == MENU) {
        if (z >= Z_MITEM && z < Z_MITEM + 7) { modal = NONE; menuPick(z - Z_MITEM); }
        else if (z == Z_CLOSE) modal = NONE;
        return;
    }
    if (modal == OPEN || modal == RECOVER) {
        if (z >= Z_ITEM && z < Z_ITEM + 80) {
            int i = z - Z_ITEM;
            if (i < (int)files.size()) {
                bool rec = modal == RECOVER;
                modal = NONE;
                if (openPath(files[i]) && rec) { path.clear(); unsaved = true; toast("Recuperado. Guárdalo con Guardar como"); }
            }
        } else if (z == Z_CLOSE) modal = NONE;
        return;
    }
    if (modal == ABOUT) { modal = NONE; return; }
    if (z >= Z_TOOL && z < Z_TOOL + 4) { tool = z - Z_TOOL; return; }
    if (z >= Z_COLOR && z < Z_COLOR + 15) { color = PALETTE[z - Z_COLOR]; return; }
    if (z == Z_WMINUS) { width = std::max(1, width - (width > 8 ? 2 : 1)); return; }
    if (z == Z_WPLUS) { width = std::min(40, width + (width >= 8 ? 2 : 1)); return; }
    if (z >= Z_LAYER && z < Z_LAYER + 100) { setLayer(z - Z_LAYER); return; }
    if (z >= Z_EYE && z < Z_EYE + 100) {
        int l = z - Z_EYE;
        if (l < (int)proj.doc.layers.size()) { pushUndo(); proj.doc.layers[l].vis = !proj.doc.layers[l].vis; changed(); }
        return;
    }
    switch (z) {
        case Z_MENU: modal = MENU; sel = 0; return;
        case Z_FIRST: setFrame(0); return;
        case Z_PREV: setFrame(frame - 1); return;
        case Z_PLAY: togglePlay(); return;
        case Z_NEXT: setFrame(frame + 1); return;
        case Z_LAST: setFrame(timelineLength(proj.doc.layers) - 1); return;
    }
    if (z >= Z_RIGHT && z < Z_RIGHT + 9) {
        switch (z - Z_RIGHT) {
            case 0: keyframe(false); break;
            case 1: keyframe(true); break;
            case 2: insertFrame(); break;
            case 3: deleteFrame(); break;
            case 4: addLayer(); break;
            case 5: deleteLayer(); break;
            case 6: undo(); break;
            case 7: redo(); break;
            case 8: onionOn = !onionOn; cacheOk = false; break;
        }
    }
}

void App::menuPick(int i) {
    switch (i) {
        case 0: save(false); break;
        case 1: save(true); break;
        case 2: showOpen(false); break;
        case 3: newDoc(); break;
        case 4: showOpen(true); break;
        case 5: modal = ABOUT; break;
        case 6: onExit(); exitReq = true; break;
    }
    dirty = true;
}

void App::showOpen(bool recover) {
    files.clear();
    std::vector<std::string> dirs = recover ? std::vector<std::string>{pf.dataDir + "/Recuperados"} : pf.searchDirs;
    for (auto& d : dirs)
        for (auto& f : pf.listDir(d)) {
            if (f.size() < 5 || f.substr(f.size() - 4) != ".dmo" || f == "autoguardado.dmo") continue;
            files.push_back(d + "/" + f);
        }
    if (recover) std::sort(files.rbegin(), files.rend());  // lo más nuevo primero
    else std::sort(files.begin(), files.end());
    listScroll = 0;
    sel = 0;
    modal = recover ? RECOVER : OPEN;
    dirty = true;
}

// ---------------------------------------------------------------- botones de la consola
void App::buttons(uint32_t down, uint32_t held) {
    (void)held;
    if (!down) return;
    dirty = true;
    if (modal == MENU) {
        if (down & B_UP) sel = (sel + 6) % 7;
        if (down & B_DOWN) sel = (sel + 1) % 7;
        if (down & B_A) { modal = NONE; menuPick(sel); }
        if (down & (B_B | B_PLUS)) modal = NONE;
        return;
    }
    if (modal == OPEN || modal == RECOVER) {
        int n = (int)files.size();
        if (n && (down & B_UP)) sel = (sel + n - 1) % n;
        if (n && (down & B_DOWN)) sel = (sel + 1) % n;
        if (sel < listScroll) listScroll = sel;
        if (sel >= listScroll + 9) listScroll = sel - 8;
        if (n && (down & B_A)) { pressZone(Z_ITEM + sel, 0, 0); }
        if (down & B_B) modal = NONE;
        return;
    }
    if (modal == ABOUT) { if (down & (B_A | B_B)) modal = NONE; return; }
    if (down & B_PLUS) { modal = MENU; sel = 0; return; }
    if (down & B_A) togglePlay();
    if (playing) return;
    if (down & B_B) undo();
    if (down & B_Y) redo();
    if (down & B_X) keyframe(false);
    if (down & (B_L | B_LEFT)) setFrame(frame - 1);
    if (down & (B_R | B_RIGHT)) setFrame(frame + 1);
    if (down & B_UP) setLayer(layer - 1);
    if (down & B_DOWN) setLayer(layer + 1);
    if (down & B_ZL) tool = (tool + 3) % 4;
    if (down & B_ZR) tool = (tool + 1) % 4;
    if (down & B_MINUS) { onionOn = !onionOn; cacheOk = false; }
}

void App::sticks(float lx, float ly, float rx, float ry) {
    (void)rx;
    if (modal != NONE) return;
    bool moved = false;
    if (std::fabs(lx) > 0.15f || std::fabs(ly) > 0.15f) { vx -= lx * 14; vy += ly * 14; moved = true; }
    if (std::fabs(ry) > 0.2f) {  // acercar/alejar desde el centro de la mesa
        float cx = (SX0 + SX1) / 2, cy = (SY0 + SY1) / 2;
        float f = 1 + ry * 0.04f, ns = std::max(0.05f, std::min(20.f, vs * f));
        vx = cx - (cx - vx) * ns / vs;
        vy = cy - (cy - vy) * ns / vs;
        vs = ns;
        moved = true;
    }
    if (moved) { cacheOk = false; dirty = true; }
}

void App::tick() {
    double now = pf.now();
    if (playing) {
        int len = timelineLength(proj.doc.layers);
        int f = playF0 + (int)((now - playT0) * proj.doc.fps);
        if (len > 0) f %= len;
        if (f != frame) { frame = f; dirty = true; }
    }
    if (toastUntil > 0 && now > toastUntil) { toastUntil = 0; dirty = true; }
    // autoguardado: unos segundos después del último cambio, sin estar dibujando
    if (changedAt > 0 && now - changedAt > 3 && dragMode == 0 && !playing) autosave();
}

// ---------------------------------------------------------------- dibujo
void App::rect(float x, float y, float w, float h, uint32_t argb, float r) {
    setColor(cv, (int32_t)argb);
    plutovg_canvas_new_path(cv);
    if (r > 0) plutovg_canvas_round_rect(cv, x, y, w, h, r, r);
    else plutovg_canvas_rect(cv, x, y, w, h);
    plutovg_canvas_fill(cv);
}

void App::text(const std::string& s, float x, float y, float size, uint32_t argb, int align) {
    if (!font || s.empty()) return;
    plutovg_canvas_set_font(cv, font, size);
    setColor(cv, (int32_t)argb);
    if (align != 0) {
        float w = plutovg_canvas_text_extents(cv, s.data(), (int)s.size(), PLUTOVG_TEXT_ENCODING_UTF8, nullptr);
        x -= align == 1 ? w / 2 : w;
    }
    plutovg_canvas_fill_text(cv, s.data(), (int)s.size(), PLUTOVG_TEXT_ENCODING_UTF8, x, y);
}

void App::button(float x, float y, float w, float h, const std::string& label, bool on, float size) {
    rect(x, y, w, h, on ? GREEN : 0xFFE6E6E6, 9);
    text(label, x + w / 2, y + h / 2 + size * 0.36f, size, on ? 0xFFFFFFFF : INK, 1);
}

static void tri(plutovg_canvas_t* c, float x, float y, float s, bool right) {
    plutovg_canvas_new_path(c);
    if (right) { plutovg_canvas_move_to(c, x - s * 0.45f, y - s * 0.6f); plutovg_canvas_line_to(c, x + s * 0.6f, y); plutovg_canvas_line_to(c, x - s * 0.45f, y + s * 0.6f); }
    else { plutovg_canvas_move_to(c, x + s * 0.45f, y - s * 0.6f); plutovg_canvas_line_to(c, x - s * 0.6f, y); plutovg_canvas_line_to(c, x + s * 0.45f, y + s * 0.6f); }
    plutovg_canvas_close_path(c);
    plutovg_canvas_fill(c);
}

void App::drawTop() {
    rect(0, 0, W, TOP_H, 0xFFFFFFFF);
    rect(0, TOP_H - 2, W, 2, GREEN);
    // menú
    rect(10, 8, 104, 36, pressed == Z_MENU ? GREEN : 0xFFE6E6E6, 9);
    setColor(cv, (int32_t)INK);
    for (int i = 0; i < 3; i++) rect(22, 17 + i * 7, 20, 3, INK, 1);
    text("Menú", 50, 32, 17, INK);
    zone(10, 8, 104, 36, Z_MENU);
    // nombre
    std::string name = path.empty() ? "Sin guardar" : baseName(path);
    text(proj.doc.scene + "  ·  " + name + (unsaved ? "  •" : ""), 130, 33, 18, INK);
    // reproducción
    float bx = 760;
    const int ids[5] = {Z_FIRST, Z_PREV, Z_PLAY, Z_NEXT, Z_LAST};
    for (int i = 0; i < 5; i++) {
        float x = bx + i * 52, w = i == 2 ? 46 : 44;
        rect(x, 7, w, 38, i == 2 ? (playing ? RED : 0xFFE53950) : (pressed == ids[i] ? GREEN : 0xFF333333), 19);
        setColor(cv, (int32_t)0xFFFFFFFF);
        float cx = x + w / 2, cy = 26;
        if (i == 0) { rect(cx - 9, cy - 8, 3, 16, 0xFFFFFFFF); setColor(cv, (int32_t)0xFFFFFFFF); tri(cv, cx + 2, cy, 13, false); }
        if (i == 1) tri(cv, cx, cy, 13, false);
        if (i == 2) { if (playing) { rect(cx - 8, cy - 8, 6, 16, 0xFFFFFFFF); rect(cx + 2, cy - 8, 6, 16, 0xFFFFFFFF); } else tri(cv, cx + 2, cy, 16, true); }
        if (i == 3) tri(cv, cx, cy, 13, true);
        if (i == 4) { tri(cv, cx - 2, cy, 13, true); rect(cx + 6, cy - 8, 3, 16, 0xFFFFFFFF); }
        zone(x, 7, w, 38, ids[i]);
    }
    int len = timelineLength(proj.doc.layers);
    char buf[64];
    snprintf(buf, sizeof buf, "Fotograma %d de %d · %d fps", frame + 1, len, proj.doc.fps);
    text(buf, W - 14, 32, 16, INK, 2);
}

void App::drawTimeline() {
    rect(0, TL_Y, W, TL_H, 0xFFFFFFFF);
    int nCells = (int)((W - NAME_W) / CELL_W);
    if (frame < tlScroll) tlScroll = std::max(0, frame - 2);
    if (frame >= tlScroll + nCells) tlScroll = frame - nCells + 3;
    int rows = (int)((TL_H - TL_HEAD) / ROW_H);
    if (layer < layerScroll) layerScroll = layer;
    if (layer >= layerScroll + rows) layerScroll = layer - rows + 1;
    // números
    rect(0, TL_Y, W, TL_HEAD, 0xFFF0F0F0);
    for (int i = 0; i < nCells; i++) {
        int f = tlScroll + i;
        float x = NAME_W + i * CELL_W;
        if ((f + 1) % 5 == 0 || f == 0) {
            char b[12];
            snprintf(b, sizeof b, "%d", f + 1);
            text(b, x + 2, TL_Y + 17, 12, 0xFF666666);
        }
    }
    auto& T = proj.doc.layers;
    for (int r = 0; r < rows; r++) {
        int l = layerScroll + r;
        if (l >= (int)T.size()) break;
        const Layer& L = T[l];
        float y = TL_Y + TL_HEAD + r * ROW_H;
        bool cur = l == layer;
        rect(0, y, NAME_W, ROW_H - 1, cur ? GREEN : 0xFFFAFAFA);
        rect(8, y + 9, 10, 10, (uint32_t)L.color, 3);
        std::string nm = L.name.size() > 16 ? L.name.substr(0, 15) + "…" : L.name;
        text(nm, 26, y + 20, 15, cur ? 0xFFFFFFFF : INK);
        // ojo
        float ex = NAME_W - 26, ey = y + ROW_H / 2;
        setColor(cv, (int32_t)(cur ? 0xFFFFFFFF : INK));
        plutovg_canvas_new_path(cv);
        plutovg_canvas_circle(cv, ex, ey, 5);
        if (L.vis) plutovg_canvas_fill(cv); else { plutovg_canvas_set_line_width(cv, 1.5f); plutovg_canvas_stroke(cv); }
        zone(0, y, NAME_W - 40, ROW_H, Z_LAYER + l);
        zone(NAME_W - 40, y, 40, ROW_H, Z_EYE + l);
        // celdas
        for (int i = 0; i < nCells; i++) {
            int f = tlScroll + i;
            float x = NAME_W + i * CELL_W;
            uint32_t bg = f < L.len ? ((f / 5) % 2 ? 0xFFE9E9E9 : 0xFFF2F2F2) : 0xFFFFFFFF;
            if (cur && f < L.len) bg = (f / 5) % 2 ? 0xFFDDEFE4 : 0xFFE8F5EC;
            rect(x, y, CELL_W - 1, ROW_H - 1, bg);
        }
        // interpolaciones (violeta) y claves (puntos)
        for (auto it = L.keys.begin(); it != L.keys.end(); ++it) {
            int kf = it->first;
            auto nx = std::next(it);
            if (it->second.tween && nx != L.keys.end()) {
                float x0 = NAME_W + (kf - tlScroll) * CELL_W, x1 = NAME_W + (nx->first - tlScroll) * CELL_W;
                x0 = std::max(x0, NAME_W); x1 = std::min(x1, (float)W);
                if (x1 > x0) rect(x0, y + 3, x1 - x0, ROW_H - 7, 0x558E44AD);
            }
            if (kf < tlScroll || kf >= tlScroll + nCells) continue;
            float cx = NAME_W + (kf - tlScroll) * CELL_W + CELL_W / 2 - 0.5f, cy = y + ROW_H / 2;
            setColor(cv, (int32_t)INK);
            plutovg_canvas_new_path(cv);
            plutovg_canvas_circle(cv, cx, cy, 4);
            if (!it->second.shapes.empty()) plutovg_canvas_fill(cv);
            else { plutovg_canvas_set_line_width(cv, 1.3f); plutovg_canvas_stroke(cv); }
        }
    }
    zone(NAME_W, TL_Y, W - NAME_W, TL_H, Z_FRAMES);
    // cabezal
    if (frame >= tlScroll && frame < tlScroll + nCells) {
        float x = NAME_W + (frame - tlScroll) * CELL_W;
        rect(x + CELL_W / 2 - 1.5f, TL_Y, 2, TL_H, RED);
        rect(x - 3, TL_Y + 2, CELL_W + 6, 20, RED, 4);
        char b[12];
        snprintf(b, sizeof b, "%d", frame + 1);
        text(b, x + CELL_W / 2, TL_Y + 17, 12, 0xFFFFFFFF, 1);
    }
    rect(0, TL_Y + TL_H - 2, W, 2, GREEN);
}

void App::drawTools() {
    rect(0, SY0, LEFT_W, SY1 - SY0, ORANGE);
    for (int i = 0; i < 4; i++) {
        float y = SY0 + 10 + i * 50;
        button(8, y, LEFT_W - 16, 42, TOOL_NAMES[i], tool == i, 16);
        zone(8, y, LEFT_W - 16, 42, Z_TOOL + i);
    }
    float py = SY0 + 218;
    rect(4, py - 6, LEFT_W - 8, 5 * 32 + 8, 0xFFFFFFFF, 8);  // fondo blanco: así se ve también el naranjo
    for (int i = 0; i < 15; i++) {
        float x = 10 + (i % 3) * 32, y = py + (i / 3) * 32;
        bool on = PALETTE[i] == color;
        rect(x - 2, y - 2, 30, 30, on ? INK : 0x00000000, 6);
        rect(x, y, 26, 26, (uint32_t)PALETTE[i], 5);
        if ((uint32_t)PALETTE[i] == 0xFFFFFFFF) { setColor(cv, (int32_t)0xFFBBBBBB); plutovg_canvas_new_path(cv); plutovg_canvas_round_rect(cv, x, y, 26, 26, 5, 5); plutovg_canvas_set_line_width(cv, 1); plutovg_canvas_stroke(cv); }
        zone(x - 2, y - 2, 30, 30, Z_COLOR + i);
    }
    float wy = py + 5 * 32 + 12;
    text("Grosor", LEFT_W / 2, wy + 6, 14, 0xFFFFFFFF, 1);
    button(8, wy + 12, 30, 34, "-", pressed == Z_WMINUS, 20);
    button(LEFT_W - 38, wy + 12, 30, 34, "+", pressed == Z_WPLUS, 20);
    char b[8];
    snprintf(b, sizeof b, "%d", width);
    text(b, LEFT_W / 2, wy + 35, 17, 0xFFFFFFFF, 1);
    zone(8, wy + 12, 30, 34, Z_WMINUS);
    zone(LEFT_W - 38, wy + 12, 30, 34, Z_WPLUS);
    // muestra del trazo
    float sw = tool == 1 ? width * 3.f + 2 : (float)width;
    setColor(cv, color);
    plutovg_canvas_new_path(cv);
    plutovg_canvas_circle(cv, LEFT_W / 2, wy + 70, std::max(1.5f, std::min(22.f, sw * vs / 2)));
    plutovg_canvas_fill(cv);
}

void App::drawRight() {
    rect(SX1, SY0, RIGHT_W, SY1 - SY0, 0xFFFFFFFF);
    for (int i = 0; i < 9; i++) {
        float y = SY0 + 8 + i * 58;
        bool on = (i == 8 && onionOn) || pressed == Z_RIGHT + i;
        button(SX1 + 8, y, RIGHT_W - 16, 50, RIGHT_NAMES[i], on, 16);
        if (RIGHT_KEYS[i][0]) text(RIGHT_KEYS[i], SX1 + RIGHT_W - 14, y + 15, 11, on ? 0xFFFFFFFF : 0xFF888888, 2);
        zone(SX1 + 8, y, RIGHT_W - 16, 50, Z_RIGHT + i);
    }
}

void App::drawStage() {
    if (!viewSet) fitView();
    int sw = (int)(SX1 - SX0), sh = (int)(SY1 - SY0);
    bool live = playing;
    if (!live && (!cacheOk || !stageCache)) {
        if (!stageCache) stageCache = plutovg_surface_create(sw, sh);
        plutovg_canvas_t* c = plutovg_canvas_create(stageCache);
        plutovg_canvas_set_rgba(c, 0.54f, 0.54f, 0.54f, 1);
        plutovg_canvas_paint(c);
        plutovg_canvas_translate(c, vx - SX0, vy - SY0);
        plutovg_canvas_scale(c, vs, vs);
        plutovg_canvas_set_rgba(c, 0, 0, 0, 0.18f);
        plutovg_canvas_fill_rect(c, 6 / vs, 6 / vs, proj.doc.w, proj.doc.h);
        plutovg_canvas_set_rgb(c, 1, 1, 1);
        plutovg_canvas_fill_rect(c, 0, 0, proj.doc.w, proj.doc.h);
        plutovg_canvas_save(c);
        plutovg_canvas_clip_rect(c, 0, 0, proj.doc.w, proj.doc.h);
        if (onionOn && layer < (int)proj.doc.layers.size()) rend.onion(c, proj.doc.layers[layer], frame, 2);
        rend.frame(c, frame);
        plutovg_canvas_restore(c);
        plutovg_canvas_destroy(c);
        cacheOk = true;
    }
    if (live) {
        plutovg_canvas_save(cv);
        plutovg_canvas_clip_rect(cv, SX0, SY0, sw, sh);
        rect(SX0, SY0, sw, sh, BG);
        plutovg_canvas_translate(cv, vx, vy);
        plutovg_canvas_scale(cv, vs, vs);
        plutovg_canvas_set_rgb(cv, 1, 1, 1);
        plutovg_canvas_fill_rect(cv, 0, 0, proj.doc.w, proj.doc.h);
        plutovg_canvas_clip_rect(cv, 0, 0, proj.doc.w, proj.doc.h);
        rend.frame(cv, frame);
        plutovg_canvas_restore(cv);
    } else {
        plutovg_matrix_t m;
        plutovg_matrix_init_translate(&m, SX0, SY0);
        plutovg_canvas_set_texture(cv, stageCache, PLUTOVG_TEXTURE_TYPE_PLAIN, 1, &m);
        plutovg_canvas_fill_rect(cv, SX0, SY0, sw, sh);
    }
    // trazo en curso (en la pantalla, sobre lo guardado)
    if (dragMode == 1 && strokeScreen.size() > 0) {
        plutovg_canvas_save(cv);
        plutovg_canvas_clip_rect(cv, SX0, SY0, sw, sh);
        plutovg_canvas_new_path(cv);
        plutovg_canvas_move_to(cv, strokeScreen[0].x, strokeScreen[0].y);
        for (size_t i = 1; i < strokeScreen.size(); i++) plutovg_canvas_line_to(cv, strokeScreen[i].x, strokeScreen[i].y);
        if (strokeScreen.size() == 1) plutovg_canvas_line_to(cv, strokeScreen[0].x + 0.1f, strokeScreen[0].y);
        float w = tool == 1 ? (width * 3.f + 2) * vs : tool == 2 ? 14.f : width * vs;
        setColor(cv, tool == 2 ? (int32_t)0x55E53935 : color);
        plutovg_canvas_set_line_width(cv, std::max(1.f, w));
        plutovg_canvas_set_line_cap(cv, PLUTOVG_LINE_CAP_ROUND);
        plutovg_canvas_set_line_join(cv, PLUTOVG_LINE_JOIN_ROUND);
        plutovg_canvas_stroke(cv);
        plutovg_canvas_restore(cv);
    }
    // etiqueta de capa y fotograma
    char b[96];
    const std::string& ln = proj.doc.layers[layer].name;
    snprintf(b, sizeof b, "%s · Fotograma %d", ln.c_str(), frame + 1);
    float tw = 0;
    if (font) { plutovg_canvas_set_font(cv, font, 14); tw = plutovg_canvas_text_extents(cv, b, -1, PLUTOVG_TEXT_ENCODING_UTF8, nullptr); }
    rect(SX0 + 10, SY0 + 10, tw + 24, 28, 0xFFFFFFFF, 14);
    text(b, SX0 + 22, SY0 + 29, 14, INK);
}

void App::drawModal() {
    if (modal == NONE) return;
    rect(0, 0, W, H, 0x88000000);
    float pw = 640, x = (W - pw) / 2;
    if (modal == MENU) {
        float ph = 7 * 52 + 70, y = (H - ph) / 2;
        rect(x, y, pw, ph, 0xFFFFFFFF, 14);
        text("DUAL Motion", x + 24, y + 40, 22, INK);
        for (int i = 0; i < 7; i++) {
            float iy = y + 58 + i * 52;
            bool hl = sel == i || pressed == Z_MITEM + i;
            if (hl) rect(x + 10, iy, pw - 20, 48, 0xFFE8F5EC, 8);
            text(MENU_ITEMS[i], x + 28, iy + 31, 19, i == 6 ? RED : INK);
            zone(x + 10, iy, pw - 20, 48, Z_MITEM + i);
        }
        return;
    }
    if (modal == ABOUT) {
        float ph = 330, y = (H - ph) / 2;
        rect(x, y, pw, ph, 0xFFFFFFFF, 14);
        text("DUAL Motion para Nintendo Switch", x + 24, y + 44, 22, INK);
        const char* lines[] = {"Animación al estilo de Flash 8. Los proyectos .dmo son los mismos",
                               "del teléfono y del PC: quedan en /switch/DualMotion de la microSD.",
                               "", "Joy-Con: A reproducir · B deshacer · Y rehacer · X clave (F6)",
                               "L/R o cruceta izq./der. fotograma · arriba/abajo capa · ZL/ZR herramienta",
                               "− cebolla ·  Stick izquierdo mover la mesa · stick derecho acercar · + menú",
                               "Dos dedos en la mesa: acercar y mover."};
        for (int i = 0; i < 7; i++) text(lines[i], x + 24, y + 86 + i * 30, 16, INK);
        text("Toca para cerrar", x + pw - 24, y + ph - 18, 14, 0xFF888888, 2);
        return;
    }
    // Abrir / Recuperar
    float ph = 9 * 46 + 110, y = (H - ph) / 2;
    rect(x, y, pw, ph, 0xFFFFFFFF, 14);
    text(modal == OPEN ? "Abrir un proyecto (.dmo)" : "Recuperar trabajo (lo que estaba abierto)", x + 24, y + 40, 20, INK);
    if (files.empty()) {
        text(modal == OPEN ? "No hay archivos .dmo en /switch/DualMotion ni en la raíz de la microSD."
                           : "Todavía no hay copias. Cada vez que abres otro o empiezas uno nuevo,",
             x + 24, y + 90, 15, INK);
        if (modal == RECOVER) text("lo que tenías abierto queda aquí.", x + 24, y + 114, 15, INK);
    }
    for (int r = 0; r < 9; r++) {
        int i = listScroll + r;
        if (i >= (int)files.size()) break;
        float iy = y + 56 + r * 46;
        bool hl = sel == i || pressed == Z_ITEM + i;
        if (hl) rect(x + 10, iy, pw - 20, 42, 0xFFE8F5EC, 8);
        std::string n = baseName(files[i]);
        if (n.size() > 52) n = n.substr(0, 51) + "…";
        text(n, x + 26, iy + 28, 17, INK);
        zone(x + 10, iy, pw - 20, 42, Z_ITEM + i);
    }
    if ((int)files.size() > 9) {
        char b[96];
        snprintf(b, sizeof b, "%d-%d de %d (desliza o usa la cruceta)", listScroll + 1, std::min((int)files.size(), listScroll + 9), (int)files.size());
        text(b, x + 24, y + ph - 18, 13, 0xFF888888);
    }
    button(x + pw - 130, y + ph - 50, 110, 38, "Cerrar", pressed == Z_CLOSE, 16);
    zone(x + pw - 130, y + ph - 50, 110, 38, Z_CLOSE);
}

void App::drawToast() {
    if (toastUntil <= 0 || toastMsg.empty() || !font) return;
    plutovg_canvas_set_font(cv, font, 17);
    float w = plutovg_canvas_text_extents(cv, toastMsg.data(), (int)toastMsg.size(), PLUTOVG_TEXT_ENCODING_UTF8, nullptr);
    float x = (SX0 + SX1 - w) / 2 - 18, y = SY1 - 64;
    rect(x, y, w + 36, 42, 0xE6333333, 21);
    text(toastMsg, x + 18, y + 27, 17, 0xFFFFFFFF);
}

bool App::draw() {
    if (!dirty && !playing) return false;
    zones.clear();
    plutovg_canvas_set_rgba(cv, 0.54f, 0.54f, 0.54f, 1);
    plutovg_canvas_paint(cv);
    drawStage();
    drawTop();
    drawTimeline();
    drawTools();
    drawRight();
    drawToast();
    if (modal != NONE) { zones.clear(); drawModal(); }
    dirty = false;
    return true;
}

}  // namespace dm
