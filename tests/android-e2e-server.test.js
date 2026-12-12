// The Android E2E fake backend (android/e2e/server.mjs, brief docs/briefs/android-e2e-ci.md): the app in the e2e build
// talks only to it, so a path it does not know must be loud (FR-003), and the sign-in must be a real PKCE redeem (FR-005).
import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdtemp, readFile, rm} from 'node:fs/promises';
import {tmpdir, networkInterfaces} from 'node:os';
import {join} from 'node:path';
import {createHash, randomBytes} from 'node:crypto';
import {request} from 'node:http';
import {spawn} from 'node:child_process';
import {createConnection} from 'node:net';
import {fileURLToPath} from 'node:url';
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
  for (const path of ['/api/session', '/api/wing', '/api/live', '/api/corp', '/api/assets?location=all', '/api/journal?since=0&prefs=1', '/api/mail?id=9200000003'])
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

// The Market screen (plan/market): the item list from the Worker, revalidated on its ETag, then one item's orders and
// daily history from public ESI. The Highwall implant has Jita orders on both sides and history; Thera's region has none.
test('the market catalog is conditional, and ESI serves an item\'s orders by side and its history', async t => {
  const ok = async (r, path) => { const got = await r; assert.equal(got.status, 200, path); return got.json(); };
  const s = await fake(t), r = await api(s, '/api/market/catalog');
  const etag = r.headers.get('etag'), catalog = await ok(r, 'catalog');
  assert.ok(etag);
  assert.equal(typeof catalog.version, 'string');
  const highwall = catalog.types.find(([id]) => id === 27102);
  assert.ok(highwall, 'the implant is in the catalog');
  for (let g = highwall[2]; g; g = catalog.groups[g][1]) assert.ok(catalog.groups[g], `group ${g} is listed`);
  assert.equal((await api(s, '/api/market/catalog', null, {headers:{'If-None-Match':etag}})).status, 304);
  const orders = side => ok(fetch(`${s.url}/_esi/markets/10000002/orders/${ESI_Q}&type_id=27102&order_type=${side}&page=1`), side);
  const all = await orders('all'), buy = await orders('buy'), sell = await orders('sell');
  assert.ok(buy.length > 0 && buy.every(o => o.is_buy_order));
  assert.ok(sell.length > 0 && sell.every(o => !o.is_buy_order));
  assert.equal(all.length, buy.length + sell.length);
  assert.deepEqual(await ok(fetch(`${s.url}/_esi/markets/11000031/orders/${ESI_Q}&type_id=27102&order_type=all&page=1`), 'thera'), []);
  const history = await ok(fetch(`${s.url}/_esi/markets/10000002/history/${ESI_Q}&type_id=27102`), 'history');
  assert.ok(history.length > 0 && history.every(d => /^\d{4}-\d{2}-\d{2}$/.test(d.date) && Date.parse(d.date) < Date.now() && d.average > 0 && d.volume > 0));
  assert.deepEqual(await ok(fetch(`${s.url}/_esi/markets/11000031/history/${ESI_Q}&type_id=27102`), 'no history'), []);
  assert.equal(await s.log('unknown-paths.log'), '');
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

// As the Worker: a stale base on a row that exists is a conflict carrying that row; a key with no row is created
// whatever base the device sent (a purged tombstone, a reset database), and another pilot's entry is denied.
test('journal push resolves stale bases like the Worker, and keeps pilots apart', async t => {
  const s = await fake(t), fiofka = (await signIn(s)).session, decxus = (await signIn(s, PILOT_IDS[1])).session;
  const goal = {id:'goal-e2e', title:'Fly a cruiser', pilot:'Both pilots', done:false};
  const created = await (await post(s, '/api/journal', fiofka, {changes:[{kind:'goal', id:'goal-e2e', base:5, record:goal}]})).json();
  assert.deepEqual(created, {applied:[{kind:'goal', id:'goal-e2e', rev:1}], conflicts:[], denied:[]});
  const stale = await (await post(s, '/api/journal', decxus, {changes:[{kind:'goal', id:'goal-e2e', base:0, record:{...goal, done:true}}]})).json();
  assert.deepEqual(stale, {applied:[], conflicts:[{kind:'goal', id:'goal-e2e', rev:1, record:goal}], denied:[]});
  const entry = {id:'entry-e2e', note:'Synthetic note'};
  await post(s, '/api/journal', fiofka, {changes:[{kind:'entry', id:'entry-e2e', base:0, record:entry}]});
  const other = await (await post(s, '/api/journal', decxus, {changes:[{kind:'entry', id:'entry-e2e', base:2, record:entry}]})).json();
  assert.deepEqual(other, {applied:[], conflicts:[], denied:[{kind:'entry', id:'entry-e2e'}]});
});

// Flows and retries share one fake backend: the runner resets it before every attempt, so no flow depends on what an
// earlier one left there (sessions, sign-in codes, the journal).
test('a mail body comes only for a header in the pilot\'s own inbox, like the Worker', async t => {
  const s = await fake(t), fiofka = (await signIn(s)).session, decxus = (await signIn(s, DECXUS)).session;
  const r = await api(s, '/api/mail?id=9200000003', fiofka);
  assert.equal(r.status, 200);
  assert.equal(r.headers.get('cache-control'), 'no-store');
  const mail = await r.json();
  assert.equal(mail.mailId, 9200000003);
  assert.equal(mail.truncated, false);
  assert.match(mail.body, /<b>Jita<\/b>/);
  assert.deepEqual(mail.to, [[98999901, 'corporation']]);
  assert.ok(Math.abs(Date.parse(mail.time) - (Date.now() - 2 * 3600000)) < 60000, mail.time);
  assert.equal((await (await api(s, '/api/mail?id=9200000001', fiofka)).json()).truncated, true);
  assert.equal((await api(s, '/api/mail?id=nope', fiofka)).status, 400);
  assert.equal((await api(s, '/api/mail?id=9200000099', fiofka)).status, 404);
  // Decxus never allowed mail: nothing is stored for them, so even Fiofka's id is not theirs.
  assert.equal((await api(s, '/api/mail?id=9200000003', decxus)).status, 404);
  const me = await (await api(s, '/api/session', decxus)).json();
  assert.deepEqual(me.operations.mail, {permission:false});
});

test('contacts come in the pilot\'s own snapshot, in the Worker\'s shape, with names the fake ESI knows', async t => {
  const s = await fake(t), fiofka = (await signIn(s)).session, decxus = (await signIn(s, DECXUS)).session;
  const ok = async (r, path) => { assert.equal(r.status, 200, path); return r.json(); };
  const mine = (await (await api(s, '/api/session', fiofka)).json()).operations.contacts;
  assert.equal(mine.permission, true);
  const kinds = new Set(['character', 'corporation', 'alliance', 'faction']), labels = new Set(mine.value.labels.map(l => l.id));
  for (const c of mine.value.contacts) {
    assert.ok(kinds.has(c.type), c.type);
    assert.ok(c.standing >= -10 && c.standing <= 10, String(c.standing));
    for (const l of c.labels || []) assert.ok(labels.has(l), `label ${l}`);
  }
  assert.deepEqual([...new Set(mine.value.contacts.map(c => c.type))].sort(), [...kinds].sort(), 'every kind is on screen');
  assert.ok(mine.value.contacts.some(c => c.standing < 0) && mine.value.contacts.some(c => c.standing >= 5) && mine.value.contacts.some(c => c.standing >= 0 && c.standing < 5), 'every colour band');
  const ids = mine.value.contacts.map(c => c.id);
  // The app asks universe/names/ only for ids ESI takes (core/esi/EveNames.kt resolve: 1..2147483646), so a contact in
  // the synthetic character block (9000000000+) would read "Character <id>": the synthetic contacts are corporations.
  for (const id of ids) assert.ok(id >= 1 && id <= 2147483646, `contact ${id} is outside what the app sends to universe/names/`);
  const names = await ok(await fetch(`${s.url}/_esi/universe/names/${ESI_Q}`, {method:'POST', body:JSON.stringify(ids)}), 'names');
  assert.deepEqual(names.map(n => n.id).sort(), [...ids].sort(), 'every contact has a name');
  assert.deepEqual((await (await api(s, '/api/session', decxus)).json()).operations.contacts, {permission:false});
});

test('the calendar comes in the pilot\'s own snapshot, in the Worker\'s shape, with times relative to now', async t => {
  const s = await fake(t), fiofka = (await signIn(s)).session, decxus = (await signIn(s, DECXUS)).session;
  const mine = (await (await api(s, '/api/session', fiofka)).json()).operations.calendar;
  assert.equal(mine.permission, true);
  const responses = new Set(['accepted', 'declined', 'tentative', 'not_responded']), owners = new Set(['eve_server', 'corporation', 'faction', 'character', 'alliance']);
  const now = Date.now();
  for (const e of mine.value.events) {
    assert.ok(Number.isSafeInteger(e.id) && Number.isFinite(Date.parse(e.date)), String(e.id));
    assert.ok(responses.has(e.response), e.response);
    if (e.detail) { assert.equal(typeof e.detail.text, 'string'); if (e.detail.owner) assert.ok(owners.has(e.detail.owner.type), e.detail.owner.type); }
    else assert.equal(e.detail, false, 'a detail is an object or false');
  }
  assert.deepEqual([...new Set(mine.value.events.map(e => e.response))].sort(), [...responses].sort(), 'every answer is on screen');
  assert.ok(mine.value.events.some(e => Date.parse(e.date) < now && Date.parse(e.date) + e.detail.duration * 60000 > now), 'one event is under way');
  assert.ok(mine.value.events.some(e => e.important), 'one is important');
  assert.deepEqual((await (await api(s, '/api/session', decxus)).json()).operations.calendar, {permission:false});
});

// Plan › Planets (plan/planets/PlanetsData.kt): the signed-in pilot's colonies come in their snapshot, the wingmate's from
// GET /api/wing at share level 3, in the Worker's summarizePins shape. The screen names each system and extractor product
// through universe/names/ and reads each stored good's volume from universe/types/{id}/ for the storage fill.
test('colonies come in the pilot\'s own snapshot and the wing, with every system, product and stored good known to the fake ESI', async t => {
  const s = await fake(t), fiofka = (await signIn(s)).session, now = Date.now();
  const op = (await (await api(s, '/api/session', fiofka)).json()).operations.planets;
  assert.equal(op.permission, true);
  const mine = op.value.planets, wingmate = (await (await api(s, '/api/wing', fiofka)).json()).pilots.find(p => p.characterId === DECXUS);
  assert.ok(wingmate.sharing && wingmate.shareLevel >= 3, 'Decxus shares planets');
  const theirs = wingmate.planets.planets, all = [...mine, ...theirs];
  assert.ok(mine.length >= 2 && theirs.length >= 1);
  for (const p of all) {
    assert.ok(Number.isSafeInteger(p.id) && typeof p.type === 'string' && Number.isFinite(Date.parse(p.updated)), String(p.id));
    for (const x of p.pins.ext) { assert.equal(x.length, 5, 'product, expiry, heads, quantity, cycle'); assert.ok(Date.parse(x[1]) > now, 'no extractor has run out'); }
    if (p.pins.vault) assert.ok(p.pins.cap > 0, 'stored goods come with a hold');
  }
  // One colony needs attention (an extractor ends within a day, so it starts open), another runs on (it starts closed).
  const ends = mine.flatMap(p => p.pins.ext.map(x => Date.parse(x[1]) - now));
  assert.ok(ends.some(ms => ms < 86400000) && ends.some(ms => ms > 2 * 86400000));
  const ids = [...new Set(all.flatMap(p => [p.system, ...p.pins.ext.map(x => x[0])]))];
  const names = await (await fetch(`${s.url}/_esi/universe/names/${ESI_Q}`, {method:'POST', body:JSON.stringify(ids)})).json();
  assert.deepEqual(names.map(n => n.id).sort(), [...ids].sort(), 'every system and product has a name');
  const stored = [...new Set(all.flatMap(p => (p.pins.vault || []).map(v => v[0])))];
  assert.ok(stored.length > 0, 'one colony holds goods');
  for (const type of stored) assert.equal(typeof (await (await fetch(`${s.url}/_esi/universe/types/${type}/${ESI_Q}`)).json()).volume, 'number', `type ${type}`);
  assert.equal(await s.log('unknown-paths.log'), '');
});

test('POST /_e2e/reset forgets every session, sign-in code and journal row', async t => {
  const s = await fake(t), {session} = await signIn(s), p = pkce();
  const code = new URL((await start(s, {pilot:FIOFKA, client:'android', challenge:p.challenge})).headers.get('location')).searchParams.get('code');
  await post(s, '/api/journal', session, {changes:[{kind:'goal', id:'goal-e2e', base:0, record:{id:'goal-e2e', title:'Fly a cruiser'}}]});
  const r = await fetch(`${s.url}/_e2e/reset`, {method:'POST'});
  assert.equal(r.status, 200);
  assert.deepEqual(await r.json(), {reset:true});
  assert.equal((await api(s, '/api/session', session)).status, 401, 'the session from before the reset');
  assert.equal((await redeem(s, {code, verifier:p.verifier})).status, 400, 'a code issued before the reset');
  const fresh = (await signIn(s)).session;
  assert.deepEqual(await (await api(s, '/api/journal?since=0&prefs=1', fresh)).json(), {rev:0, more:false, records:[]});
  assert.match(await s.log('server.log'), /POST \/_e2e\/reset 200\n/);
  assert.equal(await s.log('unknown-paths.log'), '');
});

// A bug in a handler must not take the fake backend down mid-run: the request gets a 500, the log says so, and the
// next request is served.
test('a handler that throws answers 500, is logged, and the server keeps serving', async t => {
  const s = await fake(t), {session} = await signIn(s);
  const r = await post(s, '/api/journal', session, {changes:[null]});
  assert.equal(r.status, 500);
  assert.match(await s.log('server.log'), /POST \/api\/journal 500/);
  assert.equal((await api(s, '/api/session', session)).status, 200);
});

// The same for a request the URL parser refuses (a raw request line no client sends, but nothing should stop the run).
test('a request target the server cannot parse answers 500 and the server keeps serving', async t => {
  const s = await fake(t), {port} = new URL(s.url);
  const status = await new Promise((ok, no) => {
    const c = createConnection({port, host:'127.0.0.1'}, () => c.write('GET http://[ HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n'));
    let got = ''; c.on('data', d => { got += d; }); c.on('end', () => ok(got.split(' ')[1])); c.on('error', no);
  });
  assert.equal(status, '500');
  assert.match(await s.log('server.log'), / GET http:\/\/\[ 500\n/);
  assert.equal((await fetch(`${s.url}/favicon.ico`)).status, 404);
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

// FR-012: the e2e app's direct calls arrive under these prefixes, with the app's own paths and query strings.
const ESI_Q = '?compatibility_date=2025-09-26&user_agent=Echelon';
test('/_esi/ serves the public ESI routes the app reads', async t => {
  const s = await fake(t), ok = async (r, what) => { assert.equal(r.status, 200, what); return r.json(); };
  const names = await ok(await fetch(`${s.url}/_esi/universe/names/${ESI_Q}`, {method:'POST', body:JSON.stringify([34, 60003760, 2124810474, 424242])}), 'names');
  assert.deepEqual(names.map(n => n.id), [34, 60003760, 2124810474], 'an unknown id is left out, as ESI would refuse it');
  assert.equal(names[0].name, 'Tritanium');
  const ids = await ok(await fetch(`${s.url}/_esi/universe/ids/${ESI_Q}`, {method:'POST', body:JSON.stringify(['tritanium'])}), 'ids');
  assert.deepEqual(ids.inventory_types, [{id:34, name:'Tritanium'}]);
  const type = await ok(await fetch(`${s.url}/_esi/universe/types/605/${ESI_Q}`), 'type');
  assert.equal(type.group_id, 25);
  assert.equal(type.capacity, 400);
  assert.equal((await ok(await fetch(`${s.url}/_esi/universe/groups/701/${ESI_Q}`), 'group')).category_id, 8);
  assert.equal((await ok(await fetch(`${s.url}/_esi/universe/stargates/50000010/${ESI_Q}`), 'gate')).destination.system_id, 30000144);
  assert.equal((await ok(await fetch(`${s.url}/_esi/universe/stations/60003760/${ESI_Q}`), 'station')).owner, 1000035);
  assert.equal((await ok(await fetch(`${s.url}/_esi/corporations/1000035/${ESI_Q}`), 'corp')).faction_id, 500001);
  assert.equal(typeof (await ok(await fetch(`${s.url}/_esi/status/${ESI_Q}`), 'status')).players, 'number');
  assert.ok((await ok(await fetch(`${s.url}/_esi/markets/prices/?compatibility_date=2025-09-26`), 'prices')).length > 0);
  assert.ok((await ok(await fetch(`${s.url}/_esi/industry/systems/${ESI_Q}`), 'industry')).length > 0);
  const orders = await fetch(`${s.url}/_esi/markets/10000002/orders/${ESI_Q}&type_id=34&order_type=buy&page=1`);
  assert.equal(orders.headers.get('x-pages'), '1');
  assert.ok((await ok(orders, 'orders')).every(o => o.type_id === 34 && o.is_buy_order));
  assert.deepEqual(await ok(await fetch(`${s.url}/_esi/markets/10000002/orders/${ESI_Q}&type_id=999&order_type=buy&page=1`), 'no orders'), []);
  assert.equal((await fetch(`${s.url}/_esi/universe/types/424242/${ESI_Q}`)).status, 404, 'a known route, an unknown id');
  // Every killmail the session fixture lists opens: the detail is read by the id and hash the Worker kept.
  const session = JSON.parse(await readFile(new URL('../android/e2e/fixtures/session.json', import.meta.url), 'utf8'));
  const refs = Object.values(session).flatMap(p => [...(p.operations?.killmails?.value?.losses || []), ...(p.operations?.killmails?.value?.kills || [])]);
  assert.ok(refs.length >= 2);
  for (const r of refs) { const km = await ok(await fetch(`${s.url}/_esi/killmails/${r.id}/${r.hash}/${ESI_Q}`), `killmail ${r.id}`); assert.equal(km.victim.ship_type_id, r.ship);assert.ok(Date.parse(km.killmail_time) < Date.now()); }
  assert.equal((await fetch(`${s.url}/_esi/killmails/${refs[0].id}/wrong/${ESI_Q}`)).status, 422, 'a wrong hash');
  assert.equal(await s.log('unknown-paths.log'), '');
});

// The item database (fly/itembrowser) browses category → group → item from the root list, and an item's detail reads its
// dogma attributes and its market group path: every step of that walk answers, with no unknown path.
test('/_esi/ serves the item database walk: categories, groups, types, dogma attributes and market groups', async t => {
  const s = await fake(t), get = async (path, what = path) => { const r = await fetch(`${s.url}/_esi/${path}${ESI_Q}`); assert.equal(r.status, 200, what); return r.json(); };
  const ids = await get('universe/categories/');
  assert.ok(ids.length > 1 && ids.every(Number.isInteger));
  for (const id of ids) {
    const c = await get(`universe/categories/${id}/`);
    assert.equal(c.category_id, id);
    for (const g of c.groups || []) assert.equal((await get(`universe/groups/${g}/`)).category_id, id, `group ${g} of category ${id}`);
  }
  const ship = await get('universe/categories/6/');
  assert.equal(ship.name, 'Ship');
  const frigate = await get(`universe/groups/${ship.groups[0]}/`);
  assert.equal(frigate.name, 'Frigate');
  assert.deepEqual(frigate.types, [587, 605, 16236]);
  for (const type of frigate.types) assert.equal((await get(`universe/types/${type}/`)).group_id, frigate.group_id, `type ${type}`);
  const rifter = await get('universe/types/587/');
  assert.equal(rifter.name, 'Rifter');
  assert.equal(rifter.market_group_id, 64);
  const dogma = new Map(rifter.dogma_attributes.map(a => [a.attribute_id, a.value]));
  assert.equal(dogma.get(182), 3327, 'requires Spaceship Command');
  for (const id of [...dogma.keys()].filter(id => ![182, 277].includes(id))) {
    const a = await get(`dogma/attributes/${id}/`);
    assert.equal(a.attribute_id, id);
    assert.ok(a.published && a.display_name && Number.isInteger(a.unit_id), `attribute ${id}`);
  }
  const path = [];
  for (let next = rifter.market_group_id; next !== undefined;) { const g = await get(`markets/groups/${next}/`); path.unshift(g.name); next = g.parent_group_id; }
  assert.deepEqual(path, ['Ships', 'Frigates', 'Minmatar']);
  // Exact-name search answers the item, and a type with no extra details still reads.
  const found = await (await fetch(`${s.url}/_esi/universe/ids/${ESI_Q}`, {method:'POST', body:JSON.stringify(['Rifter'])})).json();
  assert.deepEqual(found.inventory_types, [{id:587, name:'Rifter'}]);
  assert.equal((await get('universe/types/34/')).market_group_id, undefined);
  for (const path of ['dogma/attributes/999999/', 'markets/groups/999999/']) assert.equal((await fetch(`${s.url}/_esi/${path}${ESI_Q}`)).status, 404, `${path}: a known route, an unknown id`);
  assert.equal(await s.log('unknown-paths.log'), '');
});

// The Star map (plan/starmap) loads every live feed MapLive lists, and the cost indices, as soon as it opens: each one
// answers a list here, so a flow that opens the map logs no unknown path. The paths are read from MapLive.kt itself.
test('/_esi/ serves every live feed the Star map reads, in the shapes map.js liveFrom reads', async t => {
  const s = await fake(t), get = async path => { const r = await fetch(`${s.url}/_esi/${path}/?compatibility_date=2025-09-26`); assert.equal(r.status, 200, path); return r.json(); };
  const live = await readFile(new URL('../android/app/src/main/java/com/echelon/eve/core/map/MapLive.kt', import.meta.url), 'utf8');
  const feeds = [...live.match(/val FEEDS = listOf\((.*)\)/)[1].matchAll(/"(\w+)" to "([\w/]+)"/g)].map(([, key, path]) => [key, path]);
  assert.deepEqual(feeds.map(([key]) => key), ['kills', 'jumps', 'sov', 'fw', 'incursions']);
  for (const [key, path] of [...feeds, ['indices', live.match(/const val INDICES = "([\w/]+)"/)[1]]]) assert.ok(Array.isArray(await get(path)), `${key}: ${path}`);
  const sov = await get('sovereignty/map');
  assert.ok(sov.length > 0 && sov.every(x => Number.isInteger(x.system_id) && Number.isInteger(x.alliance_id || x.faction_id)));
  const fw = await get('fw/systems');
  assert.ok(fw.length > 0 && fw.every(x => Number.isInteger(x.solar_system_id) && Number.isInteger(x.occupier_faction_id) && x.victory_points < x.victory_points_threshold));
  assert.ok(fw.every(x => ['captured', 'contested', 'uncontested', 'vulnerable'].includes(x.contested)));
  assert.equal(await s.log('unknown-paths.log'), '');
});

test('/_images/ answers every image with a placeholder PNG', async t => {
  const s = await fake(t);
  for (const path of ['/_images/characters/2124810474/portrait?size=128', '/_images/types/34/icon?size=64', '/_images/types/1234/bp?size=64', '/_images/types/1234/bpc?size=64', '/_images/types/605/render?size=256', '/_images/corporations/98999901/logo?size=64']) {
    const r = await fetch(`${s.url}${path}`);
    assert.equal(r.status, 200, path);
    assert.equal(r.headers.get('content-type'), 'image/png');
    assert.deepEqual([...new Uint8Array(await r.arrayBuffer()).slice(0, 8)], [137, 80, 78, 71, 13, 10, 26, 10], 'PNG signature');
  }
  assert.equal((await fetch(`${s.url}/_images/elsewhere/1`)).status, 599);
});

test('/_evescout/ and /_zkill/ serve their synthetic feeds', async t => {
  const s = await fake(t);
  const sigs = await (await fetch(`${s.url}/_evescout/v2/public/signatures`)).json();
  assert.ok(sigs.length > 0 && sigs.every(x => x.signature_type === 'wormhole'));
  const kills = await (await fetch(`${s.url}/_zkill/api/regionID/10000043/pastSeconds/3600/`)).json();
  assert.ok(kills.length > 0 && kills.every(k => Date.parse(k.killmail_time) <= Date.now()));
  assert.deepEqual(await (await fetch(`${s.url}/_zkill/api/regionID/10000002/pastSeconds/3600/`)).json(), []);
  assert.equal(await s.log('unknown-paths.log'), '');
});

test('run on its own, the server listens on the loopback only (the emulator reaches it at 10.0.2.2) and writes to out/', async t => {
  const out = await mkdtemp(join(tmpdir(), 'echelon-e2e-'));
  const child = spawn(process.execPath, [fileURLToPath(new URL('../android/e2e/server.mjs', import.meta.url))], {env:{...process.env, E2E_PORT:'0', E2E_OUT:out}, stdio:['ignore', 'pipe', 'inherit']});
  t.after(async () => { child.kill(); await rm(out, {recursive:true, force:true}); });
  const line = await new Promise((ok, no) => { child.stdout.once('data', d => ok(String(d))); child.once('exit', code => no(new Error(`exited ${code}`))); });
  const [, host, port] = line.match(/listening on http:\/\/([\d.]+):(\d+)/);
  assert.equal(host, '127.0.0.1');
  assert.equal((await fetch(`http://127.0.0.1:${port}/api/public/pilots`)).status, 200);
  // Not reachable from the network: the machine's own LAN address (when it has one) refuses the connection.
  const lan = Object.values(networkInterfaces()).flat().find(i => i.family === 'IPv4' && !i.internal)?.address;
  if (lan) await assert.rejects(fetch(`http://${lan}:${port}/api/public/pilots`), lan);
  assert.match(await readFile(join(out, 'server.log'), 'utf8'), /GET \/api\/public\/pilots 200/);
});
