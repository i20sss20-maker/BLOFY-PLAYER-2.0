import 'dart:async';
import 'dart:io';
import 'dart:math';
import '../identity/stream_identity.dart';
import 'vod_route.dart';

/// A per-playback capability on loopback. Only the fixed progressive VOD route
/// can be requested. No arbitrary target URLs, no redirect or playlist proxy.
class VodRelay {
  final StreamIdentity identity;
  final String account, token, secret;
  final Uri upstream;
  final HttpServer server;
  final HttpClient client;
  bool _closed = false;
  int _active = 0;
  VodRelay._(this.identity,this.account,this.token,this.secret,this.upstream,this.server,this.client);

  static Future<VodRelay> start(StreamIdentity identity, String account,
      String kind, String id, String extension) async {
    final target = progressiveVodUri(kind,id,extension);
    final token = await identity.token();
    if (token == null || await identity.account() != account) throw StateError('Subscription changed');
    final random = Random.secure();
    final secret = List.generate(32, (_) => random.nextInt(256).toRadixString(16).padLeft(2,'0')).join();
    final server = await HttpServer.bind(InternetAddress.loopbackIPv4,0,shared:false);
    final client = HttpClient()
      ..autoUncompress = false
      ..connectionTimeout = const Duration(seconds:15)
      ..idleTimeout = const Duration(seconds:20)
      ..findProxy = ((_) => 'DIRECT');
    final relay = VodRelay._(identity,account,token,secret,target,server,client);
    server.listen((request) { unawaited(relay._serve(request)); });
    return relay;
  }

  Uri get url => Uri(scheme:'http',host:'127.0.0.1',port:server.port,path:'/$secret/video');

  Future<void> _serve(HttpRequest request) async {
    final out = request.response;
    var counted = false;
    HttpClientRequest? upstreamRequest;
    try {
      final range = request.headers.value(HttpHeaders.rangeHeader);
      if (_closed || request.uri.path != '/$secret/video' || request.uri.hasQuery ||
          !{'GET','HEAD'}.contains(request.method)) {
        out.statusCode = 404;
        return;
      }
      if (!validMediaRange(range)) { out.statusCode=416; return; }
      if (_active >= 4) { out.statusCode=503; return; }
      _active++;
      counted = true;
      if (await identity.token() != token || await identity.account() != account) {
        out.statusCode=403;
        return;
      }
      upstreamRequest = await client.openUrl(request.method,upstream)
        .timeout(const Duration(seconds:20));
      final forward = upstreamRequest;
      forward.followRedirects = false;
      forward.headers.set(HttpHeaders.authorizationHeader,'Bearer $token');
      forward.headers.set(HttpHeaders.acceptEncodingHeader,'identity');
      if (range != null) forward.headers.set(HttpHeaders.rangeHeader,range);
      final source = await forward.close().timeout(const Duration(seconds:45));
      // Never forward Location, Set-Cookie, authentication or HLS manifests.
      // Signed redirected streams can use the separate secure Media3 path.
      final type = source.headers.contentType?.mimeType.toLowerCase() ?? '';
      if (!{200,206,416}.contains(source.statusCode) ||
          type.contains('mpegurl') || type.contains('dash+xml') ||
          type.startsWith('text/') || type.contains('json') ||
          type.contains('xml') ||
          (range != null && !range.startsWith('bytes=0-') && source.statusCode == 200) ||
          (source.statusCode == 206 && source.headers.value(HttpHeaders.contentRangeHeader) == null)) {
        forward.abort();
        out.statusCode=502;
        return;
      }
      out.statusCode=source.statusCode;
      for (final name in [HttpHeaders.contentTypeHeader,HttpHeaders.contentRangeHeader,
          HttpHeaders.acceptRangesHeader]) {
        final value=source.headers.value(name);
        if (value!=null) out.headers.set(name,value);
      }
      out.headers.set(HttpHeaders.cacheControlHeader,'no-store');
      if (source.contentLength>=0) out.contentLength=source.contentLength;
      if (request.method=='GET') {
        await out.addStream(source.timeout(const Duration(seconds:45)));
      }
    } catch (_) {
      upstreamRequest?.abort();
      // Response may already be streaming; close rather than substitute bytes.
      try { out.statusCode=502; } catch (_) {}
    } finally {
      if (counted) _active--;
      try { await out.close(); } catch (_) {}
    }
  }

  Future<void> close() async {
    if (_closed) return;
    _closed=true;
    client.close(force:true);
    await server.close(force:true);
  }
}
