import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {webServiceTopology} from '../web-service-topology.mjs';
test('self-host topology has fixed private destinations and never falls back to legacy',()=>{
 const self=webServiceTopology({BLOFY_WEB_HOSTING_MODE:'selfhost'}),legacy=webServiceTopology({});
 for(const service of ['origin','media','audio','ai']){
  assert.match(self[service],/^http:\/\/blofy-web-(origin|media|audio|ai):8080$/);
  assert.notEqual(self[service],legacy[service]);
 }
 assert.equal(self.compatAllowed(self.media),true);
 for(const host of [legacy.media,self.media+'@evil.example',self.media+'/path','http://127.0.0.1:8080',self.audio])assert.equal(self.compatAllowed(host),false);
 assert.throws(()=>webServiceTopology({BLOFY_WEB_HOSTING_MODE:'typo'}),/invalid_web_hosting_mode/);
});
test('legacy is retained only for explicit migration compatibility',()=>{
 const v=webServiceTopology({});assert.equal(v.mode,'legacy');assert.equal(v.compatAllowed(v.media),true);
});
test('web server uses topology for every worker and AI request',()=>{
 const s=readFileSync(new URL('../server.ts',import.meta.url),'utf8');
 assert.doesNotMatch(s,/\.railway\.internal|\.up\.railway\.app/);
 for(const k of ['TOPOLOGY.origin','TOPOLOGY.media','TOPOLOGY.ai','resolveAudioHost','TOPOLOGY.compatAllowed'])assert.ok(s.includes(k),k);
});
