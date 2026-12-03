# Hot Player parity acceptance gates — BLOFY STREAM 57

Static audit of the user-supplied HotPlayer_2.2.6.apk (SHA256 879766d5f64014da33c819088215cbcb1972b03c927cca84411dec8b9dfbd3cd).
ZIP CRC passed, 551 entries, 84 identical Hot Player Dart path references in both ARM ABIs. Manifest minSdk 24, targetSdk 36; Leanback and normal launcher. DEX contains 2,378 Media3 class definitions and version marker AndroidXMedia3/1.8.0, 139 org/videolan/libvlc classes. Native MPV, MediaKit helper, VLC, FFmpeg components present. Static strings reference _items_local.json, standard Xtream lists and details actions, searchInCategory, sort_categories_list, sort_items_list, LiveReconnect, buffering and hwdec controls. None of this proves runtime engine selection, buffer values or proprietary algorithms. No Hot Player code, binaries, assets or secrets may be incorporated.

## Independent structure and required behavior

- identity: code/QR, stable entitlement, secure account store, Xtream/M3U, multi-account, migration with existing app signature.
- catalog: parser, standard six-list Xtream repair independent of optional deltas, M3U parser, staged snapshot, safe local storage, revision/count checks, streaming JSON or verified category paging, category sort, invalidation of details/episodes.
- search: indexed Arabic/English partial and first-character search, global/kind/category scopes, live catalog updates.
- player: separate Media3 Android, MPV/media_kit, VLC adapters; engine selection contract, track choice, live reconnect, VOD resume, trusted authorized media transport, no credential leakage across redirects.
- ui: app shell, live/movie/series/detail pages, source picker, D-pad focus, keyboard, posters, progress, EPG, player controls, dialogs, localization.
- BLOFY extras: AI search/chat grounded in catalog, commentators/audio, subtitles, translated descriptions, offline downloads, favorites/history, account switching, safe APK updater.
- diagnostics: opt-in playback metrics and UI timing; no session tokens or private URLs.

## Release gates (all initially OPEN)
1. Preserve existing codes, content IDs, host, account identity, signature and package migration; no server changes implied.
2. Standard Xtream import: new/add/delete/edit channel/movie/series and episode, category visibility, malformed/truncated response, offline preservation, interruption/resume, 285k title load on low-RAM TV. Do not accept a partial snapshot as successful.
3. Search: Arabic diacritics, first character, English substring, category/global mode, updated and removed results.
4. VOD: verify authorized gateway HTTP Range, MP4/MKV, HEVC, seek/resume, episodes, audio/subtitle selection.
5. Engines: independent secure adapters and redirect tests; compare startup, stalls, CPU/RAM. Verify dependency licensing/ABI before distribution.
6. Live: TS/HLS, 4K, reconnect without backward time or accumulated delay. No TimeShift.
7. TV: Android 9 and modern Android, ARM32/ARM64, D-pad and low-memory responsiveness.
8. BLOFY features retained; no lost favorites/downloads/settings.
9. APK signing, verification, upgrade from existing version and rollback plan.
10. Runtime benchmark same authorized subscription, device and network against reference app. Record actual results, not simulated pass marks.

## Current blockers
Flutter project foundation only. No generated Android host or verified build, no SDK/device runtime available in current inspection environment. Full-section memory import must be replaced or bounded for production. No Media3/MPV/VLC authenticated adapter implemented. No production rollout. Do not mark gates PASS on static inspection alone.
