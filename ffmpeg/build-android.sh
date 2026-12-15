#!/usr/bin/env bash
# Builds the FFmpeg libraries that libndi loads at runtime to decode NDI HX, with
# Android's MediaCodec doing the decoding instead of FFmpeg's own decoders:
#   app/ffmpeg-libs/<abi>/libavutil-ndi.so   (SONAME libavutil-ndi.so.59)
#   app/ffmpeg-libs/<abi>/libavcodec-ndi.so  (SONAME libavcodec-ndi.so.61)
#
# libndi looks the video decoder up by codec id (H.264, HEVC) and the audio decoder by
# the name "aac". The build contains no software decoder, only FFmpeg's MediaCodec
# wrappers. mediacodec-aac.patch gives the AAC wrapper that plain name, and reads the
# sample rate and channels from the AudioSpecificConfig, which is all libndi passes.
# Some HX cameras send their full stream with extradata of only zero bytes (SPS/PPS come
# in band); zero-extradata.patch drops it, else every packet is taken for avcC and fails.
#
# libndi opens the libraries by their versioned SONAME. An APK only carries files that
# end in ".so", so the app loads them by file name before libndi, and the dynamic
# linker then matches libndi's dlopen() against the SONAME of the loaded library.
#
# Usage: ffmpeg/build-android.sh <ffmpeg-7.1.x.tar.xz>
# Environment: ANDROID_NDK (required), ABIS (default: all four), JOBS (default: 8)
#
# FFmpeg is built under the LGPL v2.1 or later (no --enable-gpl, no --enable-nonfree).
set -euo pipefail

TARBALL=${1:?usage: $0 <ffmpeg-7.1.x.tar.xz>}
NDK=${ANDROID_NDK:?set ANDROID_NDK to the NDK directory}
ABIS=${ABIS:-"arm64-v8a armeabi-v7a x86 x86_64"}
JOBS=${JOBS:-8}
API=25 # the app's minSdk

REPO=$(cd "$(dirname "$0")/.." && pwd)
WORK=$REPO/ffmpeg/build
OUT=$REPO/app/ffmpeg-libs
HOST=$(uname -s | tr '[:upper:]' '[:lower:]')-x86_64
BIN=$NDK/toolchains/llvm/prebuilt/$HOST/bin

for ABI in $ABIS; do
    EXTRA=()
    case $ABI in
        arm64-v8a)   ARCH=aarch64; TRIPLE=aarch64-linux-android ;;
        armeabi-v7a) ARCH=arm;     TRIPLE=armv7a-linux-androideabi; EXTRA=(--cpu=armv7-a) ;;
        x86)         ARCH=x86;     TRIPLE=i686-linux-android;      EXTRA=(--disable-asm) ;;
        x86_64)      ARCH=x86_64;  TRIPLE=x86_64-linux-android;    EXTRA=(--disable-x86asm) ;;
        *) echo "unknown ABI $ABI" >&2; exit 1 ;;
    esac

    echo "=== $ABI"
    SRC=$WORK/$ABI
    rm -rf "$SRC" && mkdir -p "$SRC"
    tar -xf "$TARBALL" -C "$SRC" --strip-components=1
    patch -d "$SRC" -p1 < "$REPO/ffmpeg/mediacodec-aac.patch"
    patch -d "$SRC" -p1 < "$REPO/ffmpeg/zero-extradata.patch"
    (
        cd "$SRC"
        ./configure \
            --target-os=android --arch="$ARCH" --enable-cross-compile \
            --cc="$BIN/clang --target=$TRIPLE$API" \
            --cxx="$BIN/clang++ --target=$TRIPLE$API" \
            --ar="$BIN/llvm-ar" --nm="$BIN/llvm-nm" --ranlib="$BIN/llvm-ranlib" --strip="$BIN/llvm-strip" \
            --build-suffix=-ndi \
            --enable-shared --disable-static --enable-pic \
            --disable-autodetect --enable-pthreads --enable-jni --enable-mediacodec \
            --disable-programs --disable-doc --disable-network \
            --disable-avdevice --disable-avformat --disable-avfilter \
            --disable-swscale --disable-swresample --disable-postproc \
            --disable-everything \
            --enable-decoder=h264_mediacodec,hevc_mediacodec,aac_mediacodec \
            --extra-ldflags="-Wl,-z,max-page-size=16384" \
            ${EXTRA[@]+"${EXTRA[@]}"} > configure.log || { tail -20 ffbuild/config.log; exit 1; }
        grep -E '^License:' configure.log
        # configure's Android target drops the major version from the SONAME, libndi asks for it
        sed -i.orig 's/-soname,$(SLIBNAME) /-soname,$(SLIBNAME_WITH_MAJOR) /' ffbuild/config.mak
        grep -q 'soname,$(SLIBNAME_WITH_MAJOR)' ffbuild/config.mak
        make -j"$JOBS" > make.log
    )

    mkdir -p "$OUT/$ABI"
    for LIB in avutil avcodec; do
        "$BIN/llvm-strip" --strip-unneeded -o "$OUT/$ABI/lib$LIB-ndi.so" "$SRC/lib$LIB/lib$LIB-ndi.so"
    done
    "$BIN/llvm-readelf" -d "$OUT/$ABI/libavutil-ndi.so" "$OUT/$ABI/libavcodec-ndi.so" | grep -E 'SONAME|NEEDED'
done
