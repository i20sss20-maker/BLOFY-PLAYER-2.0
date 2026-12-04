#!/usr/bin/env python3
"""Require real native decoder payloads in both TV ABIs, not just dependencies."""
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as apk:
    names=set(apk.namelist())
    for abi in ("armeabi-v7a","arm64-v8a"):
        prefix=f"lib/{abi}/"
        for lib in ("libffmpegJNI.so","libmpv.so","libvlc.so"):
            member=prefix+lib
            if member not in names or apk.getinfo(member).file_size<4096:
                raise SystemExit(f"Missing or empty native payload: {member}")
        print(f"Verified native FFmpeg, MPV and VLC payload for {abi}")
