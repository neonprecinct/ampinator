#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Rebuild the browser projectM used by web/app.
# projectM 4.1.4 (the same tag the Android player links), LGPL-2.1-or-later.
# https://github.com/projectM-visualizer/projectm/releases/tag/v4.1.4
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
SRC=${PROJECTM_SRC:-"$HOME/src/projectm"}
PREFIX=${PROJECTM_PREFIX:-/tmp/pm-install}
OUT="$ROOT/web/app/public/projectm"
if [ ! -d "$SRC/.git" ]; then
  git clone --depth 1 --branch v4.1.4 https://github.com/projectM-visualizer/projectm.git "$SRC"
fi
if [ ! -f "$SRC/vendor/projectm-eval/CMakeLists.txt" ]; then
  git clone https://github.com/projectM-visualizer/projectm-eval.git "$SRC/vendor/projectm-eval"
  git -C "$SRC/vendor/projectm-eval" checkout ee180a2473c12856fd25dc754bafdab7e843cc7a
fi
# shellcheck disable=SC1091
. "${EMSDK:-$HOME/emsdk}/emsdk_env.sh"
BUILD=${PROJECTM_BUILD:-/tmp/pm-build}
rm -rf "$BUILD"
emcmake cmake -S "$SRC" -B "$BUILD" \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DENABLE_SYSTEM_PROJECTM_EVAL=OFF \
  -DENABLE_SYSTEM_GLM=OFF \
  -DENABLE_PLAYLIST=OFF \
  -DENABLE_SDL_UI=OFF \
  -DBUILD_TESTING=OFF \
  -DBUILD_DOCS=OFF \
  -DCMAKE_CXX_STANDARD=17
cmake --build "$BUILD" -j"$(nproc)"
cmake --install "$BUILD"
mkdir -p "$OUT" "$ROOT/web/app/src/generated"
emcc "$ROOT/web/app/native/pm_wrap.cpp" \
  -DPROJECTM_STATIC_DEFINE \
  -I"$PREFIX/include" \
  -L"$PREFIX/lib" \
  -lprojectM-4 \
  -O2 \
  -sUSE_SDL=2 \
  -sMIN_WEBGL_VERSION=2 \
  -sMAX_WEBGL_VERSION=2 \
  -sFULL_ES2=1 \
  -sFULL_ES3=1 \
  -sALLOW_MEMORY_GROWTH=1 \
  -sINITIAL_MEMORY=64MB \
  -sNO_DISABLE_EXCEPTION_CATCHING \
  -sMODULARIZE=1 \
  -sEXPORT_ES6=1 \
  -sEXPORT_NAME=createProjectM \
  -sENVIRONMENT=web \
  -sEXPORTED_RUNTIME_METHODS=cwrap,ccall \
  -sEXPORTED_FUNCTIONS=_pm_init,_pm_load,_pm_pcm,_pm_render,_malloc,_free,_main \
  -o "$ROOT/web/app/src/generated/projectm.js"
mv "$ROOT/web/app/src/generated/projectm.wasm" "$OUT/projectm.wasm"
echo "wrote $ROOT/web/app/src/generated/projectm.js and $OUT/projectm.wasm"
