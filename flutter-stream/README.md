# BLOFY STREAM 57 — Flutter engineering foundation

Separate project, not a replacement of the signed production APK. No deployment or account migration has occurred.
Independent implementation inspired by the observed Hot Player 2.2.6 APK organization, not copied Dart code or assets.

## Current implementation
- Strict first-party authenticated standard Xtream client; no redirects, no secrets in URLs.
- Account-scoped staged SQLite catalog; publish all six lists in one transaction only after validation, keep previous snapshot on failures.
- Arabic/English search normalization and literal substring search.
- Catalog refresh coordinator with single-flight per account.
- MPV dependency foundation and engine capability abstraction; authenticated media adapters NOT wired yet.
- Flutter shell, pure model/normalization tests.

## Build status
Flutter SDK is not available in the inspection environment. Generate a disposable QA platform host in a separate copy, then run flutter pub get, flutter analyze, flutter test and physical Android TV tests. Do NOT sign or install over the production app until same-signature migration and account storage compatibility have been verified. No production package identity is assigned here.

## Remaining gates
Streaming JSON import or verified category pagination for very large libraries; source revision before/after full snapshot, count and deletion verification, network cancellation, disk preflight, persistent job resumption, catalog indexes/FTS performance. Secure token migration from current Android KeyStore, source-specific authorization, Media3 platform channel, secure MPV/VLC transport with redirect isolation, user data migrations, D-pad accessibility, APK updater, actual device tests. No customer credentials included. Web/iOS/Windows platform storage and engine adapters are separate future tasks.
