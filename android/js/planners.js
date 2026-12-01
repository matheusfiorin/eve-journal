// The web's planners for the Android app: one script (bundled by scripts/bundle-android.mjs into
// android/app/src/main/assets/planners.js) that QuickJS evaluates once. Kotlin calls
// EchelonPlanners.call(name, args) with plain JSON-shaped values and gets a JSON string back; everything that is
// not JSON (the graph's Maps, typed arrays) stays inside the engine.
//
// To expose another planner function, add an entry to `api` that turns JSON arguments into the module's inputs and
// its result back into JSON, then run `npm run bundle:android`. The modules themselves are not changed.
import * as route from '../../route.js';
import * as exploration from '../../exploration.js';
import * as industry from '../../industry.js';
import * as mining from '../../mining.js';
import * as market from '../../market.js';
import * as hauling from '../../hauling.js';
import * as sell from '../../sell.js';
import * as fit from '../../fit.js';
import * as jobs from '../../jobs.js';
import * as orderRules from '../../orders.js';
import * as chainCore from '../../chain.js';
import * as sigsCore from '../../sigs.js';
import * as planExplore from './plan/explore.js';
import * as planHaul from './plan/haul.js';
import * as planMine from './plan/mine.js';
import * as planBuild from './plan/build.js';
import * as planTrade from './plan/trade.js';
import * as planSell from './plan/sell.js';

// The gate map is about 1 MB: it is loaded once with universe.load and kept, with its graph.
let universe = null, g = null, meta = null, orders = null, rawRegions = [], jspace = null, names = null;
const need = () => { if (!g) throw new Error('Load the universe first (universe.load).'); return g; };
const systemOut = s => s && {id:s.id, name:s.name, sec:s.sec, region:s.region};
// Region 0's merged data (MarketData.metaData: traffic, risk, activity, skill ids, ores…): loaded with market.meta, kept.
const needMeta = () => { if (!meta) throw new Error('Load the market meta first (market.meta).'); return meta; };
// What the Plan screens' adapters (android/js/plan/*.js) get: the engine-held map and meta.
// The scanned regions' order book (market.js book): loaded with market.book once per market update, kept.
const needBook = () => { if (!orders) throw new Error('Load the order book first (market.book).'); return orders; };

// The chain (S06, D-02, D-26): the engine holds one chain, `cur`, which is what the pilot sees. While the pilot has ops the room
// has not echoed yet (`pend`), `srv` is the room-confirmed copy: a foreign op or a rejection rebuilds `cur` as srv plus pend, which
// is D-22's rebase. With nothing pending srv is dropped and every remote op is applied once, to `cur` alone.
let cur = null, srv = null, pend = [];
const needChain = () => cur || (cur = chainCore.empty());
const chainData = () => ({isJ:chainCore.isJ, adjacent:g ? (a, b) => (g.systems.get(a)?.links || []).includes(b) : undefined, types:jspace?.types || {}, maxLifetimeH:jspace?.maxLifetimeH});
const chainOpts = now => ({now:now ?? Date.now(), types:jspace?.types || {}, maxLifetimeH:jspace?.maxLifetimeH, data:chainData()});
const clone = c => chainCore.fromSnapshot(chainCore.snapshot(c));
// Tries one of this pilot's ops on `cur`. Never bumps the chain's seq: seq is the room's. Returns {delta} or {error} or {dropped}.
const tryLocal = (op, o, by) => {
  const c = needChain(), error = chainCore.validate(op);
  if (error) return {error};
  if (op.epoch !== c.epoch) return {dropped:op.epoch < c.epoch ? 'old epoch' : 'unknown chain epoch'};
  if (c.ops.includes(op.opId)) return {dropped:'duplicate'};
  const confirmed = srv || clone(c); // taken before the op lands, so it is the room's state
  const delta = chainCore.applyView(c, [{...op, seq:c.seq, by, at:o.now}], o);
  if (delta.errors) return {error:delta.errors[0].error}; // a failed apply leaves the chain untouched
  srv = confirmed; pend.push(op);
  return {delta};
};
const chainNames = () => names || (names = [...Object.entries(universe?.systems || {}), ...Object.entries(jspace?.systems || {})]);
const ctx = {graph:need, meta:needMeta, book:needBook, regions:() => rawRegions};

const api = {
  'universe.load': ({universe:u}) => { universe = u; g = route.graph(u); names = null; return {systems:g.systems.size, version:u?.version ?? null}; },
  'universe.loaded': () => ({loaded:Boolean(g), systems:g ? g.systems.size : 0}),
  // The J-space document (S01) is separate from the gate map: it is held as is, and nothing here needs the universe first.
  'jspace.load': ({jspace:j}) => { jspace = j || null; names = null; return {systems:j ? Object.keys(j.systems || {}).length : 0, types:j ? Object.keys(j.types || {}).length : 0, version:j?.version ?? null}; },
  'jspace.loaded': () => ({loaded:Boolean(jspace), version:jspace?.version ?? null}),
  // Region 0's data for the Plan screens; `stamp` lets the app skip a reload when nothing changed.
  'market.meta': ({meta:m, stamp = null}) => { meta = m || {}; meta.__stamp = stamp; return {stamp}; },
  'market.book': ({regions = [], stamp = null}) => { rawRegions = regions; orders = market.book(regions); orders.__stamp = stamp; return {items:orders.items.size, stations:orders.stations.size}; },
  'market.metaStamp': () => meta ? meta.__stamp ?? null : null,
  // A jump list from one system to another; safe avoids low/null-sec where it can (route.paths' default).
  'route.path': ({from, to, safe = true}) => route.paths(need(), from, {safe}).path(to),
  // One leg with its systems and the count of risky (non high-sec) systems, as the web's route lists show it.
  'route.leg': ({from, to, safe = true}) => { const l = route.leg(need(), from, to, new Map(), {safe}); return l && {jumps:l.jumps, risky:l.risky, systems:l.systems.map(systemOut)}; },
  // Jumps from one system to every system within max (whatever the security), as {systemId: jumps}.
  'route.within': ({from, max = 5}) => { const d = route.hops(need(), from, max), ids = [...route.systemIndex(need()).keys()], out = {}; ids.forEach((id, i) => { if (d[i] >= 0) out[id] = d[i]; }); return out; },
  'route.secShown': ({sec}) => route.secShown(sec),
  // The Fly feature. A fit's rows are [type_id, location_flag, quantity]; `charges` lists the type ids whose category is
  // Charge (the app looks them up), and `names` maps type id to name for the EFT text.
  'fit.groups': ({items, charges = []}) => { const c = new Set(charges), catOf = id => c.has(id) ? 'Charge' : null; return {groups:fit.fitGroups(items, catOf), counts:fit.fitCounts(items, catOf), slots:fit.SLOTS}; },
  'fit.eft': ({ship, title, items, names = {}, charges = []}) => { const c = new Set(charges); return fit.eft({ship, title, items, nameOf:id => names[id] ?? `#${id}`, catOf:id => c.has(id) ? 'Charge' : null}); },
  // Every pilot's industry jobs in one list (ready first), with slot use: pilots are [{name, jobs, skills}], skills as ESI sends them.
  'jobs.wing': ({pilots = [], now = Date.now()}) => jobs.wingJobs(pilots.map(p => ({name:p.name, jobs:p.jobs || [], levels:p.skills?.skills ? industry.skillLevels(p.skills, industry.SLOT_SKILLS) : null})), now),
  // ---- the chain (S06) ----
  // snapshot: the room's chain.state (an object or its JSON text). `pending` are this pilot's unechoed ops, re-applied on top
  // (rebase); the ones that no longer apply come back in `dropped`. Call chain.view afterwards for the full render form.
  'chain.load': ({snapshot, pending = [], now, by = null}) => {
    cur = chainCore.fromSnapshot(snapshot); srv = null; pend = [];
    const o = chainOpts(now), dropped = [];
    for (const op of pending) { const r = tryLocal(op, o, by); if (r.error || r.dropped) dropped.push({opId:op.opId, error:r.error ?? r.dropped}); }
    return {seq:(srv || cur).seq, epoch:cur.epoch, systems:Object.keys(cur.systems).length, links:Object.keys(cur.links).length, dropped};
  },
  'chain.view': ({now} = {}) => chainCore.view(needChain(), chainOpts(now)),
  'chain.snapshot': () => chainCore.snapshot(srv || needChain()),
  'chain.clear': () => { cur = srv = null; pend = []; return true; },
  // The room's ops ({seq, by, at, ...op}) and the opIds it rejected: returns D-26's delta, or {reset:true, ...} when `cur` was rebuilt.
  'chain.apply': ({ops = [], rejected = [], now} = {}) => {
    const o = chainOpts(now);
    if (!pend.length) return chainCore.applyView(needChain(), ops, o);
    const delta = chainCore.applyView(srv, ops, o), seen = new Set(ops.map(x => x.opId)), no = new Set(rejected), mine = new Set(pend.map(p => p.opId));
    const keep = pend.filter(p => !seen.has(p.opId) && !no.has(p.opId));
    if (!ops.some(x => !mine.has(x.opId)) && !rejected.some(id => mine.has(id))) { // only echoes of this pilot's own ops: cur already has them
      pend = keep; cur.seq = Math.max(cur.seq, srv.seq); if (!pend.length) srv = null;
      return {seq:delta.seq, epoch:delta.epoch, changed:{systems:[], links:[], sigs:[]}, removed:{systems:[], links:[], sigs:[]}};
    }
    cur = clone(srv); pend = [];
    const dropped = [];
    for (const op of keep) { const r = tryLocal(op, o, op.by ?? null); if (r.error || r.dropped) dropped.push({opId:op.opId, error:r.error ?? r.dropped}); }
    if (!pend.length) srv = null;
    return {reset:true, seq:(srv || cur).seq, epoch:cur.epoch, dropped, ...(delta.errors ? {errors:delta.errors} : {})};
  },
  // This pilot's own op, applied at once (optimistic). `op` has opId, op, epoch, base and its fields; Kotlin fills epoch/base from the view.
  'chain.local': ({op, now, by = null}) => tryLocal(op, chainOpts(now), by),
  // Pending ops replaced by a newer one (coalesced moves): forgotten, `cur` keeps the newer op's effect.
  'chain.drop': ({opIds = []}) => { const s = new Set(opIds); pend = pend.filter(p => !s.has(p.opId)); if (!pend.length) srv = null; return pend.length; },
  'chain.pending': () => pend.map(p => p.opId),
  'chain.infer': ({prev, next, ctx = {}}) => chainCore.infer(prev, next, {adjacent:g ? (a, b) => (g.systems.get(a)?.links || []).includes(b) : undefined, onChain:id => Boolean(needChain().systems[id]), ...ctx}),
  'chain.layout': ({root, pinned = []} = {}) => chainCore.layout(needChain(), {root, pinned}),
  'chain.search': ({query, limit = 20}) => chainCore.search(chainNames(), query, limit),
  // Over the engine-held gate map, J-space document and chain (S05): the route.chainRoute result as is.
  'chain.route': ({from, to, kind, exits, filter = {}, jspaceCost = 1}) => route.chainRoute(need(), jspace, needChain(), {from, to, kind, exits, filter, jspaceCost}),
  'sigs.parse': ({text, kinds}) => sigsCore.parse(text, {kinds}),
  'sigs.merge': ({existing = [], rows = [], removeMissing = true}) => sigsCore.merge(existing, rows, {removeMissing}),
  'sigs.bookmark': ({template, ctx = {}}) => sigsCore.bookmark(template, ctx),
  ...planExplore.api(ctx),
  ...planHaul.api(ctx),
  ...planMine.api(ctx),
  ...planBuild.api(ctx),
  ...planTrade.api(ctx),
  ...planSell.api(ctx),
};

// Every planner module stays reachable for the Plan agent's adapters, and keeps esbuild from dropping it.
const modules = {route, exploration, industry, mining, market, hauling, sell, fit, jobs, orders:orderRules};

globalThis.EchelonPlanners = {
  version: 1,
  names: () => JSON.stringify(Object.keys(api)),
  modules: () => JSON.stringify(Object.fromEntries(Object.entries(modules).map(([k, m]) => [k, Object.keys(m).sort()]))),
  call(name, args) {
    const fn = api[name];
    if (!fn) throw new Error(`Unknown planner call ${name}`);
    return JSON.stringify(fn(args ?? {}) ?? null);
  },
};
