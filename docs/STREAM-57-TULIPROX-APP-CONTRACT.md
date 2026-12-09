# STREAM 57.0.2 — application-only Tuliprox integration handoff

The production engine is separately managed. No engine/admin routes may be exposed or changed from this app branch. The app currently authenticates with its existing BLOFY code bearer at the first-party gateway; this bearer is not a Tuliprox administrator JWT.

## Required read-only evidence from the engine integration

- Installed production Tuliprox version and feature flags, not an isolated candidate.
- Exact public first-party HTTPS subscriber routes, methods, response schema, auth/audience and scope checks for capabilities, EPG, matchday, own sessions, progress and events.
- Whether a per-subscriber mapping already exists and whether progress uses provider-stable movie/episode IDs, position/duration units and server timestamps.
- WebSocket authentication and reconnection contract, with no admin token or raw Xtream credentials returned to the app.
- Verified positive/negative examples (redacted) for a subscriber, another subscriber's content/session, unsupported features, expired session and transient outages.

Until verified, keep existing Xtream/M3U and BLOFY app routes, local progress, local favorites, local EPG and player behavior. Do not call speculative paths, expose management APIs, or represent local progress as cross-device synchronization. Optional features should fail independently and be capability-gated. No new data vendor, no awards, no TimeShift, no Railway and no change to activation or subscriptions.

## Client acceptance

An authenticated feature probe must not delay catalog/navigation/playback. Capabilities unavailable or disabled => hide advanced controls while normal playback works. Cross-device progress is opt-in/available only under an authenticated subscriber scope; playback position conflicts use verified server semantics, not device clocks. Session stop only affects the current subscriber's selected session; any mutating control requires explicit action. Events use bounded reconnects and cancel on account changes. All paths and schemas must come from the actual deployed contract before implementation.
