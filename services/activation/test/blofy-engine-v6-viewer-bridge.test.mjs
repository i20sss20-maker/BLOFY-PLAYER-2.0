import test from 'node:test';
import assert from 'node:assert/strict';
import {createHmac} from 'node:crypto';
import {issueV6PrivateViewer,v6ViewerPilotSelected,isV6PrivateViewerTarget} from '../src/blofy-engine-v6-viewer-bridge.mjs';
const account='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',source='bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb',content='c'.repeat(64);
const env={BLOFY_V6_EDGE_VIEWER_PILOT:'1',BLOFY_V6_EDGE_VIEWER_ACCOUNT_ID:account,
 BLOFY_V6_ORIGIN_OWNER_READ:'1',BLOFY_RELAY_ENGINE_OWNERSHIP:'1',BLOFY_RELAY_OWNER_ROUTING:'1',
 BLOFY_ENGINE_RELAY_HOLDS:'1',BLOFY_ENGINE_LEGACY_INGRESS_GATE:'1',BLOFY_STREAM_RELAY_EXTERNAL_CUTOVER:'1',
 BLOFY_V6_GATEWAY_REGISTRY_TOKEN:'g'.repeat(40),BLOFY_V6_LINODE_VIEWER_KEY:'l'.repeat(40),
 BLOFY_V6_HOSTBRR_VIEWER_KEY:'h'.repeat(40)};
const item={accountId:account,licensedSourceId:source,gatewayId:'42',sourceUrl:'https://licensed.example/live/account/secret/42.ts',
 providerMaxConcurrentFeeds:5,approvedProviderRedirect:true};
const owner={ok:true,mode:'active',engineId:'hostbrr',epoch:7,observedAt:9900};
const setup=overrides=>({env,readApprovedSource:async()=>source,readOwner:async()=>owner,clock:()=>10000,
 fetchImpl:async(url,opts)=>{
  assert.equal(url,'https://media2.blofyplayer.com/internal/v6/catalog-register');
  assert.equal(opts.redirect,'error');assert.equal(opts.headers.authorization,'Bearer '+env.BLOFY_V6_GATEWAY_REGISTRY_TOKEN);
  assert.deepEqual(JSON.parse(opts.body),{licensedSourceId:source,gatewayId:'42',sourceUrl:item.sourceUrl,
   providerMaxConcurrentFeeds:5,approvedProviderRedirect:true,epoch:7});
  return new Response(JSON.stringify({ok:true,content,epoch:7}),{status:201});
 },...overrides});
test('V6 bridge preserves authorized gateway ID and issues only an internal edge capability',async()=>{
 const out=await issueV6PrivateViewer(item,setup());
 assert.equal(out.url,'https://media.blofyplayer.com/internal/v6/viewer/'+content);
 const expected=createHmac('sha256',env.BLOFY_V6_LINODE_VIEWER_KEY).update(JSON.stringify(['blofy-v6-viewer','linode',content,35000])).digest('hex');
 assert.equal(out.viewerGrant,'35000.'+expected);
 assert.equal(isV6PrivateViewerTarget(out.url),true);
 assert.equal(isV6PrivateViewerTarget(out.url+'?token=x'),false);
 assert.equal(isV6PrivateViewerTarget('https://evil.example/internal/v6/viewer/'+content),false);
 assert.equal(JSON.stringify(out).includes(item.sourceUrl),false);
});
test('V6 bridge disabled, out-of-scope and stale owner never register',async()=>{
 let calls=0;const fetchImpl=async()=>{calls++;throw Error('unexpected')};
 assert.equal(v6ViewerPilotSelected(account,{}),false);
 for(const opts of [{env:{...env,BLOFY_ENGINE_RELAY_HOLDS:'0'}},{readApprovedSource:async()=>account},
  {readOwner:async()=>({...owner,observedAt:100})},{readOwner:async()=>({...owner,mode:'draining'})}]){
  await assert.rejects(issueV6PrivateViewer(item,setup({...opts,fetchImpl})));
 }
 await assert.rejects(issueV6PrivateViewer({...item,accountId:source},setup({fetchImpl})));
 assert.equal(calls,0);
});
test('V6 bridge fails closed on owner change during registration',async()=>{
 let reads=0;
 await assert.rejects(issueV6PrivateViewer(item,setup({readOwner:async()=>({...owner,epoch:++reads===1?7:8})})),/v6_owner_changed/);
});

import {selectV6ViewerDelivery} from '../src/blofy-engine-v6-viewer-bridge.mjs';
test('V6 outage delivery selects committed owner shared path before admission only with explicit peer failure',async()=>{
 const sourceId='12345678-1234-4234-8234-123456789abc',accountId='22345678-1234-4234-8234-123456789abc';
 const env=Object.fromEntries(['BLOFY_V6_ORIGIN_OWNER_READ','BLOFY_RELAY_ENGINE_OWNERSHIP','BLOFY_RELAY_OWNER_ROUTING','BLOFY_ENGINE_RELAY_HOLDS','BLOFY_ENGINE_LEGACY_INGRESS_GATE','BLOFY_STREAM_RELAY_EXTERNAL_CUTOVER','BLOFY_V6_EDGE_VIEWER_PILOT','BLOFY_V6_OWNER_ONLY_ON_EDGE_FAILURE'].map(k=>[k,'1']));
 env.BLOFY_V6_EDGE_VIEWER_ACCOUNT_ID=accountId;
 const owner={ok:true,mode:'active',engineId:'linode',epoch:9,observedAt:10000};
 const args={accountId,sourceId};
 const deps={env,clock:()=>10000,readApprovedSource:async()=>sourceId,readOwner:async()=>owner,
  readHealth:async()=>({hostbrr:{ok:false},linode:{ok:true}})};
 assert.equal(await selectV6ViewerDelivery(args,deps),'shared');
 assert.equal(await selectV6ViewerDelivery(args,{...deps,readHealth:async()=>({hostbrr:{ok:true},linode:{ok:true}})}),'edge');
 await assert.rejects(selectV6ViewerDelivery(args,{...deps,readHealth:async()=>({linode:{ok:true}})}),/edge_health_unknown/);
 await assert.rejects(selectV6ViewerDelivery(args,{...deps,readHealth:async()=>({hostbrr:{ok:false},linode:{ok:false}})}),/origin_unavailable/);
 let reads=0;
 await assert.rejects(selectV6ViewerDelivery(args,{...deps,readOwner:async()=>++reads===1?owner:{...owner,epoch:10}}),/owner_changed/);
 assert.equal(await selectV6ViewerDelivery(args,{...deps,env:{...env,BLOFY_V6_OWNER_ONLY_ON_EDGE_FAILURE:'0'},readHealth:async()=>{throw Error('must not probe')}}),'edge');
});

import {createV6DeliveryHealthReader} from '../src/blofy-engine-v6-viewer-bridge.mjs';
test('V6 150 simultaneous route health reads share one probe and never reuse stale evidence',async()=>{
 let now=10000,calls=0,finish;
 const read=createV6DeliveryHealthReader({clock:()=>now,readPair:()=>{
  calls++;return new Promise(resolve=>{finish=resolve});
 }});
 const pending=Array.from({length:150},()=>read());
 await Promise.resolve();assert.equal(calls,1);
 finish({hostbrr:{ok:true,secret:'private'},linode:{ok:false}});
 const values=await Promise.all(pending);
 for(const value of values)assert.deepEqual(value,{hostbrr:{ok:true},linode:{ok:false}});
 now+=500;assert.deepEqual(await read(),values[0]);assert.equal(calls,1);
 now+=501;const next=read();await Promise.resolve();assert.equal(calls,2);
 finish({hostbrr:{ok:true}});assert.deepEqual(await next,{hostbrr:{ok:true}});
 const unknown=read();await Promise.resolve();assert.equal(calls,3);
 finish(null);assert.deepEqual(await unknown,{});
});
test('V6 hung delivery health read returns unknown rather than stale route',async()=>{
 const read=createV6DeliveryHealthReader({readPair:()=>new Promise(()=>{}),timeoutMs:100});
 assert.deepEqual(await read(),{});
});
