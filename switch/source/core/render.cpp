#include "render.hpp"

#include <cmath>

namespace dm {

Renderer::~Renderer() { reset(nullptr); }

void Renderer::reset(const Project* p) {
    for (auto& e : images) if (e.second) plutovg_surface_destroy(e.second);
    images.clear();
    proj = p;
}

void setColor(plutovg_canvas_t* c, int32_t argb, float alphaMul) {
    uint32_t v = (uint32_t)argb;
    plutovg_canvas_set_rgba(c, ((v >> 16) & 255) / 255.f, ((v >> 8) & 255) / 255.f, (v & 255) / 255.f,
                            ((v >> 24) & 255) / 255.f * alphaMul);
}

static void contour(plutovg_canvas_t* c, const std::vector<float>& n, int from, int to, bool closed) {
    int cnt = to - from;
    if (cnt <= 0) return;
    int o = from * 6;
    plutovg_canvas_move_to(c, n[o], n[o + 1]);
    if (cnt == 1) plutovg_canvas_line_to(c, n[o] + 0.01f, n[o + 1]);
    for (int i = from + 1; i < to; i++) {
        int a = (i - 1) * 6, b = i * 6;
        plutovg_canvas_cubic_to(c, n[a + 4], n[a + 5], n[b + 2], n[b + 3], n[b], n[b + 1]);
    }
    if (closed && cnt > 2) {
        int a = (to - 1) * 6;
        plutovg_canvas_cubic_to(c, n[a + 4], n[a + 5], n[o + 2], n[o + 3], n[o], n[o + 1]);
        plutovg_canvas_close_path(c);
    }
}

void shapePath(plutovg_canvas_t* c, const Shape& s) {
    plutovg_canvas_new_path(c);
    int cnt = s.count();
    if (s.sub.empty()) { contour(c, s.n, 0, cnt, s.closed); return; }
    int a = 0;
    for (size_t i = 0; i <= s.sub.size(); i++) {
        int b = i < s.sub.size() ? s.sub[i] : cnt;
        if (b > a) contour(c, s.n, a, b, s.closed);
        a = b;
    }
}

plutovg_matrix_t poseMatrix(const Pose& p) {
    float r = p.rot * (float)M_PI / 180.f, cs = std::cos(r), sn = std::sin(r);
    plutovg_matrix_t m;
    float a = cs * p.sx, b = sn * p.sx, c = -sn * p.sy, d = cs * p.sy;
    // x' = R·S·(x − p) + p + t
    plutovg_matrix_init(&m, a, b, c, d, p.px + p.tx - (a * p.px + c * p.py), p.py + p.ty - (b * p.px + d * p.py));
    return m;
}

void Renderer::frame(plutovg_canvas_t* c, int f, bool respectVis) {
    if (!proj) return;
    timeline(c, proj->doc.layers, f, respectVis, 0);
}

void Renderer::timeline(plutovg_canvas_t* c, const std::vector<Layer>& T, int f, bool respectVis, int32_t tint) {
    for (int i = (int)T.size() - 1; i >= 0; i--) {
        const Layer& L = T[i];
        if (L.audio || (respectVis && !L.vis)) continue;
        layer(c, L, f, tint);
    }
}

void Renderer::layer(plutovg_canvas_t* c, const Layer& L, int f, int32_t tint) {
    Pose p;
    if (dm::pose(L, f, p)) pose(c, p, tint);
}

void Renderer::pose(plutovg_canvas_t* c, const Pose& p, int32_t tint) {
    if (p.key.shapes.empty() || p.alpha <= 0) return;
    plutovg_canvas_save(c);
    plutovg_matrix_t m = poseMatrix(p);
    plutovg_canvas_transform(c, &m);
    // el alfa del clave se aplica a cada forma (en el teléfono es una capa aparte; aquí basta para animar)
    float was = plutovg_canvas_get_opacity(c);
    plutovg_canvas_set_opacity(c, was * std::max(0.f, std::min(1.f, p.alpha)));
    int el = elapsed;
    elapsed = p.frame - p.keyFrame;
    for (auto& s : p.key.shapes) shape(c, s, tint);
    elapsed = el;
    plutovg_canvas_set_opacity(c, was);
    plutovg_canvas_restore(c);
}

void Renderer::shape(plutovg_canvas_t* c, const Shape& s, int32_t tint) {
    if (s.isInst()) {
        const Symbol* Y = proj ? proj->doc.symbol(s.sym) : nullptr;
        if (!Y || depth > 8 || s.n.size() < 2) return;
        int sf = symFrame(s, elapsed, timelineLength(Y->layers));
        int el = elapsed;
        plutovg_canvas_save(c);
        plutovg_canvas_translate(c, s.n[0], s.n[1]);
        depth++;
        timeline(c, Y->layers, sf, true, tint);
        depth--;
        plutovg_canvas_restore(c);
        elapsed = el;
        return;
    }
    if (s.isImg()) {
        if (s.n.size() < 4) return;
        float x0 = std::min(s.n[0], s.n[2]), y0 = std::min(s.n[1], s.n[3]);
        float w = std::fabs(s.n[2] - s.n[0]), h = std::fabs(s.n[3] - s.n[1]);
        plutovg_surface_t* im = tint ? nullptr : image(s.img);
        if (!im) {
            setColor(c, tint ? (int32_t)(((uint32_t)tint & 0xFFFFFF) | 0x33000000) : (int32_t)0x22000000);
            plutovg_canvas_fill_rect(c, x0, y0, w, h);
            return;
        }
        int iw = plutovg_surface_get_width(im), ih = plutovg_surface_get_height(im);
        plutovg_matrix_t m;
        plutovg_matrix_init(&m, w / iw, 0, 0, h / ih, x0, y0);
        plutovg_canvas_set_texture(c, im, PLUTOVG_TEXTURE_TYPE_PLAIN, 1, &m);
        plutovg_canvas_fill_rect(c, x0, y0, w, h);
        return;
    }
    if (s.isText()) { text(c, s, tint); return; }
    if (s.n.empty()) return;
    shapePath(c, s);
    if (s.fill != 0 && s.closed) {
        if (tint) setColor(c, (int32_t)(((uint32_t)tint & 0xFFFFFF) | (std::min(0x55u, (uint32_t)tint >> 24) << 24)));
        else setColor(c, s.fill);
        plutovg_canvas_set_fill_rule(c, s.sub.empty() ? PLUTOVG_FILL_RULE_NON_ZERO : PLUTOVG_FILL_RULE_EVEN_ODD);
        if (s.stroke != 0 && s.width > 0) plutovg_canvas_fill_preserve(c);
        else plutovg_canvas_fill(c);
    }
    if (s.stroke != 0 && s.width > 0) {
        setColor(c, tint ? tint : s.stroke);
        plutovg_canvas_set_line_width(c, s.width);
        plutovg_canvas_set_line_cap(c, PLUTOVG_LINE_CAP_ROUND);
        plutovg_canvas_set_line_join(c, PLUTOVG_LINE_JOIN_ROUND);
        plutovg_canvas_stroke(c);
    }
    plutovg_canvas_new_path(c);
}

void Renderer::text(plutovg_canvas_t* c, const Shape& s, int32_t tint) {
    if (!font || s.n.size() < 2) return;
    plutovg_canvas_set_font(c, font, s.tsize);
    float asc, desc, gap;
    plutovg_canvas_font_metrics(c, &asc, &desc, &gap, nullptr);
    float lh = asc - desc + gap;
    setColor(c, tint ? tint : (s.fill != 0 ? s.fill : (s.stroke != 0 ? s.stroke : (int32_t)0xFF000000)));
    size_t a = 0;
    int line = 0;
    while (a <= s.txt.size()) {
        size_t b = s.txt.find('\n', a);
        if (b == std::string::npos) b = s.txt.size();
        plutovg_canvas_fill_text(c, s.txt.data() + a, (int)(b - a), PLUTOVG_TEXT_ENCODING_UTF8, s.n[0], s.n[1] + asc + line * lh);
        line++;
        a = b + 1;
    }
}

plutovg_surface_t* Renderer::image(const std::string& id) {
    auto it = images.find(id);
    if (it != images.end()) return it->second;
    plutovg_surface_t* sf = nullptr;
    if (proj) {
        std::string ext = "png";
        if (proj->doc.images.isArr())
            for (auto& im : proj->doc.images.a) if (im.str("id") == id) ext = im.str("ext", "png");
        const std::vector<uint8_t>* d = proj->part("imagenes/" + id + "." + ext);
        if (d && !d->empty()) sf = plutovg_surface_load_from_image_data(d->data(), (int)d->size());
    }
    images[id] = sf;
    return sf;
}

void Renderer::onion(plutovg_canvas_t* c, const Layer& L, int f, int range) {
    if (L.audio || !L.vis) return;
    int count = 0;
    for (auto it = L.keys.rbegin(); it != L.keys.rend() && count < range; ++it) {
        if (it->first >= f) continue;
        Pose p;
        if (dm::pose(L, it->first, p)) pose(c, p, (int32_t)(count == 0 ? 0x66E53935 : 0x33E53935));
        count++;
    }
    count = 0;
    for (auto it = L.keys.upper_bound(f); it != L.keys.end() && count < range; ++it, count++) {
        Pose p;
        if (dm::pose(L, it->first, p)) pose(c, p, (int32_t)(count == 0 ? 0x662FA866 : 0x332FA866));
    }
}

}  // namespace dm
