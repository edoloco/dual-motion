#include "dmo.hpp"

#include <cstdio>
#include <cstring>

#include "miniz.h"

namespace dm {

static const char* DOC_ENTRY = "documento.json";
static const char* MARK_ENTRY = "dmo.txt";

const std::vector<uint8_t>* Project::part(const std::string& name) const {
    for (auto& p : parts) if (p.first == name) return &p.second;
    return nullptr;
}

bool readFile(const std::string& path, std::vector<uint8_t>& out) {
    FILE* f = fopen(path.c_str(), "rb");
    if (!f) return false;
    fseek(f, 0, SEEK_END);
    long n = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (n < 0) { fclose(f); return false; }
    out.resize((size_t)n);
    size_t got = n > 0 ? fread(out.data(), 1, (size_t)n, f) : 0;
    fclose(f);
    return got == (size_t)n;
}

bool readDmo(const std::string& path, Project& out, std::string& error) {
    std::vector<uint8_t> bytes;
    if (!readFile(path, bytes)) { error = "no se pudo leer el archivo"; return false; }
    out = Project();
    // un JSON suelto (por si acaso)
    size_t i = 0;
    while (i < bytes.size() && (bytes[i] == ' ' || bytes[i] == '\n' || bytes[i] == '\r' || bytes[i] == '\t')) i++;
    if (i < bytes.size() && bytes[i] == '{') {
        bool ok;
        Json j = Json::parse(std::string(bytes.begin(), bytes.end()), &ok);
        if (!ok || !out.doc.load(j)) { error = "el JSON viene mal"; return false; }
        return true;
    }
    mz_zip_archive z;
    memset(&z, 0, sizeof z);
    if (!mz_zip_reader_init_mem(&z, bytes.data(), bytes.size(), 0)) { error = "no es un zip (¿es un .dmo?) o viene cortado"; return false; }
    bool gotDoc = false;
    int n = (int)mz_zip_reader_get_num_files(&z);
    for (int k = 0; k < n; k++) {
        mz_zip_archive_file_stat st;
        if (!mz_zip_reader_file_stat(&z, k, &st) || st.m_is_directory) continue;
        size_t size = 0;
        void* data = mz_zip_reader_extract_to_heap(&z, k, &size, 0);
        if (!data) { mz_zip_reader_end(&z); error = std::string("no se pudo leer la parte ") + st.m_filename + " (¿archivo cortado?)"; return false; }
        std::string name = st.m_filename;
        if (name == DOC_ENTRY) {
            bool ok;
            Json j = Json::parse(std::string((const char*)data, size), &ok);
            if (!ok || !out.doc.load(j)) { mz_free(data); mz_zip_reader_end(&z); error = "documento.json viene mal"; return false; }
            gotDoc = true;
        } else if (name != MARK_ENTRY) {
            out.parts.emplace_back(name, std::vector<uint8_t>((uint8_t*)data, (uint8_t*)data + size));
        }
        mz_free(data);
    }
    mz_zip_reader_end(&z);
    if (!gotDoc) { error = "el archivo no trae documento.json (¿es de DUAL Motion?)"; return false; }
    return true;
}

bool writeDmo(const std::string& path, const Project& p, std::string& error) {
    std::string tmp = path + ".guardando";
    remove(tmp.c_str());
    mz_zip_archive z;
    memset(&z, 0, sizeof z);
    if (!mz_zip_writer_init_file(&z, tmp.c_str(), 0)) { error = "no se pudo crear el archivo"; return false; }
    const char* mark = "DUAL Motion\nformato 1\n";
    std::string doc = p.doc.toJson().dump();
    bool ok = mz_zip_writer_add_mem(&z, MARK_ENTRY, mark, strlen(mark), MZ_DEFAULT_COMPRESSION)
              && mz_zip_writer_add_mem(&z, DOC_ENTRY, doc.data(), doc.size(), MZ_DEFAULT_COMPRESSION);
    for (auto& e : p.parts) {
        if (!ok) break;
        // las imágenes y sonidos ya vienen comprimidos: se guardan sin volver a comprimir
        bool media = e.first.rfind("imagenes/", 0) == 0 || e.first.rfind("sonidos/", 0) == 0;
        ok = mz_zip_writer_add_mem(&z, e.first.c_str(), e.second.data(), e.second.size(),
                                   media ? MZ_NO_COMPRESSION : MZ_DEFAULT_COMPRESSION);
    }
    ok = ok && mz_zip_writer_finalize_archive(&z);
    mz_zip_writer_end(&z);
    if (!ok) { remove(tmp.c_str()); error = "no se pudo escribir (¿la microSD está llena?)"; return false; }
    remove(path.c_str());
    if (rename(tmp.c_str(), path.c_str()) != 0) { error = "no se pudo reemplazar el archivo"; return false; }
    return true;
}

}  // namespace dm
