import '../catalog/catalog_item.dart';

class Episode {
  final String id, name, extension;
  final int season, number;
  const Episode(this.id, this.name, this.extension, this.season, this.number);
  static List<Episode> parse(Map<String, dynamic> root) {
    final groups = root['episodes'];
    if (groups is! Map) throw const FormatException('Episodes unavailable');
    final result = <Episode>[];
    for (final entry in groups.entries) {
      final season = int.tryParse(entry.key.toString()) ?? 0;
      if (entry.value is! List) continue;
      for (final row in entry.value as List) {
        if (row is! Map) continue;
        final id = catalogId(row['id']);
        final ext = row['container_extension']?.toString() ?? 'mp4';
        if (!RegExp(r'^[a-zA-Z0-9]{1,8}$').hasMatch(ext)) continue;
        final number = int.tryParse(row['episode_num'].toString()) ?? 0;
        result.add(Episode(id, row['title']?.toString() ?? 'Episode $number',
            ext, season, number));
      }
    }
    result.sort((a,b) => a.season == b.season ? a.number.compareTo(b.number)
        : a.season.compareTo(b.season));
    return result;
  }
}
