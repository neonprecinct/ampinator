#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Rebuild projectM 4.1.4 as shared libraries with 16 KB page alignment.
# tools/fetch_native_sources.sh checks out tag v4.1.4, commit
# d0caed9554ef8870cd76be3f6014b4b058bd14d2
# (https://github.com/projectM-visualizer/projectm), with vendor/projectm-eval
# at ee180a2473c12856fd25dc754bafdab7e843cc7a, and applies
# tools/projectm-phosphor-shader-failure.patch.
# Needs: CMake, Ninja, Bison >= 3.8, Flex >= 2.6, Android NDK 28.2.13676358.
set -euo pipefail
NDK="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/android-sdk}/ndk/28.2.13676358}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="${PROJECTM_SRC:-$ROOT/third_party/projectm}"
if [[ ! -f "$SRC/CMakeLists.txt" ]]; then
  echo "projectM sources not found at $SRC" >&2
  echo "Run tools/fetch_native_sources.sh or set PROJECTM_SRC." >&2
  exit 1
fi
OUT="${1:-$ROOT/app/src/main/jniLibs}"
for ABI in arm64-v8a armeabi-v7a x86_64; do
  BUILD="$(mktemp -d)"
  cmake -S "$SRC" -B "$BUILD" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" \
    -DANDROID_PLATFORM=android-26 \
    -DANDROID_STL=c++_shared \
    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
    -DANDROID_CPP_FEATURES="rtti exceptions" \
    -DCMAKE_BUILD_TYPE=Release \
    -DENABLE_SDL_UI=OFF \
    -DENABLE_SYSTEM_GLM=OFF \
    -DENABLE_SYSTEM_PROJECTM_EVAL=OFF \
    -DBUILD_TESTING=OFF \
    -DBUILD_DOCS=OFF \
    -DENABLE_PLAYLIST=ON \
    -DBUILD_SHARED_LIBS=ON \
    -DENABLE_INSTALL=OFF \
    -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" \
    -DCMAKE_MODULE_LINKER_FLAGS="-Wl,-z,max-page-size=16384"
  ninja -C "$BUILD"
  mkdir -p "$OUT/$ABI"
  find "$BUILD" \( -name 'libprojectM-4.so' -o -name 'libprojectM-4-playlist.so' \) -print0 |
    while IFS= read -r -d '' so; do cp -a "$so" "$OUT/$ABI/"; done
  case "$ABI" in
    arm64-v8a) TRIPLE=aarch64-linux-android ;;
    armeabi-v7a) TRIPLE=arm-linux-androideabi ;;
    x86_64) TRIPLE=x86_64-linux-android ;;
  esac
  cp -a "$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/$TRIPLE/libc++_shared.so" "$OUT/$ABI/"
  rm -rf "$BUILD"
  echo "built $ABI"
done
# Hidden visibility is the projectM default. The JNI hook has to stay exported.
# pipefail is off so nm's SIGPIPE, when grep stops early, is not a failure.
set +o pipefail
nm -D "$OUT/arm64-v8a/libprojectM-4.so" | grep -q ' projectm_take_shader_failure$'
nm -D "$OUT/x86_64/libprojectM-4.so" | grep -q ' projectm_take_shader_failure$'
set -o pipefail
