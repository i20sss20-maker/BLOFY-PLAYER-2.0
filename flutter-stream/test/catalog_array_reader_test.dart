import 'dart:convert';
import 'package:flutter_test/flutter_test.dart';
import 'package:blofy_stream_flutter/catalog/catalog_array_reader.dart';

Stream<List<int>> bytes(String text) =>
    Stream.fromIterable(utf8.encode(text).map((b) => [b]));

void main() {
  test('reads one byte at a time with Unicode, quotes and nesting', () async {
    final source = '[{"name":"أحمد \\"x\\"","nested":[{"a":1}]},{"id":2}]';
    final rows = await readCatalogRows(bytes(source)).toList();
    expect(rows[0]['name'], 'أحمد "x"');
    expect(rows[1]['id'], 2);
  });
  test('rejects truncation, invalid separators and authentication errors', () async {
    for (final value in ['[{"id":1}', '[{"id":1},]', '[{}{}]', '{"auth":0}', '[null]', '[]{}']) {
      await expectLater(readCatalogRows(bytes(value)).toList(), throwsFormatException);
    }
  });
  test('accepts empty list', () async {
    expect(await readCatalogRows(bytes(' [ ] ')).toList(), isEmpty);
  });
  test('bounds individual rows', () async {
    await expectLater(readCatalogRows(bytes('[{"name":"too long"}]'), maxRowChars: 8).toList(),
        throwsFormatException);
  });
}
