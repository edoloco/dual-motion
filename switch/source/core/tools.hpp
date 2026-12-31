// Herramientas de dibujo: lápiz (trazo suavizado), pincel (forma rellena) y toque sobre formas (borrador).
#pragma once
#include <vector>

#include "doc.hpp"

namespace dm {

struct Pt { float x, y; };

/** Puntos del dedo → nodos Bézier suavizados (igual que Render.smooth del teléfono). */
std::vector<float> smooth(const std::vector<Pt>& pts, float eps);
/** Trazo del pincel → forma cerrada rellena (como la deja el pincel del teléfono: relleno, sin línea). */
bool brushShape(const std::vector<Pt>& pts, float width, int32_t color, Shape& out);
/** ¿El punto toca la forma? (tol en unidades del documento) */
bool hitShape(const Shape& s, float x, float y, float tol);

}  // namespace dm
