import 'package:flutter_test/flutter_test.dart';
import 'package:blofy_stream_flutter/player/vod_route.dart';
void main() {
  test('fixed progressive routes reject arbitrary origins and live playlists', () {
    expect(progressiveVodUri('movie','123','MKV').toString(),
      'https://blofyplayer.com/api/v1/stream/media/movie/123.mkv');
    expect(()=>progressiveVodUri('live','1','ts'),throwsFormatException);
    expect(()=>progressiveVodUri('movie','../123','mp4'),throwsFormatException);
    expect(()=>progressiveVodUri('movie','1','m3u8'),throwsFormatException);
  });
  test('single byte ranges only', () {
    expect(validMediaRange('bytes=0-'),isTrue);
    expect(validMediaRange('bytes=-500'),isTrue);
    expect(validMediaRange('bytes=0-100,200-300'),isFalse);
    expect(validMediaRange('bytes=-'),isFalse);
  });
}
