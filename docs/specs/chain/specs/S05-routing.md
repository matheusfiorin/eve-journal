# S05: routing through the chain (refactor of route.js) (M0)

**Covers:** FR-13, MC-02, MC-09. **Decisions:** D-16. **Depends on:** S01 (J-space system list).

## Scope
- Refactor `route.js` so paths can use extra nodes and edges (chain links, EVE-Scout Thera and Turnur exits) without
  rebuilding the gate graph.
- Add the filters and the "nearest" queries.

## Design
- **Read first.** Read `graph()` and `paths()`: they number systems and run a typed-array Dijkstra. The refactor must not
  slow the existing routes (the bench in `tests/route.test.js` keeps its budget).
- **`overlay(g, {nodes:[{id, sec:-1}], edges:[{a, b, kind, time, mass, size}]})`** returns `g2`:
  - It shares `g`'s arrays and appends overlay nodes after the base count.
  - Extra adjacency lives in a small `Map<index, edge[]>`, which the Dijkstra visits after the base neighbours.
- **`paths(g2, from, {safe, weight, edge})`**: `edge(e)` returns a cost, or `Infinity` to skip. It is used only for overlay
  edges. The default skips nothing.
- **`chainFilter({skipEol, skipCritical, skipVerge, minSize, avoid:{pochven, thera, hs, ls, ns}})`** builds `edge` and
  `weight`.
  - Size order: S < M < L < XL < capital. A link with an unknown size passes, with a warning flag on the result.
- **`nearestBy(g2, from, kind)`**, where `kind` is `hub`, `thera`, `turnur` or `scout`.
  - Hubs: Jita, Amarr, Dodixie, Rens, Hek (ids in the module).
  - `scout` is the EVE-Scout exits already fetched by Explore.
- **Bundle.** In `planners.js`:
  - `chain.route({from, to|kind, filter})` builds the overlay from the engine-held chain snapshot (S06) and the jspace
    doc.
  - It returns `{jumps, path:[{id, name, via:'gate'|'wormhole'|'thera', warn?}]}`.

## Files
- `route.js`
- `android/js/planners.js`
- `tests/route.test.js`, `tests/planners.test.js`, `tests/android-bundle.test.js`

## Tests
- `overlay leaves base routes identical` (compare 100 random pairs)
- `route through a J-space chain to Jita`
- `filters drop EOL/critical/verge/too-small holes`
- `avoid Pochven and Thera`
- `nearestBy hub/thera/turnur`
- `bench: base route time unchanged ±10%`

## Acceptance
A route from a C3 two holes deep to the nearest hub matches a hand-worked fixture.
