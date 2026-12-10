import test from 'node:test';
import assert from 'node:assert/strict';
import {pack} from '../dogma.js';
import {fitStats, capacitor, effective, fitFromEft, UNIFORM} from '../fitstats.js';
import {RAW, T, A, E, type, effect, attr, extend} from './fixtures/dogma-pack.js';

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

// Repairers, boosters and a spooling gun, with EVE's effect and attribute ids where the engine names them.
const R = {shieldBoost:4, armorRep:27, hullRep:26, asb:4936, aar:5275, remote:9180, remoteShield:9181, booster:48, capBonus:67, chargeCapacity:38, delay:669, rangeCap:797, paste:1886, spool:2734};
const cycle = {duration_attribute_id:A.duration, discharge_attribute_id:A.capNeed};
const active = (id, name) => effect(id, name, 1, [], cycle);
const MORE = pack(extend({
  attributes:[attr(R.capBonus, 'capacitorBonus'), attr(R.chargeCapacity, 'capacity'), attr(R.delay, 'moduleReactivationDelay'), attr(R.rangeCap, 'maximumRangeCap'),
    attr(R.paste, 'chargedArmorDamageMultiplier'), attr(R.spool, 'damageMultiplierBonusMax')],
  effects:[active(R.shieldBoost, 'shieldBoosting'), active(R.armorRep, 'armorRepair'), active(R.hullRep, 'structureRepair'), active(R.asb, 'fueledShieldBoosting'),
    active(R.aar, 'fueledArmorRepair'), effect(R.remote, 'targetArmorRepair', 2, [], cycle), effect(R.remoteShield, 'shipModuleAncillaryRemoteShieldBooster', 2, [], cycle), effect(R.booster, 'powerBooster', 1, [], {duration_attribute_id:A.duration})],
  types:[
    type(9500, 'Small Shield Booster', 40, 7, {[A.shieldBonus]:30, [A.duration]:3000, [A.capNeed]:15}, [E.medPower, E.online, {effect_id:R.shieldBoost, is_default:true}]),
    type(9501, 'Small Armor Repairer', 62, 7, {[A.armorDamage]:60, [A.duration]:6000, [A.capNeed]:20}, [E.loPower, E.online, {effect_id:R.armorRep, is_default:true}]),
    type(9502, 'Small Hull Repairer', 63, 7, {[A.hullDamage]:40, [A.duration]:8000, [A.capNeed]:10}, [E.loPower, E.online, {effect_id:R.hullRep, is_default:true}]),
    type(9503, 'Small Remote Armor Repairer', 325, 7, {[A.armorDamage]:60, [A.duration]:6000, [A.capNeed]:20}, [E.hiPower, E.online, {effect_id:R.remote, is_default:true}]),
    type(9504, 'Small Ancillary Armor Repairer', 1199, 7, {[A.armorDamage]:50, [A.duration]:5000, [A.capNeed]:10, [R.chargeCapacity]:0.08}, [E.loPower, E.online, {effect_id:R.aar, is_default:true}]),
    type(9505, 'Small Ancillary Armor Repairer (4×)', 1199, 7, {[A.armorDamage]:50, [A.duration]:5000, [R.paste]:4}, [E.loPower, E.online, {effect_id:R.aar, is_default:true}]),
    type(9506, 'Nanite Repair Paste', 916, 8, {[A.volume]:0.01}),
    type(9507, 'Small Capacitor Booster', 76, 7, {[A.duration]:10000, [R.chargeCapacity]:30}, [E.medPower, E.online, {effect_id:R.booster, is_default:true}]),
    type(9508, 'Cap Booster 100', 87, 8, {[R.capBonus]:100, [A.volume]:3}),
    type(9509, 'Small Ancillary Shield Booster', 1156, 7, {[A.shieldBonus]:40, [A.duration]:2000, [A.capNeed]:12, [R.chargeCapacity]:30}, [E.medPower, E.online, {effect_id:R.asb, is_default:true}]),
    type(9510, 'Light Entropic Disintegrator', 55, 7, {...Object.fromEntries(RAW.types[T.autocannon].dogma_attributes.map(a => [a.attribute_id, a.value])), [R.spool]:0.5}, [E.hiPower, E.turretFitted, E.online, {effect_id:E.turretUse, is_default:true}]),
    type(9511, 'Armor EM Hardener (delayed)', 328, 7, {[A.hardener]:-50, [A.duration]:10000, [A.capNeed]:20, [R.delay]:5000}, [E.loPower, E.online, {effect_id:E.hardener, is_default:true}]),
    type(9512, 'Long Sight', 25, 6, {[A.maxTargetRange]:300000}),
    type(9513, 'Short Cap', 25, 6, {[A.maxTargetRange]:300000, [R.rangeCap]:100000}),
    type(9514, 'Small Ancillary Remote Shield Booster', 1697, 7, {[A.shieldBonus]:40, [A.duration]:5000, [A.capNeed]:20, [R.chargeCapacity]:30}, [E.hiPower, E.online, {effect_id:R.remoteShield, is_default:true}]),
  ]}));
const more = (modules, ship = T.rifter) => fitStats(MORE, {ship, modules});

test('only local repairers count as self repair, each on its own layer', () => {
  const s = more([{type:9500}, {type:9501}, {type:9502}, {type:9503, state:'active'}]);
  close(s.tank.repair.shield.hp, 10);
  close(s.tank.repair.armor.hp, 10); // the remote repairer's 60 per 6 s goes to someone else
  close(s.tank.repair.hull.hp, 5);
  close(s.capacitor.use, 5 + 20 / 6 + 1.25 + 20 / 6); // the remote repairer still costs capacitor
});

test('an ancillary armor repairer repairs three times over with paste loaded, or by its own multiplier', () => {
  close(more([{type:9504}]).tank.repair.armor.hp, 10);
  close(more([{type:9504, charge:9506}]).tank.repair.armor.hp, 30);
  close(more([{type:9505, charge:9506}]).tank.repair.armor.hp, 40);
});

test('a capacitor booster’s average injection counts toward stability', () => {
  const hardeners = [{type:T.hardener}, {type:T.hardener}, {type:T.hardener}];
  assert.equal(more(hardeners).capacitor.stable, false);
  const s = more([...hardeners, {type:9507, charge:9508}]);
  close(s.capacitor.inject, 100 * 10 / ((10 * 10000 + 10000) / 1000)); // a clip of 30/3 = 10 charges, 10 s each, then a 10 s reload
  assert.equal(s.capacitor.stable, true);
  assert.equal(more([...hardeners, {type:9507}]).capacitor.stable, false); // no charge, no injection
});

test('the capacitor run injects when a cycle can’t be paid, and stops when the clip is reloading', () => {
  const drain = [{need:50, duration:1000}], injector = {amount:100, duration:1000, clip:2, reload:10000};
  assert.equal(capacitor({capacity:100, recharge:100000, drains:drain}).lasts, 2);
  const boosted = capacitor({capacity:100, recharge:100000, drains:drain, injectors:[injector]});
  close(boosted.inject, 200 / 12);
  assert.equal(boosted.stable, false);
  assert.equal(boosted.lasts, 6); // injects at 2 s and 4 s, then waits for the reload
});

test('an ancillary shield booster burns its charges, not capacitor, and is not a capacitor booster', () => {
  const dry = more([{type:9509}]), fed = more([{type:9509, charge:9508}]);
  close(dry.capacitor.use, 6);
  close(fed.capacitor.use, 0);
  close(fed.capacitor.inject, 0);
  close(fed.tank.repair.shield.hp, 20);
});

test('a remote ancillary shield booster with capacitor charges burns them, and never feeds the capacitor', () => {
  const hardeners = [{type:T.hardener}, {type:T.hardener}, {type:T.hardener}];
  const fed = more([...hardeners, {type:9514, charge:9508}]), dry = more([...hardeners, {type:9514}]);
  close(fed.capacitor.inject, 0);
  close(fed.capacitor.use, more(hardeners).capacitor.use);
  assert.equal(fed.capacitor.stable, false);
  close(dry.capacitor.use, more(hardeners).capacitor.use + 4);
  close(fed.tank.repair.shield.hp, 0); // its boost lands on someone else
});

test('a capacitor run without a reload time still counts the booster', () => {
  const boosted = capacitor({capacity:100, recharge:100000, drains:[{need:50, duration:1000}], injectors:[{amount:100, duration:1000, clip:2}]});
  close(boosted.inject, 100);
  assert.equal(Number.isFinite(boosted.delta), true);
});

test('a spooling weapon shows its full-spool damage, with the unspooled total beside it', () => {
  const plain = more([{type:T.autocannon, charge:T.ammo}]), spooled = more([{type:9510, charge:T.ammo}, {type:T.autocannon, charge:T.ammo}]);
  close(spooled.damage.dps, plain.damage.dps * 2.5);
  close(spooled.damage.volley, plain.damage.volley * 2.5);
  close(spooled.damage.spool.min.dps, plain.damage.dps * 2);
  close(spooled.damage.spool.min.volley, plain.damage.volley * 2);
  close(spooled.damage.spool.max.dps, spooled.damage.dps);
  close(plain.damage.spool.min.dps, plain.damage.dps);
});

test('a reactivation delay lengthens the cycle the capacitor pays for; target range stops at the range cap', () => {
  close(more([{type:9511}]).modules[0].capPerSecond, 20 / 15);
  close(more([{type:9511}]).capacitor.use, 20 / 15);
  assert.equal(more([], 9512).targeting.range, 250000);
  assert.equal(more([], 9513).targeting.range, 100000);
  assert.equal(more([]).targeting.range, 22500);
});
