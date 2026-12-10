// The Android Crew map (android/js/plan/crew.js) must score the wing exactly as the website's Crew map does: the same
// pilots crewInput builds (ui/screens/bridge.js), the same live picks, capabilities and group plan, and the Goals summary.
// Its Kotlin test replays the calls saved in plan-fixture.json, so that file must be what the bundle answers now.
import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {CREW, COMMON, FIOFKA, DECXUS, FIXTURE, crewCalls, market} from '../scripts/android-plan-fixture.mjs';
import {api} from '../android/js/plan/crew.js';
import {graph} from '../route.js';
import {book} from '../market.js';
import {levelOf, assetHoldings, pilotTitle, pilotRoles, wingWorth, milestones} from '../model.js';
import {opportunities} from '../opportunities.js';
import {capabilities, groupPlan} from '../capabilities.js';
import {nextUp} from '../nextup.js';

const m = market(), g = graph(m.universe), b = book(m.regions);
const missing = what => () => { throw new Error(`Load ${what} first`); };
const adapter = load => api({graph:() => g, meta:load === 'market' ? () => m.meta : missing('meta'), book:load === 'market' ? () => b : missing('book')})['crew.plan'];
const json = x => JSON.parse(JSON.stringify(x));
const calls = crewCalls();

// The website's path to the same numbers: each pilot as ui/state.js summary(p) sees them (wallet and assets only when
// shared, assets valued through assetHoldings), crewInput's pilots, the Bridge's live picks for the flying pilot, then
// capabilities, groupPlan and the Goals summary.
function web(args, load) {
  const names = {...args.names}, ps = [...args.pilots].sort((x, y) => (y.name === args.me) - (x.name === args.me));
  for (const p of ps) if (p.ship && p.shipName && !names[p.ship]) names[p.ship] = p.shipName;
  const name = id => names[id] || `#${id}`, byType = new Map(args.groups.flatMap(gr => gr.types.map(t => [t, gr.name]))), groupOf = id => byType.get(id);
  const sums = ps.map(p => {
    const ops = p.sharing === false ? {} : {wallet:p.wallet, assets:{types:p.holdings.map(h => [h.type, h.quantity])}, ship:p.ship, location:p.location};
    const holdings = ops.assets ? assetHoldings(ops.assets, new Map(p.holdings.map(h => [h.type, h.value / h.quantity]))) : null;
    const wallet = Number.isFinite(ops.wallet) ? ops.wallet : undefined, known = wallet !== undefined || holdings;
    return {p, ops, skills:p.skills, sp:p.skills?.total_sp, wallet, holdings, worth:known ? (wallet || 0) + (holdings?.total || 0) : undefined, title:p.skills?.skills ? pilotTitle(p.skills, groupOf) : null};
  });
  const pilots = sums.map(({p, ops, skills, wallet, holdings}) => {
    const rows = holdings ? holdings.rows.map(r => ({type:r.type, name:name(r.type), qty:r.quantity, value:r.value, cat:args.categories[r.type] || 'Other'})) : null;
    const ships = [...new Set([...(rows || []).filter(h => h.cat === 'Ship').map(h => h.type), ...(ops.ship ? [ops.ship] : [])])];
    return {key:p.name.toLowerCase(), name:p.name, id:p.id, known:Boolean(skills?.skills), level:id => levelOf(skills, id), ships, shipName:name, holdings:rows, wallet:wallet ?? null, queue:p.queue || []};
  });
  const me = sums[0];
  const o = load === 'market' ? opportunities({graph:g, meta:m.meta, book:b, name, adjusted:new Map(Object.entries(args.adjusted).map(([k, v]) => [Number(k), v])),
    costIndices:new Map(Object.entries(args.costIndices).map(([k, v]) => [Number(k), v])), pilot:{skills:me.skills, wallet:me.wallet, location:me.ops.location, ship:me.ops.ship}}) : {};
  const caps = capabilities({pilots, opportunities:o});
  const worth = wingWorth(sums.map(x => ({name:x.p.name, title:x.title, worth:x.worth, sp:x.sp, holdings:x.holdings?.rows})), type => args.categories[type]);
  const ms = milestones({pilots:sums.map(x => ({name:x.p.name, sp:x.sp, fives:(x.skills?.skills || []).filter(s => s.trained_skill_level === 5).map(s => s.skill_id)})),
    skillName:id => args.skillNames[id] || name(id), worth:worth.total, goals:args.goals});
  return {o, caps, plan:groupPlan(caps, pilots, o), worth, ms, titles:sums.map(x => x.title), roles:sums.map(x => pilotRoles(x.skills, groupOf))};
}

test('the Crew map calls in plan-fixture.json are what the bundle answers', async () => {
  const saved = JSON.parse(await readFile(FIXTURE, 'utf8'));
  assert.deepEqual(saved.crew, calls, 'run node scripts/android-plan-fixture.mjs and commit the result');
});

for (const [[label, load, args], call] of CREW.map((c, i) => [c, calls[i]])) test(`crew.plan matches the website: ${label}`, () => {
  const got = adapter(load)(structuredClone(args)), w = web(args, load);
  assert.deepEqual(json(got), call.expected, 'the source adapter and the bundle agree');
  // Readiness: the order, scores, words, parts and every contributor, as capabilities() gives them.
  assert.deepEqual(got.activities.map(a => [a.key, a.score, a.word, a.confidence]), w.caps.map(c => [c.activity, c.score, c.word, c.confidence]));
  for (const [i, a] of got.activities.entries()) {
    const c = w.caps[i];
    assert.deepEqual(Object.fromEntries(a.parts.map(p => [p.key, p.value])), Object.fromEntries(Object.entries(c.parts).filter(([, v]) => v !== null)));
    assert.deepEqual(a.brings.map(x => [x.pilot, x.kind, x.text]), c.contributors.map(x => [x.pilot, x.kind, x.label]));
    assert.deepEqual([a.stronger.kind, a.stronger.pilot, a.stronger.label, a.stronger.why], [c.next.kind, c.next.pilot, c.next.label, c.next.why]);
    const now = a.parts.find(p => p.key === 'opportunity');
    if (now) assert.equal(now.note, w.o[a.key]?.label || 'Nothing live found nearby');
  }
  assert.deepEqual(got.tonight.map(t => [t.key, t.score]), w.caps.slice(0, 3).map(c => [c.activity, c.score]));
  // Tonight's plan, the wing's worth and milestones, and each pilot's title and roles.
  assert.deepEqual({sentence:got.plan.sentence, roles:got.plan.roles, assign:got.plan.assign}, json(w.plan));
  assert.deepEqual(json({...got.worth, groups:got.worth.groups.map(gr => ({...gr, rows:gr.rows.map(({plan, ...r}) => r)}))}), json(w.worth));
  assert.deepEqual(got.milestones, json(w.ms));
  assert.deepEqual(got.pilots.map(p => p.title), w.titles);
  assert.deepEqual(json(got.pilots.map(p => p.roles)), json(w.roles));
  assert.equal(got.live, Object.values(w.o).some(v => v && typeof v === 'object'));
  // Next up's inputs are the Bridge's: the same picks, and each activity's score and next step.
  assert.deepEqual(got.nextUp.opportunities, json(w.o));
  assert.deepEqual(got.nextUp.caps, json(w.caps.map(c => ({activity:c.activity, label:c.label, score:c.score, next:{kind:c.next.kind, pilot:c.next.pilot, label:c.next.label, why:c.next.why}}))));
  // …and enough of each: Next up reads the same rows from the kept fields as from capabilities()' full rows.
  for (const p of got.pilots) {
    const at = {me:p.key, name:p.name, now:Date.parse('2026-12-10T12:00:00Z')};
    assert.deepEqual(nextUp({...at, opportunities:got.nextUp.opportunities, caps:got.nextUp.caps}), json(nextUp({...at, opportunities:w.o, caps:w.caps})));
  }
});

test('the cases show what each one is for', () => {
  const [both, quiet, offline, solo] = calls.map(c => c.expected);
  assert.ok(both.live && both.start === 'Perimeter', 'live picks from where Fiofka is');
  assert.equal(both.pilots[0].name, 'Fiofka', 'the flying pilot comes first, whatever the order sent');
  assert.equal(both.plan.sentence, 'Decxus hauls the ore to market, while Fiofka mines Veldspar at Perimeter.');
  assert.ok(both.activities.every(a => a.tier === ''), 'every activity in one tier: the word is dropped');
  assert.equal(quiet.partial, 'Based on Fiofka’s sheet only. Decxus’s ships and assets aren’t shared yet.');
  assert.deepEqual(quiet.worth.missing, ['Decxus']);
  assert.equal(quiet.activities.find(a => a.key === 'hauling').brings[0].text, 'Decxus can fly a T1 industrial', 'his Tayra is not shared');
  assert.ok(!offline.live && offline.start === null && offline.activities.every(a => a.parts.every(p => p.key !== 'opportunity')));
  assert.equal(solo.plan.sentence, 'Fiofka mines Veldspar at Perimeter.');
  assert.equal(solo.activities.at(-1).why, 'Nobody’s set up for hauling yet. The quickest start: Fiofka trains Caldari Industrial I.');
});

test('the site\'s tabs become the app\'s screens', () => {
  const got = calls[0].expected, by = Object.fromEntries(got.activities.map(a => [a.key, a]));
  const at = d => d && `${d.destination}/${d.key}${d.arg ? `?${d.arg}` : ''}`;
  assert.deepEqual(Object.fromEntries(Object.entries(by).map(([k, a]) => [k, at(a.plan)])),
    {mining:'Plan/mining', industry:'Plan/industry', hauling:'Plan/haul', trade:'Plan/trade', combat:'Fly/skills', exploration:'Plan/explore'});
  assert.equal(at(by.mining.stronger.plan), 'Fly/skills');
  assert.equal(by.mining.stronger.button, 'Open training');
  assert.equal(by.combat.stronger.button, null, 'training is combat\'s own screen');
  assert.equal(at(got.plan.session), 'Plan/mining', 'Fiofka is the miner tonight');
  assert.equal(at(got.worth.groups[0].rows[0].plan), 'Fly/items?605');
  // Every mining skill trained but no barge on hand: the next step is a hull, and Mine opens on it.
  const level = (id, l) => ({skill_id:id, active_skill_level:l, trained_skill_level:l, skillpoints_in_skill:1});
  const miner = {...FIOFKA, ship:null, holdings:[], skills:{total_sp:1e6, skills:[level(3386, 4), level(3410, 3), level(32918, 1), level(17940, 1), level(3385, 3)]}};
  const mining = adapter('universe')({...COMMON, pilots:[miner]}).activities.find(a => a.key === 'mining');
  assert.equal(mining.stronger.kind, 'ship');
  assert.equal(at(mining.stronger.plan), 'Plan/mining?ship=17480');
  assert.equal(at(mining.plan), 'Plan/mining?ship=17480');
  assert.equal(mining.stronger.button, null);
});

test('without a map, meta or order book the wing is still scored, with no live picks', () => {
  const none = api({graph:missing('the universe'), meta:missing('meta'), book:missing('book')})['crew.plan'];
  const got = none({...COMMON, pilots:[FIOFKA]});
  assert.equal(got.live, false);
  assert.equal(got.activities.length, 6);
  assert.deepEqual(json(got), json(adapter('universe')({...COMMON, pilots:[FIOFKA]})));
  assert.deepEqual(json(none({pilots:[]})), {ready:false, live:false, start:null, partial:null, activities:[], tonight:[], plan:null,
    worth:{total:0, sp:0, missing:[], groups:[], pilots:[]}, pilots:[], milestones:[], nextUp:{opportunities:{}, caps:[]}});
});

test('no cost indices yet: no live picks, as the site waits for them before pricing', () => {
  const run = adapter('market'), args = {...COMMON, me:'Fiofka', pilots:[FIOFKA, DECXUS]};
  for (const costIndices of [undefined, null, {}]) {
    const got = run({...args, costIndices});
    assert.equal(got.live, false, `costIndices ${JSON.stringify(costIndices)}`);
    assert.equal(got.start, null);
    assert.ok(got.activities.every(a => a.parts.every(p => p.key !== 'opportunity')));
    assert.deepEqual(json(got), json(adapter('universe')(args)), 'the same as with no market at all');
  }
  assert.ok(run(args).live, 'with the indices the picks are back');
});

test('`me` naming none of the pilots gives no live picks, as the site\'s mine() is null', () => {
  const run = adapter('market'), got = run({...COMMON, me:'Nobody', pilots:[FIOFKA, DECXUS]});
  assert.equal(got.live, false);
  assert.equal(got.start, null);
  assert.deepEqual(got.pilots.map(p => p.name), ['Fiofka', 'Decxus'], 'the list keeps its order');
  assert.ok(run({...COMMON, pilots:[FIOFKA, DECXUS]}).live, 'without `me` the first pilot flies');
});

test('null inputs count as missing', () => {
  const run = adapter('market'), base = {...COMMON, me:'Fiofka', pilots:[FIOFKA, DECXUS]};
  for (const k of ['names', 'categories', 'groups', 'skillNames', 'adjusted', 'costIndices', 'goals', 'pilots', 'me']) {
    const {[k]:_, ...rest} = base;
    assert.deepEqual(json(run({...base, [k]:null})), json(run(rest)), `${k}: null`);
  }
  assert.deepEqual(json(run({pilots:null, names:null, groups:null})), json(run({})));
  assert.equal(run({})['ready'], false);
  // No skill groups: no titles or roles, as on the site before loadSkillGroups().
  const bare = run({...base, groups:null});
  assert.deepEqual(bare.pilots.map(p => [p.title, p.roles]), [[null, null], [null, null]]);
});

test('names fall back like the site\'s name(): the app\'s names, then the hulls flown, then #id', () => {
  // Fiofka's most valuable holding is a hull the app sent no name or category for; Decxus flies one and names it.
  const hull = 999001, run = adapter('universe');
  const fiofka = {...FIOFKA, holdings:[{type:hull, quantity:1, value:9e7}, ...FIOFKA.holdings]};
  const trade = got => got.activities.find(a => a.key === 'trade').brings.find(b => b.kind === 'material' && b.pilot === 'fiofka').text;
  assert.equal(trade(run({...COMMON, me:'Fiofka', pilots:[fiofka, {...DECXUS, ship:hull, shipName:'Gnosis'}]})), 'Fiofka has 1 Gnosis');
  assert.equal(trade(run({...COMMON, me:'Fiofka', pilots:[fiofka, DECXUS]})), `Fiofka has 1 #${hull}`);
  assert.equal(trade(run({...COMMON, me:'Fiofka', names:{...COMMON.names, [hull]:'Gnosis (named)'}, pilots:[fiofka, {...DECXUS, ship:hull, shipName:'Gnosis'}]})), 'Fiofka has 1 Gnosis (named)');
});
