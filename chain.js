// Credit: the chain rules in this file (the connection and system enums and their integer mapping, the time stages
// and the signature lifecycle) are derived from Wanderer (https://github.com/wanderer-industries/wanderer),
// used under the MIT License: Permission is hereby granted, free of charge, to any person obtaining a copy of this
// software and associated documentation files, to deal in the Software without restriction, subject to the
// condition that the copyright notice and this permission notice are included in all copies or substantial portions.
// THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND.
//
// chain.js: the wormhole chain model shared by the Worker room, the Android app (QuickJS) and the web. Pure: no I/O,
// no clock, no randomness, so the room and every client reach the same state from the same ops (D-02, D-08).
// Everything about the universe (gates, J-space, wormhole types) is passed in as `data`, never imported.
// apply() mutates the chain it is given (the room and the bridge apply thousands of ops; copying 300 systems per op
// would blow the delta budget of D-26) and leaves it untouched when it rejects an op.

export const TYPES = ['wormhole', 'gate', 'bridge'], MASS = ['normal', 'half', 'verge'], TIME = ['fresh', 'decaying', 'eol', 'critical'];
export const SIZES = ['S', 'M', 'L', 'XL', 'capital'], STATUS = ['none', 'home', 'friendly', 'lookingFor', 'warning', 'target', 'dangerous'];
export const KINDS = ['sig', 'anomaly', 'structure', 'ship', 'deployable', 'drone', 'starbase'], GROUPS = ['wormhole', 'gas', 'relic', 'data', 'ore', 'combat'];
export const DESTS = ['hs', 'ls', 'ns', 'c1', 'c2', 'c3', 'c4', 'c5', 'c6', 'c13', 'c14', 'c15', 'c16', 'c17', 'c18', 'thera', 'pochven', 'c1_c2_c3', 'c4_c5'];
export const STRUCT_STATES = ['anchoring', 'reinforced'];
// MC-07 as revised by D-23 and D-31. notesTotal is "20 KB", counted in characters.
export const CAPS = {systems:300, links:600, sigsPerSys:200, sigs:3000, passPerLink:20, passages:2000, notes:2000, notesTotal:20480,
  structsPerSys:20, structs:200, batch:50, rows:100, chunks:50, labels:3, name:24, label:16, sigName:100, structNotes:500,
  lazy:60000, tomb:5000, opIds:1000, pend:20};
// MC-08: one grid unit is a quarter of a node height. A node is 10×4 units; columns and rows leave a gap around it.
export const GRID = {max:5000, nodeW:10, nodeH:4, col:14, row:6};
export const ZARZAKH = 30100000;
export const isJ = id => id >= 31000000 && id <= 31999999; // D-24: Abyssal 32xxxxxx is not J-space
const H = 3600000, DAY = 24 * H;
const STAGE_H = {fresh:Infinity, decaying:24, eol:4, critical:1}; // D-24 upper bounds of each stage, in hours
const LAZY = 10000, PASTE_HOLD = 30000; // FR-08's default lazy delete; D-31's hold for a paste missing earlier chunks

export const empty = (epoch = 0) => ({seq:0, epoch, home:null, hv:0, systems:{}, links:{}, sigs:{}, passages:{}, structs:{}, tomb:{}, ops:[], pend:{}});

// ---- validation (MC-03, MC-07, MC-08): the Worker and the client run the same checks ----
const own = (o, k) => o != null && Object.prototype.hasOwnProperty.call(o, k);
const count = o => { let n = 0; for (const k in o) n++; return n; };
const need = (...c) => { for (let i = 0; i < c.length; i += 2) if (!c[i]) return c[i + 1]; return null; };
const int = (v, lo = 0, hi = Number.MAX_SAFE_INTEGER) => Number.isInteger(v) && v >= lo && v <= hi;
const sid = v => int(v, 1, 2147483647), pos = v => int(v, -GRID.max, GRID.max), bool = v => typeof v === 'boolean';
const str = (v, max, min = 0) => typeof v === 'string' && v.length >= min && v.length <= max;
const nul = f => v => v === null || f(v), oneOf = list => v => list.includes(v), arr = a => Array.isArray(a) ? a : [];
const list = (f, max, min = 1) => v => Array.isArray(v) && v.length >= min && v.length <= max && v.every(f);
// Keys start with a letter or digit so `__proto__` can never become an own key of a plain-object map.
const RX = {sig:/^[A-Z]{3}-\d{3}$/, wh:/^(K162|[A-Z]\d{3})$/, lid:/^(\d{1,10})-(\d{1,10})-(\d{1,4})$/, key:/^[A-Za-z0-9][\w:.,-]*$/, tag:/^[A-Za-z0-9]$/};
const key = (v, max) => str(v, max, 1) && RX.key.test(v);
const sigId = v => typeof v === 'string' && RX.sig.test(v), wh = v => typeof v === 'string' && RX.wh.test(v), lid = v => typeof v === 'string' && RX.lid.test(v);
const mass = v => v === null || typeof v === 'number' && v >= 0 && v < 1e13;
const SYS_F = {name:nul(v => str(v, CAPS.name, 1)), temp:nul(v => str(v, CAPS.name, 1)), tag:nul(v => typeof v === 'string' && RX.tag.test(v)), status:oneOf(STATUS),
  labels:list(v => str(v, CAPS.label, 1), CAPS.labels, 0), notes:v => str(v, CAPS.notes), locked:bool, x:pos, y:pos};
const LINK_F = {type:oneOf(TYPES), wh:nul(wh), dest:nul(oneOf(DESTS)), mass:oneOf(MASS), time:oneOf(TIME), size:nul(oneOf(SIZES)), saveMass:bool, collapsed:nul(v => int(v))};
const SIG_F = {kind:oneOf(KINDS), group:nul(oneOf(GROUPS)), name:nul(v => str(v, CAPS.sigName)), type:nul(wh), link:nul(lid)};
const STRUCT_F = {typeId:sid, name:v => str(v, 100, 1), owner:nul(v => str(v, 100)), notes:nul(v => str(v, CAPS.structNotes)), state:nul(oneOf(STRUCT_STATES)), until:nul(v => int(v))};
const fields = (f, spec, only) => {
  if (!f || typeof f !== 'object' || Array.isArray(f)) return 'fields missing';
  const ks = Object.keys(f);
  if (!ks.length) return 'nothing to change';
  for (const k of ks) { if (!own(spec, k) || only && !only.includes(k)) return `unknown field ${k}`; if (!spec[k](f[k])) return `invalid ${k}`; }
  return null;
};
const row = r => !!r && typeof r === 'object' && sigId(r.id) && SIG_F.kind(r.kind) && (r.group === undefined || SIG_F.group(r.group)) && (r.name === undefined || SIG_F.name(r.name));
const move = m => !!m && sid(m.id) && pos(m.x) && pos(m.y);
const CHECK = {
  'sys.add':o => need(sid(o.id), 'bad system id', (o.x === undefined || pos(o.x)) && (o.y === undefined || pos(o.y)), 'position out of range', o.from === undefined || sid(o.from), 'bad source system'),
  'sys.set':o => need(sid(o.id), 'bad system id') || fields(o.fields, SYS_F),
  'sys.move':o => need(list(move, CAPS.batch)(o.moves), 'moves need 1 to 50 systems with positions within ±5000'),
  'sys.del':o => need(list(sid, CAPS.batch)(o.ids), 'delete 1 to 50 systems at a time'),
  'link.add':o => need(sid(o.a) && sid(o.b), 'bad system id', o.a !== o.b, 'a link needs two different systems', TYPES.includes(o.type), 'unknown link type',
    o.wh === undefined || wh(o.wh), 'bad wormhole type', o.size === undefined || SIZES.includes(o.size), 'unknown size', o.dest === undefined || DESTS.includes(o.dest), 'unknown destination',
    o.second === undefined || bool(o.second), 'bad second', o.inferred === undefined || bool(o.inferred), 'bad inferred', o.id === undefined || lid(o.id), 'bad link id',
    o.sys === undefined || list(move, 2)(o.sys), 'bad placement'),
  'link.split':o => need(lid(o.id), 'bad link id', sid(o.via), 'bad system id', o.x === undefined || pos(o.x) && pos(o.y), 'position out of range', o.ids === undefined || list(lid, 2, 2)(o.ids), 'bad link ids'),
  'link.set':o => need(lid(o.id), 'bad link id', o.estimated === undefined || bool(o.estimated), 'bad estimated', o.at === undefined || int(o.at), 'bad time') || fields(o.fields, LINK_F),
  'link.del':o => need(lid(o.id), 'bad link id'),
  'sig.paste':o => {
    const ok = [o.added, o.updated, o.rows].every(a => a === undefined || Array.isArray(a)), rows = [...arr(o.added), ...arr(o.updated), ...arr(o.rows)], ch = o.chunk;
    return need(sid(o.sys), 'bad system id', key(o.pasteId, 48), 'bad paste id', !!ch && int(ch.n, 1, CAPS.chunks) && int(ch.i, 0, ch.n - 1), 'bad chunk', ok, 'bad rows',
      rows.length <= CAPS.rows, 'too many rows in one chunk (up to 100)', rows.every(row), 'bad signature row',
      o.removed === undefined || list(sigId, CAPS.sigsPerSys, 0)(o.removed), 'bad removed ids', o.removed === undefined || ch.i === ch.n - 1, 'removals travel on the last chunk only',
      o.after === undefined || int(o.after, 0, CAPS.lazy), 'bad delay');
  },
  'sig.set':o => need(sid(o.sys), 'bad system id', sigId(o.id), 'bad signature id') || fields(o.fields, SIG_F, ['group', 'name', 'type', 'link']),
  // housekeeping releases a held paste with sig.del {pasteId}, which may carry no ids at all
  'sig.del':o => need(sid(o.sys), 'bad system id', list(sigId, CAPS.sigsPerSys, o.pasteId === undefined ? 1 : 0)(o.ids), 'bad signature ids', int(o.after, 0, CAPS.lazy), 'bad delay', o.pasteId === undefined || key(o.pasteId, 48), 'bad paste id'),
  'sig.undo':o => need(sid(o.sys), 'bad system id', list(sigId, CAPS.sigsPerSys)(o.ids), 'bad signature ids'),
  'sig.purge':o => need(sid(o.sys), 'bad system id', list(sigId, CAPS.sigsPerSys)(o.ids), 'bad signature ids'),
  'pass.add':o => need(lid(o.link), 'bad link id', str(o.pilot, 40, 1) || sid(o.pilot), 'bad pilot', sid(o.shipType), 'bad ship type', mass(o.mass), 'bad mass', o.id === undefined || key(o.id, 40), 'bad passage id'),
  'pass.set':o => need(lid(o.link), 'bad link id', key(o.id, 40), 'bad passage id', mass(o.mass), 'bad mass'),
  'home.set':o => need(o.id === null || sid(o.id), 'bad system id'),
  'struct.set':o => need(sid(o.sys), 'bad system id', key(o.id, 40), 'bad structure id') || fields(o.fields, STRUCT_F),
  'struct.del':o => need(sid(o.sys), 'bad system id', key(o.id, 40), 'bad structure id'),
  'chain.clear':() => null,
};
// Returns null for a well-formed op, otherwise a plain error.
export function validate(o) {
  if (!o || typeof o !== 'object') return 'not an op';
  if (!own(CHECK, o.op)) return 'unknown op';
  return need(key(o.opId, 96), 'bad op id', int(o.base), 'bad base', int(o.epoch), 'bad epoch') || CHECK[o.op](o);
}

// ---- apply ----
// Per-chain caches that are derived from the chain itself, so a snapshot never has to carry them.
const CACHE = new WeakMap();
const meta = c => { let m = CACHE.get(c); if (!m) CACHE.set(c, m = {ops:new Set(c.ops), tombN:count(c.tomb)}); return m; };
// D-22 causal tombstones: an update written before the client saw the delete (tomb seq > base) is dropped.
const stale = (S, k) => own(S.c.tomb, k) && S.c.tomb[k] > S.op.base;
const bury = (S, k) => {
  const t = S.c.tomb;
  if (own(t, k)) delete t[k]; else S.m.tombN++;
  t[k] = S.seq;
  if (S.m.tombN > CAPS.tomb) { for (const o in t) { delete t[o]; break; } S.m.tombN--; } // oldest first: keys are never integer-like
};
const unbury = (S, k) => { if (own(S.c.tomb, k)) { delete S.c.tomb[k]; S.m.tombN--; } };
const gone = (S, k) => stale(S, k) ? {dropped:'deleted'} : null;
// Field-level LWW (D-08): each field remembers the seq that wrote it, so a late-arriving older op cannot win.
const setFields = (S, e, f) => {
  let n = 0;
  for (const k in f) if ((e.v[k] || 0) <= S.seq) { if (f[k] === null || f[k] === undefined) delete e[k]; else e[k] = Array.isArray(f[k]) ? [...f[k]] : f[k]; e.v[k] = S.seq; n++; }
  return n;
};
const stamp = (S, e) => { e.at = S.now; e.by = S.by; };

const clampP = v => Math.max(-GRID.max, Math.min(GRID.max, v));
const overlaps = (c, x, y) => { for (const k in c.systems) { const s = c.systems[k]; if (Math.abs(s.x - x) < GRID.nodeW && Math.abs(s.y - y) < GRID.nodeH) return true; } return false; };
// D-13: the first free row at column x, going down from y0 and then up.
function placeAt(c, x, y0) {
  x = clampP(x); y0 = clampP(y0);
  for (let y = y0; y <= GRID.max; y += GRID.row) if (!overlaps(c, x, y)) return [x, y];
  for (let y = y0 - GRID.row; y >= -GRID.max; y -= GRID.row) if (!overlaps(c, x, y)) return [x, y];
  return [x, y0];
}
const place = (c, from) => { const f = c.systems[from]; return f ? placeAt(c, f.x + GRID.col, f.y) : placeAt(c, 0, 0); };
const newSys = (S, id, x, y) => {
  // idle: since when the system has had no links (FR-11 removes it 24 h later)
  S.c.systems[id] = {id, status:'none', labels:[], notes:'', locked:false, x, y, at:S.now, by:S.by, idle:S.now, v:{}};
  unbury(S, 's' + id); S.touch('systems', id);
};
const degree = (c, id) => { let n = 0; for (const k in c.links) { const l = c.links[k]; if (l.a === id || l.b === id) n++; } return n; };
const onPair = (c, a, b) => { for (const k in c.links) { const l = c.links[k]; if (!l.collapsed && (l.a === a && l.b === b || l.a === b && l.b === a)) return l; } return null; };
const nextLid = (c, a, b) => { const lo = Math.min(a, b), hi = Math.max(a, b); for (let n = 0; ; n++) { const id = `${lo}-${hi}-${n}`; if (!c.links[id]) return id; } };
const notesTotal = c => { let n = 0; for (const k in c.systems) n += c.systems[k].notes.length; return n; };
const live = g => { let n = 0; for (const k in g) if (!g[k].gone) n++; return n; };
const liveAll = c => { let n = 0; for (const s in c.sigs) n += live(c.sigs[s]); return n; };
// MC-09 and D-24. Without `data.adjacent` (a client without the universe loaded) the gate check is the room's job.
function mc09(S, type, a, b) {
  const d = S.data, j = d.isJ || isJ;
  if (type === 'gate' && d.adjacent && !d.adjacent(a, b)) return 'these systems are not joined by a gate';
  if (type === 'wormhole' && (a === ZARZAKH || b === ZARZAKH)) return 'Zarzakh has no wormholes';
  if (type === 'bridge' && (j(a) || j(b))) return 'bridges only join known space';
  return null;
}
function delLink(S, id) {
  const {c} = S, l = c.links[id];
  for (const end of [l.a, l.b]) for (const k in c.sigs[end] || {}) { const g = c.sigs[end][k]; if (g.link === id) { delete g.link; S.touch('sigs', end + ':' + k); } } // FR-09
  delete c.passages[id]; delete c.links[id]; bury(S, 'l' + id); S.touch('links', id);
  for (const end of [l.a, l.b]) if (c.systems[end] && !degree(c, end)) c.systems[end].idle = S.now;
}
function delSys(S, id) {
  const {c} = S;
  for (const k in c.links) { const l = c.links[k]; if (l.a === id || l.b === id) delLink(S, k); }
  for (const k in c.sigs[id] || {}) S.touch('sigs', id + ':' + k);
  delete c.sigs[id]; delete c.structs[id]; delete c.systems[id]; bury(S, 's' + id); S.touch('systems', id);
  if (c.home === id) { c.home = null; S.touch('home'); }
}
// Sets `gone` (the room purges at gone + after); the sig keeps its link until then so Undo restores it.
function remove(S, sys, ids, after) {
  const g = S.c.sigs[sys]; let n = 0;
  for (const id of ids) { const e = own(g, id) ? g[id] : null; if (!e || e.gone) continue; e.gone = S.now; e.after = after; n++; S.touch('sigs', sys + ':' + id); if (e.link) S.touch('links', e.link); }
  return n;
}
const sysGate = (S, id) => S.c.systems[id] ? null : gone(S, 's' + id) || {error:'unknown system'};

const OPS = {
  'sys.add'(S) {
    const {c, op} = S;
    if (c.systems[op.id]) return {noop:true};
    if (count(c.systems) >= CAPS.systems) return {error:'the chain is full (300 systems)'};
    const [x, y] = op.x !== undefined && op.y !== undefined ? [op.x, op.y] : place(c, op.from);
    newSys(S, op.id, x, y); S.out.x = x; S.out.y = y;
  },
  'sys.set'(S) {
    const {c, op} = S, f = op.fields, s = c.systems[op.id];
    if (!s) return sysGate(S, op.id);
    if (s.locked && f.locked !== false && ('x' in f || 'y' in f)) return {error:'the system is locked'};
    if ('notes' in f && notesTotal(c) - s.notes.length + f.notes.length > CAPS.notesTotal) return {error:'notes are full (20 KB per chain)'};
    if (!setFields(S, s, f)) return {noop:true};
    if (!s.labels) s.labels = []; if (s.notes === undefined) s.notes = ''; // null clears to the default, not to nothing
    stamp(S, s); S.touch('systems', op.id);
  },
  'sys.move'(S) {
    const {c, op} = S, moves = [], skipped = [];
    for (const m of op.moves) { const s = c.systems[m.id]; if (!s) continue; if (s.locked) skipped.push(m.id); else moves.push({id:m.id, x:m.x, y:m.y}); }
    if (!moves.length) return skipped.length ? {error:'the system is locked'} : {dropped:'gone'};
    for (const m of moves) { const s = c.systems[m.id]; setFields(S, s, {x:m.x, y:m.y}); stamp(S, s); S.touch('systems', m.id); }
    S.out.moves = moves; if (skipped.length) S.out.skipped = skipped;
  },
  'sys.del'(S) {
    const {c, op} = S, ids = [], skipped = [];
    for (const id of new Set(op.ids)) { const s = c.systems[id]; if (!s) continue; if (s.locked) skipped.push(id); else ids.push(id); }
    if (!ids.length) return skipped.length ? {error:'the system is locked'} : {dropped:'gone'};
    for (const id of ids) delSys(S, id);
    S.out.ids = ids; if (skipped.length) S.out.skipped = skipped;
  },
  'link.add'(S) {
    const {c, op} = S, {a, b} = op;
    if (op.id !== undefined) {
      const [, x, y] = RX.lid.exec(op.id);
      if (+x !== Math.min(a, b) || +y !== Math.max(a, b)) return {error:'the link id does not match its systems'};
      if (c.links[op.id]) return {noop:true, id:op.id};
    }
    // D-20: a pair with a live link is a no-op unless the pilot asked for a second hole. An op that names its id is
    // the room's own emitted op being replayed, so it is applied as the room decided.
    const existing = onPair(c, a, b);
    if (existing && !op.second && op.id === undefined) return {noop:true, id:existing.id};
    const err = mc09(S, op.type, a, b);
    if (err) return {error:err};
    if (count(c.links) >= CAPS.links) return {error:'the chain is full (600 links)'};
    const missing = [a, b].filter(id => !c.systems[id]);
    if (missing.length && count(c.systems) + missing.length > CAPS.systems) return {error:'the chain is full (300 systems)'};
    const placed = [];
    for (const id of missing) { const p = arr(op.sys).find(p => p.id === id), [x, y] = p ? [p.x, p.y] : place(c, id === a ? b : a); newSys(S, id, x, y); placed.push({id, x, y}); }
    const id = op.id ?? nextLid(c, a, b);
    c.links[id] = {id, a, b, type:op.type, ...(op.wh ? {wh:op.wh} : {}), ...(op.dest ? {dest:op.dest} : {}), ...(op.size ? {size:op.size} : {}),
      mass:'normal', time:'fresh', timeAt:S.now, timeEstimated:false, born:S.now, saveMass:false, inferred:!!op.inferred, at:S.now, by:S.by, v:{}};
    unbury(S, 'l' + id); delete c.systems[a].idle; delete c.systems[b].idle; S.touch('links', id);
    S.out.id = id; if (placed.length) S.out.sys = placed;
    return {id};
  },
  // D-20's two-hops-in-one-poll fix: a→b becomes a→via→b. The a side keeps the hole's state (it is the hole the
  // pilot saw first); sigs at each end follow their end, passages stay with the first hop.
  'link.split'(S) {
    const {c, op} = S, l = c.links[op.id], via = op.via;
    if (!l) return gone(S, 'l' + op.id) || {error:'unknown link'};
    if (via === l.a || via === l.b) return {error:'pick a system that is not already an end of this link'};
    const err = mc09(S, l.type, l.a, via) || mc09(S, l.type, via, l.b);
    if (err) return {error:err};
    const ex1 = onPair(c, l.a, via), ex2 = onPair(c, via, l.b);
    if (count(c.links) - 1 + !ex1 + !ex2 > CAPS.links) return {error:'the chain is full (600 links)'};
    if (!c.systems[via]) {
      if (count(c.systems) >= CAPS.systems) return {error:'the chain is full (300 systems)'};
      const A = c.systems[l.a], B = c.systems[l.b], [x, y] = op.x !== undefined ? [op.x, op.y] : placeAt(c, Math.round((A.x + B.x) / 2), Math.round((A.y + B.y) / 2));
      newSys(S, via, x, y); S.out.x = x; S.out.y = y;
    }
    const base = {at:S.now, by:S.by, inferred:false, v:{}};
    const {id:_i, a:_a, b:_b, v:_v, at:_t, by:_y, inferred:_n, collapsed:_c, ...keep} = l;
    const l1 = ex1 || (c.links[op.ids?.[0] ?? nextLid(c, l.a, via)] = {...keep, ...base, id:op.ids?.[0] ?? nextLid(c, l.a, via), a:l.a, b:via});
    const l2 = ex2 || (c.links[op.ids?.[1] ?? nextLid(c, via, l.b)] = {id:op.ids?.[1] ?? nextLid(c, via, l.b), a:via, b:l.b, type:l.type, mass:'normal', time:'fresh',
      timeAt:S.now, timeEstimated:false, born:S.now, saveMass:false, ...base});
    for (const [end, to] of [[l.a, l1.id], [l.b, l2.id]]) for (const k in c.sigs[end] || {}) { const g = c.sigs[end][k]; if (g.link === l.id) { g.link = to; S.touch('sigs', end + ':' + k); } }
    if (c.passages[l.id]) { c.passages[l1.id] = [...(c.passages[l1.id] || []), ...c.passages[l.id]].slice(-CAPS.passPerLink); delete c.passages[l.id]; }
    for (const n of [l1, l2]) { unbury(S, 'l' + n.id); S.touch('links', n.id); }
    for (const e of [l.a, via, l.b]) delete c.systems[e].idle;
    delLink(S, l.id);
    S.out.ids = [l1.id, l2.id];
  },
  'link.set'(S) {
    const {c, op} = S, l = c.links[op.id], f = op.fields;
    if (!l) return gone(S, 'l' + op.id) || {error:'unknown link'};
    if (op.estimated) {
      // D-24: only the room's housekeeping estimates, and an estimate only ever moves a stage forward or collapses.
      if (S.by !== 'room') return {error:'only housekeeping sends estimates'};
      if (Object.keys(f).some(k => k !== 'time' && k !== 'collapsed')) return {error:'an estimate changes only the time stage or collapse'};
      let n = 0;
      if (f.time && TIME.indexOf(f.time) > TIME.indexOf(l.time) && (l.v.time || 0) <= S.seq) { l.time = f.time; l.timeAt = op.at ?? S.now; l.timeEstimated = true; l.v.time = S.seq; n++; }
      if (f.collapsed != null && !l.collapsed) { l.collapsed = f.collapsed; n++; }
      if (!n) return {noop:true};
      S.touch('links', op.id); return;
    }
    if ('collapsed' in f) return {error:'only housekeeping marks a link collapsed'};
    if (f.type && f.type !== l.type) { const err = mc09(S, f.type, l.a, l.b); if (err) return {error:err}; }
    const time = 'time' in f && (l.v.time || 0) <= S.seq;
    if (!setFields(S, l, f)) return {noop:true};
    // A pilot's word beats the estimate: a stage they set is confirmed, and a hole they see is not collapsed.
    if (time) { l.timeAt = S.now; l.timeEstimated = false; delete l.collapsed; }
    l.inferred = false; stamp(S, l); S.touch('links', op.id);
  },
  'link.del'(S) {
    if (!S.c.links[S.op.id]) return gone(S, 'l' + S.op.id) || {dropped:'gone'};
    delLink(S, S.op.id);
  },
  // Rows are S03's merge result for this chunk (added and updated); D-31 holds the removals until every chunk is in.
  'sig.paste'(S) {
    const {c, op} = S, sys = op.sys;
    if (!c.systems[sys]) return sysGate(S, sys);
    const rows = [...arr(op.added), ...arr(op.updated), ...arr(op.rows)], have = c.sigs[sys] || {}, {i, n} = op.chunk;
    const p = n > 1 && own(c.pend, op.pasteId) ? c.pend[op.pasteId] : null, got = new Set(p ? p.got : []); got.add(i);
    const removed = op.removed || p?.removed, after = op.after ?? p?.after ?? LAZY, due = got.size >= n ? removed || [] : [];
    const ids = new Set(rows.map(r => r.id)), adds = [...ids].filter(id => !own(have, id) || have[id].gone).length;
    const drops = due.filter(id => own(have, id) && !have[id].gone && !ids.has(id)).length;
    if (live(have) + adds - drops > CAPS.sigsPerSys) return {error:'too many signatures in this system (200)'};
    if (liveAll(c) + adds - drops > CAPS.sigs) return {error:'too many signatures on the chain (3,000)'};
    if (!rows.length && n === 1 && !due.length) return {noop:true};
    const g = c.sigs[sys] || (c.sigs[sys] = {});
    for (const r of rows) {
      const e = own(g, r.id) ? g[r.id] : (g[r.id] = {id:r.id, at:S.now, by:S.by, v:{}}), f = {kind:r.kind};
      if ('group' in r) f.group = r.group; if ('name' in r) f.name = r.name;
      setFields(S, e, f); delete e.gone; delete e.after;
      if (e.link) { S.touch('links', e.link); if (e.group !== 'wormhole') delete e.link; }
      stamp(S, e); S.touch('sigs', sys + ':' + r.id);
    }
    if (n > 1 && got.size < n) {
      const q = p || (c.pend[op.pasteId] = {sys, n, got:[], at:S.now});
      q.got = [...got]; if (op.removed) { q.removed = op.removed; q.after = after; }
      if (count(c.pend) > CAPS.pend) for (const k in c.pend) { delete c.pend[k]; break; }
    } else if (p) delete c.pend[op.pasteId];
    if (due.length) remove(S, sys, due.filter(id => !ids.has(id)), after);
  },
  'sig.set'(S) {
    const {c, op} = S, f = op.fields;
    if (!c.systems[op.sys]) return sysGate(S, op.sys);
    const g = c.sigs[op.sys], e = own(g, op.id) ? g[op.id] : null;
    if (!e) return {error:'unknown signature'};
    const group = 'group' in f ? f.group : e.group;
    if (f.link) {
      const l = c.links[f.link];
      if (!l) return {error:'unknown link'};
      if (l.a !== op.sys && l.b !== op.sys) return {error:'that link does not leave this system'};
      if (group !== 'wormhole') return {error:'only a wormhole signature can be linked'};
    }
    const old = e.link;
    if (!setFields(S, e, f)) return {noop:true};
    if (e.group !== 'wormhole') delete e.link; // FR-09
    if (e.link) for (const k in g) if (k !== op.id && g[k].link === e.link) { delete g[k].link; S.touch('sigs', op.sys + ':' + k); } // one sig per link end
    for (const t of new Set([old, e.link])) if (t) S.touch('links', t);
    stamp(S, e); S.touch('sigs', op.sys + ':' + op.id);
  },
  'sig.del'(S) {
    const {c, op} = S, held = op.pasteId !== undefined && own(c.pend, op.pasteId);
    if (held) delete c.pend[op.pasteId]; // first, so a held paste on a system deleted since is still released
    if (!c.systems[op.sys]) return held ? undefined : sysGate(S, op.sys);
    if (!remove(S, op.sys, op.ids, op.after) && !held) return {noop:true};
  },
  'sig.undo'(S) {
    const {c, op} = S;
    if (!c.systems[op.sys]) return sysGate(S, op.sys);
    const g = c.sigs[op.sys]; let n = 0;
    for (const id of op.ids) { const e = own(g, id) ? g[id] : null; if (!e?.gone) continue; delete e.gone; delete e.after; n++; S.touch('sigs', op.sys + ':' + id); if (e.link) S.touch('links', e.link); }
    if (!n) return {noop:true};
  },
  'sig.purge'(S) {
    const {c, op} = S, g = c.sigs[op.sys];
    if (S.by !== 'room') return {error:'only housekeeping purges signatures'};
    let n = 0;
    for (const id of op.ids) { const e = own(g, id) ? g[id] : null; if (!e?.gone) continue; if (e.link) S.touch('links', e.link); delete g[id]; n++; S.touch('sigs', op.sys + ':' + id); }
    if (!n) return {noop:true};
    if (!count(g)) delete c.sigs[op.sys];
  },
  'pass.add'(S) {
    const {c, op} = S;
    if (!c.links[op.link]) return gone(S, 'l' + op.link) || {error:'unknown link'};
    const id = op.id ?? 'p' + S.seq, ps = c.passages[op.link] || (c.passages[op.link] = []);
    if (ps.some(p => p.id === id)) return {noop:true};
    ps.push({id, pilot:op.pilot, shipType:op.shipType, mass:op.mass, at:S.now});
    if (ps.length > CAPS.passPerLink) ps.shift();
    S.touch('links', op.link);
    // D-31: 2,000 per chain, the oldest in the whole chain first. Lists are in time order, so only heads compete.
    let total = 0; for (const k in c.passages) total += c.passages[k].length;
    // A tie on time goes to the lower link id, not to key order: the room rebuilds its maps from storage after a wake, and its key
    // order then differs from a client's, so the order must not decide what gets dropped.
    for (; total > CAPS.passages; total--) {
      let best = null; for (const k in c.passages) { const h = c.passages[k][0]; if (h && (!best || h.at < best[1].at || h.at === best[1].at && k < best[0])) best = [k, h]; }
      c.passages[best[0]].shift(); if (!c.passages[best[0]].length) delete c.passages[best[0]]; S.touch('links', best[0]);
    }
    S.out.id = id;
  },
  'pass.set'(S) {
    const {c, op} = S;
    if (!c.links[op.link]) return gone(S, 'l' + op.link) || {error:'unknown link'};
    const p = (c.passages[op.link] || []).find(p => p.id === op.id);
    if (!p) return {error:'unknown passage'};
    p.mass = op.mass; p.edited = true; S.touch('links', op.link);
  },
  'home.set'(S) {
    const {c, op} = S;
    if (op.id !== null && !c.systems[op.id]) return sysGate(S, op.id);
    if (c.hv > S.seq || c.home === op.id) return {noop:true};
    const old = c.home; c.home = op.id; c.hv = S.seq; S.touch('home');
    for (const id of [old, op.id]) if (id != null && c.systems[id]) S.touch('systems', id);
  },
  'struct.set'(S) {
    const {c, op} = S, k = 't' + op.sys + '/' + op.id;
    if (!c.systems[op.sys]) return sysGate(S, op.sys);
    const g = c.structs[op.sys] || {}; let e = own(g, op.id) ? g[op.id] : null;
    if (!e) {
      if (stale(S, k)) return {dropped:'deleted'};
      if (!op.fields.typeId || !op.fields.name) return {error:'a new structure needs a type and a name'};
      if (count(g) >= CAPS.structsPerSys) return {error:'too many structures in this system (20)'};
      let total = 0; for (const s in c.structs) total += count(c.structs[s]);
      if (total >= CAPS.structs) return {error:'too many structures on the chain (200)'};
      c.structs[op.sys] = g; e = g[op.id] = {id:op.id, at:S.now, by:S.by, v:{}}; unbury(S, k);
    }
    if (!setFields(S, e, op.fields)) return {noop:true};
    stamp(S, e); S.touch('systems', op.sys);
  },
  'struct.del'(S) {
    const {c, op} = S, g = c.structs[op.sys];
    if (!own(g, op.id)) return gone(S, 't' + op.sys + '/' + op.id) || {dropped:'gone'};
    delete g[op.id]; if (!count(g)) delete c.structs[op.sys];
    bury(S, 't' + op.sys + '/' + op.id); S.touch('systems', op.sys);
  },
  // D-22: a new epoch instead of per-entity tombstones; every op written against the old epoch is dropped.
  'chain.clear'(S) {
    const {c} = S;
    for (const id in c.systems) S.touch('systems', id);
    for (const id in c.links) S.touch('links', id);
    for (const s in c.sigs) for (const k in c.sigs[s]) S.touch('sigs', s + ':' + k);
    Object.assign(c, {epoch:c.epoch + 1, home:null, hv:0, systems:{}, links:{}, sigs:{}, passages:{}, structs:{}, tomb:{}, pend:{}});
    S.m.tombN = 0; S.touch('home');
  },
};

// apply(chain, op, {seq, by, now, data, touch}) → {chain, emitted:[op], error?, dropped?, id?}
// `seq` is the room's sequence number for this op; `emitted` is the op as the room broadcasts it, with everything it
// decided (positions, link ids, what was skipped) so that every client replaying it lands on the same state.
// A drop (old epoch, repeated opId, written before a delete) is silent; an error is something to tell the pilot.
export function apply(c, op, {seq, by = null, now = 0, data, touch} = {}) {
  const error = validate(op);
  if (error) return {chain:c, emitted:[], error};
  if (op.epoch < c.epoch) return {chain:c, emitted:[], dropped:'old epoch'};
  if (op.epoch > c.epoch) return {chain:c, emitted:[], error:'unknown chain epoch'};
  const m = meta(c);
  if (m.ops.has(op.opId)) return {chain:c, emitted:[], dropped:'duplicate'};
  const S = {c, op, m, seq:seq ?? c.seq + 1, by, now, data:data || {}, touch:touch || (() => {}), out:{...op}};
  const r = OPS[op.op](S) || {}, id = r.id ? {id:r.id} : {};
  if (r.error) return {chain:c, emitted:[], error:r.error, ...id};
  if (r.dropped) return {chain:c, emitted:[], dropped:r.dropped};
  if (r.noop) return {chain:c, emitted:[], ...id};
  c.seq = Math.max(c.seq, S.seq);
  m.ops.add(op.opId); c.ops.push(op.opId);
  if (c.ops.length > CAPS.opIds) m.ops.delete(c.ops.shift());
  Object.assign(S.out, {seq:S.seq, by, at:now});
  return {chain:c, emitted:[S.out], ...id};
}

// ---- inference (D-20, in order) ----
// prev/next are /api/live readings; ctx = {tracking, adjacent(a,b), isJ(id), onChain(id), shipItemChanged}.
export function infer(prev, next, ctx = {}) {
  const A = prev?.system, B = next?.system, j = ctx.isJ || isJ;
  if (!ctx.tracking) return {kind:'none', reason:'tracking is off'};
  if (!A || !B) return {kind:'none', reason:'unknown system'};
  if (A === B) return {kind:'none', reason:'same system'};
  const shipChanged = ctx.shipItemChanged ?? (prev.shipItem != null && next.shipItem != null && prev.shipItem !== next.shipItem);
  if (shipChanged) return j(B) ? {kind:'ask', reason:'ship changed, now in J-space'} : {kind:'none', reason:'ship changed in known space'};
  if (ctx.adjacent?.(A, B)) return {kind:'gate', reason:'gate neighbours'};
  // MC-09 guard ahead of rule 4: a hop into or out of Zarzakh can never be a wormhole, so the pilot decides.
  if (A === ZARZAKH || B === ZARZAKH) return {kind:'ask', reason:'Zarzakh has no wormholes'};
  if (j(A) || j(B)) return {kind:'wormhole', reason:'J-space'};
  if (ctx.onChain?.(A) && ctx.onChain?.(B)) return {kind:'wormhole', reason:'both on the chain'};
  return {kind:'ask', reason:'known-space hop off the chain'};
}

// ---- time left (D-07, D-24, D-32) ----
const LONGEST = new WeakMap();
const longest = types => { let h = LONGEST.get(types); if (h === undefined) { h = 0; for (const k in types) h = Math.max(h, types[k]?.[1] || 0); LONGEST.set(types, h ||= 48); } return h; };
// Returns {under: hours left at most, estimated, stage, end: ms}. A K162 or untyped link uses the longest lifetime
// in the table (D-24). A pilot-set stage bounds the end from its timeAt and takes precedence over the type's lifetime.
export function timeLeft(l, types = {}, now = 0, maxH) {
  if (l.type !== 'wormhole') return {under:null, estimated:false, stage:l.time || 'fresh', end:null};
  const L = (l.wh && l.wh !== 'K162' && types[l.wh]?.[1]) || maxH || longest(types), si = TIME.indexOf(l.time);
  let end = l.born + L * H;
  if (si > 0) { const e = l.timeAt + STAGE_H[l.time] * H; end = end > l.timeAt ? Math.min(end, e) : e; }
  else if (l.timeAt > l.born && !l.timeEstimated) end = Math.max(end, l.timeAt + DAY); // "fresh" confirmed: at least a day
  const under = Math.max(0, (end - now) / H);
  let st = Math.max(si, 0);
  while (st < 3 && under <= STAGE_H[TIME[st + 1]]) st++; // <= so a stage is due exactly at its threshold
  return {under, estimated:!!l.timeEstimated || st !== si, stage:TIME[st], end};
}

// ---- housekeeping (FR-11, D-24, D-27) ----
// Returns the room ops that are due now (apply them with by:'room') and nextDue, the earliest future time anything
// is due, for the alarm. data = {types, maxLifetimeH, pilots:[system ids with a pilot in them]}.
export function housekeep(c, now, {types = {}, maxLifetimeH, pilots = []} = {}) {
  const ops = [], due = [], here = new Set(pilots.map(Number)), deg = {};
  const env = (o, id) => ({...o, opId:'hk:' + id, base:c.seq, epoch:c.epoch});
  for (const id in c.links) {
    const l = c.links[id];
    deg[l.a] = (deg[l.a] || 0) + 1; deg[l.b] = (deg[l.b] || 0) + 1;
    if (l.type !== 'wormhole') continue;
    if (l.collapsed) { const t = l.collapsed + DAY; if (now >= t) { ops.push(env({op:'link.del', id}, `d:${id}:${l.born}`)); due.push(now + DAY); } else due.push(t); continue; }
    const tl = timeLeft(l, types, now, maxLifetimeH), end = Math.round(tl.end), dead = end + H;
    if (now >= dead) { ops.push(env({op:'link.set', id, fields:{collapsed:dead}, estimated:true}, `c:${id}:${l.born}`)); due.push(dead + DAY); continue; }
    due.push(dead);
    const si = TIME.indexOf(tl.stage);
    if (si > TIME.indexOf(l.time)) ops.push(env({op:'link.set', id, fields:{time:tl.stage}, estimated:true, at:Math.round(end - STAGE_H[tl.stage] * H)}, `t:${id}:${l.born}:${tl.stage}`));
    if (si < 3) due.push(Math.round(end - STAGE_H[TIME[si + 1]] * H));
  }
  const rm = [];
  for (const k in c.systems) {
    const s = c.systems[k];
    if (deg[s.id] || s.locked || c.home === s.id) continue;
    const t = (s.idle ?? s.at) + DAY;
    if (now < t) due.push(t);
    else if (here.has(s.id)) due.push(now + H); // a pilot sitting there keeps it; look again later
    else rm.push(s.id);
  }
  for (let i = 0; i < rm.length; i += CAPS.batch) ops.push(env({op:'sys.del', ids:rm.slice(i, i + CAPS.batch)}, `s:${rm[i]}:${now}:${i}`));
  for (const s in c.sigs) {
    const g = c.sigs[s], ids = [];
    for (const k in g) { const e = g[k]; if (!e.gone) continue; const t = e.gone + (e.after || 0); if (now >= t) ids.push(k); else due.push(t); }
    for (let i = 0; i < ids.length; i += CAPS.sigsPerSys) ops.push(env({op:'sig.purge', sys:+s, ids:ids.slice(i, i + CAPS.sigsPerSys)}, `p:${s}:${now}:${i}`));
  }
  for (const p in c.pend) {
    const x = c.pend[p], t = x.at + PASTE_HOLD;
    if (now >= t) ops.push(env({op:'sig.del', sys:x.sys, ids:x.removed || [], after:x.after ?? LAZY, pasteId:p}, `r:${p}`)); else due.push(t);
  }
  return {ops, nextDue:due.length ? Math.min(...due) : null};
}

// ---- layout (FR-21, D-13) ----
// Layered BFS from the root (home, or the given system), leaves on consecutive rows and parents at the middle of
// their children, so subtrees never share rows. Pinned and locked systems keep their place, and anything that
// would land on another node moves down to the next free row. Returns {[id]: {x, y}} for every system.
export function layout(c, {root, pinned = []} = {}) {
  const ids = Object.keys(c.systems).map(Number).sort((a, b) => a - b), out = {};
  if (!ids.length) return out;
  const pin = new Set(pinned.map(Number).filter(id => c.systems[id]));
  for (const id of ids) if (c.systems[id].locked) pin.add(id);
  const nb = new Map(ids.map(id => [id, []]));
  for (const k in c.links) { const l = c.links[k]; if (nb.has(l.a) && nb.has(l.b)) { nb.get(l.a).push(l.b); nb.get(l.b).push(l.a); } }
  for (const v of nb.values()) v.sort((a, b) => a - b);
  root = c.systems[root] ? +root : c.systems[c.home] ? c.home : ids[0];
  const kids = new Map(), depth = new Map(), order = [], seen = new Set(), roots = [];
  const bfs = r => {
    const q = [r]; seen.add(r); depth.set(r, 0); roots.push(r);
    for (let i = 0; i < q.length; i++) { const u = q[i], ch = []; order.push(u); for (const w of nb.get(u)) if (!seen.has(w)) { seen.add(w); depth.set(w, depth.get(u) + 1); ch.push(w); q.push(w); } kids.set(u, ch); }
  };
  bfs(root); for (const id of ids) if (!seen.has(id)) bfs(id);
  const row = new Map(); let next = 0;
  for (const r of roots) { // iterative post-order: QuickJS has a small stack and a chain can be 300 deep
    const st = [[r, false]];
    while (st.length) {
      const [u, done] = st.pop(), ch = kids.get(u);
      if (!ch.length) row.set(u, next++);
      else if (!done) { st.push([u, true]); for (let i = ch.length - 1; i >= 0; i--) st.push([ch[i], false]); }
      else row.set(u, Math.floor((row.get(ch[0]) + row.get(ch[ch.length - 1])) / 2));
    }
    next++; // a blank row between separate trees
  }
  const r0 = c.systems[root], at = id => [r0.x + depth.get(id) * GRID.col, r0.y + (row.get(id) - row.get(root)) * GRID.row];
  let [x0, x1, y0, y1] = [Infinity, -Infinity, Infinity, -Infinity];
  for (const id of order) if (!pin.has(id)) { const [x, y] = at(id); x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y); }
  const shift = (lo, hi) => hi > GRID.max ? Math.max(GRID.max - hi, -GRID.max - lo) : lo < -GRID.max ? Math.min(-GRID.max - lo, GRID.max - hi) : 0;
  const dx = x0 === Infinity ? 0 : shift(x0, x1), dy = y0 === Infinity ? 0 : shift(y0, y1);
  const occ = new Map(), cell = (x, y) => Math.floor(x / GRID.col) + ',' + Math.floor(y / GRID.row);
  const hit = (x, y) => {
    const cx = Math.floor(x / GRID.col), cy = Math.floor(y / GRID.row);
    for (let i = -1; i <= 1; i++) for (let j = -1; j <= 1; j++) for (const p of occ.get((cx + i) + ',' + (cy + j)) || []) if (Math.abs(p.x - x) < GRID.nodeW && Math.abs(p.y - y) < GRID.nodeH) return true;
    return false;
  };
  const put = (id, x, y) => { out[id] = {x, y}; const k = cell(x, y); (occ.get(k) || occ.set(k, []).get(k)).push({x, y}); };
  for (const id of pin) put(id, c.systems[id].x, c.systems[id].y);
  for (const id of order) {
    if (pin.has(id)) continue;
    let [x, y] = at(id); x = clampP(x + dx); y = clampP(y + dy);
    for (let n = 0; hit(x, y) && n < 2 * GRID.max / GRID.row + 2; n++) { y += GRID.row; if (y > GRID.max) y = -GRID.max; }
    put(id, x, y);
  }
  return out;
}

// ---- wire forms (D-23, D-26) ----
// Defaults are left out of the snapshot; fromSnapshot puts them back.
const DEF = {systems:{status:'none', labels:[], notes:'', locked:false, v:{}}, links:{mass:'normal', time:'fresh', timeEstimated:false, saveMass:false, inferred:false, v:{}}, sigs:{v:{}}, structs:{v:{}}};
const same = (a, b) => a === b || typeof a === 'object' && a !== null && JSON.stringify(a) === JSON.stringify(b);
const strip = (o, d) => { const r = {}; for (const k in o) if (!(own(d, k) && same(o[k], d[k]))) r[k] = o[k]; return r; };
const fill = (o, d) => ({...JSON.parse(JSON.stringify(d)), ...o});
const groups = (m, d) => Object.entries(m).map(([s, g]) => [+s, Object.values(g).map(x => strip(x, d))]);
export function snapshot(c) {
  return JSON.parse(JSON.stringify({v:1, seq:c.seq, epoch:c.epoch, home:c.home, hv:c.hv, systems:Object.values(c.systems).map(s => strip(s, DEF.systems)),
    links:Object.values(c.links).map(l => strip(l, DEF.links)), sigs:groups(c.sigs, DEF.sigs), passages:Object.entries(c.passages),
    structs:groups(c.structs, DEF.structs), tomb:c.tomb, ops:c.ops, pend:c.pend}));
}
export function fromSnapshot(json) {
  const s = typeof json === 'string' ? JSON.parse(json) : JSON.parse(JSON.stringify(json));
  if (s?.v !== 1) throw new Error('unknown chain snapshot version');
  const c = Object.assign(empty(s.epoch), {seq:s.seq, home:s.home ?? null, hv:s.hv || 0, tomb:s.tomb || {}, ops:s.ops || [], pend:s.pend || {}});
  for (const x of s.systems || []) c.systems[x.id] = fill(x, DEF.systems);
  for (const x of s.links || []) c.links[x.id] = fill(x, DEF.links);
  for (const [sys, g] of s.sigs || []) c.sigs[sys] = Object.fromEntries(g.map(x => [x.id, fill(x, DEF.sigs)]));
  for (const [sys, g] of s.structs || []) c.structs[sys] = Object.fromEntries(g.map(x => [x.id, fill(x, DEF.structs)]));
  c.passages = Object.fromEntries(s.passages || []);
  return c;
}
// The ops after `seq` from the room's log (ascending seq), or null when the log no longer reaches back that far and
// the client needs a full chain.state instead (D-08).
export const diffSince = (log, seq) => !log.length || log[0].seq <= seq + 1 ? log.filter(o => o.seq > seq) : null;

const omit = (o, ...ks) => { const r = {}; for (const k in o) if (!ks.includes(k)) r[k] = o[k]; return r; };
function sysView(c, id) {
  const s = c.systems[id];
  return {...omit(s, 'v', 'idle'), labels:[...s.labels], home:c.home === s.id, sigs:live(c.sigs[id] || {}), structs:Object.values(c.structs[id] || {}).map(t => omit(t, 'v'))};
}
function linkView(c, id, o = {}) {
  const l = c.links[id], ps = c.passages[id] || [];
  const end = sys => { const g = c.sigs[sys] || {}; for (const k in g) if (g[k].link === id && !g[k].gone) return k; return null; };
  let passed = 0, unknown = 0;
  for (const p of ps) { const m = p.mass ?? o.shipMass?.[p.shipType]; if (m == null) unknown++; else passed += m; } // D-12: shown, never deducted
  const v = {...omit(l, 'v'), sigA:end(l.a), sigB:end(l.b), passages:ps.map(p => ({...p})), passed, unknown};
  if (o.now != null) v.left = timeLeft(l, o.types || {}, o.now, o.maxLifetimeH);
  return v;
}
const sigView = (c, sys, id) => ({...omit(c.sigs[sys][id], 'v'), sys});
// The render-ready chain, built on load or resync only (D-26). o = {now, types, maxLifetimeH, shipMass} adds time left.
export function view(c, o = {}) {
  const sigs = [];
  for (const s in c.sigs) for (const k in c.sigs[s]) sigs.push(sigView(c, +s, k));
  return {seq:c.seq, epoch:c.epoch, home:c.home, systems:Object.keys(c.systems).map(id => sysView(c, id)), links:Object.keys(c.links).map(id => linkView(c, id, o)), sigs};
}
// Applies room ops (each carrying seq, by and at) and returns only what changed, for ChainRepository to patch (D-26).
export function applyView(c, ops, o = {}) {
  const t = {systems:new Set(), links:new Set(), sigs:new Set()}, errors = [];
  let home = false;
  const touch = (k, id) => { if (k === 'home') home = true; else t[k].add(String(id)); };
  for (const op of ops) { const r = apply(c, op, {seq:op.seq, by:op.by ?? null, now:op.at ?? 0, data:o.data, touch}); if (r.error) errors.push({opId:op.opId, error:r.error}); }
  const changed = {systems:[], links:[], sigs:[]}, removed = {systems:[], links:[], sigs:[]};
  for (const id of t.systems) if (c.systems[id]) changed.systems.push(sysView(c, id)); else removed.systems.push(Number(id));
  for (const id of t.links) if (c.links[id]) changed.links.push(linkView(c, id, o)); else removed.links.push(id);
  for (const k of t.sigs) { const [s, id] = k.split(':'); if (own(c.sigs[s], id)) changed.sigs.push(sigView(c, +s, id)); else removed.sigs.push({sys:+s, id}); }
  return {seq:c.seq, epoch:c.epoch, ...(home ? {home:c.home} : {}), changed, removed, ...(errors.length ? {errors} : {})};
}

// ---- add-system search (FR-03) ----
// names: {id: name} or {id: [name, ...]} (the universe and jspace documents), a Map, or [[id, name]] pairs.
// Exact, then prefix, then word start, then anywhere; shorter names first.
export function search(names, query, limit = 20) {
  const q = String(query ?? '').trim().toLowerCase(), out = [];
  if (!q) return out;
  const pairs = Array.isArray(names) ? names : names instanceof Map ? [...names] : Object.entries(names || {});
  for (const [id, v] of pairs) {
    const name = Array.isArray(v) ? v[0] : v;
    if (typeof name !== 'string') continue;
    const n = name.toLowerCase(), i = n.indexOf(q);
    if (i < 0) continue;
    out.push({id:+id, name, score:n === q ? 0 : i === 0 ? 1 : /[\s-]/.test(n[i - 1]) ? 2 : 3});
  }
  out.sort((a, b) => a.score - b.score || a.name.length - b.name.length || (a.name < b.name ? -1 : a.name > b.name ? 1 : 0) || a.id - b.id);
  return out.slice(0, limit).map(({id, name}) => ({id, name}));
}

// ---- Wanderer export and import (D-06, D-31; OPT-01) ----
// Index = Wanderer's integer. Repeated values are the many-to-one import cases; export takes the first index.
export const WANDERER = {
  type:['wormhole', 'gate', 'bridge'],
  mass:['normal', 'half', 'verge'],
  size:['S', 'M', 'L', 'XL', 'capital'], // 3 is Wanderer's "freight"
  // 0 unknown, 1 friendly, 2 warning, 3/4 target primary/secondary, 5/6 dangerous primary/secondary, 7 looking for, 8 home
  status:['none', 'friendly', 'warning', 'target', 'target', 'dangerous', 'dangerous', 'lookingFor', 'home'],
  // time_status: 0 reserved, 1 1h, 2 4h, 3 4.5h, 4 16h, 5 24h, 6 48h; lifetimes under a day read back as eol (D-31)
  time:['fresh', 'critical', 'eol', 'eol', 'eol', 'decaying', 'fresh'],
};
const PX = 8; // Wanderer positions are pixels; a grid unit is a quarter of a 32 px node
export const lifetimeBucket = h => !h ? 6 : h <= 4.5 ? 3 : h <= 16 ? 4 : h <= 24 ? 5 : 6;
export const timeToWanderer = (l, types = {}) => l.time === 'critical' ? 1 : l.time === 'eol' ? 2 : l.time === 'decaying' ? 5 : lifetimeBucket(l.wh && l.wh !== 'K162' ? types[l.wh]?.[1] : 0);
export const timeFromWanderer = n => WANDERER.time[n] ?? 'fresh';
export function toWanderer(c, {types = {}} = {}) {
  return {
    systems:Object.values(c.systems).map(s => ({solar_system_id:s.id, name:s.name ?? null, temporary_name:s.temp ?? null, tag:s.tag ?? null, status:WANDERER.status.indexOf(s.status),
      labels:{labels:[...s.labels], customLabel:''}, locked:s.locked, description:s.notes, position:{x:s.x * PX, y:s.y * PX}})),
    connections:Object.values(c.links).map(l => ({solar_system_source:l.a, solar_system_target:l.b, type:WANDERER.type.indexOf(l.type), mass_status:WANDERER.mass.indexOf(l.mass),
      time_status:timeToWanderer(l, types), ship_size_type:WANDERER.size.indexOf(l.size ?? 'L'), locked:l.saveMass, wormhole_type:l.wh ?? null})),
  };
}
// Rebuilds a chain through apply(), so an import gets every check and cap a live edit gets. Rows that fail are skipped.
export function fromWanderer(json, {now = 0, data} = {}) {
  const c = empty(), w = typeof json === 'string' ? JSON.parse(json) : json, skipped = [];
  let n = 0;
  const run = op => { const r = apply(c, {...op, opId:'w' + n++, base:c.seq, epoch:c.epoch}, {by:'import', now, data}); if (r.error) skipped.push({op:op.op, error:r.error}); };
  const cut = v => typeof v === 'string' && v ? v.slice(0, CAPS.name) : null;
  for (const s of w?.systems || []) {
    const id = s.solar_system_id ?? s.id;
    run({op:'sys.add', id, x:clampP(Math.round((s.position?.x || 0) / PX)), y:clampP(Math.round((s.position?.y || 0) / PX))});
    const f = {name:cut(s.name), temp:cut(s.temporary_name), status:WANDERER.status[s.status] || 'none', labels:arr(s.labels?.labels).filter(x => typeof x === 'string' && x).slice(0, CAPS.labels).map(x => x.slice(0, CAPS.label)),
      notes:typeof s.description === 'string' ? s.description.slice(0, CAPS.notes) : '', locked:!!s.locked};
    if (typeof s.tag === 'string' && RX.tag.test(s.tag)) f.tag = s.tag;
    run({op:'sys.set', id, fields:f});
  }
  for (const l of w?.connections || []) {
    const a = l.solar_system_source, b = l.solar_system_target, r = apply(c, {op:'link.add', opId:'w' + n++, base:c.seq, epoch:c.epoch, a, b, type:WANDERER.type[l.type] || 'wormhole', second:true,
      ...(wh(l.wormhole_type) ? {wh:l.wormhole_type} : {})}, {by:'import', now, data});
    if (r.error) { skipped.push({op:'link.add', error:r.error}); continue; }
    run({op:'link.set', id:r.id, fields:{mass:WANDERER.mass[l.mass_status] || 'normal', time:timeFromWanderer(l.time_status), size:WANDERER.size[l.ship_size_type] ?? null, saveMass:!!l.locked}});
  }
  return {chain:c, skipped};
}
