# Task breakdown

**Ids:** `T-Sxx-nn`.

**Sizes:**
- XS is under 1 h
- S is half a day
- M is a day
- L is two to three days

A task is done when its *done when* holds and the spec's checks pass (README, "How to work a spec"). **Deps** lists tasks
that must merge first.

**Parallel lanes for M0:**
- Lane A: S01
- Lane B: S02 → S03
- Lane C: S05, which needs S01's fixture only (T-S01-02)

## S01: J-space and wormhole data
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S01-01 | Resolve Q-01. Vendor `scripts/data/wh-statics.json` with `source`, `licence` and `commit` keys, plus `scripts/data/README.md` | S | — | The file is checked in and its licence recorded. The owner has signed off Q-01 in decisions.md (a new entry if it changed). |
| T-S01-02 | Fixture SDE slice (`tests/fixtures/sde-jspace/`) covering C1–C6, C13, Thera, Drifter, Pochven, Zarzakh and 10 wormhole types | S | — | The fixture loads in the test |
| T-S01-03 | `jspace(sde)` in the pipeline: classes, effects, statics, types by attribute name, size | M | 01, 02 | S01 tests 1–4 pass |
| T-S01-04 | Store and serve the `jspace` doc (`?part=jspace`, ETag/304), plus `jspaceAge` in freshness | S | 03 | Worker test passes. The universe hash is unchanged. |
| T-S01-05 | Android `UniverseCache` entry, plus `jspace.load` in `planners.js`; rebuild the bundle | S | 04 | `android-bundle.test.js` and a Kotlin cache test pass |
| T-S01-06 | Spot-check 20 real systems against the reference values; record them in the fixture | XS | 03 | The fixture test passes on real pipeline output |

## S02: chain.js
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S02-01 | Resolve Q-02 (time stages in game) and update D-07 if needed | XS | — | The answer is recorded |
| T-S02-02 | Model types, enums, `validate()` and the MC caps | S | S01-03 | Validate tests pass |
| T-S02-03 | `apply()` for the sys.* and home.* ops, with LWW, tombstones and opId idempotence | M | 02 | Op tests for sys.* pass |
| T-S02-04 | `apply()` for link.* (MC-09 checks), pass.* and chain.clear | M | 03 | Op tests pass |
| T-S02-05 | `apply()` for sig.* (paste, set, del, undo) and struct.* (S12 shape) | S | 03, S03-02 | Op tests pass |
| T-S02-06 | `infer()` with the D-11 table | S | 02 | One test per row |
| T-S02-07 | `timeLeft()` and `housekeep()` | S | 04 | FR-11 tests pass |
| T-S02-08 | `layout()`, a layered tree with pins and no overlaps | M | 02 | The 300-system fixture test passes |
| T-S02-09 | `snapshot`, `fromSnapshot`, `diffSince`, `view()` (render-ready, with style keys) | S | 04 | Round-trip test passes |
| T-S02-10 | Random-op property test (10,000 ops in under 1 s); add `chain.js` to `pages.yml` | S | 05 | Acceptance holds. `package.test.js` passes. |

## S03: sigs.js
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S03-01 | Collect real scanner pastes in EN, RU, FR and DE (owner, or a client in each language) as fixtures | S | — | Four fixture files exist |
| T-S03-02 | `parse()` with the dictionary and the unsupported-language flag | M | 01 | Parse tests pass |
| T-S03-03 | `merge()` with ranks and lazy delete | S | 02 | Merge tests pass |
| T-S03-04 | `parseStructures()` and `parseTimer()` | S | — | Tests pass |
| T-S03-05 | `bookmark()` tokens and size thresholds; the MIT credit header; `pages.yml` | S | S01-03 | Golden strings pass |

## S04: room protocol 3
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S04-01 | Migration step 3 (all chain tables, including `chain_structs`), `SCHEMA_VERSION = 3`, `PROTOCOL = 3` | S | — | Migrate tests pass with protocol 2 data |
| T-S04-02 | The worker build imports `chain.js` (check that wrangler bundles a module outside `worker/`; if not, re-export it from `worker/chain.js`) | XS | S02-02 | Worker builds in CI |
| T-S04-03 | Lazy load, `chain.op` apply, write-through, fan-out, rejections, opId memory | M | 01, 02, S02-05 | Op tests pass |
| T-S04-04 | `chain.sync` (ops since, or a full state), the `state` summary, `/api/wing/chain` | S | 03 | Sync tests pass |
| T-S04-05 | Caps, rate-limit accounting, `CHAIN_DISABLED` switch | S | 03 | Cap and limit tests pass |
| T-S04-06 | Ping `target` and the rally/alert kinds; push kinds with per-pilot settings | S | 03 | Ping and push tests pass |
| T-S04-07 | Alarm: earliest of timers and housekeeping; housekeeping ops with `by: 0` | S | 03, S02-07 | Alarm test passes |
| T-S04-08 | Protocol 3 fixtures in `wingcompat.test.js`; log-privacy test; reject counters | S | 03 | Compat and privacy tests pass |
| T-S04-09 | Soak test: 2 sockets × 5,000 ops, storage under 2 MB; update the `worker/README.md` protocol table | S | 04–07 | Result recorded in the PR |

## S05: routing
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S05-01 | Read and document `graph()`/`paths()` internals in a comment; add a base-route bench baseline | XS | — | Baseline recorded |
| T-S05-02 | `overlay()` with extra adjacency | M | 01, S01-02 | Base routes are identical. The J-space route test passes. |
| T-S05-03 | `edge` and `weight` options; `chainFilter()` | S | 02 | Filter tests pass |
| T-S05-04 | `nearestBy()` for hubs, Thera, Turnur and EVE-Scout | S | 02 | Tests pass |
| T-S05-05 | `chain.route` in `planners.js`; bundle | S | 03, 04, S06-02 | Bundle test passes |

## S06: Android client
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S06-01 | `WingProtocol` protocol 3 types and ping kinds; `WingCompatTest` fixtures | S | S04-08 | Compat test passes |
| T-S06-02 | Bridge API in `planners.js` (`chain.*`, `sigs.*`) and `ChainModels.kt` decoding `view()` | M | S02-09, S03-03 | Decode test passes; 300/600 in under 300 ms |
| T-S06-03 | `ChainRepository`: StateFlow, optimistic submit, echo reconcile, rollback | M | 01, 02 | Repository tests pass |
| T-S06-04 | `ChainQueue` file persistence; replay after sync; offline snapshot and banner state | S | 03 | Queue tests pass |
| T-S06-05 | `chain` feature flag and settings toggle | XS | — | The flag hides and shows the feature |
| T-S06-06 | QuickJS parse benchmark (500 rows under 100 ms) | XS | 02 | Recorded |
| T-S06-07 | Two-client end-to-end check (emulator and Node client) | S | 04 | Acceptance holds |

## S07: auto-mapping
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S07-01 | Resolve Q-04 (tracking default) | XS | — | Recorded |
| T-S07-02 | `chainPace()` mode in `LivePace`, with the cap | S | — | Pace table test passes |
| T-S07-03 | Per-pilot tracking setting and the top-bar toggle | XS | S08-03 | Setting test passes |
| T-S07-04 | Wire location changes to `chain.infer`; gate and wormhole ops; ship mass lookup | M | 02, S06-03 | Wiring tests pass |
| T-S07-05 | The "ask" toast (20 s) for filaments and unknown bridges | S | 04 | Test and golden pass |
| T-S07-06 | Replay test from a recorded 30-jump trace | S | 04 | Expected chain produced |
| T-S07-07 | Battery measurement over 30 minutes of mapping | XS | 04 | Under 4%, recorded in the PR |

## S08: map screen
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S08-01 | `ChainFeature`, `Registry` entry, `ChainScreen` scaffold, empty state, offline banner | S | S06-05 | Goldens: empty, offline |
| T-S08-02 | `ChainStyle`: every MC-03 state to a stroke and colour, in both themes; contrast unit test | S | — | Style tests pass |
| T-S08-03 | `ChainCanvas`: nodes, edges, labels, LOD, pilot badges, home marker; `TextMeasurer` cache | L | 02, S06-02 | 12-system golden |
| T-S08-04 | Gestures: pan, zoom, tap, long-press menus, drag with snap and batched move, double-tap to fit | M | 03 | Interaction tests pass |
| T-S08-05 | `ChainHitTest` spatial grid, 48 dp targets | S | 03 | Hit tests pass |
| T-S08-06 | Search, tidy (`chain.layout`), clear-chain confirmation | S | 04, S02-08 | Tests pass |
| T-S08-07 | Semantics descriptions and the list view | S | 03 | TalkBack review; list golden |
| T-S08-08 | Macrobenchmark at 150/300 (p95 ≤ 18 ms) | S | 04 | Recorded |

## S09: sheets, signatures, routes
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S09-01 | System sheet overview: statics, edit fields, lock, external links | M | S08-03 | Golden passes; round trip |
| T-S09-02 | Waypoint actions through `/api/waypoints` | S | 01 | Fake-backend test passes |
| T-S09-03 | Signatures tab: list, paste preview, apply, swipe delete, undo snackbar | M | 01, S06-02 | Goldens; preview counts test |
| T-S09-04 | Link signature to connection; copy bookmark name | S | 03 | Tests pass |
| T-S09-05 | Connection sheet: type, wh picker, K162 destination, mass, time, size, save mass, time left | M | S08-03 | Golden; round trip |
| T-S09-06 | Mass bar and the passages list with mass edit | S | 05 | Golden passes |
| T-S09-07 | Chain settings: lazy delete, bookmark template preview, kinds, push kinds | S | 03 | Tests pass |
| T-S09-08 | Routes sheet with filters and set-as-route (M4) | M | S05-05 | Golden and route test pass |

## S10: motion and accessibility
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S10-01 | `ChainMotion` clock; appear, draw-in, collapse, tidy transitions | M | S08-04 | Goldens; pause test |
| T-S10-02 | Pilot jump travel and the EOL/critical breathing | S | 01 | Goldens at t0 and t½ |
| T-S10-03 | Paste glow, undo ring, rally ripple; haptics map | S | 01, S09-03 | Goldens |
| T-S10-04 | Accessible theme (dashes, icons, Okabe-Ito) and the reduced-motion path for every row | S | S08-02 | Goldens; contrast test |
| T-S10-05 | Frame-time check with 20 breathing links | XS | 02 | Recorded |

## S11: kills
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S11-01 | Resolve Q-03 (one ESI call) | XS | — | Recorded. A new D-entry if the fallback is used. |
| T-S11-02 | `activity.js` keeps J-space; `chainHeat` in meta | S | 01 | Tests pass |
| T-S11-03 | Heat ring in the canvas | XS | S08-03, 02 | Golden passes |
| T-S11-04 | Kills tab: zKillboard plus ESI killmail detail, 5-minute cache | M | S09-01 | Tests and golden pass |
| T-S11-05 | OPT-07 Discord chain kills (optional) | S | 02 | Test passes |

## S12: structures and pings
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S12-01 | Structures tab: paste, list, edit | S | S02-05, S03-04, S09-01 | Golden passes |
| T-S12-02 | Timer paste to `timer.upsert` (kind `structure`) | S | 01 | Test passes |
| T-S12-03 | Rally and alert from the node menu; badge, expiry; notification action | S | S04-06, S08-04 | Tests and golden pass |

## S13: notifications and Cockpit
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S13-01 | Push kinds to the `chain` channel; deep link `echelon://chain` | S | S04-06 | Tests pass |
| T-S13-02 | Cockpit `ChainCard` | S | S06-03 | Golden passes |
| T-S13-03 | OPT-09 PiP and widget line (optional) | S | 02 | Golden passes |

## S14: optional
One task per row of S14: T-S14-01 (OPT-01) to T-S14-07 (OPT-08). Each is size S or M and depends only on M2.

## S15: rollout and release
| Id | Task | Size | Deps | Done when |
|---|---|---|---|---|
| T-S15-01 | Add the checklists to the PR template, or keep them in S15 and link them from each PR | XS | — | Done |
| T-S15-02 | R1 deploy and a 48 h watch | XS | S04 all | Reject counts normal |
| T-S15-03 | R2 release v0.3.0 | XS | M2 | Release published |
| T-S15-04 | R3 v0.4.0 and R4 v0.5.0 | XS | M3, M4 | Released |
| T-S15-05 | Docs: android README/ARCHITECTURE, worker README, ANDROID_PLAN, RESUME, About credit | S | M4 | Updated |
