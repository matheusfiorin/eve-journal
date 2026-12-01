# Review 04: resolution log

Every finding from reviews 01–03 is listed here with what changed. The changes went into the documents themselves. New
decisions are D-19 to D-30 in decisions.md; older entries keep their text and get a "partly superseded" status line.

## How the review was run (cost and quality)
| Pass | Agent | Model | Context given | Why this mix |
|---|---|---|---|---|
| Draft | main session | Opus | full teardown, codebase reads | The author holds the full context, so no extra agent was needed |
| 01 Coverage proof | general-purpose | Sonnet | the plan only | A mechanical check (it wrote a script), so a cheaper model is enough |
| 02 Contradiction analysis | general-purpose | Opus | the plan, agent rules, and spot checks of code | Adversarial reasoning and EVE domain knowledge need the strongest model |
| 03 Codebase grounding | Explore (read-only) | Sonnet | the plan and the repo | Grep-heavy verification, with no writes |
| 05 Re-verification | general-purpose | Sonnet | the revised plan and reviews 01–03 | Confirms the fixes, runs the audit again, looks for regressions |

The three reviews ran in parallel and did not share context, so their findings are independent.

## Coverage proof (review 01)
| Finding | Resolution |
|---|---|
| 13 spec-column mismatches | requirements.md rewritten. The spec columns are now the union of the three sources, and Covers lines were fixed in S02, S03, S05, S08, S09, S13. The re-run of check 2 passes. |
| T-S05-05 (M0) depended on T-S06-02 (M1) | `chainRoute` is now a pure function in route.js (M0). The bridge moved to T-S06-08 (M1). |
| Lane note backwards | README and tasks.md now give the order S03, then S02. |
| 5 ops without a named test | S02 Tests list `home.set`, `sys.set`, `link.set`, `pass.add`, `sig.set`, `struct.set`, `link.split`. |
| D-01 and D-03 Serves incomplete | Serves lines extended. |
| NFR-11 checked by review only | `tests/branding.test.js` (D-30, T-S15-06). |
| Open questions not gating their tasks | Dependencies added: T-S02-02/04/07 on T-S02-01, T-S07-03 on T-S07-01, T-S11-02/04 on T-S11-01, T-S03-02 on T-S03-01, T-S01-03 on T-S01-01/02. traceability.md now has the Q table. **Accepted:** the audit's stricter rule (every task in the spec waits) is not adopted. For example, `parseTimer` does not depend on the client language. |
| Nothing advanced a link to critical (FR-19, FR-11) | D-24: housekeeping emits `link.set {time, estimated:true}`, tested in S02 and S04. |
| FR-09, FR-10, FR-01, FR-03, FR-14, FR-16, FR-17, FR-08 thin | FR-09: sig label on links (S08). FR-10: every token defined (S03). FR-01: shattered rule (D-24). FR-03: add-system picker over `chain.search`. FR-14: own pilot plus follow mode. FR-16: struct ops in S02 and caps in MC-07. FR-17: `ping.cancel` (D-21). FR-08: 10 s default in S09. |
| Staged milestones (FR-12 at M3/M4, NFR-07 at M2/M4) | **Accepted.** Documented in requirements.md's header. The trace rows cite the later polish tasks on purpose. |

## Contradiction analysis (review 02)
| Id | Severity | Resolution |
|---|---|---|
| CX-01 | blocker | D-23: per-chain caps, a snapshot ≤ 0.8 MB at the caps, `chain.state` in parts ≤ 256 KB. `chain.clear` bumps the epoch. Tests in S04. |
| CX-02 | blocker | D-22: causal tombstones (`base` seq), and adds bring entities back. |
| CX-03 | major | D-22: `chain.op` up to 32 KB, pastes in chunks of 100 rows, weighted rate cost. |
| CX-04, CX-05 | major | D-20 replaces D-11. The ship-before-and-after clause is removed. A `shipItem` change gives none (known space) or ask (J-space). There is no clone rule and no new scope. |
| CX-06 | major | D-24: Zarzakh gates allowed, wormholes rejected. Checked in T-S01-06. |
| CX-07 | major | D-24 and Q-05: the class comes from the JSONL SDE field if present. T-S01-02 records which. |
| CX-08 | major | D-24 and MC-01: 31000000–31999999 only; the fixture includes a 32xxxxxx id. |
| CX-09, CX-10 | major | D-24: `decaying` stage added; the claim about Wanderer's time4 withdrawn. Q-02 stays for critical. |
| CX-11 | major | D-25: data-only FCM payloads, and zKillboard through the Worker (`/api/kills`). |
| CX-12 | major | D-26: view deltas over the bridge, with budgets (delta < 16 ms, cold < 500 ms). |
| CX-13, CX-14 | major | D-22: rebase replay, per-op rejection, a 500-op queue cap; idempotence on `chain_ops.op_id` survives hibernation. |
| CX-15 | major | D-20: `link.add` on a live pair is a no-op; `second: true` is explicit; `link.split` added. |
| CX-16, CX-20 | major/minor | D-22: only sockets that sent `chain.sync` get chain frames; the summary is `{seq, systems, links}`. |
| CX-17 | major | D-27: the alarm is armed only for due rows, and housekeeping reads by index. |
| CX-18 | major | D-19: `ChainTrackingService`; the battery limit is a delta of ≤ 3 points per 30 minutes against the normal pace. |
| CX-19 | major | D-21: reuse `ping.system`; no `chain.rally` push; new kinds gated on proto. |
| CX-21 | major | D-24: an untyped link uses the longest lifetime for collapse. |
| CX-22, CX-23 | minor/major | D-24: structure types come from the SDE (`structureTypes`), so the hard-coded range is dropped. |
| CX-24 | minor | S09: Android 12 paste toast; no "copied" snackbar on API 33+. |
| CX-25 | minor | D-19 and T-S07-08: `/api/live?parts=location,ship`; online at most once a minute. |
| CX-26, CX-27 | minor | NFR-04: 6 s with a cap of 12 a minute. D-30: one frame budget (18 ms at 150/300, 25 ms at 300/600). |
| CX-28 | minor | D-20: tracking is per pilot. |
| CX-29 | minor | D-22: `chain_ops` is room-wide; S04 lists every table. |
| CX-30, CX-31 | minor | D-29: push only for links at home, coalesced over 5 minutes; "critical" means only the time stage. |
| CX-32 | minor | FR-17 aligned with S12 (cancel, "can't" ack, or 1 h). |
| CX-33 | minor | T-S04-02 reduced to an import. |
| CX-34 | minor | Same fix as the coverage finding (T-S05-05). |
| CX-35 | major | D-24: `dest[]`, plus the grouped K162 destinations. |
| CX-36 | minor | OPT-01: lossy import rules, tested. |
| CX-37, CX-38 | minor | OPT-12 and OPT-13 added as Won't rows. |
| CX-39 | major | D-28: reduced motion, contrast, semantics and targets ship at M2 (S08). |
| CX-40, CX-41 | minor | D-28: quantised screen-space labels; hit-testing by linear scan. |
| CX-42 | minor | D-28: English is Must; RU, FR and DE are Should (Q-06). |
| CX-43 | minor | D-28: OPT-02, OPT-06 and OPT-08 are Won't. |
| CX-44 | minor | D-30: free plan, with per-room targets recorded by T-S04-09. |
| CX-45 | minor | D-20: a known limitation, with the `inferred` hint and `link.split`. |

## Codebase grounding (review 03)
Every row of review 03's table names its resolution. All 16 corrections were applied:
- **Files and paths:** S07 (`CockpitLive`, `changes()`), S12 and S13 (`wing/WingNotifier.kt`, the `PushText.open` value,
  the deep link).
- **Missing pieces:** `TimerKind.structure`; haptics `heavy`; the route bench is created, not assumed; a new `:benchmark`
  module (T-S08-00); `shipMass` from the SDE; `JspaceCache`.
- **Design fixes:** `ChainTrackingService` (D-19); no clone data (D-20); `ping.system` (D-21); a 32 KB `chain.op`
  (D-22); `chainKeep` next to `empire()`; the worker import of `../chain.js`; the lazy-module assertion in
  `package.test.js`; frozen legacy classes for `WingCompatTest`.

## Re-verification (review 05)
- **Scorecard.** 60 of 63 findings resolved, 2 accepted as is, and 1 open (G-08).
- **New issues.** N-01 to N-08 found.
- **All fixed in D-31 and the edits it names:**
  - passage cap of 2,000 per chain
  - `{gt}` token
  - `decaying` styles
  - README M5 row
  - chunked `sig.paste` with a 200-row test
  - export time mapping
  - traceability notes
  - status lines on D-03, D-09, D-14 and D-23

## Still open (by design, before the named spec merges)
Q-01 to Q-06 in decisions.md. Each has a resolving task and gates the tasks listed in traceability.md.
