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
- Optional saved-account vault and account switching are implemented for the established first-party sealed web session contract. Requires a new independent 32-byte random key (64 hex characters) in BLOFY_NATIVE_ACCOUNT_KEY, exact HTTPS BLOFY_NATIVE_PUBLIC_ORIGIN, and the same key across replicas; enabled only with both variables configured. Stores encrypted session envelopes in a Secure, HttpOnly, SameSite=Strict cookie, not plaintext passwords or codes. Up to six profiles subject to cookie size, expiry and upstream revalidation; clearing removes saved access in this browser but does not revoke upstream accounts. Verify HTTPS cookie delivery, actual profile metadata, session lifecycle and concurrent tabs before production activation. Cookie vault is not a server-side revocation database.
- Optional automatic focus-to-play with sound is implemented inside the live channel panel, off by default. It debounces focus, uses one main playback path and requires confirmed stop before opening another. Actual audio autoplay policy and latency need device tests.
- Full settings, multi-turn AI backend, external provider accounts that lack the first-party session contract and detailed native screen parity still need implementation and device acceptance.
- Preserve subscriptions, IDs and production services. No TimeShift. No Railway. Do not remove production rollback copies before acceptance.
