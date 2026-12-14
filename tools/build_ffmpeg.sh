#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# LGPL FFmpeg for Phosphor. No --enable-gpl, no --enable-nonfree.
# Decoders: wmav1, wmav2, wmapro, wmalossless. Demuxer: asf only.
# NDK 28.2.13676358, 16 KB max page size, ABIs arm64-v8a, armeabi-v7a, x86_64.
#
# Usage:
#   FFMPEG_SRC=/path/to/ffmpeg NDK_PATH=/path/to/ndk tools/build_ffmpeg.sh [abi|host|all]
#
# Upstream is FFmpeg release/6.0 commit
# 573f2b81ebd97da81def2ba762e81b0328547004
# (https://github.com/FFmpeg/FFmpeg). tools/fetch_native_sources.sh clones
# that commit and applies tools/ffmpeg-tx-cap.patch (FFT sizes above 65536
# removed). A fresh upstream checkout needs that patch before configure.
set -euo pipefail

FFMPEG_SRC="${FFMPEG_SRC:-/tmp/ffmpeg-build/ffmpeg}"
NDK_PATH="${NDK_PATH:-/home/ubuntu/android-sdk/ndk/28.2.13676358}"
HOST_PLATFORM="${HOST_PLATFORM:-linux-x86_64}"
API="${ANDROID_API:-26}"
PREFIX_ROOT="${PREFIX_ROOT:-/tmp/ffmpeg-build/prefix}"
JOBS="${JOBS:-$(nproc)}"

if [[ ! -x "${FFMPEG_SRC}/configure" ]]; then
    echo "FFMPEG_SRC does not contain configure: ${FFMPEG_SRC}" >&2
    exit 1
fi

TOOLCHAIN="${NDK_PATH}/toolchains/llvm/prebuilt/${HOST_PLATFORM}/bin"
if [[ ! -d "${TOOLCHAIN}" ]]; then
    echo "NDK toolchain missing: ${TOOLCHAIN}" >&2
    exit 1
fi

# One argument list, quoted, so the comma in -Wl,-z,max-page-size is preserved.
COMMON=(
    --enable-pic
    --enable-static
    --disable-shared
    --disable-doc
    --disable-programs
    --disable-avdevice
    --disable-swscale
    --disable-postproc
    --disable-avfilter
    --disable-network
    --disable-symver
    --disable-vulkan
    --disable-hwaccels
    --disable-libxcb
    --disable-v4l2-m2m
    --disable-cuda-llvm
    --disable-xlib
    --disable-libdrm
    --disable-asm
    --disable-debug
    --disable-gpl
    --disable-nonfree
    --disable-zlib
    --disable-bzlib
    --disable-lzma
    --disable-iconv
    --disable-everything
    --enable-small
    --enable-swresample
    --enable-avcodec
    --enable-avformat
    --enable-avutil
    --enable-decoder=wmav1
    --enable-decoder=wmav2
    --enable-decoder=wmapro
    --enable-decoder=wmalossless
    --enable-demuxer=asf
)

build_android() {
    local abi="$1" arch="$2" cpu="$3" triple="$4" extra_cflags="$5" extra_ldflags="$6"
    local dir="${PREFIX_ROOT}/../build-${abi}"
    local prefix="${PREFIX_ROOT}/${abi}"
    rm -rf "${dir}"
    mkdir -p "${dir}"
    (
        cd "${dir}"
        "${FFMPEG_SRC}/configure" \
            --prefix="${prefix}" \
            --libdir="${prefix}/lib" \
            --target-os=android \
            --enable-cross-compile \
            --arch="${arch}" \
            --cpu="${cpu}" \
            --cc="${TOOLCHAIN}/${triple}${API}-clang" \
            --cxx="${TOOLCHAIN}/${triple}${API}-clang++" \
            --nm="${TOOLCHAIN}/llvm-nm" \
            --ar="${TOOLCHAIN}/llvm-ar" \
            --ranlib="${TOOLCHAIN}/llvm-ranlib" \
            --strip="${TOOLCHAIN}/llvm-strip" \
            --extra-cflags="-fPIC -O2 ${extra_cflags}" \
            --extra-ldflags="-Wl,-z,max-page-size=16384 ${extra_ldflags}" \
            "${COMMON[@]}"
        make -j"${JOBS}"
        make install
    )
    echo "built ${abi} -> ${prefix}/lib"
}

build_host() {
    local dir="${PREFIX_ROOT}/../build-host"
    local prefix="${PREFIX_ROOT}/host"
    rm -rf "${dir}"
    mkdir -p "${dir}"
    (
        cd "${dir}"
        "${FFMPEG_SRC}/configure" \
            --prefix="${prefix}" \
            --libdir="${prefix}/lib" \
            --extra-cflags="-fPIC -O2" \
            "${COMMON[@]}"
        make -j"${JOBS}"
        make install
    )
    echo "built host -> ${prefix}/lib"
}

target="${1:-all}"
case "${target}" in
    host) build_host ;;
    arm64-v8a) build_android arm64-v8a aarch64 armv8-a aarch64-linux-android "" "" ;;
    armeabi-v7a) build_android armeabi-v7a arm armv7-a armv7a-linux-androideabi "-march=armv7-a -mfloat-abi=softfp" "-Wl,--fix-cortex-a8" ;;
    x86_64) build_android x86_64 x86_64 x86-64 x86_64-linux-android "" "" ;;
    all)
        build_host
        build_android arm64-v8a aarch64 armv8-a aarch64-linux-android "" ""
        build_android armeabi-v7a arm armv7-a armv7a-linux-androideabi "-march=armv7-a -mfloat-abi=softfp" "-Wl,--fix-cortex-a8"
        build_android x86_64 x86_64 x86-64 x86_64-linux-android "" ""
        ;;
    *)
        echo "unknown target ${target}" >&2
        exit 1
        ;;
esac
