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
- Local streaming downloads, verified byte counts, cancellation, file removal, per-profile history and resume settings are implemented. OPFS and Web Locks support, available storage, source authorization, expiry metadata and browser codec support are required. Offline playback currently works only within a loaded app with an unexpired verified session; cold-start offline PWA and cryptographic offline licenses are not implemented. Profile-scoped browser storage is not DRM.
- Secure multi-account switching requires a server-side account vault and explicit authenticated switching contract; no credentials are stored in localStorage. Automatic preview, full settings, multi-turn AI backend and detailed native screen parity still need implementation and device acceptance.
- Preserve subscriptions, IDs and production services. No TimeShift. No Railway. Do not remove production rollback copies before acceptance.
