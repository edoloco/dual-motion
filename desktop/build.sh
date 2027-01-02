#!/bin/bash
# Compila DUAL Motion para PC: la capa de compatibilidad (desktop/src) + el código de la app de Android que se
# comparte tal cual. Deja desktop/build/jar/dualmotion.jar (ejecutable con: java -jar dualmotion.jar).
set -e
cd "$(dirname "$0")/.."
SHARED="PcSync MDoc Join DocIO State GifReader Render Fill Trazo Brush Movie StageView TimelineView PlayerBar ColorMixer FileXfer Images Sounds Net Vincular Ui Theme Files Notice Crash MotionActivity"
rm -rf desktop/build
mkdir -p desktop/build/classes desktop/build/jar
FILES=$(find desktop/src -name '*.java' | sort)
for f in $SHARED; do FILES="$FILES app/src/main/java/cl/dualmotion/$f.java"; done
javac -encoding UTF-8 -nowarn --release 21 --enable-preview -d desktop/build/classes $FILES
printf "Main-Class: cl.dualmotion.DesktopMain\n" > desktop/build/manifest.txt
jar cfm desktop/build/jar/dualmotion.jar desktop/build/manifest.txt -C desktop/build/classes .
# ícono de Windows
java -cp desktop/build/classes cl.dualmotion.Icon desktop/build/dm.ico
echo "Listo: desktop/build/jar/dualmotion.jar"
