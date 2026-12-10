import test from 'node:test';
import assert from 'node:assert/strict';
import {eft, eftNames, fitGroups, fitCounts, groupOf, parseEft} from '../fit.js';

const NAMES = {32880: 'Venture', 1: 'Overdrive Injector System II', 2: '5MN Quad LiF Restrained Microwarpdrive', 3: 'Medium Shield Extender I', 4: 'Compact EM Shield Amplifier',
  5: 'Gas Cloud Scoop I', 6: 'Core Probe Launcher I', 7: 'Small Polycarbon Engine Housing II', 8: 'Small Low Friction Nozzle Joints II', 9: 'Hobgoblin I', 10: 'Nanite Repair Paste',
  11: 'Core Probe Launcher I Blueprint', 12: 'Scourge Rage Rocket', 13: 'Tengu Defensive - Covert Reconfiguration', 14: 'Medium Cargo Expander'};
const nameOf = id => NAMES[id];
// A Venture, as the asset list shows it: one row per module, rigs and drones by flag.
const venture = [[5, 'HiSlot1', 1], [6, 'HiSlot2', 1], [5, 'HiSlot0', 1], [3, 'MedSlot1', 1], [2, 'MedSlot0', 1], [4, 'MedSlot2', 1], [1, 'LoSlot0', 1],
  [8, 'RigSlot2', 1], [7, 'RigSlot0', 1], [7, 'RigSlot1', 1], [9, 'DroneBay', 2]];

test('a Venture comes out as standard EFT: lows, mids, highs, rigs, drones, in slot order', () => {
  assert.equal(eft({ship: 32880, title: 'Gas huffer', items: venture, nameOf}), `[Venture, Gas huffer]
Overdrive Injector System II

5MN Quad LiF Restrained Microwarpdrive
Medium Shield Extender I
Compact EM Shield Amplifier

Gas Cloud Scoop I
Gas Cloud Scoop I
Core Probe Launcher I

Small Polycarbon Engine Housing II
Small Polycarbon Engine Housing II
Small Low Friction Nozzle Joints II

Hobgoblin I x2`);
});
test('the fit name defaults to the ship, subsystems follow the rigs, and cargo comes last as Name xN', () => {
  const text = eft({ship: 32880, items: [[13, 'SubSystemSlot0', 1], [7, 'RigSlot0', 1], [10, 'Cargo', 100], [10, 'Cargo', 50], [9, 'DroneBay', 5], [12, 'FighterBay', 3]], nameOf});
  assert.equal(text, `[Venture, Venture]
Small Polycarbon Engine Housing II

Tengu Defensive - Covert Reconfiguration

Hobgoblin I x5

Scourge Rage Rocket x3

Nanite Repair Paste x150`);
});
test('a ship with nothing fitted is just its header; empty sections leave no blank lines', () => {
  assert.equal(eft({ship: 32880, title: 'Bare', items: [], nameOf}), '[Venture, Bare]');
  assert.equal(eft({ship: 32880, title: 'Bare', items: [[1, 'LoSlot0', 1]], nameOf}), '[Venture, Bare]\nOverdrive Injector System II');
});
test('a charge loaded in a module rides on that module in EFT when its category is known', () => {
  const items = [[6, 'HiSlot0', 1], [10, 'HiSlot0', 40]], cat = id => id === 10 ? 'Charge' : 'Module';
  assert.equal(eft({ship: 32880, title: 'x', items, nameOf, catOf: cat}), '[Venture, x]\nCore Probe Launcher I, Nanite Repair Paste');
  assert.equal(fitGroups(items, cat).high.length, 1);
  assert.equal(fitGroups(items).high.length, 2, 'without categories both read as modules');
});
test('only fit flags count: implants, skills and hangar items are ignored', () => {
  const g = fitGroups([[1, 'Implant', 1], [1, 'Skill', 1], [1, 'Hangar', 1], [1, 'LoSlot0', 1], [14, 'SpecializedOreHold', 4], [14, 'SpecializedOreHold', 6], [1, 'FighterTube0', 1]]);
  assert.equal(g.low.length, 1);assert.deepEqual(g.special.map(m => [m.type, m.qty]), [[14, 10]]);assert.equal(g.fighters.length, 1);
  for (const flag of ['Implant', 'Skill', 'Hangar', 'AutoFit', 'Unlocked']) assert.equal(groupOf(flag), null, flag);
});
test('counts per group say how many modules and how many stacked items', () => {
  assert.deepEqual(fitCounts(venture), {high: 3, mid: 3, low: 1, rig: 3, sub: 0, drones: 2, fighters: 0, special: 0, cargo: 0});
  assert.deepEqual(fitCounts(undefined), {high: 0, mid: 0, low: 0, rig: 0, sub: 0, drones: 0, fighters: 0, special: 0, cargo: 0});
});
test('rows that are malformed are skipped rather than thrown on', () => {
  assert.deepEqual(fitCounts([null, [1], [1, 7, 1], 'x', [1, 'LoSlot0', 1]]).low, 1);
});
test('EFT leaves out special holds such as the ore hold, which are cargo rather than the fit', () => {
  const names = new Map([[32880, 'Venture'], [25266, 'Gas Cloud Scoop I'], [30375, 'Fullerite-C28']]);
  const text = eft({ship:32880, title:'G\'as', items:[[25266, 'HiSlot0', 1], [30375, 'SpecializedOreHold', 341]], nameOf:id => names.get(id)});
  assert.equal(text, '[Venture, G\'as]\nGas Cloud Scoop I');
});

// What the parser should hand back for a fit eft() wrote: modules with their charges, and every stack wherever it landed.
const flat = p => ({modules: p.modules.map(m => [m.name, m.charge ?? null]), stacks: [...p.drones, ...p.cargo].map(s => [s.name, s.qty])});
test('EFT read back gives the same modules, charges and stacks eft() wrote', () => {
  const cat = id => id === 10 ? 'Charge' : 'Module';
  const fixtures = [
    {ship: 32880, title: 'Gas huffer', items: venture, nameOf},
    {ship: 32880, items: [[13, 'SubSystemSlot0', 1], [7, 'RigSlot0', 1], [10, 'Cargo', 100], [10, 'Cargo', 50], [9, 'DroneBay', 5], [12, 'FighterBay', 3]], nameOf},
    {ship: 32880, title: 'x', items: [[6, 'HiSlot0', 1], [10, 'HiSlot0', 40]], nameOf, catOf: cat},
    {ship: 32880, title: 'Bare', items: [[1, 'LoSlot0', 1]], nameOf}];
  for (const fit of fixtures) {
    const g = fitGroups(fit.items, fit.catOf), back = parseEft(eft(fit));
    const n = id => nameOf(id), mods = ['low', 'mid', 'high', 'rig', 'sub'].flatMap(k => g[k].map(m => [n(m.type), m.charge ? n(m.charge) : null]));
    const stacks = ['drones', 'fighters', 'cargo'].flatMap(k => g[k].map(m => [n(m.type), m.qty]));
    assert.equal(back.ship, 'Venture');assert.equal(back.title, fit.title || 'Venture');
    assert.deepEqual(flat(back), {modules: mods, stacks});assert.deepEqual(back.problems, []);
  }
  const venture2 = parseEft(eft(fixtures[0]));
  assert.deepEqual(venture2.modules.map(m => m.slotGroup), [0, 1, 1, 1, 2, 2, 2, 3, 3, 3]);
  assert.deepEqual(venture2.drones, [{name: 'Hobgoblin I', qty: 2}]);
  // Drones, then fighters and cargo: only the first stack block is guessed as drones.
  const sub = parseEft(eft(fixtures[1]));
  assert.deepEqual(sub.drones, [{name: 'Hobgoblin I', qty: 5}]);
  assert.deepEqual(sub.cargo, [{name: 'Scourge Rage Rocket', qty: 3}, {name: 'Nanite Repair Paste', qty: 150}]);
});
test('eft() marks offline modules /OFFLINE, with or without a charge, and parseEft reads them back', () => {
  const cat = id => id === 10 ? 'Charge' : 'Module';
  const items = [[1, 'LoSlot0', 1], [2, 'MedSlot0', 1], [3, 'MedSlot1', 1], [6, 'HiSlot0', 1], [10, 'HiSlot0', 40], [7, 'RigSlot0', 1], [9, 'DroneBay', 2]];
  const text = eft({ship: 32880, title: 'Cold', items, nameOf, catOf: cat, offline: ['MedSlot0', 'HiSlot0']});
  assert.equal(text, `[Venture, Cold]
Overdrive Injector System II

5MN Quad LiF Restrained Microwarpdrive /OFFLINE
Medium Shield Extender I

Core Probe Launcher I, Nanite Repair Paste /OFFLINE

Small Polycarbon Engine Housing II

Hobgoblin I x2`);
  const back = parseEft(text);
  assert.deepEqual(back.modules.map(m => [m.name, m.charge ?? null, !!m.offline]), [['Overdrive Injector System II', null, false],
    ['5MN Quad LiF Restrained Microwarpdrive', null, true], ['Medium Shield Extender I', null, false], ['Core Probe Launcher I', 'Nanite Repair Paste', true],
    ['Small Polycarbon Engine Housing II', null, false]]);
  assert.deepEqual(back.problems, []);
  // Without the list nothing is marked, as the web's ship card writes it.
  assert.ok(!eft({ship: 32880, items, nameOf, catOf: cat}).includes('/OFFLINE'));
});
test('a game export with loaded charges and an offline module', () => {
  const p = parseEft(`[Rifter, Small gang]
Damage Control II
Small Armor Repairer II /OFFLINE

1MN Afterburner II
Warp Scrambler II

200mm AutoCannon II, Republic Fleet EMP S
200mm AutoCannon II, Republic Fleet EMP S
Small Energy Neutralizer II, Navy Cap Booster 25 /offline

Small Projectile Burst Aerator I

Warrior II x2

Republic Fleet EMP S x400
Nanite Repair Paste x50
`);
  assert.equal(p.ship, 'Rifter');assert.equal(p.title, 'Small gang');
  assert.deepEqual(p.modules, [
    {name: 'Damage Control II', slotGroup: 0}, {name: 'Small Armor Repairer II', offline: true, slotGroup: 0},
    {name: '1MN Afterburner II', slotGroup: 1}, {name: 'Warp Scrambler II', slotGroup: 1},
    {name: '200mm AutoCannon II', charge: 'Republic Fleet EMP S', slotGroup: 2}, {name: '200mm AutoCannon II', charge: 'Republic Fleet EMP S', slotGroup: 2},
    {name: 'Small Energy Neutralizer II', charge: 'Navy Cap Booster 25', offline: true, slotGroup: 2},
    {name: 'Small Projectile Burst Aerator I', slotGroup: 3}]);
  assert.deepEqual(p.drones, [{name: 'Warrior II', qty: 2}]);
  assert.deepEqual(p.cargo, [{name: 'Republic Fleet EMP S', qty: 400}, {name: 'Nanite Repair Paste', qty: 50}]);
  assert.deepEqual(p.problems, []);
});
test('a pyfa export with empty slots, CRLF, a BOM, trailing spaces and extra blank lines', () => {
  const text = '﻿\r\n\r\n[Venture, Empty-ish]   \r\n\r\n[Empty Low slot]\r\n[Empty Low slot]\r\n\r\n\r\n5MN Quad LiF Restrained Microwarpdrive  \r\n[EMPTY MED SLOT]\r\n\r\n'
    + '[empty high slot]\r\nMiner I\r\n\r\n[Empty Rig slot]\r\n\r\n[Empty Subsystem slot]\r\n\r\nHobgoblin I x2   \r\n\r\n';
  const p = parseEft(text);
  assert.equal(p.title, 'Empty-ish');
  // Placeholders take no module but keep their block counted, so the microwarpdrive still sits in block 1.
  assert.deepEqual(p.modules, [{name: '5MN Quad LiF Restrained Microwarpdrive', slotGroup: 1}, {name: 'Miner I', slotGroup: 2}]);
  assert.deepEqual(p.drones, [{name: 'Hobgoblin I', qty: 2}]);assert.deepEqual(p.cargo, []);assert.deepEqual(p.problems, []);
});
test('the fit title may hold commas; only the first comma ends the ship name', () => {
  const p = parseEft('[Tengu, PvE, L4s, shield, v2]\nDamage Control II');
  assert.equal(p.ship, 'Tengu');assert.equal(p.title, 'PvE, L4s, shield, v2');
  assert.equal(parseEft('[Tengu]').title, 'Tengu', 'without a comma the title is the ship');
  assert.equal(parseEft('[Tengu, ]').title, 'Tengu', 'an empty title falls back to the ship');
});
test('a header alone is an empty fit', () => {
  assert.deepEqual(parseEft('[Venture, Bare]'), {ship: 'Venture', title: 'Bare', modules: [], drones: [], cargo: [], problems: []});
  assert.deepEqual(parseEft('\n\n  [Venture, Bare]  \n\n\n'), {ship: 'Venture', title: 'Bare', modules: [], drones: [], cargo: [], problems: []});
});
test('lines it cannot read are reported with their line number and parsing carries on', () => {
  const p = parseEft(`[Rifter, Broken]
Damage Control II
[Something else]
#### notes
Hobgoblin I x0
12345

Warp Scrambler II, {charge}
<b>bold</b>
1MN Afterburner II
Warrior II x 5`);
  assert.deepEqual(p.problems, [
    {line: 3, text: '[Something else]', reason: 'Not a module, drone or cargo line'},
    {line: 4, text: '#### notes', reason: 'Not an item name'},
    {line: 5, text: 'Hobgoblin I x0', reason: 'Quantity must be at least 1'},
    {line: 6, text: '12345', reason: 'Not an item name'},
    {line: 8, text: 'Warp Scrambler II, {charge}', reason: 'Not a charge name'},
    {line: 9, text: '<b>bold</b>', reason: 'Not an item name'}]);
  // "x 5" is not the game's stack form: it reads as a name, which the lookup will then fail to find.
  assert.deepEqual(p.modules.map(m => [m.name, m.slotGroup]), [['Damage Control II', 0], ['1MN Afterburner II', 1], ['Warrior II x 5', 1]]);
  assert.deepEqual(p.drones, []);
});
test('without a [Ship, title] header there is no fit', () => {
  for (const text of ['', '   \n\n', null, undefined, 'Damage Control II\n[Rifter, x]', '[Empty High slot]\nMiner I', '[, title]', 'Rifter, Small gang]', 42]) assert.equal(parseEft(text), null, String(text));
});
test('eftNames lists the ship, modules, charges, drones and cargo once each', () => {
  const p = parseEft('[Rifter, x]\n200mm AutoCannon II, Republic Fleet EMP S\n200mm AutoCannon II, Republic Fleet EMP S\nDamage Control II\n\nWarrior II x2\n\nRepublic Fleet EMP S x100\nRifter x1');
  assert.deepEqual(eftNames(p), ['Rifter', '200mm AutoCannon II', 'Republic Fleet EMP S', 'Damage Control II', 'Warrior II']);
  assert.deepEqual(eftNames(null), []);
});
test('stacks of the same type in one bay add up to one line', () => {
  assert.deepEqual(parseEft('[Venture, x]\nHobgoblin I x2\nHobgoblin I x3\n\nNanite Repair Paste x10\n\nNanite Repair Paste x5').cargo, [{name: 'Nanite Repair Paste', qty: 15}]);
  assert.deepEqual(parseEft('[Venture, x]\nHobgoblin I x2\nHobgoblin I x3').drones, [{name: 'Hobgoblin I', qty: 5}]);
});
