import 'package:flutter_test/flutter_test.dart';
import 'package:blofy_stream_flutter/catalog/catalog_item.dart';
import 'package:blofy_stream_flutter/catalog/xtream_catalog_client.dart';
import 'package:blofy_stream_flutter/search/normalize.dart';

void main() {
  test('Arabic normalization and Latin partial tokens', () {
    expect(normalizeSearch('أَحْمَد  EURO-Trip'), 'احمد euro trip');
  });
  test('server IDs stay exact', () {
    expect(CatalogItem.parse(CatalogKind.series,
      {'series_id':1234,'name':'Example','category_id':'10'}).id, '1234');
    expect(() => catalogId('../123'), throwsFormatException);
  });
  test('auth error body cannot become an empty catalog', () {
    expect(() => decodeCatalogList('{"user_info":{"auth":0}}'), throwsFormatException);
    expect(() => decodeCatalogList('[null]'), throwsFormatException);
  });
  test('standard Xtream actions remain independent from delta extensions', () {
    expect(CatalogKind.movie.itemAction, 'get_vod_streams');
    expect(CatalogKind.series.itemAction, 'get_series');
  });
}
