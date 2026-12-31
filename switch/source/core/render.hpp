// Dibujo del documento con PlutoVG (vectorial, con suavizado), igual que Render.java del teléfono.
#pragma once
#include <map>
#include <string>

#include "dmo.hpp"
#include "plutovg.h"

namespace dm {

struct Renderer {
    const Project* proj = nullptr;
    plutovg_font_face_t* font = nullptr;    // para las formas de texto
    std::map<std::string, plutovg_surface_t*> images;  // imágenes de la biblioteca ya decodificadas
    int depth = 0, elapsed = 0;

    ~Renderer();
    void reset(const Project* p);   // otro proyecto: suelta las imágenes

    /** La escena en el fotograma f (sin fondo); el lienzo ya trae la transformación de la vista. */
    void frame(plutovg_canvas_t* c, int f, bool respectVis = true);
    void timeline(plutovg_canvas_t* c, const std::vector<Layer>& T, int f, bool respectVis, int32_t tint);
    void layer(plutovg_canvas_t* c, const Layer& L, int f, int32_t tint);
    void pose(plutovg_canvas_t* c, const Pose& p, int32_t tint);
    void shape(plutovg_canvas_t* c, const Shape& s, int32_t tint);
    /** Papel cebolla: los claves de antes (rojo) y de después (verde) de la capa, tenues. */
    void onion(plutovg_canvas_t* c, const Layer& L, int f, int range);

  private:
    plutovg_surface_t* image(const std::string& id);
    void text(plutovg_canvas_t* c, const Shape& s, int32_t tint);
};

void setColor(plutovg_canvas_t* c, int32_t argb, float alphaMul = 1);
/** El contorno de una forma en el lienzo (sin pintarlo). */
void shapePath(plutovg_canvas_t* c, const Shape& s);
/** Matriz de la pose: escala y giro alrededor de (px, py), luego traslado. */
plutovg_matrix_t poseMatrix(const Pose& p);

}  // namespace dm
