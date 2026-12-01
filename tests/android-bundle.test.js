// The Android app runs the root planners from a committed bundle (scripts/bundle-android.mjs): it must match the modules.
import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import vm from 'node:vm';
import {bundle, OUT} from '../scripts/bundle-android.mjs';

test('the Android planner bundle is built from the current planner modules', async () => {
  assert.equal(await readFile(OUT, 'utf8'), await bundle(), 'run npm run bundle:android and commit the result');
});

test('the bundle answers JSON calls like route.js does', async () => {
  const ctx = {}; vm.createContext(ctx); vm.runInContext(await readFile(OUT, 'utf8'), ctx);
  const {graph, paths} = await import('../route.js');
  const universe = {systems:{1:['A', 0.9, 9, [2]], 2:['B', 0.3, 9, [1, 3]], 3:['C', 0.9, 9, [2]]}};
  const p = ctx.EchelonPlanners;
  assert.equal(JSON.parse(p.call('universe.load', {universe})).systems, 3);
  assert.deepEqual(JSON.parse(p.call('route.path', {from:1, to:3})), paths(graph(universe), 1).path(3));
  assert.throws(() => p.call('nope', {}), /Unknown planner call/);
  // The J-space document is held beside the universe, not inside it.
  assert.equal(JSON.parse(p.call('jspace.loaded', {})).loaded, false);
  assert.deepEqual(JSON.parse(p.call('jspace.load', {jspace:{systems:{31000001:['J1', 'c1', 0, [], 1, 2, 0]}, types:{H121:[]}, version:'v1'}})), {systems:1, types:1, version:'v1'});
  assert.deepEqual(JSON.parse(p.call('jspace.loaded', {})), {loaded:true, version:'v1'});
  assert.equal(JSON.parse(p.call('universe.loaded', {})).systems, 3, 'the gate map is untouched');
});

// ---- the chain bridge (S06): chain.*, sigs.* over the committed bundle ----
const J = n => 31000000 + n, T0 = 1764547200000;
const TYPES = {C247:[['c3'], 16, 2e9, 3e8, 0, 'L']}, GATE_MAP = {systems:{30000142:['Jita', 0.9, 9, [30000144]], 30000144:['Perimeter', 0.9, 9, [30000142]]}};
const JSPACE = {systems:{[J(1)]:['J100001'], [J(2)]:['J100002'], [J(3)]:['J100003']}, types:TYPES, version:'v1'};
const engine = async () => {
  const ctx = {}; vm.createContext(ctx); vm.runInContext(await readFile(OUT, 'utf8'), ctx);
  const call = (name, args = {}) => JSON.parse(ctx.EchelonPlanners.call(name, JSON.parse(JSON.stringify(args))));
  call('universe.load', {universe:GATE_MAP}); call('jspace.load', {jspace:JSPACE});
  return call;
};
// A reference room: send() applies an op with the next seq and returns it as the room broadcasts it.
const room = async () => {
  const {empty, apply} = await import('../chain.js'), c = empty();
  let n = 0;
  const send = op => apply(c, {opId:`s${++n}`, base:c.seq, epoch:0, ...op}, {seq:c.seq + 1, by:1, now:T0}).emitted[0];
  return {c, send};
};
const mine = (id, op) => ({opId:id, base:0, epoch:0, ...op});
const ids = v => v.systems.map(s => s.id).sort((a, b) => a - b);
const json = o => JSON.parse(JSON.stringify(o));

test('chain.load and chain.view render the snapshot like view() in Node', async () => {
  const {snapshot, view} = await import('../chain.js'), {c, send} = await room(), p = await engine();
  send({op:'link.add', a:J(1), b:J(2), type:'wormhole', wh:'C247'}); send({op:'home.set', id:J(1)});
  const r = p('chain.load', {snapshot:snapshot(c), now:T0});
  assert.deepEqual([r.seq, r.epoch, r.systems, r.links, r.dropped], [c.seq, 0, 2, 1, []]);
  assert.deepEqual(p('chain.view', {now:T0}), json(view(c, {now:T0, types:TYPES})));
  assert.equal(p('chain.snapshot').seq, c.seq);
});

test('chain.apply returns only what changed, equal to applyView in Node', async () => {
  const {snapshot, applyView, fromSnapshot} = await import('../chain.js'), {c, send} = await room(), p = await engine();
  send({op:'link.add', a:J(1), b:J(2), type:'wormhole'});
  p('chain.load', {snapshot:snapshot(c), now:T0});
  const ref = fromSnapshot(snapshot(c));
  const ops = [send({op:'sys.set', id:J(2), fields:{status:'friendly'}}), send({op:'link.add', a:J(2), b:J(3), type:'wormhole'})];
  const d = p('chain.apply', {ops, now:T0});
  assert.deepEqual(d, json(applyView(ref, ops, {now:T0, types:TYPES})));
  assert.deepEqual(d.changed.systems.map(s => s.id).sort(), [J(2), J(3)]);
  assert.equal(d.changed.links.length, 1); assert.deepEqual(d.removed, {systems:[], links:[], sigs:[]});
  assert.deepEqual(p('chain.apply', {ops:[send({op:'sys.del', ids:[J(3)]})], now:T0}).removed.systems, [J(3)]);
});

test('chain.local applies at once, the room echo leaves one copy and the queue empties', async () => {
  const {snapshot} = await import('../chain.js'), {c} = await room(), p = await engine();
  p('chain.load', {snapshot:snapshot(c)});
  const r = p('chain.local', {op:mine('mine-1', {op:'sys.add', id:J(7), x:10, y:20}), now:T0, by:1});
  assert.deepEqual(r.delta.changed.systems.map(s => s.id), [J(7)]);
  assert.deepEqual(p('chain.pending'), ['mine-1']);
  assert.equal(p('chain.view').seq, 0, 'the optimistic op does not take a room seq');
  const echo = {opId:'mine-1', base:0, epoch:0, op:'sys.add', id:J(7), x:10, y:20, seq:1, by:1, at:T0};
  const d = p('chain.apply', {ops:[echo], now:T0});
  assert.deepEqual(d.changed, {systems:[], links:[], sigs:[]}); assert.equal(d.seq, 1);
  assert.deepEqual(p('chain.pending'), []);
  const v = p('chain.view'); assert.equal(v.systems.length, 1); assert.equal(v.seq, 1);
  assert.equal(p('chain.local', {op:mine('mine-1', {op:'sys.add', id:J(7)}), now:T0}).dropped, 'duplicate');
  assert.match(p('chain.local', {op:mine('bad', {op:'sys.add', id:-5}), now:T0}).error, /bad system id/);
});

test('a foreign op while ops are pending rebuilds on the room state; a rejected op leaves only its own effect out', async () => {
  const {snapshot} = await import('../chain.js'), {c, send} = await room(), p = await engine();
  send({op:'sys.add', id:J(1)});
  p('chain.load', {snapshot:snapshot(c)});
  p('chain.local', {op:mine('a', {op:'sys.add', id:J(8)}), now:T0, by:1}); p('chain.local', {op:mine('b', {op:'sys.add', id:J(9)}), now:T0, by:1});
  const d = p('chain.apply', {ops:[send({op:'sys.add', id:J(5)})], now:T0});
  assert.equal(d.reset, true); assert.deepEqual(p('chain.pending'), ['a', 'b']);
  assert.deepEqual(ids(p('chain.view')), [J(1), J(5), J(8), J(9)]);
  const r = p('chain.apply', {ops:[], rejected:['a'], now:T0});
  assert.equal(r.reset, true); assert.deepEqual(p('chain.pending'), ['b']);
  assert.deepEqual(ids(p('chain.view')), [J(1), J(5), J(9)]);
});

test('chain.load re-applies pending ops on top and reports the ones that no longer apply', async () => {
  const {snapshot} = await import('../chain.js'), p = await engine(), {c, send} = await room();
  send({op:'sys.add', id:J(1)});
  const r = p('chain.load', {snapshot:snapshot(c), pending:[mine('ok', {op:'sys.add', id:J(2)}), {...mine('old', {op:'sys.add', id:J(3)}), epoch:-1}, mine('bad', {op:'sys.add', id:0})]});
  assert.deepEqual(r.dropped.map(d => d.opId), ['old', 'bad']); assert.deepEqual(p('chain.pending'), ['ok']);
  assert.equal(p('chain.view').systems.length, 2);
});

test('chain.layout, chain.search and chain.infer run over the held chain and maps', async () => {
  const {snapshot} = await import('../chain.js'), {c, send} = await room(), p = await engine();
  send({op:'link.add', a:J(1), b:J(2), type:'wormhole'});
  p('chain.load', {snapshot:snapshot(c)});
  assert.deepEqual(Object.keys(p('chain.layout', {root:J(1)})).sort(), [String(J(1)), String(J(2))]);
  assert.deepEqual(p('chain.search', {query:'jit'}), [{id:30000142, name:'Jita'}]);
  assert.deepEqual(p('chain.search', {query:'J10000', limit:2}).map(x => x.id), [J(1), J(2)]);
  assert.equal(p('chain.infer', {prev:{system:30000142}, next:{system:30000144}, ctx:{tracking:true}}).kind, 'gate');
  assert.equal(p('chain.infer', {prev:{system:30000142}, next:{system:J(1)}, ctx:{tracking:true}}).kind, 'wormhole');
});

test('chain.route is route.chainRoute over the held gate map, J-space document and chain', async () => {
  const {snapshot} = await import('../chain.js'), {graph, chainRoute} = await import('../route.js'), {c, send} = await room(), p = await engine();
  send({op:'link.add', a:30000144, b:J(1), type:'wormhole'}); send({op:'link.add', a:J(1), b:J(2), type:'wormhole'});
  p('chain.load', {snapshot:snapshot(c)});
  const want = json(chainRoute(graph(GATE_MAP), JSPACE, c, {from:30000142, to:J(2)}));
  assert.equal(want.jumps, 3);
  assert.deepEqual(p('chain.route', {from:30000142, to:J(2)}), want);
  assert.deepEqual(p('chain.route', {from:30000142, to:J(2), filter:{skipEol:true}}), want);
  assert.equal(p('chain.route', {from:30000142, to:J(3)}), null);
});

test('sigs.parse, sigs.merge and sigs.bookmark are the sigs.js functions', async () => {
  const sg = await import('../sigs.js'), p = await engine();
  const text = 'ABC-123\tCosmic Signature\tWormhole\tUnstable Wormhole\t12.3%\t4.2 AU\nDEF-456\tCosmic Signature\tGas Site\tBarren Perimeter Reservoir\t100.0%\t1 AU';
  const parsed = p('sigs.parse', {text}); assert.deepEqual(parsed, json(sg.parse(text))); assert.equal(parsed.rows.length, 2);
  const have = [{id:'ABC-123', kind:'sig', group:'', name:'Unknown'}];
  assert.deepEqual(p('sigs.merge', {existing:have, rows:parsed.rows}), json(sg.merge(have, parsed.rows)));
  const ctx = {used:[1], parentIndex:2, sig:'ABC-123', type:'K162'};
  assert.equal(p('sigs.bookmark', {template:'{chain} {sig3} {type}', ctx}), sg.bookmark('{chain} {sig3} {type}', ctx));
});
