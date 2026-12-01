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
