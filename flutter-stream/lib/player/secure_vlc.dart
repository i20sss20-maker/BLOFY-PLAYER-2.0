import 'package:flutter/services.dart';
import '../identity/stream_identity.dart';
import 'vod_relay.dart';

class SecureVlc {
  final StreamIdentity identity;
  SecureVlc(this.identity);
  static const _channel=MethodChannel('blofy/stream57/playback');

  /// Returns true only when the viewer or player explicitly requests fallback.
  Future<bool> open(String account,String id,String kind,String extension) async {
    final relay=await VodRelay.start(identity,account,kind,id,extension);
    try {
      return await _channel.invokeMethod<bool>('openVlc',{'url':relay.url.toString()}) ?? false;
    } finally {
      await relay.close();
    }
  }
}
