import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {empty, validate, apply, infer, timeLeft, housekeep, layout, snapshot, fromSnapshot, diffSince, view, applyView, search,
  WANDERER, lifetimeBucket, timeToWanderer, timeFromWanderer, toWanderer, fromWanderer, isJ, ZARZAKH, GRID, CAPS, TIME, MASS, SIZES, STATUS, TYPES} from '../chain.js';

const H = 3600000, T0 = 1764547200000, J = n => 31000000 + n;
// Jita 30000142 – Perimeter 30000144 share a gate; Zarzakh's neighbour here is 30100001.
const GATES = new Set(['30000142-30000144', '30000144-30100000', '30100000-30100001']);
const data = {isJ, adjacent:(a, b) => GATES.has(`${Math.min(a, b)}-${Math.max(a, b)}`),
  types:{C247:[['c3'], 16, 2e9, 3e8, 0, 'L'], H296:[['c5'], 24, 3e9, 1.35e9, 0, 'capital'], Z142:[['ns'], 48, 3e9, 1.35e9, 0, 'capital'], K162:[[], 0, 0, 0, 0, null]}, maxLifetimeH:48};
let n = 0;
// One op as a pilot sends it: it saw the chain at its current seq and epoch.
const run = (c, op, ctx = {}) => apply(c, {opId:'o' + ++n, base:c.seq, epoch:c.epoch, ...op}, {seq:c.seq + 1, by:'Fiofka', now:T0, data, ...ctx});
const ok = r => { assert.equal(r.error, undefined, r.error); return r; };
const chainOf = (...pairs) => { const c = empty(); for (const [a, b] of pairs) ok(run(c, {op:'link.add', a, b, type:'wormhole'})); return c; };
const lid = (a, b, k = 0) => `${Math.min(a, b)}-${Math.max(a, b)}-${k}`;
const sigs = (prefix, from, count, extra = {}) => Array.from({length:count}, (_, i) => ({id:`${prefix}-${String(from + i).padStart(3, '0')}`, kind:'sig', group:'wormhole', name:'Unstable Wormhole', ...extra}));

test('chain.js starts with the MIT credit header', async () => {
  const head = (await readFile(new URL('../chain.js', import.meta.url), 'utf8')).split('\n').slice(0, 6).join('\n');
  assert.match(head, /^\/\/ Credit:/); assert.match(head, /MIT License/); assert.match(head, /github\.com\/wanderer-industries\/wanderer/);
});

test('validate rejects unknown enums, long names, too many labels, positions out of range', () => {
  const op = o => ({opId:'x', base:0, epoch:0, ...o});
  assert.equal(validate(op({op:'sys.add', id:J(1), x:5000, y:-5000})), null);
  for (const t of TIME) assert.equal(validate(op({op:'link.set', id:'1-2-0', fields:{time:t}})), null, t);
  assert.deepEqual([TYPES, MASS, SIZES, STATUS].map(a => a.length), [3, 3, 5, 7]);
  const bad = [
    [{op:'link.add', a:J(1), b:J(2), type:'hole'}, /link type/], [{op:'link.set', id:'1-2-0', fields:{time:'eol4'}}, /invalid time/],
    [{op:'link.set', id:'1-2-0', fields:{mass:'crit'}}, /invalid mass/], [{op:'link.set', id:'1-2-0', fields:{size:'XXL'}}, /invalid size/],
    [{op:'link.set', id:'1-2-0', fields:{dest:'c7'}}, /invalid dest/], [{op:'sys.set', id:J(1), fields:{status:'enemy'}}, /invalid status/],
    [{op:'sys.set', id:J(1), fields:{name:'x'.repeat(25)}}, /invalid name/], [{op:'sys.set', id:J(1), fields:{labels:['a', 'b', 'c', 'd']}}, /invalid labels/],
    [{op:'sys.set', id:J(1), fields:{tag:'AB'}}, /invalid tag/], [{op:'sys.set', id:J(1), fields:{notes:'x'.repeat(2001)}}, /invalid notes/],
    [{op:'sys.set', id:J(1), fields:{colour:'red'}}, /unknown field/], [{op:'sys.set', id:J(1), fields:{}}, /nothing to change/],
    [{op:'sys.add', id:J(1), x:5001}, /out of range/], [{op:'sys.set', id:J(1), fields:{y:-5001}}, /invalid y/], [{op:'sys.set', id:J(1), fields:{x:1.5}}, /invalid x/],
    [{op:'sys.move', moves:[{id:J(1), x:0, y:9000}]}, /±5000/], [{op:'sys.move', moves:Array.from({length:51}, (_, i) => ({id:J(i + 1), x:0, y:0}))}, /1 to 50/],
    [{op:'sys.del', ids:[]}, /1 to 50/], [{op:'link.add', a:J(1), b:J(1), type:'wormhole'}, /two different/], [{op:'link.add', a:J(1), b:J(2), type:'wormhole', wh:'C2470'}, /wormhole type/],
    [{op:'sig.paste', sys:J(1), pasteId:'p', chunk:{i:0, n:1}, added:[{id:'AB-123', kind:'sig'}]}, /signature row/],
    [{op:'sig.paste', sys:J(1), pasteId:'p', chunk:{i:0, n:1}, added:[{id:'ABC-123', kind:'wormhole'}]}, /signature row/],
    [{op:'sig.paste', sys:J(1), pasteId:'p', chunk:{i:0, n:2}, added:[], removed:['ABC-123']}, /last chunk/],
    [{op:'sig.paste', sys:J(1), pasteId:'p', chunk:{i:2, n:2}, added:[]}, /bad chunk/],
    [{op:'sig.paste', sys:J(1), pasteId:'p', chunk:{i:0, n:1}, added:sigs('ABC', 0, 101)}, /up to 100/],
    [{op:'sig.del', sys:J(1), ids:sigs('ABC', 0, 201).map(s => s.id), after:0}, /signature ids/], [{op:'sig.del', sys:J(1), ids:['ABC-123'], after:-1}, /delay/],
    [{op:'struct.set', sys:J(1), id:'s1', fields:{state:'online'}}, /invalid state/], [{op:'struct.set', sys:J(1), id:'__proto__', fields:{name:'x'}}, /structure id/],
    [{op:'pass.add', link:'1-2-0', pilot:'Fiofka', shipType:587}, /bad mass/], [{op:'home.set', id:'J123456'}, /system id/],
    [{op:'warp'}, /unknown op/], [{op:'sys.add', id:J(1), opId:''}, /op id/], [{op:'sys.add', id:J(1), base:-1}, /base/], [{op:'sys.add', id:J(1), epoch:undefined}, /epoch/],
  ];
  for (const [o, re] of bad) assert.match(validate(op(o)) || '', re, JSON.stringify(o));
  assert.equal(validate(null), 'not an op');
  // apply refuses the same ops, leaving the chain as it was
  const c = chainOf([J(1), J(2)]), before = snapshot(c);
  assert.match(run(c, {op:'sys.set', id:J(1), fields:{name:'x'.repeat(25)}}).error, /invalid name/);
  assert.deepEqual(snapshot(c), before);
});

test('home.set sets and clears home', () => {
  const c = chainOf([J(1), J(2)]);
  ok(run(c, {op:'home.set', id:J(1)})); assert.equal(c.home, J(1)); assert.equal(view(c).systems.find(s => s.id === J(1)).home, true);
  ok(run(c, {op:'home.set', id:J(2)})); assert.equal(c.home, J(2));
  assert.equal(run(c, {op:'home.set', id:J(99)}).error, 'unknown system');
  ok(run(c, {op:'home.set', id:null})); assert.equal(c.home, null);
  ok(run(c, {op:'home.set', id:J(1)})); ok(run(c, {op:'sys.del', ids:[J(1)]})); assert.equal(c.home, null, 'deleting home clears it');
});

test('sys.set edits each field; locked rejects move', () => {
  const c = empty();
  const add = ok(run(c, {op:'sys.add', id:J(1)})); assert.deepEqual([add.emitted[0].x, add.emitted[0].y], [0, 0]);
  const f = {name:'Home sweet', temp:'Alpha', tag:'A', status:'friendly', labels:['A', 'B'], notes:'Static C247 to C3', locked:false, x:10, y:-20};
  ok(run(c, {op:'sys.set', id:J(1), fields:f}));
  for (const [k, v] of Object.entries(f)) assert.deepEqual(c.systems[J(1)][k], v, k);
  assert.equal(c.systems[J(1)].by, 'Fiofka');
  ok(run(c, {op:'sys.set', id:J(1), fields:{name:null, tag:null}})); assert.equal(c.systems[J(1)].name, undefined); assert.equal(c.systems[J(1)].tag, undefined);
  ok(run(c, {op:'sys.move', moves:[{id:J(1), x:30, y:40}]})); assert.deepEqual([c.systems[J(1)].x, c.systems[J(1)].y], [30, 40]);
  ok(run(c, {op:'sys.set', id:J(1), fields:{locked:true}}));
  assert.equal(run(c, {op:'sys.set', id:J(1), fields:{x:0}}).error, 'the system is locked');
  assert.equal(run(c, {op:'sys.move', moves:[{id:J(1), x:0, y:0}]}).error, 'the system is locked');
  ok(run(c, {op:'sys.set', id:J(1), fields:{notes:'still editable'}}));
  ok(run(c, {op:'sys.set', id:J(1), fields:{locked:false, x:1, y:2}})); assert.deepEqual([c.systems[J(1)].x, c.systems[J(1)].y], [1, 2]);
  // a batch move skips (and reports) locked systems and moves the rest
  ok(run(c, {op:'sys.add', id:J(2)})); ok(run(c, {op:'sys.set', id:J(2), fields:{locked:true}}));
  const r = ok(run(c, {op:'sys.move', moves:[{id:J(1), x:5, y:5}, {id:J(2), x:9, y:9}]}));
  assert.deepEqual(r.emitted[0].skipped, [J(2)]); assert.deepEqual(r.emitted[0].moves, [{id:J(1), x:5, y:5}]);
  // the new system goes one column right of its source, at the first free row (D-13)
  ok(run(c, {op:'sys.add', id:J(3), from:J(1)})); assert.deepEqual([c.systems[J(3)].x, c.systems[J(3)].y], [5 + GRID.col, 5]);
  ok(run(c, {op:'sys.add', id:J(4), from:J(1)})); assert.deepEqual([c.systems[J(4)].x, c.systems[J(4)].y], [5 + GRID.col, 5 + GRID.row]);
  assert.deepEqual(run(c, {op:'sys.add', id:J(4)}).emitted, [], 'adding an existing system is a no-op');
  // notes: 2,000 per system, 20 KB per chain
  const d = empty();
  for (let i = 1; i <= 11; i++) ok(run(d, {op:'sys.add', id:J(i)}));
  for (let i = 1; i <= 10; i++) ok(run(d, {op:'sys.set', id:J(i), fields:{notes:'x'.repeat(2000)}}));
  assert.match(run(d, {op:'sys.set', id:J(11), fields:{notes:'x'.repeat(2000)}}).error, /20 KB/);
  ok(run(d, {op:'sys.set', id:J(11), fields:{notes:'x'.repeat(480)}}));
});

test('link.set sets timeAt and clears inferred; estimated only from room', () => {
  const c = empty();
  const r = ok(run(c, {op:'link.add', a:J(1), b:J(2), type:'wormhole', wh:'C247', inferred:true}));
  const id = r.id, l = c.links[id];
  assert.equal(id, lid(J(1), J(2))); assert.equal(l.inferred, true); assert.equal(l.born, T0); assert.equal(l.timeAt, T0);
  ok(run(c, {op:'link.set', id, fields:{mass:'half'}}, {now:T0 + H}));
  assert.equal(l.inferred, false); assert.equal(l.mass, 'half'); assert.equal(l.timeAt, T0, 'only setting time moves timeAt');
  ok(run(c, {op:'link.set', id, fields:{time:'eol', size:'L', saveMass:true, dest:'c3', wh:'K162'}}, {now:T0 + 2 * H}));
  assert.equal(l.time, 'eol'); assert.equal(l.timeAt, T0 + 2 * H); assert.equal(l.timeEstimated, false); assert.equal(l.saveMass, true); assert.equal(l.dest, 'c3');
  assert.equal(run(c, {op:'link.set', id, fields:{time:'critical'}, estimated:true}).error, 'only housekeeping sends estimates');
  assert.match(run(c, {op:'link.set', id, fields:{collapsed:T0}}).error, /only housekeeping/);
  ok(run(c, {op:'link.set', id, fields:{time:'critical'}, estimated:true, at:T0 + 3 * H}, {by:'room'}));
  assert.equal(l.time, 'critical'); assert.equal(l.timeEstimated, true); assert.equal(l.timeAt, T0 + 3 * H);
  assert.deepEqual(run(c, {op:'link.set', id, fields:{time:'eol'}, estimated:true}, {by:'room'}).emitted, [], 'an estimate never moves a stage back');
  ok(run(c, {op:'link.set', id, fields:{time:'eol'}})); assert.equal(l.timeEstimated, false, 'a pilot confirms the stage');
  assert.match(run(c, {op:'link.set', id, fields:{type:'gate'}}).error, /not joined by a gate/);
  ok(run(c, {op:'link.del', id})); assert.equal(c.links[id], undefined);
});

test('pass.add at the chain cap drops the same passage whatever order the links were filled in, on a tie in time', () => {
  const fill = order => { const c = empty(); for (let i = 1; i <= 101; i++) ok(run(c, {op:'link.add', a:J(i), b:J(i + 1), type:'wormhole'}));
    for (const i of order) for (let k = 0; k < 20; k++) ok(run(c, {op:'pass.add', link:lid(J(i), J(i + 1)), id:`x${i}-${k}`, pilot:'Fiofka', shipType:587, mass:null}, {now:T0}));
    ok(run(c, {op:'pass.add', link:lid(J(101), J(102)), id:'last', pilot:'Fiofka', shipType:587, mass:null}, {now:T0 + 1})); return c; };
  const up = Array.from({length:100}, (_, i) => i + 1), a = fill(up), b = fill([...up].reverse());
  for (const c of [a, b]) { assert.equal(Object.values(c.passages).flat().length, CAPS.passages); assert.equal(c.passages[lid(J(1), J(2))].length, 19, 'the lowest link id gives way'); }
});
test('pass.add caps at 20 per link and 2,000 per chain, and keeps mass null when unknown', () => {
  const c = empty();
  for (let i = 1; i <= 110; i++) ok(run(c, {op:'link.add', a:J(i), b:J(i + 1), type:'wormhole'}));
  const first = lid(J(1), J(2));
  const p = ok(run(c, {op:'pass.add', link:first, pilot:'Fiofka', shipType:587, mass:null}));
  assert.equal(c.passages[first][0].mass, null); assert.equal(p.emitted[0].id, c.passages[first][0].id);
  ok(run(c, {op:'pass.set', link:first, id:p.emitted[0].id, mass:1.2e6})); assert.deepEqual([c.passages[first][0].mass, c.passages[first][0].edited], [1.2e6, true]);
  assert.equal(run(c, {op:'pass.set', link:first, id:'nope', mass:1}).error, 'unknown passage');
  for (let k = 0; k < 20; k++) ok(run(c, {op:'pass.add', link:first, pilot:'Decxus', shipType:11182, mass:1e7}, {now:T0 + k}));
  assert.equal(c.passages[first].length, 20); assert.ok(c.passages[first].every(x => x.pilot === 'Decxus'), 'the oldest went first');
  let t = T0 + 100;
  for (let i = 2; i <= 110; i++) for (let k = 0; k < 20; k++) ok(run(c, {op:'pass.add', link:lid(J(i), J(i + 1)), pilot:'Fiofka', shipType:587, mass:null}, {now:t++}));
  const total = Object.values(c.passages).reduce((s, x) => s + x.length, 0);
  assert.equal(total, CAPS.passages);
  // 2,200 would be kept; the 200 oldest in the chain went, which were link 1's 20 and all of links 2 to 10
  assert.equal(c.passages[first], undefined);
  assert.equal(c.passages[lid(J(10), J(11))], undefined); assert.equal(c.passages[lid(J(11), J(12))].length, 20);
  assert.ok(Object.values(c.passages).flat().every(x => x.mass === null));
  assert.equal(view(c).links.find(l => l.id === lid(J(50), J(51))).unknown, 20);
});

test('sig.paste in 2 chunks of 100 rows applies removals only after the last chunk', () => {
  const setup = () => { const c = chainOf([J(1), J(2)]); ok(run(c, {op:'sig.paste', sys:J(1), pasteId:'p0', chunk:{i:0, n:1}, added:sigs('AAA', 0, 30)})); return c; };
  const chunk0 = {op:'sig.paste', sys:J(1), pasteId:'p1', chunk:{i:0, n:2}, updated:sigs('AAA', 0, 10, {name:'Updated'}), added:sigs('BBB', 0, 90)};
  const chunk1 = {op:'sig.paste', sys:J(1), pasteId:'p1', chunk:{i:1, n:2}, added:sigs('BBB', 90, 100), removed:sigs('AAA', 10, 20).map(s => s.id)};
  const goneIds = c => Object.values(c.sigs[J(1)]).filter(s => s.gone).map(s => s.id);
  // in order
  let c = setup();
  ok(run(c, chunk0)); assert.deepEqual(goneIds(c), []); assert.equal(c.sigs[J(1)]['AAA-000'].name, 'Updated');
  ok(run(c, chunk1)); assert.equal(goneIds(c).length, 20); assert.equal(Object.keys(c.sigs[J(1)]).length, 220);
  assert.equal(view(c).systems.find(s => s.id === J(1)).sigs, 200); assert.deepEqual(c.pend, {});
  // the last chunk first: rows apply, removals wait for chunk 0
  c = setup();
  ok(run(c, chunk1)); assert.deepEqual(goneIds(c), []); assert.equal(c.sigs[J(1)]['BBB-150'].kind, 'sig'); assert.ok(c.pend.p1);
  ok(run(c, chunk0)); assert.equal(goneIds(c).length, 20); assert.deepEqual(c.pend, {});
  // chunk 0 never comes: housekeeping releases the removals after 30 s
  c = setup();
  ok(run(c, chunk1));
  assert.deepEqual(housekeep(c, T0 + 1000).ops.filter(o => o.op === 'sig.del'), []);
  const hk = housekeep(c, T0 + 30000).ops.filter(o => o.op === 'sig.del');
  assert.equal(hk.length, 1); assert.equal(hk[0].pasteId, 'p1');
  ok(apply(c, hk[0], {seq:c.seq + 1, by:'room', now:T0 + 30000, data})); assert.equal(goneIds(c).length, 20); assert.deepEqual(c.pend, {});
  // caps: 200 live sigs per system
  c = setup();
  assert.match(run(c, {...chunk1, chunk:{i:0, n:1}, removed:[], added:[...sigs('BBB', 0, 100)]}).error ?? 'none', /none/);
  assert.match(run(c, {op:'sig.paste', sys:J(1), pasteId:'p3', chunk:{i:0, n:1}, added:sigs('CCC', 0, 71)}).error, /200/);
});

test('sig.set clears link when group leaves Wormhole', () => {
  const c = chainOf([J(1), J(2)], [J(2), J(3)]), id = lid(J(1), J(2));
  ok(run(c, {op:'sig.paste', sys:J(1), pasteId:'p', chunk:{i:0, n:1}, added:[...sigs('ABC', 1, 2), {id:'GAS-001', kind:'sig', group:'gas', name:'Barren Perimeter Reservoir'}]}));
  assert.match(run(c, {op:'sig.set', sys:J(1), id:'GAS-001', fields:{link:id}}).error, /only a wormhole/);
  assert.match(run(c, {op:'sig.set', sys:J(1), id:'ABC-001', fields:{link:lid(J(2), J(3))}}).error, /does not leave/);
  ok(run(c, {op:'sig.set', sys:J(1), id:'ABC-001', fields:{link:id, type:'C247'}}));
  assert.equal(c.sigs[J(1)]['ABC-001'].link, id); assert.equal(view(c).links.find(l => l.id === id).sigA, 'ABC-001');
  ok(run(c, {op:'sig.set', sys:J(1), id:'ABC-002', fields:{link:id}}));
  assert.equal(c.sigs[J(1)]['ABC-001'].link, undefined, 'one sig per link end');
  ok(run(c, {op:'sig.set', sys:J(1), id:'ABC-002', fields:{group:'data'}}));
  assert.equal(c.sigs[J(1)]['ABC-002'].link, undefined); assert.equal(view(c).links.find(l => l.id === id).sigA, null);
  // deleting the link unlinks too (FR-09)
  ok(run(c, {op:'sig.set', sys:J(1), id:'ABC-001', fields:{link:id}})); ok(run(c, {op:'link.del', id}));
  assert.equal(c.sigs[J(1)]['ABC-001'].link, undefined);
});

test('sig.del, sig.undo and the purge after the lazy delay', () => {
  const c = chainOf([J(1), J(2)]), id = lid(J(1), J(2));
  ok(run(c, {op:'sig.paste', sys:J(1), pasteId:'p', chunk:{i:0, n:1}, added:sigs('ABC', 1, 3)}));
  ok(run(c, {op:'sig.set', sys:J(1), id:'ABC-001', fields:{link:id}}));
  ok(run(c, {op:'sig.del', sys:J(1), ids:['ABC-001', 'ABC-002'], after:10000}));
  assert.equal(c.sigs[J(1)]['ABC-001'].gone, T0); assert.equal(view(c).links[0].sigA, null);
  ok(run(c, {op:'sig.undo', sys:J(1), ids:['ABC-001']})); assert.equal(c.sigs[J(1)]['ABC-001'].gone, undefined); assert.equal(c.sigs[J(1)]['ABC-001'].link, id, 'undo restores the link');
  const {ops, nextDue} = housekeep(c, T0 + 5000);
  assert.deepEqual(ops, []); assert.equal(nextDue, T0 + 10000);
  const due = housekeep(c, T0 + 10000).ops; assert.deepEqual(due.map(o => [o.op, o.ids]), [['sig.purge', ['ABC-002']]]);
  assert.match(run(c, {op:'sig.purge', sys:J(1), ids:['ABC-002']}).error, /only housekeeping/);
  ok(apply(c, due[0], {seq:c.seq + 1, by:'room', now:T0 + 10000}));
  assert.equal(c.sigs[J(1)]['ABC-002'], undefined);
  assert.deepEqual(run(c, {op:'sig.undo', sys:J(1), ids:['ABC-002']}).emitted, [], 'too late once purged');
});

test('struct.set caps 20 per system and 200 per chain', () => {
  const c = empty();
  for (let i = 1; i <= 11; i++) ok(run(c, {op:'sys.add', id:J(i)}));
  const s = (sys, k, f = {typeId:35832, name:`Astra ${k}`}) => run(c, {op:'struct.set', sys, id:`s${k}`, fields:f});
  assert.match(s(J(1), 0, {name:'No type'}).error, /needs a type and a name/);
  for (let i = 1; i <= 10; i++) for (let k = 0; k < 20; k++) ok(s(J(i), k));
  assert.match(s(J(1), 20).error, /this system \(20\)/);
  assert.match(s(J(11), 0).error, /chain \(200\)/);
  ok(s(J(1), 0, {state:'reinforced', until:T0 + 3 * H, owner:'Someone'})); assert.equal(c.structs[J(1)].s0.state, 'reinforced');
  assert.equal(view(c).systems.find(x => x.id === J(1)).structs.length, 20);
  ok(run(c, {op:'struct.del', sys:J(1), id:'s0'})); assert.equal(c.structs[J(1)].s0, undefined);
  ok(s(J(11), 0));
  assert.deepEqual(run(c, {op:'struct.del', sys:J(1), id:'s0'}).emitted, []);
  // an edit written before the delete is dropped; a structure id like "constructor" is just a key
  const old = c.seq - 2; assert.equal(apply(c, {op:'struct.set', opId:'late', base:old - 5, epoch:0, sys:J(1), id:'s0', fields:{name:'Late'}}, {seq:c.seq + 1}).dropped, 'deleted');
  ok(run(c, {op:'struct.del', sys:J(2), id:'s0'})); ok(run(c, {op:'struct.set', sys:J(11), id:'constructor', fields:{typeId:35832, name:'Odd'}}));
  assert.equal(c.structs[J(11)].constructor.name, 'Odd');
});

test('link.add on a live pair is a no-op; second:true adds a second', () => {
  const c = empty();
  const first = ok(run(c, {op:'link.add', a:J(1), b:J(2), type:'wormhole'}));
  assert.equal(Object.keys(c.systems).length, 2, 'missing systems are added');
  assert.equal(c.systems[J(2)].x, c.systems[J(1)].x + GRID.col);
  const again = run(c, {op:'link.add', a:J(2), b:J(1), type:'wormhole'});
  assert.deepEqual(again.emitted, []); assert.equal(again.id, first.id);
  const second = ok(run(c, {op:'link.add', a:J(1), b:J(2), type:'wormhole', second:true}));
  assert.equal(second.id, lid(J(1), J(2), 1)); assert.equal(Object.keys(c.links).length, 2);
  // a collapsed link does not count as live
  ok(apply(c, {op:'link.set', opId:'col', base:c.seq, epoch:0, id:first.id, fields:{collapsed:T0}, estimated:true}, {seq:c.seq + 1, by:'room'}));
  ok(run(c, {op:'link.del', id:second.id}));
  const fresh = ok(run(c, {op:'link.add', a:J(1), b:J(2), type:'wormhole'}));
  assert.equal(fresh.id, lid(J(1), J(2), 1), 'the deleted id is reused and brought back');
  // the room's emitted op carries its id and placements, so a replay lands on the same state
  const d = empty(), e = ok(run(d, {op:'link.add', a:J(5), b:J(6), type:'wormhole'})).emitted[0], twin = empty();
  ok(apply(twin, e, {seq:e.seq, by:e.by, now:e.at, data})); assert.deepEqual(snapshot(twin).links, snapshot(d).links);
  assert.match(run(d, {op:'link.add', a:J(5), b:J(7), type:'wormhole', id:lid(J(5), J(6), 3)}).error, /does not match/);
  // caps: 600 links
  const f = empty();
  for (let i = 0; i < 300; i++) ok(run(f, {op:'link.add', a:J(i + 1), b:J(((i + 1) % 300) + 1), type:'wormhole'}));
  for (let i = 0; i < 300; i++) ok(run(f, {op:'link.add', a:J(i + 1), b:J(((i + 1) % 300) + 1), type:'wormhole', second:true}));
  assert.match(run(f, {op:'link.add', a:J(1), b:J(150), type:'wormhole'}).error, /600 links/);
  assert.match(run(f, {op:'sys.add', id:J(301)}).error, /300 systems/);
});

test('link.split keeps sig links', () => {
  const c = chainOf([J(1), J(3)]), id = lid(J(1), J(3));
  ok(run(c, {op:'link.set', id, fields:{wh:'C247', mass:'half'}}));
  ok(run(c, {op:'sig.paste', sys:J(1), pasteId:'a', chunk:{i:0, n:1}, added:sigs('AAA', 1, 1)}));
  ok(run(c, {op:'sig.paste', sys:J(3), pasteId:'b', chunk:{i:0, n:1}, added:sigs('CCC', 1, 1)}));
  ok(run(c, {op:'sig.set', sys:J(1), id:'AAA-001', fields:{link:id}})); ok(run(c, {op:'sig.set', sys:J(3), id:'CCC-001', fields:{link:id}}));
  ok(run(c, {op:'pass.add', link:id, pilot:'Fiofka', shipType:587, mass:1e6}));
  assert.match(run(c, {op:'link.split', id, via:J(3)}).error, /not already an end/);
  const r = ok(run(c, {op:'link.split', id, via:J(2)}));
  const [l1, l2] = r.emitted[0].ids;
  assert.deepEqual([l1, l2], [lid(J(1), J(2)), lid(J(2), J(3))]); assert.equal(c.links[id], undefined);
  assert.equal(c.sigs[J(1)]['AAA-001'].link, l1); assert.equal(c.sigs[J(3)]['CCC-001'].link, l2);
  assert.deepEqual([c.links[l1].a, c.links[l1].b, c.links[l1].wh, c.links[l1].mass], [J(1), J(2), 'C247', 'half']);
  assert.deepEqual([c.links[l2].a, c.links[l2].b, c.links[l2].mass], [J(2), J(3), 'normal']);
  assert.equal(c.passages[l1].length, 1); assert.ok(c.systems[J(2)]);
  assert.equal(c.tomb['l' + id], c.seq);
});

test('apply is deterministic and idempotent by opId', () => {
  const ops = [{op:'link.add', a:J(1), b:J(2), type:'wormhole'}, {op:'sys.add', id:J(3), from:J(2)}, {op:'link.add', a:J(2), b:J(3), type:'wormhole', wh:'H296'},
    {op:'sys.set', id:J(2), fields:{name:'Static', labels:['S']}}, {op:'pass.add', link:lid(J(1), J(2)), pilot:'Decxus', shipType:587, mass:null},
    {op:'sig.paste', sys:J(2), pasteId:'p', chunk:{i:0, n:1}, added:sigs('XYZ', 0, 5)}, {op:'home.set', id:J(1)}, {op:'sys.del', ids:[J(3)]}].map((o, i) => ({...o, opId:'d' + i}));
  const play = () => { const c = empty(); for (const o of ops) ok(apply(c, {...o, base:c.seq, epoch:0}, {seq:c.seq + 1, by:'Fiofka', now:T0 + c.seq, data})); return c; };
  const a = play(), b = play();
  assert.deepEqual(snapshot(a), snapshot(b));
  const before = snapshot(a), dup = apply(a, {...ops[3], base:a.seq, epoch:0, fields:{name:'Changed'}}, {seq:a.seq + 1});
  assert.equal(dup.dropped, 'duplicate'); assert.deepEqual(dup.emitted, []); assert.deepEqual(snapshot(a), before);
  assert.equal(fromSnapshot(snapshot(a)) && apply(fromSnapshot(snapshot(a)), {...ops[0], base:0, epoch:0}).dropped, 'duplicate', 'the opId window survives a snapshot');
});

test('sys.del cascades and skips locked', () => {
  const c = chainOf([J(1), J(2)], [J(2), J(3)], [J(3), J(4)]);
  ok(run(c, {op:'sig.paste', sys:J(2), pasteId:'p', chunk:{i:0, n:1}, added:sigs('AAA', 1, 2)}));
  ok(run(c, {op:'sig.paste', sys:J(3), pasteId:'q', chunk:{i:0, n:1}, added:sigs('CCC', 1, 1)}));
  ok(run(c, {op:'sig.set', sys:J(3), id:'CCC-001', fields:{link:lid(J(2), J(3))}}));
  ok(run(c, {op:'pass.add', link:lid(J(2), J(3)), pilot:'Fiofka', shipType:587, mass:null}));
  ok(run(c, {op:'struct.set', sys:J(2), id:'s1', fields:{typeId:35832, name:'Astra'}}));
  ok(run(c, {op:'sys.set', id:J(4), fields:{locked:true}}));
  const r = ok(run(c, {op:'sys.del', ids:[J(2), J(4)]}));
  assert.deepEqual(r.emitted[0].ids, [J(2)]); assert.deepEqual(r.emitted[0].skipped, [J(4)]);
  assert.equal(c.systems[J(2)], undefined); assert.ok(c.systems[J(4)]);
  assert.deepEqual(Object.keys(c.links), [lid(J(3), J(4))]);
  assert.equal(c.sigs[J(2)], undefined); assert.equal(c.structs[J(2)], undefined); assert.equal(c.passages[lid(J(2), J(3))], undefined);
  assert.equal(c.sigs[J(3)]['CCC-001'].link, undefined, 'the far end sig is unlinked');
  assert.equal(c.systems[J(1)].idle, T0, 'J1 lost its last link');
  assert.equal(run(c, {op:'sys.del', ids:[J(4)]}).error, 'the system is locked');
});

test('link.add rejects a gate between non-adjacent systems and any wormhole link to Zarzakh (gates to Zarzakh allowed, D-24)', () => {
  const c = empty();
  assert.match(run(c, {op:'link.add', a:30000142, b:30000145, type:'gate'}).error, /not joined by a gate/);
  ok(run(c, {op:'link.add', a:30000142, b:30000144, type:'gate'}));
  assert.equal(run(c, {op:'link.add', a:30000144, b:ZARZAKH, type:'wormhole'}).error, 'Zarzakh has no wormholes');
  assert.equal(run(c, {op:'link.add', a:J(1), b:ZARZAKH, type:'wormhole'}).error, 'Zarzakh has no wormholes');
  ok(run(c, {op:'link.add', a:30000144, b:ZARZAKH, type:'gate'}));
  ok(run(c, {op:'link.add', a:J(1), b:30000142, type:'wormhole'}));
  assert.match(run(c, {op:'link.add', a:J(1), b:30000142, type:'bridge', second:true}).error, /known space/);
  assert.match(run(c, {op:'link.split', id:lid(30000142, 30000144), via:30000145}).error, /not joined by a gate/);
  assert.equal(run(c, {op:'link.split', id:lid(J(1), 30000142), via:ZARZAKH}).error, 'Zarzakh has no wormholes');
});

test('LWW: later seq wins per field; an update with base older than the tombstone is dropped; add brings it back', () => {
  const c = chainOf([J(1), J(2)]), at = (op, seq, base = seq - 1) => apply(c, {opId:'lww' + seq, base, epoch:0, ...op}, {seq, by:'Decxus', now:T0});
  ok(at({op:'sys.set', id:J(1), fields:{name:'Ten'}}, 10));
  ok(at({op:'sys.set', id:J(1), fields:{name:'Nine', tag:'N'}}, 9)); // arrives late: name loses, tag is new
  assert.equal(c.systems[J(1)].name, 'Ten'); assert.equal(c.systems[J(1)].tag, 'N');
  ok(at({op:'sys.set', id:J(1), fields:{name:'Eleven'}}, 11)); assert.equal(c.systems[J(1)].name, 'Eleven');
  assert.deepEqual(at({op:'sys.set', id:J(1), fields:{name:'Old'}}, 8).emitted, [], 'every field older: nothing to do');
  ok(at({op:'link.del', id:lid(J(1), J(2))}, 12));
  assert.equal(at({op:'link.set', id:lid(J(1), J(2)), fields:{mass:'half'}}, 13, 11).dropped, 'deleted', 'written before the delete');
  assert.equal(at({op:'link.set', id:lid(J(1), J(2)), fields:{mass:'half'}}, 14, 12).error, 'unknown link', 'written after seeing it: a real error');
  ok(at({op:'sys.del', ids:[J(2)]}, 15));
  assert.equal(at({op:'sys.set', id:J(2), fields:{name:'Ghost'}}, 16, 14).dropped, 'deleted');
  assert.equal(at({op:'sig.paste', sys:J(2), pasteId:'g', chunk:{i:0, n:1}, added:sigs('GHO', 1, 1)}, 17, 14).dropped, 'deleted');
  ok(at({op:'link.add', a:J(1), b:J(2), type:'wormhole'}, 18, 10)); // an explicit add brings both back, whatever its base
  assert.ok(c.systems[J(2)]); assert.ok(c.links[lid(J(1), J(2))]); assert.equal(c.tomb['s' + J(2)], undefined);
  ok(at({op:'sys.set', id:J(2), fields:{name:'Back'}}, 19, 10)); assert.equal(c.systems[J(2)].name, 'Back');
  ok(at({op:'home.set', id:J(1)}, 21)); ok(at({op:'home.set', id:J(2)}, 20)); assert.equal(c.home, J(1), 'home is LWW too');
});

test('chain.clear bumps epoch; old-epoch ops dropped', () => {
  const c = chainOf([J(1), J(2)]); ok(run(c, {op:'home.set', id:J(1)}));
  const queued = {op:'sys.set', opId:'q', base:c.seq, epoch:0, id:J(1), fields:{name:'Queued'}};
  const r = ok(run(c, {op:'chain.clear'}));
  assert.equal(c.epoch, 1); assert.equal(r.emitted[0].epoch, 0);
  assert.deepEqual([Object.keys(c.systems).length, Object.keys(c.links).length, c.home, Object.keys(c.tomb).length], [0, 0, null, 0]);
  assert.equal(apply(c, queued, {seq:c.seq + 1}).dropped, 'old epoch');
  assert.equal(apply(c, {...queued, opId:'q2', op:'sys.add', epoch:0}, {seq:c.seq + 1}).dropped, 'old epoch');
  assert.equal(apply(c, {...queued, opId:'q3', epoch:2}, {seq:c.seq + 1}).error, 'unknown chain epoch');
  ok(run(c, {op:'sys.add', id:J(1)})); assert.equal(c.systems[J(1)].name, undefined);
});

test('infer: D-20 rules in order, one case per row, including shipItem change in k-space and into J-space', () => {
  const chain = new Set([30000142, 30002187]), ctx = {tracking:true, isJ, adjacent:data.adjacent, onChain:id => chain.has(id)};
  const at = (system, shipItem = 1) => ({system, shipItem});
  const cases = [
    [at(30000142), at(30000144), {...ctx, tracking:false}, 'none', /tracking/],         // 1 tracking off
    [at(null), at(30000144), ctx, 'none', /unknown/],                                    // 1 A unknown
    [at(30000142), {}, ctx, 'none', /unknown/],                                          // 1 B unknown
    [at(30000142, 1), at(30000144, 2), ctx, 'none', /known space/],                      // 2 ship changed, B in k-space (even though adjacent)
    [at(J(1), 1), at(J(2), 2), ctx, 'ask', /J-space/],                                   // 2 ship changed into J-space
    [at(30000142), at(J(2)), {...ctx, shipItemChanged:true}, 'ask', /J-space/],          // 2 the caller's flag wins
    [at(30000142), at(30000144), ctx, 'gate', /gate/],                                   // 3 adjacent
    [at(30000144), at(ZARZAKH), ctx, 'gate', /gate/],                                    // 3 gates into Zarzakh are gates
    [at(30000142), at(ZARZAKH), ctx, 'ask', /Zarzakh/],                                  // MC-09 guard
    [at(30000142), at(J(5)), ctx, 'wormhole', /J-space/],                                // 4 B in J-space
    [at(J(5)), at(30000145), ctx, 'wormhole', /J-space/],                                // 4 A in J-space
    [at(30000142), at(30002187), ctx, 'wormhole', /both on the chain/],                  // 4 both k-space, both on the chain
    [at(30000142), at(30000145), ctx, 'ask', /off the chain/],                           // 5 everything else
    [at(32000001), at(30000145), ctx, 'ask', /off the chain/],                           // Abyssal is not J-space
  ];
  for (const [a, b, x, kind, reason] of cases) { const r = infer(a, b, x); assert.equal(r.kind, kind, JSON.stringify([a, b])); assert.match(r.reason, reason); }
  assert.equal(infer(at(J(1)), at(J(1)), ctx).kind, 'none');
});

test('timeLeft for fresh/decaying/eol/critical, estimated flag, untyped link uses longest lifetime', () => {
  const T = data.types, l = o => ({type:'wormhole', wh:'Z142', time:'fresh', born:T0, timeAt:T0, timeEstimated:false, ...o});
  let r = timeLeft(l(), T, T0 + 10 * H);
  assert.deepEqual([r.under, r.stage, r.estimated], [38, 'fresh', false]);
  r = timeLeft(l(), T, T0 + 30 * H); assert.deepEqual([r.under, r.stage, r.estimated], [18, 'decaying', true], 'crossed 24 h by estimate');
  r = timeLeft(l({wh:'C247'}), T, T0); assert.deepEqual([r.under, r.stage], [16, 'decaying'], 'a 16 h type is never fresh');
  r = timeLeft(l({time:'decaying', timeAt:T0 + 30 * H}), T, T0 + 31 * H); assert.deepEqual([r.under, r.stage, r.estimated], [17, 'decaying', false]);
  r = timeLeft(l({time:'eol', timeAt:T0 + H}), T, T0 + 2 * H); assert.deepEqual([r.under, r.stage, r.estimated], [3, 'eol', false]);
  r = timeLeft(l({time:'eol', timeAt:T0 + H}), T, T0 + 4.5 * H); assert.deepEqual([r.under, r.stage, r.estimated], [0.5, 'critical', true]);
  r = timeLeft(l({time:'critical', timeAt:T0}), T, T0 + 0.25 * H); assert.deepEqual([r.under, r.stage, r.estimated], [0.75, 'critical', false], 'critical is a real stage (D-32)');
  r = timeLeft(l({time:'critical', timeAt:T0, timeEstimated:true}), T, T0); assert.equal(r.estimated, true);
  r = timeLeft(l({time:'critical', timeAt:T0}), T, T0 + 5 * H); assert.equal(r.under, 0);
  // untyped and K162 links use the table's longest lifetime (48 h here), or maxLifetimeH when given
  assert.equal(timeLeft(l({wh:undefined}), T, T0).under, 48); assert.equal(timeLeft(l({wh:'K162'}), T, T0).under, 48);
  assert.equal(timeLeft(l({wh:'K162'}), T, T0, 24).under, 24); assert.equal(timeLeft(l({wh:'Q999'}), {}, T0).under, 48);
  // a pilot-set stage takes precedence over the type's lifetime
  r = timeLeft(l({wh:'C247', time:'eol', timeAt:T0 + 20 * H}), T, T0 + 21 * H); assert.deepEqual([r.under, r.stage], [3, 'eol']);
  r = timeLeft(l({wh:'C247', time:'fresh', timeAt:T0 + 10 * H}), T, T0 + 10 * H); assert.deepEqual([r.under, r.stage, r.estimated], [24, 'decaying', true]);
  assert.deepEqual(timeLeft({type:'gate', time:'fresh'}, T, T0), {under:null, estimated:false, stage:'fresh', end:null});
});

test('housekeep advances stages by estimate, collapses and removes as FR-11, keeps locked and home, returns nextDue', () => {
  const c = empty(), hk = now => housekeep(c, now, data), play = (ops, now) => { for (const o of ops) ok(apply(c, o, {seq:c.seq + 1, by:'room', now, data})); };
  ok(run(c, {op:'link.add', a:J(1), b:J(2), type:'wormhole', wh:'Z142'}));
  ok(run(c, {op:'link.add', a:30000142, b:30000144, type:'gate'}));
  for (const id of [J(7), J(8), J(9)]) ok(run(c, {op:'sys.add', id}));
  ok(run(c, {op:'sys.set', id:J(7), fields:{locked:true}})); ok(run(c, {op:'home.set', id:J(8)}));
  const id = lid(J(1), J(2)), l = c.links[id];
  let r = hk(T0 + H);
  assert.deepEqual(r.ops, []); assert.equal(r.nextDue, T0 + 24 * H, 'first due: J9 alone for 24 h, and the decay at 48-24 h');
  r = hk(T0 + 24 * H);
  assert.deepEqual(r.ops.map(o => o.op), ['link.set', 'sys.del']);
  assert.deepEqual(r.ops[0].fields, {time:'decaying'}); assert.equal(r.ops[0].estimated, true); assert.equal(r.ops[0].at, T0 + 24 * H);
  assert.deepEqual(r.ops[1].ids, [J(9)], 'locked J7 and home J8 stay');
  assert.equal(r.nextDue, T0 + 44 * H);
  play(r.ops, T0 + 24 * H); assert.equal(l.time, 'decaying'); assert.equal(l.timeEstimated, true); assert.equal(c.systems[J(9)], undefined);
  assert.equal(apply(c, r.ops[0], {seq:c.seq + 1, by:'room'}).dropped, 'duplicate', 'a second alarm run cannot double-apply');
  r = hk(T0 + 46 * H); assert.deepEqual(r.ops.map(o => o.fields.time), ['eol']); play(r.ops, T0 + 46 * H);
  assert.equal(hk(T0 + 46 * H).nextDue, T0 + 47 * H);
  r = hk(T0 + 47.5 * H); assert.deepEqual(r.ops[0].fields, {time:'critical'}); play(r.ops, T0 + 47.5 * H);
  assert.equal(hk(T0 + 47.5 * H).nextDue, T0 + 49 * H, 'collapse at the end plus 1 h');
  r = hk(T0 + 49 * H); assert.deepEqual(r.ops[0].fields, {collapsed:T0 + 49 * H}); play(r.ops, T0 + 49 * H);
  assert.ok(l.collapsed); assert.equal(hk(T0 + 50 * H).nextDue, T0 + 73 * H, 'removed 24 h after collapse');
  r = hk(T0 + 73 * H); assert.deepEqual(r.ops.map(o => o.op), ['link.del']); play(r.ops, T0 + 73 * H);
  assert.equal(c.links[id], undefined); assert.ok(c.links[lid(30000142, 30000144)], 'gates never collapse');
  // J1 and J2 are now alone; a pilot in J2 keeps it
  r = housekeep(c, T0 + 97 * H, {...data, pilots:[J(2)]});
  assert.deepEqual(r.ops.map(o => [o.op, o.ids]), [['sys.del', [J(1)]]]); assert.equal(r.nextDue, T0 + 98 * H);
  // a pilot's own stage wins over the estimate
  const d = empty(); ok(run(d, {op:'link.add', a:J(1), b:J(2), type:'wormhole', wh:'Z142'}));
  ok(run(d, {op:'link.set', id, fields:{time:'eol'}}, {now:T0 + 2 * H}));
  assert.equal(housekeep(d, T0 + 3 * H, data).nextDue, T0 + 5 * H, 'critical due 1 h before the pilot-set end');
  assert.deepEqual(housekeep(empty(), T0), {ops:[], nextDue:null});
});

test('layout keeps pinned systems and has no overlaps for a 300-system fixture', () => {
  let seed = 7; const rnd = k => (seed = (seed * 1103515245 + 12345) % 2147483648) % k;
  const c = empty();
  ok(run(c, {op:'sys.add', id:J(1)}));
  for (let i = 2; i <= 300; i++) ok(run(c, {op:'link.add', a:J(1 + rnd(i - 1)), b:J(i), type:'wormhole'}));
  for (let k = 0; k < 40; k++) run(c, {op:'link.add', a:J(1 + rnd(300)), b:J(1 + rnd(300)), type:'wormhole', second:true});
  const pinned = [];
  for (let k = 0; k < 20; k++) { const id = J(2 + rnd(299)); if (pinned.includes(id)) continue; pinned.push(id); ok(run(c, {op:'sys.set', id, fields:{x:-4000 + k * 40, y:300 + 7 * k}})); }
  ok(run(c, {op:'sys.set', id:pinned[0], fields:{locked:true}}));
  ok(run(c, {op:'home.set', id:J(1)}));
  const t = performance.now(), pos = layout(c, {pinned:pinned.slice(1)}), ms = performance.now() - t;
  const ids = Object.keys(pos);
  assert.equal(ids.length, 300); assert.ok(ms < 200, `layout took ${ms} ms`);
  for (const id of pinned) assert.deepEqual(pos[id], {x:c.systems[id].x, y:c.systems[id].y});
  assert.deepEqual(pos[J(1)], {x:c.systems[J(1)].x, y:c.systems[J(1)].y}, 'the root stays put');
  for (let i = 0; i < ids.length; i++) {
    const p = pos[ids[i]]; assert.ok(Number.isInteger(p.x) && Math.abs(p.x) <= GRID.max && Number.isInteger(p.y) && Math.abs(p.y) <= GRID.max);
    for (let j = i + 1; j < ids.length; j++) { const q = pos[ids[j]]; assert.ok(Math.abs(p.x - q.x) >= GRID.nodeW || Math.abs(p.y - q.y) >= GRID.nodeH, `${ids[i]} overlaps ${ids[j]}`); }
  }
  // a tree is layered: every child sits one column right of its parent
  const line = chainOf([J(1), J(2)], [J(2), J(3)]), lp = layout(line, {root:J(1)});
  assert.deepEqual([lp[J(2)].x - lp[J(1)].x, lp[J(3)].x - lp[J(2)].x], [GRID.col, GRID.col]);
  assert.deepEqual(layout(empty()), {});
});

test('snapshot round trip', () => {
  const c = chainOf([J(1), J(2)], [J(2), J(3)]);
  ok(run(c, {op:'sys.set', id:J(2), fields:{name:'Static', labels:['A'], notes:'hi', locked:true, status:'target'}}));
  ok(run(c, {op:'sig.paste', sys:J(2), pasteId:'p', chunk:{i:0, n:1}, added:sigs('ABC', 1, 3)}));
  ok(run(c, {op:'sig.set', sys:J(2), id:'ABC-001', fields:{link:lid(J(1), J(2)), type:'C247'}}));
  ok(run(c, {op:'sig.del', sys:J(2), ids:['ABC-003'], after:30000}));
  ok(run(c, {op:'sig.paste', sys:J(3), pasteId:'held', chunk:{i:1, n:2}, added:sigs('DEF', 1, 1), removed:[]}));
  ok(run(c, {op:'pass.add', link:lid(J(2), J(3)), pilot:'Decxus', shipType:11182, mass:null}));
  ok(run(c, {op:'struct.set', sys:J(3), id:'s1', fields:{typeId:35832, name:'Astra', state:'anchoring', until:T0 + H}}));
  ok(run(c, {op:'home.set', id:J(1)})); ok(run(c, {op:'sys.add', id:J(9)})); ok(run(c, {op:'sys.del', ids:[J(9)]}));
  const s = snapshot(c), json = JSON.stringify(s);
  assert.deepEqual(fromSnapshot(json), c); assert.deepEqual(fromSnapshot(s), c);
  assert.ok(!json.includes('"labels":[]') && !json.includes('"saveMass":false'), 'defaults are left out');
  const d = fromSnapshot(json), next = {op:'sys.set', opId:'after', base:c.seq, epoch:0, id:J(1), fields:{name:'Same'}};
  apply(c, next, {seq:c.seq + 1, now:T0}); apply(d, next, {seq:d.seq + 1, now:T0}); assert.deepEqual(d, c, 'a restored chain behaves the same');
  assert.throws(() => fromSnapshot({v:2}), /version/);
  // diffSince: the ops after a seq, or null when the log no longer reaches back
  const log = [3, 4, 5].map(seq => ({seq}));
  assert.deepEqual(diffSince(log, 3), [{seq:4}, {seq:5}]); assert.deepEqual(diffSince(log, 2), log); assert.equal(diffSince(log, 1), null); assert.deepEqual(diffSince([], 9), []);
});

test('applyView returns only changed and removed entities', () => {
  const room = chainOf([J(1), J(2)], [J(2), J(3)]), phone = fromSnapshot(snapshot(room)), full = view(phone);
  assert.deepEqual([full.systems.length, full.links.length], [3, 2]);
  const out = [];
  const send = op => { const r = ok(run(room, op)); out.push(...r.emitted); };
  send({op:'sys.set', id:J(1), fields:{name:'Renamed'}});
  send({op:'sig.paste', sys:J(3), pasteId:'p', chunk:{i:0, n:1}, added:sigs('ABC', 1, 1)});
  send({op:'sig.set', sys:J(3), id:'ABC-001', fields:{link:lid(J(2), J(3))}});
  let d = applyView(phone, out.splice(0));
  assert.equal(d.seq, room.seq);
  assert.deepEqual(d.changed.systems.map(s => s.id), [J(1)]); assert.equal(d.changed.systems[0].name, 'Renamed'); assert.equal(d.changed.systems[0].v, undefined);
  assert.deepEqual(d.changed.links.map(l => [l.id, l.sigB]), [[lid(J(2), J(3)), 'ABC-001']]);
  assert.deepEqual(d.changed.sigs.map(s => [s.sys, s.id]), [[J(3), 'ABC-001']]);
  assert.deepEqual(d.removed, {systems:[], links:[], sigs:[]});
  send({op:'sys.del', ids:[J(3)]});
  d = applyView(phone, out.splice(0));
  assert.deepEqual(d.changed.systems.map(s => s.id), []); assert.deepEqual(d.changed.links, []);
  assert.deepEqual(d.removed, {systems:[J(3)], links:[lid(J(2), J(3))], sigs:[{sys:J(3), id:'ABC-001'}]});
  send({op:'home.set', id:J(2)});
  d = applyView(phone, out.splice(0)); assert.equal(d.home, J(2)); assert.deepEqual(d.changed.systems.map(s => s.id), [J(2)]);
  assert.deepEqual(snapshot(phone), snapshot(room), 'the phone ends where the room is');
  send({op:'chain.clear'});
  d = applyView(phone, out.splice(0)); assert.equal(d.epoch, 1); assert.deepEqual(d.removed.systems.sort(), [J(1), J(2)]); assert.deepEqual(d.removed.links, [lid(J(1), J(2))]);
  assert.deepEqual(applyView(phone, []), {seq:phone.seq, epoch:1, changed:{systems:[], links:[], sigs:[]}, removed:{systems:[], links:[], sigs:[]}});
});

test('search ranks exact, prefix, word start, then anywhere', () => {
  const names = {30000142:['Jita', 0.9], 30000144:['Perimeter', 1], 30002187:['Amarr', 1], 31000005:'Thera', 31002238:'J123456', 30001:'New Jitaville', 30002:'Ajita'};
  assert.deepEqual(search(names, 'jita').map(r => r.name), ['Jita', 'New Jitaville', 'Ajita']);
  assert.deepEqual(search(names, ' 1234 '), [{id:31002238, name:'J123456'}]);
  assert.deepEqual(search([[1, 'Abc'], [2, 'Abcd']], 'ab', 1), [{id:1, name:'Abc'}]);
  assert.deepEqual(search(new Map([[5, 'Thera']]), 'THE'), [{id:5, name:'Thera'}]);
  assert.deepEqual(search(names, ''), []);
});

test('Wanderer tables map every enum both ways, with the D-31 time mapping', () => {
  assert.deepEqual(WANDERER.type.map((t, i) => [t, i]), [['wormhole', 0], ['gate', 1], ['bridge', 2]]);
  assert.deepEqual(WANDERER.mass, MASS); assert.deepEqual(WANDERER.size, SIZES);
  for (const s of STATUS) { const i = WANDERER.status.indexOf(s); assert.ok(i >= 0, s); assert.equal(WANDERER.status[i], s); }
  assert.deepEqual(Object.fromEntries(STATUS.map(s => [s, WANDERER.status.indexOf(s)])), {none:0, home:8, friendly:1, lookingFor:7, warning:2, target:3, dangerous:5});
  assert.deepEqual([4, 6].map(i => WANDERER.status[i]), ['target', 'dangerous'], 'secondary target and danger import as the plain states');
  const T = data.types, l = (time, wh) => ({type:'wormhole', time, wh});
  assert.deepEqual([l('critical'), l('eol'), l('decaying'), l('fresh', 'C247'), l('fresh', 'H296'), l('fresh', 'Z142'), l('fresh'), l('fresh', 'K162')].map(x => timeToWanderer(x, T)), [1, 2, 5, 4, 5, 6, 6, 6]);
  assert.deepEqual([4.5, 16, 24, 48, 0].map(lifetimeBucket), [3, 4, 5, 6, 6]);
  assert.deepEqual([0, 1, 2, 3, 4, 5, 6].map(timeFromWanderer), ['fresh', 'critical', 'eol', 'eol', 'eol', 'decaying', 'fresh']);
  const c = chainOf([J(1), J(2)]);
  ok(run(c, {op:'sys.set', id:J(1), fields:{name:'Home', status:'friendly', labels:['A'], tag:'H'}}));
  ok(run(c, {op:'link.set', id:lid(J(1), J(2)), fields:{mass:'verge', time:'eol', size:'XL', wh:'C247'}}));
  const w = toWanderer(c, {types:T});
  assert.deepEqual(w.connections[0], {solar_system_source:J(1), solar_system_target:J(2), type:0, mass_status:2, time_status:2, ship_size_type:3, locked:false, wormhole_type:'C247'});
  assert.equal(w.systems.find(s => s.solar_system_id === J(1)).status, 1);
  const {chain:back, skipped} = fromWanderer(JSON.stringify(w), {now:T0, data});
  assert.deepEqual(skipped, []);
  assert.deepEqual([back.systems[J(1)].name, back.systems[J(1)].status, back.systems[J(1)].labels, back.systems[J(1)].x], ['Home', 'friendly', ['A'], c.systems[J(1)].x]);
  const bl = back.links[lid(J(1), J(2))]; assert.deepEqual([bl.mass, bl.time, bl.size, bl.wh], ['verge', 'eol', 'XL', 'C247']);
});

test('10,000 random valid ops on a 300-system chain stay within the caps in under 1 s', () => {
  let seed = 42; const rnd = k => (seed = (seed * 1103515245 + 12345) % 2147483648) % k, pick = a => a[rnd(a.length)];
  const c = empty();
  for (let i = 1; i <= 300; i++) ok(run(c, {op:'sys.add', id:J(i)}));
  for (let i = 2; i <= 300; i++) ok(run(c, {op:'link.add', a:J(1 + rnd(i - 1)), b:J(i), type:'wormhole'}));
  const sys = () => J(1 + rnd(300)), link = () => pick(Object.keys(c.links)) || '1-2-0', sigOf = () => `S${'ABCDEFGHIJ'[rnd(10)]}Z-${String(rnd(40)).padStart(3, '0')}`;
  const make = [
    () => ({op:'sys.add', id:sys()}), () => ({op:'sys.set', id:sys(), fields:{name:'N' + rnd(99), status:pick(STATUS), labels:[pick(['A', 'B'])]}}),
    () => ({op:'sys.move', moves:[{id:sys(), x:rnd(9000) - 4500, y:rnd(9000) - 4500}]}), () => ({op:'sys.set', id:sys(), fields:{locked:rnd(4) === 0}}),
    () => ({op:'sys.del', ids:[sys()]}), () => { const a = sys(); return {op:'link.add', a, b:a === J(300) ? J(1) : a + 1 + rnd(J(300) - a), type:'wormhole', second:rnd(5) === 0}; },
    () => ({op:'link.set', id:link(), fields:{mass:pick(MASS), time:pick(TIME), size:pick(SIZES)}}), () => ({op:'link.del', id:link()}),
    () => ({op:'link.split', id:link(), via:sys()}), () => ({op:'pass.add', link:link(), pilot:pick(['Fiofka', 'Decxus']), shipType:587, mass:rnd(2) ? null : 1e6}),
    () => ({op:'sig.paste', sys:sys(), pasteId:'p' + rnd(1e6), chunk:{i:0, n:1}, added:Array.from({length:rnd(5)}, () => ({id:sigOf(), kind:'sig', group:pick(['wormhole', 'gas', 'data'])})), removed:[sigOf()]}),
    () => { const s = sys(), g = c.sigs[s] && Object.keys(c.sigs[s]); return g?.length ? {op:'sig.set', sys:s, id:pick(g), fields:{group:pick(['wormhole', 'relic'])}} : {op:'home.set', id:s}; },
    () => ({op:'sig.del', sys:sys(), ids:[sigOf()], after:1000}), () => ({op:'sig.undo', sys:sys(), ids:[sigOf()]}),
    () => ({op:'struct.set', sys:sys(), id:'s' + rnd(30), fields:{typeId:35832, name:'Astra'}}), () => ({op:'struct.del', sys:sys(), id:'s' + rnd(30)}),
    () => ({op:'home.set', id:rnd(3) ? sys() : null}),
  ];
  const t = performance.now();
  let errors = 0;
  for (let k = 0; k < 10000; k++) {
    const op = make[rnd(make.length)]();
    assert.equal(validate({opId:'x', base:0, epoch:0, ...op}), null, JSON.stringify(op));
    if (run(c, op, {now:T0 + k * 1000}).error) errors++;
  }
  const ms = performance.now() - t;
  assert.ok(ms < 1000, `10,000 ops took ${ms} ms`);
  assert.ok(errors < 5000, `${errors} rejected`);
  // invariants
  const nSys = Object.keys(c.systems).length, nLinks = Object.keys(c.links).length;
  assert.ok(nSys <= CAPS.systems && nLinks <= CAPS.links);
  for (const l of Object.values(c.links)) assert.ok(c.systems[l.a] && c.systems[l.b], `link ${l.id} has both ends`);
  let sigTotal = 0, structTotal = 0;
  for (const [s, g] of Object.entries(c.sigs)) { assert.ok(c.systems[s]); for (const x of Object.values(g)) { if (!x.gone) sigTotal++; if (x.link) { const l = c.links[x.link]; assert.ok(l && (l.a === +s || l.b === +s) && x.group === 'wormhole'); } } }
  for (const [s, g] of Object.entries(c.structs)) { assert.ok(c.systems[s]); structTotal += Object.keys(g).length; assert.ok(Object.keys(g).length <= CAPS.structsPerSys); }
  assert.ok(sigTotal <= CAPS.sigs && structTotal <= CAPS.structs);
  for (const [k, ps] of Object.entries(c.passages)) { assert.ok(c.links[k]); assert.ok(ps.length <= CAPS.passPerLink); }
  assert.ok(Object.values(c.passages).flat().length <= CAPS.passages);
  assert.ok(c.home === null || c.systems[c.home]);
  assert.ok(c.ops.length <= CAPS.opIds);
  assert.deepEqual(fromSnapshot(snapshot(c)), c);
});
