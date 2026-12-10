import test from 'node:test';
import assert from 'node:assert/strict';
import {pack} from '../dogma.js';
import {fitStats, capacitor, effective, fitFromEft, UNIFORM} from '../fitstats.js';
import {RAW, T} from './fixtures/dogma-pack.js';

const P = pack(RAW);
const close = (actual, expected, digits = 6) => assert.ok(Math.abs(actual - expected) < 10 ** -digits, `${actual} ≠ ${expected}`);
const rifter = (modules = [], more = {}) => fitStats(P, {ship:T.rifter, modules, ...more});
const gun = {type:T.autocannon, charge:T.ammo};

test('slots and hardpoints count what is fitted against the hull', () => {
  const s = rifter([gun, gun, {type:T.ab}, {type:T.plate}]);
  assert.deepEqual(s.slots.high, {used:2, total:4});
  assert.deepEqual(s.slots.mid, {used:1, total:3});
  assert.deepEqual(s.slots.low, {used:1, total:3});
  assert.deepEqual(s.slots.turret, {used:2, total:3});
  assert.deepEqual(s.problems, []);
});

test('CPU and powergrid count online modules only, and overuse is a problem', () => {
  const s = rifter([gun, {type:T.plate}, {type:T.hardener, state:'offline'}]);
  assert.equal(s.resources.cpu.used, 9 + 12);
  assert.equal(s.resources.power.used, 4 + 20);
  const over = rifter([{type:T.plate}, {type:T.plate}, {type:T.plate}]);
  assert.deepEqual(over.problems, ['Powergrid over by 19']);
  const crowded = rifter([gun, gun, gun, gun]);
  assert.deepEqual(crowded.problems, ['Too many turret hardpoints used']);
});

test('EHP divides each layer by its average resonance; an active hardener raises it', () => {
  const bare = rifter();
  close(bare.tank.shield.ehp, 450 * 1.25 / ((1 + 0.8 + 0.6 + 0.5) / 4));
  close(bare.tank.armor.ehp, 400 / ((0.4 + 0.65 + 0.75 + 0.9) / 4));
  close(bare.tank.hull.ehp, 350 / 0.67);
  close(bare.tank.armor.resist.em, 0.6);
  const hard = rifter([{type:T.hardener}]);
  close(hard.tank.armor.ehp, 400 / ((0.2 + 0.325 + 0.75 + 0.9) / 4));
  assert.ok(hard.tank.ehp > bare.tank.ehp);
  close(effective(100, {em:0.5, therm:1, kin:1, exp:1}, {em:1, therm:0, kin:0, exp:0}), 200);
  close(bare.tank.passiveShield.hp, 2.5 * 450 * 1.25 / 625);
  assert.deepEqual(bare.tank.profile, UNIFORM);
});

test('turret DPS is charge damage times the gun’s multiplier over its cycle; volley is one cycle', () => {
  const s = rifter([gun, gun]);
  const mult = 2 * 1.15 * 1.25 * 1.1, cycle = 2.5 * 0.9 * 0.75, volley = 13 * mult;
  close(s.damage.turrets.volley, 2 * volley);
  close(s.damage.turrets.dps, 2 * volley / cycle);
  close(s.damage.split.em, 2 * 9 * mult / cycle);
  assert.equal(s.damage.turrets.count, 2);
  assert.equal(rifter([{type:T.autocannon}]).damage.dps, 0); // no ammo, no damage
  assert.equal(rifter([{...gun, state:'online'}]).damage.dps, 0);
});

test('drones fly up to the character’s limit and the ship’s bandwidth', () => {
  const s = rifter([], {drones:[{type:T.drone, qty:3}]});
  assert.equal(s.drones[0].flying, 1); // 5 Mbit/s bandwidth, 5 per Warrior
  close(s.damage.drones.dps, 12 * 1.5 / 4);
  assert.equal(s.resources.droneBay.used, 15);
  assert.deepEqual(s.problems, ['Drone bay over capacity']);
  assert.equal(rifter([], {drones:[{type:T.drone, qty:1, active:false}]}).damage.dps, 0);
});

test('the capacitor settles where recharge meets the drain, or says how long it lasts', () => {
  const idle = rifter();
  assert.equal(idle.capacitor.stable, true);
  assert.equal(idle.capacitor.stableAt, 1);
  close(idle.capacitor.peak, 5);
  const one = rifter([{type:T.hardener}]);
  close(one.capacitor.use, 2);
  const x = one.capacitor.stableAt;
  close(10 * 250 / 125 * (Math.sqrt(x) - x), 2);
  assert.ok(x > 0.25 && x < 1);
  const three = rifter([{type:T.hardener}, {type:T.hardener}, {type:T.hardener}]);
  assert.equal(three.capacitor.stable, false);
  assert.ok(three.capacitor.lasts > 60 && three.capacitor.lasts < 125, String(three.capacitor.lasts));
  const flat = capacitor({capacity:100, recharge:100000, drains:[{need:100, duration:1000}]});
  assert.equal(flat.lasts, 1);
  assert.deepEqual(capacitor({capacity:0, recharge:0}).stable, true);
});

test('navigation: speed with the afterburner on, align time from agility and mass', () => {
  const s = rifter([{type:T.ab}]);
  close(s.navigation.speed, 350 * 2.125);
  close(s.navigation.align, Math.log(4) * 3.2 * 1500000 / 1e6);
  assert.equal(s.navigation.sig, 35);
  assert.deepEqual(s.targeting.sensor, {kind:'ladar', strength:8});
  assert.equal(s.targeting.maxTargets, 2); // the character's limit is lower than the hull's
});

test('modules are listed with their state, use and what they can do', () => {
  const s = rifter([{type:T.hardener}, gun]);
  assert.equal(s.modules[0].name, 'Armor EM Hardener I');
  close(s.modules[0].capPerSecond, 2);
  assert.equal(s.modules[0].canActivate, true);
  assert.equal(s.modules[1].canOverload, true);
  assert.deepEqual(s.modules[1].charge, {type:T.ammo, name:'EMP S'});
});

test('EFT names become a fit: slots from item data, drones and cargo by category, unknown names listed', () => {
  const parsed = {ship:'Rifter', title:'x', modules:[{name:'150mm Light AutoCannon I', charge:'EMP S', slotGroup:2}, {name:'1MN Afterburner I', offline:true, slotGroup:1}, {name:'Warrior I', slotGroup:3}, {name:'Nope', slotGroup:0}],
    drones:[{name:'Warrior I', qty:2}], cargo:[{name:'EMP S', qty:100}]};
  const ids = {'Rifter':T.rifter, '150mm Light AutoCannon I':T.autocannon, 'EMP S':T.ammo, '1MN Afterburner I':T.ab, 'Warrior I':T.drone};
  const {fit, cargo, unknown} = fitFromEft(P, parsed, ids);
  assert.equal(fit.ship, T.rifter);
  assert.deepEqual(fit.modules, [{type:T.autocannon, slot:'high', charge:T.ammo}, {type:T.ab, slot:'mid', state:'offline'}]);
  assert.deepEqual(fit.drones, [{type:T.drone, qty:1}, {type:T.drone, qty:2}]);
  assert.deepEqual(cargo, [{type:T.ammo, qty:100}]);
  assert.deepEqual(unknown, ['Nope']);
});
