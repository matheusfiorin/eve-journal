# Coverage review and contradiction resolution

Review date: 2026-12-07. Three agents were used as requested: complete-PDF review, #7/#17-19 code review and #20-23
code review. All core matrices and every M00-M16 task were read by the PDF reviewer; PR reviewers inspected the matching
runtime diffs and returned contradictory findings on traceability and acceptance. The primary agent applied and checked
the final corrections. Review is evidence-based reconstruction, not maintainer approval of draft implementation.

## Findings and resolutions

| Finding | Resolution |
|---|---|
| M01 handoff named a nonexistent collect-industrial-sde CLI. | Use actual `scripts/build-industrial-catalog.mjs` and verified source/cache/publication modules. |
| Average and adjusted prices were not explicitly barred from replacing order depth. | FR-33 / D-15 and M08/M09/M11 separate reference series from eligible executable quotes; missing adjusted price blocks EIV. |
| Native UI lacked explicit mapping of location/logistics/risk/incomplete-result requirements. | C-04/C-07/FR-14/FR-15/NFR-04 map to M13 as well as Web; native acceptance tests name each behavior. |
| Topology/access and cache lifecycle appeared only in prose gaps. | FR-34, NFR-13 and M11 now require explicit provenance/unknown handling, eviction and shared-IP request-budget coordination. |
| Replay/mocks alone could close the collector task without unresolved operational evidence. | NFR-14 and M05/M11/M15 retain controlled live multi-page/conditional-revalidation gates; never induce throttling to prove a test. |
| M06 said changed context invalidates source evidence itself. | It invalidates prior acceptance/context; still-valid source packets can be reused only after recomputation and renewed confirmation. |
| Market VWAP could be mistaken for one executable broker order. | D-17/M04 preserve staged-price-levels-v1 and greedy minimum-lot limitations, with no optimality/execution claim. |
| Checker accepted invalid kind/priority and ignored requirement rows after a blank line. | Validate ID-prefix/kind and priority domains; reject ID-shaped rows outside the canonical table; mutation tests added. |
| Reciprocal global mappings could hide a requirement and unrelated decision in one milestone. | Require each milestone's requirement to have a mapped decision there, and each decision a mapped requirement there; regression fixture proves global inverses alone are insufficient. |
| An integration handoff referred to nonexistent worker/market.js. | Use actual worker/index.js market_docs routes, pipeline and frontend boundaries; no invented module is required. |

## Contradictions resolved by source precedence

- The earlier PDF asked only for analysis; the current MD authorizes documentation, checker and commit. No production
  implementation or merging of feature code is included in this delivery.
- Candidate ship classes in the PDF do not override later approved data-driven T1 classification. Enablement remains
  conservative; capitals, T2/T3 and recursive production are not silently enabled.
- C/B/O scenarios were tentative in the PDF but explicitly named in the approved phase-4 brief; FR-32/D-31 retain them.
  Composite score, scalar confidence and amortisation remain optional/deferred.
- M00 is merged foundation code, not a finished industrial app. M01 is awaiting re-review; M02-M07 are draft slices.
  Passing historical CI does not make any of them deployed, client-reconciled or integrated with QuickJS.
- Real-client financial reconciliation is still required. The reported Rifter time baseline proves only one declared
  timing example, not material rounding, native fees, Alpha rules or complete profitability.
- Net owned-input opportunity, cash outlay and capital remain separate. BPO is reusable capital; BPC consumption is
  expense. Current buy depth is not reserved future demand; regional volume is not local station turnover.
- The checker proves explicit structural relationships, not source accuracy, semantic completeness or delivery. Human
  PDF/code review and the acceptance cases below remain essential.

## PDF page 20 acceptance matrix

These are product acceptance obligations, not tests newly run by this documentation task.

| Case | Requirement | Milestone / evidence gate |
|---|---|---|
| ME 0 vs ME 10 | FR-05 | M02/M08; client material comparison |
| One unit vs multiple runs | FR-04/FR-05 | M02; preserve output units/run |
| Material rounding per job | FR-05 | M02/M08; split vs combined jobs |
| Bought vs owned inputs | FR-08/FR-09/FR-10 | M03/M06; opportunity/cash/capital reconciliation |
| Variable system cost index | FR-12 | M08; sourced formula and client invoice |
| Variable facility tax | FR-12/FR-13 | M08; rates vs final-ISK declarations |
| Immediate sale vs sell listing | FR-21 | M09; distinct scenarios and no realized-sale claim |
| Variable character/site commercial charges | FR-21/FR-13 | M08/M09; explicit identity, source and fee assumptions |
| Lot exceeds buy depth | FR-17 | M04/M07; partial outcome, no best-price extrapolation |
| Losing ship | FR-20/FR-25 | M07/M10; preserve loss and exclude positive ranking |
| Positive margin, poor liquidity | FR-23/FR-25 | M09/M10; explain risk and no guaranteed ETA |
| Material without a quotation | FR-09/NFR-04 | M06; unknown total, independent known components |
| Insufficient regional history | FR-22 | M09; no invented daily volumes/trend |
| ESI unavailable/failing | NFR-03/NFR-04/NFR-14 | M05/M11; preserve last valid generation and true age |
| Incompatible/stale SDE | FR-02/FR-03 | M00/M01/M11; reject mixed/invalid generation |
| Official recipe update | FR-31 | M11/M14; invalidate current acceptance, retain historical revision |

## Final validation record

- Python traceability check: **61 requirements, 31 decisions, 17 milestones and 17 tasks**, all structurally covered.
- Python checker mutation suite: **27 tests passed**, including independently discovered false-positive cases.
- Production PR test counts and CI links are recorded as historical evidence in the two PR reports; this work does not
  relabel them as fresh executions or game-client approval.
- Isolated checkout, Node 24.22.3: syntax passed for **79 files**. The existing Node suite reported **438 tests:
  435 passed, 3 failed test-file loads**, zero skipped/cancelled. The failed files were android-bundle.test.js
  (missing esbuild), industrial-esi.test.js and industrial-source.test.js (missing Ajv dependencies); dependencies
  are not installed in this isolated checkout. No production assertions were changed or waived.
- Full mocked browser-suite launch was attempted on port **8237**, but could not load the configuration because
  `@playwright/test` is absent in the isolated checkout. The original checkout's CLI was available, but its packages
  do not resolve from the new checkout. No browser pass is claimed. `npm` was unavailable on the session PATH, so
  `npm ci` could not be run with the existing toolchain; this docs/checker delivery does not install a new toolchain.
- Android build/device/client financial acceptance was not run by this documentation-only change. Existing PR results
  remain historical evidence, and all corresponding product gates stay pending.
- Final Python check and **27/27 mutation tests** passed again in the isolated checkout. `git diff --check` passed.

No product gate was waived to make this plan appear complete. Optional rows are covered through a deferred milestone,
and planned/review/draft status intentionally remains visible after the structural check passes.
