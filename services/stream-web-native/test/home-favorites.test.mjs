import test from "node:test";
import assert from "node:assert/strict";
import {nativeHomeRows} from "../src/home-rows.mjs";
import {createLocalProfile,toggleFavorite,cleanFavorites} from "../src/local-profile.mjs";
test("native shelves preserve original order and derive only supported metadata",()=>{
 const movies=[{kind:"movie",id:"1",title:"Film",categoryId:"1",rating:"7"},{kind:"movie",id:"2",title:"Another 4K",categoryId:"1",rating:"9"},{kind:"movie",id:"3",title:"Unknown",categoryId:"2",rating:"0"}];
 const rows=nativeHomeRows(movies,[],[{category_id:"1",category_name:"Comedy"}],[movies[0]]);
 assert.deepEqual(rows.comedy.map(x=>x.id),["1","2"]);assert.deepEqual(rows.recommended.map(x=>x.id),["2"]);
 assert.deepEqual(rows.rated.map(x=>x.id),["2","1"]);assert.deepEqual(rows.uhd.map(x=>x.id),["2"]);
 assert.deepEqual(rows.action,[]);assert.deepEqual(movies.map(x=>x.id),["1","2","3"]);
});
test("channel favorites isolate accounts and do not store URLs",()=>{
 const map=new Map(),storage={getItem:k=>map.get(k),setItem:(k,v)=>map.set(k,v)};
 const a=createLocalProfile("profile-alpha",storage),b=createLocalProfile("profile-beta",storage),item={kind:"live",id:"123",title:"Channel",url:"https://example.test/private"};
 a.saveFavorites(toggleFavorite(a.favorites(),item));assert.deepEqual(a.favorites(),[{kind:"live",id:"123",title:"Channel"}]);assert.deepEqual(b.favorites(),[]);
 a.saveFavorites(toggleFavorite(a.favorites(),item));assert.deepEqual(a.favorites(),[]);assert.deepEqual(cleanFavorites([{kind:"live",id:"../x"}]),[]);
});
