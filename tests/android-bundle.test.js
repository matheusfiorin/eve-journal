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
});

test('the bundle gives the pilot title model.js gives', async () => {
  const ctx = {}; vm.createContext(ctx); vm.runInContext(await readFile(OUT, 'utf8'), ctx);
  const {pilotTitle, pilotRoles} = await import('../model.js');
  const groups = [{name:'Gunnery', types:[3300]}, {name:'Spaceship Command', types:[3327]}, {name:'Production', types:[3380]}, {name:'Science', types:[3402]}];
  const groupOf = id => groups.find(g => g.types.includes(id))?.name;
  const p = ctx.EchelonPlanners;
  for (const skills of [
    {total_sp:125000, skills:[{skill_id:3300, skillpoints_in_skill:90000}, {skill_id:3327, skillpoints_in_skill:200000}]},
    {total_sp:30e6, skills:[{skill_id:3380, skillpoints_in_skill:5e6}, {skill_id:3402, skillpoints_in_skill:4e6}, {skill_id:3300, skillpoints_in_skill:6e6}]},
    {total_sp:0, skills:[]},
  ]) {
    const out = JSON.parse(p.call('pilot.title', {skills, groups}));
    assert.equal(out.title, pilotTitle(skills, groupOf));
    assert.deepEqual(out.roles, pilotRoles(skills, groupOf));
  }
  assert.deepEqual(JSON.parse(p.call('pilot.title', {})), {title:null, roles:[]});
  // Without the groups the website shows no title yet (ui/state.js summary), and the bundle does the same.
  assert.deepEqual(JSON.parse(p.call('pilot.title', {skills:{total_sp:30e6, skills:[{skill_id:3300, skillpoints_in_skill:6e6}]}, groups:null})), {title:null, roles:[]});
});
