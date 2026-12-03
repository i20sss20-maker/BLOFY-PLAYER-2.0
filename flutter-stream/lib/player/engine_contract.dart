enum PlaybackEngine { media3, mpv, vlc }
enum MediaKind { live, movie, episode }

/// Native implementations must enforce BLOFY entitlement and trusted redirect
/// policy. No direct bearer forwarding to unverified native engines.
abstract interface class PlaybackAdapter {
  PlaybackEngine get engine;
  Future<void> open(Uri authorizedMedia, {required MediaKind kind, Duration resume = Duration.zero});
  Future<void> close();
}

List<PlaybackEngine> preferredEngines(MediaKind kind, {required bool android}) =>
  android ? (kind == MediaKind.live
    ? [PlaybackEngine.media3, PlaybackEngine.mpv, PlaybackEngine.vlc]
    : [PlaybackEngine.mpv, PlaybackEngine.media3, PlaybackEngine.vlc])
    : [PlaybackEngine.mpv];
