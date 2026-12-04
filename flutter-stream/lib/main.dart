import 'package:flutter/material.dart';
import 'package:media_kit/media_kit.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:http/http.dart' as http;
import 'package:path/path.dart' as path;
import 'package:sqflite/sqflite.dart';
import 'catalog/catalog_store.dart';
import 'catalog/catalog_sync.dart';
import 'catalog/xtream_catalog_client.dart';
import 'identity/stream_identity.dart';
import 'ui/library_page.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  MediaKit.ensureInitialized();
  final db = await openDatabase(path.join(await getDatabasesPath(), 'stream57.db'),
    version: 3, onCreate: CatalogStore.create, onUpgrade: CatalogStore.upgrade);
  final identity = StreamIdentity(const FlutterSecureStorage(), http.Client());
  final store = CatalogStore(db);
  final sync = CatalogSync(store, XtreamCatalogClient(identity.client, identity.token), identity.account);
  runApp(MaterialApp(debugShowCheckedModeBanner:false,
    theme: ThemeData.dark(useMaterial3:true).copyWith(
      scaffoldBackgroundColor:const Color(0xff071c26),
      focusColor:const Color(0xff247b83),
      cardTheme:const CardThemeData(color:Color(0xff10313e),margin:EdgeInsets.all(3)),
      colorScheme: ColorScheme.fromSeed(seedColor:const Color(0xff38c9b4),brightness:Brightness.dark)),
    home: Directionality(textDirection:TextDirection.rtl,
      child: LibraryPage(identity:identity,store:store,sync:sync))));
}
