import 'dart:convert';
import 'package:flutter/foundation.dart';
import 'package:http/http.dart' as http;

import 'catalog_item.dart';

List<Map<String, dynamic>> decodeCatalogList(String json) {
  final value = jsonDecode(json);
  if (value is! List) throw const FormatException('Expected catalog list');
  return value.map((row) {
    if (row is! Map<String, dynamic>) throw const FormatException('Invalid catalog row');
    return row;
  }).toList(growable: false);
}

/// First-party code-session requests only. Never send bearer to an arbitrary host
/// or redirect. No credential is persisted or placed in a URL here.
class XtreamCatalogClient {
  static const host = 'blofyplayer.com';
  final http.Client _client;
  final Future<String?> Function() readToken;
  XtreamCatalogClient(this._client, this.readToken);

  Future<List<Map<String, dynamic>>> _list(String action, String expectedToken) async {
    if (expectedToken.isEmpty || await readToken() != expectedToken) {
      throw StateError('Subscription changed');
    }
    final uri = Uri.https(host, '/player_api.php', {'action': action});
    final request = http.Request('GET', uri)
      ..followRedirects = false
      ..headers.addAll({'Authorization': 'Bearer $expectedToken',
        'Accept': 'application/json', 'Cache-Control': 'no-cache'});
    final response = await _client.send(request).timeout(const Duration(seconds: 30));
    if (response.statusCode != 200) {
      await response.stream.drain<void>().timeout(const Duration(seconds: 15));
      throw StateError('Catalog HTTP ${response.statusCode}');
    }
    // Phase 1: bounded by one section in memory. Replace with streamed parsing
    // before accepting the large production catalog.
    const maxBytes = 192 * 1024 * 1024;
    var length = 0;
    final chunks = <int>[];
    await for (final chunk in response.stream.timeout(const Duration(seconds: 60))) {
      length += chunk.length;
      if (length > maxBytes) throw StateError('Catalog exceeds import budget');
      chunks.addAll(chunk);
    }
    if (await readToken() != expectedToken) throw StateError('Subscription changed');
    return compute(decodeCatalogList, utf8.decode(chunks));
  }

  Future<List<Map<String, dynamic>>> categories(CatalogKind kind, String token) =>
    _list(kind.categoryAction, token);
  Future<List<Map<String, dynamic>>> items(CatalogKind kind, String token) =>
    _list(kind.itemAction, token);
}
