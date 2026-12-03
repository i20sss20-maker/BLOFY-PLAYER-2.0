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

  Future<void> _refresh(String account) async {
    if (account.isEmpty || await activeAccount() != account) {
      throw StateError('No active subscription');
    }
    final token = await client.readToken();
    if (token == null || token.isEmpty) throw StateError('No authorized session');
    final generation = '${DateTime.now().microsecondsSinceEpoch}-${Random.secure().nextInt(1 << 30)}';
    final previous = await store.current(account);
    var total = 0;
    try {
      for (final kind in CatalogKind.values) {
        await store.writeCategories(account, generation, kind,
          await client.categories(kind, token));
        final rows = await client.items(kind, token);
        // Empty formerly populated sections require independent confirmation.
        if (rows.isEmpty && previous != null &&
            await store.count(account, previous, kind) > 0) {
          throw StateError('Unexpected empty catalog section');
        }
        await store.writeItems(account, generation, kind, rows);
        total += rows.length;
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
