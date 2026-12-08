// The Android E2E fake backend (android/e2e/server.mjs, brief docs/briefs/android-e2e-ci.md): the app in the e2e build
// talks only to it, so a path it does not know must be loud (FR-003), and the sign-in must be a real PKCE redeem (FR-005).
import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdtemp, readFile, rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createHash, randomBytes} from 'node:crypto';
import {request} from 'node:http';
import {startServer} from '../android/e2e/server.mjs';

async function fake(t, options = {}) {
  const out = await mkdtemp(join(tmpdir(), 'echelon-e2e-'));
  const server = await startServer({port:0, host:'127.0.0.1', out, ...options});
  t.after(async () => { await server.close(); await rm(out, {recursive:true, force:true}); });
  return {...server, out, log:name => readFile(join(out, name), 'utf8').catch(() => '')};
}

test('an unknown path answers 599 and is appended to unknown-paths.log', async t => {
  const s = await fake(t);
  const r = await fetch(`${s.url}/api/not-a-thing?x=1`);
  assert.equal(r.status, 599);
  const p = await fetch(`${s.url}/_esi/nope/`, {method:'POST', body:'[]'});
  assert.equal(p.status, 599);
  assert.equal(await s.log('unknown-paths.log'), 'GET /api/not-a-thing\nPOST /_esi/nope/\n');
});

const FIOFKA = 2124810474, PILOT_IDS = [2124810474, 2124815118];
const b64 = bytes => Buffer.from(bytes).toString('base64url');
const pkce = () => { const verifier = b64(randomBytes(32)); return {verifier, challenge:b64(createHash('sha256').update(verifier).digest())}; };
const start = (s, query) => fetch(`${s.url}/auth/start?${new URLSearchParams(query)}`, {redirect:'manual'});
const redeem = (s, body) => fetch(`${s.url}/api/mobile/redeem`, {method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify(body)});
// The app's sign-in, as AuthManager runs it: /auth/start in a Custom Tab, the callback link, then the redeem.
async function signIn(s, pilot = FIOFKA) {
  const p = pkce(), r = await start(s, {pilot, client:'android', challenge:p.challenge});
  const code = new URL(r.headers.get('location')).searchParams.get('code');
  return (await redeem(s, {code, verifier:p.verifier})).json();
}

test('/auth/start needs a wing pilot, client=android and a challenge', async t => {
  const s = await fake(t), {challenge} = pkce();
  for (const query of [{client:'android', challenge}, {pilot:FIOFKA, challenge}, {pilot:FIOFKA, client:'web', challenge}, {pilot:FIOFKA, client:'android'}, {pilot:12345, client:'android', challenge}])
    assert.equal((await start(s, query)).status, 400, JSON.stringify(query));
  assert.equal(await s.log('unknown-paths.log'), '');
});

test('/auth/start redirects straight to the e2e callback scheme with a one-time code', async t => {
  const s = await fake(t), {challenge} = pkce();
  const r = await start(s, {pilot:FIOFKA, client:'android', challenge});
  assert.equal(r.status, 302);
  const to = new URL(r.headers.get('location'));
  assert.equal(`${to.protocol}//${to.host}${to.pathname}`, 'echelon-e2e://auth/callback');
  assert.equal(to.searchParams.get('pilot'), String(FIOFKA));
  assert.match(to.searchParams.get('code'), new RegExp(`^e2e-${FIOFKA}-\\d+$`));
});

test('the redeem answers a session only for the code it issued and the verifier of its challenge', async t => {
  const now = Date.UTC(2026, 11, 8), s = await fake(t, {now:() => now}), p = pkce();
  const code = new URL((await start(s, {pilot:FIOFKA, client:'android', challenge:p.challenge})).headers.get('location')).searchParams.get('code');
  assert.equal((await redeem(s, {code:'e2e-made-up', verifier:p.verifier})).status, 400);
  assert.equal((await redeem(s, {code, verifier:pkce().verifier})).status, 400, 'a verifier for another challenge');
  const r = await redeem(s, {code, verifier:p.verifier});
  assert.equal(r.status, 200);
  const got = await r.json();
  assert.equal(got.pilot, FIOFKA);
  assert.match(got.session, /^e2e-[A-Za-z0-9_-]{39}$/, 'SessionStore.TOKEN takes 43 characters');
  assert.ok(got.expires > now && got.expires <= now + 31 * 86400000);
  assert.equal((await redeem(s, {code, verifier:p.verifier})).status, 400, 'a code is used once');
});

test('the server log shows the sign-in: /auth/start, then a 200 redeem for the same pilot', async t => {
  const s = await fake(t);
  await signIn(s);
  const lines = (await s.log('server.log')).trim().split('\n');
  assert.match(lines[0], new RegExp(`GET /auth/start 302 pilot=${FIOFKA}$`));
  assert.match(lines[1], new RegExp(`POST /api/mobile/redeem 200 pilot=${FIOFKA}$`));
});

const DECXUS = 2124815118;
const api = (s, path, token, init = {}) => fetch(`${s.url}${path}`, {...init, headers:{...(token ? {Authorization:`Bearer ${token}`} : {}), ...(init.body ? {'Content-Type':'application/json'} : {}), ...init.headers}});
const post = (s, path, token, body) => api(s, path, token, {method:'POST', body:body === undefined ? '' : JSON.stringify(body)});

test('session endpoints need a session the redeem issued', async t => {
  const s = await fake(t);
  for (const path of ['/api/session', '/api/wing', '/api/live', '/api/corp', '/api/assets?location=all', '/api/journal?since=0&prefs=1'])
    assert.equal((await api(s, path, `e2e-${'x'.repeat(39)}`)).status, 401, path);
  assert.equal((await post(s, '/api/sync', null)).status, 401);
});

test('a signed-in pilot gets their own synthetic snapshot, with an expiry and dates near now', async t => {
  const now = Date.now(), s = await fake(t, {now:() => now});
  for (const pilot of [FIOFKA, DECXUS]) {
    const {session, expires} = await signIn(s, pilot);
    for (const r of [await api(s, '/api/session', session), await post(s, '/api/sync', session)]) {
      assert.equal(r.status, 200);
      const me = await r.json();
      assert.equal(me.characterId, pilot);
      assert.equal(typeof me.name, 'string');
      assert.equal(me.expires, expires);
      const finish = Date.parse(me.queue.find(q => q.queue_position === 0).finish_date);
      assert.ok(finish > now && finish < now + 31 * 86400000, 'the training queue runs into the future');
    }
  }
});

test('the shell endpoints answer the shapes the app decodes', async t => {
  const s = await fake(t), {session} = await signIn(s);
  const ok = async (r, path) => { assert.equal(r.status, 200, path); return r.json(); };
  const pub = await ok(await api(s, '/api/public/pilots'), 'public');
  assert.deepEqual(pub.pilots.map(p => p.characterId).sort(), [FIOFKA, DECXUS]);
  const wing = await ok(await api(s, '/api/wing', session), 'wing');
  assert.ok(wing.pilots.length >= 1 && wing.pilots.every(p => PILOT_IDS.includes(p.characterId) && typeof p.name === 'string'));
  const live = await ok(await api(s, '/api/live', session), 'live');
  assert.equal(typeof live.system, 'number');
  const market = await ok(await api(s, '/api/market?v=2', session), 'market');
  assert.equal(market.universe, null);
  assert.equal(typeof market.universeVersion, 'string');
  assert.ok(market.regions.length > 0 && market.regions.every(r => typeof r.region === 'number' && typeof r.updatedAt === 'number' && r.data));
  const universe = await ok(await api(s, `/api/market/universe?v=${market.universeVersion}`), 'universe');
  assert.equal(universe.version, market.universeVersion);
  assert.ok(Object.keys(universe.universe.systems).length > 0);
  const corp = await ok(await api(s, '/api/corp', session), 'corp');
  assert.equal(typeof corp.corporationId, 'number');
  assert.ok(Array.isArray(corp.members.value.members));
  const assets = await ok(await api(s, '/api/assets?location=all', session), 'assets');
  assert.ok(Array.isArray(assets.locations));
  assert.deepEqual(await ok(await post(s, '/api/push/register', session, {token:'e2e-device-token-0000000000'}), 'push'), {registered:true});
  assert.equal(await s.log('unknown-paths.log'), '');
});

test('the market is conditional: the same ETag is a 304', async t => {
  const s = await fake(t), r = await api(s, '/api/market?v=2');
  const etag = r.headers.get('etag');
  assert.ok(etag);
  assert.equal((await api(s, '/api/market?v=2', null, {headers:{'If-None-Match':etag}})).status, 304);
});

test('journal changes come back on the next pull', async t => {
  const s = await fake(t), {session} = await signIn(s);
  const goal = {id:'goal-e2e', title:'Fly a cruiser', pilot:'Both pilots', done:false};
  const pushed = await (await post(s, '/api/journal', session, {changes:[{kind:'goal', id:'goal-e2e', base:0, record:goal}]})).json();
  assert.deepEqual(pushed.applied, [{kind:'goal', id:'goal-e2e', rev:1}]);
  const pulled = await (await api(s, '/api/journal?since=0&prefs=1', session)).json();
  assert.equal(pulled.rev, 1);
  assert.deepEqual(pulled.records, [{kind:'goal', id:'goal-e2e', rev:1, record:goal}]);
  assert.equal((await (await api(s, '/api/journal?since=1&prefs=1', session)).json()).records.length, 0);
});

test('revoke, disconnect and forget answer JSON like the Worker, and end the session', async t => {
  const s = await fake(t);
  const a = await signIn(s);
  assert.deepEqual(await (await post(s, '/api/session/revoke', a.session)).json(), {revoked:true});
  assert.equal((await api(s, '/api/session', a.session)).status, 401);
  const b = await signIn(s);
  assert.deepEqual(await (await post(s, '/api/disconnect', b.session)).json(), {disconnected:true, revoked:true});
  assert.equal((await api(s, '/api/session', b.session)).status, 401);
  const c = await signIn(s);
  assert.equal((await post(s, '/api/forget', c.session, {})).status, 200);
  assert.equal((await api(s, '/api/session', c.session)).status, 401);
});

test('the wing socket and the favicon are known paths, not unknown ones', async t => {
  const s = await fake(t), {session} = await signIn(s);
  assert.equal((await api(s, '/api/wing/socket', session)).status, 426);
  // fetch() refuses an Upgrade header; OkHttp's WebSocket sends one, so ask with node:http.
  const upgrade = await new Promise((ok, no) => request(`${s.url}/api/wing/socket`, {headers:{Authorization:`Bearer ${session}`, Connection:'Upgrade', Upgrade:'websocket'}}, r => { r.resume(); ok(r.statusCode); }).on('error', no).end());
  assert.equal(upgrade, 503);
  assert.equal((await api(s, '/favicon.ico')).status, 404);
  assert.equal(await s.log('unknown-paths.log'), '');
});
