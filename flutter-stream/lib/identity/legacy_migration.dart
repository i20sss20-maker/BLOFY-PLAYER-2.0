import 'package:flutter/services.dart';
import '../catalog/catalog_store.dart';
import 'stream_identity.dart';

/// Same-package only. Repeated import is safe, existing Flutter user choices
/// win. Original storage remains untouched for a separately verified rollback.
class LegacyMigration {
  static const channel=MethodChannel('blofy/stream57/legacy');
  static Future<void> run(StreamIdentity identity,CatalogStore store) async {
    const done='stream57.legacyImported';
    if(await identity.storage.read(key:done)=='1')return;
    final data=await channel.invokeMapMethod<String,dynamic>('session');
    if(data==null)return;
    final token=data['token'],install=data['installationKey'];
    await identity.importLegacySession(token is String?token:null,install is String?install:null);
    if(token is! String) {
      await identity.storage.write(key:done,value:'1');
      return;
    }
    final account=await identity.account();
    if(account==null || await identity.token()!=token) throw StateError('Legacy account mismatch');
    var offset=0;
    while(true) {
      final page=await channel.invokeListMethod<dynamic>('statePage',{'offset':offset})??[];
      if(page.isEmpty)break;
      final rows=page.map((r)=>Map<String,dynamic>.from(r as Map)).toList();
      final last=rows.removeLast();
      final scanned=last['scanned'];
      if(last['type']!='page' || scanned is! int || scanned<0 || scanned>250) {
        throw const FormatException('Legacy state page');
      }
      if(await identity.account()!=account) throw StateError('Account changed');
      await store.importLegacyState(account,rows);
      if(scanned<250)break;
      offset+=scanned;
    }
    await identity.storage.write(key:done,value:'1');
  }
}
