import assert from 'node:assert/strict';
import test from 'node:test';
import { createBlofyCodeCrypto, normalizedBlofyCode, createBlofyCodeHandlers } from '../src/blofy-code-handlers.mjs';

test('code proofs are keyed, deterministic and credentials sealed with authenticated encryption', () => {
  const cipher = createBlofyCodeCrypto('ba'.repeat(32));
  const another = createBlofyCodeCrypto('ce'.repeat(32));
  assert.equal(normalizedBlofyCode(' abcdefgh12 '), 'ABCDEFGH12');
  assert.equal(normalizedBlofyCode('short'), null);
  assert.equal(cipher.proof('ABCDEFGH12'), cipher.proof('abcdefgh12'));
  assert.notEqual(cipher.proof('ABCDEFGH12'), another.proof('ABCDEFGH12'));
  assert.equal(cipher.proof('ABCDEFGH12').includes('ABCDEFGH12'), false);
  const sealed = cipher.seal('  securely stored password  ');
  assert.equal(sealed.includes('password'), false);
  assert.equal(cipher.open(sealed), '  securely stored password  ');
  assert.throws(() => another.open(sealed));
  assert.throws(() => createBlofyCodeCrypto('too-short'));
});

test('code issuance is restricted to admin and never stores plaintext code or credentials', async () => {
  let sqlArgs;
  const pool = { async query(query, args) { sqlArgs = args; return { rows: [{ id: args[0] }] }; } };
  const responses = [];
  const handlers = createBlofyCodeHandlers({
    pool, secretHex: 'ab'.repeat(32),
    readJson: async () => ({ username: 'account-u', password: 'secret-p' }),
    json: (_res, status, body) => responses.push({ status, body }),
    requireAdmin: () => true, authorizedDevice: async () => ({ device_id: 'BLOFY-AB12-CD34' })
  });
  await handlers.issue({}, {});
  assert.equal(responses[0].status, 201);
  assert.equal(responses[0].body.host, 'http://annkel.com:80');
  assert.match(responses[0].body.code, /^[A-F0-9]{20}$/);
  assert.equal(sqlArgs[1].includes(responses[0].body.code), false);
  assert.equal(sqlArgs[2].includes('account-u'), false);
  assert.equal(sqlArgs[3].includes('secret-p'), false);

  const denied = createBlofyCodeHandlers({
    pool, secretHex: 'ab'.repeat(32), readJson: async () => { throw Error('admin must run first'); },
    json: () => { throw Error('must not return success'); },
    requireAdmin: () => false, authorizedDevice: async () => null
  });
  await denied.issue({}, {});
});

test('wrong code and inactive device cannot reveal credentials', async () => {
  const responses = [];
  let selected = false;
  const handlers = createBlofyCodeHandlers({
    pool: { connect: async () => { selected = true; throw Error('must not query'); } },
    secretHex: 'cc'.repeat(32),
    json: (_res, status, body) => responses.push({ status, body }),
    readJson: async () => ({ code: '1234567890', deviceId: 'BLOFY-AB12-CD34', activationCode: '123456' }),
    requireAdmin: () => true, authorizedDevice: async () => null
  });
  await handlers.redeem({ headers: {}, socket: { remoteAddress: '127.0.0.1' } }, {});
  assert.equal(responses[0].status, 403);
  assert.equal(responses[0].body.error, 'device_not_active');
  assert.equal(selected, false);
});


test('distinct direct codes remain independent on one authorized device', async () => {
  const secretHex = 'dd'.repeat(32);
  const codec = createBlofyCodeCrypto(secretHex);
  const codes = ['FIXTURECODEA', 'FIXTURECODEB', 'FIXTURECODEC'];
  const rows = new Map(codes.map((code, i) => [codec.proof(code), {
    id: 'fixture-' + i, active: true, device_id: null,
    expires_at: new Date(Date.now() + 60_000),
    username_enc: codec.seal('fixture-user-' + i),
    password_enc: codec.seal('fixture-password-' + i)
  }]));
  const client = {
    async query(sql, args = []) {
      if (['BEGIN', 'COMMIT', 'ROLLBACK'].includes(sql)) return {};
      if (sql.startsWith('SELECT * FROM blofy_code_subscriptions')) {
        const row = rows.get(args[0]);
        return { rows: row ? [row] : [] };
      }
      if (sql.startsWith('UPDATE blofy_code_subscriptions SET device_id=')) {
        const row = [...rows.values()].find(r => r.id === args[0]);
        assert.ok(row && row.device_id === null);
        row.device_id = args[1];
        return { rowCount: 1 };
      }
      throw Error('Unexpected fixture SQL');
    },
    release() {}
  };
  const handlers = createBlofyCodeHandlers({
    pool: { connect: async () => client }, secretHex,
    readJson: async req => req.body,
    json: (res, status, body) => Object.assign(res, { status, body }),
    requireAdmin: () => false,
    authorizedDevice: async (device, pin) => pin === 'fixture-pin' ? { device_id: device } : null
  });
  async function redeem(code, deviceId = 'fixture-device-a') {
    const res = {};
    await handlers.redeem({ headers: {}, socket: { remoteAddress: '127.0.0.1' },
      body: { code, deviceId, activationCode: 'fixture-pin' } }, res);
    return res;
  }
  const first = await redeem(codes[0]);
  const second = await redeem(codes[1]);
  assert.equal(first.status, 200);
  assert.equal(second.status, 200);
  assert.notEqual(first.body.providerId, second.body.providerId);
  assert.equal(first.body.username, 'fixture-user-0');
  assert.equal(second.body.username, 'fixture-user-1');
  const foreign = await redeem(codes[0], 'fixture-device-b');
  assert.equal(foreign.status, 403);
  assert.equal(foreign.body.username, undefined);
  rows.get(codec.proof(codes[0])).active = false;
  assert.equal((await redeem(codes[0])).status, 403);
  assert.equal((await redeem(codes[1])).status, 200);
  rows.get(codec.proof(codes[2])).expires_at = new Date(0);
  assert.equal((await redeem(codes[2])).status, 403);
  assert.equal(rows.get(codec.proof(codes[2])).device_id, null);
});
