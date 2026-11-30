import test from 'node:test';
import assert from 'node:assert/strict';
import {ensureXtreamItemPublisherColumns} from '../src/xtream-item-schema.mjs';
const names=['custom_name','custom_category_id','source_sort_order','custom_icon_url','featured','channel_number'];
function fixture(existing, error) {
 const calls=[];
 const db={async query(sql,values){calls.push({sql,values});
  if(sql.startsWith('SELECT attname'))return {rows:existing.map(attname=>({attname}))};
  if(sql.startsWith('SELECT current_setting'))return {rows:[{value:'750ms'}]};
  if(sql.startsWith('ALTER TABLE')&&error)throw error;
  return {rows:[]};
 }};
 return {calls,db};
}
test('existing catalog schema never requests ALTER TABLE', async()=>{
 const f=fixture(names);
 assert.equal(await ensureXtreamItemPublisherColumns(f.db),false);
 assert.equal(f.calls.length,1);
 assert.deepEqual(f.calls[0].values,['blofy_xtream_items']);
});
test('missing fields get one bounded DDL statement and prior timeout is restored',async()=>{
 const f=fixture(names.filter(n=>!['featured','custom_name'].includes(n)));
 assert.equal(await ensureXtreamItemPublisherColumns(f.db),true);
 assert.equal(f.calls.length,5);
 assert.deepEqual(f.calls[2].values,['2s']);
 assert.equal(f.calls[3].sql,'ALTER TABLE blofy_xtream_items ADD COLUMN IF NOT EXISTS custom_name TEXT, ADD COLUMN IF NOT EXISTS featured BOOLEAN NOT NULL DEFAULT FALSE');
 assert.deepEqual(f.calls[4].values,['750ms']);
});
test('lock failure propagates for caller rollback; no success or retry in aborted transaction',async()=>{
 const error=Object.assign(new Error('lock timeout'),{code:'55P03'});
 const f=fixture([],error);
 await assert.rejects(ensureXtreamItemPublisherColumns(f.db),e=>e===error);
 assert.equal(f.calls.length,4);
});

test('fresh schema has every publisher field with original type and defaults',async()=>{
 const f=fixture([]);
 assert.equal(await ensureXtreamItemPublisherColumns(f.db),true);
 assert.equal(f.calls[3].sql,'ALTER TABLE blofy_xtream_items ADD COLUMN IF NOT EXISTS custom_name TEXT, ADD COLUMN IF NOT EXISTS custom_category_id TEXT, ADD COLUMN IF NOT EXISTS source_sort_order INTEGER, ADD COLUMN IF NOT EXISTS custom_icon_url TEXT, ADD COLUMN IF NOT EXISTS featured BOOLEAN NOT NULL DEFAULT FALSE, ADD COLUMN IF NOT EXISTS channel_number INTEGER');
});
