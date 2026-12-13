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
import * as dogma from '../../dogma.js';
import * as fitstats from '../../fitstats.js';
import * as jobs from '../../jobs.js';
import * as orderRules from '../../orders.js';
import * as planets from '../../colonies.js';
import * as planExplore from './plan/explore.js';
import * as planHaul from './plan/haul.js';
import * as planMine from './plan/mine.js';
import * as planBuild from './plan/build.js';
import * as planTrade from './plan/trade.js';
import * as planSell from './plan/sell.js';
import * as planMap from './plan/map.js';
import * as planCrew from './plan/crew.js';
import * as planNextUp from './plan/nextup.js';
import * as journal from './journal.js';
import {pilotTitle, pilotRoles} from '../../model.js';

// The gate map is about 1 MB: it is loaded once with universe.load and kept, with its graph.
let universe = null, g = null, meta = null, orders = null, rawRegions = [];
const need = () => { if (!g) throw new Error('Load the universe first (universe.load).'); return g; };
const systemOut = s => s && {id:s.id, name:s.name, sec:s.sec, region:s.region};
// Region 0's merged data (MarketData.metaData: traffic, risk, activity, skill ids, ores…): loaded with market.meta, kept.
const needMeta = () => { if (!meta) throw new Error('Load the market meta first (market.meta).'); return meta; };
// What the Plan screens' adapters (android/js/plan/*.js) get: the engine-held map and meta.
// The scanned regions' order book (market.js book): loaded with market.book once per market update, kept.
const needBook = () => { if (!orders) throw new Error('Load the order book first (market.book).'); return orders; };
const ctx = {graph:need, meta:needMeta, book:needBook, regions:() => rawRegions};
// The fitting simulator's static data (dogma.js pack): the app sends the ESI objects it read, which add to what is held,
// so a second fit only sends the types the first did not need.
const rawPack = {types:{}, effects:{}, attributes:{}};
let packed = null;
const needPack = () => { if (!packed) throw new Error('Load the dogma pack first (fitting.load).'); return packed; };

const api = {
  'universe.load': ({universe:u}) => { universe = u; g = route.graph(u); return {systems:g.systems.size, version:u?.version ?? null}; },
  'universe.loaded': () => ({loaded:Boolean(g), systems:g ? g.systems.size : 0}),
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
  'fit.eft': ({ship, title, items, names = {}, charges = [], offline = []}) => { const c = new Set(charges); return fit.eft({ship, title, items, offline, nameOf:id => names[id] ?? `#${id}`, catOf:id => c.has(id) ? 'Charge' : null}); },
  // Every pilot's industry jobs in one list (ready first), with slot use: pilots are [{name, jobs, skills}], skills as ESI sends them.
  // The fitting simulator. load merges {types, effects, attributes} (ESI objects); a fit is {ship, modules:[{type, slot,
  // state, charge}], drones:[{type, qty, active}], implants, skills}; stats answers fitstats.stats' JSON.
  'fitting.load': ({pack = {}}) => { for (const k of Object.keys(rawPack)) Object.assign(rawPack[k], pack[k] || {}); packed = dogma.pack(rawPack); return {types:packed.types.size, effects:packed.effects.size, attributes:packed.attributes.size}; },
  'fitting.has': ({types = []}) => types.filter(id => !rawPack.types[id]),
  'fitting.stats': ({fit, profile}) => fitstats.fitStats(needPack(), fit, profile ? {profile} : undefined),
  'fitting.parseEft': ({text}) => { const parsed = fit.parseEft(text); return parsed && {...parsed, names:fit.eftNames(parsed)}; },
  'fitting.fromEft': ({parsed, ids = {}}) => fitstats.fitFromEft(needPack(), parsed, ids),
  // What the module picker needs to place a type: its rack and the state it starts in (null when it is not a module).
  'fitting.place': ({types = []}) => Object.fromEntries(types.map(id => [id, dogma.slotOf(needPack(), id) && {slot:dogma.slotOf(needPack(), id), state:dogma.defaultState(needPack(), id), canOverload:dogma.canOverload(needPack(), id)}])),
  // Whether a module takes a charge (dogma.canLoad), so a swap drops the loaded charge the new module cannot hold.
  'fitting.canLoad': ({module, charge}) => dogma.canLoad(needPack(), module, charge),
  'jobs.wing': ({pilots = [], now = Date.now()}) => jobs.wingJobs(pilots.map(p => ({name:p.name, jobs:p.jobs || [], levels:p.skills?.skills ? industry.skillLevels(p.skills, industry.SLOT_SKILLS) : null})), now),
  // Plan › Planets: the web's colonies.js over the planets the Worker keeps (operations.planets.value.planets, or a
  // wingmate's planets at consent level 3). volumes maps a stored type id to m³ per unit; storage fill needs them all.
  // The pilot's title as the website shows it ("Veteran Industrialist"): model.js pilotTitle, with the skill groups the app
  // fetched from ESI (category 16) as [{name, types}]. roles are the SP per role, strongest first, with each one's share.
  'pilot.title': ({skills = null, groups = []}) => {
    const byType = new Map(); for (const gr of groups || []) for (const t of gr.types || []) byType.set(t, gr.name);
    const groupOf = id => byType.get(id);
    // As ui/state.js summary(): no title until the skills and the groups are known, so the badge never reads "Rookie" first.
    const ready = Boolean(skills?.skills && byType.size);
    return {title:ready ? pilotTitle(skills, groupOf) : null, roles:ready ? pilotRoles(skills, groupOf) : []};
  },
  'planets.colonies': ({planets:list = [], now = Date.now(), volumes = {}}) => planets.colonies(list, now, id => volumes[id]),
  ...planExplore.api(ctx),
  ...planHaul.api(ctx),
  ...planMine.api(ctx),
  ...planBuild.api(ctx),
  ...planTrade.api(ctx),
  ...planSell.api(ctx),
  ...planMap.api(ctx),
  ...planCrew.api(ctx),
  // Next up (the Bridge's list of what to do now), android/js/plan/nextup.js.
  ...planNextUp.api(ctx),
  // The Logbook (journal entries and their sync), android/js/journal.js.
  ...journal.api(),
};

// Every planner module stays reachable for the Plan agent's adapters, and keeps esbuild from dropping it.
const modules = {route, exploration, industry, mining, market, hauling, sell, fit, jobs, orders:orderRules, planets, dogma, fitstats};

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
