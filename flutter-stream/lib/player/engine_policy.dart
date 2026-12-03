import 'engine_contract.dart';

/// Conservative automatic policy: never route live/HLS to the progressive
/// loopback adapter. Explicit choices and device tests can override VOD order.
PlaybackEngine chooseEngine(String kind, String extension,
    {PlaybackEngine? override}) {
  if (kind == 'live') return PlaybackEngine.media3;
  final ext = extension.toLowerCase();
  if (!{'mp4','mkv','webm','avi','mov','m4v','ts','mpg','mpeg'}.contains(ext)) {
    return PlaybackEngine.media3;
  }
  if (override != null) return override;
  return {'mkv','avi','mpg','mpeg'}.contains(ext)
      ? PlaybackEngine.mpv : PlaybackEngine.media3;
}
