# BLOFY STREAM — consolidated quality layer

This is the scope and evidence ledger for the single preview build. Source changes are not device certification.

| Area | Implementation in consolidated source | Remaining verification |
|---|---|---|
| Performance | Native Android FrameMetrics, main-loop latency, memory sampling, exit reasons, constrained-device profile and reduced background work | Real TV measurements, cold/warm startup, leaks and ANR |
| Search | Existing disk-backed mapped search index, short-query limit, background processing, nonblocking cache publication | Search fixture, latency and account-switch behavior |
| Catalogue | Existing database paging; vertical directory and stable grid | Large library, categories, refresh and account isolation |
| Player | Media3, FFmpeg audio, eligible external VLC; local analytics, bounded recovery and exclusive preview handoff | ARM libraries, codecs, actual first frame, live/series/VOD, 4K/8K |
| Preview | Existing trailer and live preview paths, guarded lifecycle and focus | Official trailer embedding, audio and TV compatibility |
| Cinema/UI | Compose, existing focus system, Coil cache, RTL and bounded visuals | All screens, remote, settings and real images |
| Metadata | Existing central IMDb/TMDB/TVmaze adapter, bounded batches and caches | Coverage, artwork and ratings on device |
| Cache/network | Existing storage, OkHttp, HTTP/Cronet alternatives and numeric local metrics | Offline, failures, refresh and load pressure |
| Downloads | Existing Media3 offline engine and protected account checks | Actual downloads, restore and original data compatibility |
| Sync | Existing WorkManager and playlist/sync implementation | Cancellation, account transitions and durable imports |
| Security | Existing gated activation, protected routes, encryption and identity transport | Original identity, production adapter, upgrade and signing |
| Device | ARM ABI audit, low-memory profile and safe HDMI behavior | Actual 32/64-bit device coverage and decoder capability |
| Diagnostics | Local numeric records only; no new external telemetry | Verify values and local sharing on TV |
| Quality | JUnit regression tests, existing baseline profile, APK audit and isolated build workflow | Compile, unit tests, instrumentation, physical TV benchmarks |

Do not add overlapping databases/search engines, animation runtimes, API clients or analytics SDKs solely for their names. Existing implementations already cover many of these functions. Firebase and other external telemetry remain unconnected; no customer data is sent to new destinations. Perfetto and Macrobenchmark are measurement tools that require a device or appropriate test environment, not runtime fixes. The current baseline profile is retained and packaging is reported; a newly generated and measured profile is not claimed.

No new paid services, no Railway, no TimeShift, no production server or subscription changes. The isolated preview uses a different package/signing identity. Do not deliver it as a production upgrade. Follow FINAL-CLOSEOUT.md for activation, migration, original signing and actual release approval. 
