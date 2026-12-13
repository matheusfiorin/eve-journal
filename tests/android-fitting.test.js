// The Android fitting engine's JVM test (FittingEngineTest) reads the web's synthetic dogma pack as JSON. Keep that copy
// in step: when the fixture changes, regenerate it with
//   node -e "import('./tests/fixtures/dogma-pack.js').then(m => process.stdout.write(JSON.stringify(m.RAW)))" > android/app/src/test/resources/dogma-pack.json
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';
import {RAW, T} from './fixtures/dogma-pack.js';
import {OUT} from '../scripts/bundle-android.mjs';

test('the Android test copy of the dogma pack matches the fixture', () => {
  assert.deepEqual(JSON.parse(readFileSync(new URL('../android/app/src/test/resources/dogma-pack.json', import.meta.url), 'utf8')), JSON.parse(JSON.stringify(RAW)));
});

test('the bridge says whether a module takes a charge, from the loaded pack', () => {
  const ctx = {}; vm.createContext(ctx); vm.runInContext(readFileSync(OUT, 'utf8'), ctx);
  const p = ctx.EchelonPlanners, canLoad = (module, charge) => JSON.parse(p.call('fitting.canLoad', {module, charge}));
  assert.throws(() => p.call('fitting.canLoad', {module:T.autocannon, charge:T.ammo}), /fitting\.load/);
  p.call('fitting.load', {pack:RAW});
  assert.equal(canLoad(T.autocannon, T.ammo), true);
  assert.equal(canLoad(T.plate, T.ammo), false);
  assert.equal(canLoad(T.autocannon, T.drone), false);
});
