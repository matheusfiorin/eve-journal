// A ship's current fit from the items inside it: [type_id, location_flag, quantity] rows, as the Worker keeps them
// (worker/pilotdata.js fitOf). Pure; names are resolved by the caller.
const SLOT = [[/^HiSlot(\d+)$/, 'high'], [/^MedSlot(\d+)$/, 'mid'], [/^LoSlot(\d+)$/, 'low'], [/^RigSlot(\d+)$/, 'rig'], [/^SubSystemSlot(\d+)$/, 'sub']];
export const SLOTS = [['high', 'High slots'], ['mid', 'Mid slots'], ['low', 'Low slots'], ['rig', 'Rigs'], ['sub', 'Subsystems'], ['drones', 'Drone bay'], ['fighters', 'Fighters'], ['special', 'Special holds'], ['cargo', 'Cargo']];
const FITTED = ['high', 'mid', 'low', 'rig', 'sub'];
/** The group a location flag belongs to, or null for flags that are not part of a fit (implants, skills, hangars). */
export function groupOf(flag) {
  for (const [pattern, group] of SLOT) if (pattern.test(flag)) return group;
  if (flag === 'DroneBay') return 'drones';
  if (/^Fighter(Bay|Tube\d*)$/.test(flag)) return 'fighters';
  if (flag === 'Cargo') return 'cargo';
  if (/^Specialized\w*(Hold|Bay)$|^(FleetHangar|ShipHangar|QuafeBay|FrigateEscapeBay|MobileDepotHold)$/.test(flag)) return 'special';
  return null;
}
const order = flag => Number(/(\d+)$/.exec(flag)?.[1] ?? 0);
/**
 * {group: [{type, qty, flag, charge?}]} in slot order. Fitted modules are one item each; a charge loaded in a module
 * shares its flag, so when catOf says a type is a Charge it hangs on the module in that slot instead of taking a slot.
 */
export function fitGroups(items, catOf = () => null) {
  const out = Object.fromEntries(SLOTS.map(([g]) => [g, []]));
  const rows = (items || []).filter(r => Array.isArray(r) && typeof r[1] === 'string' && groupOf(r[1]) !== null).map(([type, flag, qty]) => ({type, flag, qty: qty || 1, group: groupOf(flag)}))
    .sort((a, b) => order(a.flag) - order(b.flag));
  for (const r of rows) {
    const slot = FITTED.includes(r.group);
    if (slot && catOf(r.type) === 'Charge') { const module = out[r.group].find(m => m.flag === r.flag && !m.charge); if (module) { module.charge = r.type; continue; } }
    // Cargo and bays stack: the same type in two stacks reads as one line.
    const same = !slot && out[r.group].find(m => m.type === r.type);
    if (same) same.qty += r.qty; else out[r.group].push(r);
  }
  return out;
}
/** Standard EFT text: [Ship, fit name], lows, mids, highs, rigs, subsystems, drones, fighters, cargo; blocks split by a blank line.
 * Special holds (ore, gas, fleet hangar) are what the ship is carrying, not its fit: the card shows them, the text leaves them out.
 * A module whose location flag is in `offline` gets EFT's " /OFFLINE", which parseEft reads back. */
export function eft({ship, title, items, nameOf, catOf, offline = []}) {
  const g = fitGroups(items, catOf), n = id => nameOf(id), off = new Set(offline);
  const slots = key => g[key].map(m => (m.charge ? `${n(m.type)}, ${n(m.charge)}` : n(m.type)) + (off.has(m.flag) ? ' /OFFLINE' : ''));
  const stacks = key => g[key].map(m => `${n(m.type)} x${m.qty}`);
  const blocks = [slots('low'), slots('mid'), slots('high'), slots('rig'), slots('sub'), stacks('drones'), stacks('fighters'), stacks('cargo')].filter(b => b.length);
  return `[${n(ship)}, ${title || n(ship)}]\n${blocks.map(b => b.join('\n')).join('\n\n')}`.trimEnd();
}
/** How many modules sit in each slot group, and the stacked quantities in the bays and holds. */
export function fitCounts(items, catOf) {
  const g = fitGroups(items, catOf);
  return Object.fromEntries(SLOTS.map(([key]) => [key, FITTED.includes(key) ? g[key].length : g[key].reduce((t, m) => t + m.qty, 0)]));
}
// Reading EFT back. The text carries names only, so the parser cannot tell a drone from a fighter or a cargo stack, nor a
// high slot from a low one: it records where each line sat and the caller settles the real slot from item data.
const EMPTY = /^\[empty (high|med|low|rig|subsystem) slot\]$/i, STACK = /^(.+?) x(\d+)$/, OFFLINE = /\s*\/offline$/i;
// Type names are letters, digits, spaces and a little punctuation; these characters never appear in one, so a line holding
// them (markup, a pasted table, a comment) is reported rather than looked up.
const isName = s => /\p{L}/u.test(s) && !/[[\]{}<>|=;#\t]/.test(s);
/**
 * Standard EFT, as the game, pyfa and EVE's "copy to clipboard" write it, or null without a [Ship, title] header.
 * Modules keep slotGroup, the 0-based index of the blank-line-separated block they came from, as a hint only. Stacks
 * (Name xN) in the first block that has any are taken as drones and those in later blocks as cargo; fighters come out as
 * cargo by that guess, which the caller corrects once it knows each type's category. Lines it cannot read go to problems
 * and parsing carries on.
 */
export function parseEft(text) {
  const lines = String(text ?? '').replace(/^﻿/, '').split(/\r?\n/).map(l => l.trim());
  const start = lines.findIndex(Boolean), head = /^\[(.+)\]$/.exec(lines[start] ?? '');
  if (!head || EMPTY.test(lines[start])) return null;
  // Split on the first comma only: fit titles may hold commas, ship names never do.
  const comma = head[1].indexOf(','), ship = (comma < 0 ? head[1] : head[1].slice(0, comma)).trim();
  if (!ship) return null;
  const out = {ship, title: comma < 0 ? ship : head[1].slice(comma + 1).trim() || ship, modules: [], drones: [], cargo: [], problems: []};
  // Bays repeat a type across stacks in the game's export; one line per type, as eft() writes it.
  const add = (list, n, qty) => { const same = list.find(s => s.name === n); if (same) same.qty += qty; else list.push({name: n, qty}); };
  let block = -1, open = false, stackBlock = -1;
  lines.slice(start + 1).forEach((line, i) => {
    if (!line) { open = false; return; }
    if (!open) { block++; open = true; }
    const problem = reason => out.problems.push({line: start + i + 2, text: line, reason});
    if (EMPTY.test(line)) return;
    if (line.startsWith('[')) return problem('Not a module, drone or cargo line');
    const stack = STACK.exec(line);
    if (stack) {
      const qty = Number(stack[2]);
      if (qty < 1) return problem('Quantity must be at least 1');
      if (!isName(stack[1])) return problem('Not an item name');
      if (stackBlock < 0) stackBlock = block;
      return add(block === stackBlock ? out.drones : out.cargo, stack[1].trim(), qty);
    }
    const offline = OFFLINE.test(line), [mod, ...rest] = line.replace(OFFLINE, '').split(','), charge = rest.join(',').trim();
    if (!isName(mod.trim()) || (rest.length && !isName(charge))) return problem(rest.length && isName(mod.trim()) ? 'Not a charge name' : 'Not an item name');
    out.modules.push({name: mod.trim(), ...(rest.length ? {charge} : {}), ...(offline ? {offline: true} : {}), slotGroup: block});
  });
  return out;
}
/** Every type name a parsed fit refers to, once each, for a single name-to-id lookup. */
export function eftNames(parsed) {
  if (!parsed) return [];
  return [...new Set([parsed.ship, ...parsed.modules.flatMap(m => m.charge ? [m.name, m.charge] : [m.name]), ...parsed.drones.map(s => s.name), ...parsed.cargo.map(s => s.name)])];
}
