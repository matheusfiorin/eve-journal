// The wing room: one Durable Object (SQLite-backed, WebSocket Hibernation API) shared by the two pilots' Android apps. It keeps the
// shared timers and the last 50 shared items (plans, pings) in its own SQLite, fans messages out to the other pilot's sockets, and
// (only with FCM secrets) sends a push to a wingmate whose app is not connected. Since protocol 3 it also holds the wormhole chain
// (chain.js, one chain per room). Everything in it is private to the two pilots: the only log line is a count of refused chain ops
// by error kind, and a message's text, label, route or system never leaves the room except to the other pilot.
//
// Protocol: JSON {type, id, from, at, ...}; the server sets `from` (the authenticated pilot) and `at` (ms), whatever the client sent.
//   client -> room: timer.upsert {timer}, timer.remove {timer:{id}}, plan.share {plan}, ping {kind, text?, system?}, presence {timers},
//                   status {status} (live presence: system, ship, docked, activity, destination route; status.share false clears it),
//                   ack {ref, kind} (seen / onit / cant on a ping or plan), session.start {session}, session.contrib {contrib}, session.end,
//                   session.op {op:{id, timer?, gas, startedAt, endedAt?, units, m3, value}} (one operation of the running session, e.g. one gas
//                   site: upserted by id, only its owner may change it, no push), session.add {amount, note?} (ISK a pilot adds by hand to the
//                   session, negative to correct one; the wingmate gets a short push for a positive amount),
//                   ping.cancel {ref} (the ping's own sender only), chain.sync {since?} (subscribes the socket to chain frames),
//                   chain.op {ops:[≤50]} (32 KB), chain.push {kinds} (which chain pushes this pilot wants)
//   room -> client: state {timers, items, presence, statuses, session, sessions} first on connect, then the others' messages, presence
//                   on every join/leave, status {status|null}, ack {ref, kind}, session.start|session.update|session.end {session}
//                   (these three go to the sender too: the room computes them), error {code}, ping.cancel {ref},
//                   chain.ops {ops:[{seq, by, at, ...op}], rejected?, dropped?} (rejected/dropped only to the op's sender),
//                   chain.state {seq, epoch, part, parts, chunk} (a snapshot in ≤ 256 KB frames), chain.push {kinds}
// Every type added after the first release is optional on both sides: an app that does not know one skips it, and the room answers
// `unknown_type` to a type it does not know, which the apps ignore.
// Compatibility rules (tests/wingroom.test.js, WingCompatTest.kt): the first release's fields (timers, items, presence in `state`; timer,
// plan, ping and presence frames) are never renamed or removed; additions are new optional fields or new types. The pilots may run
// different app versions against one room, so an app skips what it does not know and the room skips what it does not know. `proto` in
// the `state` hello says which revision the room speaks (1 = timers, plans, pings, presence; 2 = + status, ack, sessions); an app may
// use it to hide a feature the room lacks, but must work without it (a room from before it sent none). 3 = + the chain, rally and
// alert pings and ping.cancel; a socket gets chain frames only after it sent chain.sync, so a protocol 2 app never sees one.
// Not extending cloudflare:workers' DurableObject keeps this importable in Node tests; the class-with-constructor(state, env) form is
// still a valid Durable Object.
import {validate, apply as applyOp, housekeep, snapshot as chainSnapshot, empty, timeLeft, TIME} from '../chain.js';

/** The revision of this protocol; see the compatibility rules above. */
export const PROTOCOL = 3, SCHEMA_VERSION = 3;
export const DAY = 86400000, MAX_MESSAGE = 8192, MAX_ITEMS = 50, MAX_TIMERS = 100, RATE_WINDOW = 10000, RATE_MAX = 40;
/** A live status older than this is no longer shown; a session left running this long is ended by the next start. */
export const STATUS_TTL = 12 * 3600000, SESSION_MAX = DAY, MAX_SESSIONS = 10, MAX_ROUTE = 60, MAX_VISITED = 200, MAX_ISK = 1e13, MAX_OPS = 60, MAX_ADDS = 50;
const PING_KINDS = ['undock', 'help', 'omw', 'docked', 'custom', 'rally', 'alert'], PLAN_KINDS = ['sell', 'haul', 'explore'];
export const ACTIVITIES = ['idle', 'mining', 'exploring', 'hauling', 'ratting', 'pvp'], ACK_KINDS = ['seen', 'onit', 'cant'];
const str = (v, max) => typeof v === 'string' && v.length > 0 && v.length <= max;
const num = v => Number.isFinite(v) && v >= 0;
const isSystem = v => Number.isSafeInteger(v) && v > 30000000 && v < 33000000;
const opt = v => v === undefined || v === null;

/** A timer as the room stores it: validated, owner forced to the sender. Returns null for a malformed one. */
export function cleanTimer(t, pilot) {
  if (!t || typeof t !== 'object' || !str(t.id, 64) || !str(t.kind, 32) || !num(t.startedAt) || !num(t.durationMs) || t.durationMs > 7 * DAY) return null;
  if (t.label !== undefined && t.label !== null && !(typeof t.label === 'string' && t.label.length <= 80)) return null;
  if (t.pausedAt !== undefined && t.pausedAt !== null && !num(t.pausedAt)) return null;
  const meta = t.meta && typeof t.meta === 'object' && !Array.isArray(t.meta) ? t.meta : {};
  if (JSON.stringify(meta).length > 2048) return null;
  return {id: t.id, kind: t.kind, label: t.label || '', startedAt: t.startedAt, durationMs: t.durationMs, ...(t.pausedAt ? {pausedAt: t.pausedAt} : {}), owner: pilot, shared: t.shared !== false, meta};
}
function cleanPlan(p) {
  if (!p || typeof p !== 'object' || !PLAN_KINDS.includes(p.kind) || !str(p.title, 80)) return null;
  const route = Array.isArray(p.route) ? p.route.filter(n => Number.isSafeInteger(n) && n > 30000000 && n < 33000000).slice(0, 60) : [];
  const out = {kind: p.kind, title: p.title, summary: typeof p.summary === 'string' ? p.summary.slice(0, 400) : '', route};
  return JSON.stringify(out).length > 4096 ? null : out;
}
/**
 * A pilot's live status as the room keeps it: where they are, in what, doing what, and where they are heading (follow mode).
 * Every field is optional, but a field that is present must be well formed; null for a malformed one. {share:false} is a clear.
 */
export function cleanStatus(s) {
  if (!s || typeof s !== 'object' || Array.isArray(s)) return null;
  if (s.share === false) return {share: false};
  if (!opt(s.system) && !isSystem(s.system)) return null;
  if (!opt(s.docked) && typeof s.docked !== 'boolean') return null;
  if (!opt(s.shipType) && !(Number.isSafeInteger(s.shipType) && s.shipType > 0 && s.shipType < 1e9)) return null;
  if (!opt(s.ship) && !(typeof s.ship === 'string' && s.ship.length <= 64)) return null;
  if (!opt(s.activity) && !ACTIVITIES.includes(s.activity)) return null;
  if (!opt(s.destination) && !isSystem(s.destination)) return null;
  if (!opt(s.route) && !(Array.isArray(s.route) && s.route.length <= MAX_ROUTE && s.route.every(isSystem))) return null;
  const out = {share: true, activity: s.activity || 'idle'};
  for (const k of ['system', 'docked', 'shipType', 'ship', 'destination']) if (!opt(s[k]) && s[k] !== '') out[k] = s[k];
  if (s.route?.length) out.route = s.route;
  return out;
}
/** A session as a pilot starts it: an activity (not idle), and optionally an ISK goal, a system and a title. */
export function cleanSession(s) {
  if (!s || typeof s !== 'object' || !ACTIVITIES.includes(s.activity) || s.activity === 'idle') return null;
  if (!opt(s.goal) && !(num(s.goal) && s.goal <= MAX_ISK)) return null;
  if (!opt(s.where) && !isSystem(s.where)) return null;
  if (!opt(s.title) && !(typeof s.title === 'string' && s.title.length <= 80)) return null;
  return {activity: s.activity, ...(s.goal ? {goal: s.goal} : {}), ...(s.where ? {where: s.where} : {}), ...(s.title ? {title: s.title} : {})};
}
/** What a pilot reports of their own part in a session: ISK made (a wallet change can be negative) and units mined. */
export function cleanContrib(c) {
  if (!c || typeof c !== 'object') return null;
  if (!opt(c.isk) && !(Number.isFinite(c.isk) && Math.abs(c.isk) <= MAX_ISK)) return null;
  if (!opt(c.units) && !(Number.isSafeInteger(c.units) && c.units >= 0 && c.units <= 1e12)) return null;
  if (opt(c.isk) && opt(c.units)) return null;
  return {...(opt(c.isk) ? {} : {isk: Math.round(c.isk)}), ...(opt(c.units) ? {} : {units: c.units})};
}
/**
 * One operation of a session (a timer's worth of work, e.g. one gas site) as its owner reports it: the gas type, when it ran, and the
 * app's estimate of units, volume and ISK so far. Null for a malformed one. `by` is the room's (the sender), never the client's.
 */
export function cleanOp(o, pilot) {
  if (!o || typeof o !== 'object' || !str(o.id, 64) || !(Number.isSafeInteger(o.gas) && o.gas > 0 && o.gas < 1e9) || !num(o.startedAt) || !(Number.isSafeInteger(o.units) && o.units >= 0 && o.units <= 1e12)) return null;
  if (!opt(o.timer) && !str(o.timer, 64)) return null;
  if (!opt(o.endedAt) && !(num(o.endedAt) && o.endedAt >= o.startedAt)) return null;
  if (!(num(o.m3) && o.m3 <= 1e12) || !(num(o.value) && o.value <= MAX_ISK)) return null;
  return {id: o.id, by: pilot, ...(o.timer ? {timer: o.timer} : {}), gas: o.gas, startedAt: o.startedAt, ...(o.endedAt ? {endedAt: o.endedAt} : {}), units: o.units, m3: Math.round(o.m3 * 100) / 100, value: Math.round(o.value)};
}
/** ISK a pilot adds to a session by hand: a non-zero amount (negative corrects a mistake) and a short note. */
export function cleanAdd(a) {
  if (!a || typeof a !== 'object' || !Number.isFinite(a.amount) || Math.abs(a.amount) < 1 || Math.abs(a.amount) > MAX_ISK) return null;
  if (!opt(a.note) && !(typeof a.note === 'string' && a.note.length <= 80)) return null;
  return {amount: Math.round(a.amount), ...(a.note ? {note: a.note} : {})};
}
const sum = (list, f) => list.reduce((a, x) => a + f(x), 0);
/** A session's totals over both pilots: the summary both phones keep when it ends. value = what the gas ops mined + what was added; isk is the wallet. */
export function sessionTotals(session) {
  const parts = Object.values(session.contrib || {}), systems = new Set(parts.flatMap(p => p.systems || []));
  const mined = sum(session.ops || [], o => o.value), added = sum(session.adds || [], a => a.amount);
  return {isk: sum(parts, p => p.isk || 0), units: sum(parts, p => p.units || 0), timers: sum(parts, p => p.timers || 0), systems: systems.size, mined, added, value: mined + added};
}
/**
 * The chain (D-22, D-23, D-29): a chain.op may be 32 KB (a 100-row paste chunk), everything else stays at MAX_MESSAGE; chain.state
 * and catch-up frames stay under MAX_PART; the room keeps CHAIN_LOG applied ops (the replay window and the opId memory in one);
 * a chain.link push is sent at most once per LINK_PUSH_GAP per receiver.
 */
export const MAX_CHAIN_MESSAGE = 32768, MAX_CHAIN_OPS = 50, MAX_PART = 262144, CHAIN_LOG = 1000, LINK_PUSH_GAP = 300000, CHAIN_PUSH = ['chain.link', 'chain.critical'];
const MAIN = 'main', H = 3600000, PASTE_HOLD = 30000, STAGE_H = {decaying: 24, eol: 4, critical: 1}, NO_TYPES = {};
const CHAIN_TYPES = ['chain.op', 'chain.sync', 'chain.push'];
// Error texts are fixed strings except these two, which name a field the client sent: the log keeps only the kind.
const rejectKind = (op, error) => `${error === 'unknown op' || !op ? '?' : op.op}:${error.replace(/^(unknown field|invalid) .*/, '$1')}`;
/** When a housekeeping pass has something to do for this row (D-27); null when nothing ever comes due. Mirrors chain.housekeep. */
export function linkDue(l, now) {
  if (l.type !== 'wormhole') return null;
  if (l.collapsed) return l.collapsed + DAY;
  const t = timeLeft(l, NO_TYPES, now), end = Math.round(t.end), si = TIME.indexOf(t.stage);
  if (si > TIME.indexOf(l.time)) return now;
  return si < 3 ? Math.min(end + H, Math.round(end - STAGE_H[TIME[si + 1]] * H)) : end + H;
}
const sysDue = (s, c, deg) => deg.has(s.id) || s.locked || c.home === s.id ? null : (s.idle ?? s.at) + DAY;
const sigDue = g => g.gone ? g.gone + (g.after || 0) : null;
// chain.js writes tombstones without telling `touch`; a proxy notes which keys changed so only those rows are written.
const tracked = (t, dirty) => new Proxy(t, {set(o, k, v) { o[k] = v; dirty.add(k); return true; }, deleteProperty(o, k) { delete o[k]; dirty.add(k); return true; }});
/** Splits a string into pieces whose JSON form (escaped inside a frame) stays under `budget` UTF-8 bytes. */
export function parts(text, budget) {
  const out = [];
  for (let i = 0; i < text.length;) { let n = Math.min(text.length - i, budget); while (enc.encode(JSON.stringify(text.slice(i, i + n))).length > budget) n = Math.floor(n * 0.8); out.push(text.slice(i, i + n)); i += n; }
  return out.length ? out : [''];
}
/** When a timer stops mattering: a day after it ended (a paused one, a day after it was paused). */
export const timerExpiry = t => Math.max(t.startedAt + t.durationMs, t.pausedAt || 0) + DAY;

const b64 = bytes => btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const enc = new TextEncoder();
/** FCM HTTP v1 needs an OAuth token from a service account: a JWT signed RS256 with the account's key, traded at Google's token endpoint. */
export async function fcmJwt(account, now = Date.now()) {
  const pem = String(account.private_key || '').replace(/-----[A-Z ]+-----|\s/g, '');
  const key = await crypto.subtle.importKey('pkcs8', Uint8Array.from(atob(pem), c => c.charCodeAt(0)), {name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256'}, false, ['sign']);
  const head = b64(enc.encode(JSON.stringify({alg: 'RS256', typ: 'JWT'}))), iat = Math.floor(now / 1000);
  const body = b64(enc.encode(JSON.stringify({iss: account.client_email, scope: 'https://www.googleapis.com/auth/firebase.messaging', aud: account.token_uri || 'https://oauth2.googleapis.com/token', iat, exp: iat + 3000})));
  return `${head}.${body}.${b64(await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, enc.encode(`${head}.${body}`)))}`;
}

export class WingRoom {
  constructor(state, env, {fetchImpl = (...a) => fetch(...a), pair = () => new WebSocketPair()} = {}) {
    this.state = state; this.env = env; this.fetchImpl = fetchImpl; this.pair = pair; this.rates = new WeakMap(); this.token = null; this.chain = null;
    this.sql = state.storage.sql;
    this.q = (text, ...bind) => this.sql.exec(text, ...bind).toArray();
    this.migrate();
  }
  /**
   * Brings the room's own SQLite to SCHEMA_VERSION. A Durable Object's storage survives deploys, so this runs on every wake and must
   * be idempotent: each step is CREATE ... IF NOT EXISTS, and a step that changes an existing table (ALTER TABLE ADD COLUMN) runs only
   * above the stored version. A database from before versions existed has no row and counts as version 0, which re-runs the
   * IF NOT EXISTS steps harmlessly. Adding tables here needs no Durable Object migration tag (scripts/deploy-backend.mjs); a class
   * rename, deletion or a new class does.
   */
  migrate() {
    this.q('CREATE TABLE IF NOT EXISTS room_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)');
    const have = Number(this.q("SELECT value FROM room_meta WHERE key = 'schema'")[0]?.value) || 0;
    const steps = [
      // 1: the first release.
      () => {
        this.q('CREATE TABLE IF NOT EXISTS timers (id TEXT PRIMARY KEY, owner INTEGER NOT NULL, data TEXT NOT NULL, ends_at INTEGER NOT NULL, expires_at INTEGER NOT NULL, notified INTEGER NOT NULL DEFAULT 0)');
        this.q('CREATE TABLE IF NOT EXISTS items (seq INTEGER PRIMARY KEY AUTOINCREMENT, data TEXT NOT NULL)');
      },
      // 2: live status and shared sessions.
      () => {
        this.q('CREATE TABLE IF NOT EXISTS statuses (pilot INTEGER PRIMARY KEY, data TEXT NOT NULL, at INTEGER NOT NULL)');
        this.q('CREATE TABLE IF NOT EXISTS sessions (id TEXT PRIMARY KEY, data TEXT NOT NULL, active INTEGER NOT NULL, started_at INTEGER NOT NULL)');
      },
      // 3: the wormhole chain (S04). Every table but chain_ops is keyed by chain ('main') so more chains need no new tables (D-03);
      // chain_ops is the room's sequence (D-22). `due` is when housekeeping next has work on a row (D-27), indexed for the alarm.
      () => {
        for (const t of ['chain_meta (chain TEXT NOT NULL, key TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(chain, key))',
          'chain_systems (chain TEXT NOT NULL, id INTEGER NOT NULL, data TEXT NOT NULL, at INTEGER NOT NULL, due INTEGER, PRIMARY KEY(chain, id))',
          'chain_links (chain TEXT NOT NULL, id TEXT NOT NULL, a INTEGER NOT NULL, b INTEGER NOT NULL, data TEXT NOT NULL, at INTEGER NOT NULL, due INTEGER, PRIMARY KEY(chain, id))',
          'chain_sigs (chain TEXT NOT NULL, sys INTEGER NOT NULL, id TEXT NOT NULL, data TEXT NOT NULL, due INTEGER, PRIMARY KEY(chain, sys, id))',
          'chain_passages (chain TEXT NOT NULL, link TEXT NOT NULL, id TEXT NOT NULL, data TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY(chain, link, id))',
          'chain_structs (chain TEXT NOT NULL, sys INTEGER NOT NULL, id TEXT NOT NULL, data TEXT NOT NULL, PRIMARY KEY(chain, sys, id))',
          'chain_tomb (chain TEXT NOT NULL, key TEXT NOT NULL, seq INTEGER NOT NULL, PRIMARY KEY(chain, key))',
          'chain_ops (seq INTEGER PRIMARY KEY, op_id TEXT UNIQUE, data TEXT NOT NULL, at INTEGER NOT NULL)']) this.q(`CREATE TABLE IF NOT EXISTS ${t}`);
        for (const t of ['chain_systems', 'chain_links', 'chain_sigs']) this.q(`CREATE INDEX IF NOT EXISTS ${t}_due ON ${t}(due)`);
      },
    ];
    if (steps.length !== SCHEMA_VERSION) throw new Error('SCHEMA_VERSION does not match the migration steps');
    if (have >= SCHEMA_VERSION) return;
    for (let v = have; v < SCHEMA_VERSION; v++) steps[v]();
    this.q("INSERT INTO room_meta (key, value) VALUES ('schema', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", String(SCHEMA_VERSION));
  }
  // The Worker has checked the session and ALLOWED; it names the pilot in these headers (the room is reachable only through it).
  async fetch(request) {
    const url = new URL(request.url), pilot = Number(request.headers.get('X-Wing-Pilot') || NaN), name = request.headers.get('X-Wing-Name') || '';
    if (!Number.isSafeInteger(pilot)) return new Response('Forbidden', {status: 403});
    const json = (body, status = 200) => new Response(JSON.stringify(body), {status, headers: {'Content-Type': 'application/json', 'Cache-Control': 'no-store'}});
    if (url.pathname === '/state' && request.method === 'GET') return json(this.snapshot());
    if (url.pathname === '/chain' && request.method === 'GET') return this.env.CHAIN_DISABLED ? json({error: 'chain disabled'}, 503) : json(chainSnapshot(this.loadChain()));
    if (url.pathname === '/timer' && request.method === 'POST') {
      let body; try { body = JSON.parse(await request.text()); } catch { return json({error: 'Send JSON.'}, 400); }
      const out = body?.remove ? this.apply({type: 'timer.remove', timer: {id: body.remove}}, pilot, name) : this.apply({type: 'timer.upsert', timer: body?.timer}, pilot, name);
      if (out.error) return json({error: out.error}, 400);
      await this.deliver(out, null); return json(this.snapshot());
    }
    if (url.pathname === '/socket' && request.headers.get('Upgrade') === 'websocket') {
      const {0: client, 1: server} = Object.values(this.pair());
      this.attach(server, pilot, name);
      return new Response(null, {status: 101, webSocket: client});
    }
    return json({error: 'Not found.'}, 404);
  }
  attach(ws, pilot, name) {
    this.state.acceptWebSocket(ws);
    ws.serializeAttachment({pilot, name, timers: 0});
    ws.send(JSON.stringify({type: 'state', from: 0, at: Date.now(), proto: PROTOCOL, ...this.snapshot(), ...(this.env.CHAIN_DISABLED ? {} : {chain: this.chainSummary()})}));
    this.broadcastPresence();
  }
  sockets() { return this.state.getWebSockets().map(ws => ({ws, a: ws.deserializeAttachment() || {}})); }
  presence() {
    const by = new Map();
    for (const {a} of this.sockets()) if (a.pilot) { const p = by.get(a.pilot) || {pilot: a.pilot, name: a.name, online: true, timers: 0}; p.timers = Math.max(p.timers, a.timers || 0); by.set(a.pilot, p); }
    return [...by.values()];
  }
  purge(now = Date.now()) { this.q('DELETE FROM timers WHERE expires_at <= ?', now); this.q('DELETE FROM statuses WHERE at <= ?', now - STATUS_TTL); }
  snapshot(now = Date.now()) {
    this.purge(now);
    return {timers: this.q('SELECT data FROM timers ORDER BY ends_at').map(r => JSON.parse(r.data)), items: this.q('SELECT data FROM items ORDER BY seq DESC LIMIT ?', MAX_ITEMS).map(r => JSON.parse(r.data)).reverse(), presence: this.presence(),
      statuses: this.q('SELECT data FROM statuses ORDER BY pilot').map(r => JSON.parse(r.data)), session: this.activeSession(), sessions: this.q('SELECT data FROM sessions WHERE active = 0 ORDER BY started_at DESC LIMIT ?', MAX_SESSIONS).map(r => JSON.parse(r.data))};
  }
  activeSession() { const r = this.q('SELECT data FROM sessions WHERE active = 1 ORDER BY started_at DESC LIMIT 1')[0]; return r ? JSON.parse(r.data) : null; }
  saveSession(s) { this.q('INSERT INTO sessions (id, data, active, started_at) VALUES (?, ?, ?, ?) ON CONFLICT(id) DO UPDATE SET data = excluded.data, active = excluded.active', s.id, JSON.stringify(s), s.endedAt ? 0 : 1, s.startedAt); }
  /** Ends the running session with its totals, and keeps the last ten ended ones. */
  endSession(s, pilot, now) {
    const done = {...s, endedAt: now, endedBy: pilot, totals: sessionTotals(s)};
    this.saveSession(done);
    this.q('DELETE FROM sessions WHERE active = 0 AND id NOT IN (SELECT id FROM sessions WHERE active = 0 ORDER BY started_at DESC LIMIT ?)', MAX_SESSIONS);
    return done;
  }
  /** Changes one pilot's part of the running session; returns the session.update to send, or null when nothing changed. */
  contribute(pilot, base, change) {
    const s = this.activeSession();
    if (!s) return null;
    const mine = {timers: 0, isk: 0, units: 0, systems: [], ...(s.contrib?.[pilot] || {})}, next = change(mine);
    if (!next) return null;
    const out = {...s, contrib: {...(s.contrib || {}), [pilot]: next}};
    this.saveSession(out);
    return {type: 'session.update', ...base, session: out};
  }
  /** Rewrites the running session (ops and adds), keeping each pilot's mined and added sums in step; returns the session.update to send. */
  revise(base, change) {
    const s = this.activeSession();
    if (!s) return null;
    const next = change(s);
    if (!next) return null;
    const contrib = {...(s.contrib || {})};
    for (const pilot of new Set([...Object.keys(contrib), ...(next.ops || []).map(o => String(o.by)), ...(next.adds || []).map(a => String(a.by))])) {
      const mine = {timers: 0, isk: 0, units: 0, systems: [], ...(contrib[pilot] || {})};
      mine.mined = sum((next.ops || []).filter(o => String(o.by) === pilot), o => o.value);
      mine.added = sum((next.adds || []).filter(a => String(a.by) === pilot), a => a.amount);
      contrib[pilot] = mine;
    }
    const out = {...next, contrib};
    this.saveSession(out);
    return {type: 'session.update', ...base, session: out};
  }
  broadcastPresence() { const m = JSON.stringify({type: 'presence', from: 0, at: Date.now(), presence: this.presence()}); for (const {ws} of this.sockets()) try { ws.send(m); } catch { /* Closed. */ } }
  /** Validate a client message from `pilot` and update the room. Returns {broadcast: message|null, push?: {...}} or {error}. */
  apply(msg, pilot, name, now = Date.now()) {
    const base = {id: str(msg?.id, 64) ? msg.id : crypto.randomUUID(), from: pilot, at: now};
    switch (msg?.type) {
      case 'timer.upsert': {
        const t = cleanTimer(msg.timer, pilot);
        if (!t) return {error: 'invalid timer'};
        const row = this.q('SELECT owner FROM timers WHERE id = ?', t.id)[0];
        if (row && row.owner !== pilot) return {error: 'not your timer'};
        // A private timer is never kept or sent on; if it was shared before, the wingmate is told it is gone.
        if (!t.shared) { this.q('DELETE FROM timers WHERE id = ?', t.id); return row ? {broadcast: {type: 'timer.remove', ...base, timer: {id: t.id, owner: pilot}}} : {}; }
        if (!row && this.q('SELECT COUNT(*) AS n FROM timers')[0].n >= MAX_TIMERS) return {error: 'too many timers'};
        const ends = t.pausedAt ? 0 : t.startedAt + t.durationMs;
        this.q('INSERT INTO timers (id, owner, data, ends_at, expires_at, notified) VALUES (?, ?, ?, ?, ?, 0) ON CONFLICT(id) DO UPDATE SET data = excluded.data, ends_at = excluded.ends_at, expires_at = excluded.expires_at, notified = 0', t.id, pilot, JSON.stringify(t), ends, timerExpiry(t));
        const counted = row ? null : this.contribute(pilot, {...base, id: crypto.randomUUID()}, m => ({...m, timers: m.timers + 1}));
        return {broadcast: {type: 'timer.upsert', ...base, timer: t}, push: row ? null : {kind: 'timer.start', label: t.label, from: name}, alarm: true, ...(counted ? {also: [counted]} : {})};
      }
      case 'timer.remove': {
        const id = msg.timer?.id, row = str(id, 64) ? this.q('SELECT owner FROM timers WHERE id = ?', id)[0] : null;
        if (!str(id, 64)) return {error: 'invalid timer'};
        if (row && row.owner !== pilot) return {error: 'not your timer'};
        this.q('DELETE FROM timers WHERE id = ?', id);
        return {broadcast: {type: 'timer.remove', ...base, timer: {id, owner: pilot}}};
      }
      case 'plan.share': {
        const plan = cleanPlan(msg.plan);
        if (!plan) return {error: 'invalid plan'};
        const out = {type: 'plan.share', ...base, plan};
        this.keep(out); return {broadcast: out, push: {kind: 'plan', text: plan.title, from: name}};
      }
      case 'ping': {
        // A rally names where to meet, so it needs the system (D-21); an alert may name one.
        if (!PING_KINDS.includes(msg.kind) || (msg.text !== undefined && !str(msg.text, 140)) || (msg.kind === 'rally' && !isSystem(msg.system))) return {error: 'invalid ping'};
        const out = {type: 'ping', ...base, kind: msg.kind, ...(msg.text ? {text: msg.text} : {}), ...(isSystem(msg.system) ? {system: msg.system} : {})};
        this.keep(out); return {broadcast: out, push: {kind: 'ping', ping: msg.kind, text: msg.text || '', from: name}};
      }
      case 'ping.cancel': {
        if (!str(msg.ref, 64)) return {error: 'invalid cancel'};
        const row = this.q("SELECT seq, data FROM items WHERE json_extract(data, '$.id') = ? AND json_extract(data, '$.type') = 'ping'", msg.ref)[0];
        if (!row) return {error: 'unknown ref'};
        const item = JSON.parse(row.data);
        if (item.from !== pilot) return {error: 'not your ping'};
        if (item.cancelled) return {};
        item.cancelled = now; this.q('UPDATE items SET data = ? WHERE seq = ?', JSON.stringify(item), row.seq);
        return {broadcast: {type: 'ping.cancel', ...base, ref: msg.ref}};
      }
      case 'status': {
        const s = cleanStatus(msg.status);
        if (!s) return {error: 'invalid status'};
        if (!s.share) { this.q('DELETE FROM statuses WHERE pilot = ?', pilot); return {broadcast: {type: 'status', ...base, status: null}}; }
        const status = {...s, pilot, name, at: now};
        this.q('INSERT INTO statuses (pilot, data, at) VALUES (?, ?, ?) ON CONFLICT(pilot) DO UPDATE SET data = excluded.data, at = excluded.at', pilot, JSON.stringify(status), now);
        // A system the pilot has not been to this session counts as visited.
        const visited = s.system ? this.contribute(pilot, {...base, id: crypto.randomUUID()}, m => m.systems.includes(s.system) || m.systems.length >= MAX_VISITED ? null : {...m, systems: [...m.systems, s.system]}) : null;
        return {broadcast: {type: 'status', ...base, status}, ...(visited ? {also: [visited]} : {})};
      }
      case 'ack': {
        if (!str(msg.ref, 64) || !ACK_KINDS.includes(msg.kind)) return {error: 'invalid ack'};
        const row = this.q("SELECT seq, data FROM items WHERE json_extract(data, '$.id') = ?", msg.ref)[0];
        if (!row) return {error: 'unknown ref'};
        const item = JSON.parse(row.data);
        if (item.from === pilot) return {error: 'own item'};
        const had = item.acks?.[pilot];
        // "On it" or "can't" is the answer; a later "seen" does not take it back.
        if (had && (had.kind === msg.kind || msg.kind === 'seen')) return {};
        item.acks = {...(item.acks || {}), [pilot]: {kind: msg.kind, at: now}};
        this.q('UPDATE items SET data = ? WHERE seq = ?', JSON.stringify(item), row.seq);
        return {broadcast: {type: 'ack', ...base, ref: msg.ref, kind: msg.kind}, ...(msg.kind === 'seen' ? {} : {push: {kind: 'ack', ack: msg.kind, text: item.text || item.plan?.title || '', from: name}})};
      }
      case 'session.start': {
        const s = cleanSession(msg.session);
        if (!s) return {error: 'invalid session'};
        const running = this.activeSession();
        // A session left running for a day was forgotten: it ends (with what it had) so a new one can start.
        if (running && now - running.startedAt < SESSION_MAX) return {error: 'session active'};
        const ended = running ? this.endSession(running, 0, now) : null;
        const session = {id: crypto.randomUUID(), ...s, startedBy: pilot, startedAt: now, contrib: {}};
        this.saveSession(session);
        return {broadcast: {type: 'session.start', ...base, session}, echo: true, push: {kind: 'session.start', activity: s.activity, from: name}, ...(ended ? {also: [{type: 'session.end', ...base, id: crypto.randomUUID(), session: ended}]} : {})};
      }
      case 'session.contrib': {
        const c = cleanContrib(msg.contrib);
        if (!c) return {error: 'invalid contrib'};
        const out = this.contribute(pilot, base, m => ({...m, ...c}));
        return out ? {broadcast: out, echo: true} : {error: 'no session'};
      }
      case 'session.op': {
        const op = cleanOp(msg.op, pilot);
        if (!op) return {error: 'invalid op'};
        const running = this.activeSession();
        if (!running) return {error: 'no session'};
        const had = (running.ops || []).find(o => o.id === op.id);
        if (had && had.by !== pilot) return {error: 'not your op'};
        if (!had && (running.ops || []).length >= MAX_OPS) return {error: 'too many ops'};
        const out = this.revise(base, s => ({...s, ops: had ? s.ops.map(o => o.id === op.id ? op : o) : [...(s.ops || []), op]}));
        return {broadcast: out, echo: true};
      }
      case 'session.add': {
        const add = cleanAdd(msg);
        if (!add) return {error: 'invalid add'};
        const running = this.activeSession();
        if (!running) return {error: 'no session'};
        if ((running.adds || []).some(a => a.id === base.id)) return {};
        if ((running.adds || []).length >= MAX_ADDS) return {error: 'too many adds'};
        const out = this.revise(base, s => ({...s, adds: [...(s.adds || []), {id: base.id, by: pilot, amount: add.amount, note: add.note || '', at: now}]}));
        return {broadcast: out, echo: true, ...(add.amount > 0 ? {push: {kind: 'session.add', amount: add.amount, from: name}} : {})};
      }
      case 'session.end': {
        const running = this.activeSession();
        if (!running) return {error: 'no session'};
        if (!opt(msg.session?.id) && msg.session.id !== running.id) return {error: 'no session'};
        return {broadcast: {type: 'session.end', ...base, session: this.endSession(running, pilot, now)}, echo: true, push: {kind: 'session.end', activity: running.activity, from: name}};
      }
      default: return {error: 'unknown type'};
    }
  }
  keep(item) {
    this.q('INSERT INTO items (data) VALUES (?)', JSON.stringify(item));
    this.q('DELETE FROM items WHERE seq <= (SELECT MAX(seq) FROM items) - ?', MAX_ITEMS);
  }
  async webSocketMessage(ws, message) {
    const a = ws.deserializeAttachment() || {}, now = Date.now(), r = this.rates.get(ws) || {at: now, n: 0};
    if (now - r.at > RATE_WINDOW) { r.at = now; r.n = 0; }
    this.rates.set(ws, r);
    const fail = code => ws.send(JSON.stringify({type: 'error', from: 0, at: now, code}));
    // A message costs one unit per started 8 KB (D-22), so a 32 KB chain.op weighs four ordinary ones. Characters stand in for bytes.
    r.n += typeof message === 'string' ? Math.max(1, Math.ceil(message.length / MAX_MESSAGE)) : 1;
    if (r.n > RATE_MAX) return fail('rate_limited');
    if (typeof message !== 'string' || message.length > MAX_CHAIN_MESSAGE) return fail('too_large');
    let msg; try { msg = JSON.parse(message); } catch { return fail(message.length > MAX_MESSAGE ? 'too_large' : 'bad_json'); }
    if (message.length > MAX_MESSAGE && msg?.type !== 'chain.op') return fail('too_large');
    if (CHAIN_TYPES.includes(msg?.type)) return this.env.CHAIN_DISABLED ? fail('chain_disabled') : this.chainMessage(ws, a, msg, now, fail);
    if (msg?.type === 'presence') {
      ws.serializeAttachment({...a, timers: Number.isSafeInteger(msg.timers) && msg.timers >= 0 ? Math.min(msg.timers, 99) : 0});
      return this.broadcastPresence();
    }
    const out = this.apply(msg, a.pilot, a.name, now);
    if (out.error) return fail(out.error.replace(/ /g, '_'));
    await this.deliver(out, ws);
  }
  async deliver(out, except) {
    const send = (msg, skip) => { const m = JSON.stringify(msg); for (const {ws} of this.sockets()) if (ws !== skip) try { ws.send(m); } catch { /* Closed. */ } };
    // Session messages are the room's own work (it adds the totals), so the sender gets them too; `also` goes to everyone.
    if (out.broadcast) send(out.broadcast, out.echo ? null : except);
    for (const m of out.also || []) send(m, null);
    if (out.push && out.broadcast) await this.push(out.broadcast.from, out.push);
    if (out.alarm) await this.schedule();
  }
  async webSocketClose(ws) { try { ws.close(1000, 'bye'); } catch { /* Already closed. */ } this.broadcastPresence(); }
  async webSocketError(ws) { await this.webSocketClose(ws); }
  // Timer ends: one alarm for the earliest un-notified end; it pushes to a wingmate who is not connected, then re-arms.
  // Since protocol 3 the alarm is also the chain's housekeeping, armed only for the next due row (D-27): an idle chain never wakes the room.
  async schedule() {
    const t = this.q('SELECT MIN(ends_at) AS at FROM timers WHERE notified = 0 AND ends_at > 0')[0]?.at, c = this.env.CHAIN_DISABLED ? null : this.chainDue();
    const next = t && c ? Math.min(t, c) : t || c;
    if (next) await this.state.storage.setAlarm(Math.max(next, Date.now() + 1000));
  }
  async alarm() {
    const now = Date.now();
    for (const r of this.q('SELECT id, data FROM timers WHERE notified = 0 AND ends_at > 0 AND ends_at <= ?', now)) {
      this.q('UPDATE timers SET notified = 1 WHERE id = ?', r.id);
      const t = JSON.parse(r.data);
      // An end long past (the room slept, or the wingmate was away) is not news.
      if (now - (t.startedAt + t.durationMs) < 3600000) await this.push(t.owner, {kind: 'timer.end', label: t.label, from: ''});
    }
    if (!this.env.CHAIN_DISABLED) await this.housekeepChain(now);
    this.purge(now); await this.schedule();
  }
  // Push to the other pilot's registered devices, only when they have no live socket (the app in the foreground shows it already).
  // A chain push (`gate` names its kind) is filtered per receiver instead: the room itself (sender 0) may be the sender, so each pilot
  // is pushed only while they have no socket, and only if their chain_meta push:<pilot> setting has that kind (all kinds by default).
  async push(sender, data, gate) {
    const account = this.env.FCM_SERVICE_ACCOUNT, project = this.env.FCM_PROJECT_ID;
    if (!account || !project || !this.env.DB) return {sent: 0, skipped: true};
    if (!gate && this.sockets().some(({a}) => a.pilot && a.pilot !== sender)) return {sent: 0, connected: true};
    let tokens; try { tokens = (await this.env.DB.prepare('SELECT token, character_id FROM push_tokens WHERE character_id != ?').bind(sender).all()).results; } catch { return {sent: 0}; }
    if (gate) { const online = new Set(this.sockets().map(({a}) => a.pilot)); tokens = tokens.filter(r => !online.has(r.character_id) && this.pushKinds(r.character_id).includes(gate)); }
    tokens = tokens.map(r => r.token);
    if (!tokens.length) return {sent: 0};
    let sent = 0;
    try {
      const bearer = await this.accessToken(account);
      for (const token of tokens) {
        const r = await this.fetchImpl(`https://fcm.googleapis.com/v1/projects/${project}/messages:send`, {method: 'POST', headers: {Authorization: `Bearer ${bearer}`, 'Content-Type': 'application/json'}, body: JSON.stringify({message: {token, data: Object.fromEntries(Object.entries({type: data.kind, pilot: sender, ...data}).map(([k, v]) => [k, String(v)])), android: {priority: 'high'}}}), signal: AbortSignal.timeout(10000)});
        if (r.ok) sent++;
        else if (r.status === 404 || r.status === 400 || r.status === 410) await this.env.DB.prepare('DELETE FROM push_tokens WHERE token = ?').bind(token).run();
      }
    } catch { /* Push is best effort. */ }
    return {sent};
  }
  // ---- the chain (S04): chain.js decides, the room orders, stores and fans out ----
  meta(key) { return this.q('SELECT value FROM chain_meta WHERE chain = ? AND key = ?', MAIN, key)[0]?.value ?? null; }
  setMeta(key, value) {
    if (value === null || value === undefined) this.q('DELETE FROM chain_meta WHERE chain = ? AND key = ?', MAIN, key);
    else this.q('INSERT INTO chain_meta (chain, key, value) VALUES (?, ?, ?) ON CONFLICT(chain, key) DO UPDATE SET value = excluded.value', MAIN, key, String(value));
  }
  /** The chain pushes a pilot wants (chain.push sets it); every kind until they say otherwise. */
  pushKinds(pilot) { const v = this.meta('push:' + pilot); return v === null ? CHAIN_PUSH : JSON.parse(v); }
  // Counts only, read from SQLite: the hello must not load the chain (D-22, CX-20).
  chainSummary() {
    const n = t => this.q(`SELECT COUNT(*) AS n FROM ${t} WHERE chain = ?`, MAIN)[0].n;
    return {seq: Number(this.meta('seq')) || 0, systems: n('chain_systems'), links: n('chain_links')};
  }
  /** The earliest time housekeeping has work: a due row by index, a held paste, or a coalesced chain.link push. */
  chainDue() {
    return this.q("SELECT MIN(d) AS at FROM (SELECT MIN(due) AS d FROM chain_systems UNION ALL SELECT MIN(due) FROM chain_links UNION ALL SELECT MIN(due) FROM chain_sigs UNION ALL SELECT MIN(CAST(value AS INTEGER)) FROM chain_meta WHERE key LIKE 'due:%')")[0]?.at ?? null;
  }
  /** The chain in memory: read from SQLite on first use after a wake (a hibernated room keeps nothing), then written through per op. */
  loadChain() {
    if (this.chain) return this.chain;
    const m = Object.fromEntries(this.q('SELECT key, value FROM chain_meta WHERE chain = ?', MAIN).map(r => [r.key, r.value]));
    const c = Object.assign(empty(Number(m.epoch) || 0), {seq: Number(m.seq) || 0, home: m.home ? Number(m.home) : null, hv: Number(m.hv) || 0, pend: m.pend ? JSON.parse(m.pend) : {}});
    // rowid order is insertion order (an upsert keeps its row, a delete and re-add goes last), which is the order chain.js's objects
    // keep and its snapshot lists; a link's passages are rewritten oldest first, and chain.js drops from the head.
    for (const r of this.q('SELECT data FROM chain_systems WHERE chain = ? ORDER BY rowid', MAIN)) { const x = JSON.parse(r.data); c.systems[x.id] = x; }
    for (const r of this.q('SELECT data FROM chain_links WHERE chain = ? ORDER BY rowid', MAIN)) { const x = JSON.parse(r.data); c.links[x.id] = x; }
    for (const r of this.q('SELECT sys, data FROM chain_sigs WHERE chain = ? ORDER BY rowid', MAIN)) { const x = JSON.parse(r.data); (c.sigs[r.sys] ||= {})[x.id] = x; }
    for (const r of this.q('SELECT link, data FROM chain_passages WHERE chain = ? ORDER BY rowid', MAIN)) (c.passages[r.link] ||= []).push(JSON.parse(r.data));
    for (const r of this.q('SELECT sys, data FROM chain_structs WHERE chain = ? ORDER BY rowid', MAIN)) { const x = JSON.parse(r.data); (c.structs[r.sys] ||= {})[x.id] = x; }
    // Insertion order is what chain.js evicts by (oldest first), and a re-bury re-inserts, so seq order rebuilds it.
    for (const r of this.q('SELECT key, seq FROM chain_tomb WHERE chain = ? ORDER BY seq, rowid', MAIN)) c.tomb[r.key] = r.seq;
    c.ops = this.q('SELECT op_id FROM chain_ops ORDER BY seq').map(r => r.op_id);
    this.tombDirty = new Set(); c.tomb = this.tombRef = tracked(c.tomb, this.tombDirty);
    return this.chain = c;
  }
  /** One op through chain.js with the room's next seq; an applied op is written through before the next one runs. */
  chainApply(op, by, now) {
    const c = this.loadChain(), t = {systems: new Set(), links: new Set(), sigs: new Set()};
    let r;
    // chain.js leaves the chain untouched when it refuses an op; if it ever threw half-way, memory and SQLite would disagree, so
    // memory is dropped and the next op reloads what was stored.
    try { r = applyOp(c, op, {seq: c.seq + 1, by, now, touch: (k, id) => { if (k !== 'home') t[k].add(id); }}); } catch { this.chain = null; return {emitted: [], error: 'server error'}; }
    if (r.emitted.length) this.persist(c, t, r.emitted[0], now);
    return r;
  }
  persist(c, t, op, now) {
    const q = this.q;
    if (c.tomb !== this.tombRef) { // chain.clear: a new epoch with nothing in it (D-22)
      for (const tb of ['chain_systems', 'chain_links', 'chain_sigs', 'chain_passages', 'chain_structs', 'chain_tomb']) q(`DELETE FROM ${tb} WHERE chain = ?`, MAIN);
      this.tombDirty.clear(); c.tomb = this.tombRef = tracked(c.tomb, this.tombDirty);
    }
    for (const id of t.links) {
      const l = c.links[id], old = l ? null : q('SELECT a, b FROM chain_links WHERE chain = ? AND id = ?', MAIN, id)[0];
      // A link's ends change idle time (and so their due) without being touched themselves.
      for (const e of l ? [l.a, l.b] : old ? [old.a, old.b] : []) t.systems.add(e);
      q('DELETE FROM chain_passages WHERE chain = ? AND link = ?', MAIN, id);
      if (!l) { q('DELETE FROM chain_links WHERE chain = ? AND id = ?', MAIN, id); continue; }
      q('INSERT INTO chain_links (chain, id, a, b, data, at, due) VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT(chain, id) DO UPDATE SET data = excluded.data, at = excluded.at, due = excluded.due', MAIN, id, l.a, l.b, JSON.stringify(l), l.at, linkDue(l, now));
      for (const p of c.passages[id] || []) q('INSERT OR REPLACE INTO chain_passages (chain, link, id, data, at) VALUES (?, ?, ?, ?, ?)', MAIN, id, p.id, JSON.stringify(p), p.at);
    }
    if (t.systems.size) {
      const deg = new Set();
      for (const k in c.links) { deg.add(c.links[k].a); deg.add(c.links[k].b); }
      for (const raw of t.systems) {
        const id = Number(raw), s = c.systems[id];
        q('DELETE FROM chain_structs WHERE chain = ? AND sys = ?', MAIN, id);
        if (!s) { q('DELETE FROM chain_systems WHERE chain = ? AND id = ?', MAIN, id); q('DELETE FROM chain_sigs WHERE chain = ? AND sys = ?', MAIN, id); continue; }
        q('INSERT INTO chain_systems (chain, id, data, at, due) VALUES (?, ?, ?, ?, ?) ON CONFLICT(chain, id) DO UPDATE SET data = excluded.data, at = excluded.at, due = excluded.due', MAIN, id, JSON.stringify(s), s.at, sysDue(s, c, deg));
        for (const x of Object.values(c.structs[id] || {})) q('INSERT INTO chain_structs (chain, sys, id, data) VALUES (?, ?, ?, ?)', MAIN, id, x.id, JSON.stringify(x));
      }
    }
    for (const k of t.sigs) {
      const i = k.indexOf(':'), sys = Number(k.slice(0, i)), id = k.slice(i + 1), g = c.sigs[sys], e = g && Object.hasOwn(g, id) ? g[id] : null;
      if (e) q('INSERT INTO chain_sigs (chain, sys, id, data, due) VALUES (?, ?, ?, ?, ?) ON CONFLICT(chain, sys, id) DO UPDATE SET data = excluded.data, due = excluded.due', MAIN, sys, id, JSON.stringify(e), sigDue(e));
      else q('DELETE FROM chain_sigs WHERE chain = ? AND sys = ? AND id = ?', MAIN, sys, id);
    }
    for (const k of this.tombDirty) {
      if (Object.hasOwn(c.tomb, k)) q('INSERT INTO chain_tomb (chain, key, seq) VALUES (?, ?, ?) ON CONFLICT(chain, key) DO UPDATE SET seq = excluded.seq', MAIN, k, c.tomb[k]);
      else q('DELETE FROM chain_tomb WHERE chain = ? AND key = ?', MAIN, k);
    }
    this.tombDirty.clear();
    const held = Object.values(c.pend).map(p => p.at + PASTE_HOLD);
    for (const [k, v] of [['seq', c.seq], ['epoch', c.epoch], ['hv', c.hv], ['home', c.home], ['pend', JSON.stringify(c.pend)], ['due:pend', held.length ? Math.min(...held) : null]]) this.setMeta(k, v);
    q('INSERT OR REPLACE INTO chain_ops (seq, op_id, data, at) VALUES (?, ?, ?, ?)', op.seq, op.opId, JSON.stringify(op), now);
    q('DELETE FROM chain_ops WHERE seq <= ?', op.seq - CHAIN_LOG);
  }
  /** A batch from a pilot: each op is applied, refused (rejected, with chain.js's reason) or silently dropped, on its own (D-22). */
  chainOps(ops, by, now) {
    const applied = [], rejected = [], dropped = [], kinds = {};
    const refuse = (op, opId, error) => { rejected.push({opId, error}); const k = rejectKind(op, error); kinds[k] = (kinds[k] || 0) + 1; };
    for (const op of ops) {
      const opId = typeof op?.opId === 'string' ? op.opId.slice(0, 96) : null, error = validate(op);
      if (error) { refuse(op, opId, error); continue; }
      // The kept log is the opId memory, in SQLite so it survives hibernation (CX-14); the original seq lets the client reconcile.
      const dup = this.q('SELECT seq FROM chain_ops WHERE op_id = ?', op.opId)[0];
      if (dup) { dropped.push({opId, reason: 'duplicate', seq: dup.seq}); continue; }
      const r = this.chainApply(op, by, now);
      if (r.error) refuse(op, opId, r.error);
      else if (r.dropped) dropped.push({opId, reason: r.dropped});
      else if (!r.emitted.length) dropped.push({opId, reason: 'unchanged', ...(r.id ? {id: r.id} : {})});
      else applied.push(r.emitted[0]);
    }
    if (rejected.length) console.log(JSON.stringify({e: 'wing.chain.rejects', kinds}));
    return {applied, rejected, dropped};
  }
  fanOut(frame, except) { const m = typeof frame === 'string' ? frame : JSON.stringify(frame); for (const {ws, a} of this.sockets()) if (a.chain && ws !== except) try { ws.send(m); } catch { /* Closed. */ } }
  /** The frames that bring a client from `since` to now: the kept ops when they reach back that far, else the parted snapshot. */
  chainSync(since, now) {
    const c = this.loadChain(), min = this.q('SELECT MIN(seq) AS s FROM chain_ops')[0]?.s;
    if (Number.isSafeInteger(since) && since <= c.seq && (since === c.seq || (min != null && min <= since + 1))) {
      const frames = [], head = `{"type":"chain.ops","from":0,"at":${now},"ops":[`;
      let batch = [], size = head.length + 2;
      for (const {data} of this.q('SELECT data FROM chain_ops WHERE seq > ? ORDER BY seq', since)) {
        if (batch.length && size + data.length + 1 > MAX_PART) { frames.push(batch); batch = []; size = head.length + 2; }
        batch.push(data); size += data.length + 1;
      }
      frames.push(batch);
      return frames.map(b => `${head}${b.join(',')}]}`);
    }
    const chunks = parts(JSON.stringify(chainSnapshot(c)), MAX_PART - 256);
    return chunks.map((chunk, part) => JSON.stringify({type: 'chain.state', from: 0, at: now, seq: c.seq, epoch: c.epoch, part, parts: chunks.length, chunk}));
  }
  async chainMessage(ws, a, msg, now, fail) {
    const base = {id: str(msg.id, 64) ? msg.id : crypto.randomUUID(), from: a.pilot, at: now};
    if (msg.type === 'chain.sync') {
      if (!opt(msg.since) && !(Number.isSafeInteger(msg.since) && msg.since >= 0)) return fail('invalid_sync');
      ws.serializeAttachment({...a, chain: true});
      for (const f of this.chainSync(msg.since, now)) ws.send(f);
      return;
    }
    if (msg.type === 'chain.push') {
      if (!Array.isArray(msg.kinds) || !msg.kinds.every(k => CHAIN_PUSH.includes(k))) return fail('invalid_push');
      const kinds = CHAIN_PUSH.filter(k => msg.kinds.includes(k));
      this.setMeta('push:' + a.pilot, JSON.stringify(kinds));
      return ws.send(JSON.stringify({type: 'chain.push', ...base, kinds}));
    }
    if (!Array.isArray(msg.ops) || !msg.ops.length || msg.ops.length > MAX_CHAIN_OPS) return fail('invalid_ops');
    const {applied, rejected, dropped} = this.chainOps(msg.ops, a.pilot, now), frame = {type: 'chain.ops', ...base, ops: applied};
    if (applied.length) this.fanOut(frame, ws);
    ws.send(JSON.stringify({...frame, rejected, ...(dropped.length ? {dropped} : {})}));
    if (applied.length) { await this.linkPush(a.pilot, applied, now); await this.schedule(); }
  }
  // D-29: a new link with home at one end is news for the wingmate; several within 5 minutes become one push ("3 new connections").
  // The room has two pilots, so the sender's queue is the receiver's.
  async linkPush(sender, applied, now) {
    const home = this.chain?.home, ids = home == null ? [] : applied.filter(o => o.op === 'link.add' && (o.a === home || o.b === home)).map(o => o.id);
    if (!ids.length) return;
    const k = 'linkq:' + sender, q = JSON.parse(this.meta(k) || '{"at":0,"ids":[]}');
    q.ids = [...q.ids, ...ids].slice(-20);
    if (now - q.at >= LINK_PUSH_GAP) return this.flushLinks(sender, now, q);
    this.setMeta(k, JSON.stringify(q)); this.setMeta('due:' + k, q.at + LINK_PUSH_GAP);
  }
  async flushLinks(sender, now, q = JSON.parse(this.meta('linkq:' + sender) || '{"at":0,"ids":[]}')) {
    this.setMeta('due:linkq:' + sender, null); this.setMeta('linkq:' + sender, JSON.stringify({at: now, ids: []}));
    if (q.ids.length) await this.push(sender, {kind: 'chain.link', ids: q.ids.join(',')}, 'chain.link');
  }
  /** Systems joined to home, for the critical push: a hole elsewhere on the map is not about getting home. */
  homeSide(c) {
    const seen = new Set(c.home == null ? [] : [c.home]), q = [...seen];
    for (let i = 0; i < q.length; i++) for (const k in c.links) { const l = c.links[k], o = l.a === q[i] ? l.b : l.b === q[i] ? l.a : null; if (o != null && !seen.has(o)) { seen.add(o); q.push(o); } }
    return seen;
  }
  // D-27: only when a row is due. The ops chain.js emits go out like any other, to subscribed sockets, with by 'room' (the only
  // sender chain.js takes estimates and purges from).
  async housekeepChain(now) {
    const due = this.chainDue();
    if (due == null || due > now) return;
    const c = this.loadChain(), pilots = this.q('SELECT data FROM statuses WHERE at > ?', now - STATUS_TTL).map(r => JSON.parse(r.data).system).filter(Boolean), applied = [];
    for (const op of housekeep(c, now, {types: NO_TYPES, pilots}).ops) { const r = this.chainApply(op, 'room', now); if (r.emitted.length) applied.push(r.emitted[0]); }
    for (const r of this.q("SELECT key FROM chain_meta WHERE chain = ? AND key LIKE 'due:linkq:%' AND CAST(value AS INTEGER) <= ?", MAIN, now)) await this.flushLinks(Number(r.key.slice(10)), now);
    // A row still due (a pilot sits in an idle system, or the op changed nothing) is looked at again in an hour, not every second.
    for (const t of ['chain_systems', 'chain_links', 'chain_sigs']) this.q(`UPDATE ${t} SET due = ? WHERE chain = ? AND due <= ?`, now + H, MAIN, now);
    this.q("UPDATE chain_meta SET value = ? WHERE chain = ? AND key = 'due:pend' AND CAST(value AS INTEGER) <= ?", String(now + H), MAIN, now);
    if (!applied.length) return;
    this.fanOut({type: 'chain.ops', id: crypto.randomUUID(), from: 0, at: now, ops: applied}, null);
    const side = this.homeSide(c), crit = c.home == null ? [] : applied.filter(o => o.op === 'link.set' && o.fields?.time === 'critical' && c.links[o.id] && side.has(c.links[o.id].a)).map(o => o.id);
    if (crit.length) await this.push(0, {kind: 'chain.critical', ids: crit.join(',')}, 'chain.critical');
  }
  async accessToken(raw) {
    if (this.token && this.token.exp > Date.now() + 60000) return this.token.value;
    const account = typeof raw === 'string' ? JSON.parse(raw) : raw;
    const r = await this.fetchImpl(account.token_uri || 'https://oauth2.googleapis.com/token', {method: 'POST', headers: {'Content-Type': 'application/x-www-form-urlencoded'}, body: new URLSearchParams({grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: await fcmJwt(account)}), signal: AbortSignal.timeout(10000)});
    if (!r.ok) throw new Error('fcm token');
    const j = await r.json();
    this.token = {value: j.access_token, exp: Date.now() + (j.expires_in || 3000) * 1000};
    return this.token.value;
  }
}
