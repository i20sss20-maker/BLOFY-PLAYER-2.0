# BLOFY V60 media and device acceptance

This gate applies to 60.0.11 and subsequent candidates. A successful Gradle run, APK signature or native library inspection is not evidence that video plays on a device.

## Device matrix

| Device | Coverage |
|---|---|
| Android 8/9 physical ARM32 | Install, live, VOD, remote or touch, audio, preview, safe bounds |
| Xiaomi TV Box S 2nd Gen, Android TV 12, 2 GB | Cold launch, rapid D-pad movement, live/VOD, previews, memory and decoder handoff |
| ARM64 Google TV / Android TV | 720p, 1080p, compatible 4K, audio and subtitle selection |
| Fire TV | TV navigation, decoder and safe bounds |
| Android phone / tablet | Touch, landscape and supported portrait, cutout and navigation insets |
| AOSP TV x86_64 emulator | Layout and app lifecycle smoke check; not evidence of physical hardware decoder compatibility |

## Controlled trial
- Use a permitted external Xtream account, permitted M3U, and a BLOFY test subscription separately.
- On each physical device test a supported H.264/AAC TS live channel, HLS live if offered, MP4 VOD, MKV VOD with supported audio and one series episode. HEVC, AC3/EAC3, DTS, 4K and 8K are capability-dependent.
- Close other clients and use one active playback source at a time. Do not disable authorization, TLS checks, or critical memory protection.
- Record 10 cold and 10 warm opens for each representative case, the first visible video frame, audio, and any recovery or error. Report median/p95 separately by device, format and engine. A VLC playing event is not a visible first frame.
- Aim for zero startup recoveries on known-good supported sources. Compare same source and network against the baseline; do not guarantee a fixed startup time for arbitrary providers.
- Test 30 consecutive directional inputs, held Up/Down, category changes, Back and left/right in Arabic and English. Verify no lost focus, clipping or visible stalls. Capture gfxinfo and memory after the trial.
- Verify live preview first frame and sound (when enabled), then full playback without an overlapping connection. Verify official cinematic trailer with sound where a valid authorized trailer exists.
- Test no cut-off actionable UI on 16:9 TV, short landscape and mobile with system bars. Keep full-screen video geometry independent of browsing safe area.
- Run scripts/BLOFY-PERFORMANCE-READONLY.ps1 on the authorized test device and retain the filtered report. Never publish credentials or raw URLs.

## Release gate
Pass only with device evidence for the claimed matrix, original package and signer, no unexpected account/library migration, and compliant corresponding source/license distribution. Otherwise label the unverified cases clearly. No customer release or update-feed change from this checklist.
