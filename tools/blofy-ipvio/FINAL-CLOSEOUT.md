# BLOFY STREAM FINAL — frozen implementation scope

Owner decision: no new features/providers. Finish existing implementation, then connect and sign one final APK. This is a release checklist, not a declaration that tests passed.

## Retain
- BLOFY Cinema layout and RTL/remote navigation for films, series, live, settings, entry, downloads and player.
- Existing BLOFY codes, Xtream and M3U, original device/account identity, server/host and authorized catalogue. Preserve existing customer records and local data; no destructive migration.
- IMDb/TMDB title ratings and TMDB/TVmaze episode data, attributed independently. No Trivia, fanart.tv, OpenSubtitles, OMDb or other new integrations. Existing subtitle tracks remain supported.
- Selected VOD edition quality; no silent automatic switch to a lower edition. Recovery and decoder selection must not substitute an unauthorized source.
- No TimeShift, no Railway, no new paid services.

## Gate 1 — source preparation
- Use the manual workflow on dev/blofy-stream-final with build_preview=false. Apply the pinned upstream, exact anchors and overlays; retain corresponding GPL source and third-party notices.
- Fix every failed anchor, Kotlin compile error, conflicting patch and regression before release. Source preparation is not a Kotlin build or runtime pass.
- Existing isolated package tv.blofy.player.ipvio remains preview only; never deliver it as an upgrade.

## Gate 2 — integration
- Verify original production package ID, certificate digest, version ordering, encrypted device identity, saved subscriptions, preferences and offline data compatibility against the actual installed APK and original project.
- Complete and install BlofyNativeBridge adapter only after verified activation, protected catalogue, series retrieval, media and download authorization and durable atomic import. Do not redeem real customer codes for smoke tests; use authorized fixtures. No credentials in source/logs/artifacts.
- Confirm existing metadata gateway configuration and payloads for IMDb/TMDB. Deploy services/metadata-tvmaze/tvmaze.mjs into the existing gateway under action tvmazeSeason only after checking the server contract, attribution and limits; failure must preserve TMDB data. No direct personal API key.
- Secure remote QR pairing is not yet integrated. Keep local QR accurately labelled and do not advertise a production domain until one-time pairing and expiry have been verified.

## Gate 3 — stability and playback
- Verify cold/warm start, large catalogue, repeated navigation, settings, memory pressure, recovery, downloads, network loss/recovery, trailer renderer failure and Android exit reasons on representative devices.
- Verify external and protected film/series playback, episode identity, same-edition recovery, live, captions/audio and actual 4K/8K capability. HLS internal rendition behavior is still to be verified. LibVLC is currently restricted to eligible external VOD; no claim of protected-media support.
- Confirm requested visual, filter, ratings, collections, studio, X-Ray, calendar and other previously approved functionality; incomplete pieces must be implemented rather than marked passed. No further scope additions.

## Gate 4 — one release
- Run source and unit/compile verification, then signed release build only after scope and integration are closed.
- Use original owner-managed signing identity, verify signature and upgrade compatibility; no production publish until explicit release decision.
- Record real results, not inferred passes. No build, deployment, server change or production activation performed by creating this checklist.
