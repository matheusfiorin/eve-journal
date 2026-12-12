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
test('wormhole gas: hidden in k-space without a gas fit, shown in J-space or with a gas fit, at the fit\'s own rate', () => {
  assert.equal(plan(m.regions)(args).wormholeGas.show, false, 'a pilot in Jita with no gas fit is not shown wormhole gas');
  const t = (n, ore, vol) => ({n, ore, comp:undefined, vol, portion:1, m:[], grades:{[ore]:0}});
  const priced = [{data:{name:'The Forge', stations:{1:[30000142, 'Jita']}, types:{30377:{d:1, s:[], b:[[1, 50000, 1e6]]}, 30378:{d:1, s:[], b:[[1, 30000, 1e6]]}}}}];
  const run = me => api({graph:() => g, meta:() => ({...m.meta, gas:[t('Fullerite-C320', 30377, 5), t('Fullerite-C540', 30378, 10)]}), book:() => book([...m.regions, ...priced])})['mine.plan']({...args, me:{...args.me, ...me}});
  const there = run({location:31000005});
  assert.deepEqual([there.wormholeGas.show, there.wormholeGas.inWormhole, there.wormholeGas.ship.name, there.wormholeGas.ship.fromFit], [true, true, 'Venture', false], 'no fit: the best gas ship they fly, as an estimate');
  const fit = {kind:'gas', ship:'Prospect', summary:'2× Gas Cloud Scoop II', perMinute:60, hold:5000};
  const r = run({fit});
  assert.deepEqual([r.wormholeGas.show, r.wormholeGas.inWormhole], [true, false], 'a gas fit shows the card even outside J-space');
  assert.deepEqual(r.wormholeGas.ship, {name:'Prospect', summary:'2× Gas Cloud Scoop II', rate:60, hold:5000, fromFit:true});
  assert.equal(r.wormholeGas.sleepersMinutes, 15);
  const core = r.wormholeGas.sites.find(s => s.name === 'Vital Core Reservoir');
  assert.ok(core && core.priced && core.clouds.length === 2 && core.clouds[0].name === 'Fullerite-C320' && core.clouds[0].at === 'Jita', 'the richer cloud per m³ leads, with where it sells');
  assert.equal(core.before.m3, 900, '15 minutes at 60 m³ a minute');
  assert.equal(core.before.isk, 900 * 50000 * 0.925 / 5, 'priced at Jita best buy after sales tax, per m³');
  assert.equal(run({fit:{...fit, kind:'ore'}, location:30000142}).wormholeGas.show, false, 'an ore fit in k-space is not shown wormhole gas');
});
