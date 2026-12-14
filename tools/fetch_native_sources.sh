#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Clone the exact upstream commits the shipped native libraries were built
# from, and apply Phosphor's patches. Does not compile or replace the
# libraries already in app/src/main/jniLibs.
#
#   tools/fetch_native_sources.sh
#   FFMPEG_SRC="$PWD/third_party/FFmpeg" tools/build_ffmpeg.sh
#   tools/link_ffmpeg_jni.sh
#   tools/build_projectm.sh
#
# FFmpeg:  release/6.0  573f2b81ebd97da81def2ba762e81b0328547004
#          https://github.com/FFmpeg/FFmpeg
# projectM: v4.1.4      d0caed9554ef8870cd76be3f6014b4b058bd14d2
#          https://github.com/projectM-visualizer/projectm
# projectm-eval (vendored by that tag): ee180a2473c12856fd25dc754bafdab7e843cc7a
#          https://github.com/projectM-visualizer/projectm-eval
set -eu

ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
DEST=${1:-"$ROOT/third_party"}
FFMPEG_URL=https://github.com/FFmpeg/FFmpeg.git
FFMPEG_COMMIT=573f2b81ebd97da81def2ba762e81b0328547004
PROJECTM_URL=https://github.com/projectM-visualizer/projectm.git
PROJECTM_COMMIT=d0caed9554ef8870cd76be3f6014b4b058bd14d2
EVAL_COMMIT=ee180a2473c12856fd25dc754bafdab7e843cc7a

apply_patch() {
    tree=$1
    patch=$2
    if git -C "$tree" apply --check "$patch" 2>/dev/null; then
        git -C "$tree" apply "$patch"
        echo "applied $(basename "$patch")"
    elif git -C "$tree" apply --reverse --check "$patch" 2>/dev/null; then
        echo "already applied $(basename "$patch")"
    else
        echo "patch does not apply: $patch" >&2
        exit 1
    fi
}

mkdir -p "$DEST"

if [ ! -d "$DEST/FFmpeg/.git" ]; then
    git clone "$FFMPEG_URL" "$DEST/FFmpeg"
fi
git -C "$DEST/FFmpeg" fetch origin "$FFMPEG_COMMIT"
git -C "$DEST/FFmpeg" checkout --force "$FFMPEG_COMMIT"
apply_patch "$DEST/FFmpeg" "$ROOT/tools/ffmpeg-tx-cap.patch"

if [ ! -d "$DEST/projectm/.git" ]; then
    git clone "$PROJECTM_URL" "$DEST/projectm"
fi
git -C "$DEST/projectm" fetch origin "$PROJECTM_COMMIT"
git -C "$DEST/projectm" checkout --force "$PROJECTM_COMMIT"
if [ -f "$DEST/projectm/.gitmodules" ]; then
    git -C "$DEST/projectm" submodule update --init --recursive
fi
apply_patch "$DEST/projectm" "$ROOT/tools/projectm-phosphor-shader-failure.patch"

if [ -e "$DEST/projectm/vendor/projectm-eval/.git" ] || [ -f "$DEST/projectm/vendor/projectm-eval/.git" ]; then
    eval_rev=$(git -C "$DEST/projectm/vendor/projectm-eval" rev-parse HEAD)
    if [ "$eval_rev" != "$EVAL_COMMIT" ]; then
        echo "projectm-eval is $eval_rev, expected $EVAL_COMMIT" >&2
        exit 1
    fi
    echo "projectm-eval $eval_rev"
else
    echo "projectm-eval checkout not found under vendor/. The v4.1.4 tag vendors $EVAL_COMMIT." >&2
    echo "Confirm vendor/projectm-eval before building." >&2
    exit 1
fi

echo "FFmpeg:   $DEST/FFmpeg at $FFMPEG_COMMIT"
echo "projectM: $DEST/projectm at $PROJECTM_COMMIT"
echo "Build with:"
echo "  FFMPEG_SRC=$DEST/FFmpeg tools/build_ffmpeg.sh"
echo "  tools/link_ffmpeg_jni.sh"
echo "  PROJECTM_SRC=$DEST/projectm tools/build_projectm.sh"
