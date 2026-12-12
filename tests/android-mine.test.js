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
test('from a wormhole (not on the map) the plan still answers: no belts or fields, nothing thrown', () => {
  const r = plan(m.regions)({...args, from:31000005, me:{name:'Fiofka', location:31000005}, mate:{name:'Decxus'}});
  assert.equal(r.ready, true);assert.deepEqual(r.me.sites, []);assert.equal(r.me.start ?? null, null);
  assert.deepEqual([r.ice.fields, r.gas.fields], [[], []]);
  assert.equal(r.wormholeGas.inWormhole, true, 'the wormhole gas card is what shows there');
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
  assert.deepEqual(r.wormholeGas.ship, {name:'Prospect', summary:'2× Gas Cloud Scoop II', rate:60, hold:5000, fromFit:true, estimated:false});
  const hull = run({location:31000005, fit:{...fit, summary:'2× Gas Cloud Scoop I', estimated:true}}).wormholeGas.ship;
  assert.deepEqual([hull.name, hull.fromFit, hull.estimated], ['Prospect', true, true], 'a gas hull with no scoop fitted: that hull with scoops, marked as an estimate');
  assert.equal(r.wormholeGas.sleepersMinutes, 15);
  const core = r.wormholeGas.sites.find(s => s.name === 'Vital Core Reservoir');
  assert.ok(core && core.priced && core.clouds.length === 2 && core.clouds[0].name === 'Fullerite-C320' && core.clouds[0].at === 'Jita', 'the richer cloud per m³ leads, with where it sells');
  assert.equal(core.before.m3, 900, '15 minutes at 60 m³ a minute');
  assert.equal(core.before.isk, 900 * 50000 * 0.925 / 5, 'priced at Jita best buy after sales tax, per m³');
  assert.equal(run({fit:{...fit, kind:'ore'}, location:30000142}).wormholeGas.show, false, 'an ore fit in k-space is not shown wormhole gas');
});
test('wormhole gas: sell in Thera or haul to Jita through the nearest Thera exit', () => {
  const t = (n, ore, vol) => ({n, ore, comp:undefined, vol, portion:1, m:[], grades:{[ore]:0}});
  const forge = [{data:{name:'The Forge', stations:{60003760:[30000142, 'Jita IV - Moon 4']}, types:{30377:{d:1, s:[], b:[[60003760, 50000, 1e6]]}, 30378:{d:1, s:[], b:[[60003760, 30000, 1e6]]}}}}];
  const thera = {name:'Thera', generatedAt:'2026-12-12T12:00:00.000Z', stations:{60015146:[31000005, 'Thera - The Sanctuary']}, types:{30377:{d:1, s:[], b:[[60015146, 45000, 1e6]]}}};
  const gas = [t('Fullerite-C320', 30377, 5), t('Fullerite-C540', 30378, 10)], fit = {kind:'gas', ship:'Prospect', summary:'2× Gas Cloud Scoop II', perMinute:60, hold:5000};
  const sigs = [{signature_type:'wormhole', out_system_name:'Thera', in_system_id:30003504, max_ship_size:'large', remaining_hours:14}];
  const run = (meta, signatures) => api({graph:() => g, meta:() => ({...m.meta, gas, ...meta}), book:() => book([...m.regions, ...forge])})['mine.plan']({...args, me:{...args.me, location:31000005, fit}, signatures});
  assert.equal(run({}, sigs).wormholeGas.sell, null, 'no Thera market read yet: no comparison');
  const s = run({thera}, sigs).wormholeGas.sell;
  assert.equal(s.site, 'Instrumental Core Reservoir');assert.equal(s.m3, 900);assert.equal(s.read, '2026-12-12T12:00:00.000Z');
  assert.equal(s.thera.isk, 180 * 45000 * 0.925);assert.equal(s.jita.isk, 180 * 50000 * 0.925);assert.equal(s.gain, 180 * 5000 * 0.925);
  assert.deepEqual(s.route, {exit:{id:30003504, name:'Niarja', sec:s.route.exit.sec, region:s.route.exit.region}, jumps:2, safeJumps:2, lowsec:false, size:'large', hours:14});
  assert.equal(s.pick, 'jita', 'Jita pays more and an exit is open');
  assert.deepEqual(s.gases.map(x => [x.name, x.thera?.perM3 ?? null, x.jita.perM3]), [['Fullerite-C320', 45000 * 0.925 / 5, 50000 * 0.925 / 5]], 'only the gas the load carries');
  assert.equal(run({thera}, []).wormholeGas.sell.pick, 'thera', 'no Thera exit open: sell in Thera');
  const unread = run({thera}, null).wormholeGas.sell;
  assert.deepEqual([unread.routeKnown, unread.route, unread.pick], [false, null, null], 'EVE-Scout unread: no pick');
  assert.equal(run({thera:{...thera, types:{30377:{d:1, s:[], b:[[60015146, 60000, 1e6]]}}}}, sigs).wormholeGas.sell.pick, 'thera', 'Thera pays more');
});
test('wormhole gas: sites are valued raw; compressed gas is the sell panel\'s option with its smaller hold', () => {
  const t = (n, ore, comp, vol) => ({n, ore, comp, vol, portion:1, m:[], grades:{[ore]:0}});
  const forge = [{data:{name:'The Forge', stations:{60003760:[30000142, 'Jita IV - Moon 4']}, types:{30377:{d:1, s:[], b:[[60003760, 50000, 1e6]]}, 62001:{d:1, s:[], b:[[60003760, 60000, 1e6]]}}}}];
  const thera = {name:'Thera', generatedAt:'2026-12-12T12:00:00.000Z', stations:{60015146:[31000005, 'Thera - The Sanctuary']}, types:{30377:{d:1, s:[], b:[[60015146, 45000, 1e6]]}}};
  const meta = {...m.meta, gas:[t('Fullerite-C320', 30377, 62001, 5), t('Fullerite-C540', 30378, undefined, 10)], types:{...m.meta.types, 62001:{n:'Compressed Fullerite-C320', v:0.5}}, thera};
  const r = api({graph:() => g, meta:() => meta, book:() => book([...m.regions, ...forge])})['mine.plan']({...args, me:{...args.me, location:31000005, fit:{kind:'gas', ship:'Prospect', perMinute:60, hold:5000}}, signatures:[]});
  const w = r.wormholeGas, lead = w.sites[0].clouds[0];
  assert.deepEqual([lead.name, lead.how, lead.perUnit], ['Fullerite-C320', 'raw', 50000 * 0.925], 'the raw price, though compressed pays more: a Prospect cannot compress');
  const c = w.sell.compressed;
  assert.equal(c.jita.isk, 180 * 60000 * 0.925);assert.equal(c.thera.priced, false, 'Thera has no compressed buyer');
  assert.equal(c.m3, 90, '180 units at 0.5 m³');assert.equal(c.best, 180 * 10000 * 0.925, 'compressed in Jita over raw in Jita');
  assert.deepEqual(w.sell.gases[0].jitaComp, {perUnit:60000 * 0.925, units:1e6});
  const thin = [{data:{...forge[0].data, types:{...forge[0].data.types, 62001:{d:1, s:[], b:[[60003760, 60000, 100]]}}}}];
  const t2 = api({graph:() => g, meta:() => meta, book:() => book([...m.regions, ...thin])})['mine.plan']({...args, me:{...args.me, location:31000005, fit:{kind:'gas', ship:'Prospect', perMinute:60, hold:5000}}, signatures:[]}).wormholeGas.sell.compressed;
  assert.deepEqual([t2.jita.short, t2.best], [true, 0], 'a buyer that takes only part of the load is not compared with raw');
});
