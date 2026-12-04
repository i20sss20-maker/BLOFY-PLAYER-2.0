/// Shared result for all engines. An unavailable position is not zero.
class PlaybackOutcome {
  final int positionMs, durationMs;
  final bool completed, fallback;
  const PlaybackOutcome({this.positionMs=-1,this.durationMs=-1,
    this.completed=false,this.fallback=false});
  factory PlaybackOutcome.fromMap(Map<String,dynamic> value) => PlaybackOutcome(
    positionMs: value['positionMs'] is int ? value['positionMs'] as int : -1,
    durationMs: value['durationMs'] is int ? value['durationMs'] as int : -1,
    completed:value['completed']==true,fallback:value['fallback']==true);
  int? get savedPosition {
    if (completed) return 0;
    if (positionMs<0) return null;
    return durationMs>0 && positionMs>durationMs ? durationMs : positionMs;
  }
}
