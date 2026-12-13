// EVE's dogma: what a fitted ship's attributes come to once every skill, hull bonus, module, rig, charge and implant has
// had its say. Pure: the static data comes in as a "pack" of ESI objects (universe/types with category_id added,
// dogma/effects, dogma/attributes), which the Android app's DogmaPackLoader builds and the web can build the same way.
// fitstats.js turns the result into the numbers a pilot reads (EHP, DPS, capacitor, speed).
//
// The rules follow CCP's modifier model: each effect lists modifiers (func, domain, modified and modifying attribute,
// operator); an attribute is its base value, then the operators in order, with the stacking penalty on multipliers of
// non-stackable attributes unless the source is a ship, charge, skill, implant or subsystem. Penalised multipliers
// only diminish each other within one stacking group (operator, plus the `stack` key a written-out rule may set).
// Two effects the data does not describe fully are written out here: the propulsion modules' speed boost
// (mass-dependent) and per-level bonuses. A skill's bonus counts once per trained level. A hull's per-level bonuses
// (shipBonus*, miningBargeBonus*, freighterBonus*…) count once per level of the hull's first required skill, elite*
// ones per level of its second; a hull with several racial skills (pirate hulls) takes the one its bonus name points
// at; role bonuses and a few named exceptions are flat. A T3 subsystem's subsystemBonus* attributes count once per
// level of the subsystem's own first required skill. Each rule steps aside when the data already multiplies the
// attribute by the skill level itself. Not yet checked against live data: compare with the game before trusting a
// number to the decimal.

export const OP = {preAssign:-1, preMul:0, preDiv:1, modAdd:2, modSub:3, postMul:4, postDiv:5, postPercent:6, postAssign:7};
const ORDER = [-1, 0, 1, 2, 3, 4, 5, 6, 7];
export const CATEGORY = {ship:6, module:7, charge:8, skill:16, drone:18, implant:20, subsystem:32};
// Stacking penalties never apply to these sources.
const EXEMPT = new Set([6, 8, 16, 20, 32]);
// Effect categories: 0 passive, 1 active, 2 target, 3 area, 4 online, 5 overload, 6 dungeon, 7 system.
const STATE = {offline:0, online:1, active:2, overload:3};
const MODULE_CATEGORIES = [[1, [0, 4]], [2, [1]], [3, [5]]];
export const CHARACTER = 1373;
export const SKILL_LEVEL = 280;
/** Required-skill attributes: primary, secondary, tertiary, then the fourth to sixth. */
export const REQUIRED_SKILLS = [182, 183, 184, 1285, 1289, 1290];
// Slot effects: which rack a module goes in.
const SLOT_EFFECTS = [[12, 'high'], [13, 'mid'], [11, 'low'], [2663, 'rig'], [3772, 'sub']];
// ESI keeps these on the type itself and not always in dogma_attributes.
const TOP_LEVEL = [['mass', 4], ['capacity', 38], ['volume', 161], ['radius', 162]];
const PROP = {afterburner:'moduleBonusAfterburner', mwd:'moduleBonusMicrowarpdrive'};
const A = {mass:4, maxVelocity:37, speedFactor:20, speedBoostFactor:567, massAddition:796};
// Bonuses named like per-level hull bonuses that EVE gives flat: Navy destroyer bonuses, one Heavy Interdictor bonus,
// the siege speed multiplier and the tournament ships' (AT, ATC, ATF) bonuses.
const FLAT_HULL = [/^shipBonusNavyDestroyer/i, /^eliteBonusHeavyInterdictors3$/i, /^shipBonusSiegeSpeedMultiplier$/i, /^shipBonusAT/];
// Per-level hull bonus families besides shipBonus*; elite* names take the hull's second skill.
const PER_LEVEL_HULL = /^(shipBonus|elite|miningBargeBonus|exhumersBonus|expeditionFrigateBonus|freighterBonus|industrialCommandBonus|capitalIndustrialShipBonus)/i;
// Which of a hull's several skills a bonus belongs to, matched against skill names: shipBonus<race><class><n>
// (shipBonusCC2: Caldari Cruiser) or a family prefix (exhumersBonus: Exhumers).
const FAMILY = /^(miningBarge|exhumers|expeditionFrigate|freighter|industrialCommand|capitalIndustrialShip)Bonus/;
const RACE = {A:'amarr', C:'caldari', G:'gallente', M:'minmatar', P:'precursor'};
const HULL_CLASS = {F:'frigate', D:'destroyer', C:'cruiser', BC:'battlecruiser', B:'battleship', I:'industrial'};
/** The stacking penalty of the i-th strongest multiplier (0 is unpenalised). */
export const penalty = i => Math.exp(-((i / 2.67) ** 2));

const entries = o => o instanceof Map ? [...o.entries()] : Object.entries(o || {});

/** The ESI objects as maps keyed by number, with only what the engine reads. */
export function pack(raw = {}) {
  const types = new Map(), effects = new Map(), attributes = new Map();
  for (const [, t] of entries(raw.types)) {
    const id = Number(t.type_id), attrs = new Map((t.dogma_attributes || []).map(a => [Number(a.attribute_id), Number(a.value)]));
    for (const [field, attr] of TOP_LEVEL) if (!attrs.has(attr) && typeof t[field] === 'number') attrs.set(attr, t[field]);
    const fx = (t.dogma_effects || []).map(e => Number(e.effect_id));
    types.set(id, {id, name:t.name ?? `#${id}`, group:Number(t.group_id), category:Number(t.category_id), attrs, effects:fx,
      defaultEffect:Number((t.dogma_effects || []).find(e => e.is_default)?.effect_id ?? 0) || null, published:t.published !== false});
  }
  for (const [, e] of entries(raw.effects)) {
    const id = Number(e.effect_id);
    effects.set(id, {id, name:e.name || '', category:Number(e.effect_category ?? 0),
      duration:e.duration_attribute_id ?? null, discharge:e.discharge_attribute_id ?? null, range:e.range_attribute_id ?? null,
      falloff:e.falloff_attribute_id ?? null, tracking:e.tracking_speed_attribute_id ?? null,
      modifiers:(e.modifiers || []).map(m => ({func:m.func, domain:m.domain ?? null, attr:m.modified_attribute_id, from:m.modifying_attribute_id,
        op:m.operator, group:m.group_id ?? null, skill:m.skill_id ?? null}))});
  }
  for (const [, a] of entries(raw.attributes)) attributes.set(Number(a.attribute_id), {id:Number(a.attribute_id), name:a.name || '',
    default:Number(a.default_value ?? 0), stackable:a.stackable !== false, highIsGood:a.high_is_good !== false});
  return {types, effects, attributes};
}

/** The rack a module type is fitted in, from its slot effect, or null for things that are not modules (charges, drones). */
export function slotOf(p, typeId) {
  const t = p.types.get(Number(typeId));
  if (!t) return null;
  for (const [effect, slot] of SLOT_EFFECTS) if (t.effects.includes(effect)) return slot;
  return null;
}
/** Whether a module can be switched on (it has an active or a target effect: a web, a remote repairer); passive modules,
 * rigs and subsystems sit at online. */
export const canActivate = (p, typeId) => (p.types.get(Number(typeId))?.effects || []).some(id => [1, 2].includes(p.effects.get(id)?.category));
export const canOverload = (p, typeId) => (p.types.get(Number(typeId))?.effects || []).some(id => p.effects.get(id)?.category === 5);
/** The state a module is in when it is just fitted: active when it can be, else online. */
export const defaultState = (p, typeId) => canActivate(p, typeId) ? 'active' : 'online';
// chargeGroup1-5, then the three CCP added later: the charge groups a module takes.
const CHARGE_GROUPS = [604, 605, 606, 609, 610, 2076, 2077, 2078];
const CHARGE_SIZE = 128;
/**
 * Whether a charge can be loaded in a module: its group is one the module lists and, when the module has a charge size
 * (turrets, launchers, capacitor boosters), the charge has the same. A module's group alone does not say: Projectile
 * Weapon holds autocannons and artillery of every size, and Tech II guns take ammo their Tech I versions do not.
 */
export function canLoad(p, moduleId, chargeId) {
  const m = p.types.get(Number(moduleId)), c = p.types.get(Number(chargeId));
  if (!m || !c || !CHARGE_GROUPS.some(a => Number(m.attrs.get(a)) === c.group)) return false;
  const size = m.attrs.get(CHARGE_SIZE);
  return !(size > 0) || c.attrs.get(CHARGE_SIZE) === size;
}
/** The skills a type requires, as type ids. */
export const requiredSkills = (p, typeId) => REQUIRED_SKILLS.map(a => p.types.get(Number(typeId))?.attrs.get(a)).filter(v => v > 0).map(Number);

/**
 * A fit's items with their modified attributes. fit = {ship, modules:[{type, slot, state, charge}], drones:[{type, qty}],
 * implants:[type], skills:{skillId: level} or null for every skill at `allSkills` (5), hullLevels:false to take hull
 * bonuses as written}. Types missing from the pack are
 * left out and listed in `missing`. `value(item, attr)` is the attribute after every modifier; it is computed when first
 * asked and kept.
 */
export function simulate(p, fit = {}) {
  const missing = new Set(), items = [];
  const typeOf = id => { const t = p.types.get(Number(id)); if (!t && id) missing.add(Number(id)); return t; };
  const add = (kind, typeId, extra = {}) => { const type = typeOf(typeId); if (!type) return null; const it = {key:items.length, kind, type, ...extra}; items.push(it); return it; };
  const char = add('char', CHARACTER) || (() => { const it = {key:items.length, kind:'char', type:{id:CHARACTER, name:'Character', group:1, category:3, attrs:new Map(), effects:[]}}; items.push(it); return it; })();
  const ship = fit.ship ? add('ship', fit.ship) : null;
  const modules = [], charges = [], drones = [], implants = [], skills = [];
  (fit.modules || []).forEach((m, index) => {
    const slot = m.slot || slotOf(p, m.type);
    const state = slot === 'rig' || slot === 'sub' ? 'online' : (m.state in STATE ? m.state : defaultState(p, m.type));
    const mod = add('module', m.type, {slot, state, index});
    if (!mod) return;
    modules.push(mod);
    if (m.charge) { const c = add('charge', m.charge, {parent:mod}); if (c) { mod.charge = c; charges.push(c); } }
  });
  for (const d of fit.drones || []) { const it = add('drone', d.type, {qty:Math.max(0, d.qty ?? 1), active:d.active !== false}); if (it) drones.push(it); }
  for (const i of fit.implants || []) { const it = add('implant', i); if (it) implants.push(it); }
  const levels = fit.skills ? new Map(entries(fit.skills).map(([k, v]) => [Number(k), Number(v)])) : null;
  for (const t of p.types.values()) {
    if (t.category !== CATEGORY.skill || !t.published) continue;
    const level = levels ? levels.get(t.id) ?? 0 : fit.allSkills ?? 5;
    if (level > 0) skills.push(add('skill', t.id, {level}));
  }
  const fitted = [...modules, ...charges];
  const owned = [...modules, ...charges, ...drones];
  const requires = (it, skill) => REQUIRED_SKILLS.some(a => it.type.attrs.get(a) === skill);
  // What an effect's domain names, seen from the item that owns the effect.
  const domainOf = (src, domain) => {
    switch (domain) {
      case 'shipID': return ship;
      case 'charID': return char;
      case 'itemID': return src;
      case 'otherID': return src.kind === 'module' ? src.charge || null : src.kind === 'charge' ? src.parent : null;
      default: return null; // target, structure: not this fit
    }
  };
  const located = it => it === ship ? fitted : it === char ? [ship, ...fitted, ...implants].filter(Boolean) : [];
  const targetsOf = (src, m) => {
    const dom = domainOf(src, m.domain);
    if (!dom) return [];
    const skill = m.skill === -1 ? src.type.id : m.skill;
    switch (m.func) {
      case 'ItemModifier': return [dom];
      case 'LocationModifier': return located(dom);
      case 'LocationGroupModifier': return located(dom).filter(t => t.type.group === m.group);
      case 'LocationRequiredSkillModifier': return located(dom).filter(t => requires(t, skill));
      case 'OwnerRequiredSkillModifier': return dom === char ? owned.filter(t => requires(t, skill)) : [];
      default: return [];
    }
  };
  // Which effect categories run on an item in its state.
  const live = it => {
    if (it.kind === 'module') { const rank = STATE[it.state] ?? 1; return new Set(MODULE_CATEGORIES.filter(([r]) => rank >= r).flatMap(([, c]) => c)); }
    if (it.kind === 'charge') return (STATE[it.parent.state] ?? 0) >= 1 ? new Set([0]) : new Set();
    return new Set([0, 4]);
  };
  // A skill's bonus counts once per level, unless the data already multiplies it by the level on the skill itself.
  const selfScaled = new Map();
  const scaledBySelf = (type, attr) => {
    const key = `${type.id}:${attr}`;
    if (!selfScaled.has(key)) selfScaled.set(key, type.effects.some(id => (p.effects.get(id)?.modifiers || []).some(m => m.func === 'ItemModifier' && m.domain === 'itemID' && m.attr === attr && m.from === SKILL_LEVEL)));
    return selfScaled.get(key);
  };

  const incoming = new Map(); // item key -> attr -> [{op, src, from, fn}]
  const push = (target, attr, mod) => {
    let byAttr = incoming.get(target.key);
    if (!byAttr) incoming.set(target.key, byAttr = new Map());
    if (!byAttr.has(attr)) byAttr.set(attr, []);
    byAttr.get(attr).push(mod);
  };
  for (const src of items) {
    const cats = live(src);
    for (const effectId of src.type.effects) {
      const e = p.effects.get(effectId);
      if (!e || !cats.has(e.category)) continue;
      const prop = src.kind === 'module' && (e.name === PROP.afterburner || e.name === PROP.mwd);
      for (const m of e.modifiers) {
        if (m.attr == null || m.op == null || !ORDER.includes(m.op)) continue;
        if (prop && ship && domainOf(src, m.domain) === ship && (m.attr === A.mass || m.attr === A.maxVelocity)) continue; // written out below
        for (const t of targetsOf(src, m)) push(t, m.attr, {op:m.op, src, from:m.from});
      }
      if (prop && ship) {
        push(ship, A.mass, {op:OP.modAdd, src, from:A.massAddition});
        // EVE's boost is its own multiplier: it neither takes the first, unpenalised place among velocity bonuses
        // (overdrives, implants…) nor is penalised with them.
        push(ship, A.maxVelocity, {op:OP.postMul, stack:'prop', src, fn:() => 1 + value(src, A.speedFactor) * value(src, A.speedBoostFactor) / (value(ship, A.mass) || 1) / 100});
      }
    }
  }

  const memo = new Map(), busy = new Set();
  const base = (it, attr) => {
    if (it.kind === 'skill' && attr === SKILL_LEVEL) return it.level;
    return it.type.attrs.has(attr) ? it.type.attrs.get(attr) : p.attributes.get(attr)?.default ?? 0;
  };
  const levelOf = skillId => skills.find(s => s.type.id === skillId)?.level ?? 0;
  // When a skill's own effect already raises a hull or subsystem bonus attribute, the data scales it and we must not.
  const dataScalesHull = new Set(skills.flatMap(s => s.type.effects.flatMap(id => (p.effects.get(id)?.modifiers || []).filter(m => m.domain === 'shipID').map(m => m.attr))));
  // The skill a hull bonus counts against: elite* the second required skill; otherwise the one skill whose name the bonus
  // points at when the hull has several (a pirate hull's shipBonusCC2 is Caldari Cruiser, its shipBonusGC2 Gallente
  // Cruiser), else the first. Each wanted word must start a word of the skill's name, so "cruiser" is not "battlecruiser".
  const hullSkill = name => {
    const reqs = requiredSkills(p, ship.type.id);
    if (/^elite/i.test(name)) return reqs[1];
    const code = /^shipBonus([ACGMP])(BC|B|C|D|F|I)\d*$/.exec(name), family = FAMILY.exec(name);
    const wanted = code ? [RACE[code[1]], HULL_CLASS[code[2]]] : family ? family[1].split(/(?=[A-Z])/).map(w => w.toLowerCase()) : null;
    if (!wanted || reqs.length < 2) return reqs[0];
    const match = reqs.filter(id => { const w = (p.types.get(id)?.name || '').toLowerCase().split(/\s+/); return wanted.every(x => w.some(y => y.startsWith(x))); });
    return match.length === 1 ? match[0] : reqs[0];
  };
  const hullLevel = (src, attr) => {
    if (dataScalesHull.has(attr)) return 1;
    const name = p.attributes.get(attr)?.name || '';
    if (src.type.category === CATEGORY.subsystem) return /^subsystemBonus/i.test(name) ? levelOf(requiredSkills(p, src.type.id)[0]) : 1;
    if (/role/i.test(name) || FLAT_HULL.some(r => r.test(name)) || !PER_LEVEL_HULL.test(name)) return 1;
    return levelOf(hullSkill(name));
  };
  const amount = mod => {
    if (mod.fn) return mod.fn();
    const v = value(mod.src, mod.from);
    if (mod.from === SKILL_LEVEL) return v;
    if (mod.src.kind === 'skill') return scaledBySelf(mod.src.type, mod.from) ? v : v * mod.src.level;
    if ((mod.src.kind === 'ship' || mod.src.type.category === CATEGORY.subsystem) && fit.hullLevels !== false) return v * hullLevel(mod.src, mod.from);
    return v;
  };
  function value(it, attr) {
    if (!it) return 0;
    const key = `${it.key}:${attr}`;
    if (memo.has(key)) return memo.get(key);
    if (busy.has(key)) return base(it, attr); // a loop in the data: stop at the base value
    busy.add(key);
    let v = base(it, attr);
    const mods = incoming.get(it.key)?.get(attr) || [];
    const stackable = p.attributes.get(attr)?.stackable ?? true;
    for (const op of ORDER) {
      const here = mods.filter(m => m.op === op);
      if (!here.length) continue;
      const amounts = here.map(m => ({v:amount(m), exempt:stackable || EXEMPT.has(m.src.type.category), stack:m.stack ?? null}));
      if (op === OP.preAssign || op === OP.postAssign) v = amounts[amounts.length - 1].v;
      else if (op === OP.modAdd) v += amounts.reduce((s, a) => s + a.v, 0);
      else if (op === OP.modSub) v -= amounts.reduce((s, a) => s + a.v, 0);
      else {
        const factor = a => op === OP.postPercent ? 1 + a.v / 100 : op === OP.preDiv || op === OP.postDiv ? (a.v ? 1 / a.v : 1) : a.v;
        for (const stack of new Set(amounts.map(a => a.stack))) v *= multiply(amounts.filter(a => a.stack === stack).map(a => ({f:factor(a), exempt:a.exempt})));
      }
    }
    busy.delete(key);
    memo.set(key, v);
    return v;
  }
  return {pack:p, items, char, ship, modules, charges, drones, implants, skills, missing:[...missing], value,
    /** The modifiers that reach an attribute, strongest first, for an "why is it this number" view. */
    sources:(it, attr) => (incoming.get(it?.key)?.get(attr) || []).map(m => ({op:m.op, from:m.src.type.id, name:m.src.type.name, kind:m.src.kind, amount:amount(m)}))};
}

/** The product of multipliers, the penalised ones (bonuses and maluses each strongest first) diminished by `penalty`. */
export function multiply(factors) {
  let out = 1;
  const up = [], down = [];
  for (const {f, exempt} of factors) { if (exempt) out *= f; else if (f > 1) up.push(f); else if (f < 1) down.push(f); }
  up.sort((a, b) => b - a).forEach((f, i) => { out *= 1 + (f - 1) * penalty(i); });
  down.sort((a, b) => a - b).forEach((f, i) => { out *= 1 + (f - 1) * penalty(i); });
  return out;
}
