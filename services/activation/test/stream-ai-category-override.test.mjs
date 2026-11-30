import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {ensureXtreamItemPublisherColumns} from '../src/xtream-item-schema.mjs';
test('AI approved item category remains pinned across provider imports',async()=>{
 const code=await readFile(new URL('../src/xtream-admin-hook.mjs',import.meta.url),'utf8');
 assert.match(code,/await ensureXtreamItemPublisherColumns\(client\)/);
 const ddl=[];
 await ensureXtreamItemPublisherColumns({async query(sql){
  if(sql.startsWith('SELECT current_setting'))return {rows:[{value:'0'}]};
  if(sql.startsWith('ALTER TABLE'))ddl.push(sql);
  return {rows:[]};
 }});
 assert.equal(ddl.length,1);
 assert.match(ddl[0],/ADD COLUMN IF NOT EXISTS custom_category_id TEXT\b/);
 assert.match(code,/category_id=COALESCE\(blofy_xtream_items\.custom_category_id,EXCLUDED\.category_id\)/);
 assert.match(code,/SET category_id=\$4,custom_category_id=\$4,updated_at=NOW\(\)/);
 assert.match(code,/i\.category_id IS NOT DISTINCT FROM \$5/);
 assert.match(code,/stream_ai_plan_conflict/);
});
