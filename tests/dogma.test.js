import test from 'node:test';
import assert from 'node:assert/strict';
import {pack, simulate, multiply, penalty, slotOf, defaultState, canActivate, canOverload, requiredSkills, canLoad, OP} from '../dogma.js';
import {RAW, A, T, E, type, effect, mod, attr, extend} from './fixtures/dogma-pack.js';

const P = pack(RAW);
const close = (actual, expected, digits = 6) => assert.ok(Math.abs(actual - expected) < 10 ** -digits, `${actual} ≠ ${expected}`);
const rifter = (modules = [], more = {}) => simulate(P, {ship:T.rifter, modules, ...more});
const gun = (extra = {}) => ({type:T.autocannon, ...extra});

test('the pack reads ESI objects: attributes by id, defaults, effects, and mass from the type itself', () => {
  const r = P.types.get(T.rifter);
  assert.equal(r.category, 6);
  assert.equal(r.attrs.get(A.mass), 1000000);
  assert.equal(P.attributes.get(A.damageMultiplier).default, 1);
  assert.equal(P.attributes.get(A.damageMultiplier).stackable, false);
  assert.equal(P.effects.get(E.ammo).modifiers[0].func, 'ItemModifier');
  assert.equal(P.types.get(T.autocannon).defaultEffect, E.turretUse);
});

test('the slot and the starting state come from the module’s effects', () => {
  assert.equal(slotOf(P, T.autocannon), 'high');
  assert.equal(slotOf(P, T.ab), 'mid');
  assert.equal(slotOf(P, T.gyro), 'low');
  assert.equal(slotOf(P, T.ammo), null);
  assert.equal(defaultState(P, T.ab), 'active');
  assert.equal(defaultState(P, T.gyro), 'online');
  assert.ok(canActivate(P, T.hardener) && !canActivate(P, T.plate));
  assert.ok(canOverload(P, T.autocannon) && !canOverload(P, T.ab));
  assert.deepEqual(requiredSkills(P, T.rifter), [T.frigate, T.assault]);
});

test('a bare hull keeps its own numbers and an unknown attribute takes its default', () => {
  const f = rifter();
  assert.equal(f.value(f.ship, A.armor), 400);
  assert.equal(f.value(f.ship, A.maxVelocity), 350);
  assert.equal(f.value(f.ship, A.damageMultiplier), 1);
  assert.deepEqual(f.missing, []);
});

test('skills count once per level; the hull bonus per level of its skill, elite bonus of the second, role bonus flat', () => {
  const f = rifter([gun()]), g = f.modules[0];
  // 2 × Surgical Strike 3%×5 × hull 5%×5 × role 10%
  close(f.value(g, A.damageMultiplier), 2 * 1.15 * 1.25 * 1.1);
  // 2500 ms × Gunnery −2%×5 × elite −5%×5
  close(f.value(g, A.rof), 2500 * 0.9 * 0.75);
  const lvl3 = rifter([gun()], {skills:{[T.gunnery]:3, [T.surgical]:3, [T.frigate]:3}});
  close(lvl3.value(lvl3.modules[0], A.damageMultiplier), 2 * 1.09 * 1.15 * 1.1);
  close(lvl3.value(lvl3.modules[0], A.rof), 2500 * 0.94); // no Assault Frigates: no elite bonus
  const flat = rifter([gun()], {hullLevels:false});
  close(flat.value(flat.modules[0], A.damageMultiplier), 2 * 1.15 * 1.05 * 1.1);
});

test('a skill whose data already multiplies its bonus by the level is not multiplied again', () => {
  const f = rifter();
  close(f.value(f.ship, A.shield), 450 * 1.25); // 5 × level 5 = 25%, not 125%
});

test('the same bonus from several modules is stacking-penalised, strongest first', () => {
  const one = rifter([gun(), {type:T.gyro}]), two = rifter([gun(), {type:T.gyro}, {type:T.gyro}]), three = rifter([gun(), {type:T.gyro}, {type:T.gyro}, {type:T.gyro}]);
  const hull = 2 * 1.15 * 1.25 * 1.1;
  close(one.value(one.modules[0], A.damageMultiplier), hull * 1.1);
  close(two.value(two.modules[0], A.damageMultiplier), hull * 1.1 * (1 + 0.1 * penalty(1)));
  close(three.value(three.modules[0], A.damageMultiplier), hull * 1.1 * (1 + 0.1 * penalty(1)) * (1 + 0.1 * penalty(2)));
  close(penalty(1), 0.8691199806, 9);
  close(penalty(2), 0.5705831435, 9);
});

test('penalties sort bonuses and maluses apart and skip exempt sources', () => {
  close(multiply([{f:1.2}, {f:1.1}, {f:0.9}, {f:0.8}, {f:2, exempt:true}]), 2 * 1.2 * (1 + 0.1 * penalty(1)) * 0.8 * (1 - 0.1 * penalty(1)));
  assert.equal(multiply([]), 1);
});

test('an offline module does nothing, an online one gives its passive bonus, an active one also its active effect', () => {
  const off = rifter([{type:T.plate, state:'offline'}, {type:T.hardener, state:'offline'}]);
  assert.equal(off.value(off.ship, A.armor), 400);
  assert.equal(off.value(off.ship, A.armorEm), 0.4);
  const on = rifter([{type:T.plate}, {type:T.hardener, state:'online'}]);
  assert.equal(on.value(on.ship, A.armor), 800);
  assert.equal(on.value(on.ship, A.mass), 1500000);
  assert.equal(on.value(on.ship, A.armorEm), 0.4);
  const active = rifter([{type:T.hardener}]); // default state of an activatable module
  assert.equal(active.modules[0].state, 'active');
  close(active.value(active.ship, A.armorEm), 0.2);
  close(active.value(active.ship, A.armorTherm), 0.325);
  assert.equal(active.value(active.ship, A.armorKin), 0.75);
});

test('overload effects run only when the module is overheated; target effects never touch our own ship', () => {
  const hot = rifter([gun({state:'overload'})]), cold = rifter([gun()]);
  close(hot.value(hot.modules[0], A.rof), cold.value(cold.modules[0], A.rof) * 0.85);
  const painter = simulate(pack({...RAW, types:{...RAW.types, 1:type(1, 'Painter', 379, 7, {[A.sigBonus]:30}, [E.medPower, E.online, E.targetPaint])}}), {ship:T.rifter, modules:[{type:1}]});
  assert.equal(painter.value(painter.ship, A.sig), 35);
});

test('a loaded charge changes its module through otherID while the module is online', () => {
  const f = rifter([gun({charge:T.ammo})]);
  assert.equal(f.charges.length, 1);
  assert.equal(f.modules[0].charge.type.id, T.ammo);
  close(f.value(f.modules[0], A.maxTargetRange), 600);
  const off = rifter([gun({charge:T.ammo, state:'offline'})]);
  assert.equal(off.value(off.modules[0], A.maxTargetRange), 1200);
});

test('group modifiers reach only that group, owner skill modifiers reach drones, implants reach the ship', () => {
  const f = rifter([gun(), {type:T.plate}], {drones:[{type:T.drone, qty:2}], implants:[T.implant]});
  close(f.value(f.drones[0], A.damageMultiplier), 1.5); // Drone Interfacing 10%×5
  assert.equal(f.value(f.char, A.maxDrones), 5); // Drones: +1 per level, from skillLevel itself
  close(f.value(f.ship, A.maxVelocity), 350 * 1.05);
  assert.equal(f.drones[0].qty, 2);
});

test('an afterburner adds mass and speed by thrust over mass; a microwarpdrive also blooms the signature', () => {
  const ab = rifter([{type:T.ab}]);
  assert.equal(ab.value(ab.ship, A.mass), 1500000);
  close(ab.value(ab.ship, A.maxVelocity), 350 * (1 + 112.5 * 1500000 / 1500000 / 100));
  const mwd = rifter([{type:T.mwd}, {type:T.plate}]);
  assert.equal(mwd.value(mwd.ship, A.mass), 2000000);
  close(mwd.value(mwd.ship, A.maxVelocity), 350 * (1 + 500 * 1500000 / 2000000 / 100));
  close(mwd.value(mwd.ship, A.sig), 35 * 6);
  const idle = rifter([{type:T.ab, state:'online'}]);
  assert.equal(idle.value(idle.ship, A.maxVelocity), 350);
  assert.equal(idle.value(idle.ship, A.mass), 1000000);
});

test('operators run in EVE’s order: assign, multiply, add, then the post operators', () => {
  const raw = {
    attributes:{...RAW.attributes, 1:{attribute_id:1, name:'x', default_value:10, stackable:true}, 2:{attribute_id:2, name:'b', default_value:0}},
    effects:{...RAW.effects, 1:effect(1, 'ops', 0, [mod('ItemModifier', 'shipID', 1, 2, OP.preMul), mod('ItemModifier', 'shipID', 1, 2, OP.modAdd), mod('ItemModifier', 'shipID', 1, 2, OP.postPercent)])},
    types:{...RAW.types, 2:type(2, 'Ops', 1, 7, {2:2}, [E.loPower, 1])},
  };
  const f = simulate(pack(raw), {ship:T.rifter, modules:[{type:2}]});
  close(f.value(f.ship, 1), (10 * 2 + 2) * 1.02);
});

test('types the pack lacks are listed and left out; a fit with no ship still has a character', () => {
  const f = simulate(P, {ship:T.rifter, modules:[{type:999999}, gun({charge:888888})]});
  assert.deepEqual(f.missing.sort(), [888888, 999999]);
  assert.equal(f.modules.length, 1);
  assert.equal(f.modules[0].charge, undefined);
  const none = simulate(P, {});
  assert.equal(none.ship, null);
  assert.equal(none.value(none.ship, A.armor), 0);
});

test('sources explain a number: which item gave which change', () => {
  const f = rifter([gun(), {type:T.gyro}]);
  const names = f.sources(f.modules[0], A.damageMultiplier).map(s => s.name).sort();
  assert.deepEqual(names, ['Gyrostabilizer I', 'Rifter', 'Rifter', 'Surgical Strike']);
});

test('a propulsion module’s boost is its own multiplier, not the first place in the overdrives’ penalty chain', () => {
  const P2 = pack(extend({attributes:[attr(9050, 'velocityBonus')], effects:[effect(9150, 'overdriveVelocity', 0, [mod('ItemModifier', 'shipID', A.maxVelocity, 9050, OP.postPercent)])],
    types:[type(9200, 'Overdrive', 764, 7, {9050:12.5}, [E.loPower, E.online, 9150])]}));
  const od = {type:9200}, fit = modules => simulate(P2, {ship:T.rifter, modules});
  const drives = 1.125 * (1 + 0.125 * penalty(1));
  close(fit([od, od]).value(fit([od, od]).ship, A.maxVelocity), 350 * drives);
  const f = fit([{type:T.ab}, od, od]);
  close(f.value(f.ship, A.maxVelocity), 350 * (1 + 112.5 * 1500000 / 1500000 / 100) * drives);
  assert.equal(f.sources(f.ship, A.maxVelocity).find(s => s.kind === 'module' && s.from === T.ab).op, OP.postMul);
});

// Hull and subsystem bonuses: a ship (category 6) and a subsystem (category 32) raising armor and hull HP.
const hullPack = ({skills = [], ships = [], extra = []}) => pack(extend({
  attributes:[attr(9060, 'shipBonusCC2'), attr(9061, 'shipBonusGC2'), attr(9062, 'miningBargeBonusArmor'), attr(9063, 'exhumersBonusHull'), attr(9064, 'eliteBonusBarge1'),
    attr(9065, 'shipBonusNavyDestroyerCaldari1'), attr(9066, 'eliteBonusHeavyInterdictors3'), attr(9067, 'shipBonusATC1'), attr(9068, 'subsystemBonusCaldariDefensive'),
    attr(9069, 'hiSlotModifier'), attr(9070, 'shipBonusSiegeSpeedMultiplier')],
  effects:[effect(9160, 'bonusArmor', 0, [mod('ItemModifier', 'shipID', A.armor, 9060, OP.postPercent), mod('ItemModifier', 'shipID', A.hp, 9061, OP.postPercent)]),
    effect(9161, 'bonusIndustrial', 0, [mod('ItemModifier', 'shipID', A.armor, 9062, OP.postPercent), mod('ItemModifier', 'shipID', A.hp, 9063, OP.postPercent), mod('ItemModifier', 'shipID', A.shield, 9064, OP.postPercent)]),
    effect(9162, 'bonusFlat', 0, [mod('ItemModifier', 'shipID', A.armor, 9065, OP.postPercent), mod('ItemModifier', 'shipID', A.hp, 9066, OP.postPercent), mod('ItemModifier', 'shipID', A.shield, 9067, OP.postPercent),
      mod('ItemModifier', 'shipID', A.maxVelocity, 9070, OP.postPercent)]),
    effect(9163, 'subsystemArmor', 0, [mod('ItemModifier', 'shipID', A.armor, 9068, OP.postPercent), mod('ItemModifier', 'shipID', A.hiSlots, 9069, OP.modAdd)])],
  types:[...skills.map(([id, name]) => type(id, name, 257, 16)), ...ships, ...extra]}));
const hull = (id, attrs, effects, reqs) => type(id, `Hull ${id}`, 26, 6, {[A.armor]:1000, [A.hp]:1000, [A.shield]:1000, [A.maxVelocity]:100, [A.hiSlots]:4, ...Object.fromEntries(reqs.map((s, i) => [[A.req1, A.req2][i], s])), ...attrs}, effects);

test('a pirate hull’s racial bonuses each count per level of the skill they name', () => {
  const gila = hull(9300, {9060:10, 9061:10}, [9160], [9401, 9402]);
  const named = hullPack({skills:[[9401, 'Caldari Cruiser'], [9402, 'Gallente Cruiser'], [9403, 'Caldari Battlecruiser']], ships:[gila]});
  const f = simulate(named, {ship:9300, skills:{9401:2, 9402:4, 9403:5}});
  close(f.value(f.ship, A.armor), 1000 * 1.2); // shipBonusCC2 × Caldari Cruiser 2
  close(f.value(f.ship, A.hp), 1000 * 1.4); // shipBonusGC2 × Gallente Cruiser 4
  // Skill names that say nothing: both fall back to the first required skill.
  const nameless = hullPack({skills:[[9401, 'Skill A'], [9402, 'Skill B']], ships:[gila]});
  const g = simulate(nameless, {ship:9300, skills:{9401:2, 9402:4}});
  close(g.value(g.ship, A.hp), 1000 * 1.2);
});

test('industrial hull bonuses count per level, elite ones per level of the second skill, and a named family picks its skill', () => {
  const hulk = hull(9301, {9062:10, 9063:10, 9064:10}, [9161], [9404, 9405]);
  const named = hullPack({skills:[[9404, 'Mining Barge'], [9405, 'Exhumers']], ships:[hulk]});
  const f = simulate(named, {ship:9301, skills:{9404:3, 9405:1}});
  close(f.value(f.ship, A.armor), 1000 * 1.3); // miningBargeBonus × Mining Barge 3
  close(f.value(f.ship, A.hp), 1000 * 1.1); // exhumersBonus × Exhumers 1
  close(f.value(f.ship, A.shield), 1000 * 1.1); // eliteBonus × the second skill
  const nameless = hullPack({skills:[[9404, 'Skill A'], [9405, 'Skill B']], ships:[hulk]});
  const g = simulate(nameless, {ship:9301, skills:{9404:3, 9405:1}});
  close(g.value(g.ship, A.hp), 1000 * 1.3); // no name to go by: the first skill
});

test('bonuses EVE gives flat stay flat though they are named like per-level ones', () => {
  const navy = hull(9302, {9065:10, 9066:10, 9067:10, 9070:-50}, [9162], [9406, 9407]);
  const f = simulate(hullPack({skills:[[9406, 'Caldari Destroyer'], [9407, 'Heavy Interdiction Cruisers']], ships:[navy]}), {ship:9302, skills:{9406:5, 9407:5}});
  close(f.value(f.ship, A.armor), 1100);
  close(f.value(f.ship, A.hp), 1100);
  close(f.value(f.ship, A.shield), 1100);
  close(f.value(f.ship, A.maxVelocity), 50);
});

test('a subsystem’s bonus counts per level of its own skill; its slot changes stay flat', () => {
  const t3 = hull(9303, {}, [], [9408]);
  const sub = type(9304, 'Defensive Subsystem', 954, 32, {9068:10, 9069:2, [A.req1]:9409}, [3772, 9163]);
  const P2 = hullPack({skills:[[9408, 'Caldari Strategic Cruiser'], [9409, 'Caldari Defensive Systems']], ships:[t3], extra:[sub]});
  const f = simulate(P2, {ship:9303, modules:[{type:9304, slot:'sub'}], skills:{9408:5, 9409:3}});
  close(f.value(f.ship, A.armor), 1000 * 1.3);
  assert.equal(f.value(f.ship, A.hiSlots), 6);
  const flat = simulate(P2, {ship:9303, modules:[{type:9304, slot:'sub'}], skills:{9409:3}, hullLevels:false});
  close(flat.value(flat.ship, A.armor), 1000 * 1.1);
});

test('a module with only a target effect (a remote repairer, a web) can be switched on', () => {
  const P2 = pack(extend({effects:[effect(9170, 'remoteArmorRepair', 2, [], {duration_attribute_id:A.duration})], types:[type(9205, 'Remote Armor Repairer', 325, 7, {}, [E.medPower, 9170])]}));
  assert.equal(defaultState(P2, 9205), 'active');
});

test('a charge loads when the module lists its group and, for sized modules, has the same charge size', () => {
  assert.ok(canLoad(P, T.autocannon, T.ammo));
  // Not a charge the module takes at all, or a module that takes none.
  assert.ok(!canLoad(P, T.autocannon, T.drone) && !canLoad(P, T.plate, T.ammo) && !canLoad(P, T.autocannon, 999999));
  const raw = {...RAW, types:{...RAW.types,
    // Artillery shares the autocannon's group and its ammo's group, not its size; a Tech II gun lists a second group.
    1:type(1, '280mm Howitzer Artillery I', 55, 7, {604:83, 128:2}, [E.hiPower]),
    2:type(2, '150mm Light AutoCannon II', 55, 7, {604:83, 605:372, 128:1}, [E.hiPower]),
    3:type(3, 'Barrage S', 372, 8, {128:1}),
    // A module without a charge size takes its groups' charges whatever theirs, here through a later chargeGroup attribute.
    4:type(4, 'Probe Launcher', 481, 7, {2076:479}, [E.hiPower]),
    5:type(5, 'Core Scanner Probe I', 479, 8, {128:1}),
  }};
  const p = pack(raw);
  assert.ok(!canLoad(p, 1, T.ammo), 'artillery takes no S ammo');
  assert.ok(canLoad(p, 2, T.ammo) && canLoad(p, 2, 3));
  assert.ok(!canLoad(p, T.autocannon, 3), 'Tech II ammo stays out of the Tech I gun');
  assert.ok(canLoad(p, 4, 5));
});
