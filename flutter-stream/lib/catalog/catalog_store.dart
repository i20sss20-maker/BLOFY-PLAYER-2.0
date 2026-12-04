import 'package:sqflite/sqflite.dart';
import '../search/normalize.dart';
import 'catalog_item.dart';

class CatalogStore {
  final Database db;
  CatalogStore(this.db);
  static Future<void> create(Database db, int version) async {
    await db.execute('CREATE TABLE snapshots (account TEXT PRIMARY KEY, generation TEXT NOT NULL)');
    await db.execute('CREATE TABLE categories (account TEXT, generation TEXT, kind TEXT, id TEXT, name TEXT, PRIMARY KEY(account,generation,kind,id))');
    await db.execute('CREATE TABLE items (account TEXT, generation TEXT, kind TEXT, id TEXT, name TEXT, normalized TEXT, categoryId TEXT, icon TEXT, extension TEXT, PRIMARY KEY(account,generation,kind,id))');
    await db.execute('CREATE INDEX items_scope ON items(account,generation,kind,categoryId)');
    await upgrade(db,0,version);
    // User data belongs to stable IDs, not a replaceable snapshot.
    await db.execute('CREATE TABLE user_state (account TEXT, kind TEXT, id TEXT, favorite INTEGER DEFAULT 0, positionMs INTEGER DEFAULT 0, PRIMARY KEY(account,kind,id))');
  }

  Future<void> writeCategories(String account, String generation, CatalogKind kind,
      List<Map<String, dynamic>> rows) async {
    for (var start = 0; start < rows.length; start += 250) {
      final batch = db.batch();
      for (final row in rows.skip(start).take(250)) {
        batch.insert('categories', {'account': account, 'generation': generation,
          'kind': kind.name, 'id': catalogId(row['category_id']),
          'name': catalogName(row['category_name'])});
      }
      await batch.commit(noResult: true);
    }
  }
  Future<void> writeItems(String account, String generation, CatalogKind kind,
      List<Map<String, dynamic>> rows) async {
    for (var start = 0; start < rows.length; start += 250) {
      final batch = db.batch();
      for (final row in rows.skip(start).take(250)) {
        final item = CatalogItem.parse(kind, row);
        batch.insert('items', {'account': account, 'generation': generation,
          'kind': kind.name, 'id': item.id, 'name': item.name,
          'normalized': normalizeSearch(item.name), 'categoryId': item.categoryId,
          'icon': item.icon, 'extension': item.extension});
      }
      await batch.commit(noResult: true);
    }
  }

  Future<int> count(String account, String generation, CatalogKind kind) async =>
    Sqflite.firstIntValue(await db.rawQuery(
      'SELECT COUNT(*) FROM items WHERE account=? AND generation=? AND kind=?',
      [account, generation, kind.name])) ?? 0;

  Future<String?> current(String account) async {
    final rows = await db.query('snapshots', where: 'account=?', whereArgs: [account]);
    return rows.isEmpty ? null : rows.single['generation'] as String;
  }
  Future<Map<String,Object?>?> snapshotMeta(String account) async {
    final rows=await db.rawQuery('SELECT m.* FROM snapshot_meta m JOIN snapshots s ON s.account=m.account AND s.generation=m.generation WHERE m.account=?',[account]);
    return rows.isEmpty?null:rows.single;
  }
  Future<void> pruneInactive(String account) => db.transaction((tx) async {
    for(final table in ['items','categories']) {
      await tx.rawDelete('DELETE FROM $table WHERE account=? AND NOT EXISTS(SELECT 1 FROM snapshots s WHERE s.account=$table.account AND s.generation=$table.generation)',[account]);
    }
  });
  Future<void> publish(String account, String generation,{int? revision}) => db.transaction((tx) async {
    await tx.insert('snapshots', {'account':account, 'generation':generation},
      conflictAlgorithm: ConflictAlgorithm.replace);
    await tx.insert('snapshot_meta',{'account':account,'generation':generation,
      'revision':revision,'checkedAt':DateTime.now().millisecondsSinceEpoch},
      conflictAlgorithm:ConflictAlgorithm.replace);
  });
  Future<void> discard(String account, String generation) => db.transaction((tx) async {
    final active = await tx.query('snapshots', where: 'account=? AND generation=?',
      whereArgs: [account,generation]);
    if (active.isNotEmpty) return;
    for (final table in ['items','categories']) {
      await tx.delete(table, where: 'account=? AND generation=?',
        whereArgs: [account,generation]);
    }
  });

  static Future<void> upgrade(Database db,int oldVersion,int newVersion) async {
    if (oldVersion<2) {
      await db.execute('CREATE TABLE IF NOT EXISTS progress (account TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, positionMs INTEGER NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(account,kind,id))');
    }
    if (oldVersion<3) {
      await db.execute('CREATE TABLE IF NOT EXISTS snapshot_meta (account TEXT PRIMARY KEY,generation TEXT NOT NULL,revision INTEGER,checkedAt INTEGER NOT NULL)');
      await db.execute('CREATE INDEX IF NOT EXISTS items_browse ON items(account,generation,kind,name,id)');
      await db.execute('CREATE INDEX IF NOT EXISTS items_category_browse ON items(account,generation,kind,categoryId,name,id)');
    }
  }
  Future<void> importLegacyState(String account,List<Map<String,dynamic>> rows) =>
    db.transaction((tx) async {
      for(final row in rows) {
        final kind=row['kind'],id=row['id'];
        if(kind is! String || id is! String ||
          !RegExp(r'^[0-9]{1,15}String account,String kind,String id) async {
    final rows=await db.query('progress',columns:['positionMs'],where:'account=? AND kind=? AND id=?',whereArgs:[account,kind,id]);
    return rows.isEmpty ? 0 : rows.first['positionMs'] as int;
  }
  Future<void> saveProgress(String account,String kind,String id,int position) async {
    if (position<0) return;
    await db.insert('progress',{'account':account,'kind':kind,'id':id,
      'positionMs':position,'updatedAt':DateTime.now().millisecondsSinceEpoch},
      conflictAlgorithm:ConflictAlgorithm.replace);
  }
  Future<List<Map<String,Object?>>> history(String account,CatalogKind kind) =>
    db.rawQuery('SELECT i.*,COALESCE(u.favorite,0) AS favorite,p.positionMs FROM progress p JOIN snapshots s ON s.account=p.account JOIN items i ON i.account=p.account AND i.generation=s.generation AND i.kind=p.kind AND i.id=p.id LEFT JOIN user_state u ON u.account=i.account AND u.kind=i.kind AND u.id=i.id WHERE p.account=? AND p.kind=? ORDER BY p.updatedAt DESC LIMIT 300',
      [account,kind.name]);

  Future<void> toggleFavorite(String account,String kind,String id) => db.transaction((tx) async {
    final key = [account,kind,id];
    await tx.rawInsert('INSERT OR IGNORE INTO user_state(account,kind,id,favorite,positionMs) VALUES(?,?,?,0,0)', key);
    await tx.rawUpdate('UPDATE user_state SET favorite=1-favorite WHERE account=? AND kind=? AND id=?',key);
  });

  Future<List<Map<String,Object?>>> favorites(String account,CatalogKind kind) =>
    db.rawQuery('SELECT i.*,1 AS favorite FROM items i JOIN snapshots s ON s.account=i.account AND s.generation=i.generation JOIN user_state u ON u.account=i.account AND u.kind=i.kind AND u.id=i.id WHERE i.account=? AND i.kind=? AND u.favorite=1 ORDER BY i.name LIMIT 500',
      [account,kind.name]);

  Future<List<Map<String, Object?>>> browse(String account, CatalogKind kind,
      {int limit = 100, int offset = 0, String? categoryId}) => db.rawQuery(
    'SELECT i.*,COALESCE((SELECT u.favorite FROM user_state u WHERE u.account=i.account AND u.kind=i.kind AND u.id=i.id),0) AS favorite FROM items i JOIN snapshots s ON s.account=i.account AND s.generation=i.generation WHERE i.account=? AND i.kind=?' +
      (categoryId == null ? '' : ' AND i.categoryId=?') + ' ORDER BY i.name,i.id LIMIT ? OFFSET ?',
    [account, kind.name, if (categoryId != null) categoryId, limit, offset]);
  Future<List<Map<String, Object?>>> categories(String account, CatalogKind kind) =>
    db.rawQuery('SELECT c.* FROM categories c JOIN snapshots s ON s.account=c.account AND s.generation=c.generation WHERE c.account=? AND c.kind=? ORDER BY c.name,c.id',
      [account, kind.name]);

  Future<List<Map<String, Object?>>> search(String account, String query,
      {CatalogKind? kind, String? categoryId}) async {
    final normalized = normalizeSearch(query);
    if (normalized.isEmpty) return [];
    final words = normalized.split(' ');
    final clauses = ['i.account=?', 'i.generation=s.generation',
      ...words.map((_) => "i.normalized LIKE ? ESCAPE '\\'")];
    final args = <Object?>[account, ...words.map((w) => '%${escapeLike(w)}%')];
    if (kind != null) { clauses.add('i.kind=?'); args.add(kind.name); }
    if (categoryId != null) { clauses.add('i.categoryId=?'); args.add(categoryId); }
    return db.rawQuery('SELECT i.*,COALESCE((SELECT u.favorite FROM user_state u WHERE u.account=i.account AND u.kind=i.kind AND u.id=i.id),0) AS favorite FROM items i JOIN snapshots s ON s.account=i.account WHERE ${clauses.join(' AND ')} ORDER BY i.name LIMIT 120', args);
  }
}
).hasMatch(id))continue;
        if(row['type']=='favorite' && ['live','movie','series'].contains(kind)) {
          await tx.rawInsert('INSERT OR IGNORE INTO user_state(account,kind,id,favorite,positionMs) VALUES(?,?,?,1,0)',
            [account,kind,id]);
        } else if(row['type']=='progress' && ['movie','episode'].contains(kind)) {
          final pos=row['positionMs'], time=row['updatedAt'];
          if(pos is int && pos>=0 && time is int) {
            await tx.rawInsert('INSERT OR IGNORE INTO progress(account,kind,id,positionMs,updatedAt) VALUES(?,?,?,?,?)',
              [account,kind,id,pos,time]);
          }
        }
      }
    });
  Future<int> progress(String account,String kind,String id) async {
    final rows=await db.query('progress',columns:['positionMs'],where:'account=? AND kind=? AND id=?',whereArgs:[account,kind,id]);
    return rows.isEmpty ? 0 : rows.first['positionMs'] as int;
  }
  Future<void> saveProgress(String account,String kind,String id,int position) async {
    if (position<0) return;
    await db.insert('progress',{'account':account,'kind':kind,'id':id,
      'positionMs':position,'updatedAt':DateTime.now().millisecondsSinceEpoch},
      conflictAlgorithm:ConflictAlgorithm.replace);
  }
  Future<List<Map<String,Object?>>> history(String account,CatalogKind kind) =>
    db.rawQuery('SELECT i.*,COALESCE(u.favorite,0) AS favorite,p.positionMs FROM progress p JOIN snapshots s ON s.account=p.account JOIN items i ON i.account=p.account AND i.generation=s.generation AND i.kind=p.kind AND i.id=p.id LEFT JOIN user_state u ON u.account=i.account AND u.kind=i.kind AND u.id=i.id WHERE p.account=? AND p.kind=? ORDER BY p.updatedAt DESC LIMIT 300',
      [account,kind.name]);

  Future<void> toggleFavorite(String account,String kind,String id) => db.transaction((tx) async {
    final key = [account,kind,id];
    await tx.rawInsert('INSERT OR IGNORE INTO user_state(account,kind,id,favorite,positionMs) VALUES(?,?,?,0,0)', key);
    await tx.rawUpdate('UPDATE user_state SET favorite=1-favorite WHERE account=? AND kind=? AND id=?',key);
  });

  Future<List<Map<String,Object?>>> favorites(String account,CatalogKind kind) =>
    db.rawQuery('SELECT i.*,1 AS favorite FROM items i JOIN snapshots s ON s.account=i.account AND s.generation=i.generation JOIN user_state u ON u.account=i.account AND u.kind=i.kind AND u.id=i.id WHERE i.account=? AND i.kind=? AND u.favorite=1 ORDER BY i.name LIMIT 500',
      [account,kind.name]);

  Future<List<Map<String, Object?>>> browse(String account, CatalogKind kind,
      {int limit = 100, int offset = 0, String? categoryId}) => db.rawQuery(
    'SELECT i.*,COALESCE((SELECT u.favorite FROM user_state u WHERE u.account=i.account AND u.kind=i.kind AND u.id=i.id),0) AS favorite FROM items i JOIN snapshots s ON s.account=i.account AND s.generation=i.generation WHERE i.account=? AND i.kind=?' +
      (categoryId == null ? '' : ' AND i.categoryId=?') + ' ORDER BY i.name,i.id LIMIT ? OFFSET ?',
    [account, kind.name, if (categoryId != null) categoryId, limit, offset]);
  Future<List<Map<String, Object?>>> categories(String account, CatalogKind kind) =>
    db.rawQuery('SELECT c.* FROM categories c JOIN snapshots s ON s.account=c.account AND s.generation=c.generation WHERE c.account=? AND c.kind=? ORDER BY c.name,c.id',
      [account, kind.name]);

  Future<List<Map<String, Object?>>> search(String account, String query,
      {CatalogKind? kind, String? categoryId}) async {
    final normalized = normalizeSearch(query);
    if (normalized.isEmpty) return [];
    final words = normalized.split(' ');
    final clauses = ['i.account=?', 'i.generation=s.generation',
      ...words.map((_) => "i.normalized LIKE ? ESCAPE '\\'")];
    final args = <Object?>[account, ...words.map((w) => '%${escapeLike(w)}%')];
    if (kind != null) { clauses.add('i.kind=?'); args.add(kind.name); }
    if (categoryId != null) { clauses.add('i.categoryId=?'); args.add(categoryId); }
    return db.rawQuery('SELECT i.*,COALESCE((SELECT u.favorite FROM user_state u WHERE u.account=i.account AND u.kind=i.kind AND u.id=i.id),0) AS favorite FROM items i JOIN snapshots s ON s.account=i.account WHERE ${clauses.join(' AND ')} ORDER BY i.name LIMIT 120', args);
  }
}
