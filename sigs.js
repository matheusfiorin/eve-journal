// Scanner paste parser, signature merge, structure and timer lines, and bookmark names for the wormhole chain.
// The parsing rules, rank merge and bookmark token set follow Wanderer (https://github.com/wanderer-industries/wanderer),
// MIT licence, Copyright (c) the Wanderer authors. Pure functions, no I/O, so the same file runs in Node and QuickJS.

// One row per key, one column per client language. EN is Must (the pilots' client, D-32); RU/FR/DE are Should and are
// best-effort strings until fixtures from those clients exist.
const KINDS = {
  sig:        {en:'Cosmic Signature', ru:'Космическая сигнатура', fr:'Signature cosmique', de:'Kosmische Signatur'},
  anomaly:    {en:'Cosmic Anomaly', ru:'Космическая аномалия', fr:'Anomalie cosmique', de:'Kosmische Anomalie'},
  structure:  {en:'Structure', ru:'Структура', fr:'Structure', de:'Struktur'},
  ship:       {en:'Ship', ru:'Корабль', fr:'Vaisseau', de:'Schiff'},
  deployable: {en:'Deployable', ru:'Развёртываемый объект', fr:'Déployable', de:'Einsetzbares Objekt'},
  drone:      {en:'Drone', ru:'Дрон', fr:'Drone', de:'Drohne'},
  starbase:   {en:'Starbase', ru:'Звёздная база', fr:'Base stellaire', de:'Sternenbasis'},
};
const GROUPS = {
  wormhole: {en:'Wormhole', ru:'Червоточина', fr:'Trou de ver', de:'Wurmloch'},
  gas:      {en:'Gas Site', ru:'Газовый район', fr:'Site de gaz', de:'Gasgebiet'},
  relic:    {en:'Relic Site', ru:'Археологический район', fr:'Site de reliques', de:'Reliktgebiet'},
  data:     {en:'Data Site', ru:'Информационный район', fr:'Site de données', de:'Datengebiet'},
  ore:      {en:'Ore Site', ru:'Рудный район', fr:'Site de minerai', de:'Erzgebiet'},
  combat:   {en:'Combat Site', ru:'Боевой район', fr:'Site de combat', de:'Kampfgebiet'},
};
export const KIND_KEYS = Object.keys(KINDS), GROUP_KEYS = Object.keys(GROUPS);
export const DICTIONARY = {kinds: KINDS, groups: GROUPS};
const invert = table => { const m = new Map(); for (const [key, langs] of Object.entries(table)) for (const s of Object.values(langs)) m.set(s.toLowerCase(), key); return m; };
const KIND_OF = invert(KINDS), GROUP_OF = invert(GROUPS);

const ID = /^[A-Z]{3}-\d{3}$/; // MC-04

// `kinds`: the kind keys the pilot has switched on (default all); anything else folds into `sig`.
export function parse(text, {kinds} = {}) {
  const on = kinds ? new Set(kinds) : null, byId = new Map(), withId = new Set();
  let skipped = 0;
  for (const line of String(text ?? '').split(/\r?\n/)) {
    if (!line.trim()) continue;
    const c = line.split('\t'), id = c[0].trim();
    if (c.length !== 6 || !ID.test(id)) { skipped++; continue; }
    withId.add(id);
    let kind = KIND_OF.get(c[1].trim().toLowerCase());
    if (!kind) { skipped++; continue; } // a valid id with a kind we cannot read is what "unsupported language" counts
    if (on && !on.has(kind)) kind = 'sig';
    // A repeated id replaces the earlier row (a re-scan inside one paste) but keeps its position.
    byId.set(id, {id, kind, group: GROUP_OF.get(c[2].trim().toLowerCase()) || '', name: c[3].trim() || 'Unknown'});
  }
  const rows = [...byId.values()];
  return {rows, skipped, unsupportedLanguage: withId.size > rows.length};
}

// 0: no group, 1: group but no name, 2: both. Updates only raise it, so a half-scanned re-paste never erases a resolved sig.
export const rank = s => !s.group ? 0 : !s.name || s.name === 'Unknown' ? 1 : 2;

// A paste is a full scan of the system, so sigs missing from it are reported as removed; the chain then holds them for the
// pilot's lazy-delete delay (0/10/30 s) so Undo can bring them back. `removeMissing: false` is for partial pastes.
export function merge(existing, rows, {removeMissing = true} = {}) {
  const have = new Map((existing || []).map(s => [s.id, s])), seen = new Set(), out = {added: [], updated: [], removed: [], unchanged: []};
  for (const r of rows || []) {
    seen.add(r.id);
    const old = have.get(r.id);
    if (!old) out.added.push({...r});
    else if (rank(r) > rank(old)) out.updated.push({...old, kind: r.kind, group: r.group, name: r.name}); // type, link, notes ride along from old
    else out.unchanged.push(old);
  }
  for (const s of have.values()) if (!seen.has(s.id)) (removeMissing ? out.removed : out.unchanged).push(s);
  return out;
}

// d-scan style lines: type id, name, type name, distance. `structureTypes` is {typeId: name} from the J-space doc (D-24).
export function parseStructures(text, structureTypes = {}) {
  const out = [];
  for (const line of String(text ?? '').split(/\r?\n/)) {
    const c = line.split('\t');
    if (c.length !== 4) continue;
    const typeId = Number(c[0].trim());
    if (!Number.isInteger(typeId) || !Object.hasOwn(structureTypes, typeId)) continue;
    out.push({typeId, name: c[1].trim().replace(/^J\d{6} - /, ''), typeName: c[2].trim() || structureTypes[typeId]});
  }
  return out;
}

// Third line of the in-game timer copy, e.g. "Reinforced until 2026.12.01 18:30" (EVE time is UTC).
export function parseTimer(text) {
  const m = String(text ?? '').split(/\r?\n/)[2]?.match(/(\w+)\s+until\s+(\d{4})\.(\d\d)\.(\d\d) (\d\d):(\d\d)/);
  const state = m?.[1].toLowerCase();
  if (state !== 'anchoring' && state !== 'reinforced') return null;
  return {state, until: Date.UTC(+m[2], m[3] - 1, +m[4], +m[5], +m[6])};
}

// Jump-mass thresholds in kg (D-09). Above 1e9 is capital (the 1.35e9 to 2e9 holes); 0 or unknown gives ''.
export const SIZE_STEPS = [[5e6, 'S'], [62e6, 'M'], [375e6, 'L'], [1e9, 'XL']];
export const sizeOf = jumpMass => jumpMass > 0 ? (SIZE_STEPS.find(([max]) => jumpMass <= max)?.[1] ?? 'capital') : '';
const SIZE_SHORT = {L: '', capital: 'C'}; // L is the common size so it stays out of the name; capital is one letter

export const lowestFree = used => { const u = new Set(used || []); let i = 1; while (u.has(i)) i++; return i; };
const DEST = {thera: 'Thera', pochven: 'Pochven'};
const destShort = d => [].concat(d ?? []).map(x => DEST[x] || x.toUpperCase().replace(/_/g, '/')).join('/');
const TIME = {decaying: 'Decay', eol: 'EOL', critical: '<1h'}, MASS = {half: 'Destab', verge: 'Crit'};

// ctx: {used:[indices taken by this system's wormhole sigs], parentIndex, sig, type, dest, temp, jumpMass, totalMass (kg),
// statics:[types of the source system], time, mass}. Unknown tokens stay as typed; a missing value prints blank.
export function bookmark(template, ctx = {}) {
  const sig = ctx.sig || '', index = ctx.index ?? lowestFree(ctx.used);
  const tokens = {
    index: () => index,
    chain: () => ctx.parentIndex == null ? index : `${ctx.parentIndex}-${index}`,
    sig: () => sig, sig3: () => sig.slice(0, 3),
    type: () => ctx.type || '', dest: () => destShort(ctx.dest),
    temp: () => ctx.temp || '',
    size: () => { const s = sizeOf(ctx.jumpMass); return s in SIZE_SHORT ? SIZE_SHORT[s] : s; },
    gt: () => ctx.totalMass > 0 ? (ctx.totalMass / 1e9).toFixed(2) : '',
    dir: () => ctx.type ? (ctx.type === 'K162' ? 'In' : 'Out') : '',
    spawn: () => ctx.type && ctx.statics ? (ctx.statics.includes(ctx.type) ? 'Static' : 'Wandering') : '',
    time: () => TIME[ctx.time] || '', mass: () => MASS[ctx.mass] || '', // fresh and normal print blank (D-29)
  };
  return String(template ?? '').replace(/\{(\w+)\}/g, (all, k) => Object.hasOwn(tokens, k) ? tokens[k]() : all);
}
