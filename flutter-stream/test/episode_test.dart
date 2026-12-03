import 'package:flutter_test/flutter_test.dart';
import 'package:blofy_stream_flutter/catalog/episode.dart';

void main() {
  test('episode ids and season order follow Xtream', () {
    final episodes = Episode.parse({'episodes': {
      '2': [{'id': '99', 'episode_num': 1, 'title':'Second season','container_extension':'mkv'}],
      '1': [{'id': '50', 'episode_num': 2, 'title':'Episode two'}]
    }});
    expect(episodes.map((e)=>e.id).toList(), ['50','99']);
    expect(episodes.last.extension, 'mkv');
  });
}
