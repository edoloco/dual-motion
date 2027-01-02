#include "doc.hpp"

#include <algorithm>
#include <cmath>

namespace dm {

const int32_t LAYER_COLORS[8] = {(int32_t)0xFF2FA866, (int32_t)0xFFF57C1F, (int32_t)0xFF2F7BE0, (int32_t)0xFFC2185B,
                                 (int32_t)0xFF8E44AD, (int32_t)0xFF00897B, (int32_t)0xFFE0B000, (int32_t)0xFF6D4C41};

static int clampi(int v, int a, int b) { return std::max(a, std::min(b, v)); }
static double r2(double v) { return std::round(v * 100) / 100.0; }
static double r4(double v) { return std::round(v * 10000) / 10000.0; }

// ---------------------------------------------------------------- forma
Json Shape::toJson() const {
    Json o = Json::object();
    Json a = Json::array();
    for (float v : n) a.push(Json::number(r2(v)));
    o.put("n", a);
    if (closed) o.put("c", 1);
    if (brush) o.put("b", 1);
    if (stroke != 0) o.put("s", (double)stroke);
    if (fill != 0) o.put("f", (double)fill);
    o.put("w", r2(width));
    if (!sym.empty()) { o.put("y", sym); if (first != 0) o.put("ff", first); if (loop != 0) o.put("lp", loop); }
    if (!sub.empty()) { Json b = Json::array(); for (int v : sub) b.push(Json::number(v)); o.put("sub", b); }
    if (!img.empty()) o.put("im", img);
    if (hasTxt) {
        o.put("tx", txt); o.put("tz", r2(tsize));
        if (tfont != 0) o.put("tf", tfont);
        if (tstyle != 0) o.put("tb", tstyle);
    }
    if (gl.isArr()) o.put("gl", gl);
    if (sh.isArr()) o.put("sh", sh);
    return o;
}

Shape Shape::from(const Json& o) {
    Shape s;
    if (const Json* a = o.arr("n")) {
        size_t len = a->a.size() / 6 * 6;
        s.n.resize(len);
        for (size_t i = 0; i < len; i++) s.n[i] = a->a[i].isNum() ? (float)a->a[i].n : 0;
    }
    s.closed = o.i32("c") == 1;
    s.brush = o.i32("b") == 1;
    s.stroke = o.i32("s", 0);
    s.fill = o.i32("f", 0);
    s.width = (float)o.num("w", 2);
    if (o.has("y")) { s.sym = o.str("y"); s.first = std::max(0, o.i32("ff")); s.loop = clampi(o.i32("lp"), 0, 2); }
    if (o.has("im")) s.img = o.str("im");
    if (o.has("tx")) {
        s.hasTxt = true;
        s.txt = o.str("tx");
        s.tsize = (float)std::max(2.0, std::min(2000.0, o.num("tz", 32)));
        s.tfont = clampi(o.i32("tf"), 0, 3);
        s.tstyle = clampi(o.i32("tb"), 0, 3);
    }
    if (const Json* g = o.arr("gl")) s.gl = *g;
    if (const Json* h = o.arr("sh")) s.sh = *h;
    if (const Json* b = o.arr("sub")) {
        int cnt = s.count();
        for (auto& v : b->a) {
            int x = toI32(v.n);
            if (x > 0 && x < cnt && (s.sub.empty() || x > s.sub.back())) s.sub.push_back(x);
        }
    }
    return s;
}

// ---------------------------------------------------------------- capa
static void keyToJson(const Key& k, Json& o) {
    if (!k.identity() || k.alpha != 1) {
        Json x = Json::array();
        for (float v : {k.tx, k.ty, k.sx, k.sy, k.rot, k.alpha, k.px, k.py}) x.push(Json::number(r4(v)));
        o.put("x", x);
    }
    if (k.tween) {
        o.put("tw", 1);
        Json e = Json::array();
        for (float v : k.ease) e.push(Json::number(r4(v)));
        o.put("ease", e);
        if (k.spin != 0) o.put("spin", k.spin);
    }
}

static void keyFromJson(Key& k, const Json& o) {
    if (const Json* x = o.arr("x")) {
        if (x->a.size() >= 8) {
            auto g = [&](int i, float d) { return x->a[i].isNum() ? (float)x->a[i].n : d; };
            k.tx = g(0, 0); k.ty = g(1, 0); k.sx = g(2, 1); k.sy = g(3, 1);
            k.rot = g(4, 0); k.alpha = g(5, 1); k.px = g(6, 0); k.py = g(7, 0);
        }
    }
    k.tween = o.i32("tw") == 1;
    if (const Json* e = o.arr("ease"))
        if (e->a.size() == 4)
            for (int i = 0; i < 4; i++) k.ease[i] = (float)e->a[i].n;
    k.spin = o.i32("spin");
}

Json Layer::toJson() const {
    Json o = Json::object();
    o.put("name", name); o.putBool("vis", vis); o.putBool("lock", lock); o.putBool("out", out);
    o.put("color", (double)color); o.put("len", len);
    if (gl.isArr()) o.put("gl", gl);
    if (sh.isArr()) o.put("sh", sh);
    if (audio) {
        o.put("type", "audio");
        if (vol != 1) o.put("v", r2(vol));
        o.put("clips", clips.isArr() ? clips : Json::array());
    }
    Json ks = Json::array();
    for (auto& e : keys) {
        Json k = Json::object();
        k.put("f", e.first);
        Json ss = Json::array();
        for (auto& s : e.second.shapes) ss.push(s.toJson());
        k.put("s", ss);
        keyToJson(e.second, k);
        ks.push(k);
    }
    o.put("keys", ks);
    return o;
}

Layer Layer::from(const Json& o) {
    Layer L;
    L.name = o.str("name", "Capa");
    L.vis = o.flag("vis", true); L.lock = o.flag("lock"); L.out = o.flag("out");
    L.color = o.i32("color", (int32_t)0xFF2FA866);
    L.len = std::max(1, o.i32("len", 1));
    L.audio = o.str("type") == "audio";
    L.vol = (float)std::max(0.0, std::min(2.0, o.num("v", 1)));
    if (const Json* cs = o.arr("clips")) L.clips = *cs;
    if (const Json* g = o.arr("gl")) L.gl = *g;
    if (const Json* h = o.arr("sh")) L.sh = *h;
    if (const Json* ks = o.arr("keys")) {
        for (auto& ko : ks->a) {
            if (!ko.isObj()) continue;
            int f = std::max(0, ko.i32("f"));
            Key k;
            if (const Json* ss = ko.arr("s"))
                for (auto& so : ss->a) if (so.isObj()) k.shapes.push_back(Shape::from(so));
            keyFromJson(k, ko);
            L.keys[f] = std::move(k);
            if (f >= L.len) L.len = f + 1;
        }
    }
    if (!L.audio && L.keys.empty()) L.keys[0] = Key();
    return L;
}

const Key* Layer::floorKey(int f, int* at) const {
    auto it = keys.upper_bound(f);
    if (it == keys.begin()) return nullptr;
    --it;
    if (at) *at = it->first;
    return &it->second;
}

const Key* Layer::higherKey(int f, int* at) const {
    auto it = keys.upper_bound(f);
    if (it == keys.end()) return nullptr;
    if (at) *at = it->first;
    return &it->second;
}

// ---------------------------------------------------------------- interpolación
static float bez(float p1, float p2, float u) { float v = 1 - u; return 3 * v * v * u * p1 + 3 * v * u * u * p2 + u * u * u; }

float ease(const float c[4], float t) {
    if (t <= 0) return 0;
    if (t >= 1) return 1;
    float lo = 0, hi = 1, u = t;
    for (int i = 0; i < 30; i++) {
        u = (lo + hi) / 2;
        float x = bez(c[0], c[2], u);
        if (std::fabs(x - t) < 1e-5f) break;
        if (x < t) lo = u; else hi = u;
    }
    return bez(c[1], c[3], u);
}

static float lerp(float a, float b, float t) { return a + (b - a) * t; }

static int32_t lerpColor(int32_t a, int32_t b, float e) {
    if (a == b) return a;
    uint32_t A = (uint32_t)a, B = (uint32_t)b;
    if (A == 0) A = B & 0x00FFFFFF;
    if (B == 0) B = A & 0x00FFFFFF;
    uint32_t r = 0;
    for (int sh = 0; sh <= 24; sh += 8) {
        int x = (A >> sh) & 0xFF, y = (B >> sh) & 0xFF;
        r |= ((uint32_t)std::lround(x + (y - x) * e) & 0xFF) << sh;
    }
    return (int32_t)r;
}

static bool noPivot(const Key& k) { return k.sx == 1 && k.sy == 1 && k.rot == 0 && k.px == 0 && k.py == 0; }

static Shape lerpShape(const Shape& a, const Shape& b, float e) {
    if (a.isInst() != b.isInst() || a.img != b.img || a.txt != b.txt || a.hasTxt != b.hasTxt) return a;
    if (a.isInst() && a.sym != b.sym) return a;
    if (a.n.size() != b.n.size() || a.closed != b.closed || a.sub != b.sub) return a;
    Shape s = a;
    if (a.isInst()) {
        float x = lerp(a.n[0], b.n[0], e), y = lerp(a.n[1], b.n[1], e);
        s.n = {x, y, x, y, x, y};
    } else
        for (size_t i = 0; i < s.n.size(); i++) s.n[i] = lerp(a.n[i], b.n[i], e);
    s.width = lerp(a.width, b.width, e);
    s.tsize = lerp(a.tsize, b.tsize, e);
    s.stroke = lerpColor(a.stroke, b.stroke, e);
    s.fill = lerpColor(a.fill, b.fill, e);
    return s;
}

bool pose(const Layer& L, int f, Pose& p) {
    if (f < 0 || f >= L.len) return false;
    int af;
    const Key* A = L.floorKey(f, &af);
    if (!A) return false;
    p.key = *A;
    p.keyFrame = af;
    p.frame = f;
    p.tweening = false;
    p.tx = A->tx; p.ty = A->ty; p.sx = A->sx; p.sy = A->sy; p.rot = A->rot; p.alpha = A->alpha; p.px = A->px; p.py = A->py;
    if (!A->tween || f == af) return true;
    int bf;
    const Key* B = L.higherKey(f, &bf);
    if (!B) return true;
    float t = (f - af) / (float)(bf - af);
    float e = ease(A->ease, t);
    p.tweening = true;
    p.tx = lerp(A->tx, B->tx, e); p.ty = lerp(A->ty, B->ty, e);
    p.sx = lerp(A->sx, B->sx, e); p.sy = lerp(A->sy, B->sy, e);
    p.rot = lerp(A->rot, B->rot + 360.f * A->spin, e);
    p.alpha = lerp(A->alpha, B->alpha, e);
    float apx = A->px, apy = A->py, bpx = B->px, bpy = B->py;
    if (noPivot(*A)) { apx = bpx; apy = bpy; } else if (noPivot(*B)) { bpx = apx; bpy = apy; }
    p.px = lerp(apx, bpx, e); p.py = lerp(apy, bpy, e);
    if (A->shapes.size() == B->shapes.size() && !A->shapes.empty())
        for (size_t i = 0; i < A->shapes.size(); i++) p.key.shapes[i] = lerpShape(A->shapes[i], B->shapes[i], e);
    return true;
}

int symFrame(const Shape& inst, int elapsed, int symLen) {
    int n = std::max(1, symLen);
    if (inst.loop == 2) return std::min(inst.first, n - 1);
    int f = inst.first + std::max(0, elapsed);
    return inst.loop == 1 ? std::min(f, n - 1) : f % n;
}

int timelineLength(const std::vector<Layer>& T) {
    int n = 1;
    for (auto& L : T) if (!L.audio) n = std::max(n, L.len);
    return n;
}

// ---------------------------------------------------------------- documento
Doc::Doc() { layers.push_back(newLayer()); }

Layer Doc::newLayer() {
    Layer L;
    L.name = "Capa " + std::to_string(seq);
    L.color = LAYER_COLORS[(seq - 1) % 8];
    seq++;
    L.keys[0] = Key();
    return L;
}

const Symbol* Doc::symbol(const std::string& id) const {
    for (auto& s : symbols) if (s.id == id) return &s;
    return nullptr;
}

Json Doc::toJson() const {
    Json o = Json::object();
    o.put("v", 1); o.put("w", w); o.put("h", h); o.put("fps", fps);
    o.put("scene", scene); o.put("seq", seq);
    Json ls = Json::array();
    for (auto& L : layers) ls.push(L.toJson());
    o.put("layers", ls);
    if (sounds.isArr() && !sounds.a.empty()) o.put("sounds", sounds);
    if (!symbols.empty()) {
        Json ys = Json::array();
        for (auto& S : symbols) {
            Json so = Json::object();
            so.put("id", S.id); so.put("name", S.name);
            Json sl = Json::array();
            for (auto& L : S.layers) sl.push(L.toJson());
            so.put("layers", sl);
            ys.push(so);
        }
        o.put("symbols", ys);
        o.put("symSeq", symSeq);
    }
    if (images.isArr() && !images.a.empty()) o.put("images", images);
    return o;
}

bool Doc::load(const Json& o) {
    if (!o.isObj()) return false;
    w = std::max(16, o.i32("w", 1280));
    h = std::max(16, o.i32("h", 720));
    fps = clampi(o.i32("fps", 24), 1, 60);
    scene = o.str("scene", "Escena 1");
    seq = std::max(1, o.i32("seq", 1));
    layers.clear();
    if (const Json* ls = o.arr("layers"))
        for (auto& lo : ls->a) if (lo.isObj()) layers.push_back(Layer::from(lo));
    if (layers.empty()) layers.push_back(newLayer());
    sounds = o.arr("sounds") ? *o.arr("sounds") : Json::array();
    images = o.arr("images") ? *o.arr("images") : Json::array();
    symbols.clear();
    symSeq = std::max(1, o.i32("symSeq", 1));
    if (const Json* ys = o.arr("symbols"))
        for (auto& yo : ys->a) {
            if (!yo.isObj()) continue;
            Symbol S;
            S.id = yo.str("id"); S.name = yo.str("name", "Símbolo");
            if (const Json* sl = yo.arr("layers"))
                for (auto& lo : sl->a) if (lo.isObj()) S.layers.push_back(Layer::from(lo));
            if (S.layers.empty()) { Layer L; L.name = "Capa 1"; L.keys[0] = Key(); S.layers.push_back(L); }
            symbols.push_back(std::move(S));
        }
    return true;
}

static void advance(Key& k, int frames) {
    if (frames <= 0) return;
    for (auto& s : k.shapes) if (s.isInst() && s.loop != 2) s.first += frames;
}

static void shift(Layer& L, int from, int d) {
    std::map<int, Key> tail(L.keys.lower_bound(from), L.keys.end());
    L.keys.erase(L.keys.lower_bound(from), L.keys.end());
    for (auto& e : tail) {
        int nk = e.first + d;
        if (nk >= 0) L.keys[nk] = std::move(e.second);
    }
}

Key* Doc::editAt(Layer& L, int f) {
    if (f >= L.len) {
        L.keys[f] = Key();
        L.len = f + 1;
        return &L.keys[f];
    }
    auto it = L.keys.find(f);
    if (it != L.keys.end()) return &it->second;
    Pose ps;
    if (pose(L, f, ps) && ps.tweening) {
        int af;
        const Key* A = L.floorKey(f, &af);
        Key k = ps.key;
        k.tx = ps.tx; k.ty = ps.ty; k.sx = ps.sx; k.sy = ps.sy; k.rot = ps.rot; k.alpha = ps.alpha; k.px = ps.px; k.py = ps.py;
        advance(k, f - ps.keyFrame);
        k.tween = A->tween;
        for (int i = 0; i < 4; i++) k.ease[i] = A->ease[i];
        k.spin = 0;
        L.keys[f] = k;
        return &L.keys[f];
    }
    auto fl = L.keys.upper_bound(f);
    if (fl == L.keys.begin()) { L.keys[f] = Key(); return &L.keys[f]; }
    --fl;
    return &fl->second;
}

bool Doc::key(int l, int f, bool blank) {
    if (l < 0 || l >= (int)layers.size()) return false;
    Layer& L = layers[l];
    if (L.audio || L.keys.count(f)) return false;
    int pf;
    const Key* prev = L.floorKey(f, &pf);
    if (!blank && prev) {
        Pose ps;
        if (pose(L, f, ps) && ps.tweening) { editAt(L, f); return true; }
    }
    Key nk;
    if (!blank && prev) { nk = *prev; advance(nk, f - pf); }
    if (nk.tween && !L.higherKey(f) && f >= L.len - 1) nk.tween = false;
    L.keys[f] = nk;
    if (f >= L.len) L.len = f + 1;
    return true;
}

bool Doc::frame(int l, int f) {
    if (l < 0 || l >= (int)layers.size()) return false;
    Layer& L = layers[l];
    if (f >= L.len) L.len = f + 1;
    else { shift(L, f + 1, 1); L.len++; }
    return true;
}

bool Doc::delFrame(int l, int f) {
    if (l < 0 || l >= (int)layers.size()) return false;
    Layer& L = layers[l];
    if (f >= L.len) return false;
    if (L.len == 1) { L.keys.clear(); L.keys[0] = Key(); return true; }
    auto it = L.keys.find(f);
    bool had = it != L.keys.end();
    Key k;
    if (had) { k = it->second; L.keys.erase(it); }
    if (had && f + 1 < L.len && !L.keys.count(f + 1)) L.keys[f + 1] = k;
    shift(L, f + 1, -1);
    L.len--;
    if (!L.keys.count(0)) L.keys[0] = Key();
    return true;
}

bool Doc::addShape(int l, int f, const Shape& s) {
    if (l < 0 || l >= (int)layers.size() || s.count() == 0) return false;
    Layer& L = layers[l];
    if (L.audio) return false;
    editAt(L, f)->shapes.push_back(s);
    return true;
}

bool Doc::removeShapes(int l, int f, const std::vector<int>& idx) {
    if (l < 0 || l >= (int)layers.size() || idx.empty()) return false;
    Key* k = editAt(layers[l], f);
    std::vector<int> v = idx;
    std::sort(v.rbegin(), v.rend());
    bool any = false;
    for (int i : v)
        if (i >= 0 && i < (int)k->shapes.size()) { k->shapes.erase(k->shapes.begin() + i); any = true; }
    return any;
}

int Doc::addLayer(int above) {
    int at = clampi(above, 0, (int)layers.size());
    layers.insert(layers.begin() + at, newLayer());
    return at;
}

bool Doc::delLayer(int l) {
    if (l < 0 || l >= (int)layers.size() || layers.size() <= 1) return false;
    layers.erase(layers.begin() + l);
    return true;
}

}  // namespace dm
