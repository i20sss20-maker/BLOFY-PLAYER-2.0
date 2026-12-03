import 'dart:convert';
import 'catalog_array_reader.dart';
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

  Stream<Map<String, dynamic>> _list(String action, String expectedToken) async* {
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
    await for (final row in readCatalogRows(
        response.stream.timeout(const Duration(seconds: 60)))) {
      yield row;
    }
    if (await readToken() != expectedToken) throw StateError('Subscription changed');
  }

  Future<Map<String, dynamic>> object(String token, String action,
      {Map<String, String> parameters = const {}}) async {
    if (token.isEmpty || await readToken() != token) throw StateError('Subscription changed');
    final request = http.Request('GET', Uri.https(host, '/player_api.php',
        {...parameters, 'action': action}))
      ..followRedirects = false
      ..headers.addAll({'Authorization': 'Bearer $token', 'Accept': 'application/json',
        'Cache-Control': 'no-cache'});
    final response = await _client.send(request).timeout(const Duration(seconds: 30));
    final bytes = <int>[];
    await for (final chunk in response.stream.timeout(const Duration(seconds: 30))) {
      if (bytes.length + chunk.length > 8 * 1024 * 1024) {
        throw const FormatException('Details response too large');
      }
      bytes.addAll(chunk);
    }
    if (response.statusCode != 200 || await readToken() != token) {
      throw StateError('Catalog details unavailable');
    }
    final result = jsonDecode(utf8.decode(bytes));
    if (result is! Map<String, dynamic>) throw const FormatException('Invalid details');
    return result;
  }

  /// Revision is an optional optimization; standard Xtream remains authoritative.
  Future<int?> revision(String token) async {
    Map<String, dynamic> value;
    try {
      value = await object(token, 'get_blofy_catalog_version');
    } catch (_) {
      return null;
    }
    if (value['ok'] != true) return null;
    if (value['syncStatus'] != 'online') throw StateError('Source is syncing');
    final revision = int.tryParse(value['revision'].toString());
    return revision != null && revision > 0 ? revision : null;
  }

  Stream<Map<String, dynamic>> categories(CatalogKind kind, String token) =>
    _list(kind.categoryAction, token);
  Stream<Map<String, dynamic>> items(CatalogKind kind, String token) =>
    _list(kind.itemAction, token);
}
