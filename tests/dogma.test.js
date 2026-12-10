import test from 'node:test';
import assert from 'node:assert/strict';
import {pack, simulate, multiply, penalty, slotOf, defaultState, canActivate, canOverload, requiredSkills, OP} from '../dogma.js';
import {RAW, A, T, E, type, effect, mod} from './fixtures/dogma-pack.js';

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
