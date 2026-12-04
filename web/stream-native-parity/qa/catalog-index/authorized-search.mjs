// Integration boundary for the future central catalog API.
// Never register this as an HTTP handler without a trusted entitlement adapter.
// The client cannot choose scope, source revision, or hydration authority.
import {searchCatalogIndex} from './index.mjs';
const kinds=new Set(['live','movie','series']);
function validGrant(g){
 return !!g&&g.active===true&&typeof g.scope==='string'&&/^[a-f0-9]{64}$/.test(g.scope)&&
 typeof g.revision==='string'&&/^[A-Za-z0-9_.:-]{1,128}$/.test(g.revision);
}
function id(kind,row){return String((kind==='series'?row?.series_id:row?.stream_id)??row?.id??'')}
export function createAuthorizedCatalogSearch({db,authorize,hydrate,lookup=searchCatalogIndex}){
 if(!db||typeof authorize!=='function'||typeof hydrate!=='function'||typeof lookup!=='function')throw Error('catalog_authority_required');
 return async function search({session,kind,query,category='',offset=0,limit=48,signal}={}){
  if(!kinds.has(kind)||typeof query!=='string'||query.length>75||!Number.isSafeInteger(offset)||offset<0||offset>1000||
     !Number.isSafeInteger(limit)||limit<1||limit>48||typeof category!=='string'||!/^[0-9]{0,18}$/.test(category))return {status:400,error:'invalid_search_request'};
  if(signal?.aborted)return {status:499,error:'catalog_cancelled'};
  try{
   const grant=await authorize({session,signal});
   if(!validGrant(grant))return {status:401,error:'activation_required'};
   const same=async()=>{const next=await authorize({session,signal});return validGrant(next)&&next.scope===grant.scope&&next.revision===grant.revision};
   const page=await lookup(db,{scope:grant.scope,revision:grant.revision,kind,query,category,offset,limit});
   if(signal?.aborted)return {status:499,error:'catalog_cancelled'};
   if(!page||!Array.isArray(page.items)||page.items.length>limit||page.nextOffset!==offset+page.items.length||typeof page.hasMore!=='boolean')throw Error('invalid_index_page');
   const ids=page.items.map(x=>String(x.item_id));
   if(ids.some(x=>!/^[1-9][0-9]{0,14}$/.test(x))||new Set(ids).size!==ids.length)throw Error('invalid_index_identity');
   if(!await same())return {status:409,error:'catalog_authority_changed'};
   const rows=ids.length?await hydrate({session,kind,ids,scope:grant.scope,revision:grant.revision,signal}):[];
   if(!Array.isArray(rows)||rows.length!==ids.length)throw Error('catalog_hydration_incomplete');
   const byId=new Map(rows.map(row=>[id(kind,row),row]));
   if(byId.size!==ids.length||ids.some(x=>!byId.has(x)))throw Error('catalog_hydration_mismatch');
   // The authoritative adapter must return the ordinary safe catalog DTO,
   // not provider credentials or raw source records.
   if(signal?.aborted)return {status:499,error:'catalog_cancelled'};
   if(!await same())return {status:409,error:'catalog_authority_changed'};
   if(signal?.aborted)return {status:499,error:'catalog_cancelled'};
   return {status:200,payload:{kind,items:ids.map(x=>byId.get(x)),hasMore:page.hasMore,nextOffset:page.nextOffset}};
  }catch(e){
   if(signal?.aborted)return {status:499,error:'catalog_cancelled'};
   return {status:503,error:e?.message==='catalog_index_not_ready'?'catalog_index_not_ready':'catalog_index_unavailable'};
  }
 };
}
