// Where to mine right now: ore spawn rules, ship yield, ore value and a score per system. Pure functions; the UI supplies data.
// Spawn rules follow EVE University's ore table (Oct 2026). Belt contents aren't in ESI, so this is what *can* spawn.
import {paths, secShown, secClass} from './route.js';

export const SKILL = {mining:3386, astrogeology:3410, miningFrigate:32918, miningBarge:17940, reprocessing:3385, reprocessingEfficiency:3389, simpleOre:60377, coherentOre:60378, iceHarvesting:16281, gasHarvesting:25544, iceProcessing:18025};
const FACTION = {
  amarr:[10000043, 10000052, 10000020, 10000065, 10000054, 10000036, 10000038, 10000049, 10000001],
  caldari:[10000002, 10000016, 10000033, 10000069],
  gallente:[10000032, 10000064, 10000037, 10000068, 10000048, 10000044, 10000067],
  minmatar:[10000030, 10000042, 10000028]
};
// shortcut: a region missing from this table gets only the ores every high-sec belt has.
export const faction = region => Object.keys(FACTION).find(f => FACTION[f].includes(region)) || null;
const LOW = {amarr:['Pyroxeres', 'Kernite', 'Jaspet'], caldari:['Kernite', 'Pyroxeres'], gallente:['Omber', 'Jaspet'], minmatar:['Kernite', 'Omber']};
const DEEP_LOW = {amarr:'Hemorphite', caldari:'Hedbergite', gallente:'Hemorphite', minmatar:'Hedbergite'};
export function oresAt(sec, region) {
  const s = secShown(sec), f = faction(region);
  if (s >= 0.5) {
    const out = ['Veldspar', 'Scordite'];
    if (s <= 0.9 && (f === 'amarr' || f === 'caldari')) out.push('Pyroxeres');
    if (s <= 0.9 && (f === 'gallente' || f === 'minmatar' || (f === 'caldari' && s <= 0.7))) out.push('Plagioclase');
    return out;
  }
  if (s > 0 && f) return [...LOW[f], ...(s <= 0.2 ? [DEEP_LOW[f]] : [])];
  return [];
}

// Typical T1 fits: two Miner I/II on frigates, two Strip Miner I on barges. Ore hold in m³.
// shortcut: hull bonuses from EVE University's barge page; verify against your mining ledger.
export const SHIPS = {
  32880:{name:'Venture', hold:5000, skill:SKILL.miningFrigate, frigate:true},
  17480:{name:'Procurer', hold:16000, skill:SKILL.miningBarge, bonus:l => 1 + 0.02 * l},
  17478:{name:'Retriever', hold:22000, skill:SKILL.miningBarge, bonus:l => 1.10 * (1 + 0.03 * l), holdBonus:l => 1 + 0.05 * l},
  17476:{name:'Covetor', hold:9000, skill:SKILL.miningBarge, bonus:l => (1 + 0.03 * l) / 0.75}
};
export const canFly = (shipId, level) => (level(SHIPS[shipId].skill) || 0) >= 1;
// Ore mined per second (m³) for a ship and a pilot's skill levels.
export function yieldRate(shipId, level) {
  const ship = SHIPS[shipId], hull = level(ship.skill) || 0;
  const skills = (1 + 0.05 * (level(SKILL.mining) || 0)) * (1 + 0.05 * (level(SKILL.astrogeology) || 0));
  if (ship.frigate) {
    const laser = (level(SKILL.mining) || 0) >= 4 ? 15 : 10; // Miner II needs Mining IV; both cycle every 15 s
    return 2 * laser / 15 * 2 * (1 + 0.05 * hull) * skills; // Venture role bonus doubles yield
  }
  return 2 * 150 / 45 * ship.bonus(hull) * skills;
}
export const holdOf = (shipId, level) => SHIPS[shipId].hold * (SHIPS[shipId].holdBonus?.(level(SHIPS[shipId].skill) || 0) || 1);
// Ice and gas: what each ship harvests and where each can appear. Neither is in ESI or the static data by system: ice
// fields are cosmic anomalies in some systems only, gas clouds are signatures to probe down. So a region is the place.
// shortcut: module and hull figures from EVE University's ice, gas and barge pages (Dec 2026); verify against your ledger.
// Faction ice is mined in its own empire's high- and low-sec, Glare Crust at 0.4 and below, Dark Glitter at 0.1 and below.
const ICE = {'Clear Icicle':'amarr', 'White Glaze':'caldari', 'Blue Ice':'gallente', 'Glacial Mass':'minmatar'};
export function iceAt(sec, region) {
  const s = secShown(sec), f = faction(region);
  if (s <= 0) return [];
  return [...Object.keys(ICE).filter(n => f && ICE[n] === f), ...(s <= 0.4 ? ['Glare Crust'] : []), ...(s <= 0.1 ? ['Dark Glitter'] : [])];
}
// Mykoserocin flavours by region (EVE University's gas page; the list is not exhaustive), and the one low-sec region
// each Cytoserocin flavour is listed in. Gas sites are only in known space outside wormholes.
const MYKO = {
  Lime:['Aridia', 'Curse', 'Derelik', 'Kador', 'Khanid', 'Kor-Azor', 'Omist', 'Solitude', 'Wicked Creek'],
  Malachite:['Aridia', 'Insmother', 'Kor-Azor', 'Curse', 'Omist', 'Solitude', 'Tash-Murkon', 'Khanid', 'Scalding Pass'],
  Amber:['Black Rise', 'Lonetrek', 'Outer Passage', 'Sinq Laison', 'The Citadel', 'The Forge', 'The Spire', 'Everyshore', 'Vale of the Silent'],
  Golden:['Black Rise', 'Etherium Reach', 'Everyshore', 'Lonetrek', 'Outer Passage', 'Perrigen Falls', 'Sinq Laison', 'The Citadel', 'The Spire', 'Malpais'],
  Celadon:['Domain', 'Genesis', 'Placid', 'Solitude', 'Fountain', 'Essence', 'Pure Blind'],
  Viridian:['Essence', 'Fountain', 'Placid', 'Tenal', 'Venal', 'Domain', 'Genesis', 'Pure Blind'],
  Azure:['Curse', 'Derelik', 'Devoid', 'The Bleak Lands', 'Heimatar', 'Molden Heath', 'Insmother', 'Metropolis', 'Tenerifis'],
  Vermillion:['Curse', 'Derelik', 'Devoid', 'The Bleak Lands', 'Great Wildlands', 'Detorid', 'Heimatar', 'Insmother', 'Metropolis', 'Omist', 'Tenerifis', 'Immensea']
};
const CYTO = {Lime:'Derelik', Malachite:'Aridia', Amber:'The Forge', Golden:'Lonetrek', Celadon:'Solitude', Viridian:'Placid', Azure:'Molden Heath', Vermillion:'Heimatar'};
export function gasAt(sec, regionName) {
  const s = secShown(sec);
  if (s <= 0) return [];
  return [...Object.keys(MYKO).filter(f => MYKO[f].includes(regionName)).map(f => `${f} Mykoserocin`),
    ...(s < 0.5 ? Object.keys(CYTO).filter(f => CYTO[f] === regionName).map(f => `${f} Cytoserocin`) : [])];
}
// Wormhole gas sites: each holds two Fullerites, the first the smaller cloud. Perimeter sites spawn in C1 to C4, Frontier
// in C3 to C6, Core in C5, C6 and shattered systems. Sleepers arrive some 15 to 20 minutes after the first ship lands.
// ESI lists neither signatures nor what a site holds, so the pilot names the site they scanned.
// shortcut: units from each site's EVE University page (Dec 2026), which warns they may have changed since; an estimate.
export const WH_GAS_SITES = [
  {n:'Barren Perimeter Reservoir', band:'Perimeter', classes:'C1 to C4', gas:[['Fullerite-C60', 6000], ['Fullerite-C50', 12000]]},
  {n:'Token Perimeter Reservoir', band:'Perimeter', classes:'C1 to C4', gas:[['Fullerite-C70', 6000], ['Fullerite-C60', 12000]]},
  {n:'Minor Perimeter Reservoir', band:'Perimeter', classes:'C1 to C4', gas:[['Fullerite-C72', 6000], ['Fullerite-C70', 12000]]},
  {n:'Ordinary Perimeter Reservoir', band:'Perimeter', classes:'C1 to C4', gas:[['Fullerite-C84', 6000], ['Fullerite-C72', 12000]]},
  {n:'Sizable Perimeter Reservoir', band:'Perimeter', classes:'C1 to C4', gas:[['Fullerite-C50', 6000], ['Fullerite-C84', 12000]]},
  {n:'Bountiful Frontier Reservoir', band:'Frontier', classes:'C3 to C6', gas:[['Fullerite-C32', 4000], ['Fullerite-C28', 20000]]},
  {n:'Vast Frontier Reservoir', band:'Frontier', classes:'C3 to C6', gas:[['Fullerite-C28', 4000], ['Fullerite-C32', 20000]]},
  {n:'Instrumental Core Reservoir', band:'Core', classes:'C5, C6 and shattered', gas:[['Fullerite-C540', 2000], ['Fullerite-C320', 24000]]},
  {n:'Vital Core Reservoir', band:'Core', classes:'C5, C6 and shattered', gas:[['Fullerite-C320', 2000], ['Fullerite-C540', 24000]]},
];
export const SLEEPER_SECONDS = 15 * 60;
// Wormhole systems (Thera included) are J-space: ids 31000000 to 31999999. The map holds none of them.
export const isWormhole = id => Number.isSafeInteger(id) && id >= 31000000 && id <= 31999999;

// Unit volume of each Fullerite (EVE University; ESI's own volume, when the pipeline gives one, wins).
export const FULLERITE_M3 = {'Fullerite-C28':2, 'Fullerite-C32':5, 'Fullerite-C50':1, 'Fullerite-C60':1, 'Fullerite-C70':1, 'Fullerite-C72':2, 'Fullerite-C84':2, 'Fullerite-C320':5, 'Fullerite-C540':10};
// Each wormhole gas site at a harvesting rate (m³/s) and hold (m³): the cloud to pull first (most ISK per m³), what is in
// the hold when the Sleepers arrive, how long the whole site takes and how many holds it fills. values: name → oreValue();
// volumes: name → m³ per unit. Best ISK before the Sleepers first (then the richer site); ISK per hour is while harvesting, before the Sleepers.
export function wormholeGas({values, rate, hold, volumes = new Map(), sleepers = SLEEPER_SECONDS, sites = WH_GAS_SITES}) {
  if (!(rate > 0) || !(hold > 0)) return [];
  return sites.map(site => {
    const clouds = site.gas.map(([n, units]) => {
      const v = values.get(n), vol = volumes.get(n) || FULLERITE_M3[n], perM3 = v?.perM3 > 0 ? v.perM3 : 0;
      return {n, units, m3:units * vol, perM3, perUnit:perM3 * vol, how:v?.how ?? null, at:v?.at ?? null, isk:units * vol * perM3};
    }).sort((a, b) => b.perM3 - a.perM3 || a.m3 - b.m3);
    const m3 = clouds.reduce((t, c) => t + c.m3, 0);
    let room = Math.min(rate * sleepers, hold, m3), isk = 0;
    const take = room, load = [];
    for (const c of clouds) { const part = Math.min(room, c.m3); if (part > 0) load.push([c.n, part]); isk += part * c.perM3; room -= part; }
    const seconds = take / rate;
    return {n:site.n, band:site.band, classes:site.classes, clouds, m3, isk:clouds.reduce((t, c) => t + c.isk, 0), priced:clouds.some(c => c.perM3 > 0),
      before:{m3:take, isk, seconds, load}, iskHour:seconds ? isk / seconds * 3600 : 0, clearSeconds:m3 / rate, holds:Math.ceil(m3 / hold),
      sitesPerHold:Math.max(1, Math.floor(hold / take))};
  }).sort((a, b) => b.before.isk - a.before.isk || b.isk - a.isk || a.n.localeCompare(b.n));
}

// Where to sell wormhole gas: Thera's market against Jita's. thera is a market.js book of Thera alone (meta.thera), book the
// scanned hubs'; Jita counts every station in the Jita system. Per gas, each market's buy orders after sales tax, richest
// first (the pipeline keeps orders within 2% of a station's best price together, a few stations per region).
export const JITA = 30000142;
export function gasBids(gases, {thera, book, salesTax = 0.075}) {
  const side = orders => {
    const list = (orders || []).map(o => ({perUnit:o.price * (1 - salesTax), units:o.volume, at:o.loc}));
    return list.length ? {perUnit:list[0].perUnit, units:list.reduce((t, o) => t + o.units, 0), at:list[0].at, orders:list} : null;
  };
  const inJita = id => book?.items.get(id)?.buys.filter(b => book.stations.get(b.loc)?.system === JITA);
  return gases.map(o => ({n:o.n, vol:o.vol, thera:side(thera?.items.get(o.ore)?.buys), jita:side(inJita(o.ore)),
    // Compressed gas: one compressed unit per unit, at a tenth of the volume (EVE University, Compression).
    theraComp:o.comp ? side(thera?.items.get(o.comp)?.buys) : null, jitaComp:o.comp ? side(inJita(o.comp)) : null}));
}
// A load ([[gas, m³]…]) sold into each market's buy orders, richest first. short: the orders take fewer units than the
// load holds (the rest sells lower or waits); missing: gases in the load that market has no buyer for. compressed: the
// same units sold compressed (theraComp and jitaComp).
export function sellLoad(load, bids, {compressed = false} = {}) {
  const byName = new Map(bids.map(b => [b.n, b])), side = key => {
    let isk = 0, short = false;
    const missing = [];
    for (const [n, m3] of load) {
      const b = byName.get(n), o = b?.[compressed ? `${key}Comp` : key];
      if (!o || !(b.vol > 0)) { missing.push(n); continue; }
      let left = m3 / b.vol;
      for (const order of o.orders) { const part = Math.min(left, order.units); isk += part * order.perUnit; left -= part; if (left <= 0) break; }
      if (left > 1e-9) short = true;
    }
    return {isk, short, priced:missing.length < load.length, missing};
  };
  return {thera:side('thera'), jita:side('jita')};
}
// The Thera connection that opens nearest to Jita (EVE-Scout signatures): the haul from Thera to Jita. jumps is the
// shortest route and lowsec whether it crosses low-sec; safeJumps the high-sec-only route, null when there is none.
export function theraToJita(g, signatures) {
  if (!Array.isArray(signatures) || !g.systems.has(JITA)) return null;
  const route = paths(g, JITA, {safe:false}), safe = paths(g, JITA, {safe:true}), out = [];
  for (const s of signatures) {
    if (s?.signature_type !== 'wormhole' || s.out_system_name !== 'Thera' || !g.systems.has(s.in_system_id)) continue;
    const list = route.path(s.in_system_id);
    if (!list) continue;
    const hs0 = secClass(g.systems.get(s.in_system_id).sec) === 'hi' ? safe.path(s.in_system_id) : null;
    const hs = hs0 && hs0.every(id => secClass(g.systems.get(id).sec) === 'hi') ? hs0 : null;
    out.push({system:g.systems.get(s.in_system_id), jumps:list.length - 1, safeJumps:hs ? hs.length - 1 : null, size:s.max_ship_size ?? null, hours:s.remaining_hours ?? null,
      lowsec:list.some(id => secClass(g.systems.get(id).sec) !== 'hi')});
  }
  return out.sort((a, b) => a.jumps - b.jumps)[0] || null;
}

// Harvest cycle time on each hull, as a share of the module's: Procurer -2%/level, Retriever -2%/level and -12.5% role,
// Covetor -3%/level and -30% role (Mining Barge); the Venture's Mining Frigate -5%/level is for gas scoops only.
const HARVEST = {17480:l => 1 - 0.02 * l, 17478:l => (1 - 0.02 * l) * 0.875, 17476:l => (1 - 0.03 * l) * 0.70};
// m³ harvested per second. Ice: two Ice Harvester I on a barge, one 1,000 m³ block per 240 s cycle, -5% per Ice
// Harvesting level; no frigate fits one. Gas: one Gas Cloud Scoop (Venture, 10 m³ per 30 s, doubled by its role bonus)
// or Gas Cloud Harvester I (barge, 100 m³ per 200 s) per Gas Cloud Harvesting level, two at most.
export function harvestRate(shipId, level, kind) {
  const ship = SHIPS[shipId], hull = level(ship.skill) || 0;
  if (kind === 'ice') {
    const skill = level(SKILL.iceHarvesting) || 0;
    return ship.frigate || !skill ? 0 : 2 * 1000 / (240 * (1 - 0.05 * skill) * HARVEST[shipId](hull));
  }
  const count = Math.min(2, level(SKILL.gasHarvesting) || 0);
  if (!count) return 0;
  return ship.frigate ? count * 10 * 2 / (30 * (1 - 0.05 * hull)) : count * 100 / (200 * HARVEST[shipId](hull));
}
// Where to harvest each ice or gas within reach: the nearest system in a region where it can appear, best ISK per hour
// first (one value per resource, as a site's ores are). As in sites(), ISK per hour is at the field, and travel over a
// session only lowers the score that ranks them.
export function fields(g, from, {kind, values, rate, hold, maxJumps = 10, lowsec = false, session = 7200}) {
  if (!rate) return [];
  const route = paths(g, from, {safe:!lowsec}), near = new Map();
  for (const system of g.systems.values()) {
    const cls = secClass(system.sec);
    if (cls === 'null' || (!lowsec && cls !== 'hi')) continue;
    const list = route.path(system.id);
    if (!list || list.length - 1 > maxJumps) continue;
    if (!lowsec && list.some(id => secClass(g.systems.get(id).sec) !== 'hi')) continue;
    const here = kind === 'ice' ? iceAt(system.sec, system.region) : gasAt(system.sec, g.regions[system.region]);
    for (const n of here) {
      const was = near.get(n);
      if (!was || list.length - 1 < was.jumps) near.set(n, {system, jumps:list.length - 1, lowsec:list.slice(1).some(id => secClass(g.systems.get(id).sec) !== 'hi') || cls !== 'hi'});
    }
  }
  const fill = hold / rate, efficiency = fill / (fill + DOCK_SECONDS);
  return [...near].map(([n, at]) => ({...at, region:g.regions[at.system.region] || null, value:values.get(n)})).filter(f => f.value?.perM3 > 0)
    .map(f => { const iskHour = rate * 3600 * efficiency * f.value.perM3; return {...f, iskHour, score:iskHour * Math.max(0, session - f.jumps * 60) / session}; })
    .sort((a, b) => b.score - a.score || a.jumps - b.jumps);
}

// Ice or gas for one pilot: their chosen ship if it harvests that kind, else the best ship they fly that does, and the
// fields in reach for it. A pilot whose skills are private is taken to have level I of the harvesting skills and of
// Mining Frigate and Mining Barge, so a barge for ice. Returns {ship, rate, hold, needs, list}; ship is null and needs
// names what to train when no ship of theirs harvests it.
function harvestNeeds(kind, level) {
  const missing = kind === 'ice' ? [[SKILL.iceHarvesting, 'Ice Harvesting I'], [SKILL.miningBarge, 'Mining Barge I']].filter(([id]) => !level(id)).map(([, n]) => n)
    : !level(SKILL.gasHarvesting) ? ['Gas Cloud Harvesting I'] : ['Mining Frigate I or Mining Barge I'];
  return missing.join(' and ');
}
export function harvestPlan(g, from, {kind, values, level, known = true, ship: chosen = null, maxJumps, lowsec}) {
  const assumed = id => known ? level(id) || 0 : Math.max(level(id) || 0, [SKILL.iceHarvesting, SKILL.gasHarvesting, SKILL.miningBarge, SKILL.miningFrigate].includes(id) ? 1 : 0);
  const ids = Object.keys(SHIPS).map(Number).filter(id => canFly(id, assumed) && harvestRate(id, assumed, kind) > 0);
  const ship = ids.includes(chosen) ? chosen : ids.sort((a, b) => harvestRate(b, assumed, kind) - harvestRate(a, assumed, kind))[0];
  if (!ship) return {ship:null, rate:0, hold:0, needs:harvestNeeds(kind, assumed), list:[]};
  const rate = harvestRate(ship, assumed, kind), hold = holdOf(ship, assumed);
  return {ship, rate, hold, needs:null, list:from && g.systems.has(from) ? fields(g, from, {kind, values, rate, hold, maxJumps, lowsec}) : []};
}

// NPC station reprocessing: 50% base, raised by Reprocessing, Reprocessing Efficiency and the ore's (or ice's) processing skill.
const SIMPLE = new Set(['Veldspar', 'Scordite', 'Pyroxeres', 'Plagioclase']);
export function refineYield(ore, level) {
  const special = SIMPLE.has(ore) ? SKILL.simpleOre : ICE[ore] || ore === 'Glare Crust' || ore === 'Dark Glitter' ? SKILL.iceProcessing : SKILL.coherentOre;
  return 0.5 * (1 + 0.03 * (level(SKILL.reprocessing) || 0)) * (1 + 0.02 * (level(SKILL.reprocessingEfficiency) || 0)) * (1 + 0.02 * (level(special) || 0));
}
// ISK per m³ of an ore: the best of selling it raw, compressed, or reprocessed into minerals, all into hub buy orders.
export function oreValue(ore, book, {salesTax = 0.075, level = () => 0} = {}) {
  const bid = type => book.items.get(type)?.buys[0];
  const net = order => order ? order.price * (1 - salesTax) : 0;
  const raw = net(bid(ore.ore)), compressed = net(bid(ore.comp));
  const share = refineYield(ore.n, level);
  const refined = ore.m.reduce((t, [mineral, qty]) => t + Math.floor(qty * share) * net(bid(mineral)), 0) / ore.portion;
  const options = [['raw', raw, bid(ore.ore)], ['compressed', compressed, bid(ore.comp)], ['reprocessed', refined, null]];
  const [how, perUnit, order] = options.reduce((a, b) => b[1] > a[1] ? b : a);
  return {n:ore.n, how, perUnit, perM3:perUnit / ore.vol, at:order?.loc, raw, compressed, refined};
}

// Score systems within reach: ISK per hour at the site, discounted for recent kills, crowds and travel.
const DOCK_SECONDS = 240; // warp to a station, unload, warp back
export function sites(g, from, {values, rate, hold, activity = {}, maxJumps = 10, lowsec = false, session = 7200, limit = 8}) {
  const route = paths(g, from, {safe:!lowsec}), out = [];
  const fill = hold / rate, efficiency = fill / (fill + DOCK_SECONDS);
  for (const system of g.systems.values()) {
    if (!system.belts || (!lowsec && secClass(system.sec) !== 'hi') || secClass(system.sec) === 'null') continue;
    const list = route.path(system.id);
    if (!list || list.length - 1 > maxJumps) continue;
    if (!lowsec && list.some(id => secClass(g.systems.get(id).sec) !== 'hi')) continue;
    const ores = oresAt(system.sec, system.region).map(n => values.get(n)).filter(v => v?.perM3 > 0).sort((a, b) => b.perM3 - a.perM3);
    if (!ores.length) continue;
    const iskHour = rate * 3600 * efficiency * ores[0].perM3;
    const [kills = 0, , jumps = 0] = activity[system.id] || [];
    const travel = (list.length - 1) * 60;
    const risk = 1 / (1 + kills) * (secClass(system.sec) === 'hi' ? 1 : 0.6);
    const crowd = jumps > 1000 ? 0.7 : jumps > 300 ? 0.85 : 1;
    const score = iskHour * risk * crowd * Math.max(0, session - travel) / session;
    out.push({system, jumps:list.length - 1, ores, iskHour, kills, traffic:jumps, risk, crowd, score, lowsec:list.slice(1).some(id => secClass(g.systems.get(id).sec) !== 'hi')});
  }
  return out.sort((a, b) => b.score - a.score).slice(0, limit);
}

// The mining ledger (last 30 days) summed per system and valued at today's prices.
export function ledger(rows, ores, values, names = id => `System ${id}`) {
  const grade = new Map(ores.flatMap(o => Object.entries(o.grades).map(([id, bonus]) => [Number(id), {ore:o, bonus}])));
  const bySystem = new Map(); let units = 0, m3 = 0, isk = 0;
  for (const row of rows || []) {
    const g = grade.get(row.type_id); if (!g) continue;
    const value = row.quantity * (values.get(g.ore.n)?.perUnit || 0) * (1 + g.bonus), vol = row.quantity * g.ore.vol;
    units += row.quantity; m3 += vol; isk += value;
    const s = bySystem.get(row.solar_system_id) || {id:row.solar_system_id, name:names(row.solar_system_id), m3:0, isk:0, days:new Set()};
    s.m3 += vol; s.isk += value; s.days.add(row.date); bySystem.set(row.solar_system_id, s);
  }
  return {units, m3, isk, days:new Set((rows || []).map(r => r.date)).size, systems:[...bySystem.values()].map(s => ({...s, days:s.days.size})).sort((a, b) => b.isk - a.isk)};
}
