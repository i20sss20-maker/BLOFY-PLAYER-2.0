import 'dart:math';
import 'catalog_item.dart';
import 'catalog_store.dart';
import 'xtream_catalog_client.dart';

/// One coordinator per application. Account is an opaque, stable subscription ID,
/// never the code, password or bearer. All six lists must validate before publish.
class CatalogSync {
  final CatalogStore store;
  final XtreamCatalogClient client;
  final Future<String?> Function() activeAccount;
  final Map<String, Future<void>> _running = {};
  CatalogSync(this.store, this.client, this.activeAccount);

  Future<void> refresh(String account) => _running.putIfAbsent(account, () =>
    _refresh(account).whenComplete(() { _running.remove(account); }));

  Future<int> _batches(Stream<Map<String, dynamic>> stream,
      Future<void> Function(List<Map<String, dynamic>>) write,
      Future<void> Function() checkSession) async {
    var count = 0;
    var batch = <Map<String, dynamic>>[];
    await for (final row in stream) {
      batch.add(row);
      if (batch.length >= 250) {
        await checkSession();
        await write(batch);
        count += batch.length;
        batch = [];
      }
    }
    await checkSession();
    if (batch.isNotEmpty) {
      await write(batch);
      count += batch.length;
    }
    return count;
  }

  Future<void> _refresh(String account) async {
    if (account.isEmpty || await activeAccount() != account) {
      throw StateError('No active subscription');
    }
    final token = await client.readToken();
    if (token == null || token.isEmpty) throw StateError('No authorized session');
    Future<void> checkSession() async {
      if (await activeAccount() != account || await client.readToken() != token) {
        throw StateError('Subscription changed');
      }
    }
    final generation = '${DateTime.now().microsecondsSinceEpoch}-${Random.secure().nextInt(1 << 30)}';
    final previous = await store.current(account);
    var total = 0;
    try {
      for (final kind in CatalogKind.values) {
        await _batches(client.categories(kind, token),
          (rows) => store.writeCategories(account, generation, kind, rows), checkSession);
        final count = await _batches(client.items(kind, token),
          (rows) => store.writeItems(account, generation, kind, rows), checkSession);
        // Empty formerly populated sections require independent confirmation.
        if (count == 0 && previous != null &&
            await store.count(account, previous, kind) > 0) {
          throw StateError('Unexpected empty catalog section');
        }
        total += count;
      }
      if (total == 0 || await activeAccount() != account ||
          await client.readToken() != token) {
        throw StateError('Incomplete or changed subscription');
      }
      await store.publish(account, generation);
    } catch (_) {
      await store.discard(account, generation);
      rethrow;
    }
    // The active snapshot is already committed; cleanup failure must not
    // misreport a successful refresh as failed.
    if (previous != null) {
      try { await store.discard(account, previous); } catch (_) {}
    }
  }
}
