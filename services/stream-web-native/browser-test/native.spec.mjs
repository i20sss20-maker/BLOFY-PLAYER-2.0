import {test,expect} from "@playwright/test";
import {createServer} from "../server.mjs";
import {generateKeyPairSync} from "node:crypto";
import {createOfflineIssuer} from "../offline-issuer.mjs";
const offlineKey=Buffer.from(generateKeyPairSync("ec",{namedCurve:"prime256v1"}).privateKey.export({type:"pkcs8",format:"pem"})).toString("base64");
const issuer=createOfflineIssuer(offlineKey);
import {readFile} from "node:fs/promises";
import {execFileSync} from "node:child_process";
import {mkdtempSync,rmSync} from "node:fs";
import {tmpdir} from "node:os";
import path from "node:path";
let mediaDir;
let server,base;
const session={active:true,profileKey:"a".repeat(24),expiresAt:Date.now()+86400000,daysRemaining:1};
test.beforeAll(async()=>{mediaDir=mkdtempSync(path.join(tmpdir(),"blofy-fixture-"));execFileSync("ffmpeg",["-hide_banner","-loglevel","error","-f","lavfi","-i","testsrc2=size=320x180:rate=25","-f","lavfi","-i","sine=frequency=440:sample_rate=48000","-t","16","-c:v","libx264","-pix_fmt","yuv420p","-g","50","-sc_threshold","0","-c:a","aac","-movflags","+faststart",path.join(mediaDir,"fixture.mp4")]);execFileSync("ffmpeg",["-hide_banner","-loglevel","error","-i",path.join(mediaDir,"fixture.mp4"),"-c","copy","-f","hls","-hls_time","2","-hls_list_size","0","-hls_segment_filename",path.join(mediaDir,"seg-%06d.ts"),path.join(mediaDir,"index.m3u8")]);server=createServer({upstream:"http://127.0.0.1:1",offlineKey});await new Promise(resolve=>server.listen(0,"127.0.0.1",resolve));base="http://127.0.0.1:"+server.address().port;});
test.afterAll(async()=>{if(server)await new Promise(resolve=>{server.close(resolve);server.closeAllConnections();});if(mediaDir)rmSync(mediaDir,{recursive:true,force:true});});
async function assertDecoded(page,video){
 try{
  await expect.poll(()=>video.evaluate(v=>({width:v.videoWidth,progress:v.currentTime>0.5})),{timeout:5000}).toEqual({width:320,progress:true});
 }catch{
  const toggle=page.getByRole("button",{name:"تشغيل أو إيقاف مؤقت"});
  if(await video.evaluate(v=>v.paused))await toggle.click();
  try{await expect.poll(()=>video.evaluate(v=>({width:v.videoWidth,progress:v.currentTime>0.5})),{timeout:10000}).toEqual({width:320,progress:true});}
  catch(error){console.log("MEDIA_DIAGNOSTIC",await video.evaluate(v=>({width:v.videoWidth,time:v.currentTime,readyState:v.readyState,networkState:v.networkState,paused:v.paused,error:v.error?{code:v.error.code,message:v.error.message}:null,mp4Support:v.canPlayType('video/mp4; codecs="avc1.42E01E, mp4a.40.2"'),mseSupport:globalThis.MediaSource?.isTypeSupported('video/mp4; codecs="avc1.42E01E, mp4a.40.2"'),status:document.querySelector(".player > .status")?.textContent})));throw error;}
 }
}
async function fixture(page,loggedIn=true){
 let active=loggedIn;const events=[];
 await page.route("**/api/**",async route=>{
  const u=new URL(route.request().url()),p=u.pathname;
  let data={},status=200;
  if(/^\/api\/download\/(movie|series)\/\d+\.mp4$/.test(p)){const file=await readFile(path.join(mediaDir,"fixture.mp4"));return route.fulfill({status:200,contentType:"video/mp4",headers:{"Content-Length":String(file.length)},body:file});}
  if(p==="/api/native-offline/permit")return route.fulfill({json:issuer.issue(session)});
  if(/^\/api\/media\/(movie|series)\/\d+\.mp4$/.test(p)){
   const file=await readFile(path.join(mediaDir,"fixture.mp4"));const range=/^bytes=(\d+)-(\d*)$/.exec(route.request().headers().range||"");
   if(range){const start=Number(range[1]),end=Math.min(file.length-1,range[2]?Number(range[2]):file.length-1);if(start>=file.length||end<start)return route.fulfill({status:416,headers:{"Content-Range":"bytes */"+file.length}});return route.fulfill({status:206,contentType:"video/mp4",headers:{"Content-Range":"bytes "+start+"-"+end+"/"+file.length,"Accept-Ranges":"bytes","Content-Length":String(end-start+1)},body:file.subarray(start,end+1)});}
   return route.fulfill({status:200,contentType:"video/mp4",headers:{"Content-Length":String(file.length),"Accept-Ranges":"bytes"},body:file});
  }
  const live=/^\/api\/hls\/live\/(\d+)\/ts\/0\/sid-[a-f0-9]{32}\/(index\.m3u8|seg-\d{6}\.ts|stop)$/.exec(p);
  if(live){events.push({channel:live[1],part:live[2]});if(live[2]==="stop")return route.fulfill({json:{ok:true}});const file=await readFile(path.join(mediaDir,live[2]));return route.fulfill({contentType:live[2]==="index.m3u8"?"application/vnd.apple.mpegurl":"video/mp2t",body:file});}
  if(p==="/api/session"){data=active?session:{active:false};status=active?200:401;}
  else if(p==="/api/redeem"){active=true;data={ok:true};}
  else if(p==="/api/direct-login"){const entry=route.request().postDataJSON();events.push({mode:entry.mode,valid:entry.mode==="xtream"?entry.host==="https://provider.example.test"&&entry.username==="fixture"&&entry.password==="fixture-pass":entry.url==="https://provider.example.test/get.php?username=fixture&password=fixture-pass"});active=true;data={ok:true};}
  else if(p==="/api/page"){
   const k=u.searchParams.get("kind"),q=u.searchParams.get("query");
   const items=k==="movie"?[{name:"فيلم الاختبار",stream_id:123,container_extension:"mp4",rating:"8"}]:k==="series"?[{name:"مسلسل الاختبار",series_id:456}]:[{name:"قناة الاختبار",stream_id:789},{name:"قناة ثانية",stream_id:790}];
   data={items:items.filter(x=>!q||x.name.includes(q)),nextOffset:1,hasMore:false};
  }else if(p==="/api/catalog"){
   const a=u.searchParams.get("action");data=a==="get_vod_info"?{info:{plot:"Fixture movie",duration_secs:5400,rating:"8"},movie_data:{container_extension:"mp4"}}:a==="get_series_info"?{info:{plot:"Fixture series"},episodes:{"1":[{id:4567,title:"الحلقة الأولى",container_extension:"mp4"}]}}:[{category_id:"1",category_name:"اختبار"}];
  }else if(p==="/api/native-accounts"){data={accounts:[]};}
  else if(p==="/api/login-modes"){data={direct:true};}
  else {status=503;data={ok:false};}
  await route.fulfill({status,json:data});
 });
 await page.goto(base);return events;
}
test("desktop RTL login, native rail, catalog and search",async({page},info)=>{
 await page.setViewportSize({width:1280,height:720});await fixture(page,false);
 await expect(page.getByRole("button",{name:"ابدأ المشاهدة"})).toBeVisible();
 await page.screenshot({path:info.outputPath("desktop-login.png")});
 await page.getByRole("textbox",{name:"أدخل كود الاشتراك"}).fill("12345678");
 await page.getByRole("button",{name:"ابدأ المشاهدة"}).click();
 await expect(page.getByRole("heading",{name:"أحدث الأفلام"})).toBeVisible();
 const rail=await page.locator(".rail").boundingBox(),main=await page.locator(".main").boundingBox();
 expect(rail.x).toBeGreaterThan(main.x);
 await page.screenshot({path:info.outputPath("desktop-home.png")});
 await page.locator(".rail").getByRole("button",{name:"البحث",exact:true}).click();
 await page.getByRole("searchbox").fill("الاختبار");
 await page.locator(".main").getByRole("button",{name:"بحث",exact:true}).click();
 await expect(page.locator(".main").getByRole("button",{name:"فيلم الاختبار"})).toBeVisible();
 await page.locator(".main").getByRole("button",{name:"فيلم الاختبار"}).click();
 await expect(page.getByText("Fixture movie")).toBeVisible();
 await expect(page.getByRole("button",{name:"شاهد الآن"})).toBeVisible();
 await page.screenshot({path:info.outputPath("desktop-details.png")});
});
test("phone layout and series episode navigation",async({page},info)=>{
 await page.setViewportSize({width:390,height:844});await fixture(page);
 await expect(page.locator(".bottom-nav")).toBeVisible();await expect(page.locator(".rail")).toBeHidden();
 await expect(page.getByRole("heading",{name:"أحدث المسلسلات"})).toBeVisible();
 expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1)).toBe(true);
 await page.screenshot({path:info.outputPath("phone-home.png")});
 await page.locator(".compact-tabs").getByRole("button",{name:"المسلسلات"}).click();
 await page.locator(".main").getByRole("button",{name:"مسلسل الاختبار"}).click();
 await expect(page.getByRole("button",{name:"الحلقة الأولى"})).toBeVisible();
 await page.screenshot({path:info.outputPath("phone-series.png")});
});
test("local HLS library loads without private or external API",async({page})=>{
 await fixture(page);
 const r=await page.request.get(base+"/vendor/hls.min.js");expect(r.status()).toBe(200);
 await page.addScriptTag({url:base+"/vendor/hls.min.js"});
 expect(await page.evaluate(()=>globalThis.Hls?.version)).toBe("1.7.4");
});

test("actual decoded VOD picture and playback progress",async({page},info)=>{
 await page.setViewportSize({width:1280,height:720});await fixture(page);
 await page.locator(".shelf").filter({has:page.getByRole("heading",{name:"أحدث الأفلام",exact:true})}).getByRole("button",{name:"فيلم الاختبار"}).click();
 await page.getByRole("button",{name:"شاهد الآن"}).click();
 const video=page.locator(".player video");
 await assertDecoded(page,video);
 await page.screenshot({path:info.outputPath("decoded-vod.png")});
 await page.locator(".player").getByRole("button",{name:"رجوع"}).click();await expect(video).toHaveCount(0);
});
test("HLS decodes MPEG-TS and stops prior channel before switching",async({page},info)=>{
 test.setTimeout(60000);
 await page.setViewportSize({width:1280,height:720});const events=await fixture(page);
 await page.locator(".rail").getByRole("button",{name:"البث المباشر",exact:true}).click();
 await page.locator(".main").getByRole("button",{name:"قناة الاختبار",exact:true}).click();
 const video=page.locator(".player video");
 await assertDecoded(page,video);
 await page.getByRole("button",{name:"قائمة القنوات"}).click();
 await expect(page.locator(".live-panel").getByRole("combobox",{name:"التصنيفات"})).toBeVisible();
 await page.locator(".live-panel").getByRole("button",{name:"قناة ثانية"}).click();
 await expect.poll(()=>events.findIndex(e=>e.channel==="790"&&e.part==="index.m3u8"),{timeout:15000}).toBeGreaterThan(-1);
 const stop=events.findIndex(e=>e.channel==="789"&&e.part==="stop"),next=events.findIndex(e=>e.channel==="790"&&e.part==="index.m3u8");
 expect(stop).toBeGreaterThan(-1);expect(stop).toBeLessThan(next);
 await assertDecoded(page,video);
 await expect(page.locator(".live-panel")).toBeVisible();
 const panel=page.locator(".live-panel");await panel.getByRole("button",{name:"المزيد",exact:true}).click();await panel.getByRole("button",{name:"إضافة للمفضلة",exact:true}).click();await panel.getByRole("button",{name:"المفضلة",exact:true}).click();await expect(panel.getByRole("button",{name:"قناة ثانية",exact:true})).toBeVisible();await expect(panel.getByRole("button",{name:"قناة الاختبار",exact:true})).toHaveCount(0);
 await panel.getByRole("button",{name:"إزالة من المفضلة",exact:true}).click();await expect(panel.getByText("لا توجد قنوات في هذه القائمة")).toBeVisible();await panel.getByRole("button",{name:"الكل",exact:true}).click();await expect(panel.getByRole("button",{name:"قناة الاختبار",exact:true})).toBeVisible();await page.screenshot({path:info.outputPath("decoded-hls.png")});
});

test("unified code, Xtream and M3U login share the same card at TV and mobile sizes",async({page},info)=>{
 await page.setViewportSize({width:960,height:540});await fixture(page,false);
 const card=page.locator(".login-panel"),tabs=card.locator(".login-methods");
 await expect(tabs.getByRole("button",{name:"الكود",exact:true})).toHaveAttribute("aria-pressed","true");
 await expect(tabs.getByRole("button",{name:"Xtream",exact:true})).toBeVisible();
 await expect(tabs.getByRole("button",{name:"M3U",exact:true})).toBeVisible();
 expect(await page.locator(".login .brand-logo").evaluate(e=>Math.round(e.getBoundingClientRect().height))).toBe(55);
 const original=await card.elementHandle();
 const boxStyle=el=>{const c=getComputedStyle(el);return [c.height,c.borderRadius,c.backgroundColor,c.borderWidth,c.textAlign];};
 const codeStyle=await card.locator(".login-input").evaluate(boxStyle);
 await page.screenshot({path:info.outputPath("compact-login.png")});
 await page.getByRole("button",{name:"Xtream",exact:true}).click();
 await expect(card.getByRole("textbox",{name:"عنوان السيرفر (Host)",exact:true})).toBeVisible();
 await expect(card.getByRole("textbox",{name:"اسم المستخدم",exact:true})).toBeVisible();
 await expect(card.locator('input[type="password"]')).toBeVisible();
 for(const input of await card.locator(".login-input").all())expect(await input.evaluate(boxStyle)).toEqual(codeStyle);
 await expect(card.getByRole("button",{name:"ابدأ المشاهدة",exact:true})).toBeEnabled();
 await expect(tabs.getByRole("button",{name:"Xtream",exact:true})).toHaveAttribute("aria-pressed","true");
 await page.screenshot({path:info.outputPath("xtream-login.png")});
 await card.getByRole("textbox",{name:"اسم المستخدم",exact:true}).fill("fixture-user");
 await tabs.getByRole("button",{name:"M3U",exact:true}).click();
 await expect(card.getByRole("textbox",{name:"رابط القائمة",exact:true})).toBeVisible();
 await expect(card.getByRole("textbox",{name:"اسم المستخدم",exact:true})).toHaveCount(0);
 expect(await original.evaluate(e=>e.isConnected)).toBe(true);
 expect(await card.locator(".login-input").evaluate(boxStyle)).toEqual(codeStyle);
 await page.setViewportSize({width:390,height:844});
 expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1)).toBe(true);
 await page.screenshot({path:info.outputPath("m3u-phone-login.png")});
 await tabs.getByRole("button",{name:"الكود",exact:true}).click();
 await expect(card.getByRole("textbox",{name:"أدخل كود الاشتراك",exact:true})).toBeVisible();
 await expect(card.getByRole("button",{name:"ابدأ المشاهدة",exact:true})).toBeEnabled();
});
test("language can be changed from login and persists across authenticated navigation",async({page},info)=>{
 await page.setViewportSize({width:1280,height:720});await fixture(page,false);
 await page.getByRole("button",{name:"اللغة • العربية / English",exact:true}).click();
 await expect(page.getByRole("button",{name:"Start watching",exact:true})).toBeVisible();
 await expect(page.locator("html")).toHaveAttribute("dir","ltr");
 await page.getByRole("textbox",{name:"Enter subscription code"}).fill("12345678");
 await page.getByRole("button",{name:"Start watching",exact:true}).click();
 await expect(page.getByRole("heading",{name:"Latest movies",exact:true})).toBeVisible();
 await expect(page.locator(".poster strong").getByText("فيلم الاختبار",{exact:true}).first()).toBeVisible();
 const rail=await page.locator(".rail").boundingBox(),main=await page.locator(".main").boundingBox();expect(rail.x).toBeGreaterThan(main.x);
 await page.screenshot({path:info.outputPath("english-home.png")});
 await page.locator(".rail").getByRole("button",{name:"Settings",exact:true}).click();
 await page.getByRole("button",{name:"Language • English / العربية",exact:true}).click();
 await expect(page.getByRole("heading",{name:"أحدث الأفلام",exact:true})).toBeVisible();
 await expect(page.locator("html")).toHaveAttribute("dir","rtl");
});

test.describe("installed offline shell",()=>{
 test.use({serviceWorkers:"allow"});
 test("download a movie, reopen with no network and decode the local file",async({page,context},info)=>{
  test.setTimeout(60000);
  await fixture(page);
  await expect(page.getByRole("heading",{name:"أحدث الأفلام",exact:true})).toBeVisible();
  await page.evaluate(async()=>{await navigator.serviceWorker.ready;});
  await expect.poll(()=>page.evaluate(()=>!!navigator.serviceWorker.controller),{timeout:10000}).toBe(true);
  await expect.poll(()=>page.evaluate(()=>!!localStorage.getItem("blofy_native_offline_permit_v1")),{timeout:10000}).toBe(true);
  await page.locator(".shelf").filter({has:page.getByRole("heading",{name:"أحدث الأفلام",exact:true})}).getByRole("button",{name:"فيلم الاختبار"}).click();
  await page.getByRole("button",{name:"تنزيل",exact:true}).click();
  await expect(page.getByRole("button",{name:"تم التنزيل",exact:true})).toBeVisible({timeout:15000});
  await page.unrouteAll({behavior:"wait"});await context.setOffline(true);
  await page.reload({waitUntil:"domcontentloaded"});
  await expect(page.getByRole("heading",{name:"وضع المشاهدة دون اتصال",exact:true})).toBeVisible({timeout:15000});
  await expect(page.getByText("فيلم الاختبار",{exact:true})).toBeVisible();
  await page.getByRole("button",{name:"مشاهدة",exact:true}).click();
  await assertDecoded(page,page.locator(".player video"));
  await page.screenshot({path:info.outputPath("offline-local-movie.png")});
  expect(await page.evaluate(async()=>{const names=await caches.keys();for(const name of names){const entries=await (await caches.open(name)).keys();if(entries.some(r=>new URL(r.url).pathname.startsWith("/api/")))return false;}return true;})).toBe(true);
 });
});

for(const mode of ["Xtream","M3U"])test("unified "+mode+" form submits only its own fields",async({page})=>{
 const events=await fixture(page,false);
 await page.getByRole("button",{name:mode,exact:true}).click();
 const submit=page.getByRole("button",{name:"ابدأ المشاهدة",exact:true});
 await expect(submit).toBeEnabled();
 if(mode==="Xtream"){
  await page.getByRole("textbox",{name:"عنوان السيرفر (Host)",exact:true}).fill("https://provider.example.test");
  await page.getByRole("textbox",{name:"اسم المستخدم",exact:true}).fill("fixture");
  await page.locator('input[type="password"]').fill("fixture-pass");
 }else await page.getByRole("textbox",{name:"رابط القائمة",exact:true}).fill("https://provider.example.test/get.php?username=fixture&password=fixture-pass");
 await submit.click();
 await expect(page.getByRole("heading",{name:"أحدث الأفلام",exact:true})).toBeVisible();
 expect(events).toContainEqual({mode:mode.toLowerCase(),valid:true});
});

test("left category rail and real embedded live preview with single-session expansion",async({page},info)=>{
 test.setTimeout(60000);await page.setViewportSize({width:1440,height:810});const events=await fixture(page);
 await page.locator(".rail").getByRole("button",{name:"البث المباشر",exact:true}).click();
 const category=page.locator(".category-rail"),channel=page.locator(".catalog-pane"),preview=page.locator(".browser-preview");
 await expect(category.getByRole("button",{name:"اختبار",exact:true})).toBeVisible();
 expect((await category.boundingBox()).x).toBeLessThan((await channel.boundingBox()).x);
 expect((await channel.boundingBox()).x).toBeLessThan((await preview.boundingBox()).x);
 const video=preview.locator("video");await expect(video).toBeVisible({timeout:15000});await assertDecoded(page,video);
 await page.screenshot({path:info.outputPath("native-live-preview.png")});
 await preview.getByRole("button",{name:"ملء الشاشة",exact:true}).click();
 await assertDecoded(page,page.locator(".player:not(.embedded-preview) video"));
 expect(events.some(e=>e.part==="stop")).toBe(true);await expect(page.locator(".player")).toHaveCount(1);
});
test("subscription switch is visible and film categories stay beside posters",async({page})=>{
 await page.setViewportSize({width:1280,height:720});await fixture(page);
 await page.locator(".rail").getByRole("button",{name:"الأفلام",exact:true}).click();
 await expect(page.locator(".category-rail").getByRole("button",{name:"اختبار",exact:true})).toBeVisible();
 expect((await page.locator(".category-rail").boundingBox()).x).toBeLessThan((await page.locator(".catalog-pane").boundingBox()).x);
 await expect(page.locator(".rail")).toBeHidden();
 await page.getByRole("button",{name:"رجوع للرئيسية",exact:true}).click();
 await page.locator(".rail").getByRole("button",{name:"تبديل الاشتراك",exact:true}).click();
 await expect(page.getByRole("button",{name:"إضافة اشتراك آخر",exact:true})).toBeEnabled();
});

test("each media destination uses its own full-width screen and returns to right-side home navigation",async({page},info)=>{
 await page.setViewportSize({width:1440,height:810});await fixture(page);
 for(const [key,label] of [["movie","الأفلام"],["series","المسلسلات"],["live","البث المباشر"]]){
  await page.locator(".rail").getByRole("button",{name:label,exact:true}).click();
  await expect(page.locator(".shell")).toHaveAttribute("data-screen",key);
  await expect(page.locator(".rail")).toBeHidden();
  await expect(page.locator(".category-rail").getByRole("button",{name:"اختبار",exact:true})).toBeVisible();
  expect((await page.locator(".main").boundingBox()).width).toBeGreaterThan(1300);
  await page.screenshot({path:info.outputPath("standalone-"+key+".png")});
  await page.getByRole("button",{name:"رجوع للرئيسية",exact:true}).click();
  await expect(page.locator(".rail")).toBeVisible();
  expect((await page.locator(".rail").boundingBox()).x).toBeGreaterThan((await page.locator(".main").boundingBox()).x);
 }
});
