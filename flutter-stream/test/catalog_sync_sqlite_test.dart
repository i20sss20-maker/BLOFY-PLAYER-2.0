import 'dart:convert';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:sqflite_common_ffi/sqflite_ffi.dart';
import 'package:blofy_stream_flutter/catalog/catalog_item.dart';
import 'package:blofy_stream_flutter/catalog/catalog_store.dart';
import 'package:blofy_stream_flutter/catalog/catalog_sync.dart';
import 'package:blofy_stream_flutter/catalog/xtream_catalog_client.dart';

void main() {
  sqfliteFfiInit();
  late Database db;
  late CatalogStore store;
  late CatalogSync sync;
  late MockClient client;
  int revision=1, calls=0;
  bool truncated=false, revisionChanges=false;
  const owner='qa-account', token='qa-token';

  setUp(() async {
    revision=1; calls=0; truncated=false; revisionChanges=false;
    db=await databaseFactoryFfi.openDatabase(inMemoryDatabasePath,
      options:OpenDatabaseOptions(version:3,onCreate:CatalogStore.create,onUpgrade:CatalogStore.upgrade));
    store=CatalogStore(db);
    client=MockClient((request) async {
      calls++;
      expect(request.url.host,'blofyplayer.com');
      expect(request.headers['authorization'],'Bearer $token');
      expect(request.followRedirects,isFalse);
      final action=request.url.queryParameters['action']!;
      if(action=='get_blofy_catalog_version'){
        final n=revision;
        if(revisionChanges) revision++;
        return http.Response(jsonEncode({'ok':true,'revision':n,'syncStatus':'online'}),200);
      }
      if(action.endsWith('_categories')) {
        return http.Response('[{"category_id":"1","category_name":"General"}]',200);
      }
      if(action=='get_vod_streams' && truncated) {
        return http.Response('[{"stream_id":3,"name":"Partial","category_id":"1"}',200);
      }
      final idKey=action=='get_series'?'series_id':'stream_id';
      final rows=<Map<String,Object?>>[
        {idKey:1,'name':'أحمد Euro','category_id':'1'},
        {idKey:revision==1?2:3,'name':revision==1?'Old title':'New title','category_id':'1'}
      ];
      return http.Response(jsonEncode(rows),200,headers:{'content-type':'application/json; charset=utf-8'});
    });
    sync=CatalogSync(store,XtreamCatalogClient(client,()async=>token),()async=>owner);
  });
  tearDown(() async { client.close(); await db.close(); });

  test('actual SQLite refresh adds, removes, preserves favorites and progress',()async{
    await sync.refresh(owner);
    final first=await store.current(owner);
    await store.toggleFavorite(owner,'movie','1');
    await store.saveProgress(owner,'movie','1',42000);
    revision=2;
    await sync.refresh(owner);
    expect(await store.current(owner),isNot(first));
    expect((await store.search(owner,'old title')).isEmpty,isTrue);
    expect((await store.search(owner,'new title')).length,3);
    expect((await store.search(owner,'اح',kind:CatalogKind.movie)).single['id'],'1');
    expect((await store.favorites(owner,CatalogKind.movie)).single['id'],'1');
    expect(await store.progress(owner,'movie','1'),42000);
    expect((await store.search('another-account','new')).isEmpty,isTrue);
    expect((await store.snapshotMeta(owner))?['revision'],2);
  });
  test('truncated response and changed revision preserve published snapshot',()async{
    await sync.refresh(owner);
    final first=await store.current(owner);
    revision=2;truncated=true;
    await expectLater(sync.refresh(owner),throwsFormatException);
    expect(await store.current(owner),first);
    expect((await store.search(owner,'old title')).length,3);
    truncated=false;revisionChanges=true;
    await expectLater(sync.refresh(owner),throwsStateError);
    expect(await store.current(owner),first);
  });
  test('restart uses durable revision, manual update still fetches all lists',()async{
    await sync.refresh(owner);
    final before=calls;
    final restarted=CatalogSync(store,XtreamCatalogClient(client,()async=>token),()async=>owner);
    await restarted.refresh(owner,force:false);
    expect(calls-before,1);
    final after=calls;
    await restarted.refresh(owner,force:true);
    expect(calls-after,8);
  });
}
