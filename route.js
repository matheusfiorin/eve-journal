// Routing over the gate map the pipeline stores, plus picking safe, cheap NPC facilities nearby.
export const LOW_SEC_PENALTY = 50; // like the in-game "safer" route: a low/null-sec jump costs 50 high-sec jumps

// EVE shows security rounded to one decimal, except anything just above zero shows as 0.1.
export const secShown = sec => sec > 0 && sec < 0.05 ? 0.1 : Math.round(sec * 10) / 10;
export const secClass = sec => secShown(sec) >= 0.5 ? 'hi' : secShown(sec) > 0 ? 'low' : 'null';

export function graph(universe) {
  const systems = new Map(), stations = new Map();
  for (const [id, [name, sec, region, links, belts = 0, pos = null, p2 = null, constellation = null]] of Object.entries(universe?.systems || {})) systems.set(Number(id), {id:Number(id), name, sec, region, links, belts, pos, p2, constellation});
  for (const [id, system, flags, name] of universe?.stations || []) stations.set(id, {id, system, flags, name});
  const g = {systems, stations, regions:universe?.regions || {}, constellations:universe?.constellations || {}};
  numbered(g);
  return g;
}
// Systems numbered 0..n-1 once per graph, with the gates in flat arrays: what paths() runs on instead of Maps.
// A gate to an id the map doesn't list gets a number too (a dead end with no security), as it always had a distance.
const NUMBERED = new WeakMap();
function numbered(g) {
  let n = NUMBERED.get(g);
  if (n) return n;
  const index = new Map(), ids = [];
  const number = id => { if (!index.has(id)) { index.set(id, ids.length); ids.push(id); } };
  for (const id of g.systems.keys()) number(id);
  for (const s of g.systems.values()) for (const to of s.links || []) number(to);
  const size = ids.length, start = new Int32Array(size + 1), hi = new Uint8Array(size);
  let edges = 0;
  for (let i = 0; i < size; i++) { const s = g.systems.get(ids[i]); start[i] = edges; edges += s?.links?.length || 0; hi[i] = s && secClass(s.sec) === 'hi' ? 1 : 0; }
  start[size] = edges;
  const to = new Int32Array(edges);
  for (let i = 0; i < size; i++) { const links = g.systems.get(ids[i])?.links || []; for (let k = 0; k < links.length; k++) to[start[i] + k] = index.get(links[k]); }
  // The heap's two parallel arrays are scratch space shared by every search on this graph (each search finishes before the next).
  NUMBERED.set(g, n = {index, ids, start, to, hi, heapCost:new Float64Array(edges + 1), heapNode:new Int32Array(edges + 1)});
  return n;
}
// Internals: numbered() gives each system a number 0..n-1 (index/ids), the gates as CSR arrays (start[i]..start[i+1] into `to`),
// a `hi` flag per system, and one pair of heap arrays reused by every search. paths() is lazy-deletion Dijkstra: a stale heap
// entry (d > dist) is skipped, so the heap never holds more than one push per edge. overlay() adds nodes/edges on top of this.
// Single-source Dijkstra with a binary heap over typed arrays; `path(to)` rebuilds the jump list.
// `weight(id)` prices entering a system; by default a jump costs 1, or LOW_SEC_PENALTY into low/null-sec when safe.
// Ties break exactly as the original Map-and-pairs heap did: same push order, same comparisons.
// `edge(e)` prices an overlay edge (a cost, or Infinity to skip it); it is never called on gates. Default: the same price as entering that system.
export function paths(g, from, {safe = true, weight, edge} = {}) {
  const {index, ids, start, to, hi, heapCost:hc, heapNode:hn, extra} = numbered(g), src = index.get(from), nb = start.length - 1;
  if (src === undefined) return {reachable:t => t === from, cost:t => t === from ? 0 : undefined, path:t => t === from ? [from] : null};
  const dist = new Float64Array(ids.length).fill(Infinity), prev = new Int32Array(ids.length).fill(-1);
  // Which overlay edge reached each node (null for a gate); only kept when the graph has overlay edges.
  const pe = extra ? new Array(ids.length).fill(null) : null;
  let len = 0;
  const push = (c, v) => { let i = len++; while (i > 0) { const p = (i - 1) >> 1; if (hc[p] <= c) break; hc[i] = hc[p]; hn[i] = hn[p]; i = p; } hc[i] = c; hn[i] = v; };
  dist[src] = 0; push(0, src);
  while (len) {
    const d = hc[0], at = hn[0], c = hc[--len], v = hn[len];
    if (len) { let i = 0; for (;;) { const l = 2 * i + 1; if (l >= len) break; const m = l + 1 < len && hc[l + 1] < hc[l] ? l + 1 : l; if (hc[m] >= c) break; hc[i] = hc[m]; hn[i] = hn[m]; i = m; } hc[i] = c; hn[i] = v; }
    if (d > dist[at]) continue;
    // Overlay nodes (at >= nb) have no gates; their edges are visited after the base neighbours, so base ties break as before.
    if (at < nb) for (let k = start[at]; k < start[at + 1]; k++) {
      const next = to[k], step = weight ? weight(ids[next]) : safe && !hi[next] ? LOW_SEC_PENALTY : 1;
      if (!Number.isFinite(step)) continue;
      const cost = d + step;
      if (cost < dist[next]) { dist[next] = cost; prev[next] = at; if (pe) pe[next] = null; push(cost, next); }
    }
    const more = extra?.get(at);
    if (more) for (const e of more) {
      const next = e.to, step = edge ? edge(e) : weight ? weight(ids[next]) : safe && !hi[next] ? LOW_SEC_PENALTY : 1;
      if (!Number.isFinite(step)) continue;
      const cost = d + step;
      if (cost < dist[next]) { dist[next] = cost; prev[next] = at; pe[next] = e; push(cost, next); }
    }
  }
  return {
    reachable:t => { const i = index.get(t); return i !== undefined && dist[i] < Infinity; },
    cost:t => { const i = index.get(t); return i !== undefined && dist[i] < Infinity ? dist[i] : undefined; },
    path(t) {
      let i = index.get(t);
      if (i === undefined || dist[i] === Infinity) return null;
      const list = [];
      for (; i !== src; i = prev[i]) list.push(ids[i]);
      list.push(from);
      return list.reverse();
    },
    // The overlay edge used for each step of path(t) (null for a gate), so a caller can say how each jump is made.
    via(t) {
      let i = index.get(t);
      if (i === undefined || dist[i] === Infinity) return null;
      const list = [];
      for (; i !== src; i = prev[i]) list.push(pe ? pe[i] : null);
      return list.reverse();
    }
  };
}
// A graph that adds nodes and edges (J-space systems, wormholes, Thera) on top of g without rebuilding it: the gate arrays are
// shared, overlay nodes are numbered after the base ones, and the extra edges sit in a Map visited after a node's gates.
// Edges are two-way. `{a, b, kind, time, mass, size}`; ones naming an unknown system are dropped. Pass the result to paths()/leg().
export function overlay(g, {nodes = [], edges = []} = {}) {
  const b = numbered(g), own = new Map(), added = new Map(), ids = b.ids.slice();
  for (const n of nodes) {
    if (b.index.has(n.id) || added.has(n.id)) continue;
    added.set(n.id, ids.length); ids.push(n.id);
    own.set(n.id, {id:n.id, name:n.name ?? String(n.id), sec:n.sec ?? -1, region:n.region ?? null, links:[], belts:0, pos:null, p2:null, constellation:null});
  }
  const index = {get:id => added.get(id) ?? b.index.get(id), has:id => added.has(id) || b.index.has(id)}, extra = new Map();
  let count = 0;
  const add = (from, to, e, a, bb) => { const i = index.get(from), j = index.get(to); if (i === undefined || j === undefined) return; if (!extra.has(i)) extra.set(i, []); extra.get(i).push({...e, a, b:bb, to:j}); count++; };
  for (const e of edges) { add(e.a, e.b, e, e.a, e.b); add(e.b, e.a, e, e.b, e.a); }
  const hi = new Uint8Array(ids.length); hi.set(b.hi);
  const systems = {get:id => own.get(id) ?? g.systems.get(id), has:id => own.has(id) || g.systems.has(id), get size() { return g.systems.size + own.size; },
    *values() { yield* g.systems.values(); yield* own.values(); }, *keys() { yield* g.systems.keys(); yield* own.keys(); }};
  const g2 = {systems, stations:g.stations, regions:g.regions, constellations:g.constellations, base:g};
  // The heap needs room for every gate and overlay edge; start/to are the base's own arrays.
  NUMBERED.set(g2, {index, ids, start:b.start, to:b.to, hi, extra, heapCost:new Float64Array(b.to.length + count + 1), heapNode:new Int32Array(b.to.length + count + 1)});
  return g2;
}
// Each system's number in the arrays that hops() returns.
export const systemIndex = g => numbered(g).index;
// Gate jumps from one system to every system within `max`, whatever the security: how a buy order's range is counted.
// An Int16Array by systemIndex(g); -1 beyond `max` or unreachable.
export function hops(g, from, max = Infinity) {
  const {index, start, to, ids} = numbered(g), dist = new Int16Array(ids.length).fill(-1), src = index.get(from);
  if (src === undefined) return dist;
  const queue = new Int32Array(ids.length);
  let head = 0, tail = 0;
  dist[src] = 0; queue[tail++] = src;
  while (head < tail) {
    const at = queue[head++], d = dist[at];
    if (d >= max) continue;
    for (let k = start[at]; k < start[at + 1]; k++) if (dist[to[k]] < 0) { dist[to[k]] = d + 1; queue[tail++] = to[k]; }
  }
  return dist;
}
// One gate route; `safe:false` allows the shortest path through low/null-sec. The cache is keyed per mode.
export function leg(g, from, to, cache = new Map(), {safe = true} = {}) {
  const key = safe ? from : `${from}:unsafe`;
  if (!cache.has(key)) cache.set(key, paths(g, from, {safe}));
  const list = cache.get(key).path(to);
  if (!list) return null;
  const systems = list.map(id => g.systems.get(id));
  return {from, to, systems, jumps:list.length - 1, risky:systems.slice(1).filter(s => secClass(s.sec) !== 'hi').length};
}
// NPC stations with a service (1 factory, 2 lab) in high-sec within reach, cheapest index first, then closest.
export function facilities(g, from, flag, indexOf, {maxJumps = 10, limit = 3} = {}) {
  const route = paths(g, from), seen = new Set(), out = [];
  for (const station of g.stations.values()) {
    const system = g.systems.get(station.system);
    if (!(station.flags & flag) || seen.has(system.id) || secClass(system.sec) !== 'hi') continue;
    const list = route.path(system.id);
    if (!list || list.length - 1 > maxJumps || list.slice(1).some(id => secClass(g.systems.get(id).sec) !== 'hi')) continue;
    const index = indexOf(system.id);
    if (!Number.isFinite(index)) continue;
    seen.add(system.id);
    out.push({station, system, jumps:list.length - 1, index});
  }
  return out.sort((a, b) => a.index - b.index || a.jumps - b.jumps).slice(0, limit);
}
// The closest of several places (anything with a `system`), by safe route from `from`.
export function nearest(g, from, places, cache = new Map()) {
  let best = null;
  const cost = r => r.jumps + r.risky * LOW_SEC_PENALTY;
  for (const place of places) {
    const route = place?.system ? leg(g, from, place.system, cache) : null;
    if (route && (!best || cost(route) < cost(best.route))) best = {place, route};
  }
  return best;
}
// Chain filters. Time: fresh|decaying|eol|critical; mass: normal|half|verge; size: S<M<L<XL<capital.
export const SIZES = ['S', 'M', 'L', 'XL', 'capital'];
export const THERA = 31000005, TURNUR = 30002086, ZARZAKH = 30100000, POCHVEN = 10000070;
export const HUBS = {Jita:30000142, Amarr:30002187, Dodixie:30002659, Rens:30002510, Hek:30002053};
const isJ = id => id >= 31000000 && id < 32000000;
// Builds `edge` for paths() and `weight` for entering any system. `g2` lets avoid{pochven,hs,ls,ns} look systems up; without it only
// ids can be judged. skipEol also drops critical (under 4 h includes under 1 h). `warn(e)` flags a hole whose size is unknown when
// minSize is set: it passes, but the route should say so.
export function chainFilter({skipEol, skipCritical, skipVerge, minSize, avoid = {}, jspaceCost = 1, safe = true} = {}, g2 = null) {
  const min = minSize ? SIZES.indexOf(minSize) : -1;
  if (minSize && min < 0) throw new Error(`unknown size ${minSize}`);
  const unknown = e => min >= 0 && SIZES.indexOf(e.size) < 0;
  const weight = id => {
    if (id === THERA && avoid.thera) return Infinity;
    if (isJ(id)) return jspaceCost;
    const s = g2?.systems.get(id), cls = s ? secClass(s.sec) : 'low';
    if (avoid.pochven && s?.region === POCHVEN) return Infinity;
    if (avoid[{hi:'hs', low:'ls', null:'ns'}[cls]]) return Infinity;
    return safe && cls !== 'hi' ? LOW_SEC_PENALTY : 1;
  };
  const edge = e => {
    if (e.time === 'critical' ? skipEol || skipCritical : e.time === 'eol' && skipEol) return Infinity;
    if (skipVerge && e.mass === 'verge') return Infinity;
    if (min >= 0 && SIZES.indexOf(e.size) >= 0 && SIZES.indexOf(e.size) < min) return Infinity;
    return weight(e.b);
  };
  return {edge, weight, warn:unknown};
}
// The closest of the hubs, Thera, Turnur or the caller's EVE-Scout exits that this graph has, by the cheapest route from `from`.
// `opts` go to paths() (safe, weight, edge). Returns {id, cost, path:[ids], via} or null.
export function nearestBy(g2, from, kind, {exits = [], ...opts} = {}) {
  const targets = kind === 'hub' ? Object.values(HUBS) : kind === 'thera' ? [THERA] : kind === 'turnur' ? [TURNUR] : kind === 'scout' ? exits : null;
  if (!targets) throw new Error(`unknown kind ${kind}`);
  const run = paths(g2, from, opts);
  let best = null;
  for (const id of targets) { const cost = run.cost(id); if (cost !== undefined && (!best || cost < best.cost)) best = {id, cost}; }
  return best && {...best, path:run.path(best.id), via:run.via(best.id)};
}
// Route over the gate map plus a chain snapshot {systems:{id}, links:{id:{a,b,type,time,mass,size}}}. Chain systems the gate map lacks
// become J-space nodes (named from `jspace.systems[id][0]`). A gate link between gate-adjacent systems is just a base edge, so it adds
// nothing; a wormhole into Zarzakh is dropped (it has gates only). `to` or `kind` (hub|thera|turnur|scout, with `exits`) picks the goal.
// Returns {jumps, path:[{id, name, via:'gate'|'wormhole'|'thera', warn?}]} (the first step has no via), or null if unreachable.
export function chainRoute(g, jspace, chain, {from, to, kind, exits, filter = {}, jspaceCost = 1} = {}) {
  const ids = new Set(Object.keys(chain?.systems || {}).map(Number)), links = Object.values(chain?.links || {});
  for (const l of links) { ids.add(Number(l.a)); ids.add(Number(l.b)); }
  const nameOf = id => { const j = jspace?.systems?.[id]; return (Array.isArray(j) ? j[0] : j?.name) ?? chain?.systems?.[id]?.name; };
  const nodes = [...ids].filter(id => !g.systems.has(id)).map(id => ({id, sec:-1, name:nameOf(id)}));
  const edges = [];
  for (const l of links) {
    const a = Number(l.a), b = Number(l.b);
    if (l.type === 'gate' && (g.systems.get(a)?.links || []).includes(b)) continue;
    if (l.type !== 'gate' && (a === ZARZAKH || b === ZARZAKH)) continue;
    edges.push({a, b, kind:l.kind ?? (l.type === 'bridge' ? 'bridge' : [a, b].some(id => id === THERA || id === TURNUR) ? 'thera' : 'wormhole'), time:l.time, mass:l.mass, size:l.size, id:l.id});
  }
  const g2 = overlay(g, {nodes, edges});
  const f = typeof filter.edge === 'function' ? filter : chainFilter({jspaceCost, ...filter}, g2);
  const opts = {weight:f.weight, edge:f.edge};
  let list, vias;
  if (kind) { const n = nearestBy(g2, from, kind, {...opts, exits}); if (!n) return null; list = n.path; vias = n.via; }
  else { const run = paths(g2, from, opts); list = run.path(to); if (!list) return null; vias = run.via(to); }
  const path = list.map((id, i) => {
    const e = i ? vias[i - 1] : null, step = {id, name:g2.systems.get(id)?.name ?? String(id)};
    if (i) step.via = e ? e.kind === 'thera' ? 'thera' : 'wormhole' : 'gate';
    if (e && f.warn?.(e)) step.warn = true;
    return step;
  });
  return {jumps:path.length - 1, path};
}
const slug = name => encodeURIComponent(name.replaceAll(' ', '_'));
export const dotlanSystem = name => `https://evemaps.dotlan.net/system/${slug(name)}`;
export const dotlanRoute = names => `https://evemaps.dotlan.net/route/${names.map(slug).join(':')}`;
