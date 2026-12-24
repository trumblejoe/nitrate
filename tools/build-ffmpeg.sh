#!/usr/bin/env bash
# Builds FFmpeg for Nitrate's software decoders (ffmpeg-decoder): LGPL 2.1+ only (no --enable-gpl,
# no non-free parts), only the decoders (and the one encoder) below, static libraries for armeabi-v7a and arm64-v8a, placed
# where ffmpeg-decoder/src/main/jni/CMakeLists.txt links them into libffmpegJNI.so.
#
#   tools/build-ffmpeg.sh [path to the Android NDK]
#
# The NDK defaults to $ANDROID_NDK_HOME, else the version ffmpeg-decoder asks for in the SDK.
set -euo pipefail

FFMPEG_BRANCH="release/6.0"
# What Nitrate decodes in software when the device can't: Dolby Digital (Plus), DTS (core of
# DTS-HD too), Dolby TrueHD (and MLP, its base), ALAC; and Opus with more than two channels, which
# some devices' own decoders play with the channels in the wrong order (the centre in the left front).
DECODERS=(ac3 eac3 dca mlp truehd alac opus)
# MPEG audio for devices without a decoder for it: MP2 above all (TV recordings), MP1 and MP3.
DECODERS+=(mp1 mp2 mp3)
# Video the device may have no decoder for, decoded in software up to 1080p: H.264 (10-bit
# "Hi10P" included), MPEG-2, MPEG-4 Part 2, VC-1; VP9 (FFmpeg's own) and AV1 (through dav1d,
# VideoLAN's BSD-2-Clause decoder: FFmpeg's own AV1 decoder only works with hardware).
DECODERS+=(h264 mpeg2video mpeg4 vc1 vp9 libdav1d)
# Encoders: Dolby Digital (AC-3, FFmpeg's own, LGPL; the patents have run out), so sound Nitrate
# processes (dialogue, night mode) can go to a soundbar or receiver as Dolby Digital again
# (dev.nitrate.ffmpeg.Ac3Encoder), where it applies its own surround and sound modes.
ENCODERS=(ac3)
DAV1D_VERSION="1.5.1"
API=24

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JNI="$ROOT/ffmpeg-decoder/src/main/jni"
NDK_VERSION="$(sed -n 's/.*ndkVersion = "\(.*\)".*/\1/p' "$ROOT/ffmpeg-decoder/build.gradle.kts")"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$(sed -n 's/^sdk.dir=//p' "$ROOT/local.properties" 2>/dev/null)}}"
NDK="${1:-${ANDROID_NDK_HOME:-$SDK/ndk/$NDK_VERSION}}"
HOST="$(uname -s | tr '[:upper:]' '[:lower:]')-x86_64"
TOOLS="$NDK/toolchains/llvm/prebuilt/$HOST/bin"
[[ -d "$TOOLS" ]] || { echo "No NDK toolchain at $TOOLS (install ndk;$NDK_VERSION)"; exit 1; }

if [[ ! -d "$JNI/ffmpeg/.git" ]]; then
    rm -rf "$JNI/ffmpeg"
    git clone --depth 1 --branch "$FFMPEG_BRANCH" https://git.ffmpeg.org/ffmpeg.git "$JNI/ffmpeg" \
        || git clone --depth 1 --branch "$FFMPEG_BRANCH" https://github.com/FFmpeg/FFmpeg.git "$JNI/ffmpeg"
fi
# Nitrate's own changes to FFmpeg (LGPL, like FFmpeg): threads for the VC-1 decoder, and
# NEON code for 10-bit H.264.
for patch in "$ROOT"/ffmpeg-decoder/patches/*.patch; do
    if git -C "$JNI/ffmpeg" apply --reverse --check "$patch" 2>/dev/null; then
        echo "Already applied: $(basename "$patch")"
    else
        git -C "$JNI/ffmpeg" apply "$patch" \
            || { echo "$(basename "$patch") doesn't apply: delete $JNI/ffmpeg for a fresh copy, or update the patch to $FFMPEG_BRANCH"; exit 1; }
    fi
done
# dav1d, built static for each ABI with the NDK's compiler, installed beside FFmpeg's libraries.
DAV1D_SRC="$JNI/dav1d-src"
if [[ ! -d "$DAV1D_SRC/.git" ]]; then
    rm -rf "${DAV1D_SRC:?}"
    git clone --depth 1 --branch "$DAV1D_VERSION" https://code.videolan.org/videolan/dav1d.git "$DAV1D_SRC" \
        || git clone --depth 1 --branch "$DAV1D_VERSION" https://github.com/videolan/dav1d.git "$DAV1D_SRC"
fi
build_dav1d() {
    local abi="$1" family="$2" cpu="$3" prefix="$4" cflags="${5:-}"
    local out="$JNI/ffmpeg/android-libs/dav1d/$abi" cross="$DAV1D_SRC/cross-$abi.txt"
    cat > "$cross" <<CROSS
[binaries]
c = '$TOOLS/${prefix}clang'
ar = '$TOOLS/llvm-ar'
strip = '$TOOLS/llvm-strip'
[built-in options]
c_args = [${cflags}]
[host_machine]
system = 'android'
cpu_family = '$family'
cpu = '$cpu'
endian = 'little'
CROSS
    rm -rf "${DAV1D_SRC:?}/build-$abi"
    meson setup "$DAV1D_SRC/build-$abi" "$DAV1D_SRC" --cross-file "$cross" --default-library=static --buildtype=release \
        -Denable_tools=false -Denable_tests=false -Denable_examples=false -Dbitdepths=8,16 --prefix="$out" --libdir=lib
    ninja -C "$DAV1D_SRC/build-$abi" install
}

cd "$JNI/ffmpeg"

OPTIONS=(
    --target-os=android --enable-static --disable-shared --disable-doc --disable-programs
    --disable-everything --disable-avdevice --disable-avformat --disable-postproc
    --disable-avfilter --disable-symver --enable-swresample --enable-swscale --disable-v4l2-m2m --disable-vulkan
    --extra-ldexeflags=-pie --enable-libdav1d --pkg-config="$(command -v pkg-config)" --pkg-config-flags=--static
)
for d in "${DECODERS[@]}"; do OPTIONS+=("--enable-decoder=$d"); done
for e in "${ENCODERS[@]}"; do OPTIONS+=("--enable-encoder=$e"); done

build() {
    local abi="$1" arch="$2" cpu="$3" prefix="$4"; shift 4
    # FFmpeg finds this ABI's dav1d through its pkg-config file.
    export PKG_CONFIG_LIBDIR="$JNI/ffmpeg/android-libs/dav1d/$abi/lib/pkgconfig"
    ./configure --libdir="android-libs/$abi" --arch="$arch" --cpu="$cpu" \
        --cross-prefix="$TOOLS/$prefix" --nm="$TOOLS/llvm-nm" --ar="$TOOLS/llvm-ar" \
        --ranlib="$TOOLS/llvm-ranlib" --strip="$TOOLS/llvm-strip" "${OPTIONS[@]}" "$@"
    # The licence this build ends up under, for the record (must say LGPL).
    grep -q 'FFMPEG_LICENSE "LGPL' config.h || { echo "FFmpeg configured outside the LGPL"; exit 1; }
    make -j"$(nproc 2>/dev/null || echo 4)"
    make install-libs
    make clean
    # Beside FFmpeg's, for CMakeLists.txt to link after libavcodec.
    cp "$JNI/ffmpeg/android-libs/dav1d/$abi/lib/libdav1d.a" "android-libs/$abi/"
}
build_dav1d armeabi-v7a arm armv7 "armv7a-linux-androideabi$API-" "'-march=armv7-a', '-mfloat-abi=softfp', '-mfpu=neon'"
build_dav1d arm64-v8a aarch64 armv8 "aarch64-linux-android$API-"
build armeabi-v7a arm armv7-a "armv7a-linux-androideabi$API-" --extra-cflags="-march=armv7-a -mfloat-abi=softfp" --extra-ldflags="-Wl,--fix-cortex-a8"
build arm64-v8a aarch64 armv8-a "aarch64-linux-android$API-"
echo "FFmpeg ($FFMPEG_BRANCH, LGPL, ${DECODERS[*]}; encoders ${ENCODERS[*]}) with dav1d $DAV1D_VERSION built into $JNI/ffmpeg/android-libs"
