// The Star map for the Android app: the web's map data (map.js, mapoverlay.js, ui/mapstate.js) without the drawing.
// The app draws in Kotlin; everything it draws comes from here, so the numbers match the website. Live ESI feeds and
// cost indices are loaded once per refresh (map.live, map.costIndices) and kept in the engine with the gate map.
import {regionLayout, inRange, JUMP_SHIPS, strengths, liveFrom, frame, lightYears, ownerColor} from '../../../map.js';
import {overlayValues, valueText, feedDown, legendFacts, listRows, sovOwner} from '../../../mapoverlay.js';
import {routeInRegion, sortRows, addLayer, removeLayer, OVERLAY_IDS} from '../../../ui/mapstate.js';
import {OVERLAYS} from '../../../ui/screens/starmap-markup.js';
import {leg} from '../../../route.js';

const ALL_SERVICES = [[1, 'Factory'], [2, 'Lab'], [4, 'Market'], [8, 'Refinery'], [16, 'Clone bay']];
const round = (v, d = 1) => Math.round(v * 10 ** d) / 10 ** d;
const asMap = o => new Map(Object.entries(o || {}).map(([k, v]) => [Number(k), v]));
let live = liveFrom({at:0}), costIndices = null;
const state = () => ({live, costIndices});

export const api = ({graph, meta}) => {
// Region 0's meta when the market loaded it, else none: the map works without the market (security, gates, stations).
const ctxMeta = () => { try { return meta() || {}; } catch { return {}; } };
return {
  /** Raw answers of the five public ESI feeds ({kills, jumps, sov, fw, incursions}: arrays; failed: feed keys) → a summary for the status line. */
  'map.live': raw => {
    live = liveFrom(raw || {});
    return {at:live.at, failed:live.failed, shipKills:Object.values(live.kills).reduce((t, k) => t + (k.ship_kills || 0), 0),
      jumps:Object.values(live.jumps).reduce((t, j) => t + j, 0), incursions:new Set(live.incursions.values()).size};
  },
  /** ESI industry/systems rows, or null when the feed failed (the web keeps an empty map then). */
  'map.costIndices': ({rows}) => {
    costIndices = new Map((rows || []).map(row => [row.solar_system_id, Object.fromEntries(row.cost_indices.map(c => [c.activity, c.cost_index]))]));
    return {systems:costIndices.size};
  },
  /** The overlays in the web's order: key, label, halo colour (#rrggbb, none for security and per-owner sov) and the feed it reads. */
  'map.overlays': () => OVERLAY_IDS.map(key => ({key, label:OVERLAYS[key].label, color:OVERLAYS[key].color ?? null, feed:OVERLAYS[key].feed ?? null})),
  'map.jumpShips': () => Object.entries(JUMP_SHIPS).map(([key, s]) => ({key, name:s.name, ly:s.ly})),
  /**
   * {region, layers:[{ids}]} → the region's schematic layout: nodes [id, x, y], gates [a, b, crossConstellation],
   * exits {from, to, x, y, label, region}, and for each layer the runs of its route inside the region.
   */
  'map.region': ({region, layers = []}) => {
    const g = graph(), l = regionLayout(g, region);
    const inside = new Set(l.nodes.map(n => n.system.id));
    return {region, name:g.regions[region] || '', width:l.width, height:l.height,
      nodes:l.nodes.map(n => [n.system.id, n.xy[0], n.xy[1]]),
      edges:l.edges.map(([a, b]) => [a.system.id, b.system.id, a.system.constellation !== b.system.constellation]),
      exits:l.exits.map(e => ({from:e.from.system.id, to:e.to.id, x:round(e.xy[0]), y:round(e.xy[1]), label:e.label, region:e.to.region})),
      runs:layers.map(layer => routeInRegion((layer.ids || []).map(Number), id => inside.has(id)))};
  },
  /**
   * {overlay, region (null: all of New Eden), camps:{id: campIntel}, names:{id: name}, now} → values, halo strengths and
   * words per system in scope (only systems with something to say), the legend's facts and which feed is down.
   * For sov and fw, `owner` names each system's alliance or faction (to look its name up) and `color` gives sov's
   * per-owner halo colour, as the web colours it (ownerColor); the legend's `ownerColors` colour its top owners.
   */
  'map.overlay': ({overlay, region = null, camps = {}, names = {}, now}) => {
    const g = graph(), m = asMap(camps), opts = {...state(), meta:ctxMeta(), camps:m, now};
    const values = overlayValues(g, overlay, opts);
    const scope = region == null ? [...g.systems.keys()] : [...g.systems.values()].filter(s => s.region === region).map(s => s.id);
    const k = overlay === 'security' ? () => 0 : strengths(Object.fromEntries(scope.map(id => [id, values[id]])));
    const out = {value:{}, strength:{}, text:{}, owner:{}, color:{}};
    const ownerOf = overlay === 'sov' ? id => sovOwner(live, id) : overlay === 'fw' ? id => live.fw[id]?.occupier_faction_id : () => null;
    const name = id => names[id] ?? String(id);
    for (const id of scope) {
      const v = values[id];
      if (Number.isFinite(v)) out.value[id] = v;
      const s = k(id);
      if (s) out.strength[id] = s;
      const t = overlay === 'security' ? '' : valueText(overlay, id, v, {live, name, camps:m});
      if (t) out.text[id] = t;
      const o = ownerOf(id);
      if (o) { out.owner[id] = o; if (overlay === 'sov') out.color[id] = ownerColor(o); }
    }
    const facts = legendFacts(overlay, scope, values, {live, camps:m});
    return {overlay, ...out, legend:{...facts, ownerColors:Object.fromEntries(facts.owners.map(([o]) => [o, ownerColor(o)])), maxText:overlay === 'security' || facts.empty ? '' : valueText(overlay, 0, facts.max, {live, name, camps:m})},
      down:feedDown(OVERLAYS[overlay]?.feed, {live, meta:ctxMeta(), costIndices})};
  },
  /** {from, ship} → low/null-sec systems within the ship's jump range, nearest first: [{id, ly}]. */
  'map.range': ({from, ship}) => JUMP_SHIPS[ship] && graph().systems.get(from)?.pos ? inRange(graph(), from, JUMP_SHIPS[ship].ly).map(r => ({id:r.system.id, ly:round(r.ly, 2)})) : [],
  /** {region, sort, dir} → the List view's rows, sorted as the web sorts them. */
  'map.list': ({region, sort = 'shipKills', dir = 0}) => sortRows(listRows(graph(), region, {...state(), meta:ctxMeta()}), sort, dir),
  /** {system, here} → the system panel's facts: constellation, gates, NPC stations and their services, the safe route from `here`. */
  'map.panel': ({system, here = null}) => {
    const g = graph(), s = g.systems.get(system);
    if (!s) return {error:'unknown-system'};
    const sys = x => x && {id:x.id, name:x.name, sec:x.sec, region:x.region};
    const route = here && here !== system && g.systems.has(here) ? leg(g, here, system) : null;
    const k = live.kills[system], sov = live.sov[system], fw = live.fw[system], inc = live.incursions.get(system), idx = costIndices?.get(system);
    return {...sys(s), regionName:g.regions[s.region] || '', constellation:g.constellations[s.constellation]?.[0] || '', belts:s.belts || 0,
      gates:s.links.map(id => sys(g.systems.get(id))).filter(Boolean),
      stations:[...g.stations.values()].filter(st => st.system === system).map(st => ({id:st.id, name:st.name || `Station ${st.id}`, services:ALL_SERVICES.filter(([bit]) => st.flags & bit).map(([, l]) => l)})),
      live:{shipKills:k?.ship_kills ?? 0, podKills:k?.pod_kills ?? 0, npcKills:k?.npc_kills ?? 0, jumps:live.jumps[system] ?? 0, kills24:ctxMeta().risk?.s?.[system]?.[0] ?? null,
        sov:sov ? sov.alliance_id || sov.faction_id : null, fw:fw ? {occupier:fw.occupier_faction_id, contested:fw.contested, share:fw.victory_points / (fw.victory_points_threshold || 1)} : null,
        incursion:inc ? {state:inc.state, influence:inc.influence || 0} : null, industry:idx ? {manufacturing:idx.manufacturing, me:idx.researching_material_efficiency || 0} : null},
      route:route && {jumps:route.jumps, risky:route.risky, ids:route.systems.map(x => x.id)}};
  },
  /** {ids} → where the 3D camera points and how far it sits (map.js frame), plus each pair's light-years for a route. */
  'map.frame': ({ids = []}) => { const g = graph(), list = ids.map(id => g.systems.get(id)).filter(Boolean); const f = frame(list); return {center:f.center, radius:f.radius, ly:list.slice(1).map((s, i) => round(lightYears(list[i], s), 2))}; },
  /** {region} (null: all of New Eden) → each system's 3D position in light-years, for the 3D view: [[id, x, y, z]]. */
  'map.positions': ({region = null} = {}) => [...graph().systems.values()].filter(s => s.pos && (region == null || s.region === region)).map(s => [s.id, ...s.pos.map(v => round(v, 3))]),
  // Layers keep the web's colours and limit (MAX_LAYERS), so a route sent from Plan looks the same on both.
  'map.layers.add': ({layers = [], layer = {}}) => addLayer(layers, layer),
  'map.layers.remove': ({layers = [], id}) => removeLayer(layers, id),
};
};
