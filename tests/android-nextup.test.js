// The Android Next up reads its rows from the planner bundle (android/js/plan/nextup.js): they must be the website's
// rows (nextup.js) for the same pilots, with each `go` turned into an app screen that the app registers.
import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import vm from 'node:vm';
import {OUT} from '../scripts/bundle-android.mjs';
import {nextUp} from '../nextup.js';
import {ROUTES, open} from '../android/js/plan/routes.js';

const NOW = Date.parse('2026-12-10T12:00:00Z');
const at = h => new Date(NOW + h * 3600000).toISOString();
const PILOTS = [
  {key:'fiofka', name:'Fiofka', queue:[{skill_id:3300, start_date:at(-2), finish_date:at(5)}],
    jobs:[{status:'active', end_date:at(-1), product_type_id:2454, runs:2}]},
  {key:'decxus', name:'Decxus', jobs:[{status:'active', end_date:at(3), product_type_id:2456, runs:1}]},
];
const GOALS = [{title:'Get a Retriever', due:'2026-12-20', steps:[{text:'Train Mining Barge I', done:true}, {text:'Buy the hull', done:false}]}];
const OPPS = {start:'Jita', mining:{plan:'Veldspar at Tama', jumps:3, flyable:true, ship:'Venture', kills:0, iskHour:12.4e6}};

async function planners() {
  const ctx = {}; vm.createContext(ctx); vm.runInContext(await readFile(OUT, 'utf8'), ctx);
  return (name, args) => JSON.parse(ctx.EchelonPlanners.call(name, args));
}

test('nextup.steps gives the website rows, in order, with app screens', async () => {
  const call = await planners();
  const args = {me:'fiofka', pilots:PILOTS, haulStops:['Jita', 'Amarr'], goals:GOALS, names:{2454:'Hobgoblin I'}, opportunities:OPPS, now:NOW};
  const got = call('nextup.steps', args);
  const web = nextUp({me:'fiofka', name:'Fiofka', queue:PILOTS[0].queue, opportunities:OPPS, haulStops:['Jita', 'Amarr'], goals:GOALS,
    jobs:[{...PILOTS[0].jobs[0], who:'Fiofka'}, {...PILOTS[1].jobs[0], who:'Decxus'}], nameOf:id => ({2454:'Hobgoblin I'})[id] ?? `#${id}`, now:NOW});
  assert.equal(got.pricing, true);
  assert.deepEqual(got.steps.map(s => s.title), web.map(s => s.title));
  assert.deepEqual(got.steps.map(s => s.why), web.map(s => s.why));
  assert.deepEqual(got.steps.map(s => [s.figure, s.note]), web.map(s => [s.figure ?? null, s.note ?? null]));
  assert.deepEqual(got.steps.map(s => s.open), web.map(s => open(s.go)));
  assert.deepEqual(got.steps.map(s => s.label), ['Training', 'Jobs', 'Mining', 'Hauling', 'Goal']);
  assert.deepEqual(got.steps[0].open, {destination:'Pilot', key:'skills', arg:null});
  assert.ok(got.steps.every(s => !('go' in s)), 'the app gets screens, not website links');
});

test('without market picks the rest still comes, and pricing says so', async () => {
  const call = await planners();
  const got = call('nextup.steps', {me:'decxus', pilots:PILOTS, now:NOW});
  assert.equal(got.pricing, false);
  assert.deepEqual(got.steps.map(s => s.label), ['Jobs'], 'Decxus sent no queue: no training row, the wing’s jobs still count');
  assert.equal(got.steps[0].why, 'Fiofka can collect the output and start the next run.');
  assert.deepEqual(call('nextup.steps', {me:'nobody', now:NOW}), {steps:[], pricing:false});
  assert.equal(call('nextup.steps', {me:'decxus', pilots:PILOTS, opportunities:{}, now:NOW}).pricing, false, 'no picks yet is not pricing');
});

test('every website link in nextup.js opens a screen the app registers', async () => {
  const src = await readFile(new URL('../nextup.js', import.meta.url), 'utf8');
  const gos = [...new Set([...src.matchAll(/go:'([^']+)'/g)].map(m => m[1]))];
  assert.ok(gos.length >= 7);
  for (const go of gos) assert.ok(ROUTES[go], `routes.js has no app screen for ${go}`);
  const kotlin = {
    Pilot: await readFile(new URL('../android/app/src/main/java/com/echelon/eve/fly/FlyFeature.kt', import.meta.url), 'utf8'),
    Plan: await readFile(new URL('../android/app/src/main/java/com/echelon/eve/plan/PlanFeature.kt', import.meta.url), 'utf8'),
  };
  for (const [go, {destination, key}] of Object.entries(ROUTES)) {
    const reg = destination === 'Pilot' ? new RegExp(`register\\(pilot, SubScreen\\("${key}"`) : new RegExp(`register\\(destination, SubScreen\\("${key}"`);
    assert.match(kotlin[destination], reg, `${go}: ${destination} does not register ${key}`);
  }
  assert.equal(open('nope'), null);
  assert.deepEqual(open('exploration', 30000142), {destination:'Plan', key:'explore', arg:'30000142'});
});
