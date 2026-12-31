#include "json.hpp"

#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>

namespace dm {

const Json* Json::get(const char* k) const {
    if (type != Obj) return nullptr;
    for (auto& p : o)
        if (p.first == k) return &p.second;
    return nullptr;
}

double Json::num(const char* k, double def) const {
    const Json* j = get(k);
    if (!j) return def;
    if (j->type == Num) return j->n;
    if (j->type == Bool) return j->b ? 1 : 0;
    if (j->type == Str) { char* e; double v = strtod(j->s.c_str(), &e); return e != j->s.c_str() ? v : def; }
    return def;
}

int32_t toI32(double v) {
    if (std::isnan(v)) return 0;
    int64_t x = (int64_t)llround(v);
    return (int32_t)(uint32_t)(uint64_t)x;
}

int32_t Json::i32(const char* k, int32_t def) const {
    const Json* j = get(k);
    if (!j) return def;
    if (j->type == Num) return toI32(j->n);
    if (j->type == Bool) return j->b ? 1 : 0;
    if (j->type == Str) return toI32(strtod(j->s.c_str(), nullptr));
    return def;
}

bool Json::flag(const char* k, bool def) const {
    const Json* j = get(k);
    if (!j) return def;
    if (j->type == Bool) return j->b;
    if (j->type == Num) return j->n != 0;
    if (j->type == Str) return j->s == "true";
    return def;
}

std::string Json::str(const char* k, const std::string& def) const {
    const Json* j = get(k);
    if (!j || j->type == Null) return def;
    if (j->type == Str) return j->s;
    if (j->type == Num) { std::string s; writeNumber(s, j->n); return s; }
    if (j->type == Bool) return j->b ? "true" : "false";
    return def;
}

Json& Json::put(const std::string& k, Json v) {
    if (type != Obj) { type = Obj; o.clear(); }
    for (auto& p : o)
        if (p.first == k) { p.second = std::move(v); return p.second; }
    o.emplace_back(k, std::move(v));
    return o.back().second;
}

// ---------------------------------------------------------------- lectura
namespace {
struct Parser {
    const char* p;
    const char* end;
    bool ok = true;

    void ws() { while (p < end && (*p == ' ' || *p == '\n' || *p == '\r' || *p == '\t')) p++; }

    static void utf8(std::string& out, uint32_t c) {
        if (c < 0x80) out += (char)c;
        else if (c < 0x800) { out += (char)(0xC0 | (c >> 6)); out += (char)(0x80 | (c & 0x3F)); }
        else if (c < 0x10000) { out += (char)(0xE0 | (c >> 12)); out += (char)(0x80 | ((c >> 6) & 0x3F)); out += (char)(0x80 | (c & 0x3F)); }
        else { out += (char)(0xF0 | (c >> 18)); out += (char)(0x80 | ((c >> 12) & 0x3F)); out += (char)(0x80 | ((c >> 6) & 0x3F)); out += (char)(0x80 | (c & 0x3F)); }
    }

    uint32_t hex4() {
        if (end - p < 4) { ok = false; return 0; }
        uint32_t v = 0;
        for (int i = 0; i < 4; i++) {
            char c = *p++;
            v <<= 4;
            if (c >= '0' && c <= '9') v |= c - '0';
            else if (c >= 'a' && c <= 'f') v |= c - 'a' + 10;
            else if (c >= 'A' && c <= 'F') v |= c - 'A' + 10;
            else { ok = false; return 0; }
        }
        return v;
    }

    bool str(std::string& out) {
        if (p >= end || *p != '"') return false;
        p++;
        while (p < end && *p != '"') {
            char c = *p++;
            if (c != '\\') { out += c; continue; }
            if (p >= end) return false;
            char e = *p++;
            switch (e) {
                case '"': out += '"'; break;
                case '\\': out += '\\'; break;
                case '/': out += '/'; break;
                case 'b': out += '\b'; break;
                case 'f': out += '\f'; break;
                case 'n': out += '\n'; break;
                case 'r': out += '\r'; break;
                case 't': out += '\t'; break;
                case 'u': {
                    uint32_t c1 = hex4();
                    if (c1 >= 0xD800 && c1 < 0xDC00 && end - p >= 6 && p[0] == '\\' && p[1] == 'u') {
                        p += 2;
                        uint32_t c2 = hex4();
                        c1 = 0x10000 + ((c1 - 0xD800) << 10) + (c2 - 0xDC00);
                    }
                    utf8(out, c1);
                    break;
                }
                default: return false;
            }
        }
        if (p >= end) return false;
        p++;
        return true;
    }

    Json value(int depth) {
        Json j;
        if (depth > 200) { ok = false; return j; }
        ws();
        if (p >= end) { ok = false; return j; }
        char c = *p;
        if (c == '{') {
            p++;
            j.type = Json::Obj;
            ws();
            if (p < end && *p == '}') { p++; return j; }
            while (ok) {
                ws();
                std::string k;
                if (!str(k)) { ok = false; break; }
                ws();
                if (p >= end || *p != ':') { ok = false; break; }
                p++;
                j.o.emplace_back(std::move(k), value(depth + 1));
                ws();
                if (p < end && *p == ',') { p++; continue; }
                if (p < end && *p == '}') { p++; break; }
                ok = false;
            }
            return j;
        }
        if (c == '[') {
            p++;
            j.type = Json::Arr;
            ws();
            if (p < end && *p == ']') { p++; return j; }
            while (ok) {
                j.a.push_back(value(depth + 1));
                ws();
                if (p < end && *p == ',') { p++; continue; }
                if (p < end && *p == ']') { p++; break; }
                ok = false;
            }
            return j;
        }
        if (c == '"') { j.type = Json::Str; if (!str(j.s)) ok = false; return j; }
        if (c == 't' && end - p >= 4 && !strncmp(p, "true", 4)) { p += 4; return Json::boolean(true); }
        if (c == 'f' && end - p >= 5 && !strncmp(p, "false", 5)) { p += 5; return Json::boolean(false); }
        if (c == 'n' && end - p >= 4 && !strncmp(p, "null", 4)) { p += 4; return j; }
        // número
        char buf[64];
        int n = 0;
        while (p < end && n < 63 && (strchr("+-0123456789.eE", *p))) buf[n++] = *p++;
        buf[n] = 0;
        if (n == 0) { ok = false; return j; }
        j.type = Json::Num;
        j.n = strtod(buf, nullptr);
        return j;
    }
};
}  // namespace

Json Json::parse(const std::string& text, bool* okOut) {
    Parser ps{text.data(), text.data() + text.size()};
    // BOM
    if (text.size() >= 3 && (unsigned char)text[0] == 0xEF && (unsigned char)text[1] == 0xBB && (unsigned char)text[2] == 0xBF) ps.p += 3;
    Json j = ps.value(0);
    if (okOut) *okOut = ps.ok;
    return j;
}

// ---------------------------------------------------------------- escritura
void writeNumber(std::string& out, double v) {
    if (std::isnan(v) || std::isinf(v)) { out += "0"; return; }
    if (v == std::floor(v) && std::fabs(v) < 1e15) {
        char b[32];
        snprintf(b, sizeof b, "%lld", (long long)v);
        out += b;
        return;
    }
    char b[40];
    // lo justo para que se lea igual (como Double.toString)
    for (int prec = 6; prec <= 17; prec++) {
        snprintf(b, sizeof b, "%.*g", prec, v);
        if (strtod(b, nullptr) == v) break;
    }
    // sin coma decimal por el idioma: el formato C usa punto
    out += b;
}

static void writeString(std::string& out, const std::string& s) {
    out += '"';
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            default:
                if (c < 0x20) { char b[8]; snprintf(b, sizeof b, "\\u%04x", c); out += b; }
                else out += (char)c;
        }
    }
    out += '"';
}

void Json::dumpTo(std::string& out) const {
    switch (type) {
        case Null: out += "null"; break;
        case Bool: out += b ? "true" : "false"; break;
        case Num: writeNumber(out, n); break;
        case Str: writeString(out, s); break;
        case Arr:
            out += '[';
            for (size_t i = 0; i < a.size(); i++) { if (i) out += ','; a[i].dumpTo(out); }
            out += ']';
            break;
        case Obj:
            out += '{';
            for (size_t i = 0; i < o.size(); i++) {
                if (i) out += ',';
                writeString(out, o[i].first);
                out += ':';
                o[i].second.dumpTo(out);
            }
            out += '}';
            break;
    }
}

std::string Json::dump() const { std::string s; dumpTo(s); return s; }

}  // namespace dm
