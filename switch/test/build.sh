#!/bin/sh
# Compila la prueba del núcleo en Linux (sin la Switch): test/build.sh → /tmp/swb/core_test
set -e
cd "$(dirname "$0")/.."
O=/tmp/swb; mkdir -p $O/obj
for f in lib/plutovg/source/*.c lib/miniz/miniz.c lib/miniz/miniz_tdef.c lib/miniz/miniz_tinfl.c lib/miniz/miniz_zip.c; do
  o=$O/obj/$(basename "$f" .c).o
  [ "$o" -nt "$f" ] || gcc -O2 -DPLUTOVG_BUILD_STATIC -Ilib/plutovg/include -Ilib/miniz -c "$f" -o "$o"
done
g++ -O2 -std=c++17 -Wall -DPLUTOVG_BUILD_STATIC -Ilib/plutovg/include -Ilib/miniz -o $O/core_test test/core_test.cpp source/core/*.cpp $O/obj/*.o -lm
g++ -O2 -std=c++17 -Wall -DPLUTOVG_BUILD_STATIC -Ilib/plutovg/include -Ilib/miniz -o $O/app_test test/app_test.cpp source/app.cpp source/core/*.cpp $O/obj/*.o -lm
