import test from 'node:test';
import assert from 'node:assert/strict';
import {renderV6StatusPage} from '../src/blofy-engine-v6-status-view.mjs';
test('V6 visual status distinguishes disabled and unavailable; no scripts or unsafe fields',()=>{
 const page=renderV6StatusPage({observedAt:12345,engines:{hostbrr:{reachable:true,enabled:false,edge:{viewers:0},transport:'<script>bad</script>'},linode:{reachable:false,edge:{viewers:999}}}});
 for(const value of ['HostBrr','Linode','V6 غير مفعّل','غير متاح للفحص','تحديث الفحص','—','>0</dd>'])assert.ok(page.includes(value));
 assert.ok(!page.includes('<script'));assert.ok(!page.includes('999'));assert.ok(!page.includes('setInterval'));
});
