#!/usr/bin/env bash
# HEVC-only software decoding. Static FFmpeg is hidden within the JNI module.
set -euo pipefail
export LC_ALL=C
native="$(realpath -m "${1:?path to the native sources is required}")"
output="$(realpath -m "${2:?path to app/src/main/jniLibs is required}")"
target="${3:-all}"
case "$target" in
  all) targets=(x86 arm64-v8a armeabi-v7a x86_64) ;;
  x86|x86_64|arm64-v8a|armeabi-v7a) targets=("$target") ;;
  *) echo 'Unsupported Android ABI' >&2; exit 2 ;;
esac
ndk="${ANDROID_NDK_ROOT:-${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}}"
if [[ ! -d "$ndk/toolchains/llvm" ]]; then
  ndk="$(find "${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Android NDK is required}}/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)"
fi
llvm="$(realpath "$ndk")/toolchains/llvm/prebuilt/linux-x86_64"
bin="$llvm/bin"
test -x "$bin/clang"
cat "$ndk/source.properties"
version=8.1.4
digest=8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac
work="$(realpath -m "${FFMPEG_WORK_DIR:-${RUNNER_TEMP:-${TMPDIR:-/tmp}}/blofy-av}")"
mkdir -p "$work"
cd "$work"
archive="ffmpeg-$version.tar.xz"
if [[ ! -f "$archive" ]]; then
  curl -fsSL --retry 3 --max-time 100 --proto '=https' --proto-redir '=https' \
    "https://ffmpeg.org/releases/$archive" -o "$archive.tmp"
  mv "$archive.tmp" "$archive"
fi
echo "$digest  $archive" | sha256sum -c -
ff="$work/ffmpeg-$version"
if [[ ! -d "$ff" ]]; then tar -xJf "$archive"; fi
test "$(cat "$ff/RELEASE")" = "$version"
cp "$ff/COPYING.LGPLv2.1" "$work/FFmpeg-LGPL-2.1.txt"
cp "$ff/LICENSE.md" "$work/FFmpeg-LICENSE.md"
jobs="${HEVC_JOBS:-$(nproc)}"
for abi in "${targets[@]}"; do
  cpu=()
  case "$abi" in
    x86) arch=x86; triple=i686-linux-android; cpu=(--cpu=i686 --disable-inline-asm --disable-x86asm --extra-cflags="-mssse3 -mfpmath=sse -mstackrealign");;
    x86_64) arch=x86_64; triple=x86_64-linux-android ;;
    armeabi-v7a) arch=arm; triple=armv7a-linux-androideabi; cpu=(--cpu=armv7-a --enable-neon) ;;
    arm64-v8a) arch=aarch64; triple=aarch64-linux-android ;;
  esac
  if [[ "$abi" == x86_64 ]]; then nasm -v; fi
  cc="$bin/${triple}26-clang"
  test -x "$cc"
  build="$work/$abi"
  mkdir -p "$build"
  cd "$build"
  printf 'Compiling FFmpeg %s HEVC for %s\n' "$version" "$abi"
  flags=(--arch="$arch" "${cpu[@]}" --target-os=android --enable-cross-compile
    --cc="$cc" --cxx="$cc++" --ld="$cc" --as="$cc" --ar="$bin/llvm-ar" --nm="$bin/llvm-nm"
    --ranlib="$bin/llvm-ranlib" --strip="$bin/llvm-strip" --sysroot="$llvm/sysroot"
    --disable-autodetect --disable-programs --disable-doc --disable-debug --disable-network
    --disable-avformat --disable-avdevice --disable-avfilter --disable-swscale --disable-swresample
    --disable-everything --disable-shared --enable-static --enable-pic --enable-pthreads
    --enable-decoder=hevc --extra-cflags="-fPIC -ffunction-sections -fdata-sections -fvisibility=hidden")
  key="$(printf '%s\n' "$digest" "${flags[@]}" "$(cat "$ndk/source.properties")" | sha256sum | cut -d' ' -f1)"
  if [[ ! -f .complete || "$(cat .complete)" != "$key" ]]; then
    if [[ -s ffbuild/config.mak ]]; then make distclean >/dev/null; fi
    "$ff/configure" "${flags[@]}" >configure.log || { tail -100 ffbuild/config.log; exit 1; }
    grep -Fx '#define CONFIG_HEVC_DECODER 1' config_components.h
    grep -Fx '#define CONFIG_NETWORK 0' config.h
    grep -Fx '#define HAVE_PTHREADS 1' config.h
    grep -Fx '#define CONFIG_GPL 0' config.h
    make -j"$jobs" libavcodec/libavcodec.a libavutil/libavutil.a >make.log || { tail -50 make.log; exit 1; }
    echo "$key" >.complete
  fi
  if [[ "${FFMPEG_ONLY:-0}" == 1 ]]; then continue; fi
  lib=libblofyhevc.so
  "$cc" -std=c11 -O3 -fPIC -fvisibility=hidden -fstack-protector-strong -D_FORTIFY_SOURCE=2 \
    -ffunction-sections -fdata-sections -Wall -Werror=implicit-function-declaration \
    -I"$build" -I"$ff" -shared -Wl,-soname,"$lib",-z,relro,-z,now,-z,noexecstack,-z,defs \
    -Wl,-z,max-page-size=16384,-z,common-page-size=16384,--gc-sections,--exclude-libs,ALL \
    "$native/blofyhevc.c" libavcodec/libavcodec.a libavutil/libavutil.a \
    -landroid -llog -lm -lz -latomic -o "$lib"
  "$bin/llvm-strip" --strip-unneeded "$lib"
  "$bin/llvm-readelf" -lW "$lib" | awk '/^  LOAD /{print; if ($NF != "0x4000" && $NF != "0x10000") bad=1; n++} END {exit (!n || bad)}'
  "$bin/llvm-nm" --dynamic --defined-only "$lib" | grep -E ' (Java_com_ipvio_stream_|JNI_OnLoad)'
  "$bin/llvm-readelf" -d "$lib" | grep -E 'NEEDED|SONAME'
  mkdir -p "$output/$abi"
  install -m644 "$lib" "$output/$abi/$lib"
  sha256sum "$output/$abi/$lib"
done
