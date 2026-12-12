# BLOFY STREAM STABILITY ULTIMATE — Phase 01 evidence gate
Date: 2026-12-12. Isolated development only. No production, signing or publication.
Base: b65ec6895e492e5bfc772831cc97b9bed42be1b8 (dev/blofy-consolidated-repair).
Upstream: Emrodev/IPVIO-Stream 70ff690b26bbd95a46053cb278cafcf5eee2efc9.
Package: tv.blofy.player.v2.stream. Candidate: 59.0.14-OWNER-QA (2000157).
Preserve existing user data, package, original signing certificate, activation, host, account/profile isolation, all existing players, artwork, metadata, features and legal notices. No Railway, TimeShift, purchases, new external telemetry, or production change.

## Verified baseline
- Recursive repository inventory: 1,299 entries, not a complete review of the generated upstream source.
- Source run 48958195084 failed during Gradle plugin resolution: org.jetbrains.kotlin.plugin.compose 2.2.10. Unit tests and benchmark compile in that run failed before meaningful compilation; lint skipped. Patch application and pairing contract passed. Failed-job rerun requested; result pending.
- Owner candidate run 48958195144 succeeded, including unit tests and unsigned original-package build. Artifact 16609888254 is unsigned; corresponding source artifact 16610450009. This is not release approval.
- Existing source includes database paging, bounded series cache, frame/memory metrics, prior process exit diagnostics and player analytics. Do not duplicate them blindly.
- Actual user reports: crash entering live three times; large playlist hangs/crashes more than small playlist; reopens with library reload; external Xtream/M3U issues; posters lack ratings; cast layout and production-facts focus unreachable; intermittent remote navigation, category filtering, previews and playback. No crash stack or device PSS yet proves root cause.
- Phase 01: IN PROGRESS. Require actual device exit reasons, memory and frame data, exact installed version/signature, logs and source/CI verification before closing. Phase 02 onward: NOT VERIFIED.

## Ordered working gates (reconstructed from available previous notes; exact original phase headings not recovered)
1. Baseline and crash/ANR evidence: reproducible steps, build identity, device data.
2. Anti-freeze: main-thread IO/CPU audit, cancellation, frame timing.
3. Memory guard: managed/native/graphics budgets, pressure handling, no OOM masking.
4. Live TV entry: category/channel paging, player lifecycle, distinguish screen crash from stream error.
5. Persistent library: durable per-account database snapshots; atomic publication.
6. Subscription restore: code/Xtream/M3U, account isolation, upgrade without loss.
7. Startup: local-first launch, no blocking network, measure TTID/TTFD.
8. Large packages: streaming parse, indexed batching, complete counts, no silent cap.
9. Smart sync/cache: recover from interruption, preserve last valid snapshot, retry bounded.
10. Search/index: background indexed query and cancellation; correct counts and sorting.
11. Network recovery: backoff, timeout, redirects, distinguish provider errors.
12. Player recovery: keep engines, bounded retries and one active decoder.
13. Black-screen diagnostics: first frame, audio-only distinction, lifecycle and errors.
14. Decoder/device capabilities: preserve 4K/8K where supported; honest unsupported result.
15. Background work: stop optional preload while playing or under pressure; lifecycle ownership.
16. Metadata/ratings: cached poster badges, bounded enrichment, complete details and cast.
17. UI/remote: existing design, Arabic/English, facts, category scrolling and physical focus.
18. Device compatibility: low-RAM TV, emulator, Android 9+ where supported, ARM/x86 verification.
19. Regression/soak: real device, long session, cold/warm startups, offline restore, playback and repeated navigation.
20. Release gate: actual evidence for each phase; verify original certificate and in-place update, no publishing without approval.

## Acceptance policy
No PASS for an unexecuted test. Source build is not runtime evidence. Require actual low-RAM TV and large/ small playlist tests, no crashes/ANRs during repeated navigation, live sessions and VOD, no data loss, no unauthorized profile content, no secret-bearing logs. Measure startup/jank and PSS/RSS against baseline; thresholds are device-specific. Do not install an unsigned or differently signed package.

## Technical references
- https://developer.android.com/training/tv/playback/memory
- https://developer.android.com/topic/performance/issues/anr
- https://developer.android.com/topic/architecture/data-layer/offline-first
- https://developer.android.com/media/media3/exoplayer/live-streaming
- https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview
- https://netflixtechblog.com/bringing-rich-experiences-to-memory-constrained-tv-devices-6de771eabb16
- https://netflixtechblog.com/fixing-performance-regressions-before-they-happen-eab2602b86fe

## Device evidence received 2026-12-12T09:48:16Z
- Installed 59.0.14-OWNER-QA, versionCode 2000157, minSdk 26, targetSdk 37, AOSP TV x86 Android 16 / SDK 36, 2,020,256 KiB total RAM.
- Historical exits (21 records): 11 ANR (reason 6), 5 LOW_MEMORY (reason 3), 3 SIGNALED (reason 5: status 6 twice and 9 once), 1 EXIT_SELF, 1 PACKAGE_UPDATED. No timestamps per record in supplied output; cannot tie all entries to this APK version or the live screen. Empty crash buffer is not evidence of no crashes.
- No process at sampling time; no per-process memory or frames. MemAvailable 1,100,220 KiB is a post-exit device snapshot, not a peak. Original certificate still not verified.
- P01 diagnostic patch initially failed generated-source anchor assertion in run 48959573275. Corrected in 98339bedd2ecf88ea01d0da12d80b1790bb7cfc8, preserving latest-exit health semantics. New verification required.
- Next: live sample of PID, process PSS/RSS, Java/native/graphics and frame counters around one reproduction; collect timestamped exits, correlate ANR stack if accessible. P01 remains IN PROGRESS.

## P20 staged QA admission — not production approval
- P02–P06 source runs 48961059507, 48961321368, 48961614855 and 48961777836 completed successfully (Kotlin/unit, lint, benchmark compilation). P07–P09 run 48962584634 Kotlin/unit passed; remaining checks pending at last inspection. P10–P19 combined source run 48963019907 prepared sources; compilation pending at last inspection.
- Candidate proposal for this branch only: 59.0.15-STABILITY-QA / 2000158; owner must verify highest deployed versionCode is 2000157 before requesting the private unsigned build. If higher, stop and revise the version.
- Native owner workflow does not automatically build this branch. Its manual admission requires successful push source checks for the exact candidate commit and owner-confirmed version order. Candidate remains unsigned, unpublished, and runtime uncertified. The existing original-certificate identity script is required before installation.
- Device acceptance: on an existing authorized QA installation, verify certificate and increasing version first. Update in place (never uninstall/clear data). Verify saved Code, Xtream and M3U accounts, profile isolation, cold and warm launch, offline library reopening, large/small playlists, repeated live/category/detail entry, ratings/cast, D-pad, full playback and preview handoff, decoder compatibility, memory/ANR/exit evidence. Test actual Xiaomi low-memory TV and emulator separately; record version, ABI, counts, durations and results. No final release until all required device checks actually pass.
- P20 remains LOCKED. Source success is not device success. No production changes or new signing keys.
