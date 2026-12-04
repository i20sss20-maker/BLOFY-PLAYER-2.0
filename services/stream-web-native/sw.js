// Cache only immutable-in-release, public UI resources. Never cache API,
// media, cookies, account responses, AI, artwork or provider URLs.
const CACHE="blofy-native-shell-20261204-r11";
const STATIC=["/index.html","/manifest.webmanifest","/offline-key.json",
 "/src/app.mjs","/src/api.mjs","/src/design.css","/src/screens.css","/src/downloads.mjs","/src/focus-preview.mjs","/src/local-profile.mjs","/src/native-layout.mjs","/src/playback-policy.mjs","/src/tracks.mjs","/src/offline-access.mjs","/src/chat-context.mjs","/src/home-rows.mjs","/src/i18n.mjs",
 "/assets/logo.svg","/assets/home.svg","/assets/live.svg","/assets/movie.svg","/assets/series.svg","/assets/collections.svg","/assets/downloads.svg","/assets/search.svg","/assets/ai.svg","/assets/settings.svg",
 "/assets/fonts/IBMPlexSansArabic-Regular.ttf","/assets/fonts/IBMPlexSansArabic-SemiBold.ttf"];
const allowed=new Set(STATIC);
self.addEventListener("install",event=>event.waitUntil((async()=>{
 const cache=await caches.open(CACHE);
 await cache.addAll(STATIC.map(url=>new Request(url,{cache:"reload",credentials:"omit",redirect:"error"})));
})()));
self.addEventListener("activate",event=>event.waitUntil((async()=>{
 for(const name of await caches.keys())if(name.startsWith("blofy-native-shell-")&&name!==CACHE)await caches.delete(name);
 await self.clients.claim();
})()));
self.addEventListener("fetch",event=>{
 const request=event.request,url=new URL(request.url);
 if(request.method!=="GET"||url.origin!==self.location.origin||url.search)return;
 const navigation=request.mode==="navigate"&&url.pathname==="/";
 if(!navigation&&!allowed.has(url.pathname))return;
 const path=navigation?"/index.html":url.pathname;
 event.respondWith((async()=>{
  const cache=await caches.open(CACHE),cached=await cache.match(path);
  return cached||fetch(request);
 })());
});
