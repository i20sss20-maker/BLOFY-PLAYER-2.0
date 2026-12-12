// Local QA only. No production requests, credentials, real streams or writes.
import {fileURLToPath} from 'node:url';
const base=new URL('./',import.meta.url);
const profileKey='1'.repeat(24);
const cats=Array.from({length:20},(_,i)=>({category_id:String(i+1),category_name:'تصنيف تجريبي '+(i+1)}));
const rows=Object.fromEntries(['live','movie','series'].map(kind=>[kind,Array.from({length:720},(_,i)=>{
 const id=String(i+1),name=(kind==='movie'?'فيلم':kind==='series'?'مسلسل':'قناة')+' تجريبي '+id;
 return {stream_id:id,series_id:id,name,category_id:String(i%20+1),container_extension:kind==='live'?'ts':'mp4',added:String(1700000000+i),year:2026,imdb_rating:'8.1',tmdb_rating:'7.6',genre:'دراما'};
})]));
const assets=new Set(['index.html','app.js','profile-transfer.js','playback-acceptance.js','styles.css','manifest.webmanifest','stream-icon.svg','apple-touch-icon.png','icon-192.png','icon-512.png','fonts/IBMPlexSansArabic-Regular.ttf','fonts/IBMPlexSansArabic-SemiBold.ttf']);
const mime={html:'text/html; charset=utf-8',js:'application/javascript; charset=utf-8',css:'text/css; charset=utf-8',webmanifest:'application/manifest+json',svg:'image/svg+xml',png:'image/png',ttf:'font/ttf'};
const response=(body,status=200)=>Response.json(body,{status,headers:{'Cache-Control':'no-store'}});
const server=Bun.serve({hostname:'127.0.0.1',port:Number(process.env.BLOFY_QA_PORT||8731),async fetch(req){
 const u=new URL(req.url),p=u.pathname;
 if(p==='/api/session')return response({ok:true,active:true,profileKey,expiresAt:Date.now()+86400000,daysRemaining:1});
 if(p==='/api/login-modes')return response({direct:false,external:false,savedLogins:false});
 if(p==='/api/page'){
  const kind=u.searchParams.get('kind'),category=u.searchParams.get('category_id'),query=u.searchParams.get('query'),offset=Math.max(0,Number(u.searchParams.get('offset'))||0),limit=Math.min(100,Math.max(1,Number(u.searchParams.get('limit'))||36));
  let list=rows[kind];if(!list)return response({error:'invalid_kind'},400);
  if(category)list=list.filter(x=>x.category_id===category);
  if(query)list=list.filter(x=>x.name.includes(query));
  const items=list.slice(offset,offset+limit),nextOffset=offset+items.length;
  return response({items,hasMore:nextOffset<list.length,nextOffset,total:list.length});
 }
 if(p==='/api/catalog'){
  const action=u.searchParams.get('action')||'';
  if(action.endsWith('_categories'))return response(cats);
  if(action==='get_blofy_catalog_version')return response({version:'local-qa'});
  if(action==='get_vod_info'||action==='get_series_info'){
   const kind=action==='get_vod_info'?'movie':'series',id=u.searchParams.get(kind==='movie'?'vod_id':'series_id'),item=rows[kind].find(x=>x.stream_id===id);
   if(!item)return response({error:'missing'},404);
   return response({info:{...item,plot:'محتوى تجريبي محلي فقط، لا يتصل بأي اشتراك حقيقي.',cast:'',rating:'8.1'},movie_data:item,episodes:{}});
  }
  if(action==='get_short_epg')return response({epg_listings:[]});
  return response([]);
 }
 if(p==='/health')return response({ok:true,mode:'local-fixtures-only'});
 if(p.startsWith('/api/'))return response({error:'local_fixture_media_disabled'},503);
 const file=p==='/'?'index.html':p.slice(1);
 if(!assets.has(file))return new Response('Not found',{status:404});
 const asset=Bun.file(new URL(file,base));if(!await asset.exists())return new Response('Not found',{status:404});
 return new Response(asset,{headers:{'Content-Type':mime[file.split('.').pop()]||'application/octet-stream','Cache-Control':'no-store','Content-Security-Policy':"default-src 'self' data: blob:; script-src 'self'; style-src 'self' 'unsafe-inline'; connect-src 'self'; media-src 'none'; object-src 'none'; frame-ancestors 'none'"}});
}});
console.log('BLOFY LOCAL QA ONLY: http://127.0.0.1:'+server.port+' (synthetic catalog; no live streaming or real accounts)');
