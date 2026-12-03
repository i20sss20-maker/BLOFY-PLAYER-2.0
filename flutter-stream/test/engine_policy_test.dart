import 'package:flutter_test/flutter_test.dart';
import 'package:blofy_stream_flutter/player/engine_contract.dart';
import 'package:blofy_stream_flutter/player/engine_policy.dart';
void main() {
  test('live always remains Media3', (){
    expect(chooseEngine('live','ts',override:PlaybackEngine.vlc),PlaybackEngine.media3);
  });
  test('progressive VOD may use compatible engines', (){
    expect(chooseEngine('movie','mkv'),PlaybackEngine.mpv);
    expect(chooseEngine('series','mp4'),PlaybackEngine.media3);
    expect(chooseEngine('movie','mp4',override:PlaybackEngine.vlc),PlaybackEngine.vlc);
    expect(chooseEngine('movie','m3u8',override:PlaybackEngine.mpv),PlaybackEngine.media3);
  });
}
