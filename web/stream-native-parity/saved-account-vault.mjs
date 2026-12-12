// Isolated multi-account storage. The caller must authenticate the browser
// vault cookie and validate upstream entitlement before activating any token.
import {createCipheriv,createDecipheriv,createHmac,randomBytes} from 'node:crypto';
import {stableAccountProfileKey} from './web-profile-key.mjs';
const MODES=new Set(['code','xtream','m3u']);
const ID=/^[a-f0-9]{64}$/;
const SLOT=/^[a-f0-9]{24}$/;
const LIMIT=100;
export function createSavedAccountVault(db,key){
 if(!Buffer.isBuffer(key)||key.length!==32)throw new Error('invalid_vault_key');
 const encKey=createHmac('sha256',key).update('BLOFY-SAVED-ACCOUNT-VAULT-V1').digest();
 db.exec(`CREATE TABLE IF NOT EXISTS saved_account_vault_v1 (
 vault TEXT NOT NULL, slot TEXT NOT NULL, mode TEXT NOT NULL,
 sealed TEXT NOT NULL, label TEXT NOT NULL, updated INTEGER NOT NULL,
 PRIMARY KEY(vault,slot)
 )`);
 const list=db.prepare('SELECT slot,mode,label,updated FROM saved_account_vault_v1 WHERE vault=? ORDER BY updated DESC,slot');
 const get=db.prepare('SELECT slot,mode,label,sealed FROM saved_account_vault_v1 WHERE vault=? AND slot=?');
 const count=db.prepare('SELECT count(*) AS total FROM saved_account_vault_v1 WHERE vault=?');
 const put=db.prepare('INSERT INTO saved_account_vault_v1(vault,slot,mode,sealed,label,updated) VALUES(?,?,?,?,?,?) ON CONFLICT(vault,slot) DO UPDATE SET mode=excluded.mode,sealed=excluded.sealed,updated=excluded.updated');
 const rename=db.prepare('UPDATE saved_account_vault_v1 SET label=? WHERE vault=? AND slot=?');
 const remove=db.prepare('DELETE FROM saved_account_vault_v1 WHERE vault=? AND slot=?');
 const clear=db.prepare('DELETE FROM saved_account_vault_v1 WHERE vault=?');
 function vaultId(id){if(typeof id!=='string'||!ID.test(id))throw new Error('invalid_vault');return id}
 function slotId(slot){if(typeof slot!=='string'||!SLOT.test(slot))throw new Error('invalid_slot');return slot}
 function aad(id,slot,mode){return Buffer.from(id+':'+slot+':'+mode)}
 function seal(id,slot,mode,token){
  const iv=randomBytes(12),cipher=createCipheriv('aes-256-gcm',encKey,iv);
  cipher.setAAD(aad(id,slot,mode));
  return Buffer.concat([iv,cipher.update(token,'utf8'),cipher.final(),cipher.getAuthTag()]).toString('base64url')
 }
 function unseal(id,row){
  const buf=Buffer.from(row.sealed,'base64url');
  if(buf.length<29||buf.length>500)throw new Error('invalid_sealed_account');
  const cipher=createDecipheriv('aes-256-gcm',encKey,buf.subarray(0,12));
  cipher.setAAD(aad(id,row.slot,row.mode));cipher.setAuthTag(buf.subarray(-16));
  return Buffer.concat([cipher.update(buf.subarray(12,-16)),cipher.final()]).toString('utf8')
 }
 function labelValue(label){if(typeof label!=='string')throw new Error('invalid_label');const text=label.trim();if(!text||text.length>64||/[\x00-\x1f\x7f]/.test(text))throw new Error('invalid_label');return text}
 function save(id,mode,token,label='BLOFY'){
  vaultId(id);
  if(!MODES.has(mode))throw new Error('invalid_mode');
  const slot=stableAccountProfileKey(token,key);
  if(!slot)throw new Error('invalid_account');
  const name=labelValue(label);
  // The capacity check and upsert must execute under one write lock.
  db.exec('BEGIN IMMEDIATE');
  try{
   if(!get.get(id,slot)&&Number(count.get(id).total)>=LIMIT)throw new Error('vault_full');
   put.run(id,slot,mode,seal(id,slot,mode,token),name,Date.now());
   db.exec('COMMIT');return slot
  }catch(e){db.exec('ROLLBACK');throw e}
 }
 return Object.freeze({
  createId:()=>randomBytes(32).toString('hex'),
  save,
  list:id=>list.all(vaultId(id)),
  read:(id,slot)=>{const row=get.get(vaultId(id),slotId(slot));return row?{slot:row.slot,mode:row.mode,token:unseal(id,row)}:null},
  rename:(id,slot,label)=>rename.run(labelValue(label),vaultId(id),slotId(slot)).changes===1,
  remove:(id,slot)=>remove.run(vaultId(id),slotId(slot)).changes===1,
  clear:id=>clear.run(vaultId(id)).changes,
  limit:LIMIT
 })
}
