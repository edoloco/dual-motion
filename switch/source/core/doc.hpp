// El documento de DUAL Motion (igual que MDoc.java del teléfono y el PC): capas, claves, formas, símbolos.
#pragma once
#include <cstdint>
#include <map>
#include <string>
#include <vector>

#include "json.hpp"

namespace dm {

struct Shape {
    /** Por nodo: x, y, manilla de entrada (ix, iy), manilla de salida (ox, oy). */
    std::vector<float> n;
    bool closed = false, brush = false;
    int32_t stroke = (int32_t)0xFF000000, fill = 0;  // ARGB; 0 = sin
    float width = 2;
    std::string sym;    // instancia de símbolo (vacío = no)
    int first = 0, loop = 0;
    std::vector<int> sub;  // contornos extra (huecos)
    std::string img;    // imagen (vacío = no)
    bool hasTxt = false;
    std::string txt;
    float tsize = 32;
    int tfont = 0, tstyle = 0;
    Json gl, sh;        // efectos: se guardan tal cual (en Switch todavía no se dibujan)

    int count() const { return (int)n.size() / 6; }
    bool isInst() const { return !sym.empty(); }
    bool isImg() const { return !img.empty(); }
    bool isText() const { return hasTxt; }
    bool isObj() const { return isInst() || isImg() || isText(); }

    Json toJson() const;
    static Shape from(const Json& o);
    void translate(float dx, float dy) { for (size_t i = 0; i < n.size(); i += 2) { n[i] += dx; n[i + 1] += dy; } }
};

struct Key {
    std::vector<Shape> shapes;
    float tx = 0, ty = 0, sx = 1, sy = 1, rot = 0, alpha = 1, px = 0, py = 0;
    bool tween = false;
    float ease[4] = {0.25f, 0.25f, 0.75f, 0.75f};
    int spin = 0;
    bool identity() const { return tx == 0 && ty == 0 && sx == 1 && sy == 1 && rot == 0; }
};

struct Layer {
    std::string name = "Capa";
    bool vis = true, lock = false, out = false;
    int32_t color = (int32_t)0xFF2FA866;
    int len = 1;
    std::map<int, Key> keys;
    bool audio = false;
    Json clips;    // capa de audio: los trozos, tal cual (Switch todavía no reproduce sonido)
    float vol = 1;
    Json gl, sh;   // resplandor y sombra de la capa, tal cual (Switch todavía no los dibuja)

    Json toJson() const;
    static Layer from(const Json& o);
    /** Clave en f o el anterior (nullptr si no hay). */
    const Key* floorKey(int f, int* at = nullptr) const;
    const Key* higherKey(int f, int* at = nullptr) const;
};

struct Symbol {
    std::string id, name;
    std::vector<Layer> layers;
};

/** Cómo se ve una capa en un fotograma (interpolado si corresponde). */
struct Pose {
    Key key;            // formas (copia, ya interpolada)
    int keyFrame = 0, frame = 0;
    bool tweening = false;
    float tx = 0, ty = 0, sx = 1, sy = 1, rot = 0, alpha = 1, px = 0, py = 0;
};

extern const int32_t LAYER_COLORS[8];

struct Doc {
    int w = 1280, h = 720, fps = 24;
    std::string scene = "Escena 1";
    int seq = 1, symSeq = 1;
    std::vector<Layer> layers;
    std::vector<Symbol> symbols;
    Json sounds, images;   // la biblioteca de sonidos e imágenes, tal cual

    Doc();
    Json toJson() const;
    bool load(const Json& o);
    const Symbol* symbol(const std::string& id) const;
    Layer newLayer();

    // ------------------------------------------------ órdenes (como las del teléfono)
    /** F6 (blank = false) o F7 (blank = true) en la capa l, fotograma f. */
    bool key(int l, int f, bool blank);
    /** F5: inserta un fotograma. */
    bool frame(int l, int f);
    /** Mayús+F5: quita un fotograma. */
    bool delFrame(int l, int f);
    bool addShape(int l, int f, const Shape& s);
    bool removeShapes(int l, int f, const std::vector<int>& idx);
    int addLayer(int above);
    bool delLayer(int l);
    /** El clave donde se edita lo que se ve en f (lo crea si hace falta, como editAt). */
    Key* editAt(Layer& L, int f);
};

int timelineLength(const std::vector<Layer>& T);
bool pose(const Layer& L, int f, Pose& out);
float ease(const float c[4], float t);
int symFrame(const Shape& inst, int elapsed, int symLen);

}  // namespace dm
