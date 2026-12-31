// Archivos .dmo: un zip con documento.json (la escena actual) y lo demás (película, escenas, imágenes, sonidos).
#pragma once
#include <cstdint>
#include <string>
#include <utility>
#include <vector>

#include "doc.hpp"

namespace dm {

struct Project {
    Doc doc;
    /** Las otras partes del archivo, tal cual (pelicula.json, escenas/, imagenes/, sonidos/): se guardan igual. */
    std::vector<std::pair<std::string, std::vector<uint8_t>>> parts;
    const std::vector<uint8_t>* part(const std::string& name) const;
};

/** Lee un .dmo; error explica por qué si falla. */
bool readDmo(const std::string& path, Project& out, std::string& error);
/** Escribe un .dmo entero (primero a path.guardando y luego reemplaza: si se corta, queda el anterior). */
bool writeDmo(const std::string& path, const Project& p, std::string& error);

bool readFile(const std::string& path, std::vector<uint8_t>& out);

}  // namespace dm
