// The Star map's overlay data: each system's value for an overlay, its words, the legend's facts and the List view's
// rows. Pure (no DOM, no fetches): the web's Star map and the Android app's map (through the planner bridge) share it,
// so both show the same numbers. Live feeds come in the shape map.js liveFrom() builds.
import {systemRisk} from './hauling.js';

// Danger: the chance a T1 industrial carrying 100M ISK dies passing through, from the kill history, traffic and the
// live zKillboard gate camps (hauling.js prices Haul plan routes the same way).
export const DANGER = {value:1e8, hull:'t1'};
export const EMPTY_LIVE = {kills:{}, jumps:{}, sov:{}, fw:{}, incursions:new Map(), failed:[]};
// Ships passing through in an hour: the activity feed when there is one, else a day's traffic spread evenly.
export const passing = (meta, id) => meta.activity?.[id]?.[2] ?? (meta.traffic?.s?.[id] || 0) / 24;
export const sovOwner = (live, id) => { const s = live.sov[id]; return s ? s.alliance_id || s.faction_id : null; };
const fwShare = f => f.victory_points / (f.victory_points_threshold || 1);

// Every system's value for one overlay ({id: number | undefined}). `camps` is the merged campIntel of the regions
// whose live kills are known (id → intel), used by the danger overlay only.
export function overlayValues(g, overlay, {live = EMPTY_LIVE, meta = {}, costIndices = null, camps = new Map(), now} = {}) {
  const out = {};
  if (overlay === 'danger') {
    const history = meta.risk?.s || {};
    for (const sys of g.systems.values()) out[sys.id] = systemRisk(sys, {history, traffic:{[sys.id]:passing(meta, sys.id)}, live:camps, ...DANGER, ...(now ? {now} : {})}).p;
    return out;
  }
  const L = live, get = {
    shipKills:id => L.kills[id]?.ship_kills, podKills:id => L.kills[id]?.pod_kills, npcKills:id => L.kills[id]?.npc_kills, jumps:id => L.jumps[id],
    kills24:id => meta.risk?.s?.[id]?.[0], kills7:id => meta.risk?.s?.[id]?.[1], jumps24:id => meta.traffic?.s?.[id], belts:(id, sys) => sys.belts,
    sov:id => L.sov[id] ? 1 : 0, fw:id => L.fw[id] ? (L.fw[id].contested === 'uncontested' ? 0.3 : 0.6 + 0.4 * fwShare(L.fw[id])) : 0,
    incursion:id => L.incursions.has(id) ? 1 : 0, industry:id => costIndices?.get(id)?.manufacturing, stations:() => 0
  }[overlay] || (() => undefined);
  for (const sys of g.systems.values()) out[sys.id] = get(sys.id, sys);
  if (overlay === 'stations') for (const st of g.stations.values()) out[st.system] = (out[st.system] || 0) + 1;
  return out;
}

export const pct = p => `${p < 0.001 ? '<0.1' : (p * 100).toFixed(p < 0.1 ? 1 : 0)}%`;
// A value in words, as the tooltip, the legend and screen readers say it. `name` turns an alliance or faction id into
// its name; `camps` is the same merged gate-camp intel overlayValues() took.
export function valueText(overlay, id, v, {live = EMPTY_LIVE, name = x => String(x), camps = new Map()} = {}) {
  const L = live;
  if (overlay === 'sov') return sovOwner(L, id) ? name(sovOwner(L, id)) : '';
  if (overlay === 'fw') { const f = L.fw[id]; return f ? `${name(f.occupier_faction_id)} · ${f.contested === 'uncontested' ? 'uncontested' : `${f.contested} ${Math.round(100 * fwShare(f))}%`}` : ''; }
  if (overlay === 'incursion') return L.incursions.get(id)?.state || '';
  if (overlay === 'industry') return Number.isFinite(v) ? `${(v * 100).toFixed(2)}%` : '';
  if (overlay === 'kills24' || overlay === 'kills7' || overlay === 'jumps24') return Number.isFinite(v) ? `~${Math.round(v).toLocaleString()}` : '';
  if (overlay === 'danger') return Number.isFinite(v) ? `${pct(v)} per pass${camps.get(id)?.gateKills ? ' · live gate camp' : ''}` : '';
  return Number.isFinite(v) ? v.toLocaleString() : '';
}

// Which feed an overlay needs is down: 'risk', 'traffic', 'industry' or a live feed's key, else ''.
export function feedDown(feed, {live = EMPTY_LIVE, meta = {}, costIndices = null} = {}) {
  if (!feed) return '';
  if (feed === 'risk') return meta.risk?.s ? '' : 'risk';
  if (feed === 'industry') return costIndices ? '' : 'industry';
  if (feed === 'traffic') return meta.traffic?.s ? '' : 'traffic';
  return live.failed?.includes(feed) ? feed : '';
}

// What the legend says about the systems in view (`scope`, a list of ids): the highest value, the biggest sovereignty
// owners (top 4, [owner id, systems]) and how many there are, whether nothing in view has a value, and gate camps.
export function legendFacts(overlay, scope, values, {live = EMPTY_LIVE, camps = new Map()} = {}) {
  const max = Math.max(0, ...scope.map(id => values[id]).filter(Number.isFinite));
  const owners = new Map();
  if (overlay === 'sov') for (const id of scope) { const o = sovOwner(live, id); if (o) owners.set(o, (owners.get(o) || 0) + 1); }
  return {max, owners:[...owners].sort((a, b) => b[1] - a[1]).slice(0, 4), ownerCount:owners.size,
    empty:overlay !== 'security' && !scope.some(id => values[id] > 0), campCount:scope.filter(id => camps.get(id)?.gateKills).length};
}

// The List view: one row per system of a region, every column the table can sort by.
export const SERVICES = [[1, 'Factory'], [2, 'Lab'], [4, 'Market']];
export function listRows(g, region, {live = EMPTY_LIVE, meta = {}, costIndices = null} = {}) {
  const L = live, stations = new Map();
  for (const st of g.stations.values()) { if (!stations.has(st.system)) stations.set(st.system, []); stations.get(st.system).push(st); }
  return [...g.systems.values()].filter(s => s.region === region).map(s => {
    const st = stations.get(s.id) || [], fw = L.fw[s.id], inc = L.incursions.get(s.id);
    return {id:s.id, name:s.name, sec:s.sec, shipKills:L.kills[s.id]?.ship_kills ?? 0, kills24:meta.risk?.s?.[s.id]?.[0], kills7:meta.risk?.s?.[s.id]?.[1], jumps:L.jumps[s.id] ?? 0, belts:s.belts || 0, stations:st.length,
      services:SERVICES.filter(([bit]) => st.some(x => x.flags & bit)).map(([, l]) => l).join(', '), industry:costIndices?.get(s.id)?.manufacturing,
      special:[inc ? `Incursion (${inc.state})` : '', fw ? `FW ${fw.contested === 'uncontested' ? 'uncontested' : `${Math.round(100 * fwShare(fw))}%`}` : ''].filter(Boolean).join(' · ')};
  });
}
