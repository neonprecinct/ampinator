#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Link libffmpegJNI.so against the static LGPL FFmpeg libs from tools/build_ffmpeg.sh.
set -euo pipefail

NDK_PATH="${NDK_PATH:-/home/ubuntu/android-sdk/ndk/28.2.13676358}"
PREFIX_ROOT="${PREFIX_ROOT:-/tmp/ffmpeg-build/prefix}"
SRC="${SRC:-/workspace/app/src/main/cpp/ffmpeg}"
OUT="${OUT:-/workspace/app/src/main/jniLibs}"
TC="${NDK_PATH}/toolchains/llvm/prebuilt/linux-x86_64/bin"
API=26

link_one() {
    local abi="$1" triple="$2" extra="$3"
    local dest="${OUT}/${abi}"
    mkdir -p "${dest}"
    "${TC}/${triple}${API}-clang++" -shared -fPIC -O2 -std=c++17 \
        -I"${PREFIX_ROOT}/${abi}/include" \
        -Wl,-z,max-page-size=16384 \
        -Wl,-soname,libffmpegJNI.so \
        ${extra} \
        "${SRC}/ffmpeg_jni.cc" "${SRC}/ffmpeg_asf.cc" "${SRC}/ffmpeg_asf_jni.cc" \
        -L"${PREFIX_ROOT}/${abi}/lib" \
        -Wl,--whole-archive -lavformat -lavcodec -lswresample -lavutil -Wl,--no-whole-archive \
        -lm -llog -landroid \
        -o "${dest}/libffmpegJNI.so"
    "${TC}/llvm-strip" --strip-unneeded "${dest}/libffmpegJNI.so"
    echo "linked ${dest}/libffmpegJNI.so"
}

link_one arm64-v8a aarch64-linux-android "-Wl,-Bsymbolic"
link_one armeabi-v7a armv7a-linux-androideabi "-latomic"
link_one x86_64 x86_64-linux-android ""
