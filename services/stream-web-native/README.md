# BLOFY STREAM WEB NATIVE
Clean front-end rebuild, independent of the former web interface. Native reference: Android STREAM 56.0.7 candidate commit bec53429a1d3c0c8db38099be75430a92382abf4. No production promotion is authorized by this branch.
## Current scope
- New RTL shell, code login, catalog sections, details and episodes, search, basic settings, video overlay, native sizing and directional keyboard focus.
- Same-origin authenticated API adapter based on verified existing web API contract. Session cookies are managed by the server; passwords/tokens are not stored by this UI.
- HLS playback requires a verified same-origin HLS endpoint and library. Native browser decoders are not substitutes for the Android Media3/FFmpeg/VLC/MPV stack.
## Run checks
```sh
node --check src/app.mjs
npm test
```
## Release blockers
- Verify current local deployment API, remove dependence on retired upstreams in the server integration, and test real code, movie, episode and live playback.
- M3U/external provider support depends on an approved backend; the old contract does not establish arbitrary provider support. Saved-account switching requires a new secure backend contract.
- Original assets and typography, mobile navigation, joined live panel, EPG, commentary, audio/subtitle selection and separate AI search/description translation are implemented in the candidate UI. Verify actual private API availability and audio/video alignment on devices. AI suggestions are separately checked against authenticated catalog results; the existing interpretation API is single-turn, not a verified conversational backend.
- Offline downloads, secure multi-account switching, full settings and detailed native screen parity still need implementation and device acceptance. No automatic channel preview has been enabled.
- Preserve subscriptions, IDs and production services. No TimeShift. No Railway. Do not remove production rollback copies before acceptance.
