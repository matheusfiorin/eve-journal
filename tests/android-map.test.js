// The Android Star map reads its data from the planner bundle (android/js/plan/map.js): it must give the same numbers
// as the website's map modules on the same map, live feeds and camps.
import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import vm from 'node:vm';
import {OUT} from '../scripts/bundle-android.mjs';
import {graph} from '../route.js';
import {regionLayout, inRange, liveFrom, strengths, ownerColor, frame} from '../map.js';
import {overlayValues, valueText, listRows} from '../mapoverlay.js';
import {sortRows, routeInRegion} from '../ui/mapstate.js';

const NOW = 1795000000000;
const UNIVERSE = {systems:{30000142:['Jita', 0.946, 10000002, [30000144], 0, [0, 0, 0], [0, 0], 20000020], 30000144:['Perimeter', 0.95, 10000002, [30000142, 30003504, 30002813], 4, [1, 0, 1], [4, 0], 20000020],
  30003504:['Niarja', 0.5, 10000043, [30000144, 30002187], 3, [3, 1, 4], [8, 4], 20000322], 30002187:['Amarr', 1, 10000043, [30003504], 0, [5, 1, 7], [12, 6], 20000322],
  30002813:['Tama', 0.3, 10000002, [30000144], 5, [2, -1, -2], [4, -5], 20000021]},
regions:{10000002:'The Forge', 10000043:'Domain'}, constellations:{20000020:['Kimotoro', 10000002]},
stations:[[60003760, 30000142, 7, 'Jita IV - Moon 4 - Caldari Navy Assembly Plant'], [60000001, 30000144, 4, 'Perimeter station']]};
const META = {traffic:{at:NOW, since:NOW - 4.8e8, s:{30000142:50000, 30000144:20000}}, risk:{at:NOW, since:NOW - 2.6e8, s:{30003504:[12, 40]}}};
const LIVE = {at:NOW, failed:['fw'], kills:[{system_id:30002813, ship_kills:4, pod_kills:1, npc_kills:30}, {system_id:30000142, ship_kills:1, pod_kills:0, npc_kills:0}],
  jumps:[{system_id:30000142, ship_jumps:900}, {system_id:30000144, ship_jumps:400}], sov:[{system_id:30002813, alliance_id:99000001}], fw:[],
  incursions:[{state:'established', influence:0.5, infested_solar_systems:[30003504]}]};
const CAMPS = {30003504:{kills:3, gateKills:2, gates:{30000144:{n:2, last:NOW - 600000}}}};

async function engine() {
  const ctx = {}; vm.createContext(ctx); vm.runInContext(await readFile(OUT, 'utf8'), ctx);
  const p = ctx.EchelonPlanners, call = (n, a) => JSON.parse(p.call(n, a));
  call('universe.load', {universe:UNIVERSE});
  return call;
}

test('the map works before the market meta is loaded, and says which feed is missing', async () => {
  const call = await engine();
  const r = call('map.overlay', {overlay:'kills24', region:10000002, now:NOW});
  assert.deepEqual(r.value, {});
  assert.equal(r.legend.empty, true);
  assert.equal(r.down, 'risk');
});

test('region layout, exits and route runs match the web', async () => {
  const call = await engine(), g = graph(UNIVERSE), l = regionLayout(g, 10000002);
  const r = call('map.region', {region:10000002, layers:[{ids:[30002187, 30003504, 30000144, 30000142]}]});
  assert.equal(r.name, 'The Forge');
  assert.deepEqual([r.width, r.height], [l.width, l.height]);
  assert.deepEqual(r.nodes, l.nodes.map(n => [n.system.id, ...n.xy]));
  assert.deepEqual(r.edges, [[30000142, 30000144, false], [30000144, 30002813, true]]);
  assert.deepEqual(r.exits, [{from:30000144, to:30003504, x:162.8, y:33.2, label:true, region:10000043}]);
  assert.deepEqual(r.runs, [routeInRegion([30002187, 30003504, 30000144, 30000142], id => g.systems.get(id).region === 10000002)]);
});

test('3D positions and framing come from the gate map', async () => {
  const call = await engine(), g = graph(UNIVERSE);
  assert.deepEqual(call('map.positions', {region:10000002}), [[30000142, 0, 0, 0], [30000144, 1, 0, 1], [30002813, 2, -1, -2]]);
  assert.deepEqual(call('map.positions', {}).map(p => p[0]), [...g.systems.keys()]);
  assert.deepEqual(call('map.positions', {region:1}), []);
  const f = call('map.frame', {ids:[30000142, 30000144, 30002813]}), web = frame([30000142, 30000144, 30002813].map(id => g.systems.get(id)));
  assert.deepEqual([f.center, f.radius], [web.center, web.radius]);
});

test('overlay values, halo strengths and words match the web', async () => {
  const call = await engine(), g = graph(UNIVERSE), live = liveFrom(LIVE), camps = new Map(Object.entries(CAMPS).map(([k, v]) => [Number(k), v]));
  call('market.meta', {meta:META});
  assert.deepEqual(call('map.live', LIVE), {at:NOW, failed:['fw'], shipKills:5, jumps:1300, incursions:1});
  const kills = call('map.overlay', {overlay:'shipKills', region:10000002, names:{30002813:'Tama', 30000142:'Jita'}, now:NOW});
  assert.deepEqual(kills.value, {30000142:1, 30002813:4});
  assert.deepEqual(kills.strength, {30000142:0.5, 30002813:1});
  assert.equal(kills.legend.maxText, '4');

  const danger = call('map.overlay', {overlay:'danger', region:null, camps:CAMPS, names:{30003504:'Niarja'}, now:NOW});
  const web = overlayValues(g, 'danger', {live, meta:META, camps, now:NOW}), k = strengths(web);
  for (const id of g.systems.keys()) {
    assert.equal(danger.value[id], web[id]);
    assert.equal(danger.strength[id], k(id));
    assert.equal(danger.text[id], valueText('danger', id, web[id], {live, name:() => '', camps}));
  }
  assert.match(danger.text[30003504], /live gate camp/);
  assert.equal(danger.legend.campCount, 1);
  assert.equal(call('map.overlay', {overlay:'fw', region:10000002, now:NOW}).down, 'fw');

  // Sovereignty names each owner and colours it as the web does.
  const sov = call('map.overlay', {overlay:'sov', region:10000002, names:{99000001:'Test Alliance'}, now:NOW});
  assert.deepEqual(sov.owner, {30002813:99000001});
  assert.deepEqual(sov.color, {30002813:ownerColor(99000001)});
  assert.equal(sov.text[30002813], 'Test Alliance');
  assert.deepEqual(sov.legend.owners, [[99000001, 1]]);
  assert.deepEqual(sov.legend.ownerColors, {99000001:ownerColor(99000001)});
  assert.deepEqual(kills.owner, {});
});

test('jump range, list rows and the system panel match the web', async () => {
  const call = await engine(), g = graph(UNIVERSE);
  call('map.live', LIVE);
  call('map.costIndices', {rows:[{solar_system_id:30000142, cost_indices:[{activity:'manufacturing', cost_index:0.05}]}]});
  assert.deepEqual(call('map.range', {from:30000142, ship:'jf'}), inRange(g, 30000142, 10).map(r => ({id:r.system.id, ly:Math.round(r.ly * 100) / 100})));
  assert.deepEqual(call('map.range', {from:30000142, ship:'nope'}), []);
  const costIndices = new Map([[30000142, {manufacturing:0.05}]]);
  assert.deepEqual(call('map.list', {region:10000002}), JSON.parse(JSON.stringify(sortRows(listRows(g, 10000002, {live:liveFrom(LIVE), meta:{}, costIndices}), 'shipKills'))));
  const panel = call('map.panel', {system:30000142, here:30002187});
  assert.equal(panel.constellation, 'Kimotoro');
  assert.deepEqual(panel.stations, [{id:60003760, name:'Jita IV - Moon 4 - Caldari Navy Assembly Plant', services:['Factory', 'Lab', 'Market']}]);
  assert.deepEqual(panel.route, {jumps:3, risky:0, ids:[30002187, 30003504, 30000144, 30000142]});
  assert.deepEqual(panel.live.industry, {manufacturing:0.05, me:0});
  assert.equal(call('map.panel', {system:1}).error, 'unknown-system');
});

test('layers keep the web limit and colours', async () => {
  const call = await engine();
  let layers = [];
  for (let i = 0; i < 6; i++) layers = call('map.layers.add', {layers, layer:{label:`R${i}`, ids:[i + 1]}});
  assert.equal(layers.length, 4);
  assert.deepEqual(call('map.layers.remove', {layers, id:layers[0].id}).map(l => l.label), ['R3', 'R4', 'R5']);
});
