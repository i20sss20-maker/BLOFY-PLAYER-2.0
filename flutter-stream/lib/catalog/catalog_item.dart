enum CatalogKind { live, movie, series }
extension CatalogActions on CatalogKind {
  String get itemAction => switch (this) {
    CatalogKind.live => 'get_live_streams',
    CatalogKind.movie => 'get_vod_streams',
    CatalogKind.series => 'get_series',
  };
  String get categoryAction => switch (this) {
    CatalogKind.live => 'get_live_categories',
    CatalogKind.movie => 'get_vod_categories',
    CatalogKind.series => 'get_series_categories',
  };
}
String catalogId(Object? value) {
  final id = value?.toString() ?? '';
  if (!RegExp(r'^[0-9]{1,15}$').hasMatch(id)) {
    throw const FormatException('Invalid catalog ID');
  }
  return id;
}
String catalogName(Object? value) {
  if (value is! String || value.trim().isEmpty) {
    throw const FormatException('Missing catalog name');
  }
  return value.trim();
}
class CatalogItem {
  final CatalogKind kind;
  final String id, name;
  final String? categoryId, icon, extension;
  const CatalogItem(this.kind, this.id, this.name, this.categoryId,
    this.icon, this.extension);
  factory CatalogItem.parse(CatalogKind kind, Map<String, dynamic> row) {
    final id = catalogId(row[kind == CatalogKind.series ? 'series_id' : 'stream_id']);
    final rawCategory = row['category_id'];
    final ext = row['container_extension']?.toString();
    return CatalogItem(kind, id, catalogName(row['name']),
      rawCategory == null || rawCategory.toString().isEmpty ? null : catalogId(rawCategory),
      (row[kind == CatalogKind.series ? 'cover' : 'stream_icon'])?.toString(),
      ext != null && RegExp(r'^[a-zA-Z0-9]{1,8}$').hasMatch(ext) ? ext : null);
  }
}
