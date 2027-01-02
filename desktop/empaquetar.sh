#!/bin/bash
# Arma "DUAL Motion.exe" con su Java adentro: desktop/empaquetar.sh VERSION DESTINO [ENTRADA] [CLASE]. Antes: build.sh.
# Lo usan la publicación (build.yml) y la prueba de actualizar (desktop/test/actualizar.sh): así se prueba lo que se publica.
set -e
cd "$(dirname "$0")/.."
jpackage --type app-image --name "DUAL Motion" --dest "$2" \
  --input "${3:-desktop/build/jar}" --main-jar dualmotion.jar --main-class "${4:-cl.dualmotion.DesktopMain}" \
  --icon desktop/build/dm.ico --app-version 1.0.0 --vendor "DUAL Motion" \
  --description "DUAL Motion: animación al estilo de Flash 8" \
  --add-modules java.base,java.desktop,java.datatransfer,java.logging,java.prefs,java.xml,jdk.crypto.ec,jdk.charsets,jdk.unsupported,jdk.localedata \
  --java-options "-Dsun.java2d.uiScale=1" --java-options "-Ddm.version=$1" \
  --java-options "-Dsun.java2d.d3d=false" --java-options "-Dsun.java2d.noddraw=true" \
  --java-options "-XX:MaxRAMPercentage=60" --java-options "--enable-preview" \
  --java-options "--enable-native-access=ALL-UNNAMED"
