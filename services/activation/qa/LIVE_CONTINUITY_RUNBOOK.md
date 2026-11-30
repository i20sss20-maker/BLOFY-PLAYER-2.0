# Live continuity — evidence gate (2026-11-30)

Scope: diagnostic only; no production restart, config change, customer traffic migration, provider quota change or TimeShift.

## Observed
- M3U, Xtream, and code playback can all exhibit rewind according to operator; M3U usually less visible.
- Production gateway M3U exports TS URLs and protected code TS and credential TS both enter proxyMedia after authentication. Identical authorization does not prove identical transport at all layers.
- Shared proxy and edge logged body interruptions; HTTP 200 only confirms headers.
- HLS has logged expired segment requests and terminated sessions. Out-of-order HTTP request completion is not decoded frame order.
- The gateway direct TS recovery validates packet sync but does not compare media timestamps or repeated payload across reconnects. This is a hypothesis, not confirmed active route for affected sessions.
- Railway STREAM API was pinned to BLOFY-SOURCES 5c79757e41c8484003f90b0692f1300c41c5ae2a at inspection. Its shared fanout has a bounded late-join tail (default 256 KiB / 3 s), clears cache across reconnects, and can preserve viewer HTTP connections over a new source socket. That is not proof that the external engines have identical code/configuration.

## Stage 1 — reproduce safely
Run from repo root:
`node services/activation/qa/live-continuity-evidence.mjs --self-test`
`node services/activation/qa/live-continuity-evidence-fixtures.mjs`
Requires Node 20+, ffmpeg with libx264, ffprobe. Fixtures are generated video only.

## Stage 2 — actual media evidence
On the two external engines verify deployed build hashes, recovery/cache options, local process health, NIC errors, TCP retransmits and socket closures before any edits. A Railway API status is not a shell check of HostBrr/Linode.

Use one explicitly authorized test feed. Sample the already-active stream at ingress and egress using an existing authorized passive tap, not another provider GET. Use limited local private temporary captures across an observed reconnect (max 128 MiB per file). No customer media or credential URLs in commits, logs, chat or artifacts. If passive access cannot capture a full interruption, use a separate approved synthetic feed, or a sequential test with closed previous sessions. Do not enable monitoring/cron, public capture endpoint, alternate unauthorized route, or extra origin sessions.

`node services/activation/qa/live-continuity-evidence.mjs <local-ingress.ts> <local-egress.ts>`

Report only aggregate evidence, sample durations, packet counts, repeated payload runs, timestamp jumps and generation boundaries. Delete private capture data after inspection. DTS rollback alone is not proof of replay (source clocks may reset); use matching video payload runs and correlate timestamps. A negative short sample does not establish stability. Byte hashes cannot compare transcoded output directly; use authorized decoded-frame comparison if needed.

## Stage 3 — isolated fix
If repeated payload originates at ingress, preserve provider policy and recover from a fresh authorized live boundary; if introduced by relay, reset generation-specific queue/cache, do not replay stale payload to an existing viewer. Avoid arbitrary TS packet dropping or timestamp rewriting; preserve PAT/PMT, decoder access points, audio and discontinuity handling. Compare same source/channel/account sequentially across M3U, Xtream, code and eligible direct TS/HLS. Keep M3U unchanged until route equivalence measured. Fix HLS expired segment/session recovery independently, without enabling DVR/TimeShift.

## Release gate
Synthetic replay and discontinuity cases, then real authorized media with no repeated decoded content or backward playback during one hour, including controlled reconnect. Extend to 24h and 150 viewers only under permitted capacity with synthetic workload before production rollout. Keep HostBrr primary, Linode standby, existing subscriptions/IDs/host/credentials. No automatic failover or live deployment until evidence and rollback verified.
