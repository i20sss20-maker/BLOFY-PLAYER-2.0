/* BLOFY STREAM application shell only — never cache subscriptions, media or API.
 * Network-first ensures freshly deployed app assets appear immediately.
 * Offline copies allow the interface to open; protected content still needs auth.
 */
const CACHE_NAME='blofy-stream-shell-v25';
const SHELL_VERSION='56.0.9-smart-r20';
const VERSIONED=['/app.js','/profile-transfer.js','/playback-acceptance.js','/styles.css'];
function shellCacheKey(path){return path+(VERSIONED.indexOf(path)>=0?'?v='+SHELL_VERSION:'')}
const SHELL=['/','/app.js','/profile-transfer.js','/playback-acceptance.js','/styles.css','/stream-icon.svg','/apple-touch-icon.png','/icon-192.png','/icon-512.png','/manifest.webmanifest'];
self.addEventListener('install',function(event){
 event.waitUntil((async function(){
  const cache=await caches.open(CACHE_NAME);
  await Promise.all(SHELL.map(async function(path){
   try{
    const key=shellCacheKey(path);
    const response=await fetch(key,{cache:'no-store',credentials:'same-origin'});
    if(!response.ok)throw Error('shell_asset_unavailable');
    await cache.put(key,response)
   }catch(e){throw e}
  }));
  // Keep the previous active shell if any required asset fails installation.
  await self.skipWaiting()
 })())
});
self.addEventListener('activate',function(event){
 event.waitUntil((async function(){
  const names=await caches.keys();
  await Promise.all(names.filter(function(name){return name.indexOf('blofy-stream-shell-')===0&&name!==CACHE_NAME})
   .map(function(name){return caches.delete(name)}));
  await self.clients.claim()
 })())
});
self.addEventListener('fetch',function(event){
 const request=event.request;
 if(request.method!=='GET')return;
 const url=new URL(request.url);
 if(url.origin!==self.location.origin)return;
 if(SHELL.indexOf(url.pathname)<0)return; // Explicitly exclude /api, /vendor and video.
 event.respondWith((async function(){
  const cache=await caches.open(CACHE_NAME);
  try{
   const fresh=await fetch(request,{cache:'no-store'});
   // Keep the installed offline shell immutable until a new worker installs.
   return fresh
  }catch(e){
   const key=shellCacheKey(url.pathname);
   const cached=(!url.search||url.pathname+url.search===key)?await cache.match(key):null;
   return cached||new Response('BLOFY STREAM is offline',{status:503,headers:{'Content-Type':'text/plain; charset=utf-8'}})
  }
 })())
});
