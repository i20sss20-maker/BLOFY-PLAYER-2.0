# BLOFY STREAM 57.0 — independent screens and completion gates

Baseline: signed 56.0.22 source 5a76dec0e0e40f17b0c556e93422f31ca4e68d87 (private owner-signed artifact, not a public release).
This branch is a development workspace; this document is a design and acceptance contract, not evidence of implementation or runtime certification.

## Design
Preserve the approved cinematic identity: full-bleed hero art, dark surfaces, compact icon rail on the right in Arabic, visible D-pad focus, clear typography, accessible contrast, no unnecessary full-page loading overlay. Use Arabic RTL and English LTR layouts. TV and mobile use responsive layouts rather than scaling the TV screen.

## Independence contract
Home, Live, Movies, Series, Details, Season/Episodes, Player, Search, Downloads, Favorites/History, Subscriptions and Settings own separate lifecycle-scoped state. Each screen can load, retry, and recover independently; keep the last successful snapshot scoped to the active account and content type. Never represent a transient error as an empty catalog. Account changes must invalidate stale results and cancel account-scoped requests. Metadata, artwork, trailer and AI requests must not gate catalog render or navigation. Bound concurrent requests; coalesce duplicate work. Avoid broad activity recreation and preserve focus/scroll state on return. Downloads use durable independent state and work without network when a verified local file exists. Player and trailer lifecycles must be separate; stop preview on navigation, playback or focus loss as appropriate. Use existing licensed APIs and existing playback engines, not a new streaming backend.

## Release gates (all require evidence)
- Catalog: internal code, external Xtream, M3U; offline/slow/error/recovery; no cross-account leakage or blank catalog on transient failure.
- Cinematic preview: official available trailer, no repeated start for unchanged selection, stop on navigation/playback, safe unavailable state.
- Downloads: pause/resume/restart, interrupted transfers, corrupt file handling, disk full, deletion, airplane-mode playback of authorized local media.
- Metadata: exact identity/year matching, real verified ratings/vote counts, episode stills, fallback artwork, verified franchise relationships; never invent awards, ratings or vote counts.
- Licensed refresh: rating-only 24h policy; catalog audit 72,517 works; do not authorize bulk requests until provider quota/feed is confirmed. Maintain interactive request capacity. Missing ratings display honestly.
- AI/translation: opt-in, failure isolated from details, no duplicated synopsis.
- Runtime: Android 9 and 14 plus physical TV/mobile; D-pad focus/back navigation, 4K/8K on supported hardware and real source, audio/subtitle switching, network recovery, memory and frame responsiveness.
- Sign exact tested build with original certificate and preserve app ID and update continuity. Private QA first; no automatic public promotion.

No changes to production endpoints, subscriptions, activation codes, streaming servers, or existing updater. No TimeShift or Railway dependency.

## Approval and first implementation
Design concepts approved by the owner on 2026-12-09. The initial implementation selects the charcoal/cyan cinematic variant (gold remains a metadata accent), preserving existing alternate modes, navigation and playback. This is the shared theme foundation only; screen-specific layout parity and independent lifecycle gates remain open. Build identity 57.0.0 / 2000138 is for private QA.

## Integrated private candidate 57.0.1
Source d66ce6fdfbf506f1ee6d6536e79393decc3ffad7 passed all four regression jobs in run 48263506145. Candidate 57.0.1 (2000139) increments the earlier private theme build for install continuity and reruns both exact-source QA and native assembly. This is a private device-test candidate, NOT a final release. Changes include cinematic TV rails, movie/series details and official previews, seasons, downloads, live and player controls, self-hosted AI routes, Home account reset and optional awards enrichment. Full cross-screen independence, physical runtime testing, verified live AI/awards connectivity, licensed full-catalog quota and offline transfer recovery remain unverified. No deployment or updater promotion.

## Private 57.0.2 integration batch
Only app code and private build workflow changed. Remove all awards requests and display, including the previous Wikidata fallback; existing rating, production, trailer and artwork behavior remains. Keep previous same-account history if the optional history read times out. Place Continue Watching first even for one item; add an account-scoped recently added shelf using actual source timestamps, exact TMDB IDs to deduplicate only the editorial row, and existing catalog artwork. Preserve the original source order and IDs in Movies/Series. Version 2000140; no public publishing. New unit test covers sorting, exact identity, account isolation, locked titles and unknown dates. Full device and native Player API integration gates remain open; do not guess capability URLs or enable undocumented functions. No server changes.

57.0.2 follow-up in the same private release: preserve committed category rows on unexpected empty reads without a newer catalog epoch, protect the committed pagination cursor on failure, avoid persisting failed/incomplete pagination state, isolate optional artwork reads on resume and retain same-epoch Home top shelves/artwork on timeout. Confirmed new-epoch removals still apply. Added unit regression for empty-read commit rules. No server change or public deployment.

Private 57.0.2 collections follow-up: add daily TMDB discovery via the existing gateway, compact scrollable source actions, preserve same-selection rows on unavailable discovery, remove stale rows for a different failed selection, enforce active account before opening content, and avoid ambiguous name/year matches. Local collections exclude locked and hidden entries. No new external provider, no server changes. Discovery remains conditional on licensed gateway availability and device verification.

Private 57.0.2 preview follow-up: automatic official preview stops 25 seconds after actual playback begins, explicit playback is not capped, no indefinite iframe loop, audio focus loss stops rather than restarts preview, end restores artwork, failed navigation restores availability without autoplay. Unit test covers automatic deadline and manual exemption. Runtime verification remains required. No new provider or server changes.

Private 57.0.2 download follow-up: native external progressive download worker retains strong-ETag partial bytes across transient network/HTTP errors, restarts safely on rejected or invalid range instead of appending unknown bytes, retries truncated transfers with bounded attempts, and checks active account plus existing download record before retry. Unit coverage for 416 and incomplete-prefix policy. No change to download authorization or supported formats; actual offline playback and interrupted-device tests still required.

Private 57.0.2 player follow-up: resume VOD stall recovery when play is requested again without a new buffering event; invalidate delayed buffer/seek recoveries when paused or audio playback is suppressed; reject automatic live EOF reopening while suppressed. Add deterministic unit coverage for recovery admission. Existing media routes, retry budgets and playback engines unchanged. Real device playback and advanced Tuliprox API still require verified runtime contracts.

Build reliability follow-up: native candidate run 48277643038 failed while Gradle resolved pinned Media3 dependencies with Maven Central HTTP 429, after FFmpeg compilation. Add bounded Gradle-only retry for confirmed rate limiting, preserving pinned source, dependency and license/ELF gates; cancel superseded runs of each private workflow on new commits. No dependency substitution, signing or deployment. Successful exact-head native artifact and physical runtime gates still required.

Download list follow-up: batch native WorkManager status reads, distinguish failed status queries from missing records, prevent stale dialogs deleting a replacement transfer, and isolate free-space read failures. Added a separate exact subscriber-contract handoff for the engine team; advanced API features remain blocked on verified deployed routes/auth/schemas rather than guessed endpoints. No server modifications or public deployment.

Regression triage: run 48278419730 passed lint and debug assembly, but both unit suites failed because FakePlayer did not implement getPlaybackSuppressionReason after the new recovery check. Model the actual Media3 API in the test double and add real session tests for suppression before and during a scheduled live reconnect. Separate API 24 localization failures were Maven 429 downloading Robolectric SDK; prefetch that exact artifact with SHA-512 validation and bounded retries. No tests removed or skipped, no production changes. Exact-head rerun required.
