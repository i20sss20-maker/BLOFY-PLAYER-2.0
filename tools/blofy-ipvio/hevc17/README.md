# BLOFY HEVC decoder build

Rebuild on x86-64 Linux with Clang from the Android NDK, GNU Make, a host C compiler, Perl, NASM 2.16 or later for x86-64, curl, tar and xz. The target API level is 26. The cross-compiler uses each ABI's NDK driver and the output is one JNI shared library per ABI. No prebuilt FFmpeg binaries are used.

```bash
export ANDROID_NDK_ROOT="$ANDROID_HOME/ndk/27.3.13750724"
export FFMPEG_WORK_DIR="$(mktemp -d)"
h=tools/blofy-ipvio/hevc17
bash "$h/build/build.sh" "$h/native" ipvio/app/src/main/jniLibs all
```

Use a private, fresh working directory. Supply `x86`, `x86_64`, `arm64-v8a` or `armeabi-v7a` as the last argument for a single ABI. For an offline build, place the pinned source archive under `$FFMPEG_WORK_DIR/ffmpeg-8.1.4.tar.xz` before running the script. It always checks the archive digest. With `FFMPEG_ONLY=1` it stops after building the static libraries. The build script can reuse these static libraries in the same directory for a subsequent JNI relink.

## Sources and attribution

BLOFY uses the HEVC decoder in [FFmpeg 8.1.4](https://ffmpeg.org/), copyright the FFmpeg developers and contributors. This configuration uses libavcodec and libavutil under LGPL version 2.1 or later. It enables no optional GPL or nonfree FFmpeg components. Network support, the command-line applications, container handling and unused codecs are disabled. The original FFmpeg source files are unchanged. FFmpeg symbols have local visibility so they remain independent of the separate audio decoder. The combined module uses the application's GPL-compatible terms.

- [Exact FFmpeg source](https://ffmpeg.org/releases/ffmpeg-8.1.4.tar.xz)
- SHA-256 `8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac`
- [Release signature](https://ffmpeg.org/releases/ffmpeg-8.1.4.tar.xz.asc)
- [Upstream public key](https://ffmpeg.org/ffmpeg-devel.asc) with fingerprint `FCF9 86EA 15E6 E293 A564 4F10 B432 2F04 D676 58D8`

Keep the exact FFmpeg source archive, the unmodified license texts produced by the build, the application and JNI sources, and the build scripts with the corresponding source package for any distribution. This lets recipients rebuild and relink the native component. Rebuild from a clean working directory when changing upstream sources.
