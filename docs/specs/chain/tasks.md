# Task breakdown

**Ids:** `T-Sxx-nn`. **Sizes:**
- XS is under 1 h
- S is half a day
- M is a day
- L is two to three days

A task is done when its *done when* holds and the spec's checks pass (README, "How to work a spec"). **Deps** lists tasks
that must merge first: a bare number is a task in the same spec, and `Sxx-nn` is a task in another spec. No task depends
on a task in a later milestone.

**Parallel lanes for M0:**
- Lane A: S01
- Lane B: S03, then S02 (T-S02-05 needs T-S03-02)
- Lane C: S05 (needs only the T-S01-02 fixture)

## S01: J-space and wormhole data (M0)
**Status: done (1 Dec 2026).** T-S01-01 to T-S01-06 are merged on `spec/chain`. The data was checked against the real SDE (D-33). Kotlin tests are pending the Android CI run.

| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S01-01 | Resolve Q-01. Vendor `scripts/data/wh-statics.json` (with `source`, `licence`, `commit`) and `scripts/data/README.md` | S | — | Checked in, licence recorded, owner sign-off noted in decisions.md |
| T-S01-02 | Fixture SDE slice (`tests/fixtures/sde-jspace/`). Cover C1–C6, C13, Thera, Drifter, Pochven, Zarzakh (with its gates), one 32xxxxxx Abyssal id, 10 wormhole types (one multi-destination), 5 ships, and 5 structure types including a Metenox. Resolve Q-05. | S | — | The fixture loads. decisions.md records which SDE field holds the class. |
| T-S01-03 | `jspace(sde)`: classes, effects, statics, shattered, types by attribute name (`dest[]`, size), `shipMass`, `structureTypes` | M | 01, 02 | S01 tests pass |
| T-S01-04 | Store and serve the `jspace` doc (`?part=jspace`, ETag/304). Add `jspaceAge` next to `universeAge` in freshness. | S | 03 | Worker test passes. The universe hash is unchanged. |
| T-S01-05 | Android `JspaceCache` (prefix `jspace-`), `jspace.load` in `planners.js`, rebuild the bundle | S | 04 | `android-bundle.test.js` and the cache test pass |
| T-S01-06 | Spot-check 20 real systems (statics, class, shattered) and Zarzakh's gates against the reference | XS | 03 | Fixture passes on real output. D-24's medium-confidence items are confirmed, or a new D-entry is written. |

## S02: chain.js (M0)
**Status: done (1 Dec 2026).** T-S02-01 to T-S02-10 are merged (Q-02 is answered in D-32). The implementation choices are recorded in review/06-m0-implementation.md.

| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S02-01 | Resolve Q-02 (time stages in game); update D-24 if needed | XS | — | Answer recorded |
| T-S02-02 | Model types, enums (with `decaying`), `validate()`, per-chain caps (D-23), the MIT header | S | 01, S01-03 | Validate tests pass |
| T-S02-03 | `apply()` for sys.* and home.set: LWW, causal tombstones with `base`, epoch, opId idempotence | M | 02 | Op tests for sys.* and home.set pass |
| T-S02-04 | `apply()` for link.* (MC-09, `second`, `link.split`), pass.* and chain.clear (epoch) | M | 01, 03 | Op tests pass |
| T-S02-05 | `apply()` for sig.* and struct.* | S | 03, S03-02 | Op tests pass |
| T-S02-06 | `infer()` with D-20's rules | S | 02 | One test per rule |
| T-S02-07 | `timeLeft()`, and `housekeep()` with stage moves, collapse, removal and `nextDue` | S | 01, 04 | FR-11 tests pass |
| T-S02-08 | `layout()`: a layered tree, pins kept, no overlaps | M | 02 | The 300-system fixture passes |
| T-S02-09 | `snapshot`, `fromSnapshot`, `diffSince`, `view()`, `applyView()` deltas (D-26), `search()` | S | 04 | Round-trip and delta tests pass |
| T-S02-10 | Random-op property test (10,000 ops in under 1 s). Add `chain.js` to `pages.yml` and the lazy-module assertion in `package.test.js`. | S | 05 | Acceptance holds. `package.test.js` passes. |

## S03: sigs.js (M0)
**Status: done (1 Dec 2026).** T-S03-01 to T-S03-05 are merged. The EN fixture exists. RU/FR/DE are dictionary rows without fixtures.

| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S03-01 | Resolve Q-06. Collect a real English scanner paste, plus RU/FR/DE if a pilot can provide them. | S | — | The EN fixture (and any others) exist |
| T-S03-02 | `parse()` with the dictionary (EN Must; RU, FR, DE rows) and the unsupported-language flag | M | 01 | Parse tests pass |
| T-S03-03 | `merge()` with ranks and lazy delete | S | 02 | Merge tests pass |
| T-S03-04 | `parseStructures(text, structureTypes)` and `parseTimer()` | S | S01-03 | Tests pass |
| T-S03-05 | `bookmark()` with every token and D-29's words; MIT header; `pages.yml` | S | S01-03 | Golden strings pass |

## S04: room protocol 3 (M1)
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S04-01 | Migration step 3 (every chain table, `due` columns and indexes); `SCHEMA_VERSION = 3`; `PROTOCOL = 3` | S | — | Migrate tests pass with protocol 2 data |
| T-S04-02 | Import `../chain.js` from `wingroom.js` (the worker already imports root modules) | XS | S02-02 | Worker builds in CI |
| T-S04-03 | Lazy load; `chain.op` validate/epoch/tombstone/apply; write-through; fan-out to subscribed sockets; rejections; `op_id` idempotence | M | 01, 02, S02-05 | Op tests pass |
| T-S04-04 | `chain.sync` (ops since, or a parted state of ≤ 256 KB parts); the `state` summary; `/api/wing/chain` with a `LOGGED` entry | S | 03 | Sync tests pass |
| T-S04-05 | Per-chain caps; 32 KB `chain.op` limit; rate cost `ceil(bytes/8 KB)`; snapshot at the caps under 1 MB; `CHAIN_DISABLED` | S | 03 | Cap, size and limit tests pass |
| T-S04-06 | Ping kinds `rally`/`alert` on `system`; `ping.cancel`; data-only `chain.link` (coalesced) and `chain.critical` pushes with per-pilot settings | S | 03 | Ping and push tests pass |
| T-S04-07 | `schedule()` arms for the minimum of timer ends and the chain `due`; `alarm()` runs due housekeeping with `by: 0` | S | 03, S02-07 | Alarm test passes |
| T-S04-08 | Protocol 3 fixtures in `wingcompat.test.js`; log-privacy test; reject counters | S | 03 | Compat and privacy tests pass |
| T-S04-09 | Soak test (2 sockets × 5,000 ops): storage < 2 MB, CPU < 5 ms per op, DO requests projected per day. Update the `worker/README.md` protocol table. | S | 04–07 | Figures recorded in the PR |

## S05: routing (M0)
**Status: done (1 Dec 2026).** T-S05-01 to T-S05-05 are merged. The bench shows no regression (about 0.93 ms per full search on 5,000 systems).

| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S05-01 | Document `graph()`/`paths()` internals; add a base-route bench baseline (none exists) | XS | — | Baseline recorded |
| T-S05-02 | `overlay()` with extra adjacency | M | 01, S01-02 | Base routes are identical. The J-space route test passes. |
| T-S05-03 | `edge` option and `chainFilter()` | S | 02 | Filter tests pass |
| T-S05-04 | `nearestBy()` for hubs, Thera, Turnur and EVE-Scout | S | 02 | Tests pass |
| T-S05-05 | Pure `chainRoute(g, jspace, chain, opts)` in route.js | S | 03, 04 | Route test from a C3 two holes deep passes |

## S06: Android client (M1)
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S06-01 | `WingProtocol` protocol 3 types, ping kinds and `ping.cancel` (gated on proto). Freeze the `core.wing.legacy` classes; add `WingCompatTest` fixtures. | S | S04-08 | Compat test passes |
| T-S06-02 | Bridge API (`chain.*`, `sigs.*`); `ChainModels.kt` decoding `view()` and applying deltas | M | S02-09, S03-03 | Delta < 16 ms; cold load < 500 ms |
| T-S06-03 | `ChainRepository`: StateFlow, optimistic submit, echo reconcile, rebase, per-op rejection | M | 01, 02 | Repository tests pass |
| T-S06-04 | `ChainQueue` (cap 500, move coalescing), file persistence, offline snapshot and banner state | S | 03 | Queue tests pass |
| T-S06-05 | `chain` feature flag and settings toggle | XS | — | The flag hides and shows the feature |
| T-S06-06 | QuickJS parse benchmark (500 rows < 100 ms) | XS | 02 | Recorded |
| T-S06-07 | Two-client end-to-end check (emulator and a Node client) | S | 04 | Acceptance holds |
| T-S06-08 | `chain.route` bridge over `route.chainRoute` | XS | 02, S05-05 | Bridge test passes |

## S07: auto-mapping (M3)
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S07-01 | Resolve Q-04 (tracking default) | XS | — | Recorded |
| T-S07-02 | `LivePace.chain(ChainPaceInput)` and the 12-a-minute cap | S | — | Pace table test passes |
| T-S07-03 | Per-pilot `chain.tracking` setting and the top-bar toggle | XS | 01, S08-04 | Setting test passes |
| T-S07-04 | Wire `CockpitLive` changes to `chain.infer`; gate and wormhole ops; `shipMass` lookup | M | 02, S02-06, S06-03 | Wiring tests pass |
| T-S07-05 | The "ask" toast (20 s) | S | 04 | Test and golden pass |
| T-S07-06 | Replay test from a recorded 30-jump trace | S | 04 | Expected chain produced |
| T-S07-07 | Battery delta measurement (D-19 method) | XS | 09 | ≤ 3 points per 30 minutes, recorded |
| T-S07-08 | Worker `/api/live?parts=location,ship` skips `/online/`; client asks for online at most once a minute | S | — | Worker test passes |
| T-S07-09 | `ChainTrackingService` (specialUse): manifest, notification with Stop, D-19 start and stop conditions | M | 02, 04 | Service tests pass |

## S08: map screen (M2)
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S08-00 | Create the `:benchmark` macrobenchmark module (none exists) with a chain fixture screen | S | — | `./gradlew :benchmark:connectedCheck` runs in CI or on the reference phone |
| T-S08-01 | `ChainFeature`, `Registry` entry, `ChainScreen` scaffold, empty state, offline banner | S | S06-05 | Goldens: empty, offline |
| T-S08-02 | `ChainStyle`: every MC-03 state in both themes; contrast unit test | S | — | Style and contrast tests pass |
| T-S08-03 | `ChainCanvas`: nodes, edges, quantised screen-space labels, LOD, pilot badges, home marker, sig label on links | L | 02, S06-02 | 12-system golden passes |
| T-S08-04 | Gestures: pan, zoom, tap, long-press menus, drag with snap and batched move, double-tap; instant under reduced motion | M | 03 | Interaction tests pass |
| T-S08-05 | `ChainHitTest` linear scan, 48 dp targets | S | 03 | Hit tests pass |
| T-S08-06 | Search, add-system picker (`chain.search`), tidy (`chain.layout`), clear-chain confirmation | S | 04, S02-08, S02-09 | Tests pass |
| T-S08-07 | Semantics descriptions and the list view | S | 03 | TalkBack review; list golden |
| T-S08-08 | Benchmark at 150/300 (p95 ≤ 18 ms) and 300/600 (p95 ≤ 25 ms) | S | 00, 04 | Recorded |

## S09: sheets, signatures, routes (M2; T-S09-08 in M4)
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S09-01 | System sheet overview: statics, edit fields, lock, external links | M | S08-03 | Golden; round trip |
| T-S09-02 | Waypoint actions (`/api/waypoints`, own pilot) and share with wingmate (follow mode) | S | 01 | Fake-backend test passes |
| T-S09-03 | Signatures tab: list, paste preview, chunked apply, swipe delete, undo snackbar | M | 01, S06-02 | Goldens; preview counts test |
| T-S09-04 | Link a sig to a connection; copy bookmark name (no snackbar on API 33+) | S | 03 | Tests pass |
| T-S09-05 | Connection sheet: type, wh picker, K162 destination (with grouped classes), mass, time (4 stages, estimated), size, save mass, add another, insert between | M | S08-03 | Golden; round trip |
| T-S09-06 | Mass bar and the passages list with mass edit | S | 05 | Golden passes |
| T-S09-07 | Chain settings: lazy delete (default 10 s), template preview, kinds, push kinds | S | 03 | Tests pass |
| T-S09-08 | Routes sheet with filters and set-as-route (M4) | M | S06-08 | Golden and route test pass |

## S10: motion and accessible theme (M4)
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S10-01 | `ChainMotion` clock; appear, draw-in, collapse and tidy transitions | M | S08-04 | Goldens; pause test |
| T-S10-02 | Pilot jump travel; EOL and critical breathing | S | 01 | Goldens at t0 and t½ |
| T-S10-03 | Paste glow, undo ring, rally ripple; haptics map (`confirm`, `tick`, `heavy`) | S | 01, S09-03 | Goldens |
| T-S10-04 | Accessible theme (dashes, icons, Okabe-Ito) | S | S08-02 | Goldens; contrast test |
| T-S10-05 | Frame-time check with 20 breathing links | XS | 02, S08-00 | Recorded |

## S11: kills (M4)
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S11-01 | Resolve Q-03 (one ESI call) | XS | — | Recorded. A new D-entry if the fallback is used. |
| T-S11-02 | `chainKeep` next to `empire()`; `chainHeat` in meta | S | 01 | Tests pass |
| T-S11-03 | Heat ring in the canvas | XS | S08-03, 02 | Golden passes |
| T-S11-04 | Worker `/api/kills` (zKillboard + ESI, 5-minute cache, ≤ 10) and the Kills tab | M | 01, S09-01 | Tests and golden pass |
| T-S11-05 | OPT-07 Discord chain kills (optional) | S | 02 | Test passes |

## S12: structures and pings (M4)
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S12-01 | Structures tab: paste, list, edit | S | S02-05, S03-04, S09-01 | Golden passes |
| T-S12-02 | `TimerKind.structure`; timer paste to `timer.upsert` | S | 01 | Test passes |
| T-S12-03 | Rally and alert from the node menu (proto-gated), cancel, badge, expiry; notification action in `wing/WingNotifier.kt` | S | S04-06, S08-04 | Tests and golden pass |

## S13: notifications and Cockpit (M4)
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S13-01 | `chain` channel; local text from data-only payloads; `echelon://chain` intent-filter, `MainActivity` routing, `PushText.open` | S | S04-06 | Tests pass |
| T-S13-02 | Cockpit `ChainCard` | S | S06-03 | Golden passes |
| T-S13-03 | OPT-09 PiP and widget line (optional) | S | 02 | Golden passes |

## S14: optional (M5)
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S14-01 | OPT-01 export and import (lossy import rules) | M | S02-09 | Round-trip test passes |
| T-S14-02 | OPT-03 web read-only chain view | M | S04-04 | e2e passes |
| T-S14-03 | OPT-04 dotlan jump link | XS | — | Unit passes |
| T-S14-04 | OPT-05 remaining-mass estimate and "can I go" | S | S02-07 | Unit passes |

## S15: rollout and release (checkpoints in every milestone)
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S15-01 | Put the S15 checklists in the PR template, or link them from each PR | XS | — | Done |
| T-S15-02 | R1 deploy and a 48 h watch | XS | S04-09 | Reject counts normal |
| T-S15-03 | R2 release v0.3.0 | XS | S08-08, S09-07 | Release published |
| T-S15-04 | R3 v0.4.0 and R4 v0.5.0 | XS | S07-07, S13-02 | Released |
| T-S15-05 | Docs: android README/ARCHITECTURE, worker README, ANDROID_PLAN, RESUME, the About credit | S | S13-02 | Updated |
| T-S15-06 | `tests/branding.test.js` (no "Wanderer" in UI strings except About; MIT headers) | XS | S02-02, S03-05 | Test passes |
