import 'package:flutter_test/flutter_test.dart';
import 'package:blofy_stream_flutter/player/playback_outcome.dart';
void main() {
  test('failed startup must not overwrite saved position',(){
    expect(const PlaybackOutcome(fallback:true).savedPosition,isNull);
    expect(PlaybackOutcome.fromMap({}).savedPosition,isNull);
  });
  test('fallback preserves position and completion resets it',(){
    expect(PlaybackOutcome.fromMap({'positionMs':12345,'durationMs':50000,'fallback':true}).savedPosition,12345);
    expect(const PlaybackOutcome(positionMs:50001,durationMs:50000).savedPosition,50000);
    expect(const PlaybackOutcome(completed:true).savedPosition,0);
  });
}
