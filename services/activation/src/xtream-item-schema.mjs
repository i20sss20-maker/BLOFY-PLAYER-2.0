// Static definitions only; no user-controlled SQL. Caller owns a transaction
// and the existing Xtream admin advisory migration lock.
const columns = [
  ['custom_name','TEXT'],
  ['custom_category_id','TEXT'],
  ['source_sort_order','INTEGER'],
  ['custom_icon_url','TEXT'],
  ['featured','BOOLEAN NOT NULL DEFAULT FALSE'],
  ['channel_number','INTEGER']
];

export async function ensureXtreamItemPublisherColumns(db) {
  const {rows} = await db.query(
    "SELECT attname FROM pg_catalog.pg_attribute WHERE attrelid = to_regclass($1) AND attnum > 0 AND NOT attisdropped",
    ['blofy_xtream_items']
  );
  const existing = new Set(rows.map(row => row.attname));
  const missing = columns.filter(([name]) => !existing.has(name));
  if (!missing.length) return false;
  // One bounded DDL statement, only for a genuinely missing schema field.
  // The caller rolls back the entire migration on any failure.
  const {rows: settings} = await db.query("SELECT current_setting('lock_timeout') AS value");
  await db.query("SELECT set_config('lock_timeout', $1, true)", ['2s']);
  await db.query('ALTER TABLE blofy_xtream_items ' +
    missing.map(([name, type]) => 'ADD COLUMN IF NOT EXISTS ' + name + ' ' + type).join(', '));
  await db.query("SELECT set_config('lock_timeout', $1, true)", [settings[0].value]);
  return true;
}
