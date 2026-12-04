import {test,expect} from "@playwright/test";
import {createServer} from "../server.mjs";
let server,base;
const session={active:true,profileKey:"a".repeat(24),expiresAt:Date.now()+86400000,daysRemaining:1};
test.beforeAll(async()=>{server=createServer({upstream:""});await new Promise(resolve=>server.listen(0,"127.0.0.1",resolve));base="http://127.0.0.1:"+server.address().port;});
test.afterAll(async()=>{if(server)await new Promise(resolve=>{server.close(resolve);server.closeAllConnections();});});
async function fixture(page,loggedIn=true){
 let active=loggedIn;
 await page.route("**/api/**",async route=>{
  const u=new URL(route.request().url()),p=u.pathname;
  let data={},status=200;
  if(p==="/api/session"){data=active?session:{active:false};status=active?200:401;}
  else if(p==="/api/redeem"){active=true;data={ok:true};}
  else if(p==="/api/page"){
   const k=u.searchParams.get("kind"),q=u.searchParams.get("query");
   const items=k==="movie"?[{name:"فيلم الاختبار",stream_id:123,container_extension:"mp4",rating:"8"}]:k==="series"?[{name:"مسلسل الاختبار",series_id:456}]:[{name:"قناة الاختبار",stream_id:789}];
   data={items:items.filter(x=>!q||x.name.includes(q)),nextOffset:1,hasMore:false};
  }else if(p==="/api/catalog"){
   const a=u.searchParams.get("action");data=a==="get_vod_info"?{info:{plot:"Fixture movie",duration_secs:5400,rating:"8"},movie_data:{container_extension:"mp4"}}:a==="get_series_info"?{info:{plot:"Fixture series"},episodes:{"1":[{id:4567,title:"الحلقة الأولى",container_extension:"mp4"}]}}:[{category_id:"1",category_name:"اختبار"}];
  }else if(p==="/api/native-accounts"){data={accounts:[]};}
  else if(p==="/api/login-modes"){data={direct:true};}
  else {status=503;data={ok:false};}
  await route.fulfill({status,json:data});
 });
 await page.goto(base);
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
