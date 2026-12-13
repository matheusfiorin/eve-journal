import test from 'node:test';
import assert from 'node:assert/strict';
import {opportunities} from '../opportunities.js';
import {graph} from '../route.js';
import {book} from '../market.js';
import {MARKET} from '../e2e/fixtures.js';

// The browser e2e market (Jita - Perimeter - Niarja - Amarr, low-sec Tama), so these picks are the ones the Bridge shows there.
const g = graph(MARKET.universe), market = book(MARKET.regions), meta = MARKET.meta.data;
const adjusted = new Map([[34, 4], [35, 9], [587, 380000]]), costIndices = new Map([[30000142, {manufacturing:0.02, researching_material_efficiency:0.01}]]);
const skills = {total_sp:5e6, skills:[[3380, 4], [3327, 3], [3386, 4], [32918, 1], [16622, 3]].map(([skill_id, l]) => ({skill_id, active_skill_level:l, trained_skill_level:l}))};
const pilot = {skills, wallet:5e8, location:30000142};
const pick = (over = {}) => opportunities({graph:g, meta, book:market, adjusted, costIndices, pilot, name:id => `Type ${id}`, ...over});

test('the five live picks from Jita for a pilot with skills and a wallet', () => {
  const o = pick();
  assert.equal(o.from, 30000142);
  assert.equal(o.start, 'Jita');
  assert.deepEqual({...o.mining, iskHour:Math.round(o.mining.iskHour)}, {iskHour:2913856, ship:'Venture', flyable:true, system:'Perimeter', jumps:1, kills:0, ore:'Veldspar',
    label:'2.9M ISK/h at Perimeter, 1 jump', plan:'Veldspar at Perimeter'});
  assert.equal(o.industry.name, 'Hobgoblin I');
  assert.equal(Math.round(o.industry.profitDay), 371170);
  assert.equal(o.industry.label, '+371k ISK/day from Hobgoblin I');
  assert.equal(o.industry.plan, 'a Hobgoblin I run');
  assert.ok(o.industry.payback > 5 && o.industry.payback < 6 && o.industry.invest > 0);
  assert.deepEqual(o.exploration, {quiet:2, best:'Niarja', jumps:2, label:'2 quiet systems within 10 jumps of Jita', plan:'a quiet loop from Jita'});
  assert.equal(o.hauling.profit, 164825);
  assert.equal(o.hauling.perJump, 164825 / 3, 'Jita to Amarr is three jumps');
  assert.equal(o.hauling.label, '165k ISK hauling Tritanium to Amarr');
  assert.equal(o.hauling.plan, 'Tritanium to Amarr');
  assert.deepEqual(o.trade, {daily:117800, label:'19.6% spread on Rifter, ~118k ISK/day', plan:'Rifter spreads'});
});

test('the start is where the pilot is, else Jita', () => {
  const amarr = pick({pilot:{...pilot, location:30002187}});
  assert.equal(amarr.start, 'Amarr');
  assert.equal(amarr.exploration.label, '2 quiet systems within 10 jumps of Amarr');
  for (const location of [undefined, 99]) assert.equal(pick({pilot:{...pilot, location}}).start, 'Jita', `location ${location}`);
});

test('one missing pick leaves the others, and no snapshot or pilot gives nothing', () => {
  const o = pick({meta:{...meta, starters:undefined}});
  assert.equal(o.industry, null);
  assert.ok(o.mining && o.exploration && o.hauling && o.trade);
  const thrown = pick({meta:{...meta, ores:[{n:'Broken'}]}});
  assert.equal(thrown.mining, null, 'a pick that throws is dropped');
  assert.ok(thrown.industry && thrown.trade);
  for (const over of [{graph:null}, {meta:null}, {book:null}, {pilot:null}]) assert.deepEqual(pick(over), {});
});

test('routes come from the caller when given, so the browser shares its route cache', () => {
  const asked = [], o = pick({route:(a, b) => (asked.push([a, b]), null)});
  assert.ok(asked.length);
  assert.equal(o.hauling, null, 'no route, no haul');
  assert.equal(o.trade, null, 'no route, no trade within 10 jumps');
  assert.ok(o.mining && o.exploration, 'mining and exploration use the graph itself');
});

test('an unknown wallet means no budget limit, and names fall back to the caller', () => {
  const o = pick({pilot:{...pilot, wallet:null}});
  assert.ok(o.hauling && o.trade);
  assert.deepEqual(pick({pilot:{...pilot, wallet:null}}), pick({pilot:{...pilot, wallet:undefined}}));
  const unnamed = pick({meta:{...meta, types:{}}});
  assert.equal(unnamed.trade.plan, 'Type 587 spreads');
});
