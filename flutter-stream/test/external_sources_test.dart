import 'package:flutter_test/flutter_test.dart';
import 'package:blofy_stream_flutter/identity/external_profile.dart';
import 'package:blofy_stream_flutter/external/m3u_parser.dart';
void main(){
  test('external URLs are HTTPS, credential paths are encoded',(){
    final p=ExternalProfile(name:'QA',type:'xtream',source:'https://example.com/base',
      username:'u &',password:'p?#');
    expect(p.api('get_live_streams').queryParameters['password'],'p?#');
    expect(p.media('movie','12','mkv').pathSegments,['base','movie','u &','p?#','12.mkv']);
    expect(()=>externalHttps('http://example.com'),throwsFormatException);
    expect(()=>externalHttps('https://u:p@example.com'),throwsFormatException);
  });
  test('playlist distinguishes VOD, rejects HLS and insecure media',(){
    final base=Uri.parse('https://example.com/list');
    final rows=parseM3u(base,'#EXTM3U\n#EXTINF:-1 group-title="A,B",Channel\n/live.ts\n#EXTINF:-1,Film\n/movie.mkv\n#EXTINF:-1,Bad\nhttp://example.com/live');
    expect(rows.length,2);
    expect(rows.first.group,'A,B');
    expect(rows.last.live,isFalse);
    expect(()=>parseM3u(base,'#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:5,\n/a.ts'),throwsFormatException);
  });
}
