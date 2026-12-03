import 'package:flutter/services.dart';
import '../catalog/catalog_item.dart';
import '../identity/stream_identity.dart';

class SecureMedia3 {
  static const _channel = MethodChannel('blofy/stream57/playback');
  final StreamIdentity identity;
  SecureMedia3(this.identity);

  Future<void> open({required String account, required String id,
      required String kind, required String extension}) async {
    final token = await identity.token();
    if (token == null || await identity.account() != account) {
      throw StateError('Subscription changed');
    }
    catalogId(id);
    if (!['live', 'movie', 'series'].contains(kind) ||
        !RegExp(r'^[a-zA-Z0-9]{1,8}$').hasMatch(extension)) {
      throw const FormatException('Invalid media type');
    }
    await _channel.invokeMethod<void>('open', {
      'id': id, 'kind': kind, 'extension': extension, 'token': token,
    });
  }
}
