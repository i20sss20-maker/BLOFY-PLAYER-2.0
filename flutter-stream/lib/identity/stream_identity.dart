import 'dart:convert';
import 'dart:math';
import 'package:crypto/crypto.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:http/http.dart' as http;

class StreamIdentity {
  final FlutterSecureStorage storage;
  final http.Client client;
  StreamIdentity(this.storage, this.client);
  static final _tokenPattern = RegExp(r'^v1\.[0-9a-f-]{36}\.[A-Za-z0-9_-]{43}$');
  static const _tokenKey = 'stream57.bearer';
  Future<String?> token() async {
    final value = await storage.read(key: _tokenKey);
    return value != null && _tokenPattern.hasMatch(value) ? value : null;
  }
  Future<String?> account() async {
    final value = await token();
    if (value == null) return null;
    return sha256.convert(utf8.encode(value)).toString();
  }
  Future<String> installationKey() async {
    const key = 'stream57.installation';
    final saved = await storage.read(key: key);
    if (saved != null && RegExp(r'^[a-f0-9]{64}$').hasMatch(saved)) return saved;
    final random = Random.secure();
    final fresh = List.generate(32, (_) => random.nextInt(256)
        .toRadixString(16).padLeft(2, '0')).join();
    await storage.write(key: key, value: fresh);
    return fresh;
  }
  Future<void> importLegacySession(String? bearer,String? install) async {
    if(install!=null && RegExp(r'^[a-f0-9]{64}(String raw) {
    final value = raw.replaceAllMapped(RegExp('[٠-٩۰-۹]'), (m) {
      final c = m.group(0)!.codeUnitAt(0);
      return (c >= 0x6f0 ? c - 0x6f0 : c - 0x660).toString();
    }).toUpperCase().replaceAll(RegExp(r'[\s-]+'), '');
    if (!RegExp(r'^(?:[0-9]{8,12}|[A-F0-9]{24})$').hasMatch(value)) {
      throw const FormatException('Invalid activation code');
    }
    return value;
  }
  Future<void> redeem(String raw) async {
    final code = normalizeCode(raw);
    final request = http.Request('POST', Uri.https('blofyplayer.com', '/api/v1/stream/app/redeem'))
      ..followRedirects = false
      ..headers['Content-Type'] = 'application/json'
      ..headers['Cache-Control'] = 'no-store'
      ..body = jsonEncode({'code': code, 'deviceKey': await installationKey()});
    final response = await client.send(request).timeout(const Duration(seconds: 40));
    final body = await response.stream.bytesToString().timeout(const Duration(seconds: 30));
    if (response.statusCode != 200) throw StateError('Activation HTTP '+response.statusCode.toString());
    final json = jsonDecode(body);
    if (json is! Map || json['ok'] != true || json['tokenType'] != 'Bearer' ||
        json['accessToken'] is! String || !_tokenPattern.hasMatch(json['accessToken'] as String)) {
      throw const FormatException('Invalid activation response');
    }
    await storage.write(key: _tokenKey, value: json['accessToken'] as String);
  }
  Future<void> signOut() => storage.delete(key: _tokenKey);
}
).hasMatch(install)) {
      final current=await storage.read(key:'stream57.installation');
      if(current!=null && current!=install)throw StateError('Installation conflict');
      await storage.write(key:'stream57.installation',value:install);
    }
    if(bearer!=null) {
      if(!_tokenPattern.hasMatch(bearer))throw const FormatException('Invalid legacy session');
      final current=await token();
      if(current!=null && current!=bearer)throw StateError('Account conflict');
      await storage.write(key:_tokenKey,value:bearer);
    }
  }
  static String normalizeCode(String raw) {
    final value = raw.replaceAllMapped(RegExp('[٠-٩۰-۹]'), (m) {
      final c = m.group(0)!.codeUnitAt(0);
      return (c >= 0x6f0 ? c - 0x6f0 : c - 0x660).toString();
    }).toUpperCase().replaceAll(RegExp(r'[\s-]+'), '');
    if (!RegExp(r'^(?:[0-9]{8,12}|[A-F0-9]{24})$').hasMatch(value)) {
      throw const FormatException('Invalid activation code');
    }
    return value;
  }
  Future<void> redeem(String raw) async {
    final code = normalizeCode(raw);
    final request = http.Request('POST', Uri.https('blofyplayer.com', '/api/v1/stream/app/redeem'))
      ..followRedirects = false
      ..headers['Content-Type'] = 'application/json'
      ..headers['Cache-Control'] = 'no-store'
      ..body = jsonEncode({'code': code, 'deviceKey': await installationKey()});
    final response = await client.send(request).timeout(const Duration(seconds: 40));
    final body = await response.stream.bytesToString().timeout(const Duration(seconds: 30));
    if (response.statusCode != 200) throw StateError('Activation HTTP '+response.statusCode.toString());
    final json = jsonDecode(body);
    if (json is! Map || json['ok'] != true || json['tokenType'] != 'Bearer' ||
        json['accessToken'] is! String || !_tokenPattern.hasMatch(json['accessToken'] as String)) {
      throw const FormatException('Invalid activation response');
    }
    await storage.write(key: _tokenKey, value: json['accessToken'] as String);
  }
  Future<void> signOut() => storage.delete(key: _tokenKey);
}
