# Foundation and physical/cost PR evidence

Snapshot inspected 2026-12-07 (America/Sao_Paulo). This is a reconstruction, not an approval or claim of deployed capability. Read live GitHub metadata/discussions, exact Git diff/code, and durable feature briefs. No tests or live source collection were rerun for this analysis.

## Status and identities

| PR | State | Head | Base used for isolated delta | Review state |
|---|---|---|---|---|
| [7](https://github.com/matheusfiorin/eve-journal/pull/7) | Merged 2026-12-01 | `51163e79088bf0b4aa22ecd30efbc43077218057` | `03047021cbd19780ac7a5d28905202a786b76813` | Approved after process separation and code corrections |
| [17](https://github.com/matheusfiorin/eve-journal/pull/17) | Open, non-draft | `ea4501d7b2dfb0d7860729cf4f9dbc46c8fc33a3` | `01f0137c11866ddd1606627340ca83130154fc8a` (`main` at integration) | Changes requested; corrective replies exist, subsequent approval absent |
| [18](https://github.com/matheusfiorin/eve-journal/pull/18) | Open, draft | `a2e85f38ed6b5b0590819142d2cc4650e7b6dd33` | `ea4501d7b2dfb0d7860729cf4f9dbc46c8fc33a3` (#17) | No review/comments returned |
| [19](https://github.com/matheusfiorin/eve-journal/pull/19) | Open, draft | `c47df8706ec2acbd357d419949f52f0f5f73fa73` | `a2e85f38ed6b5b0590819142d2cc4650e7b6dd33` (#18) | No review/comments returned |

#7 merge commit is `01f0137c11866ddd1606627340ca83130154fc8a`; verified ancestor of fetched main `33182f1`. `git diff 01f0137..origin/main -- '*industrial*'` is empty. Thus the foundation/contracts are delivered to main, while #17 fixes and producers are still in review. The local starting checkout `dff6ab3` predates the merged foundation corrections and must not be treated as current main.

## Production line changes

Definition: executable root JS and scripts count as production/operational code; Markdown, JSON policy/config, package manifests/lockfile, fixtures and tests are excluded. Figures are added/deleted text lines from `git diff --numstat base...head`, not statement counts or deployed runtime lines. Root engines remain unintegrated.

| PR | File | Added | Deleted |
|---|---|---:|---:|
| 7 | industrial-catalog.js | 122 | 0 |
| 7 | scripts/capture-industrial-contracts.mjs | 161 | 0 |
| 17 | industrial-catalog.js | 9 | 0 |
| 17 | scripts/build-industrial-catalog.mjs | 29 | 0 |
| 17 | scripts/capture-industrial-contracts.mjs | 7 | 1 |
| 17 | scripts/check-syntax.mjs | 1 | 1 |
| 17 | scripts/lib/industrial-cache.mjs | 204 | 0 |
| 17 | scripts/lib/industrial-publication.mjs | 68 | 0 |
| 17 | scripts/lib/industrial-source.mjs | 190 | 0 |
| 18 | industrial-lot.js | 145 | 0 |
| 19 | industrial-costs.js | 191 | 0 |

Totals: #7 executable +283/-0; #17 executable +508/-2; #18 +145/-0; #19 +191/-0. All-file totals from metadata and local diffs: #7 30 files +4580/-0; #17 15 +1008/-14; #18 5 +498/-1; #19 6 +606/-6. #17 library/CLI/checker changes are operational tooling, not integration into Build.

## #7: merged foundation and source contracts

The catalog normalizes explicit internal tables, preserves provenance, rejects ambiguous IDs and distinguishes recipe-ready/incomplete/unsupported. It does not directly ingest native SDE JSON, infer profitability or calculate fees. Native evidence includes selected schemas, factual projections, classification policy, ESI contracts and a diagnostic public capture utility. The twenty-family policy is reviewed application classification, not a CCP `shipClass` field or fixed ship list. Capital calculations remain unsupported; faction/special/T2/T3 are excluded from the MVP.

Reviewed corrections in #7: process rules/template isolated into #12; catalog kept out of Pages until consumed; deterministic secondary material/skill sorting; invalid references retained as null placeholders; strict ISO retrieval time; invalid_table separated from mixed_release. Approved follow-ups intentionally deferred to #17: material/skill category checks, retrieval after release, bounded capture errors.

Reported (not independently rerun): 64/64 targeted tests on Node 24 and 26; Windows full suite 465/466 with one preexisting URL-path failure fixed separately in #8; functional-code CI passed at `472bb11`, final docs-only commit distinguished. Source release `20261127T110709Z`, 6,892 taxonomy records, ten schemas, 143 projections and five ESI GET contracts; source collection had 24,541 rows. Rifter baseline is collaborator-reported TE 0 / Industry I / no reported facility bonus: 6000 base seconds -> 5760 seconds. It verifies this reported hour/minute baseline only, not general ME, fees or installation eligibility.

## #17: pinned SDE producer, cache and atomic publication

Actual implementation read: all new source/cache/publication modules and CLI, catalog corrections and checker/capture changes. `collectIndustrialSource` resolves one Tranquility manifest; fetches schemas/data for nine pinned tables; restricts redirects; checks digest, length, native schema/JSONL and unique keys; projects explicitly. `normalizeIndustrialSource` validates its own projection contract and preserves base recipe quantities/time. Conservative dogma/family/market ancestry classification fails unknown on contradictory/unreviewed evidence. A new groups version is not automatically approved.

Cache aliases are now committed only after successful semantic validation; invalid legacy aliases never become If-None-Match validators. Native rows are validated once before projection, not against native schemas again after fields are trimmed. Conditional reuse requires verified bodies and compatible ETag; changed bytes under unchanged verified version fail. Original retrieval timestamps survive revalidation. Header/idle/total timeouts are distinct, as are network/timeout/disk errors. Fixed limits and no retry storm bound work.

`buildIndustrialGeneration` owns an exclusive output lock, writes immutable snapshot/catalog/provenance files, reads hashes back, then atomically replaces current.json. Failed candidates leave the previous publication intact and clean only an owned, provably unpublished generation. Stale locks require operator inspection. Atomic rename is not fsync-backed power-loss durability. Both explicit directories are separate, trusted local storage. Publication is local only: no scheduling, Worker/D1, consumer, pipeline integration or release.

Substantive maintainer review requested changes for poisoned cache aliases and double native validation. All five inline issues have fix replies for a58ca04; integration ea4501d preserves main and fixes checker coverage. Latest approval remains outstanding. Description reports nine complete tables / 93,201 rows / 184,622,006 decoded bytes; 150 entries = 80 ready + 56 incomplete + 14 unsupported, incremental reuse and failure preservation. These were earlier live/offline acceptance results retained in the integrated PR, not a fresh session collection.

Reported current-head validation: syntax 83 files, Node 506/506; browser 233 first pass + 2 automatic retries + 13 existing skips; Android bundle/build/unit/Paparazzi passed. No local browser completion claimed. Re-review and eventual reconciliation with newer main remain outstanding.

## #18: physical one-recipe lot planner

`planIndustrialLot` selects exact blueprint/product recipe, validates explicit versioned plan inputs, and computes per-job materials and time using BigInt rational intermediates. ME is 0..10; TE 0..20 even; non-blueprint factors are explicitly declared basis points. The code rounds each job upward, applies at least one item/run, then aggregates; it does not infer facility/skill bonuses from skill levels. Time uses integer microseconds and exports fractional seconds.

BPO/BPC are distinct physical instances with separate research and remaining licensed runs. One blueprint cannot run concurrently even with another free slot. Scheduling is caller-ordered earliest-slot (lowest index tie), not optimization. Slot time is sum of durations; elapsed time is final relative completion. Unknown/missing skills, blueprint capacity, profiles, slots or duration prevent a complete schedule. Unknown aggregate material bills are null, not shortened partial totals. Work/overflow bounds and unsupported recipes fail explicitly. The engine is pure/private and rejects financial fields.

Reported tests: 34 new focused, total 540/540; syntax 84 files; neutral ES2020 bundle test; Android existing bundle unchanged. Application/browser and Android CI passed; browser 234 first pass + 1 retry + 13 existing skips. This is not actual new-engine QuickJS parity.

Gates: material rounding boundaries and possible intermediate two-decimal client behavior; additional profiles; real job duration/run limits; installation eligibility; maintainer review. `maxProductionLimit` is not repurposed as job run cap. Physical estimates do not reserve stock/slots, price a lot or guarantee eligibility. Implemented-in-draft must not be called accepted/available.

## #19: declared financial valuation

`valueIndustrialLot` recomputes physical plan and binds to a private full-context consistency key; `lotCostContext` exposes the matching context. Internal money is integer ISK-cent, 100 cents/ISK, JSON-safe output with BigInt intermediates. It rejects floats, arbitrary strings, raw rates and silent precision conversion. Evidence must match identity, subject, exact quantity, basis, site, observation/validity windows. Quantity-specific totals are never prorated. This is declared evidence, not verified remote quotes.

For each material it consumes min(required, owned), purchases only shortfall, and values used owned stock at net opportunity. Unknown owned quantity is not zero; full inventory balances and unused locations are omitted. BPO is reusable full committed capital with zero economic consumption; a purchased BPO is full new cash, an owned BPO no new cash. Each BPC counted once; full exhaustion consumes full accepted basis, partial use needs explicit run/basis allocation. No linear per-run assumption or BPO amortization is invented.

Installation charges are final declared per-job fees at manufacturing site. Declared logistics routes must cover actual input/blueprint origins to manufacture; zero must be supplied. Reachability is not real topology/access/cargo/safety validation. Product outbound sale costs are outside this stage. Totals remain independently unknown, while incomplete physical plans cannot become complete financial estimates.

Named application policy `declared-upfront-v1`, where P=purchased materials, O=consumed-owned opportunity, I=installation, L=production logistics, D=consumed BPC value, A=full new blueprint acquisition, B=full referenced owned blueprint value:

- economic = P + O + I + L + D
- cash = P + I + L + A
- committed capital = P + O + I + L + A + B

This is gross upfront resources, not wallet need, liquidity optimized across job settlement, ROI, profit, realized revenue or cashflow timing. Synthetic 31-unit example yields 60 ISK economic, 45 new cash, 560 capital. Not a real quote.

Reported tests: 44 new focused, 584/584 total, syntax 85 files, neutral ES2020 bundle, Android bundle unchanged; current-head CI passed browser (234 first + 1 retry + 13 existing skips) and Android regressions. Real declared financial/facility/client reconciliation remains open. Historical Alpha 0.25% versus help 2% is unresolved; neither becomes a default. Future native rate adapters need reviewed units, EIV on base materials/adjusted prices, facility/source/time identities. Profit/revenue, market-native inputs, UI, persistence, sharing, ranking and actual QuickJS parity are not delivered by this PR.

## Requirements/decisions to preserve in reconstruction

1. Separate delivered-to-main, implemented-in-review, draft implementation, acceptance gate and user-facing availability.
2. Reconstruct stack #17 -> #18 -> #19; merge/rebase/retarget only in a separately authorized implementation/integration step. Documentation base should not silently merge open feature code.
3. Distinguish normative approved feature decisions, explicit code policy, primary-source evidence, synthetic tests and unresolved inference.
4. Keep source schema/version/hash provenance, unknown handling and conservative classification end-to-end.
5. Keep per-job rounding, physical blueprint exclusivity, separate slots/elapsed/sale delay and real-client acceptance.
6. Preserve economic consumption/cash/capital, opportunity-cost stock, full BPO capital and explicit BPC allocation.
7. Keep money units and quote quantities exact, source-kind differences visible, and context invalidation explicit.
8. Manual final fees/logistics permit an estimate but do not close native formulas, eligibility or transport acceptance.
9. No fabricated Alpha/facility rates, free materials, hidden amortization, implicit ship list or profit from incomplete evidence.
10. Web/Android shared motor, QuickJS parity, browser packaging, consent/private persistence and versioned shared revisions remain separate milestones.
