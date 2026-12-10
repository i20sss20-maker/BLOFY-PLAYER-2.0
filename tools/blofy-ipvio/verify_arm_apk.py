"""Read-only APK native library verification. No device credentials or signing keys."""
import sys
from pathlib import Path
from zipfile import ZipFile
import struct

def inspect(apk):
    expected = {"armeabi-v7a": (1, 40), "arm64-v8a": (2, 183), "x86": (1, 3), "x86_64": (2, 62)}
    libs = {}
    failures = []
    with ZipFile(apk) as z:
        print("APK_BYTES="+str(apk.stat().st_size))
        profile="assets/dexopt/baseline.prof"
        print("BASELINE_PROFILE_PACKAGED="+("YES" if profile in z.namelist() and z.getinfo(profile).file_size>0 else "NO"))
        print("DEX_FILES="+str(sum(1 for n in z.namelist() if n.startswith("classes") and n.endswith(".dex") and "/" not in n)))
        for name in z.namelist():
            parts = name.split("/")
            if len(parts) != 3 or parts[0] != "lib" or not name.endswith(".so"):
                continue
            abi, filename = parts[1:]
            with z.open(name) as f:
                h = f.read(20)
            if len(h) < 20 or h[:4] != b"\x7fELF" or h[5] not in (1, 2):
                failures.append("INVALID_ELF:" + name)
                continue
            machine = struct.unpack("<H" if h[5] == 1 else ">H", h[18:20])[0]
            if abi in expected and (h[4], machine) != expected[abi]:
                failures.append("ABI_MISMATCH:" + name)
            libs.setdefault(abi, set()).add(filename.lower())
    print("APK=" + apk.name)
    for abi, names in sorted(libs.items()):
        print(abi + ": " + ", ".join(sorted(names)))
    for abi in ("armeabi-v7a", "arm64-v8a"):
        names = libs.get(abi, set())
        if not any("ffmpeg" in n for n in names):
            failures.append("FFMPEG_MISSING:" + abi)
        if not any("vlc" in n for n in names):
            failures.append("VLC_MISSING:" + abi)
    for f in failures:
        print(f)
    print("ARM_NATIVE_PACKAGING=" + ("FAIL" if failures else "PASS"))
    return not failures

if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: verify_arm_apk.py <apk>")
    raise SystemExit(0 if inspect(Path(sys.argv[1])) else 1)
