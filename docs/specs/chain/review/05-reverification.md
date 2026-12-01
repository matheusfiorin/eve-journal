# Review 05: re-verification of the revised plan

Verifier: independent final pass, 1 Dec 2026. Judged from README, requirements, decisions (D-01..D-30), S01-S15, tasks and
traceability. review/04-resolution.md was used only as an index. Nothing but this file was edited.

## Verdict
**Ready to implement with 1 real defect and a short list of fixes.** Of 63 findings (CX-01..45, G-01..18):
- 60 RESOLVED, 2 ACCEPTED-AS-IS (CX-45, G-18), 1 OPEN (G-08, minor: stale D-14 with no status line).
- 8 new issues. One matters (N-01: the snapshot-size bound in D-23 does not hold for the passage cap). The rest are minor
  text conflicts or missing pieces.
- The audit still shows 6 intentional flags, and their justification is written in requirements.md for FR-12 and NFR-07,
  but **not** in traceability.md, and not for the Q resolvers in either file (N-07).

Stale-term grep (all docs except review/): `target: {system}` remains only in D-04's body (status line says superseded by
D-21). `mapLocationWormholeClasses`, `31000000 and above`, `24 h` delete-wins, `500 opIds`, `Cockpit foreground`, `every 15
minutes`, `UniverseCache gains` remain only in the bodies of D-04/D-05/D-08/D-10/D-15, which carry "partly superseded" status
lines, **except D-14** (see G-08). `cloneSystem`, `Haptics.alert`, `fit.js`, `50 passages`, `35825`, `core/wing/WingNotifier`
and `chain.rally` (only as "no such push") are gone. `fly/live/*` appears once in S07, as the correct place for display names.

## Findings table
| Id | Status | Evidence |
|---|---|---|
| CX-01 | RESOLVED (but see N-01) | D-23, MC-07 (requirements.md:40) per-chain caps; `chain.state` in 256 KB parts; S04 test "snapshot at the caps is under 1 MB" |
| CX-02 | RESOLVED | D-22 causal tombstones (`base`), "add brings it back"; S02 op header and LWW test; D-08 status line points to D-22; FR-20 text |
| CX-03 | RESOLVED (see N-05) | D-22 32 KB `chain.op`, chunks of 100 rows, rate cost; S04 "32 KB accepted; 33 KB rejected"; S09:22 |
| CX-04 | RESOLVED | D-20 rule 4 "(CX-04: the old 'ship before and after' clause is removed)"; D-11 marked Superseded |
| CX-05 | RESOLVED | D-20 rule 2 (`shipItem` change gives none or ask), "no clone data", no scope; `cloneSystem` absent everywhere |
| CX-06 | RESOLVED | MC-02, MC-09 (requirements.md:35,42); D-24 Zarzakh; S02 test "gates to Zarzakh allowed"; T-S01-02/06 |
| CX-07 | RESOLVED | S01 design reads JSONL field, "T-S01-02 records which (Q-05)"; D-24; D-05 status line "partly superseded by D-24" |
| CX-08 | RESOLVED | MC-01 "31000000 to 31999999"; S01 "Abyssal 32xxxxxx excluded"; T-S01-02 fixture has a 32xxxxxx id |
| CX-09 | RESOLVED | `decaying` in MC-03, S02 Link enum, D-24, README glossary, S09:34, T-S02-02 (but see N-03 for S10) |
| CX-10 | RESOLVED (see N-06) | D-24 "D-07's claim ... withdrawn"; teardown.md:98 says the CSS names do not map one-to-one |
| CX-11 | RESOLVED | D-25 data-only FCM and `/api/kills` via Worker; NFR-02 names D-25; S11 "The device never contacts zKillboard"; S13 |
| CX-12 | RESOLVED | D-26 view deltas, budgets in NFR-03 and S06; S02 `applyView`; T-S06-02 |
| CX-13 | RESOLVED | D-22 Replay (rebase, per-op rejection, 500-op cap); S06 Repository; S06 tests |
| CX-14 | RESOLVED | D-22 "one mechanism: `chain_ops.op_id` ... 1,000 rows"; S04 test "after hibernation"; D-08 marked |
| CX-15 | RESOLVED | D-20 Duplicates, `second: true`; S02 `link.add`; S07 Duplicates; S09 "Add another connection" |
| CX-16 | RESOLVED | D-22 Subscription; S04 `chain.sync` "subscribes the socket"; S04 test for a protocol 2 socket |
| CX-17 | RESOLVED | D-27 `due` columns and indexed reads; S04 schema and Housekeeping; T-S04-07; D-15 marked |
| CX-18 | RESOLVED | D-19 (battery as a delta, 3 points); S07 test "service starts and stops"; NFR-04. Play justification not mentioned (minor, accepted) |
| CX-19 | RESOLVED | D-21 reuses `system`, no `target`, no `chain.rally` push; S04, S12, FR-17, FR-19; D-04 status line |
| CX-20 | RESOLVED | D-22 "summary is `chain: {seq, systems, links}`"; S04 `state` bullet |
| CX-21 | RESOLVED | D-24 "Unknown lifetime"; S02 `timeLeft` and test "untyped link uses longest lifetime" |
| CX-22 | RESOLVED in S01/S03 (see G-08 note) | S03 `parseStructures` uses `structureTypes`; no `35825` anywhere; D-09 body still says "fixed Upwell list" with no status line |
| CX-23 | RESOLVED in S01/S03 | D-24 Structure types incl. Metenox; S01 `structureTypes`; T-S01-02 fixture "including a Metenox" |
| CX-24 | RESOLVED | S09:21-26: Android 12 toast, no "copied" snackbar on API 33+ (clipboard JSON part moot, OPT-02 cut) |
| CX-25 | RESOLVED | D-19 `parts=location,ship`, online once a minute; T-S07-08; MC-10 |
| CX-26 | RESOLVED | NFR-04 "6 s (never more than 12 calls a minute)"; S07 cap 12 |
| CX-27 | RESOLVED | NFR-03, NFR-14, D-30, S08 test, S10 acceptance, T-S08-08 all use 18/25 ms |
| CX-28 | RESOLVED | D-20 Inputs "Tracking is a per-pilot setting"; S07 `chain.tracking` per pilot |
| CX-29 | RESOLVED | S04 lists 8 tables; D-22 "`chain_ops` is room-wide". D-03 body still lists 5 tables, no status line (hygiene, N-08) |
| CX-30 | RESOLVED | FR-19, D-29, S04 push bullets (home end, 1 per 5 min) |
| CX-31 | RESOLVED (see N-02) | D-29, README glossary, FR-19 "about to collapse (under 1 h)" |
| CX-32 | RESOLVED | FR-17 "until the sender cancels, the receiver acks 'can't', or 1 h passes" = S12 |
| CX-33 | RESOLVED | T-S04-02 "Import `../chain.js` ... (the worker already imports root modules)" |
| CX-34 | RESOLVED | T-S05-05 pure `chainRoute` (deps 03, 04); bridge is T-S06-08 (M1, deps S05-05) |
| CX-35 | RESOLVED | FR-02 `dest[]`; S01 `types[name] = [dest[], ...]` and grouped `classes`; S09 K162 chooser; T-S01-02 multi-destination type |
| CX-36 | RESOLVED | OPT-01 row in requirements.md; S14 text and test "lossy import maps unknown status to none" |
| CX-37 | RESOLVED | OPT-13 (Won't) |
| CX-38 | RESOLVED | OPT-12 (Won't) |
| CX-39 | RESOLVED | NFR-07 M2; D-28; S08 "Reduced motion and contrast at M2"; T-S08-02/04/05/07 |
| CX-40 | RESOLVED | D-28 Text; S08 Text bullet |
| CX-41 | RESOLVED | D-28 Hit-testing; S08; T-S08-05 "linear scan" |
| CX-42 | RESOLVED | FR-08, NFR-10 (EN Must, RU/FR/DE Should); D-28; Q-06; S03 |
| CX-43 | RESOLVED | OPT-02/06/08 Won't in requirements.md, traceability.md, S14, D-28. README M5 line is stale (N-04) |
| CX-44 | RESOLVED | NFR-12 figures; D-30 Cost; T-S04-09 |
| CX-45 | ACCEPTED-AS-IS | D-20 "Known limitation (CX-45)" with `inferred` hint and `link.split` |
| G-01 | RESOLVED | S07 Where the code lives: `CockpitLive.kt`, `CockpitLogic.kt` `changes()` |
| G-02 | RESOLVED | S12 and S13 use `wing/WingNotifier.kt`, `core/push/Push.kt` |
| G-03 | RESOLVED | S12 `TimerKind.structure` in `fly/timers/Timers.kt`; T-S12-02 |
| G-04 | RESOLVED | S10 table uses `Haptics.confirm/tick/heavy`; `Haptics.alert` absent |
| G-05 | RESOLVED | S05 "There is no route bench yet"; T-S05-01 |
| G-06 | RESOLVED | T-S08-00 `:benchmark`; S08 Files; NFR-03 verification names it |
| G-07 | RESOLVED | S01 `shipMass`; S07 `pass.add` uses it; S14 OPT-05; FR-02. `fit.js` absent |
| G-08 | OPEN (minor) | S01:35 uses a separate `JspaceCache`, but **D-14 (decisions.md:255) still says "UniverseCache gains a second entry" and its status is plain "Accepted"**. Add "partly superseded by S01 (G-08)" or a D-entry |
| G-09 | RESOLVED | D-19 `ChainTrackingService`; S07; T-S07-09; NFR-04; D-10 status line |
| G-10 | RESOLVED | D-20 Inputs; S07 |
| G-11 | RESOLVED | D-21; S04; S06; S12 |
| G-12 | RESOLVED | D-22 32 KB, weighted rate cost; S04; T-S04-05; NFR-06 |
| G-13 | RESOLVED | S11 `chainKeep` next to `empire()`; T-S11-02 |
| G-14 | RESOLVED | S13 Deep link (intent-filter, `MainActivity`, `PushText.open`); T-S13-01 |
| G-15 | RESOLVED | T-S04-02 reduced to an import; S04 Scope |
| G-16 | RESOLVED | S02 Files, S15 Tests, T-S02-10, NFR-15 |
| G-17 | RESOLVED | S06 test and T-S06-01 (frozen `core.wing.legacy`) |
| G-18 | ACCEPTED-AS-IS | Confirmed pattern; S01 adds `jspaceAge` next to `universeAge` |

OPEN items: **G-08** only (D-14 body/status). CX-22/23 and CX-29 are resolved in the live specs but share the same
hygiene gap in D-09 and D-03 (N-08).

## New issues
| Id | Sev | Where | Problem | One-line fix |
|---|---|---|---|---|
| N-01 | major | decisions.md:420 (D-23), S04:79, requirements.md:40 (MC-07), tasks.md T-S04-05 | The bound "snapshot at the caps under 1 MB (0.8 MB estimated)" cannot hold. 600 links x 20 passages = 12,000 passages at ~100 B is ~1.2 MB alone. With sigs (~0.45 MB), links, systems and structs the total is about 1.9 MB. The cap test would fail. NFR-12's "< 2 MB storage" is also at risk at the caps. | Add a per-chain passage cap (for example 2,000), or raise the bound to ~2.5 MB (10 parts of 256 KB) and say so in D-23, MC-07, S04 and T-S04-05 |
| N-02 | minor | S03:35 vs S03:37 | `{mass}` is defined twice: "total mass in Gt" and "Destab or Crit". D-29 (decisions.md:519) uses the second meaning only. | Rename the total-mass token (for example `{gt}`) or drop the Gt line, and keep one definition |
| N-03 | minor | S10:25-29 (accessible theme and motion table), S08 ChainStyle | The new `decaying` stage has no style anywhere: the accessible dash list covers only EOL and critical, so decaying cannot be told from fresh. MC-03's "style test maps every state" will force a choice, but no spec says what. | Give decaying a dash (for example `20,4`) in S10 and a stroke colour in S08's ChainStyle line |
| N-04 | minor | README.md:38 (M5 row) | Still lists "copy/paste ... audit log", which are Won't (OPT-02, OPT-06, D-28). | Change to "Export/import, web view; docs, goldens, signed release" |
| N-05 | minor | S02:42 (`sig.paste`), S09:22-23, no 200-row test | D-22 chunks pastes into several ops of 100 rows, but S09 says Apply "sends one `sig.paste` op", and `sig.paste` has no way to carry the removal set once across chunks. CX-03's 200-row test is missing. | Define `sig.paste` as `{sys, rows, removed?}` with `removed` only on the last chunk; add a test with a 200-row paste |
| N-06 | minor | S14:9 (OPT-01) | CX-10 asked for the explicit time-stage export mapping. S14 only says "Wanderer's integer enums (D-06)". `decaying` has no Wanderer bucket. | Add the mapping (`fresh`, `decaying`, `eol`, `critical` to Wanderer `time_status`) to S14 and a test row |
| N-07 | minor | traceability.md (header, Q table at :69), requirements.md | The six intentional audit flags are justified in requirements.md:21-25 for FR-12 and NFR-07 only. traceability.md has no sentence for them (FR-12 row cites T-S10-02, NFR-07 row cites T-S10-04 silently). The Q-01/04/05/06 acceptance ("other tasks in the spec need not wait") appears only in review/04. | Add two lines above/below the Q table and the trace table: "FR-12 and NFR-07 cite later tasks on purpose (staged, see requirements.md)" and "A Q resolver blocks only the tasks listed here; other tasks in the spec do not wait on it (for example `parseTimer` does not need the client language)" |
| N-08 | minor | decisions.md:51 (D-03), :167 (D-09), :255 (D-14) | The "body is never edited" rule needs a status line when a later entry replaces text. D-03 (5 tables, `chain_log` for OPT-06, all keyed by chain), D-09 ("fixed Upwell list", "four-language dictionary") and D-14 (`UniverseCache`) have none. | Add "(Accepted; partly superseded by D-22 / D-24, D-28 / S01)" to the three headings |

No task id referenced in a spec, requirement or decision is missing from tasks.md. No task depends on a later milestone
(checked by audit check 3). Pace (6 s, 12 a minute), frame budgets (18/25 ms), push throttle (1 per 5 min), 32 KB/8 KB
limits, 500-op queue, 1,000-row `chain_ops`, 256 KB parts, 100-row chunks and 50-op batches agree across D-19..D-30,
requirements and S02-S09.

## Audit run (`audit2.py`)
```
RESULTS
check 1 | Ids requirements <-> traceability | items=62 | failures=0 | PASS
check 2 | Spec agreement (req / trace / Covers) | items=62 | failures=0 | PASS
check 3 | Tasks, deps, cycles, milestones | items=210 | failures=2 | FAIL
check 4 | Quoted tests found in cited spec Tests | items=79 | failures=0 | PASS
check 5 | Decisions exist; Serves = trace table | items=379 | failures=0 | PASS
check 6 | Must reqs with automated verification | items=38 | failures=0 | PASS
check 7 | Open questions resolved before blocked spec | items=6 | failures=4 | FAIL
counts: req=62 trace=62 specs=15 tasks=98 (S14 synthesized 7) decisions=30 questions=6
```
The six flags are the intended ones: check 3 `[3m]` FR-12 (cites T-S10-02) and NFR-07 (cites T-S10-04); check 7 Q-01, Q-05,
Q-06 and Q-04 (resolver does not gate every task in its spec). No new failure class appeared. Informational lines remain
(`[5i]` Serves/row mismatches in both directions such as D-01 to NFR-02 and OPT-02 to D-28, and `[6i]` NFR-08 and NFR-15
verified by "CI"). Justification check: written for FR-12 and NFR-07 in requirements.md only; the Q flags and the
traceability side are not written (N-07).
