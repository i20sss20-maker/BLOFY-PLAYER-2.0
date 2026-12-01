// Explicit V6 migration. Run only on the final approved maintenance path;
// this module is NOT invoked by production bootstrap. Existing owner epoch
// and handoff behavior stay intact. Sequence values are never reused on
// rollback or row recreation (do not reset the sequence during restore).
export async function ensureV6OriginEpoch(pool){
 const c=await pool.connect();
 try{
  await c.query('BEGIN');
  await c.query('LOCK TABLE blofy_engine_ingress_gate IN ACCESS EXCLUSIVE MODE');
  await c.query('CREATE SEQUENCE IF NOT EXISTS blofy_v6_owner_epoch_seq AS bigint MAXVALUE 9007199254740991 NO CYCLE');
  await c.query('ALTER TABLE blofy_engine_ingress_gate ADD COLUMN IF NOT EXISTS v6_owner_epoch bigint');
  await c.query("UPDATE blofy_engine_ingress_gate SET v6_owner_epoch=nextval('blofy_v6_owner_epoch_seq') WHERE v6_owner_epoch IS NULL");
  await c.query("ALTER TABLE blofy_engine_ingress_gate ALTER COLUMN v6_owner_epoch SET DEFAULT nextval('blofy_v6_owner_epoch_seq'), ALTER COLUMN v6_owner_epoch SET NOT NULL");
  await c.query(`CREATE OR REPLACE FUNCTION blofy_v6_owner_epoch_changed() RETURNS trigger LANGUAGE plpgsql AS $$
   BEGIN
    IF NEW.mode IS DISTINCT FROM OLD.mode OR NEW.relay_owner IS DISTINCT FROM OLD.relay_owner
       OR NEW.relay_next_owner IS DISTINCT FROM OLD.relay_next_owner THEN
      NEW.v6_owner_epoch := nextval(format('%I.%I', TG_TABLE_SCHEMA, 'blofy_v6_owner_epoch_seq')::regclass);
    ELSE
      NEW.v6_owner_epoch := OLD.v6_owner_epoch;
    END IF;
    RETURN NEW;
   END;
   $$`);
  await c.query('DROP TRIGGER IF EXISTS blofy_v6_owner_epoch_update ON blofy_engine_ingress_gate');
  await c.query('CREATE TRIGGER blofy_v6_owner_epoch_update BEFORE UPDATE ON blofy_engine_ingress_gate FOR EACH ROW EXECUTE FUNCTION blofy_v6_owner_epoch_changed()');
  await c.query('COMMIT');
 }catch(error){try{await c.query('ROLLBACK')}catch{}throw error}
 finally{c.release()}
}
