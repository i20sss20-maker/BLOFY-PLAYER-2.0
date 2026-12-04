import 'dart:convert';
import 'package:http/http.dart' as http;
import '../identity/external_profile.dart';
import '../catalog/catalog_item.dart';
import '../catalog/catalog_array_reader.dart';
import '../catalog/xtream_catalog_client.dart';
import 'm3u_parser.dart';

/// All network requests originate from the selected external profile, without
/// the BLOFY bearer. No redirects or fallback to an insecure scheme.
class ExternalCatalogClient extends XtreamCatalogClient {
  final ExternalProfile profile;
  final http.Client transport;
  ExternalCatalogClient(this.profile,this.transport):super(transport,()async=>profile.id);
  Future<http.StreamedResponse> _request(Uri uri)async{
    final request=http.Request('GET',uri)..followRedirects=false
      ..headers['Cache-Control']='no-cache';
    final response=await transport.send(request).timeout(const Duration(seconds:40));
    if(response.statusCode!=200){
      await response.stream.take(1).drain<void>().timeout(const Duration(seconds:10));
      throw StateError('Source unavailable');
    }
    return response;
  }
  Future<String> _text(Uri uri,int limit)async{
    final r=await _request(uri);
    final bytes=<int>[];
    await for(final chunk in r.stream.timeout(const Duration(seconds:45))){
      if(bytes.length+chunk.length>limit)throw const FormatException('Response too large');
      bytes.addAll(chunk);
    }
    return utf8.decode(bytes);
  }
  Future<void> validate()async{
    final data=jsonDecode(await _text(profile.api(null),1024*1024));
    if(data is! Map || data['user_info'] is! Map ||
        data['user_info']['auth'].toString()!='1' ||
        data['user_info']['status']?.toString().toLowerCase()!='active'){
      throw StateError('External account not active');
    }
  }
  Future<List<PlaylistEntry>> playlist()async=>parseM3u(profile.root,
    await _text(profile.root,16*1024*1024));
  Stream<Map<String,dynamic>> _rows(String action,String token)async*{
    if(token!=profile.id)throw StateError('Profile changed');
    final response=await _request(profile.api(action));
    yield* readCatalogRows(response.stream.timeout(const Duration(seconds:60)));
  }
  @override
  Future<int?> revision(String token)async=>null;
  @override
  Stream<Map<String,dynamic>> categories(CatalogKind kind,String token)=>_rows(kind.categoryAction,token);
  @override
  Stream<Map<String,dynamic>> items(CatalogKind kind,String token)=>_rows(kind.itemAction,token);
  @override
  Future<Map<String,dynamic>> object(String token,String action,{Map<String,String> parameters=const {}})async{
    if(token!=profile.id)throw StateError('Profile changed');
    final value=jsonDecode(await _text(profile.api(action,parameters:parameters),8*1024*1024));
    if(value is! Map<String,dynamic>)throw const FormatException('Invalid response');
    return value;
  }
}
