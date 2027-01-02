#!/bin/bash
# Actualización completa en un Windows de verdad: una versión vieja baja la nueva (de un servidor local), se cierra, la
# nueva cambia los archivos y se vuelve a abrir. Antes: ./desktop/build.sh. Solo corre en Windows.
set -e
cd "$(dirname "$0")/../.."
[ "${OS:-}" = Windows_NT ] || { echo "Solo en Windows"; exit 1; }
T=desktop/build/act; rm -rf $T; mkdir -p $T/c $T/vieja $T/web $T/datos
javac -encoding UTF-8 -nowarn --release 21 --enable-preview -cp desktop/build/classes -d $T/c desktop/test/cl/dualmotion/Actualizar.java
echo "== cambiar carpetas y deshacer"
java --enable-preview -cp "desktop/build/classes;$T/c" cl.dualmotion.Actualizar carpetas

cp desktop/build/jar/dualmotion.jar $T/vieja/
jar cf $T/vieja/prueba.jar -C $T/c .
desktop/empaquetar.sh 0.100101.0001 $T/inst $T/vieja cl.dualmotion.Actualizar
desktop/empaquetar.sh 0.990101.0001 $T/nueva
echo prueba > "$T/nueva/DUAL Motion/ffmpeg.exe"
powershell -NoProfile -Command "Compress-Archive -Path '$T/nueva/DUAL Motion' -DestinationPath '$T/web/w.zip'"
SHA=$(sha256sum $T/web/w.zip | cut -c1-64); SIZE=$(stat -c %s $T/web/w.zip)
json() { echo "[{\"tag_name\":\"v0.990101.0002\",\"assets\":[{\"name\":\"DualMotion.apk\"}]},{\"tag_name\":\"v0.990101.0001\",\"assets\":[{\"name\":\"DualMotion-Windows.zip\",\"state\":\"uploaded\",\"size\":$SIZE,\"digest\":\"sha256:$1\",\"browser_download_url\":\"http://127.0.0.1:8099/w.zip\"}]}]"; }
json $SHA > $T/web/bien.json; json "${SHA//[0-9]/a}" > $T/web/mal.json
python -m http.server 8099 --bind 127.0.0.1 --directory $T/web > $T/web.log 2>&1 & WEB=$!
mios() { powershell -NoProfile -Command "@(Get-Process | Where-Object { \$_.Path -like '*build*act*DUAL Motion.exe' }).Count" | tr -d '\r'; }
matar() { powershell -NoProfile -Command "Get-Process | Where-Object { \$_.Path -like '*build*act*DUAL Motion.exe' } | Stop-Process -Force" || true; sleep 2; }
trap 'matar; kill $WEB' EXIT
APPDATA="$(cd $T/datos && pwd -W)"; export APPDATA
falla() { echo "FALLA: $1"; cat $T/web.log "$T"/datos/*.log; find $T -path '*.actualizacion*' -maxdepth 5; powershell -NoProfile -Command "Get-Process | Where-Object { \$_.Path -like '*DUAL Motion*' } | Format-List Id,Path,StartTime"; exit 1; }
abrir() { # carpeta, modo, json
  JAVA_TOOL_OPTIONS="-Ddm.updates=http://127.0.0.1:8099/$3.json -Ddm.prueba=$2" "$1/DUAL Motion.exe" > "$T/datos/$2.log" 2>&1 &
}
version() { grep -o 'dm.version=.*' "$1/app/DUAL Motion.cfg" 2>/dev/null | tr -d '\r'; }

for modo in reabrir cerrar danada; do
  echo "== $modo"
  P="$T/con espacios y ñ $modo"; cp -r "$T/inst/DUAL Motion" "$P"; echo dibujo > "$P/mi dibujo.dmo"
  if [ $modo = danada ]; then
    abrir "$P" $modo mal
    for i in $(seq 90); do [ -f "$T/datos/rechazada.txt" ] && break; sleep 1; done
    [ -f "$T/datos/rechazada.txt" ] || falla "no rechazó la descarga dañada"
    [ "$(version "$P")" = dm.version=0.100101.0001 ] && [ ! -e "$P/.actualizacion" ] || falla "tocó el programa"
    matar; echo "ok"; continue
  fi
  abrir "$P" $modo bien
  for i in $(seq 180); do [ -f "$P/.actualizacion/hecho" ] || { [ "$(version "$P")" = dm.version=0.990101.0001 ] && [ ! -e "$P/.actualizacion" ]; } && break; sleep 1; done
  [ "$(version "$P")" = dm.version=0.990101.0001 ] || falla "no quedó la versión nueva"
  sleep 8
  if [ $modo = cerrar ]; then
    [ "$(mios)" = 0 ] || falla "se abrió sin pedirlo"
    abrir "$P" despues bien
  fi
  for i in $(seq 60); do [ ! -e "$P/.actualizacion" ] && break; sleep 1; done
  [ ! -e "$P/.actualizacion" ] || falla "no limpió lo que sobraba"
  [ "$(mios)" != 0 ] || falla "no quedó abierto"
  [ ! -e "$P/app/prueba.jar" ] && [ -f "$P/ffmpeg.exe" ] || falla "quedaron mezcladas las dos versiones"
  [ "$(cat "$P/mi dibujo.dmo")" = dibujo ] || falla "se perdió un archivo de la persona"
  matar; echo "ok"
done
echo "Todo bien"
