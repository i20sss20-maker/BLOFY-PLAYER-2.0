import {test} from 'node:test';
import assert from 'node:assert/strict';
import {Database} from 'bun:sqlite';
import {mkdtempSync,rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createSavedAccountVault} from './saved-account-vault.mjs';
const key=Buffer.alloc(32,17);
const token=(n,letter='A')=>'v1.12345678-1234-4234-8234-'+String(n).padStart(12,'0')+'.'+letter.repeat(43);
test('100 accounts, independent vaults, same account renewal, encrypted storage',()=>{
 const db=new Database(':memory:');
 try{
 const v=createSavedAccountVault(db,key),a=v.createId(),b=v.createId();
 const first=v.save(a,'code',token(1),'First');
 for(let i=2;i<=100;i++)v.save(a,i%2?'xtream':'m3u',token(i));
 assert.equal(v.list(a).length,100);
 assert.throws(()=>v.save(a,'code',token(101)),/vault_full/);
 assert.equal(v.save(a,'code',token(1,'B')),first);
 assert.equal(v.read(a,first).token,token(1,'B'));
 assert.equal(v.read(b,first),null);
 assert.equal(v.list(b).length,0);
 assert.equal(v.rename(a,first,'New name'),true);
 assert.equal(v.list(a).find(x=>x.slot===first).label,'New name');
 assert.equal(v.list(a).some(x=>'sealed' in x||'token' in x),false);
 const row=db.prepare('SELECT sealed FROM saved_account_vault_v1 WHERE vault=? AND slot=?').get(a,first);
 assert.equal(row.sealed.includes(token(1,'B')),false);
 db.prepare('UPDATE saved_account_vault_v1 SET sealed=? WHERE vault=? AND slot=?').run('bad',a,first);
 assert.throws(()=>v.read(a,first));
 assert.equal(v.remove(a,first),true);
 assert.equal(v.clear(a),99);
 }finally{db.close()}
});

test('labels survive renewal and vaults cannot rename or delete other accounts',()=>{
 const db=new Database(':memory:');
 try{
  const v=createSavedAccountVault(db,key),a=v.createId(),b=v.createId(),s=v.save(a,'code',token(1),'First');
  assert.equal(v.save(a,'code',token(1,'B')),s);
  assert.equal(v.list(a)[0].label,'First');
  assert.equal(v.rename(b,s,'Other'),false);
  assert.equal(v.remove(b,s),false);
  assert.throws(()=>v.rename(a,s,' '),/invalid_label/);
  assert.throws(()=>v.save(a,'bad',token(2)),/invalid_mode/);
  assert.equal(v.rename(a,s,'حساب'),true);
  assert.equal(v.list(a)[0].label,'حساب');
 }finally{db.close()}
});
test('authenticated encryption rejects swapped ciphertext and wrong key',()=>{
 const db=new Database(':memory:');
 try{
  const v=createSavedAccountVault(db,key),a=v.createId(),b=v.createId(),s=v.save(a,'code',token(1));
  v.save(b,'code',token(1,'B'));
  const row=db.prepare('SELECT sealed FROM saved_account_vault_v1 WHERE vault=? AND slot=?').get(a,s);
  db.prepare('UPDATE saved_account_vault_v1 SET sealed=? WHERE vault=? AND slot=?').run(row.sealed,b,s);
  assert.throws(()=>v.read(b,s));
  assert.throws(()=>createSavedAccountVault(db,Buffer.alloc(32,18)).read(a,s));
 }finally{db.close()}
});
test('persistent reopen and independent clear',()=>{
 const dir=mkdtempSync(join(tmpdir(),'blofy-vault-test-'));
 try{
  const path=join(dir,'vault.sqlite');
  let db=new Database(path),v=createSavedAccountVault(db,key);
  const a=v.createId(),b=v.createId(),s=v.save(a,'m3u',token(1));v.save(b,'xtream',token(2));db.close();
  db=new Database(path);
  try{
   v=createSavedAccountVault(db,key);assert.equal(v.read(a,s).token,token(1));
   assert.equal(v.clear(a),1);assert.equal(v.list(b).length,1);
  }finally{db.close()}
 }finally{rmSync(dir,{recursive:true,force:true})}
});
