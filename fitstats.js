// What a fit does, in the numbers a pilot reads in the fitting window: slots and resources, tank (HP, resists, EHP,
// repairs), damage (DPS and volley by weapon kind), capacitor (stable or how long it lasts), navigation and targeting.
// Pure: it reads a dogma.js simulation. Damage ignores reloads and target size and shows spooling weapons fully spooled
// (the unspooled total is beside it); capacitor counts module cycles, passive recharge and capacitor boosters.
import {simulate, canActivate, canOverload, slotOf} from './dogma.js';

export const A = {mass:4, hp:9, power:30, powerOutput:11, cpu:50, cpuOutput:48, maxVelocity:37, rof:51, rechargeRate:55, damageMultiplier:64,
  shieldBonus:68, agility:70, maxTargetRange:76, hullRepair:83, armorRepair:84, hiSlots:14, medSlots:13, lowSlots:12, rigSlots:1137, subSlots:1367,
  turretSlots:102, launcherSlots:101, maxLocked:192, missileMult:212, shield:263, armor:265, capacity:482, shieldRecharge:479, sig:552,
  scanRes:564, droneCapacity:283, maxDrones:352, bandwidth:1271, bandwidthUsed:1272, volume:161, calibration:1132, calibrationCost:1153,
  warpMultiplier:600, baseWarp:1281, em:114, exp:116, kin:117, therm:118, capacitorBonus:67, chargeCapacity:38, reactivationDelay:669,
  rangeCap:797, pasteMultiplier:1886, spoolMax:2734};
export const DAMAGE = ['em', 'therm', 'kin', 'exp'];
const RES = {shield:{em:271, therm:274, kin:273, exp:272}, armor:{em:267, therm:270, kin:269, exp:268}, hull:{em:113, therm:110, kin:109, exp:111}};
const SENSORS = [['radar', 208], ['ladar', 209], ['magnetometric', 210], ['gravimetric', 211]];
const TURRET = 42, LAUNCHER = 40;
// Self-repair effects and the attribute each repairs by. Remote repairers carry the same amount attributes but repair
// someone else, so the effect, not the attribute, decides.
const LOCAL_REPAIR = new Map([[4, ['shield', A.shieldBonus]], [4936, ['shield', A.shieldBonus]], [27, ['armor', A.armorRepair]], [5275, ['armor', A.armorRepair]], [26, ['hull', A.hullRepair]]]);
const FUELED_SHIELD = 4936, FUELED_ARMOR = 5275, POWER_BOOSTER = 48;
// An ancillary armor repairer with Nanite Repair Paste repairs this many times over when its data does not say.
const PASTE = 3;
// A capacitor booster reloads its clip in 10 s; EVE's target lock range never goes past 250 km.
const BOOSTER_RELOAD = 10000, RANGE_CAP = 250000;
export const UNIFORM = {em:0.25, therm:0.25, kin:0.25, exp:0.25};
const RANK = {offline:0, online:1, active:2, overload:3};
const round = (v, d = 2) => Number.isFinite(v) ? Math.round(v * 10 ** d) / 10 ** d : null;

/** One layer's effective HP against a damage profile: HP divided by the profile-weighted resonance. */
export const effective = (hp, res, profile = UNIFORM) => {
  const total = DAMAGE.reduce((s, d) => s + (profile[d] || 0), 0) || 1;
  const taken = DAMAGE.reduce((s, d) => s + (profile[d] || 0) / total * res[d], 0);
  return taken > 0 ? hp / taken : Infinity;
};

/**
 * The capacitor under a steady drain: EVE's recharge is (10·C/τ)(√x − x) at fraction x, which peaks at 25%. When the
 * drain stays below that peak the capacitor settles at the upper root; otherwise it is run cycle by cycle (each module
 * pays at the start of its cycle; between cycles √x climbs as 1 − (1 − √x₀)·e^(−5t/τ)) until a cycle can't be paid.
 * Capacitor boosters ({amount, duration, clip, reload}) lower the drain by their average in the stability test and, in
 * the run, inject a charge when a cycle can't otherwise be paid.
 */
export function capacitor({capacity, recharge, drains = [], injectors = []}) {
  const tau = recharge / 1000, use = drains.reduce((s, d) => s + (d.duration > 0 ? d.need / (d.duration / 1000) : 0), 0);
  // A booster's average over a clip and its reload; the stability test treats it as steady recharge.
  const inject = injectors.reduce((s, j) => s + (j.clip > 0 && j.duration > 0 ? j.amount * j.clip / ((j.clip * j.duration + (j.reload || 0)) / 1000) : 0), 0);
  const peak = capacity > 0 && tau > 0 ? 2.5 * capacity / tau : 0, net = use - inject;
  const out = {capacity, recharge:tau, peak, use, inject, delta:peak - net};
  if (!(capacity > 0) || !(tau > 0)) return {...out, stable:net <= 0, stableAt:net <= 0 ? 1 : 0, lasts:net <= 0 ? null : 0};
  if (net <= 0) return {...out, stable:true, stableAt:1, lasts:null};
  const k = net * tau / (10 * capacity);
  if (k <= 0.25) { const s = (1 + Math.sqrt(1 - 4 * k)) / 2; return {...out, stable:true, stableAt:s * s, lasts:null}; }
  const live = drains.filter(d => d.duration > 0 && d.need > 0).map(d => ({...d, next:0}));
  // Boosters fire only when a cycle can't be paid, which is how a pilot saves charges.
  const jets = injectors.filter(j => j.clip > 0 && j.duration > 0 && j.amount > 0).map(j => ({...j, left:j.clip, ready:0}));
  let t = 0, c = capacity;
  for (let i = 0; i < 1e6 && t < 86400; i++) {
    const d = live.reduce((a, b) => b.next < a.next ? b : a);
    if (d.next > t) { const s0 = Math.sqrt(Math.max(0, c) / capacity), s = 1 - (1 - s0) * Math.exp(-5 * (d.next - t) / tau); c = s * s * capacity; t = d.next; }
    for (const j of jets) {
      if (c >= d.need) break;
      if (j.ready > t) continue;
      c = Math.min(capacity, c + j.amount);
      j.ready = t + j.duration / 1000;
      if (--j.left === 0) { j.left = j.clip; j.ready += (j.reload || 0) / 1000; }
    }
    if (c < d.need) return {...out, stable:false, stableAt:0, lasts:t};
    c -= d.need;
    d.next = t + d.duration / 1000;
  }
  return {...out, stable:false, stableAt:0, lasts:t};
}

const sum = (list, f) => list.reduce((s, x) => s + f(x), 0);
const damageOf = (f, it) => Object.fromEntries(DAMAGE.map(d => [d, f.value(it, A[d])]));
const addDamage = (a, b, k = 1) => Object.fromEntries(DAMAGE.map(d => [d, (a[d] || 0) + (b[d] || 0) * k]));
const total = dmg => sum(DAMAGE, d => dmg[d] || 0);
// The effect that runs a module's cycle: its default effect, else its first active or target one.
const cycleEffect = (p, it) => p.effects.get(it.type.defaultEffect) || it.type.effects.map(id => p.effects.get(id)).find(e => e?.category === 1 || e?.category === 2) || null;
// A capacitor booster is the one module that feeds its charges into the capacitor (powerBooster effect). Any other
// module loaded with capacitor charges (local or remote ancillary shield booster) burns them instead of capacitor.
const isBooster = m => m.type.effects.includes(POWER_BOOSTER);
const fueled = (f, m) => !!m.charge && !isBooster(m) && (m.type.effects.includes(FUELED_SHIELD) || f.value(m.charge, A.capacitorBonus) > 0);
// A module's capacitor cost per cycle and the cycle in ms, reactivation delay included.
const capCycle = (f, m) => {
  const e = cycleEffect(f.pack, m), ms = e?.duration ? f.value(m, e.duration) : 0;
  return {need:e?.discharge && !fueled(f, m) ? f.value(m, e.discharge) : 0, ms:ms > 0 ? ms + f.value(m, A.reactivationDelay) : 0};
};

/** Every stat of a simulated fit (dogma.simulate's result), against a damage profile for EHP (uniform by default). */
export function stats(f, {profile = UNIFORM} = {}) {
  const p = f.pack, ship = f.ship, v = attr => f.value(ship, attr);
  const on = f.modules.filter(m => RANK[m.state] >= 1), running = f.modules.filter(m => RANK[m.state] >= 2);
  const count = slot => f.modules.filter(m => m.slot === slot).length;
  const has = (m, effect) => m.type.effects.includes(effect);
  const slots = {high:{used:count('high'), total:v(A.hiSlots)}, mid:{used:count('mid'), total:v(A.medSlots)}, low:{used:count('low'), total:v(A.lowSlots)},
    rig:{used:count('rig'), total:v(A.rigSlots)}, sub:{used:count('sub'), total:v(A.subSlots)},
    turret:{used:f.modules.filter(m => has(m, TURRET)).length, total:v(A.turretSlots)}, launcher:{used:f.modules.filter(m => has(m, LAUNCHER)).length, total:v(A.launcherSlots)}};
  // Drones fly in fit order until the character's limit or the ship's bandwidth runs out.
  let left = f.value(f.char, A.maxDrones), band = v(A.bandwidth);
  const flying = f.drones.filter(d => d.active).map(d => {
    const each = f.value(d, A.bandwidthUsed), n = Math.max(0, Math.min(d.qty, left, each > 0 ? Math.floor(band / each + 1e-9) : d.qty));
    left -= n; band -= n * each;
    return {drone:d, n};
  }).filter(x => x.n > 0);
  const resources = {
    cpu:{used:sum(on, m => f.value(m, A.cpu)), total:v(A.cpuOutput)},
    power:{used:sum(on, m => f.value(m, A.power)), total:v(A.powerOutput)},
    calibration:{used:sum(f.modules.filter(m => m.slot === 'rig'), m => f.value(m, A.calibrationCost)), total:v(A.calibration)},
    bandwidth:{used:sum(flying, x => x.n * f.value(x.drone, A.bandwidthUsed)), total:v(A.bandwidth)},
    droneBay:{used:sum(f.drones, d => d.qty * f.value(d, A.volume)), total:v(A.droneCapacity)},
  };

  const layers = Object.fromEntries(Object.entries({shield:A.shield, armor:A.armor, hull:A.hp}).map(([layer, attr]) => {
    const hp = v(attr), res = Object.fromEntries(DAMAGE.map(d => [d, v(RES[layer][d])]));
    return [layer, {hp, resonance:res, resist:Object.fromEntries(DAMAGE.map(d => [d, 1 - res[d]])), ehp:effective(hp, res, profile)}];
  }));
  const repairs = {shield:0, armor:0, hull:0};
  for (const m of running) for (const id of m.type.effects) {
    if (!LOCAL_REPAIR.has(id)) continue;
    const [layer, attr] = LOCAL_REPAIR.get(id), own = p.effects.get(id), e = own?.duration ? own : cycleEffect(p, m);
    const seconds = e?.duration ? f.value(m, e.duration) / 1000 : 0;
    if (!(seconds > 0)) continue;
    const paste = id === FUELED_ARMOR && m.charge ? (m.type.attrs.has(A.pasteMultiplier) ? f.value(m, A.pasteMultiplier) : PASTE) : 1;
    repairs[layer] += f.value(m, attr) * paste / seconds;
  }
  const rechargeSeconds = v(A.shieldRecharge) / 1000;
  const passive = rechargeSeconds > 0 ? 2.5 * layers.shield.hp / rechargeSeconds : 0;
  const perHp = layer => layers[layer].hp > 0 ? layers[layer].ehp / layers[layer].hp : 0;
  const tank = {...layers, ehp:sum(Object.values(layers), l => l.ehp), hp:sum(Object.values(layers), l => l.hp), profile,
    repair:Object.fromEntries(Object.entries(repairs).map(([k, hps]) => [k, {hp:hps, ehp:hps * perHp(k)}])),
    passiveShield:{hp:passive, ehp:passive * perHp('shield')}};

  // Damage: turrets multiply their charge's damage; launchers fire their charge, scaled by the character's missile
  // multiplier; drones hit with their own damage. DPS is per cycle; volley is one cycle of everything at once. A
  // spooling weapon (entropic disintegrator) counts at full spool, as fitting tools show it by default.
  const weapons = [];
  for (const m of running) {
    const turret = has(m, TURRET), launcher = has(m, LAUNCHER), source = m.charge || (turret ? m : null);
    if (!(turret || launcher) || !source) continue;
    const spool = 1 + Math.max(0, f.value(m, A.spoolMax)), mult = (turret ? f.value(m, A.damageMultiplier) : f.value(f.char, A.missileMult)) * spool;
    const volley = Object.fromEntries(DAMAGE.map(d => [d, f.value(source, A[d]) * mult]));
    const cycle = f.value(m, A.rof) / 1000;
    weapons.push({kind:turret ? 'turret' : 'launcher', module:m, spool, volley, dps:cycle > 0 ? Object.fromEntries(DAMAGE.map(d => [d, volley[d] / cycle])) : null});
  }
  for (const {drone, n} of flying) {
    const volley = Object.fromEntries(Object.entries(damageOf(f, drone)).map(([d, x]) => [d, x * f.value(drone, A.damageMultiplier) * n]));
    const cycle = f.value(drone, A.rof) / 1000;
    weapons.push({kind:'drone', drone, n, volley, dps:cycle > 0 ? Object.fromEntries(DAMAGE.map(d => [d, volley[d] / cycle])) : null});
  }
  const byKind = kind => {
    const list = weapons.filter(w => w.kind === kind);
    const dps = list.reduce((a, w) => addDamage(a, w.dps || {}), {}), volley = list.reduce((a, w) => addDamage(a, w.volley), {});
    return {count:kind === 'drone' ? sum(list, w => w.n) : list.length, dps:total(dps), volley:total(volley), split:dps};
  };
  const turrets = byKind('turret'), missiles = byKind('launcher'), drones = byKind('drone');
  const dps = turrets.dps + missiles.dps + drones.dps, volley = turrets.volley + missiles.volley + drones.volley;
  const unspooled = key => sum(weapons, w => total(w[key] || {}) * (1 - 1 / (w.spool ?? 1)));
  const damage = {turrets, missiles, drones, dps, volley, split:addDamage(addDamage(turrets.split, missiles.split), drones.split),
    spool:{min:{dps:dps - unspooled('dps'), volley:volley - unspooled('volley')}, max:{dps, volley}}};

  const drains = running.map(m => { const {need, ms} = capCycle(f, m); return {need, duration:ms, module:m.key}; }).filter(d => d.need > 0 && d.duration > 0);
  // A capacitor booster: its charge's capacitorBonus each cycle, a clip of what fits in the module, then a reload.
  const injectors = running.filter(m => m.charge && isBooster(m) && f.value(m.charge, A.capacitorBonus) > 0).map(m => {
    const each = f.value(m.charge, A.volume);
    return {amount:f.value(m.charge, A.capacitorBonus), duration:capCycle(f, m).ms, clip:each > 0 ? Math.floor(f.value(m, A.chargeCapacity) / each + 1e-9) : 0, reload:BOOSTER_RELOAD, module:m.key};
  }).filter(j => j.clip > 0 && j.duration > 0);
  const cap = capacitor({capacity:v(A.capacity), recharge:v(A.rechargeRate), drains, injectors});

  const mass = v(A.mass), agility = v(A.agility);
  const navigation = {speed:v(A.maxVelocity), mass, agility, align:Math.log(4) * agility * mass / 1e6, sig:v(A.sig), warp:v(A.baseWarp) * v(A.warpMultiplier)};
  const sensor = SENSORS.map(([kind, attr]) => ({kind, strength:v(attr)})).reduce((a, b) => b.strength > a.strength ? b : a, {kind:null, strength:0});
  const charTargets = f.value(f.char, A.maxLocked);
  const targeting = {range:Math.min(v(A.maxTargetRange), v(A.rangeCap) > 0 ? v(A.rangeCap) : RANGE_CAP), scanRes:v(A.scanRes), maxTargets:charTargets > 0 ? Math.min(v(A.maxLocked), charTargets) : v(A.maxLocked), sensor};

  const modules = f.modules.map(m => {
    const {need, ms:dur} = capCycle(f, m);
    return {index:m.index, type:m.type.id, name:m.type.name, slot:m.slot, state:m.state, charge:m.charge ? {type:m.charge.type.id, name:m.charge.type.name} : null,
      cpu:f.value(m, A.cpu), power:f.value(m, A.power), capPerSecond:RANK[m.state] >= 2 && dur > 0 ? need / (dur / 1000) : 0,
      canActivate:canActivate(p, m.type.id), canOverload:canOverload(p, m.type.id)};
  });
  const problems = [];
  for (const [key, label] of [['cpu', 'CPU'], ['power', 'Powergrid'], ['calibration', 'Calibration']]) if (resources[key].used > resources[key].total + 1e-9) problems.push(`${label} over by ${round(resources[key].used - resources[key].total)}`);
  for (const key of ['high', 'mid', 'low', 'rig', 'sub', 'turret', 'launcher']) if (slots[key].used > slots[key].total) problems.push(`Too many ${key === 'sub' ? 'subsystem' : key} ${['turret', 'launcher'].includes(key) ? 'hardpoints' : 'slots'} used`);
  if (resources.droneBay.used > resources.droneBay.total + 1e-9) problems.push('Drone bay over capacity');

  return {ship:ship ? {type:ship.type.id, name:ship.type.name} : null, slots, resources, tank, damage, capacitor:cap, navigation, targeting, modules,
    drones:f.drones.map(d => ({type:d.type.id, name:d.type.name, qty:d.qty, active:d.active, flying:flying.find(x => x.drone === d)?.n ?? 0})),
    problems, missing:f.missing};
}

/** A fit's stats straight from a pack and a fit description (the shape dogma.simulate takes). */
export const fitStats = (p, fit, options) => stats(simulate(p, fit), options);

/** Turns parsed EFT (fit.parseEft) and a name→type-id map into the fit dogma.simulate takes; names it cannot place come back in `unknown`. */
export function fitFromEft(p, parsed, ids) {
  const id = name => ids[name] ?? ids[name?.toLowerCase?.()] ?? null, unknown = [];
  const known = name => { const t = id(name); if (t == null || !p.types.has(Number(t))) { unknown.push(name); return null; } return Number(t); };
  const ship = known(parsed.ship), modules = [], drones = [], cargo = [];
  for (const m of parsed.modules) {
    const type = known(m.name);
    if (type == null) continue;
    const t = p.types.get(type);
    if (t.category === 18) { drones.push({type, qty:1}); continue; }
    const slot = slotOf(p, type);
    if (!slot) { cargo.push({type, qty:1}); continue; }
    modules.push({type, slot, ...(m.offline ? {state:'offline'} : {}), ...(m.charge && known(m.charge) != null ? {charge:Number(id(m.charge))} : {})});
  }
  for (const s of [...parsed.drones, ...parsed.cargo]) {
    const type = known(s.name);
    if (type == null) continue;
    (p.types.get(type).category === 18 ? drones : cargo).push({type, qty:s.qty});
  }
  return {fit:{ship, modules, drones}, cargo, unknown:[...new Set(unknown)]};
}
