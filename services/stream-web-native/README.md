# BLOFY STREAM WEB NATIVE
Clean front-end rebuild, independent of the former web interface. Native reference: Android STREAM 56.0.7 candidate commit bec53429a1d3c0c8db38099be75430a92382abf4. No production promotion is authorized by this branch.
## Current scope
- New RTL shell, code login, catalog sections, details and episodes, search, basic settings, video overlay, native sizing and directional keyboard focus.
- Same-origin authenticated API adapter based on verified existing web API contract. Session cookies are managed by the server; passwords/tokens are not stored by this UI.
- HLS playback requires a verified same-origin HLS endpoint and library. Native browser decoders are not substitutes for the Android Media3/FFmpeg/VLC/MPV stack.
## Run checks
```sh
node --check src/app.mjs
node --test test/native.test.mjs
```
## Release blockers
- Verify current local deployment API, remove dependence on retired upstreams in the server integration, and test real code, movie, episode and live playback.
- M3U/external provider support depends on an approved backend; the old contract does not establish arbitrary provider support. Saved-account switching requires a new secure backend contract.
- Native assets and font files, precise mobile home controls, EPG/commentary, track selection, offline downloads, AI, full settings and live channel overlay need further porting and device acceptance.
- Preserve subscriptions, IDs and production services. No TimeShift. No Railway. Do not remove production rollback copies before acceptance.
