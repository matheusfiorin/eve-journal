# Review 03: grounding against the codebase

**Reviewer:** an independent read-only agent (Sonnet), 1 Dec 2026, run against `main` at 0304702.

**Method.** The reviewer checked every concrete claim the plan makes about existing code, with grep, and gave file:line
evidence. Paths below are relative to the repo. `K` is `android/app/src/main/java/com/echelon/eve`.

## Findings that changed the plan
| # | Claim in the draft | Verdict | Evidence | Resolution (where) |
|---|---|---|---|---|
| G-01 | `fly/live/*` detects location changes | WRONG | `fly/live` holds only `LiveScreen.kt`. Change detection is `changes(prev,next)` in `K/fly/cockpit/CockpitLogic.kt`, and the poller is `K/fly/cockpit/CockpitLive.kt`. | S07 files and design updated |
| G-02 | `WingNotifier` is in `core/wing` | WRONG | It is `K/wing/WingNotifier.kt`. The channels are in `K/core/push/Push.kt` (`wing`, `wing_updates`). | S12, S13 updated |
| G-03 | A timer kind `structure` may exist | WRONG (new) | `TimerKind` (`fly/timers/Timers.kt:14`) has sleeper, gas, mining, despawn, cyno, generic. The room accepts any kind string up to 32 characters. | S12: add to `TimerKind`; the room needs no change |
| G-04 | `Haptics.alert` | WRONG | `ui/motion/Haptics.kt` has select, tick, confirm, reject, heavy, gestureEnd, plus `HapticMoment`. | S10: use `heavy`, or `HapticMoment.Ping` |
| G-05 | A route bench exists | WRONG | `tests/route.test.js` has no timing. `paths()` already takes `weight`. | S05 reworded; T-S05-01 creates the bench |
| G-06 | A macrobenchmark module exists | WRONG | `settings.gradle.kts` has only `:app`. | New task T-S08-00 creates `:benchmark`; NFR-03 is verified there |
| G-07 | `fit.js` gives ship mass | WRONG | `fit.js` has no mass logic. | S01 adds ship type mass to the jspace doc (a `shipMass` table from the SDE `types.mass` field, ships only) |
| G-08 | `UniverseCache` "gains a second entry" | WRONG as written | `Caches.kt:43-52`: `put()` deletes every `universe-*` file. | S01: a separate `JspaceCache` with the prefix `jspace-` |
| G-09 | "The Cockpit foreground service" | WRONG | The only foreground service is `TimerService`. `CockpitLive` polls only while a screen is started (`CockpitRoute.kt:52`). | D-19 supersedes part of D-10: a new `ChainTrackingService` (foreground, `specialUse`) |
| G-10 | Clone station is known after a pod death | WRONG | `/api/live` returns `{system, station, structure, shipType, shipItem, shipName, online, at}`. No clone data. | D-20 supersedes part of D-11: a capsule heuristic, no clone rule |
| G-11 | Pings need `target:{system}` | WRONG | `ping` already has a top-level `system` (wingroom.js:266; Kotlin `WingPing.system`). | D-21 supersedes part of D-04: reuse `system`; only the new kinds are added |
| G-12 | 50-op batches fit in `MAX_MESSAGE` | RISK | The inbound cap is 8192 characters (wingroom.js:349). | D-22: `chain.op` may be up to 32 KB; clients chunk; the rate cost is weighted |
| G-13 | J-space heat by extending `keep()` in activity.js | INCOMPLETE | `keep` comes from `empire(env)` (index.js ~1133). It selects region-1 systems with sec > 0. | S11 and T-S11-02 change `empire()` and its callers |
| G-14 | `echelon://chain` deep link | NEW work | Only `auth/callback` is filtered (AndroidManifest.xml:39, MainActivity.kt:85). | S13: an intent-filter, MainActivity routing, and a new `PushText.open` value |
| G-15 | The worker might not bundle `../chain.js` | WRONG (it can) | The worker already imports `../auth.js`, `../model.js`, `../orders.js`. | T-S04-02 reduced to a check |
| G-16 | `package.test.js` covers `chain.js`/`sigs.js` | MISLEADING | It walks only modules reachable from index.html. | S15 and T-S02-10: add an explicit assertion for lazy root modules |
| G-17 | `WingCompatTest.kt` fixtures | DETAIL | It diffs against the `core.wing.legacy.*` classes. | T-S06-01: freeze the protocol 2 legacy classes and add protocol 3 to the current ones |
| G-18 | `jspaceAge` in freshness | CONFIRMED pattern | `universeAge` exists at index.js:818. | No change needed |

## Confirmed claims (no change)
- Paths under `core/wing`, `core/js`, `core/cache`, `core/push`, `nav`, `fly/cockpit` (LivePace), `wing/WingSettings.kt`
  (`shareStatus`), `plan/haul/HaulRoute.kt` (5-minute cache).
- route.js functions graph, paths, leg, hops and nearest.
- planners.js `api` entries.
- market-pipeline.mjs `universe()` with the `< 31000000` filter.
- wingroom.js constants: PROTOCOL 2, SCHEMA_VERSION 2, MAX_MESSAGE 8192, MAX_ITEMS 50, RATE_MAX 40 per 10 s, and the
  PING_KINDS list.
- wingroom.js mechanisms: the `migrate()` steps with the length check, `schedule()`/`alarm()`, the status frame and the
  push path.
- `/api/market/universe` ETag (`"u-<version>"`) and 304 handling.
- `/api/live` 5 s cache and 30-a-minute rate limit; `/api/waypoints`; the `LOGGED` set.
- `activity.js` `lastHour`; `alerts.js` exports.
- All the cited test files; the Paparazzi `verifyPaparazziDebug` task; Coil.

## Not verifiable from code
- The outbound Durable Object WebSocket frame limit (about 1 MB is documented by Cloudflare). S04 keeps `chain.state` at
  512 KB or less and chunks above that.
- Q-03 (ESI `system_kills` covering J-space).
- ESI per-token limits at the 6 s pace.
