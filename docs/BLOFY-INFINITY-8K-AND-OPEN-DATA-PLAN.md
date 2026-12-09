# BLOFY INFINITY — 8K playback and open-data integration plan

## 8K playback: facts from the current 57.0.3 source

- STREAM uses Media3 as its primary video player.
- The pinned Media3 FFmpeg extension is built and bundled into the private 57.0.3 native candidate, but the locked FFmpeg decoder list in `docs/FFMPEG_COMPLIANCE.md` is audio-only: AC-3, E-AC-3, DTS-family, TrueHD, AAC, MP3, Opus, Vorbis and FLAC.
- Therefore the FFmpeg extension currently does not add a general software 8K video decoder. 8K video remains dependent on a compatible device video decoder and its actual codec/profile/level/bit-depth/HDR support.
- The existing code already detects Ultra-HD decoder failure and retries once with a 1920x1080 maximum track size. That helps only when the same media exposes a lower-resolution rendition/track. A single-rendition 8K VOD file cannot be converted to 4K by changing TrackSelectionParameters.
- Android exposes codec size/rate and performance-point capabilities; these are device-specific and must be probed on the target hardware rather than assumed from Android version alone.

## Safe fallback implemented in this branch

When an 8K movie fails on the secured STREAM player:
1. Keep the original provider, active account, and exact TMDB identity.
2. Search only that provider's already-imported movie rows with the same TMDB ID.
3. Exclude locked entries and hidden categories.
4. Offer only an alternate whose own title explicitly labels it 4K/UHD/2160p, 1440p, 1080p/FHD, or 720p.
5. Prefer 4K, then the next explicitly labelled lower resolution.
6. Ask the viewer before switching, and keep the same resume position.
7. If no verified lower-resolution edition exists, show the existing honest 8K decoder message. Never relabel the 8K stream as 4K and never silently switch to an unrelated title.

The fallback is deliberately an alternate catalogue edition, not software transcoding.

## What is still required for true 8K compatibility

- Capture the exact failing sample's container, codec, profile, level, bit depth, chroma subsampling, HDR transfer, frame rate, bitrate and audio codec.
- Collect the target box's MediaCodec decoder inventory and supported size/rate/performance points.
- Test the same file on a device whose hardware decoder advertises support for that exact profile and resolution.
- Only consider another video engine after checking ABI compatibility, secure STREAM authorization, distribution license, memory/thermal load and physical playback. Do not import GPL-3.0 player code into the commercial app without an explicit licensing decision.
- If neither device hardware nor an approved software decoder can handle the source, the practical path is a provider-supplied 4K rendition or an authorized server-side transcode. No client-side flag can guarantee 8K on unsupported hardware.

## External metadata and design sources

These are candidates, not blanket permission to ship their data in a revenue-generating product:

- TMDB: its official FAQ says the developer API is free only for non-commercial use with attribution. A BLOFY product intended to generate revenue must obtain commercial terms before relying on TMDB data/images in production.
- IMDb: its published software guidance limits free use to non-commercial use of its supplied datasets and prohibits repurposing them into a public/offline movie database. Commercial usage requires licensing.
- TVmaze: its public API is free and documents cast, crew, seasons, episodes and people endpoints; its API data is under CC BY-SA, so attribution and ShareAlike obligations must be assessed before use.
- AndroidX Media3 / Android TV documentation: use as the primary official reference for supported playback controls, codec capabilities and D-pad integration.
- Open-source UI/player projects may be inspected for UX ideas, but code must not be copied without checking each repository's license. Some promising IPTV/media projects surfaced during research are GPL-3.0, which is not a drop-in code source for a closed commercial app.

CI note: the private regression workflow now runs for pull requests and prefetches the exact Robolectric API 28 artifact that previously hit Maven Central HTTP 429.

- OwnTV: useful as a reference for its split libmpv/Media3 engine architecture, but the project is GPL-3.0; do not copy or embed its app code into BLOFY's closed commercial build without an explicit licensing decision. citeturn957230search0
- mpv-android: its repository describes the Android app as MIT-licensed and supports hardware/software decode, but it explicitly says it is not an importable AAR/library module. Its native dependencies and build options still need a separate license audit before any reuse. citeturn957230search5turn957230search11
- OMDb: its terms prohibit commercial use of its Contributions and using them to build a business without written permission, so it is not a free commercial fallback for BLOFY ratings/posters. citeturn957230search8
- Wikimedia Commons: media can be reusable, but every image has its own license and attribution obligations; it is appropriate only for selected verified people/awards images after per-file license checks, not bulk movie-poster replacement. citeturn957230search3

## Release gates

- Full 57.0.3 regression suite, lint and debug assembly must pass.
- The proposed 8K edition fallback must pass unit tests and be verified on an actual device.
- At least one 8K sample that the device supports and one that it does not support must be tested.
- Preserve the original application identity, signing certificate, subscriptions, activation codes, provider URLs, and secure media transport.
- No customer release or updater promotion from this development branch.

## Cinema preview integration

- The native Android TV Home screen waits for settled focus on an identified film or series. Home and the details screens use the same preview player. The still remains visible until the first frame. The player releases on focus or lifecycle loss, activation of playback controls, end of clip, or startup timeout.
- The metadata service accepts a `cinemaPreview` action with `kind`, an exact `tmdbId`, and a Boolean `wantYouTube`. The response uses `status=ready`, `source=blofy`, and a `data` object with the identity, an optional `clipPath`, and an optional `youtubeId`. The Android client requests the link only when the details page lacks an existing official link.
- Stage the sidecar entrypoint with `node tools/metadata/prepare-cinema-preview-http.mjs CURRENT_HTTP NEW_HTTP_CANDIDATE` and place `universal-metadata-cinema-preview.mjs` alongside the candidate. Verify that its existing routes still work before any production rollout.
- Provide `BLOFY_CINEMA_PREVIEW_MANIFEST` as a path to JSON with separate `movie` and `series` objects. Each maps an exact TMDB ID to an approved file under `/media/cinema-previews/<name>.mp4`. Serve these files on the activation API HTTPS origin with byte-range support. Use rights-cleared, stand-alone clips encoded for TV playback, with video dimensions up to 1280×720. An unlisted title uses its artwork.
- `BLOFY_KINOCHECK_ENABLED=1` enables exact-match official links. `BLOFY_KINOCHECK_API_KEY` is an optional server-only key. The public KinoCheck response exposes YouTube IDs. Those links use YouTube's own player. The manifest supplies licensed native background videos.
- The app reads awards only from a successful, exact-identity response from the existing opt-in Wikidata adapter. Production availability depends on the deployed metadata service and licensed media manifest.
