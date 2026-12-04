import 'package:flutter/services.dart';
import '../identity/stream_identity.dart';
import 'vod_relay.dart';
import 'playback_outcome.dart';

class SecureVlc {
  final StreamIdentity identity;
  SecureVlc(this.identity);
  static const _channel=MethodChannel('blofy/stream57/playback');

  /// Returns true only when the viewer or player explicitly requests fallback.
  Future<PlaybackOutcome> open(String account,String id,String kind,String extension,{int resumeMs=0}) async {
    final relay=await VodRelay.start(identity,account,kind,id,extension);
    try {
      return PlaybackOutcome.fromMap(await _channel.invokeMapMethod<String,dynamic>(
        'openVlc',{'url':relay.url.toString(),'resumeMs':resumeMs}) ?? const {});
    } finally {
      await relay.close();
    }
  }
}
