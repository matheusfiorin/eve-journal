# Traceability: requirement → spec → tasks → tests

This file is the proof table. Every MC, FR, NFR and OPT row in requirements.md appears here with at least one spec, one
task and one test or check. Reviewers validate it (review/).

| Req | Spec(s) | Tasks | Test / check |
|---|---|---|---|
| MC-01 | S01 | T-S01-02, 03, 06 | `jspace() classes … from a fixture SDE`, spot-check fixture |
| MC-02 | S01, S05 | T-S01-03, T-S05-03 | `jspace() classes … Pochven, Zarzakh`, `avoid Pochven and Thera` |
| MC-03 | S02, S08 | T-S02-02, T-S08-02 | `validate rejects unknown enums`, `ChainStyle maps every MC-03 state` |
| MC-04 | S03 | T-S03-02 | `parse accepts only 6-column rows with a valid id` |
| MC-05 | S01, S03 | T-S01-03, T-S03-05 | `jspace() type attributes`, `bookmark renders every token` (`{dir}`) |
| MC-06 | S04 | T-S04-03 | existing two-pilot room auth tests, plus `chain.op applies, fans out…` |
| MC-07 | S02, S04 | T-S02-02, T-S04-05 | `validate rejects … long names`, `caps: 301st system …` |
| MC-08 | S02, S08 | T-S02-02, T-S08-04 | `validate rejects … positions out of range`, interaction test (snap) |
| MC-09 | S02 | T-S02-04 | `link.add rejects a gate between non-adjacent systems and any link to Zarzakh` |
| MC-10 | S07 | T-S07-02 | `chainPace table … cap 12/min` |
| MC-11 | S01 | T-S01-03 | `jspace() type attributes read by name` |
| MC-12 | S02, S04 | T-S02-03 | `home.set` op test |
| FR-01 | S01 | T-S01-03, 04 | pipeline tests, `?part=jspace … 304` |
| FR-02 | S01 | T-S01-03 | `jspace() type attributes` |
| FR-03 | S02, S04, S08, S09 | T-S02-03, 04, T-S04-03, T-S08-04, T-S09-01 | op tests, room fan-out test, goldens |
| FR-04 | S02, S07 | T-S02-06, T-S07-04, 05, 06 | `infer: the D-11 table`, trace replay |
| FR-05 | S02, S09 | T-S02-03, T-S09-01 | `sys.set` tests, system sheet golden and round trip |
| FR-06 | S02, S09 | T-S02-04, 07, T-S09-05 | `link.set`, `timeLeft`, connection sheet golden |
| FR-07 | S02, S07, S09 | T-S02-04, T-S07-04, T-S09-06 | `pass.add` cap, wiring test, mass bar golden |
| FR-08 | S03, S09 | T-S03-02, 03, T-S09-03 | parse and merge tests, signature goldens |
| FR-09 | S02, S03, S09 | T-S02-05, T-S09-04 | `sig.set` clears link on group change |
| FR-10 | S03, S09 | T-S03-05, T-S09-04, 07 | `bookmark renders every token`, template preview test |
| FR-11 | S02, S04 | T-S02-07, T-S04-07 | `housekeep collapses and removes`, alarm test |
| FR-12 | S07, S08, S10 | T-S07-04, T-S08-03, T-S10-02 | wiring test, 12-system golden, jump travel golden |
| FR-13 | S05, S09 | T-S05-02..05, T-S09-08 | route tests, routes golden |
| FR-14 | S09 | T-S09-02 | `waypoint action calls /api/waypoints` |
| FR-15 | S11, S08 | T-S11-02..04 | `chainHeat in meta`, heat golden, kills tab test |
| FR-16 | S03, S12 | T-S03-04, T-S12-01, 02 | parse tests, `timer paste creates timer.upsert` |
| FR-17 | S04, S12 | T-S04-06, T-S12-03 | `rally ping with target fans out`, expiry test |
| FR-18 | S01, S09 | T-S01-03, T-S09-01 | system sheet golden (statics) |
| FR-19 | S04, S13 | T-S04-06, T-S13-01 | `push only to an offline wingmate, per kind setting`, `Push maps chain kinds` |
| FR-20 | S02, S04, S06 | T-S02-03, T-S04-03, 04, T-S06-03, 04 | LWW test, `duplicate opId…`, `ChainQueue … replays in order` |
| FR-21 | S02, S08 | T-S02-08, T-S08-06 | `layout keeps pinned systems…`, tidy test |
| FR-22 | S13 | T-S13-02 | Cockpit card golden |
| NFR-01 | S04, S06 | T-S04-08, T-S06-01 | compat tests in both languages |
| NFR-02 | S04, S07, S11, S15 | T-S04-08, T-S11-04, T-S15-01 | `logs contain no system ids`, privacy checklist |
| NFR-03 | S03, S06, S08 | T-S03-02, T-S06-06, T-S08-08 | parse bench, QuickJS bench, macrobenchmark |
| NFR-04 | S07 | T-S07-02, 07 | pace table, battery measurement |
| NFR-05 | S04 | T-S04-01 | `migrate v2→v3 keeps…`, `idempotent on repeated wake` |
| NFR-06 | S04 | T-S04-05 | cap and rate-limit tests |
| NFR-07 | S08, S10, S15 | T-S08-05, 07, T-S10-04 | hit tests, contrast test, TalkBack review |
| NFR-08 | S02, S03, S05 | T-S02-10 | Node suites run in CI; bundle test |
| NFR-09 | S01 | T-S01-03, 04 | `jspace document under 150 KB gzipped`, `universe document unchanged` |
| NFR-10 | S03 | T-S03-01, 02 | four-language fixtures |
| NFR-11 | S15 | T-S15-01, 05 | branding checklist, About credit |
| NFR-12 | S04, S15 | T-S04-09 | soak storage result, cost checklist |
| NFR-13 | S04 | T-S04-08 | reject counter test |
| NFR-14 | S10, S15 | T-S10-01, 05 | goldens, frame-time check, motion checklist |
| NFR-15 | all | T-S02-10, T-S03-05, T-S15-01 | `package.test.js`, `android-bundle.test.js`, CI |
| OPT-01 | S14 (S02 enum table) | T-S14-01 | round-trip test |
| OPT-02 | S14 | T-S14-02 | extract/place test |
| OPT-03 | S14 (S04 REST) | T-S14-03, T-S04-04 | e2e chain view |
| OPT-04 | S14 | T-S14-04 | unit |
| OPT-05 | S14 | T-S14-05 | unit |
| OPT-06 | S14 | T-S14-06 | worker test |
| OPT-07 | S11 | T-S11-05 | worker test |
| OPT-08 | S14 | T-S14-07 | unit |
| OPT-09 | S13 | T-S13-03 | golden |
| OPT-10, OPT-11 | — (Won't) | — | Recorded in D-03 and D-01 |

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
| D-11 | FR-04, FR-07 |
| D-12 | FR-07, OPT-05 |
| D-13 | NFR-03, NFR-07, MC-08, FR-21 |
| D-14 | NFR-09, FR-01, FR-02 |
| D-15 | FR-11, NFR-12 |
| D-16 | FR-13, MC-02, MC-09 |
| D-17 | NFR-07, NFR-11, NFR-14 |
| D-18 | FR-15, NFR-02, OPT-07 |
