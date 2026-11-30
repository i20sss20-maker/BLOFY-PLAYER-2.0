# BLOFY STREAM application/web parity — 2026-11-30

## Baseline and isolation
- Web deployed baseline: f1fee37999d63f447df0f32b160d19145521add3.
- The Android source at this commit declares 56.0.4; this is not proof that it matches the currently distributed signed APK. Verify APK version, signing certificate and source revision before release.
- Keep this QA branch isolated; do not add release-approved markers or deploy from it until acceptance.
- Production engines, channel IDs, subscriber credentials, activation codes and existing sessions remain unchanged.
- Pause production load tests. Offline fixtures and read-only diagnostics only until a controlled acceptance window.

## Observed parity gaps
1. Android ContentUrlResolver uses codeMedia for the official code edition and a canonical/direct source/fallback policy for other providers; PlaybackIntelligence learns alternate formats only for Xtream. Web direct-provider-entry normalizes official Y and legacy X Xtream and M3U export entries to the same account. This is login parity, not generic playlist or transport parity.
2. Android PlaybackRecoveryPolicy uses 550/900 ms bounded network/server retry delays and a separate clean live EOF policy. Web app.js uses 950/1800/3600 ms transient retries, separate origin/capacity backoff and expired-segment resync. Equal policy outcomes matter more than identical timer values.
3. The local search probe reported 36 catalog items, one search result, target absent and confirmed logout. Search-result identity needs investigation; do not infer a media or engine failure from this result.
4. Web HLS.js, native HLS and MPEG-TS are device-dependent; Android Media3/native compatibility paths differ. Use common behavior contracts, not a forced common decoder.

## Acceptance contract
- Official first-party Y entry; preserve legacy X compatibility and existing identities. Generic external M3U/Xtream remains a separate capability with its own security and browser constraints.
- Same entitled content ID for browse, search, preview and full-screen; never replace it by a similarly named item.
- One active intended player per device/session; serialized stop/start, stale callback cancellation, normal logout.
- No TimeShift, no automatic backwards seek; recovery rejoins the live edge when supported. Preserve VOD resume separately.
- Respect auth denials, declared source capacity, signed media links and existing server-side controls. No retries that bypass capacity or access policy.
- Measure actual first picture, frame progress, freeze duration, startup and recovery. Distinguish playback evidence from HTTP success and catalog availability.
- Match right-hand TV navigation, phone layout, search, categories, favorites, downloads, subtitles, audio/commentary and settings where supported. Clearly identify unavailable device capabilities.
- Test offline first: same-ID catalog/search regression, lifecycle race, clean EOF, HLS expired segment, auth denial, source capacity response and device compatibility. Use controlled authorized real-device acceptance before signed APK/web release.
- No server restart, host switch, subscriber migration or production release in this phase.
