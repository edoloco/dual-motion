// JSON mínimo para DUAL Motion en Switch: leer y escribir documento.json (el mismo formato del teléfono y el PC).
#pragma once
#include <cstdint>
#include <map>
#include <memory>
#include <string>
#include <vector>

namespace dm {

struct Json {
    enum Type { Null, Bool, Num, Str, Arr, Obj } type = Null;
    bool b = false;
    double n = 0;
    std::string s;
    std::vector<Json> a;
    // los objetos guardan el orden de las claves (como org.json del teléfono)
    std::vector<std::pair<std::string, Json>> o;

    Json() = default;
    static Json number(double v) { Json j; j.type = Num; j.n = v; return j; }
    static Json string(const std::string& v) { Json j; j.type = Str; j.s = v; return j; }
    static Json boolean(bool v) { Json j; j.type = Bool; j.b = v; return j; }
    static Json array() { Json j; j.type = Arr; return j; }
    static Json object() { Json j; j.type = Obj; return j; }

    bool isNum() const { return type == Num; }
    bool isArr() const { return type == Arr; }
    bool isObj() const { return type == Obj; }

    const Json* get(const char* k) const;
    bool has(const char* k) const { return get(k) != nullptr; }
    double num(const char* k, double def = 0) const;
    int32_t i32(const char* k, int32_t def = 0) const;
    bool flag(const char* k, bool def = false) const;
    std::string str(const char* k, const std::string& def = "") const;
    const Json* arr(const char* k) const { const Json* j = get(k); return j && j->type == Arr ? j : nullptr; }
    const Json* obj(const char* k) const { const Json* j = get(k); return j && j->type == Obj ? j : nullptr; }

    Json& put(const std::string& k, Json v);
    Json& put(const std::string& k, double v) { return put(k, number(v)); }
    Json& put(const std::string& k, int v) { return put(k, number(v)); }
    Json& put(const std::string& k, const std::string& v) { return put(k, string(v)); }
    Json& put(const std::string& k, const char* v) { return put(k, string(v)); }
    Json& putBool(const std::string& k, bool v) { return put(k, boolean(v)); }
    void push(Json v) { a.push_back(std::move(v)); }

    /** Lee JSON; ok = false si viene mal. */
    static Json parse(const std::string& text, bool* ok = nullptr);
    std::string dump() const;
    void dumpTo(std::string& out) const;
};

/** Entero de 32 bits con signo desde un número JSON (los colores ARGB vienen como int de Java). */
int32_t toI32(double v);

/** Número como lo escribe Java/org.json: enteros sin ".0", el resto con lo justo. */
void writeNumber(std::string& out, double v);

}  // namespace dm
