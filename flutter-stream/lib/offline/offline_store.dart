import 'dart:convert';
import 'dart:io';
import 'package:path/path.dart' as path;
import 'package:path_provider/path_provider.dart';
import 'package:flutter/services.dart';
import '../identity/stream_identity.dart';
import '../player/vod_route.dart';
import 'resume_policy.dart';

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
  bool _cancelled=false, _running=false;
  bool get busy=>_running;
  void cancel(){_cancelled=true;_active?.close(force:true);}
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
    for(final p in [f.path+'.json',f.path,f.path+'.part',f.path+'.json.part',f.path+'.resume']){
      final file=File(p);
      if(await file.exists())await file.delete();
    }
  }
  Future<void> download(String account,OfflineItem item,void Function(int,int) progress)async{
    _validate(item);
    if(busy)throw StateError('Transfer already running');
    _running=true;_cancelled=false;
    try{
      await _download(account,item,progress);
    }finally{
      _active?.close(force:true);
      _active=null;_running=false;
    }
  }

  Future<void> _download(String account,OfflineItem item,void Function(int,int) progress)async{
    final token=await identity.token();
    if(token==null || await identity.account()!=account)throw StateError('Subscription changed');
    final target=await _file(account,item);
    if(await ready(account,item)!=null)return;
    if(_cancelled)throw StateError('Cancelled');
    final client=HttpClient()..autoUncompress=false..connectionTimeout=const Duration(seconds:20)
      ..findProxy=((_)=>'DIRECT');
    _active=client;
    final part=File(target.path+'.part');
    final meta=File(target.path+'.json.part');
    final resume=File(target.path+'.resume');
    IOSink? sink;
    var preserve=false;
    try{
      var offset=0,total=0;
      String? etag;
      final prefix=<int>[];
      if(await part.exists() && await resume.exists()){
        try{
          final data=jsonDecode(await resume.readAsString());
          final n=await part.length();
          if(data is Map && data['etag'] is String && data['total'] is int &&
              strongDownloadEtag(data['etag'] as String) && n>=12 &&
              n<(data['total'] as int) && (data['total'] as int)<=8*1024*1024*1024){
            final f=await part.open();
            try{prefix.addAll(await f.read(32));}finally{await f.close();}
            if(offlineFormat(item.extension,prefix)){
              offset=n;total=data['total'] as int;etag=data['etag'] as String;
              preserve=true;
            }
          }
        }catch(_){}
      }
      if(_cancelled)throw StateError('Cancelled');
      final request=await client.getUrl(progressiveVodUri(item.kind,item.id,item.extension));
      request.followRedirects=false;
      request.headers.set(HttpHeaders.authorizationHeader,'Bearer $token');
      request.headers.set(HttpHeaders.acceptEncodingHeader,'identity');
      if(offset>0){
        request.headers.set(HttpHeaders.rangeHeader,'bytes='+offset.toString()+'-');
        request.headers.set('If-Range',etag!);
      }
      final response=await request.close().timeout(const Duration(seconds:45));
      final received=response.headers.value(HttpHeaders.etagHeader);
      final resumed=response.statusCode==206 && validDownloadResume(offset:offset,total:total,
        responseLength:response.contentLength,contentRange:response.headers.value(HttpHeaders.contentRangeHeader),
        expectedEtag:etag,responseEtag:received);
      // A full response after If-Range means the server did not validate the old bytes.
      if(response.statusCode==200){offset=0;total=response.contentLength;etag=received;preserve=false;prefix.clear();}
      final mime=response.headers.contentType?.mimeType.toLowerCase()??'';
      if((response.statusCode!=200 && !resumed) || total<=12 || total>8*1024*1024*1024 ||
        !(mime.startsWith('video/') || mime=='application/octet-stream' || mime=='application/x-matroska') ||
        mime.contains('mpegurl') || response.headers.value(HttpHeaders.contentEncodingHeader)!=null){
        if(response.statusCode==206 || response.statusCode==416 || response.statusCode==401 || response.statusCode==403)preserve=false;
        throw StateError('Download not available as a direct file');
      }
      final free=await const MethodChannel('blofy/stream57/storage').invokeMethod<int>('freeBytes');
      if(free==null || free<total-offset+128*1024*1024)throw StateError('Not enough storage');
      if(_cancelled)throw StateError('Cancelled');
      if(offset==0){
        if(await resume.exists())await resume.delete();
        if(await part.exists())await part.delete();
      }
      if(strongDownloadEtag(etag)){
        await resume.writeAsString(jsonEncode({'etag':etag,'total':total}),flush:true);
        preserve=true;
      }
      var count=offset,lastCheck=offset;
      final output=part.openWrite(mode:offset>0?FileMode.append:FileMode.writeOnly);
      sink=output;
      progress(offset,total);
      await for(final chunk in response.timeout(const Duration(seconds:45))){
        if(_cancelled)throw StateError('Cancelled');
        count+=chunk.length;
        if(count>total){preserve=false;throw StateError('Invalid download length');}
        if(prefix.length<32)prefix.addAll(chunk.take(32-prefix.length));
        if(prefix.length>=12 && !offlineFormat(item.extension,prefix)){
          preserve=false;throw const FormatException('Invalid video container');
        }
        output.add(chunk);
        if(count-lastCheck>=4*1024*1024){
          await output.flush();
          if(await identity.token()!=token || await identity.account()!=account){
            preserve=false;throw StateError('Subscription changed');
          }
          lastCheck=count;
          progress(count,total);
        }
      }
      await output.flush();await output.close();sink=null;
      if(_cancelled || count!=total || await part.length()!=total || !offlineFormat(item.extension,prefix) ||
        await identity.token()!=token || await identity.account()!=account)throw StateError('Incomplete download');
      preserve=false;
      await meta.writeAsString(jsonEncode({...item.toJson(),'bytes':total}),flush:true);
      final committedMeta=File(target.path+'.json');
      if(await committedMeta.exists())await committedMeta.delete();
      await part.rename(target.path);
      await meta.rename(committedMeta.path);
      progress(total,total);
    }finally{
      try{await sink?.close();}catch(_){preserve=false;}
      client.close(force:true);
      if(preserve){
        try{
          preserve=await identity.token()==token && await identity.account()==account && await part.exists() &&
            await part.length()>=12;
        }catch(_){preserve=false;}
      }
      for(final f in [meta,if(!preserve)part,if(!preserve)resume]){
        try{if(await f.exists())await f.delete();}catch(_){}
      }
    }
  }
}
