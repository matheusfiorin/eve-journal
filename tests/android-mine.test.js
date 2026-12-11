// The Android Mine adapter (android/js/plan/mine.js) on the fixture market: belts when the hubs have prices, and a
// clear "no prices" answer instead of an empty belt list when the order book is empty.
import test from 'node:test';
import assert from 'node:assert/strict';
import {market} from '../scripts/android-plan-fixture.mjs';
import {api} from '../android/js/plan/mine.js';
import {graph} from '../route.js';
import {book} from '../market.js';

const m = market(), g = graph(m.universe);
const plan = regions => api({graph:() => g, meta:() => m.meta, book:() => book(regions)})['mine.plan'];
const args = {from:30000142, maxJumps:5, lowsec:false, me:{name:'Fiofka', location:30000142}};

test('with hub prices, belts are ranked and the answer says it is priced', () => {
  const r = plan(m.regions)(args);
  assert.equal(r.ready, true);assert.equal(r.priced, true);assert.ok(r.me.sites.length > 0);
});
test('with no hub buy orders, the answer says ore is unpriced rather than that no belts exist', () => {
  const r = plan([])(args);
  assert.equal(r.ready, true);assert.equal(r.priced, false);assert.deepEqual(r.me.sites, []);
});
