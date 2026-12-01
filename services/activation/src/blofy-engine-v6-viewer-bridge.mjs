import {createHmac} from 'node:crypto';
const ORIGINS=Object.freeze({hostbrr:'https://media2.blofyplayer.com',linode:'https://media.blofyplayer.com'});
const UUID=/^[a-f0-9]{8}-[a-f0-9]{4}-[1-8][a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/i;
const secret=s=>typeof s==='string'&&/^[A-Za-z0-9_-]{32,128}$/.test(s);
const flags=['BLOFY_V6_ORIGIN_OWNER_READ','BLOFY_RELAY_ENGINE_OWNERSHIP','BLOFY_RELAY_OWNER_ROUTING','BLOFY_ENGINE_RELAY_HOLDS','BLOFY_ENGINE_LEGACY_INGRESS_GATE','BLOFY_STREAM_RELAY_EXTERNAL_CUTOVER'];
export function v6ViewerPilotSelected(accountId,env=process.env){
 return env.BLOFY_V6_EDGE_VIEWER_PILOT==='1'&&UUID.test(String(accountId||''))&&
  String(accountId).toLowerCase()===String(env.BLOFY_V6_EDGE_VIEWER_ACCOUNT_ID||'').toLowerCase();
}
export function isV6PrivateViewerTarget(value){
 try{const u=new URL(value);return Object.values(ORIGINS).includes(u.origin)&&
  !u.username&&!u.password&&!u.search&&!u.hash&&/^\/internal\/v6\/viewer\/[a-f0-9]{64}$/.test(u.pathname)}
 catch{return false}
}
async function readSmall(response){
 if(!response.body)throw Error('v6_registry_response');
 const r=response.body.getReader(),chunks=[];let count=0;
 try{for(;;){const p=await r.read();if(p.done)break;count+=p.value.byteLength;
  if(count>512)throw Error('v6_registry_response');chunks.push(Buffer.from(p.value))}
  return JSON.parse(Buffer.concat(chunks).toString('utf8'));
 }finally{void r.cancel().catch(()=>{});try{r.releaseLock()}catch{}}
}
// Called ONLY after existing account, catalog and licensed source checks.
// Never return credentials, tokens or private URLs in a customer response.
export async function issueV6PrivateViewer({accountId,licensedSourceId,gatewayId,sourceUrl,
 providerMaxConcurrentFeeds,approvedProviderRedirect=false},{env=process.env,
 readApprovedSource,readOwner,fetchImpl=fetch,clock=Date.now}={}){
 if(!v6ViewerPilotSelected(accountId,env)||!flags.every(k=>env[k]==='1')||
  !UUID.test(String(licensedSourceId||''))||!/^([1-9][0-9]{0,19})$/.test(String(gatewayId))||
  typeof sourceUrl!=='string'||sourceUrl.length>2400||
  !Number.isSafeInteger(providerMaxConcurrentFeeds)||providerMaxConcurrentFeeds<1||
  providerMaxConcurrentFeeds>64||typeof approvedProviderRedirect!=='boolean'||
  typeof readApprovedSource!=='function'||typeof readOwner!=='function')throw Error('v6_viewer_not_ready');
 const approved=await readApprovedSource();
 if(approved!==licensedSourceId)throw Error('v6_source_unapproved');
 const owner=await readOwner(approved);
 const now=clock();
 if(owner?.ok!==true||owner.mode!=='active'||!Object.hasOwn(ORIGINS,owner.engineId)||
  !Number.isSafeInteger(owner.epoch)||owner.epoch<1||!Number.isSafeInteger(now)||
  !Number.isSafeInteger(owner.observedAt)||owner.observedAt>now||now-owner.observedAt>3000)
  throw Error('v6_owner_unavailable');
 const edge=owner.engineId==='hostbrr'?'linode':'hostbrr';
 const gatewaySecret=env.BLOFY_V6_GATEWAY_REGISTRY_TOKEN;
 const viewerKey=env[edge==='hostbrr'?'BLOFY_V6_HOSTBRR_VIEWER_KEY':'BLOFY_V6_LINODE_VIEWER_KEY'];
 if(!secret(gatewaySecret)||!secret(viewerKey)||gatewaySecret===viewerKey||
  [gatewaySecret,viewerKey].includes(env.BLOFY_STREAM_RELAY_SHARED_TOKEN))throw Error('v6_viewer_keys_invalid');
 const r=await fetchImpl(ORIGINS[owner.engineId]+'/internal/v6/catalog-register',{
  method:'POST',redirect:'error',signal:AbortSignal.timeout(6000),
  headers:{authorization:'Bearer '+gatewaySecret,'content-type':'application/json',accept:'application/json'},
  body:JSON.stringify({licensedSourceId,gatewayId:String(gatewayId),sourceUrl,
    providerMaxConcurrentFeeds,approvedProviderRedirect,epoch:owner.epoch})});
 if(r.status!==201){void r.body?.cancel().catch(()=>{});throw Error('v6_registry_denied')}
 const data=await readSmall(r);
 if(data?.ok!==true||data.epoch!==owner.epoch||typeof data.content!=='string'||
  !/^[a-f0-9]{64}$/.test(data.content)||Object.keys(data).sort().join(',')!=='content,epoch,ok')
  throw Error('v6_registry_response');
 // Confirm no owner change during registration. Do not reroute automatically.
 const fresh=await readOwner(approved),at=clock();
 if(fresh?.ok!==true||fresh.mode!=='active'||fresh.engineId!==owner.engineId||
  fresh.epoch!==owner.epoch||!Number.isSafeInteger(fresh.observedAt)||
  fresh.observedAt>at||at-fresh.observedAt>3000)throw Error('v6_owner_changed');
 const expires=at+25000;
 const sig=createHmac('sha256',viewerKey).update(JSON.stringify(['blofy-v6-viewer',edge,data.content,expires])).digest('hex');
 return Object.freeze({url:ORIGINS[edge]+'/internal/v6/viewer/'+data.content,viewerGrant:expires+'.'+sig});
}

// Choose the existing owner-pinned shared relay BEFORE any V6 registration,
// ticket or media request. Never retry a possibly admitted stream. Optional
// pilot only; unknown health is not an outage and fails closed.
export async function selectV6ViewerDelivery({accountId,sourceId},{env=process.env,
 readApprovedSource,readOwner,readHealth,clock=Date.now}={}){
 if(!v6ViewerPilotSelected(accountId,env))return 'shared';
 if(env.BLOFY_V6_OWNER_ONLY_ON_EDGE_FAILURE!=='1')return 'edge';
 if(!flags.every(k=>env[k]==='1')||!UUID.test(String(sourceId||''))||
  [readApprovedSource,readOwner,readHealth].some(x=>typeof x!=='function'))throw Error('v6_route_not_ready');
 const valid=(o,now)=>o?.ok===true&&o.mode==='active'&&Object.hasOwn(ORIGINS,o.engineId)&&
  Number.isSafeInteger(o.epoch)&&o.epoch>0&&Number.isSafeInteger(o.observedAt)&&
  o.observedAt<=now&&now-o.observedAt<=3000;
 if(await readApprovedSource()!==sourceId)throw Error('v6_source_unapproved');
 const before=await readOwner(sourceId);
 if(!valid(before,clock()))throw Error('v6_owner_unavailable');
 const start=clock(),health=await readHealth(),end=clock();
 if(end<start||end-start>7000)throw Error('v6_health_unavailable');
 const peer=before.engineId==='hostbrr'?'linode':'hostbrr';
 const after=await readOwner(sourceId);
 if(!valid(after,clock())||after.engineId!==before.engineId||after.epoch!==before.epoch||
  await readApprovedSource()!==sourceId)throw Error('v6_owner_changed');
 if(health?.[before.engineId]?.ok!==true)throw Error('v6_origin_unavailable');
 if(health?.[peer]?.ok===true)return 'edge';
 if(health?.[peer]?.ok===false)return 'shared';
 throw Error('v6_edge_health_unknown');
}

// Share concurrent on-demand reachability checks across viewers; never cache
// source ownership, provider release, subscriber permission or media grants.
// No timer is created until a caller requests a health observation.
export function createV6DeliveryHealthReader({readPair,clock=()=>performance.now(),maxAgeMs=1000,timeoutMs=6500}={}){
 if(typeof readPair!=='function'||typeof clock!=='function'||
  !Number.isInteger(maxAgeMs)||maxAgeMs<0||maxAgeMs>1000||
  !Number.isInteger(timeoutMs)||timeoutMs<100||timeoutMs>6500)throw Error('v6_delivery_health_config');
 let cached=null,pending=null;
 return function read(){
  const now=clock();
  if(cached&&now>=cached.started&&now-cached.started<=maxAgeMs)return Promise.resolve(cached.value);
  cached=null;
  if(pending)return pending;
  const started=now;
  let timer;
  const work=Promise.resolve().then(readPair).catch(()=>null);
  pending=Promise.race([work,new Promise(resolve=>{timer=setTimeout(()=>resolve(null),timeoutMs)})])
   .then(report=>{
    const value=Object.freeze(Object.fromEntries(['hostbrr','linode'].flatMap(id=>
     typeof report?.[id]?.ok==='boolean'?[[id,Object.freeze({ok:report[id].ok})]]:[])));
    const ended=clock();
    if(Object.keys(value).length===2&&ended>=started&&ended-started<=maxAgeMs)cached={started,value};
    return value;
   }).finally(()=>{clearTimeout(timer);pending=null});
  return pending;
 };
}
