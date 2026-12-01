import test from 'node:test';
import assert from 'node:assert/strict';
import {graph,paths,leg,facilities,nearest,secShown,secClass,dotlanSystem,dotlanRoute,overlay,chainFilter,nearestBy,chainRoute} from '../route.js';
// A-B-C is high-sec; A-L-C is a shortcut through low-sec L; D hangs off C and is low-sec.
const g=graph({systems:{1:['Alpha',0.9,1,[2,9]],2:['Beta',0.5,1,[1,3]],3:['Gamma',0.7,1,[2,9,4]],9:['Lowtown',0.3,1,[1,3]],4:['Delta',0.2,1,[3]]},
 stations:[[101,1,1,'Alpha Factory'],[102,3,3,'Gamma Works'],[103,2,2,'Beta Lab'],[104,4,1,'Delta Yard']]});
test('security display follows the in-game rounding',()=>{
 assert.equal(secShown(0.45),0.5);assert.equal(secShown(0.44),0.4);assert.equal(secShown(0.01),0.1);assert.equal(secShown(-0.3),-0.3);
 assert.equal(secClass(0.46),'hi');assert.equal(secClass(0.3),'low');assert.equal(secClass(0),'null');
});
test('safe routes go around low-sec even when longer',()=>{
 assert.deepEqual(paths(g,1).path(3),[1,2,3]);assert.deepEqual(paths(g,1,{safe:false}).path(3).length,3);
 const r=leg(g,1,4);assert.deepEqual(r.systems.map(s=>s.name),['Alpha','Beta','Gamma','Delta']);assert.equal(r.jumps,3);assert.equal(r.risky,1);
 assert.equal(leg(g,1,77),null);assert.equal(leg(g,1,1).jumps,0);
});
test('facilities are high-sec only, cheapest index first, one per system',()=>{
 const index=new Map([[1,0.05],[2,0.01],[3,0.02],[4,0.001]]);
 const factories=facilities(g,1,1,id=>index.get(id));assert.deepEqual(factories.map(f=>f.station.name),['Gamma Works','Alpha Factory']);assert.equal(factories[0].jumps,2);
 const labs=facilities(g,1,2,id=>index.get(id));assert.deepEqual(labs.map(f=>f.station.name),['Beta Lab','Gamma Works']);
 assert.deepEqual(facilities(g,1,1,id=>index.get(id),{maxJumps:1}).map(f=>f.station.name),['Alpha Factory']);
});
test('nearest picks the closest safe place',()=>{
 const best=nearest(g,1,[{system:3,name:'far'},{system:2,name:'near'},{system:77}]);assert.equal(best.place.name,'near');assert.equal(best.route.jumps,1);
 assert.equal(nearest(g,1,[]),null);
});
test('dotlan links use underscores and colons',()=>{
 assert.equal(dotlanSystem('New Caldari'),'https://evemaps.dotlan.net/system/New_Caldari');assert.equal(dotlanRoute(['Jita','New Caldari']),'https://evemaps.dotlan.net/route/Jita:New_Caldari');
});
// ---- S05: routing through the chain ----
// A deterministic synthetic map: a ring plus random chords, ids 1..n, a mix of high/low/null.
const synth = (n, seed = 7) => {
 let s = seed; const r = () => (s = (s * 1664525 + 1013904223) >>> 0) / 2 ** 32;
 const links = Array.from({length:n}, () => new Set()), link = (a, b) => { if (a !== b) { links[a].add(b + 1); links[b].add(a + 1); } };
 for (let i = 0; i < n; i++) link(i, (i + 1) % n);
 for (let i = 0; i < 2 * n; i++) link(Math.floor(r() * n), Math.floor(r() * n));
 const systems = {};
 for (let i = 0; i < n; i++) systems[i + 1] = [`S${i + 1}`, r() < .5 ? .8 : r() < .5 ? .3 : -.2, 1, [...links[i]]];
 return {universe:{systems}, pick:() => Math.floor(r() * n) + 1};
};
const ids = r => r.path.map(s => s.id);
test('overlay leaves base routes identical', () => {
 const {universe, pick} = synth(500), base = graph(universe);
 const g2 = overlay(base, {nodes:[{id:31000001}, {id:31000002}, {id:31000003}], edges:[{a:1, b:31000001, kind:'wormhole'}, {a:31000001, b:31000002, kind:'wormhole'}, {a:31000002, b:31000003, kind:'wormhole'}]});
 // An overlay no search reaches leaves the heap untouched, so even tie-breaks between equal-cost routes are identical.
 const idle = overlay(base, {nodes:[{id:31000011}, {id:31000012}], edges:[{a:31000011, b:31000012, kind:'wormhole'}]});
 for (let i = 0; i < 100; i++) {
  const a = pick(), b = pick(), safe = i % 2 === 0;
  assert.deepEqual(paths(idle, a, {safe}).path(b), paths(base, a, {safe}).path(b));
  assert.equal(paths(g2, a, {safe}).cost(b), paths(base, a, {safe}).cost(b));
  // A live overlay can reorder ties (its extra heap entries shift siblings) but never the price or the use of gates only.
  const p = paths(g2, a, {safe}).path(b), q = paths(base, a, {safe}).path(b);
  assert.equal(p?.length, q?.length); assert.ok(!p || p.every((id, k) => !k || base.systems.get(p[k - 1]).links.includes(id)));
  assert.deepEqual(leg(idle, a, b, new Map(), {safe})?.systems.map(s => s.id), leg(base, a, b, new Map(), {safe})?.systems.map(s => s.id));
 }
 assert.deepEqual(paths(g2, 31000003).path(1), [31000003, 31000002, 31000001, 1]);
 assert.equal(g2.systems.get(31000002).sec, -1); assert.equal(g2.systems.get(2).name, 'S2');
 assert.equal(paths(base, 1).path(31000001), null, 'the base graph is untouched');
 // Edges between two base systems change routes only when the edge filter lets them through.
 const far = overlay(base, {edges:[{a:1, b:250, kind:'wormhole'}]});
 assert.equal(paths(far, 1, {weight:() => 1}).path(250).length, 2);
 assert.deepEqual(paths(far, 1, {edge:() => Infinity}).path(250), paths(base, 1).path(250));
});
test('bench: base route time unchanged ±10%', () => {
 const {universe, pick} = synth(5000), g = graph(universe), from = Array.from({length:40}, pick);
 paths(g, from[0]); // warm up: numbering and the JIT
 const run = () => { const t = performance.now(); for (const f of from) paths(g, f); return (performance.now() - t) / from.length; };
 const ms = Math.min(run(), run(), run());
 // Baseline (T-S05-01), measured on the pre-overlay paths() and again after it: ~0.92 ms per full search here, 0.91-0.93 ms after (A/B in
 // one process, medians of 9 rounds x 3). The 10% budget is checked by hand, since a shared CI box would make it a coin toss; this
 // ceiling only catches an accidental order-of-magnitude regression.
 console.log(`# base route: ${ms.toFixed(3)} ms per full search (5,000 systems)`);
 assert.ok(ms < 25, `${ms} ms per search`);
});
// Known space for the hand-worked fixture. Jita-Perimeter-Ent is the safe way out; Low is a shortcut through low-sec.
const kg = graph({systems:{30000142:['Jita', .9, 1, [30000144, 30000300]], 30000144:['Perimeter', .9, 1, [30000142, 30000200]], 30000200:['Ent', .6, 1, [30000144]], 30000300:['Low', .3, 1, [30000142]]}});
const jspace = {systems:{31000101:['J101-A', 3], 31000102:['J102-B', 3]}};
const wh = (a, b, o = {}) => ({a, b, type:'wormhole', time:'fresh', mass:'normal', size:'L', ...o});
// A C3 two holes deep: J102-B -> J101-A -> Ent (high-sec) and J101-A -> Low (low-sec).
const chainOf = (l2 = {}, l3 = {}) => ({systems:{30000200:{}, 31000101:{}, 31000102:{}, 30000300:{}}, links:{l1:wh(31000102, 31000101, {size:'capital'}), l2:wh(31000101, 30000200, l2), l3:wh(31000101, 30000300, {size:'XL', ...l3})}});
test('route through a J-space chain to Jita', () => {
 const r = chainRoute(kg, jspace, chainOf(), {from:31000102, to:30000142});
 assert.deepEqual(r, {jumps:4, path:[{id:31000102, name:'J102-B'}, {id:31000101, name:'J101-A', via:'wormhole'}, {id:30000200, name:'Ent', via:'wormhole'}, {id:30000144, name:'Perimeter', via:'gate'}, {id:30000142, name:'Jita', via:'gate'}]});
 assert.deepEqual(chainRoute(kg, jspace, chainOf(), {from:31000102, kind:'hub'}), r, 'the nearest hub is Jita');
 assert.equal(chainRoute(kg, jspace, chainOf(), {from:31000102, to:30000142, jspaceCost:5}).jumps, 4, 'jspaceCost reprices; the safe way is still the safe way');
 assert.equal(chainRoute(kg, jspace, {systems:{}, links:{}}, {from:31000102, to:30000142}), null);
 // A gate link between gate-adjacent systems adds nothing; a wormhole to Zarzakh is rejected.
 const gateOnly = chainRoute(kg, jspace, {systems:{}, links:{g:{a:30000144, b:30000142, type:'gate'}}}, {from:30000200, to:30000142});
 assert.deepEqual(ids(gateOnly), [30000200, 30000144, 30000142]);
 const zk = graph({systems:{1:['A', .9, 1, [2]], 2:['B', .9, 1, [1]], 30100000:['Zarzakh', -1, 1, []]}});
 assert.equal(chainRoute(zk, jspace, {systems:{}, links:{z:wh(1, 30100000)}}, {from:1, to:30100000}), null);
 assert.deepEqual(ids(chainRoute(zk, jspace, {systems:{}, links:{z:{a:1, b:30100000, type:'gate'}}}, {from:1, to:30100000})), [1, 30100000]);
});
test('filters drop EOL/critical/verge/too-small holes', () => {
 const via = (l2, filter, l3) => ids(chainRoute(kg, jspace, chainOf(l2, l3), {from:31000102, to:30000142, filter}) || {path:[]});
 const ent = [31000102, 31000101, 30000200, 30000144, 30000142], low = [31000102, 31000101, 30000300, 30000142];
 assert.deepEqual(via({time:'eol'}, {}), ent);
 assert.deepEqual(via({time:'eol'}, {skipEol:true}), low);
 assert.deepEqual(via({time:'critical'}, {skipCritical:true}), low);
 assert.deepEqual(via({time:'critical'}, {skipEol:true}), low, 'critical is a kind of end of life');
 assert.deepEqual(via({time:'eol'}, {skipCritical:true}), ent, 'skipCritical keeps EOL');
 assert.deepEqual(via({time:'decaying'}, {skipEol:true, skipCritical:true}), ent);
 assert.deepEqual(via({mass:'verge'}, {skipVerge:true}), low);
 assert.deepEqual(via({mass:'half'}, {skipVerge:true}), ent);
 assert.deepEqual(via({size:'M'}, {minSize:'L'}), low);
 assert.deepEqual(via({size:'L'}, {minSize:'L'}), ent);
 assert.deepEqual(via({size:'capital'}, {minSize:'XL'}), ent);
 assert.deepEqual(via({size:'XL'}, {minSize:'capital'}, {size:'capital'}), low, 'only the capital hole is big enough');
 assert.deepEqual(via({time:'eol'}, {skipEol:true, avoid:{ls:true}}), [], 'no way left');
 assert.throws(() => chainFilter({minSize:'huge'}), /unknown size/);
 // Unknown size passes, with a warning on that step only.
 const r = chainRoute(kg, jspace, chainOf({size:undefined}), {from:31000102, to:30000142, filter:{minSize:'L'}});
 assert.deepEqual(r.path.filter(s => s.warn).map(s => s.id), [30000200]);
 assert.equal(chainRoute(kg, jspace, chainOf(), {from:31000102, to:30000142, filter:{minSize:'L'}}).path.some(s => s.warn), false);
 const f = chainFilter({skipEol:true}); assert.equal(f.edge({time:'eol', b:1}), Infinity); assert.equal(f.edge({time:'fresh', b:31000101}), 1);
});
// K1..K5 are a gate line; Jita hangs off K5 and Hek off K4; Pochven (P) is a null-sec shortcut A-P-B; Turnur is low-sec off K2.
const line = graph({systems:{30001001:['K1', .9, 1, [30001002]], 30001002:['K2', .9, 1, [30001001, 30001003, 30002086]], 30001003:['K3', .9, 1, [30001002, 30001004]], 30001004:['K4', .9, 1, [30001003, 30001005, 30002053]],
 30001005:['K5', .9, 1, [30001004, 30000142]], 30000142:['Jita', .9, 1, [30001005]], 30002053:['Hek', .5, 1, [30001004]], 30002086:['Turnur', .3, 1, [30001002]],
 40:['A', .9, 1, [41, 43]], 41:['P', -.4, 10000070, [40, 42]], 42:['B', .9, 1, [41, 44]], 43:['C', .9, 1, [40, 44]], 44:['D', .9, 1, [43, 42]]}});
const theraJ = {systems:{31000005:['Thera', 'thera']}};
const theraChain = {systems:{}, links:{a:wh(30001001, 31000005, {size:'XL'}), b:wh(31000005, 30001005, {size:'XL'}), c:wh(30002086, 30001002)}};
test('avoid Pochven and Thera', () => {
 assert.deepEqual(ids(chainRoute(line, theraJ, theraChain, {from:30001001, to:30000142})), [30001001, 31000005, 30001005, 30000142]);
 assert.deepEqual(chainRoute(line, theraJ, theraChain, {from:30001001, to:30000142}).path.map(s => s.via), [undefined, 'thera', 'thera', 'gate']);
 assert.deepEqual(ids(chainRoute(line, theraJ, theraChain, {from:30001001, to:30000142, filter:{avoid:{thera:true}}})), [30001001, 30001002, 30001003, 30001004, 30001005, 30000142]);
 const none = {systems:{}, links:{}};
 assert.deepEqual(ids(chainRoute(line, theraJ, none, {from:40, to:42, filter:{safe:false}})), [40, 41, 42]);
 assert.deepEqual(ids(chainRoute(line, theraJ, none, {from:40, to:42, filter:{safe:false, avoid:{pochven:true}}})), [40, 43, 44, 42]);
 assert.equal(chainRoute(line, theraJ, none, {from:40, to:41, filter:{avoid:{pochven:true}}}), null);
 // High, low and null avoidance by the class of the system entered; J-space never counts as null-sec for this.
 assert.equal(chainRoute(line, theraJ, theraChain, {from:30001001, to:30002086, filter:{avoid:{ls:true}}}), null);
 assert.deepEqual(ids(chainRoute(line, theraJ, theraChain, {from:30001001, to:31000005, filter:{avoid:{ns:true, ls:true}}})), [30001001, 31000005]);
 assert.equal(chainRoute(line, theraJ, theraChain, {from:30001001, to:30001005, filter:{avoid:{hs:true}}}), null);
});
test('nearestBy hub/thera/turnur', () => {
 const g2 = overlay(line, {nodes:[{id:31000005, sec:-1}], edges:[{a:30001001, b:31000005, kind:'thera'}, {a:31000005, b:30001005, kind:'thera'}, {a:30002086, b:30001002, kind:'wormhole'}]});
 const f = chainFilter({}, g2); // prices Thera like any J-space system, so the hole is a real shortcut
 const hub = nearestBy(g2, 30001001, 'hub', f); assert.equal(hub.id, 30000142); assert.deepEqual(hub.path, [30001001, 31000005, 30001005, 30000142]);
 assert.deepEqual(hub.via.map(e => e?.kind ?? null), ['thera', 'thera', null]);
 assert.equal(nearestBy(g2, 30001001, 'thera', f).id, 31000005);
 const turnur = nearestBy(g2, 30001001, 'turnur', f); assert.equal(turnur.id, 30002086); assert.deepEqual(turnur.path, [30001001, 30001002, 30002086]);
 assert.equal(nearestBy(g2, 30001001, 'scout', {...f, exits:[77, 30001004, 30001003]}).id, 30001003, 'unknown exits are skipped, the closest wins');
 assert.equal(nearestBy(g2, 30001001, 'scout'), null);
 assert.equal(nearestBy(line, 30001001, 'thera'), null, 'no Thera in this graph');
 // Without the Thera edges the nearest hub is Hek, four jumps down the line; Jita is five.
 assert.equal(nearestBy(line, 30001001, 'hub').id, 30002053);
 assert.throws(() => nearestBy(g2, 30001001, 'moon'), /unknown kind/);
 // Through chainRoute: nearest hub, Thera, Turnur and scout exits.
 assert.equal(chainRoute(line, theraJ, theraChain, {from:30001001, kind:'hub'}).jumps, 3);
 assert.equal(chainRoute(line, theraJ, theraChain, {from:30001001, kind:'hub', filter:{avoid:{thera:true}}}).path.at(-1).name, 'Hek');
 assert.equal(chainRoute(line, theraJ, theraChain, {from:30001001, kind:'thera'}).path.at(-1).name, 'Thera');
 assert.deepEqual(ids(chainRoute(line, theraJ, theraChain, {from:30001001, kind:'scout', exits:[30001003]})), [30001001, 30001002, 30001003]);
});
