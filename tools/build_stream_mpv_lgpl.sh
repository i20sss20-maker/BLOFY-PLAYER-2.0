#!/usr/bin/env bash
# Build-only proof. Does not modify, package or sign the production APK.
set -euo pipefail
arch="${1:-arm64}"
case "$arch" in
  arm64) abi=arm64-v8a ;;
  armv7l) abi=armeabi-v7a ;;
  x86_64) abi=x86_64 ;;
  *) echo "Unsupported ABI" >&2; exit 2 ;;
esac
base="$(pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
out="$base/build/mpv-lgpl/$abi"
mkdir -p "$out"
pin=fdf74f6830c47dbaa8a22ac79726e8303f1db5af
git init -q "$work/upstream"
git -C "$work/upstream" remote add origin https://github.com/mpv-android/mpv-android.git
git -C "$work/upstream" fetch --depth=1 origin "$pin"
git -C "$work/upstream" checkout --detach FETCH_HEAD
test "$(git -C "$work/upstream" rev-parse HEAD)" = "$pin"
cd "$work/upstream/buildscripts"
# Fail rather than silently use the upstream GPL defaults when scripts drift.
python3 - <<'PY'
from pathlib import Path
patches = [
    ("scripts/ffmpeg.sh", "--enable-{gpl,version3}", "--enable-version3"),
    ("scripts/mpv.sh", "-Dlibmpv=true -Dcplayer=false", "-Dlibmpv=true -Dcplayer=false -Dgpl=false"),
]
for filename, old, new in patches:
    p = Path(filename)
    s = p.read_text()
    if s.count(old) != 1:
        raise SystemExit(f"Unexpected upstream configuration: {filename}")
    p.write_text(s.replace(old, new))
PY
git diff > "$out/build-options.patch"
if [[ -d "${ANDROID_HOME:-/nonexistent}" && ! -e sdk/android-sdk-linux ]]; then
  mkdir -p sdk
  ln -s "$ANDROID_HOME" sdk/android-sdk-linux
fi
IN_CI=1 ./include/download-sdk.sh
IN_CI=1 ./include/download-deps.sh
./buildall.sh --arch "$arch" mpv
# Verify configuration from compiled source trees, not AAR marketing or wrapper license.
grep -Fx '#define HAVE_GPL 0' "deps/mpv/_build_$arch/config.h"
grep -Fx '#define CONFIG_GPL 0' "deps/ffmpeg/_build_$arch/config.h"
grep -Fx '#define CONFIG_NONFREE 0' "deps/ffmpeg/_build_$arch/config.h"
source ./include/depinfo.sh
elf="$PWD/sdk/android-ndk-$v_ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
test -x "$elf"
mkdir -p "$out/lib"
for name in mpv avcodec avdevice avfilter avformat avutil swresample swscale; do
  cp -L "prefix/$arch/lib/lib$name.so" "$out/lib/"
done
for so in "$out"/lib/*.so; do
  "$elf" -h "$so" >/dev/null
  "$elf" -d "$so" >> "$out/dependencies.txt"
  if [[ "$abi" != armeabi-v7a ]]; then
    "$elf" -lW "$so" | python3 -c 'import sys; a=[int(l.split()[-1],0) for l in sys.stdin if l.split() and l.split()[0]=="LOAD"]; assert a and min(a)>=16384'
  fi
done
"$elf" -Ws "$out/lib/libmpv.so" | grep 'mpv_create' > "$out/mpv-symbols.txt"
"$elf" -Ws "$out/lib/libmpv.so" | grep 'mpv_initialize' >> "$out/mpv-symbols.txt"
{
  echo "upstream=$pin"
  echo "abi=$abi"
  echo "mpv_gpl=0"
  echo "ffmpeg_gpl=0"
  echo "ffmpeg_nonfree=0"
  echo "status=BUILD_ONLY_NOT_APPROVED_FOR_DISTRIBUTION"
  (cd "$out/lib" && sha256sum *.so)
} > "$out/build-report.txt"
# Retain sources and patch for compliance review. Do not expose binaries in public artifacts.
cd "$work"
tar --exclude=.git --exclude='_build*' --exclude='upstream/buildscripts/sdk' --exclude='upstream/buildscripts/prefix' -cJf "$out/corresponding-source.tar.xz" upstream
echo "MPV source build proof generated: $out"
