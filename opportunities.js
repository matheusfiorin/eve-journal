// The five live picks near a pilot (mining, industry, exploration, hauling, trade) from the market snapshot and the pure
// planners. No browser state: the Bridge, the Crew map and the Android app (through its QuickJS bundle) all call this, so
// their numbers match by construction.
import {levelOf, format, plural} from './model.js';
import {fees, hauls, stationTrades} from './market.js';
import {skillLevels, isAlpha, evaluate, rank} from './industry.js';
import {SHIPS, yieldRate, holdOf, canFly, oreValue, sites} from './mining.js';
import {rankSystems} from './exploration.js';
import {leg} from './route.js';

// The labels are UI copy shown as is, in the words the website and the app share (model.js format and plural).
const isk = v => format(v, 'isk');
// One pick failing (a gap in the snapshot) must not hide the other four.
const safely = fn => { try { return fn() || null; } catch { return null; } };

/**
 * graph: route.js graph(); meta: the snapshot's meta.data; book: market.js book(); adjusted: Map type → adjusted price;
 * costIndices: Map system → {activity: index}; pilot: {skills (ESI skills), wallet, location (system id), ship (type id)};
 * name(typeId) for types the snapshot does not name; route(from, to) defaults to safe gate routes over `graph` (the
 * browser passes its own so the route cache is shared). Returns {} without a graph, snapshot or pilot, so callers test
 * `.from`, not the object.
 */
export function opportunities({graph:g, meta, book, adjusted, costIndices, pilot, name = String, route} = {}) {
  if (!g || !meta || !book || !pilot) return {};
  const cache = new Map(), path = route || ((a, b) => leg(g, a, b, cache));
  const skills = pilot.skills, wallet = Number.isFinite(pilot.wallet) ? pilot.wallet : undefined;
  const level = id => levelOf(skills, id), f = fees(skills, meta.skills);
  const from = g.systems.has(pilot.location) ? pilot.location : 30000142, start = g.systems.get(from)?.name || 'Jita';
  const budget = wallet ?? Infinity, sysOf = loc => book.stations.get(loc)?.system, item = id => meta.types?.[id]?.n || name(id);
  return {from, start,
    mining:safely(() => {
      const now = pilot.ship;
      const ship = SHIPS[now] ? now : Object.keys(SHIPS).map(Number).filter(id => canFly(id, level)).sort((a, b) => yieldRate(b, level) - yieldRate(a, level))[0] || 32880;
      const values = new Map((meta.ores || []).map(o => [o.n, oreValue(o, book, {salesTax:f.salesTax, level})]));
      const best = sites(g, from, {values, rate:yieldRate(ship, level), hold:holdOf(ship, level), activity:meta.activity || {}, limit:1})[0];
      return best && {iskHour:best.iskHour, ship:SHIPS[ship].name, flyable:canFly(ship, level), system:best.system.name, jumps:best.jumps, kills:best.kills, ore:best.ores[0].n,
        label:`${isk(best.iskHour)}/h at ${best.system.name}${best.jumps ? `, ${plural(best.jumps, 'jump')}` : ''}`, plan:`${best.ores[0].n} at ${best.system.name}`};
    }),
    industry:safely(() => {
      const levels = skillLevels(skills, meta.skills || {}), idx = costIndices?.get(from) || {}, skillOf = skills?.skills ? level : undefined;
      const list = (meta.starters || []).map(s => evaluate(s, {book, adjusted, fees:f, index:idx.manufacturing || 0, researchIndex:idx.researching_material_efficiency || 0, levels, alpha:isAlpha(skills), skillOf, budget:wallet}));
      const best = rank(list, wallet).find(r => r.affordable && !r.flags.includes('skills'));
      return best && {profitDay:best.profitDay, payback:best.payback, invest:best.invest, name:best.n, label:`+${isk(best.profitDay)}/day from ${best.n}`, plan:`a ${best.n} run`};
    }),
    exploration:safely(() => {
      const risk = meta.risk?.s || {}, act = meta.activity || {};
      const list = rankSystems(g, from, {traffic:meta.traffic?.s || {}, kills:Object.fromEntries(Object.entries(risk).map(([id, v]) => [id, v[0]])),
        hour:{jumps:Object.fromEntries(Object.entries(act).map(([id, a]) => [id, a[2]])), kills:Object.fromEntries(Object.entries(act).map(([id, a]) => [id, a[0]]))}, limit:10}).filter(r => r.system.id !== from);
      const quiet = list.filter(r => !r.kills).length, best = list[0];
      return best && {quiet, best:best.system.name, jumps:best.jumps, label:`${plural(quiet, 'quiet system')} within 10 jumps of ${start}`, plan:`a quiet loop from ${start}`};
    }),
    hauling:safely(() => {
      const list = hauls(book, {salesTax:f.salesTax, cargo:5000, volumeOf:id => meta.types?.[id]?.v, budget, limit:20}).map(h => {
        const a = path(from, sysOf(h.from.loc)), b = path(sysOf(h.from.loc), sysOf(h.to.loc));
        return a && b ? {...h, jumps:a.jumps + b.jumps, perJump:h.profit / Math.max(1, a.jumps + b.jumps), to:g.systems.get(sysOf(h.to.loc))?.name} : null;
      }).filter(Boolean).sort((a, b) => b.perJump - a.perJump);
      const best = list[0];
      return best && {perJump:best.perJump, profit:best.profit, label:`${isk(best.profit)} hauling ${item(best.type)} to ${best.to}`, plan:`${item(best.type)} to ${best.to}`};
    }),
    trade:safely(() => {
      const best = stationTrades(book, {...f, budget, limit:10}).filter(t => path(from, sysOf(t.loc))?.jumps <= 10).sort((a, b) => b.daily - a.daily)[0];
      return best && {daily:best.daily, label:`${(best.margin * 100).toFixed(1)}% spread on ${item(best.type)}, ~${isk(best.daily)}/day`, plan:`${item(best.type)} spreads`};
    })};
}
