import 'dart:convert';
import 'dart:io';
import 'package:path/path.dart' as path;
import 'package:path_provider/path_provider.dart';
import 'package:flutter/services.dart';
import '../identity/stream_identity.dart';
import '../player/vod_route.dart';

class OfflineItem {
  final String kind,id,extension,title;
  const OfflineItem(this.kind,this.id,this.extension,this.title);
  String get key => kind+'_'+id;
  Map<String,String> toJson()=>{'kind':kind,'id':id,'extension':extension,'title':title};
}

bool offlineFormat(String ext,List<int> first) {
  if(first.length<12)return false;
  if(ext=='mkv'||ext=='webm')return first[0]==0x1a && first[1]==0x45 && first[2]==0xdf && first[3]==0xa3;
  return ['ftyp','moov','mdat','wide','free'].contains(String.fromCharCodes(first.sublist(4,8)));
}

/// Private, foreground-only downloads. Never captures live/HLS/DASH or
/// follows redirects carrying entitlement headers. Partial files are not playable.
class OfflineStore {
  final StreamIdentity identity;
  OfflineStore(this.identity);
  HttpClient? _active;
  bool get busy=>_active!=null;
  void cancel()=>_active?.close(force:true);
  static const formats={'mp4','mkv','webm','mov','m4v'};
  Future<Directory> _dir(String account)async{
    if(!RegExp(r'^[a-f0-9]{64}$').hasMatch(account) || await identity.account()!=account) {
      throw StateError('Subscription changed');
    }
    final root=await getApplicationSupportDirectory();
    final d=Directory(path.join(root.path,'offline57',account));
    await d.create(recursive:true);
    return d;
  }
  void _validate(OfflineItem item){
    progressiveVodUri(item.kind,item.id,item.extension);
    if(!formats.contains(item.extension))throw const FormatException('Unsupported download format');
  }
  Future<File> _file(String account,OfflineItem item)async{
    _validate(item);
    return File(path.join((await _dir(account)).path,item.key+'.'+item.extension));
  }
  Future<File?> ready(String account,OfflineItem item)async{
    final f=await _file(account,item);
    final sidecar=File(f.path+'.json');
    if(!await f.exists() || !await sidecar.exists())return null;
    try{
      final meta=jsonDecode(await sidecar.readAsString());
      if(meta is! Map || meta['bytes'] is! int || meta['bytes']<=0 ||
        await f.length()!=meta['bytes'])return null;
      return f;
    }catch(_){return null;}
  }
  Future<List<OfflineItem>> list(String account)async{
    final d=await _dir(account);
    final rows=<OfflineItem>[];
    await for(final f in d.list(followLinks:false)){
      if(f is! File || !f.path.endsWith('.json'))continue;
      try{
        final m=jsonDecode(await f.readAsString()) as Map;
        final item=OfflineItem(m['kind'] as String,m['id'] as String,m['extension'] as String,m['title'] as String);
        if(await ready(account,item)!=null)rows.add(item);
      }catch(_){}
    }
    return rows;
  }
  Future<void> remove(String account,OfflineItem item)async{
    final f=await _file(account,item);
    for(final p in [f.path+'.json',f.path,f.path+'.part',f.path+'.json.part']){
      final file=File(p);
      if(await file.exists())await file.delete();
    }
  }
  Future<void> download(String account,OfflineItem item,void Function(int,int) progress)async{
    _validate(item);
    if(busy)throw StateError('Transfer already running');
    final token=await identity.token();
    if(token==null || await identity.account()!=account)throw StateError('Subscription changed');
    final target=await _file(account,item);
    if(await ready(account,item)!=null)return;
    if(busy)throw StateError('Transfer already running');
    final client=HttpClient()..autoUncompress=false..connectionTimeout=const Duration(seconds:20);
    _active=client;
    final part=File(target.path+'.part');
    final meta=File(target.path+'.json.part');
    IOSink? sink;
    try{
      final request=await client.getUrl(progressiveVodUri(item.kind,item.id,item.extension));
      request.followRedirects=false;
      request.headers.set(HttpHeaders.authorizationHeader,'Bearer $token');
      request.headers.set(HttpHeaders.acceptEncodingHeader,'identity');
      final response=await request.close().timeout(const Duration(seconds:45));
      final length=response.contentLength;
      final mime=response.headers.contentType?.mimeType.toLowerCase()??'';
      if(response.statusCode!=200 || length<=12 || length>8*1024*1024*1024 ||
        !(mime.startsWith('video/') || mime=='application/octet-stream' || mime=='application/x-matroska') ||
        mime.contains('mpegurl') || response.headers.value(HttpHeaders.contentEncodingHeader)!=null){
        throw StateError('Download not available as a direct file');
      }
      final free=await const MethodChannel('blofy/stream57/storage').invokeMethod<int>('freeBytes');
      if(free==null || free<length+128*1024*1024)throw StateError('Not enough storage');
      var count=0, lastCheck=0;
      final prefix=<int>[];
      sink=part.openWrite(mode:FileMode.writeOnly);
      final output=sink;
      await for(final chunk in response.timeout(const Duration(seconds:45))){
        count+=chunk.length;
        if(count>length)throw StateError('Invalid download length');
        if(prefix.length<32)prefix.addAll(chunk.take(32-prefix.length));
        if(prefix.length>=12 && !offlineFormat(item.extension,prefix)) {
          throw const FormatException('Invalid video container');
        }
        output.add(chunk);
        if(count-lastCheck>=4*1024*1024){
          await output.flush();
          if(await identity.token()!=token || await identity.account()!=account)throw StateError('Subscription changed');
          lastCheck=count;
          progress(count,length);
        }
      }
      await output.flush();await output.close();sink=null;
      if(count!=length || await part.length()!=length || !offlineFormat(item.extension,prefix) ||
        await identity.token()!=token || await identity.account()!=account)throw StateError('Incomplete download');
      // A matching metadata file is the commit marker.
      await meta.writeAsString(jsonEncode({...item.toJson(),'bytes':length}),flush:true);
      await part.rename(target.path);
      await meta.rename(target.path+'.json');
      progress(length,length);
    }finally{
      try{await sink?.close();}catch(_){}
      client.close(force:true);_active=null;
      for(final f in [part,meta]){try{if(await f.exists())await f.delete();}catch(_){}}
    }
  }
}
