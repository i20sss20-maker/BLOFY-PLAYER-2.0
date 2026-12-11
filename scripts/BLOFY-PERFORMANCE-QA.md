# BLOFY performance QA

## Scope
- Source-only CI on dev/blofy-consolidated-repair: compile and unit tests; no production APK, signing or deployment.
- Run optional Lint and benchmark compilation from the consolidated workflow's manual dispatch options.
- Use a dedicated owner test device/profile and the isolated test package. Never run a benchmark against a customer's installed app: Macrobenchmark may terminate the target process and change its compilation state.
- No live subscription credentials are required for local MockWebServer tests.

## Device evidence
After installing an explicitly approved QA build, capture the same scenarios on the same device and network before and after changes:
1. Start with a previously imported catalog and no active downloads.
2. Record startup and remote-navigation benchmarks, in the same build type and compilation mode.
3. Play an authorized HD and supported 4K title; record first-frame time, rebuffer duration/count, dropped frames, and errors. Test 8K only when the device and decoder support it.
4. Repeat while navigating a large cached catalog. Compare memory and jank; don't treat missing counters as success.
5. Verify a download, pause/resume, offline playback, and restart recovery. Use disposable test media for storage-low and USB tests.

On Windows, from the scripts directory with the SDK Platform Tools installed:
```powershell
.\BLOFY-PERFORMANCE-READONLY.ps1 -Package tv.blofy.player.v2.stream.test
.\BLOFY-PERFETTO-CAPTURE.ps1 -Package tv.blofy.player.v2.stream.test -Seconds 20
```

Both helpers require one authorized device or an explicit serial. The trace helper is opt-in and requires Android 10+; do not publish its raw trace. The numeric report may be shared after inspection.

## Optional generated-project flags
In the generated upstream checkout (not the legacy app source):
- `-PblofyLeakQa=true`: debug-only LeakCanary.
- `-PblofyBenchmarkQa=true`: isolated benchmark module and fasttest profile installation.
- The opt-in benchmark configuration must compile successfully before any device run. No instrumented execution is implied by the default CI result.

## Release gate
Require actual successful source CI and QA evidence for the intended package/signature, cache reuse, playback stability, offline data preservation and device compatibility. Never interpret passing JVM tests as real-device performance measurements. No production deployment or original-signature APK until separately approved.

## Next optimization candidates
Measure actual cold start with and without Baseline Profiles and collect time to usable library, not only the initial frame. Inspect Perfetto slices and query plans before creating any additional index or FTS database. Add new runtime dependencies only if measurements show benefit exceeding their cost on 2 GB TV devices.
