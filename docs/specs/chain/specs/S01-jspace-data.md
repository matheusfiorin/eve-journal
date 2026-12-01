# S01: J-space and wormhole data (M0)

**Covers:** MC-01, MC-02, MC-05, MC-11, FR-01, FR-02, FR-18 (data), NFR-09. **Decisions:** D-05, D-14, D-24. **Depends on:** none.

## Scope
- Extend the market pipeline to build a separate `jspace` document.
- Serve it from the Worker with an ETag, and cache it on Android and the web.
- The known-space universe document and its version hash do not change.

## Design
- **Pipeline.** `scripts/market-pipeline.mjs` gets a new `jspace(sde)` next to `universe()`. It reads:
  - `mapSolarSystems` with ids from 31000000 to 31999999 (Abyssal 32xxxxxx excluded), plus Pochven and Zarzakh flags for
    known space
  - the wormhole class from the JSONL SDE: a class field on the system, constellation or region record if present
    (system first), otherwise the class table. T-S01-02 records which (Q-05, D-24).
  - wormhole types: `types` in group "Wormhole" with dogma attributes 1381 (target class), 1382 (max stable time,
    minutes), 1383 (max stable mass), 1384 (mass regen) and 1385 (max jump mass). The attribute ids are checked against
    the SDE's `dogmaAttributes` names in a test and never hard-trusted.
  - the system effect from the effect beacon or secondary sun type in `mapSolarSystems` (`secondarySun.typeID`), mapped to
    pulsar, magnetar, wolfRayet, blackHole, cataclysmic or redGiant
  - `scripts/data/wh-statics.json` (vendored, D-05): `{systemId: [type, …]}` with `source`, `licence` and `commit` keys
  - `types.mass` for published ships (category Ship), giving the `shipMass` table (G-07)
  - published structure types (category Structure), giving the `structureTypes` table (D-24)
  - shattered: class C13, or a J-space name starting `J0` (D-24, checked in T-S01-06)
- **Output shape.** Tuples, like the universe document, to keep it small:
  - `systems[id] = [name, class, effect|0, statics[], region, constellation, shattered 0|1]`
  - `types[name] = [dest[], lifetimeH, totalMass, jumpMass, regen, size]`, where `size` is derived by the D-09
    thresholds
  - `shipMass[typeId] = kg` and `structureTypes[typeId] = name`
  - `classes`: the class code table (c1–c6, c13, thera, drifter, pochven, zarzakh, hs, ls, ns, plus the grouped
    `c1_c2_c3` and `c4_c5` used for K162 destinations)
  - `version`: a content hash
- **Worker.** Store it as `market_docs` name `jspace` with the same upsert and hash rule as `universe`. Serve it at
  `GET /api/market/universe?part=jspace` with the ETag and 304 handling. Add it to `/health/freshness` as `jspaceAge`.
- **Android.** A separate `JspaceCache`, with files `jspace-<version>.json`, because `UniverseCache.put()` deletes every
  other `universe-*` file (G-08). `planners.js` gets `jspace.load({jspace})`, which keeps the document in the engine.
- **Web.** `ui/` loads it lazily only when the chain view (OPT-03) or routing over a chain is used. It is never in the boot
  graph.

## Files
- `scripts/market-pipeline.mjs`
- `scripts/data/wh-statics.json` and `scripts/data/README.md` (provenance)
- `worker/index.js` (universe route and freshness)
- `android/js/planners.js`
- `android/app/src/main/java/com/echelon/eve/core/cache/Caches.kt`
- `tests/market-pipeline.test.js`, `tests/worker.test.js`

## Migrations
- None in D1 (`market_docs` already stores named documents).
- The Android cache key is new, so there is no migration.

## Tests
- `jspace() classes C1–C6, C13, Thera, Drifter, Pochven, Zarzakh from a fixture SDE; excludes 32xxxxxx`
- `jspace() dest is an array; shipMass and structureTypes present`
- `jspace() type attributes read by name, not by id`
- `jspace() rejects a static not in the SDE wormhole types`
- `jspace document under 150 KB gzipped` (on the fixture, and scaled by system count)
- `universe document unchanged by jspace` (same hash before and after)
- Worker: `/api/market/universe?part=jspace returns 304 on matching ETag`

## Acceptance
- A real pipeline run produces a document with about 2,600 J-space systems and every type the SDE lists.
- A spot-check fixture of 20 systems matches the reference values (Q-01).
