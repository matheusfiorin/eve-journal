// The fake backend for the Android E2E build (docs/briefs/android-e2e-ci.md, Contracts). The e2e app sends every request
// here: the Worker API at /, and public ESI, the image server, EVE-Scout and zKillboard under /_esi/, /_images/,
// /_evescout/ and /_zkill/ (FR-012). It serves only the synthetic fixtures in ./fixtures (FR-004). A path it does not
// know answers 599 and is appended to out/unknown-paths.log, which fails the job (FR-003). No dependencies.
import {STATUS_CODES, createServer} from 'node:http';
import {appendFile, mkdir, readFile, readdir} from 'node:fs/promises';
import {createHash, randomBytes} from 'node:crypto';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';

export const OUT = fileURLToPath(new URL('./out/', import.meta.url));
export const FIXTURES = fileURLToPath(new URL('./fixtures/', import.meta.url));
export const PILOTS = [2124810474, 2124815118];
export const SCHEME = 'echelon-e2e';
const DAY = 86400000, SESSION_MS = 7 * DAY;
const CHALLENGE = /^[A-Za-z0-9_-]{43}$/;
const MARKET_TAG = '"e2e-market-1"';
// A 1x1 PNG in the app's surface green: every portrait, icon, render and logo (the app draws its own ring around it).
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGPQcDcDAAFAAKYlsxhGAAAAAElFTkSuQmCC', 'base64');
const IMAGE = /^\/_images\/(characters|corporations|alliances|types)\/\d+\/(portrait|logo|icon|render)$/;
const ZKILL = /^\/_zkill\/api\/regionID\/(\d+)\/pastSeconds\/\d+\/?$/;

class Answer { constructor(status, body, headers = {}) { Object.assign(this, {status, body, headers}); } }
const json = (body, status = 200, headers = {}) => new Answer(status, body, headers);
const fail = (status, error) => json({error}, status);

// Fixtures keep times relative to now: "{now+30h}" is an ISO time, "{ms now-2h}" epoch ms, "{day now-48h}" a date.
const WHEN = /^\{(ms |day )?now([+-]\d+(?:\.\d+)?)h\}$/;
export function dated(value, now) {
  if (typeof value === 'string') {
    const m = value.match(WHEN); if (!m) return value;
    const t = Math.round(now + Number(m[2]) * 3600000);
    return m[1] === 'ms ' ? t : m[1] === 'day ' ? new Date(t).toISOString().slice(0, 10) : new Date(t).toISOString();
  }
  if (Array.isArray(value)) return value.map(v => dated(v, now));
  if (value && typeof value === 'object') return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, dated(v, now)]));
  return value;
}

async function load(dir) {
  const out = {};
  for (const f of (await readdir(dir)).filter(f => f.endsWith('.json'))) out[f.slice(0, -5)] = JSON.parse(await readFile(join(dir, f), 'utf8'));
  return out;
}

// The wing room (worker/wingroom.js), as much of it as a flow needs so the app's WingChannel connects and stays connected
// (without it the app shows "Reconnecting" on every screen): the RFC 6455 handshake, the `state` snapshot first and
// presence on every join, leave and presence message, as attach() and webSocketMessage() do; a pong for OkHttp's
// heartbeat ping and a close for a close. The room starts empty and keeps nothing: the other messages a client sends
// (timers, pings, plans, status) would only go to the wingmate, who is never connected in a flow, so they are dropped.
// Frames are one per message (OkHttp does not fragment) and at most 8 KiB, the Worker's MAX_MESSAGE.
const WS_GUID = '258EAFA5-E914-47DA-95CA-C5AB0DC85B11', WS_MAX = 8192, PROTOCOL = 2;
const frame = (op, data = Buffer.alloc(0)) => {
  const body = Buffer.from(data), len = body.length;
  const head = len < 126 ? Buffer.from([0x80 | op, len]) : Buffer.from([0x80 | op, 126, len >> 8, len & 0xff]);
  return Buffer.concat([head, body]);
};
function wingRoom({now, name}) {
  const peers = new Set();
  const send = (peer, msg) => { if (!peer.socket.destroyed) peer.socket.write(frame(1, JSON.stringify(msg))); };
  const presence = () => {
    const by = new Map();
    for (const {pilot, timers} of peers) by.set(pilot, {pilot, name:name(pilot), online:true, timers:Math.max(timers, by.get(pilot)?.timers ?? 0)});
    return [...by.values()];
  };
  const broadcastPresence = () => { const msg = {type:'presence', from:0, at:now(), presence:presence()}; for (const peer of peers) send(peer, msg); };
  const leave = peer => { if (peers.delete(peer)) broadcastPresence(); };
  function onFrame(peer, op, data) {
    if (op === 0x8) { peer.socket.end(frame(0x8, data.subarray(0, 2))); return leave(peer); }
    if (op === 0x9) return peer.socket.write(frame(0xa, data));
    if (op !== 0x1) return;
    let msg; try { msg = JSON.parse(data.toString('utf8')); } catch { return send(peer, {type:'error', from:0, at:now(), code:'bad_json'}); }
    if (msg?.type === 'presence') { peer.timers = Number.isSafeInteger(msg.timers) && msg.timers >= 0 ? Math.min(msg.timers, 99) : 0; broadcastPresence(); }
  }
  return {
    join(req, socket, head, s) {
      const accept = createHash('sha1').update(`${req.headers['sec-websocket-key']}${WS_GUID}`).digest('base64');
      socket.setNoDelay(true);
      socket.write(`HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ${accept}\r\n\r\n`);
      const peer = {socket, pilot:s.pilot, timers:0};
      peers.add(peer);
      socket.on('close', () => leave(peer));
      let buf = Buffer.from(head || []);
      socket.on('data', d => {
        buf = Buffer.concat([buf, d]);
        while (buf.length >= 2) {
          let len = buf[1] & 0x7f, at = 2;
          if (len === 126) { if (buf.length < 4) return; len = buf.readUInt16BE(2); at = 4; }
          // A client frame must be masked (RFC 6455 5.1); a 64-bit length is far past WS_MAX.
          if (!(buf[1] & 0x80) || len === 127 || len > WS_MAX) { socket.end(frame(0x8, Buffer.from([0x03, 0xf1]))); return leave(peer); }
          if (buf.length < at + 4 + len) return;
          const mask = buf.subarray(at, at + 4), data = Buffer.from(buf.subarray(at + 4, at + 4 + len).map((b, i) => b ^ mask[i % 4]));
          const op = buf[0] & 0x0f;
          buf = buf.subarray(at + 4 + len);
          onFrame(peer, op, data);
        }
      });
      send(peer, {type:'state', from:0, at:now(), proto:PROTOCOL, timers:[], items:[], presence:presence(), statuses:[], session:null, sessions:[]});
      broadcastPresence();
    },
    // A reset forgets every session, so the sockets opened with them go too; close() ends them before the server stops.
    closeAll() { for (const peer of [...peers]) { peers.delete(peer); peer.socket.end(frame(0x8, Buffer.from([0x03, 0xe8]))); peer.socket.destroySoon?.(); } },
  };
}

export async function startServer({port = 8787, host = '127.0.0.1', out = OUT, fixtures = FIXTURES, now = Date.now} = {}) {
  await mkdir(out, {recursive:true});
  const data = await load(fixtures), fx = name => dated(data[name], now());
  const codes = new Map(), sessions = new Map(), journal = {rows:new Map(), rev:0};
  const room = wingRoom({now, name:pilot => fx('public-pilots').pilots.find(p => p.characterId === pilot)?.name ?? null});
  let issued = 0;
  // run.mjs calls POST /_e2e/reset before every attempt (retries too): no flow sees what an earlier one left here. The
  // Worker has no such route; it exists only in this fake backend.
  function reset() {
    codes.clear(); sessions.clear(); journal.rows.clear(); journal.rev = 0; issued = 0; room.closeAll();
    return json({reset:true});
  }

  // The Worker's mobile sign-in (worker/index.js /auth/start with client=android, then /api/mobile/redeem), minus EVE SSO:
  // the code goes straight back to the app, and the redeem checks the PKCE pair for real.
  function authStart(q) {
    const pilot = Number(q.get('pilot')), challenge = q.get('challenge') || '';
    if (!PILOTS.includes(pilot) || q.get('client') !== 'android' || !CHALLENGE.test(challenge)) return fail(400, 'Send a wing pilot, client=android and a PKCE challenge.');
    const code = `e2e-${pilot}-${++issued}`;
    codes.set(code, {pilot, challenge});
    return new Answer(302, null, {Location:`${SCHEME}://auth/callback?code=${code}&pilot=${pilot}`, pilot});
  }
  function redeem(body) {
    const got = codes.get(body?.code), verifier = typeof body?.verifier === 'string' ? body.verifier : '';
    if (!got || createHash('sha256').update(verifier).digest('base64url') !== got.challenge) return fail(400, 'That sign-in code is unknown, used or for another verifier.');
    codes.delete(body.code);
    const session = `e2e-${randomBytes(30).toString('base64url').slice(0, 39)}`, expires = now() + SESSION_MS;
    sessions.set(session, {pilot:got.pilot, expires});
    return json({pilot:got.pilot, session, expires}, 200, {pilot:got.pilot});
  }

  // The caller's session (Authorization: Bearer), as the Worker's session(): unknown or expired is a 401.
  function caller(req) {
    const token = req.headers.authorization?.match(/^Bearer (\S+)$/)?.[1], s = token && sessions.get(token);
    return s && s.expires > now() ? {...s, token} : null;
  }

  // The Worker's journal protocol (ui/syncplan.js), as the web's mocked backend runs it: one rev counter, goals shared
  // by the wing, everything else (prefs included) owned by its pilot.
  function journalPull(s, q) {
    const since = Number(q.get('since')) || 0;
    const records = [...journal.rows.values()].filter(r => r.rev > since && (r.owner === 0 || r.owner === s.pilot) && (r.kind !== 'pref' || q.get('prefs') === '1'))
      .sort((a, b) => a.rev - b.rev).map(({kind, id, rev, record}) => ({kind, id, rev, record}));
    return json({rev:journal.rev, more:false, records});
  }
  function journalPush(s, body) {
    if (!Array.isArray(body?.changes)) return fail(400, 'Send changes.');
    const applied = [], conflicts = [], denied = [];
    for (const c of body.changes) {
      const key = `${c.kind}:${c.id}`, row = journal.rows.get(key), owner = c.kind === 'goal' ? 0 : s.pilot;
      if (row && row.owner !== owner) { denied.push({kind:c.kind, id:c.id}); continue; }
      // As the Worker: only a row that exists can conflict; a missing row is created whatever base the device saw.
      if (row && row.rev !== c.base) { conflicts.push({kind:row.kind, id:row.id, rev:row.rev, record:row.record}); continue; }
      if (!row && c.record === null) { applied.push({kind:c.kind, id:c.id, rev:0}); continue; }
      journal.rows.set(key, {kind:c.kind, id:c.id, owner, record:c.record, rev:++journal.rev});
      applied.push({kind:c.kind, id:c.id, rev:journal.rev});
    }
    return json({applied, conflicts, denied});
  }

  // Public ESI under /_esi/ (core/esi/EveNames.kt and the planners' direct calls), from esi.json. A route ESI has but
  // with an id the fixtures lack is a 404, as ESI answers; a route that is not here at all is unknown (599).
  function esi(m, path, q, body) {
    const e = fx('esi'), p = path.replace(/\/?$/, '/'), id = Number(p.match(/(\d+)\/$/)?.[1]), known = (v, f = x => x) => v === undefined ? fail(404, 'Not found.') : json(f(v));
    const name = Object.entries(e.names);
    if (m === 'POST' && p === 'universe/names/') return Array.isArray(body) ? json(body.filter(i => e.names[i]).map(i => ({id:i, name:e.names[i]}))) : fail(400, 'Send ids.');
    if (m === 'POST' && p === 'universe/ids/') {
      if (!Array.isArray(body)) return fail(400, 'Send names.');
      const found = body.flatMap(n => name.filter(([, v]) => v.toLowerCase() === String(n).toLowerCase()).map(([i, v]) => ({id:Number(i), name:v})));
      const characters = found.filter(f => PILOTS.includes(f.id)), inventory_types = found.filter(f => f.id < 500000);
      return json({...(characters.length ? {characters} : {}), ...(inventory_types.length ? {inventory_types} : {})});
    }
    if (m !== 'GET') return null;
    if (p === 'status/') return json(e.status);
    if (p === 'markets/prices/') return json(e.prices);
    if (p === 'industry/systems/') return json(e.industrySystems);
    if (p === 'universe/system_kills/') return json(e.systemKills);
    if (p === 'universe/system_jumps/') return json(e.systemJumps);
    if (p === 'incursions/') return json(e.incursions);
    if (/^markets\/\d+\/orders\/$/.test(p)) return json(e.buyOrders[`${p.split('/')[1]}:${q.get('type_id')}`] || [], 200, {'X-Pages':'1'});
    if (/^universe\/types\/\d+\/$/.test(p)) return known(e.names[id] && id < 500000 ? id : undefined, () => ({type_id:id, name:e.names[id], group_id:(e.types[id] || [1])[0], capacity:e.capacity[id] || 0, volume:1, ...(e.packaged[id] ? {packaged_volume:e.packaged[id]} : {})}));
    if (/^universe\/groups\/\d+\/$/.test(p)) return known(e.groups[id], g => ({group_id:id, ...g}));
    if (/^universe\/categories\/\d+\/$/.test(p)) return known(e.categories[id], c => ({category_id:id, ...c}));
    if (/^universe\/stargates\/\d+\/$/.test(p)) return known(e.stargates[id], to => ({stargate_id:id, destination:{system_id:to}}));
    if (/^universe\/stations\/\d+\/$/.test(p)) return known(e.stations[id], st => ({station_id:id, ...st}));
    if (/^corporations\/\d+\/$/.test(p)) return known(e.corporations[id]);
    if (/^characters\/\d+\/$/.test(p)) return known(e.characters[id]);
    // A killmail by id and hash (fly/killmails): a wrong hash is a 422, as ESI answers.
    if (/^killmails\/\d+\/\w+\/$/.test(p)) { const [, kid, hash] = p.split('/'), k = e.killmails[kid]; return k && k.hash === hash ? json(k.killmail) : fail(k ? 422 : 404, 'Invalid killmail_id and/or killmail_hash.'); }
    if (/^characters\/\d+\/corporationhistory\/$/.test(p)) return known(e.characters[Number(p.split('/')[1])] && e.corporationHistory);
    return null;
  }

  const market = req => req.headers['if-none-match'] === MARKET_TAG ? new Answer(304, null, {ETag:MARKET_TAG}) : json(fx('market'), 200, {ETag:MARKET_TAG});

  // Worker routes that need a session, by "METHOD path".
  const SESSION = new Set(['GET /api/session', 'POST /api/sync', 'GET /api/wing', 'GET /api/live', 'GET /api/corp', 'GET /api/assets', 'GET /api/journal', 'POST /api/journal', 'GET /api/mail',
    'POST /api/push/register', 'POST /api/session/revoke', 'POST /api/disconnect', 'POST /api/forget']);
  // GET /api/mail like the Worker: only a mail in the pilot's own stored headers, and only with the mail scope.
  function mailBody(s, q) {
    const id = Number(q.get('id'));
    if (!Number.isSafeInteger(id) || id <= 0) return fail(400, 'Send a mail id.');
    const op = fx('session')[s.pilot]?.operations?.mail;
    const header = op?.value?.mails?.find(x => x.id === id);
    if (!header) return fail(404, 'That mail is not one of yours.');
    if (op.permission === false) return fail(403, 'Permission not granted. Reconnect to allow reading mail.');
    const got = fx('mail')[id];
    if (!got) return fail(404, 'That mail is gone (deleted in game).');
    const {to, ...rest} = header;
    return json({mailId:id, body:got.body, truncated:got.truncated, ...rest, to}, 200, {'Cache-Control':'no-store'});
  }
  function signedIn(req, p, m, q, body) {
    const s = caller(req);
    if (!s) return fail(401, 'Backend session expired.');
    const a = (() => {
      if (p === '/api/session' || p === '/api/sync') return json({...fx('session')[s.pilot], expires:s.expires});
      if (p === '/api/wing') return json(fx('wing'));
      if (p === '/api/live') return json(fx('live')[s.pilot]);
      if (p === '/api/corp') return json(fx('corp'));
      if (p === '/api/assets') return json(fx('assets'));
      if (p === '/api/journal') return m === 'GET' ? journalPull(s, q) : journalPush(s, body);
      if (p === '/api/mail') return mailBody(s, q);
      if (p === '/api/push/register') return json({registered:true});
      sessions.delete(s.token);
      if (p === '/api/session/revoke') return json({revoked:true});
      if (p === '/api/disconnect') return json({disconnected:true, revoked:true});
      return json({forgotten:true, revoked:true, goals:false});
    })();
    a.headers.pilot = s.pilot;
    return a;
  }

  async function route(req, url, body) {
    const p = url.pathname, m = req.method, q = url.searchParams;
    if (m === 'POST' && p === '/_e2e/reset') return reset();
    if (m === 'GET' && p === '/auth/start') return authStart(q);
    if (m === 'POST' && p === '/api/mobile/redeem') return redeem(body);
    if (m === 'GET' && p === '/api/public/pilots') return json(fx('public-pilots'));
    if (m === 'GET' && p === '/api/market') return market(req);
    if (m === 'GET' && p === '/api/market/universe') return json(fx('universe'));
    // The wing room (worker/index.js /api/wing/socket): a WebSocket for a signed-in pilot, 426 without an upgrade. The
    // upgrade handler below opens the room on a 101.
    if (m === 'GET' && p === '/api/wing/socket') {
      if (req.headers.upgrade?.toLowerCase() !== 'websocket') return fail(426, 'Open this with a WebSocket.');
      const s = caller(req);
      if (!s) return fail(401, 'Backend session expired.');
      if (!req.headers['sec-websocket-key']) return fail(400, 'Send a WebSocket key.');
      return new Answer(101, null, {pilot:s.pilot});
    }
    // Chrome asks for it when the Custom Tab loads /auth/start.
    if (m === 'GET' && p === '/favicon.ico') return fail(404, 'Not found.');
    if (SESSION.has(`${m} ${p}`)) return signedIn(req, p, m, q, body);
    if (p.startsWith('/_esi/')) return esi(m, p.slice('/_esi/'.length), q, body);
    if (m === 'GET' && IMAGE.test(p)) return new Answer(200, PNG, {'Content-Type':'image/png', 'Cache-Control':'max-age=86400'});
    if (m === 'GET' && p === '/_evescout/v2/public/signatures') return json(fx('evescout'));
    if (m === 'GET' && ZKILL.test(p)) return json(fx('zkill').regions[p.match(ZKILL)[1]] || []);
    return null;
  }

  // One request: its answer (599 and a line in unknown-paths.log when no route knows it) and a line in server.log.
  async function handle(req, raw) {
    const url = new URL(req.url, 'http://fake');
    let body = null; try { body = raw ? JSON.parse(raw) : null; } catch { body = null; }
    let a = await route(req, url, body);
    if (!a) {
      await appendFile(join(out, 'unknown-paths.log'), `${req.method} ${url.pathname}\n`);
      a = fail(599, 'Unknown path in the e2e fake backend.');
    }
    const {pilot, ...headers} = a.headers, binary = Buffer.isBuffer(a.body);
    await appendFile(join(out, 'server.log'), `${new Date().toISOString()} ${req.method} ${url.pathname} ${a.status}${pilot ? ` pilot=${pilot}` : ''}\n`);
    return {status:a.status, headers:{...(a.body == null || binary ? {} : {'Content-Type':'application/json'}), ...headers}, body:a.body == null ? Buffer.alloc(0) : binary ? a.body : Buffer.from(JSON.stringify(a.body))};
  }
  // A bug in a handler, a request target the URL parser refuses or a failed log write must not stop the server mid-run:
  // the request gets a 500 in server.log (path without its query), the stack goes to stderr (server.out in CI, scanned
  // and uploaded), and the next request is served.
  async function answer(req, raw) {
    try { return await handle(req, raw); } catch (e) {
      const path = String(req.url).split('?')[0];
      console.error(`${req.method} ${path}:`, e);
      await appendFile(join(out, 'server.log'), `${new Date().toISOString()} ${req.method} ${path} 500\n`).catch(() => {});
      return {status:500, headers:{'Content-Type':'application/json'}, body:Buffer.from(JSON.stringify({error:'The e2e fake backend failed.'}))};
    }
  }

  const server = createServer(async (req, res) => {
    const raw = await new Promise(ok => { const parts = []; req.on('data', d => parts.push(d)); req.on('end', () => ok(Buffer.concat(parts).toString('utf8'))); });
    const a = await answer(req, raw);
    res.writeHead(a.status, a.headers);
    res.end(a.body);
  });
  // A WebSocket handshake (OkHttp's wing socket) arrives here, not as a request. A 101 joins the wing room; anything
  // else is answered as a plain HTTP response.
  server.on('upgrade', async (req, socket, head) => {
    socket.on('error', () => {});
    const a = await answer(req, ''), s = a.status === 101 && caller(req);
    if (s) return room.join(req, socket, head, s);
    const fields = Object.entries({...a.headers, 'Content-Length':a.body.length, Connection:'close'}).map(([k, v]) => `${k}: ${v}\r\n`).join('');
    socket.end(Buffer.concat([Buffer.from(`HTTP/1.1 ${a.status} ${STATUS_CODES[a.status] || ''}\r\n${fields}\r\n`), a.body]));
  });
  await new Promise(ok => server.listen(port, host, ok));
  return {url:`http://${host}:${server.address().port}`, close:() => new Promise(ok => { room.closeAll(); server.close(ok); server.closeAllConnections(); })};
}

// node android/e2e/server.mjs: 127.0.0.1:8787, which the emulator reaches as 10.0.2.2:8787 (nothing on the network
// can), E2E_PORT to change the port; logs in android/e2e/out/ (E2E_OUT).
if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const s = await startServer({port:Number(process.env.E2E_PORT ?? 8787), out:process.env.E2E_OUT || OUT});
  console.log(`Echelon e2e fake backend listening on ${s.url}`);
}
