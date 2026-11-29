import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {Script} from 'node:vm';

const js=readFileSync(new URL('../web/blofy-one-operations.js',import.meta.url),'utf8');
const html=readFileSync(new URL('../web/blofy-one.html',import.meta.url),'utf8');
const start=js.indexOf('  async function createQaBatch(');
const end=js.indexOf('  // End of createQaBatch',start);
assert.ok(start>=0&&end>start);
const createQaBatch=new Script(js.slice(start,end)+'\ncreateQaBatch').runInNewContext({URL});
const state=()=>({phase:'start',rows:[],pending:[],uncertainVoucher:null});
const codes=(base)=>Array.from({length:15},(_,i)=>({code:String(base+i)}));
function fixture(failAt=-1){
  const calls=[];
  const call=async(path,options)=>{
    calls.push({path,...options});
    const b=options.body;
    if(b.channel)return {ok:true,items:codes(b.channel==='app'?10000000:20000000)};
    if(calls.length===failAt)throw Error('uncertain response');
    return {ok:true,manualActivation:true,credentials:{serverUrl:'https://y.blofyplayer.com:443',username:'qa-'+calls.length,password:'fixture-pass'}};
  };
  return {calls,call};
}
test('owner issuance page exposes dedicated QA controls; operations script parses',()=>{
  for(const id of ['one-qa-create','one-qa-download','one-qa-recovery','one-qa-clear'])
    assert.ok(html.includes('id="'+id+'"'));
  assert.doesNotThrow(()=>new Script(js));
  assert.match(js,/if\(issuing\|\|qaIssuing/);
});
test('creates exactly 15 stream and 15 Xtream cases with normal issuance and one-day scope',async()=>{
  const f=fixture(),s=state();
  await createQaBatch(f.call,'QA-fixture',s,()=>{},()=>true);
  assert.equal(s.phase,'complete');
  assert.equal(s.rows.length,30);
  assert.equal(s.rows.filter(x=>x.mode==='code').length,15);
  assert.equal(s.rows.filter(x=>x.mode==='xtream').length,15);
  assert.equal(s.rows[15].host,'https://y.blofyplayer.com:443');
  assert.equal(s.pending.length,0);
  assert.equal(f.calls.length,17);
  for(const c of f.calls.slice(0,2)){
    assert.equal(c.body.quantity,15);
    assert.equal(c.body.durationDays,1);
    assert.equal(c.body.maxConnections,1);
    assert.ok(c.body.label.startsWith('QA-fixture'));
  }
  for(const c of f.calls.slice(2)){
    assert.equal(c.body.confirmActivation,true);
    assert.ok(c.path.endsWith('/activate-xtream'));
  }
});
test('ambiguous activation stops immediately, retains confirmed rows and recovery voucher',async()=>{
  const f=fixture(5),s=state();
  await assert.rejects(createQaBatch(f.call,'QA-fixture',s,()=>{},()=>true));
  assert.equal(f.calls.length,5);
  assert.equal(s.rows.length,17);
  assert.equal(s.pending.length,13);
  assert.equal(s.uncertainVoucher,'20000002');
});
test('cancellation performs no further issuance calls',async()=>{
  const f=fixture(),s=state();
  await assert.rejects(createQaBatch(f.call,'QA-fixture',s,()=>{},()=>f.calls.length<1));
  assert.equal(f.calls.length,1);
  assert.equal(s.rows.length,15);
});
