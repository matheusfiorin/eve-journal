# Traceability: requirement → spec → tasks → tests

This is the proof table. Every MC, FR, NFR and OPT row in requirements.md appears here with at least one spec, one task
and one test or check. Specs here match requirements.md's spec column and the specs' own **Covers** lines. The audit
script in review/01 checks this mechanically, and review/05 is its re-run after the resolution pass.

| Req | Spec(s) | Tasks | Test / check |
|---|---|---|---|
| MC-01 | S01 | T-S01-02, 03, 06 | `jspace() classes C1–C6, C13, Thera, Drifter, Pochven, Zarzakh from a fixture SDE; excludes 32xxxxxx` |
| MC-02 | S01, S05 | T-S01-03, 06, T-S05-03 | `jspace() classes C1–C6, C13, Thera, Drifter, Pochven, Zarzakh from a fixture SDE; excludes 32xxxxxx`, `avoid Pochven and Thera` |
| MC-03 | S02, S08 | T-S02-02 | `validate rejects unknown enums, long names, too many labels, positions out of range`, `ChainStyle maps every MC-03 state to a stroke` |
| MC-04 | S03 | T-S03-02 | `parse accepts only 6-column rows with a valid id` |
| MC-05 | S01, S03 | T-S01-03, T-S03-05 | `jspace() dest is an array; shipMass and structureTypes present`, `bookmark renders every token; size thresholds; unknown token left as is` |
| MC-06 | S04 | T-S04-03 | `chain.op applies, fans out to subscribed sockets with seq, acks sender, rejects with reasons` (with the existing two-pilot room auth tests) |
| MC-07 | S02, S04 | T-S02-02, T-S04-05 | `caps: 301st system, 601st link, 201st sig in a system, 3,001st sig in the chain, 21st passage, notes over 20 KB, 21st structure`, `snapshot at the caps is under 1 MB and arrives in ≤ 256 KB parts` |
| MC-08 | S02, S08 | T-S02-02 | `validate rejects unknown enums, long names, too many labels, positions out of range` (snap is also checked in S08's interaction test) |
| MC-09 | S02, S05 | T-S02-04, T-S05-02 | `link.add rejects a gate between non-adjacent systems and any wormhole link to Zarzakh`, `overlay leaves base routes identical` |
| MC-10 | S07 | T-S07-02, 08 | `chainPace table`, `/api/live?parts=location,ship skips /online/` |
| MC-11 | S01 | T-S01-03 | `jspace() type attributes read by name, not by id` |
| MC-12 | S02, S04 | T-S02-03 | `home.set sets and clears home` |
| FR-01 | S01 | T-S01-03, 04 | `jspace() classes C1–C6, C13, Thera, Drifter, Pochven, Zarzakh from a fixture SDE; excludes 32xxxxxx`, `/api/market/universe?part=jspace returns 304 on matching ETag` |
| FR-02 | S01 | T-S01-03 | `jspace() type attributes read by name, not by id`, `jspace() dest is an array; shipMass and structureTypes present` |
| FR-03 | S02, S04, S08, S09 | T-S02-03, 04, T-S04-03, T-S08-04, 06, T-S09-01 | `sys.del cascades and skips locked`, `link.add on a live pair is a no-op; second:true adds a second`, room fan-out test, goldens |
| FR-04 | S02, S07 | T-S02-06, T-S07-04, 05, 06, 09 | `infer: D-20 rules in order, one case per row, including shipItem change in k-space and into J-space`, trace replay |
| FR-05 | S02, S09 | T-S02-03, T-S09-01 | `sys.set edits each field; locked rejects move`, system sheet golden and round trip |
| FR-06 | S02, S09 | T-S02-04, 07, T-S09-05 | `link.set sets timeAt and clears inferred; estimated only from room`, `timeLeft for fresh/decaying/eol/critical, estimated flag, untyped link uses longest lifetime`, connection sheet golden |
| FR-07 | S02, S07, S09 | T-S02-04, T-S07-04, T-S09-06 | `pass.add caps at 20 per link and 2,000 per chain, and keeps mass null when unknown`, wiring test, mass bar golden |
| FR-08 | S03, S09 | T-S03-02, 03, T-S09-03 | `parse maps kinds and groups in English, and in RU/FR/DE where fixtures exist`, `merge only upgrades rank; keeps link and notes; missing sigs are removed unless removeMissing is off`, signature goldens |
| FR-09 | S02, S03, S08, S09 | T-S02-05, T-S08-03, T-S09-04 | `sig.set clears link when group leaves Wormhole`, `linked sig label drawn at the link end` |
| FR-10 | S03, S09 | T-S03-05, T-S09-04, 07 | `bookmark renders every token; size thresholds; unknown token left as is`, `bookmark template preview updates live` |
| FR-11 | S02, S04 | T-S02-07, T-S04-07 | `housekeep advances stages by estimate, collapses and removes as FR-11, keeps locked and home, returns nextDue`, `alarm runs timers and due housekeeping, re-arms to the earliest due` |
| FR-12 | S07, S08, S10 | T-S07-04, T-S08-03, T-S10-02 | wiring test, 12-system golden, jump-travel golden |
| FR-13 | S05, S06, S09 | T-S05-02..05, T-S06-08, T-S09-08 | `route through a J-space chain to Jita`, `filters drop EOL/critical/verge/too-small holes`, `chain.route bridge returns the route.chainRoute result`, routes golden |
| FR-14 | S09 | T-S09-02 | `waypoint action calls /api/waypoints with the right body` |
| FR-15 | S08, S11 | T-S11-02..04 | `chainHeat in meta`, `/api/kills caches per system for 5 min and returns ≤ 10`, heat golden |
| FR-16 | S02, S03, S12 | T-S02-05, T-S03-04, T-S12-01, 02 | `struct.set caps 20 per system and 200 per chain`, `parseStructures accepts only structureTypes ids and strips the J-prefix`, `timer paste creates timer.upsert with UTC end` |
| FR-17 | S04, S12 | T-S04-06, T-S12-03 | `rally ping uses system; ping.cancel only from sender`, `rally ping shows on map and expires at 1 h` |
| FR-18 | S01, S09 | T-S01-03, T-S09-01 | system sheet golden (statics) |
| FR-19 | S04, S13 | T-S04-06, T-S13-01 | `push: data-only payload; only to an offline wingmate; chain.link coalesced to one per 5 min; per-kind setting`, `Push renders text locally from data-only payloads; disabled kind posts nothing; missing state gives a generic line` |
| FR-20 | S02, S04, S06 | T-S02-03, T-S04-03, 04, T-S06-03, 04 | `LWW: later seq wins per field; an update with base older than the tombstone is dropped; add brings it back`, `duplicate opId is acknowledged, not re-applied, after hibernation`, `rebase: server ops then pending ops; queue cap and move coalescing` |
| FR-21 | S02, S08 | T-S02-08, T-S08-06 | `layout keeps pinned systems and has no overlaps for a 300-system fixture` |
| FR-22 | S13 | T-S13-02 | Cockpit card golden |
| NFR-01 | S04, S06 | T-S04-08, T-S06-01 | `protocol 2 socket that never sent chain.sync receives no chain frames`, `WingCompatTest: proto 3 state, chain.ops, parted chain.state decode; proto 2 frames still decode against the frozen core.wing.legacy classes` |
| NFR-02 | S04, S07, S11, S13, S15 | T-S04-08, T-S11-04, T-S13-01, T-S15-01 | `logs contain no system ids or names`, data-only push test, privacy checklist |
| NFR-03 | S03, S06, S08 | T-S03-02, T-S06-02, 06, T-S08-00, 08 | `parse 500 rows under 20 ms in Node`, `QuickJS parse of 500 rows < 100 ms`, `delta apply < 16 ms; cold load 300/600 < 500 ms`, macrobenchmark |
| NFR-04 | S07 | T-S07-02, 07, 09 | `chainPace table`, battery delta measurement |
| NFR-05 | S04 | T-S04-01 | `migrate v2→v3 keeps timers, items, statuses, sessions`, `migrate is idempotent on repeated wake` |
| NFR-06 | S04 | T-S04-05 | `32 KB chain.op accepted; 33 KB rejected; other types still 8 KB`, `rate cost is ceil(bytes/8 KB)` |
| NFR-07 | S08, S10, S15 | T-S08-02, 04, 05, 07, T-S10-04 | `contrast ≥ 4.5:1 over the standard theme`, `reduced motion: transitions are instant`, hit tests, TalkBack review, accessible-theme goldens |
| NFR-08 | S02, S03, S05, S06 | T-S02-10, T-S03-02, T-S05-02 | `apply is deterministic and idempotent by opId`, `parse 500 rows under 20 ms in Node`, `overlay leaves base routes identical` (Node suites tests/chain, sigs and route in CI, and android-bundle.test.js) |
| NFR-09 | S01 | T-S01-03, 04 | `jspace document under 150 KB gzipped`, `universe document unchanged by jspace` |
| NFR-10 | S03 | T-S03-01, 02 | `parse maps kinds and groups in English, and in RU/FR/DE where fixtures exist` |
| NFR-11 | S03, S15 | T-S15-06, T-S15-05 | `sigs.js starts with the MIT credit header`, `tests/branding.test.js`, branding checklist |
| NFR-12 | S04, S15 | T-S04-09 | soak figures (storage, CPU, requests a day), cost checklist |
| NFR-13 | S04 | T-S04-08 | reject counter test |
| NFR-14 | S10, S15 | T-S10-01, 05 | goldens, `p95 ≤ 18 ms with 20 breathing links`, motion checklist |
| NFR-15 | S02, S03, S15 | T-S02-10, T-S03-05, T-S15-06 | `package.test.js` lazy-module assertion, `android-bundle.test.js`, CI |
| OPT-01 | S02, S14 | T-S14-01 | `round trip preserves every Echelon field; enum map both ways; lossy import maps unknown status to none` |
| OPT-03 | S04, S14 | T-S14-02, T-S04-04 | e2e chain view |
| OPT-04 | S14 | T-S14-03 | unit |
| OPT-05 | S14 | T-S14-04 | unit |
| OPT-07 | S11 | T-S11-05 | `OPT-07 posts only system names` |
| OPT-09 | S13 | T-S13-03 | golden |
| OPT-02, OPT-06, OPT-08 | — (Won't) | — | Cut in D-28 |
| OPT-10, OPT-12 | — (Won't) | — | Out of scope by D-03 |
| OPT-11 | — (Won't) | — | Out of scope by D-01 |
| OPT-13 | — (Won't) | — | Deferred in D-16's scope |

Two rows cite later-milestone tasks on purpose:
- FR-12 ships instant marker moves at M3 and the animation at M4 (T-S10-02).
- NFR-07 ships its base at M2 and the accessible palette at M4 (T-S10-04).

See requirements.md's header.

## Open questions → resolving task → blocked work
Each resolving task gates only the tasks whose content depends on the answer, listed below. Other tasks in the same spec
do not wait. For example, `parseTimer` does not depend on the client language, and the pace table does not depend on
the tracking default. The audit's stricter rule (every task in the spec waits) is deliberately not adopted.

| Q | Resolved by | Blocks (these tasks depend on the resolver) |
|---|---|---|
| Q-01 statics licence | T-S01-01 | T-S01-03 |
| Q-02 time stages | T-S02-01 | T-S02-02, T-S02-04, T-S02-07 |
| Q-03 ESI J-space kills | T-S11-01 | T-S11-02, T-S11-04 |
| Q-04 tracking default | T-S07-01 | T-S07-03 |
| Q-05 SDE class field | T-S01-02 | T-S01-03 |
| Q-06 pilots' client language | T-S03-01 | T-S03-02 |

## Decisions → requirements
| Decision | Requirements |
|---|---|
| D-01 | NFR-02, NFR-11, NFR-12, OPT-11 |
| D-02 | NFR-08, NFR-03, OPT-03 |
| D-03 | MC-06, MC-12, NFR-05, NFR-12, FR-20, OPT-06, OPT-10 |
| D-04 | NFR-01, FR-17, FR-19 |
| D-05 | MC-01, MC-02, MC-05, MC-09, MC-11, FR-01, FR-02, FR-18 |
| D-06 | MC-03, OPT-01 |
| D-07 | FR-06, FR-11, FR-19, MC-03 |
| D-08 | FR-20, NFR-06, MC-07 |
| D-09 | MC-04, FR-08, FR-09, FR-10, FR-16, NFR-10 |
| D-10 | FR-04, FR-12, NFR-04, MC-10 |
| D-11 | FR-04, FR-07 (superseded by D-20) |
| D-12 | FR-07, OPT-05 |
| D-13 | NFR-03, NFR-07, MC-08, FR-21 |
| D-14 | NFR-09, FR-01, FR-02 |
| D-15 | FR-11, NFR-12 |
| D-16 | FR-13, MC-02, MC-09 |
| D-17 | NFR-07, NFR-11, NFR-14 |
| D-18 | FR-15, NFR-02, OPT-07 |
| D-19 | FR-04, FR-12, NFR-04, MC-10 |
| D-20 | FR-04, FR-07 |
| D-21 | FR-17, FR-19, NFR-01 |
| D-22 | FR-20, NFR-01, NFR-06, MC-07 |
| D-23 | MC-07, NFR-06, NFR-12 |
| D-24 | MC-01, MC-02, MC-05, MC-09, MC-11, FR-01, FR-02, FR-06, FR-07, FR-11, FR-16, FR-19 |
| D-25 | NFR-02, FR-15, FR-19 |
| D-26 | NFR-03 |
| D-27 | FR-11, NFR-12 |
| D-28 | NFR-03, NFR-07, NFR-10, NFR-12 |
| D-29 | FR-10, FR-19 |
| D-30 | NFR-03, NFR-11, NFR-12, NFR-14 |
| D-31 | MC-07, NFR-06, NFR-09, FR-08, FR-16, NFR-10, OPT-01 |
| D-32 | FR-04, FR-06, FR-08, FR-12, NFR-04, NFR-10, MC-11 |
| D-33 | MC-01, MC-02, MC-11, FR-01, FR-02, NFR-09 |
