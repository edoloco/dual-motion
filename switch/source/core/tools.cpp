#include "tools.hpp"

#include <algorithm>
#include <cmath>

namespace dm {

static void rdp(const std::vector<Pt>& p, int a, int b, float eps, std::vector<char>& keep) {
    if (b <= a + 1) return;
    Pt A = p[a], B = p[b];
    float dx = B.x - A.x, dy = B.y - A.y;
    float len = std::hypot(dx, dy);
    float best = -1;
    int bi = -1;
    for (int i = a + 1; i < b; i++) {
        Pt P = p[i];
        float d = len < 1e-3f ? std::hypot(P.x - A.x, P.y - A.y) : std::fabs(dy * P.x - dx * P.y + B.x * A.y - B.y * A.x) / len;
        if (d > best) { best = d; bi = i; }
    }
    if (best > eps) {
        keep[bi] = 1;
        rdp(p, a, bi, eps, keep);
        rdp(p, bi, b, eps, keep);
    }
}

static std::vector<Pt> simplify(const std::vector<Pt>& pts, float eps) {
    int n = (int)pts.size();
    if (n < 3) return pts;
    std::vector<char> keep(n, 0);
    keep[0] = keep[n - 1] = 1;
    rdp(pts, 0, n - 1, eps, keep);
    std::vector<Pt> q;
    for (int i = 0; i < n; i++) if (keep[i]) q.push_back(pts[i]);
    return q;
}

std::vector<float> smooth(const std::vector<Pt>& pts, float eps) {
    std::vector<float> out;
    if (pts.empty()) return out;
    std::vector<Pt> q = simplify(pts, eps);
    int m = (int)q.size();
    out.resize(m * 6);
    for (int i = 0; i < m; i++) {
        Pt p = q[i], a = q[std::max(0, i - 1)], b = q[std::min(m - 1, i + 1)];
        float tx = (b.x - a.x) / 6.f, ty = (b.y - a.y) / 6.f;
        if (i == 0 || i == m - 1) { tx = 0; ty = 0; }
        float* o = &out[i * 6];
        o[0] = p.x; o[1] = p.y; o[2] = p.x - tx; o[3] = p.y - ty; o[4] = p.x + tx; o[5] = p.y + ty;
    }
    return out;
}

bool brushShape(const std::vector<Pt>& raw, float width, int32_t color, Shape& out) {
    if (raw.empty()) return false;
    float r = std::max(0.5f, width / 2);
    // puntos sin repetidos y un poco suavizados (el dedo tiembla)
    std::vector<Pt> p;
    for (auto& q : raw) if (p.empty() || std::hypot(q.x - p.back().x, q.y - p.back().y) > 0.4f) p.push_back(q);
    if (p.size() > 2) {
        std::vector<Pt> s = p;
        for (size_t i = 1; i + 1 < p.size(); i++) { s[i].x = (p[i - 1].x + 2 * p[i].x + p[i + 1].x) / 4; s[i].y = (p[i - 1].y + 2 * p[i].y + p[i + 1].y) / 4; }
        p = s;
    }
    std::vector<Pt> poly;
    const int CAP = 10;
    if (p.size() == 1) {  // un toque: un punto redondo
        for (int i = 0; i < 2 * CAP; i++) {
            float a = (float)M_PI * i / CAP;
            poly.push_back({p[0].x + r * std::cos(a), p[0].y + r * std::sin(a)});
        }
    } else {
        int n = (int)p.size();
        std::vector<Pt> nm(n);
        for (int i = 0; i < n; i++) {  // normal de cada punto (promedio de sus tramos)
            Pt a = p[std::max(0, i - 1)], b = p[std::min(n - 1, i + 1)];
            float dx = b.x - a.x, dy = b.y - a.y, l = std::hypot(dx, dy);
            nm[i] = l < 1e-6f ? Pt{0, -1} : Pt{-dy / l, dx / l};
        }
        for (int i = 0; i < n; i++) poly.push_back({p[i].x + nm[i].x * r, p[i].y + nm[i].y * r});
        // punta redonda al final
        float ae = std::atan2(nm[n - 1].y, nm[n - 1].x);
        for (int k = 1; k < CAP; k++) {
            float a = ae - (float)M_PI * k / CAP;
            poly.push_back({p[n - 1].x + r * std::cos(a), p[n - 1].y + r * std::sin(a)});
        }
        for (int i = n - 1; i >= 0; i--) poly.push_back({p[i].x - nm[i].x * r, p[i].y - nm[i].y * r});
        float as = std::atan2(-nm[0].y, -nm[0].x);
        for (int k = 1; k < CAP; k++) {
            float a = as - (float)M_PI * k / CAP;
            poly.push_back({p[0].x + r * std::cos(a), p[0].y + r * std::sin(a)});
        }
        // menos puntos (los tramos rectos sobran)
        std::vector<Pt> closedRun = poly;
        closedRun.push_back(poly[0]);
        poly = simplify(closedRun, std::max(0.15f, r * 0.04f));
        if (poly.size() > 1) poly.pop_back();
    }
    int c = (int)poly.size();
    if (c < 3) return false;
    out = Shape();
    out.n.resize(c * 6);
    for (int i = 0; i < c; i++) {  // cada punto con manillas Catmull-Rom (acortadas en las puntas)
        Pt a = poly[(i + c - 1) % c], q = poly[i], b = poly[(i + 1) % c];
        float tx = (b.x - a.x) / 6.f, ty = (b.y - a.y) / 6.f;
        float lim = std::min(std::hypot(q.x - a.x, q.y - a.y), std::hypot(b.x - q.x, b.y - q.y)) / 2;
        float tl = std::hypot(tx, ty);
        if (tl > lim && tl > 0) { tx *= lim / tl; ty *= lim / tl; }
        float* o = &out.n[i * 6];
        o[0] = q.x; o[1] = q.y; o[2] = q.x - tx; o[3] = q.y - ty; o[4] = q.x + tx; o[5] = q.y + ty;
    }
    out.closed = true;
    out.fill = color;
    out.stroke = 0;
    out.width = 0;
    return true;
}

// ---------------------------------------------------------------- toques
static void sampleContour(const std::vector<float>& n, int from, int to, bool closed, std::vector<Pt>& out) {
    auto seg = [&](int a, int b) {
        const float* A = &n[a * 6];
        const float* B = &n[b * 6];
        for (int k = 1; k <= 12; k++) {
            float t = k / 12.f, u = 1 - t;
            float x = u * u * u * A[0] + 3 * u * u * t * A[4] + 3 * u * t * t * B[2] + t * t * t * B[0];
            float y = u * u * u * A[1] + 3 * u * u * t * A[5] + 3 * u * t * t * B[3] + t * t * t * B[1];
            out.push_back({x, y});
        }
    };
    if (to <= from) return;
    out.push_back({n[from * 6], n[from * 6 + 1]});
    for (int i = from + 1; i < to; i++) seg(i - 1, i);
    if (closed && to - from > 2) seg(to - 1, from);
}

static float distSeg(Pt p, Pt a, Pt b) {
    float dx = b.x - a.x, dy = b.y - a.y, l2 = dx * dx + dy * dy;
    float t = l2 < 1e-9f ? 0 : std::max(0.f, std::min(1.f, ((p.x - a.x) * dx + (p.y - a.y) * dy) / l2));
    return std::hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy));
}

bool hitShape(const Shape& s, float x, float y, float tol) {
    if (s.isInst() || s.isText()) {  // objetos: alrededor de su esquina/punto
        return s.n.size() >= 2 && std::hypot(x - s.n[0], y - s.n[1]) < tol * 4;
    }
    if (s.isImg() && s.n.size() >= 4) {
        return x >= std::min(s.n[0], s.n[2]) && x <= std::max(s.n[0], s.n[2]) && y >= std::min(s.n[1], s.n[3]) && y <= std::max(s.n[1], s.n[3]);
    }
    int cnt = s.count();
    if (cnt == 0) return false;
    std::vector<int> starts{0};
    for (int v : s.sub) starts.push_back(v);
    starts.push_back(cnt);
    Pt P{x, y};
    bool inside = false;
    int winding = 0;
    float best = 1e30f;
    for (size_t k = 0; k + 1 < starts.size(); k++) {
        std::vector<Pt> poly;
        sampleContour(s.n, starts[k], starts[k + 1], s.closed, poly);
        for (size_t i = 1; i < poly.size(); i++) best = std::min(best, distSeg(P, poly[i - 1], poly[i]));
        if (poly.size() == 1) best = std::min(best, std::hypot(x - poly[0].x, y - poly[0].y));
        if (s.closed && s.fill != 0) {
            for (size_t i = 0, j = poly.size() - 1; i < poly.size(); j = i++) {
                Pt a = poly[j], b = poly[i];
                if ((a.y > y) != (b.y > y)) {
                    float xi = a.x + (y - a.y) * (b.x - a.x) / (b.y - a.y);
                    if (x < xi) { inside = !inside; winding += b.y > a.y ? 1 : -1; }
                }
            }
        }
    }
    if (s.closed && s.fill != 0 && (s.sub.empty() ? winding != 0 : inside)) return true;
    float half = s.stroke != 0 ? s.width / 2 : 0;
    return best <= half + tol;
}

}  // namespace dm
