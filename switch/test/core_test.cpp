// Prueba del núcleo en Linux: abre un .dmo, dibuja un fotograma a PNG, le agrega un trazo de lápiz y uno de
// pincel, y lo guarda (para comprobar que el teléfono y el PC lo abren).
//   core_test entrada.dmo salida.png guardado.dmo [fotograma] [fuente.ttf]
#include <cstdio>
#include <cstdlib>
#include <cmath>
#include <string>

#include "../source/core/dmo.hpp"
#include "../source/core/render.hpp"
#include "../source/core/tools.hpp"

using namespace dm;

int main(int argc, char** argv) {
    if (argc < 4) { fprintf(stderr, "uso: core_test in.dmo out.png out.dmo [f] [font]\n"); return 2; }
    Project p;
    std::string err;
    if (!readDmo(argv[1], p, err)) { fprintf(stderr, "no abre: %s\n", err.c_str()); return 1; }
    int f = argc > 4 ? atoi(argv[4]) : 0;
    printf("documento %dx%d %d fps, %zu capas, %zu símbolos, %zu partes, largo %d\n", p.doc.w, p.doc.h, p.doc.fps,
           p.doc.layers.size(), p.doc.symbols.size(), p.parts.size(), timelineLength(p.doc.layers));

    // agrega un trazo de lápiz y uno de pincel en la capa 0
    std::vector<Pt> pts;
    for (int i = 0; i <= 60; i++) pts.push_back({100.f + i * 12, 600.f + 40 * std::sin(i / 6.f)});
    Shape pen;
    pen.n = smooth(pts, 1.2f);
    pen.stroke = (int32_t)0xFF1565C0; pen.width = 6;
    p.doc.addShape(0, f, pen);
    Shape br;
    std::vector<Pt> pts2;
    for (int i = 0; i <= 60; i++) pts2.push_back({100.f + i * 12, 660.f + 30 * std::cos(i / 5.f)});
    if (brushShape(pts2, 26, (int32_t)0xFFE53935, br)) p.doc.addShape(0, f, br);
    printf("lápiz %d nodos, pincel %d nodos; toque sobre el pincel: %d, lejos: %d\n", pen.count(), br.count(),
           hitShape(br, pts2[30].x, pts2[30].y, 2), hitShape(br, 640, 100, 2));

    // dibujo a PNG
    float scale = 0.75f;
    int W = (int)(p.doc.w * scale), H = (int)(p.doc.h * scale);
    plutovg_surface_t* sf = plutovg_surface_create(W, H);
    plutovg_canvas_t* c = plutovg_canvas_create(sf);
    plutovg_canvas_set_rgb(c, 1, 1, 1);
    plutovg_canvas_paint(c);
    plutovg_canvas_scale(c, scale, scale);
    Renderer r;
    r.reset(&p);
    if (argc > 5) r.font = plutovg_font_face_load_from_file(argv[5], 0);
    r.frame(c, f);
    plutovg_surface_write_to_png(sf, argv[2]);
    plutovg_canvas_destroy(c);
    plutovg_surface_destroy(sf);

    if (!writeDmo(argv[3], p, err)) { fprintf(stderr, "no guarda: %s\n", err.c_str()); return 1; }
    Project q;
    if (!readDmo(argv[3], q, err)) { fprintf(stderr, "no vuelve a abrir: %s\n", err.c_str()); return 1; }
    printf("guardado y vuelto a abrir: %zu capas, %zu partes\n", q.doc.layers.size(), q.parts.size());
    return 0;
}
