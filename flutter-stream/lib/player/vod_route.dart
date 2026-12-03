import '../catalog/catalog_item.dart';

/// MPV/VLC receive only a short-lived loopback URL, never the account bearer.
Uri progressiveVodUri(String kind, String id, String extension) {
  if (kind != 'movie' && kind != 'series') throw const FormatException('VOD only');
  catalogId(id);
  final ext = extension.toLowerCase();
  if (!{'mp4','mkv','webm','avi','mov','m4v','ts','mpg','mpeg'}.contains(ext)) {
    throw const FormatException('Unsupported progressive format');
  }
  return Uri.https('blofyplayer.com', '/api/v1/stream/media/$kind/$id.$ext');
}

bool validMediaRange(String? value) => value == null ||
  RegExp(r'^bytes=(?:[0-9]{1,19}-[0-9]{0,19}|-[0-9]{1,19})$').hasMatch(value);
