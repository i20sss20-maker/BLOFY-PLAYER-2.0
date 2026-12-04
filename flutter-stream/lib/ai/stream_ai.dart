import 'dart:convert';
import 'package:http/http.dart' as http;
import '../identity/stream_identity.dart';
import '../catalog/catalog_store.dart';
import '../search/normalize.dart';

class StreamAi {
  final StreamIdentity identity;
  final CatalogStore store;
  StreamAi(this.identity,this.store);
  static const _host='blofy-ai-gateway-production.up.railway.app';
  Future<Map<String,dynamic>> _post(String account,String path,Map<String,String> body) async {
    final token=await identity.token();
    if(token==null || await identity.account()!=account) throw StateError('No active subscription');
    final req=http.Request('POST',Uri.https(_host,path))
      ..followRedirects=false
      ..headers.addAll({'Authorization':'Bearer $token','Content-Type':'application/json',
        'Accept':'application/json','Cache-Control':'no-store'})
      ..body=jsonEncode(body);
    final response=await identity.client.send(req).timeout(const Duration(seconds:26));
    final bytes=<int>[];
    await for(final chunk in response.stream.timeout(const Duration(seconds:25))) {
      if(bytes.length+chunk.length>256*1024) throw const FormatException('AI response too large');
      bytes.addAll(chunk);
    }
    if(response.statusCode!=200 || await identity.token()!=token ||
      await identity.account()!=account) throw StateError('AI service unavailable');
    final data=jsonDecode(utf8.decode(bytes));
    if(data is! Map<String,dynamic> || data['ok']!=true) throw const FormatException('AI response');
    return data;
  }

  Future<List<Map<String,Object?>>> search(String account,String phrase) async {
    final q=phrase.trim();
    if(q.length<3 || q.length>160) throw const FormatException('Invalid search');
    final data=await _post(account,'/v1/search/interpret',{'text':q,'locale':'ar'});
    final titles=<String>{};
    if(data['title'] is String) titles.add(data['title'] as String);
    if(data['suggestedTitles'] is List) {
      for(final v in (data['suggestedTitles'] as List).take(24)) {
        if(v is String && v.length>=3 && v.length<=110) titles.add(v);
      }
    }
    final results=<String,Map<String,Object?>>{};
    for(final title in titles) {
      final normalized=normalizeSearch(title);
      if(normalized.length<3) continue;
      for(final row in await store.search(account,title)) {
        if(row['kind']=='live') continue;
        final name=normalizeSearch(row['name']?.toString()??'');
        if(name==normalized || name.contains(normalized)) {
          results[row['kind'].toString()+':'+row['id'].toString()]=row;
        }
        if(results.length>=50) break;
      }
      if(results.length>=50) break;
    }
    if(await identity.account()!=account) throw StateError('Subscription changed');
    return results.values.toList(growable:false);
  }

  Future<Map<String,String>> translate(String account,String title,String overview) async {
    String limit(String s,int n)=>s.length>n?s.substring(0,n):s;
    final data=await _post(account,'/v1/translate',
      {'title':limit(title,250),'overview':limit(overview,3500),'locale':'ar'});
    final t=data['translatedTitle'], o=data['translatedOverview'];
    if(t is! String || o is! String || (title.isNotEmpty && t.trim().isEmpty) ||
      (overview.isNotEmpty && o.trim().isEmpty)) throw const FormatException('Invalid translation');
    return {'title':limit(t,250),'overview':limit(o,5500)};
  }
}
