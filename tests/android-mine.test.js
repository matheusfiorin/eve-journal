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
test('ice and gas are valued and placed when the metadata lists them, and stay empty when it does not', () => {
  const noMeta = plan(m.regions)(args);
  assert.deepEqual(noMeta.ice, {ready:false, ship:null, needs:null, fields:[]});
  const t = (n, ore, vol) => ({n, ore, comp:undefined, vol, portion:1, m:[], grades:{[ore]:0}});
  const priced = [{data:{name:'The Forge', stations:{1:[30000142, 'Jita']}, types:{16265:{d:1, s:[], b:[[1, 300000, 1e6]]}, 25275:{d:1, s:[], b:[[1, 20000, 1e6]]}}}}];
  const r = api({graph:() => g, meta:() => ({...m.meta, ice:[t('White Glaze', 16265, 1000)], gas:[t('Amber Mykoserocin', 25275, 10)]}), book:() => book([...m.regions, ...priced])})['mine.plan'](args);
  assert.equal(r.gas.ship.name, 'Venture', 'private skills are taken as level I');
  assert.ok(r.gas.fields.length > 0 && r.gas.fields[0].name === 'Amber Mykoserocin' && r.gas.fields[0].region === 'The Forge');
  assert.notEqual(r.ice.ship?.name, 'Venture');assert.ok(r.ice.fields.length > 0 && r.ice.fields[0].name === 'White Glaze');
  assert.ok(!r.ores.some(o => o.name === 'White Glaze'), 'the ore table keeps to ore');
  const miner = api({graph:() => g, meta:() => ({...m.meta, gas:[t('Amber Mykoserocin', 25275, 10)]}), book:() => book([...m.regions, ...priced])})['mine.plan'](
    {...args, me:{...args.me, skills:{skills:[{skill_id:3386, active_skill_level:5}, {skill_id:32918, active_skill_level:3}]}}});
  assert.deepEqual([miner.gas.ship, miner.gas.needs, miner.gas.fields], [null, 'Gas Cloud Harvesting I', []], 'known skills without the harvesting skill name what is missing');
});
