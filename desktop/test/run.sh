#!/bin/bash
# Prueba que el programa de PC no pierda dibujos (Recuperar.java). Antes: ./desktop/build.sh. En Linux, con xvfb-run.
set -e
cd "$(dirname "$0")/../.."
rm -rf desktop/build/test && mkdir -p desktop/build/test/datos
javac -encoding UTF-8 -nowarn --release 21 --enable-preview -cp desktop/build/classes -d desktop/build/test/c desktop/test/cl/dualmotion/*.java
APPDATA="$(cd desktop/build/test/datos && { pwd -W 2>/dev/null || pwd; })"
export APPDATA
SEP=:; [ "${OS:-}" = Windows_NT ] && SEP=";"
for paso in rename dibujar esperan3 atascar esperan4 suprimir final seleccion pluma proporcion interfaz efectos dibujo edicion fotogramas largo sonido cortes pelicula teclas; do
  echo "== $paso"
  java --enable-preview -Ddm.scale=1.0 -cp "desktop/build/classes${SEP}desktop/build/test/c" cl.dualmotion.Recuperar $paso
done
echo "== enviar al PC (dos programas)"
T=desktop/build/test
mkdir -p $T/pc/datos $T/pc/proyectos $T/tel/datos $T/tel/proyectos
dir() { (cd "$1" && { pwd -W 2>/dev/null || pwd; }); }
CP="desktop/build/classes${SEP}desktop/build/test/c"
APPDATA="$(dir $T/pc/datos)" java --enable-preview -Ddm.scale=1.0 -Ddm.projects="$(dir $T/pc/proyectos)" -cp "$CP" cl.dualmotion.Enviar pc &
PC=$!
trap 'kill $PC 2>/dev/null || true' EXIT
sleep 6
APPDATA="$(dir $T/tel/datos)" java --enable-preview -Ddm.scale=1.0 -Ddm.phone=true -Ddm.projects="$(dir $T/tel/proyectos)" -cp "$CP" cl.dualmotion.Enviar telefono "$(dir $T/pc/proyectos)"
echo "Todo bien"
