# Industrial implementation milestones

Statuses describe the 2026-12-07 evidence snapshot: `delivered-main` means code merged, not full financial acceptance;
`review` means open non-draft with review outstanding; `draft` means implemented in an open draft PR with gates;
`planned` has no complete industrial delivery in the reviewed stack; `deferred` is outside MVP.
Dependencies conservatively follow the actual #17 -> #23 stack, then domain/integration gates. Existing engines may be
reviewed in parallel, but dependent branches must incorporate reviewed changes and rerun their checks before integration.
M15 is the eventual product acceptance milestone: completing this documentation does not mark M15 delivered.

| ID | Milestone | Outcome | Status | Dependencies | Requirements | Decisions | Task |
|---|---|---|---|---|---|---|---|
| M00 | Catalog and source contracts | Define validated catalog, source projections and conservative classification. | delivered-main | none | C-02, C-03, FR-01, FR-02, NFR-07 | D-02, D-08, D-27 | [task](tasks/M00-catalog-foundation.md) |
| M01 | SDE producer and atomic cache | Produce consistent catalog generations from pinned official tables. | review | M00 | C-02, FR-01, FR-02, FR-03, NFR-03, NFR-04 | D-02, D-06, D-08, D-09, D-18 | [task](tasks/M01-sde-adapter.md) |
| M02 | Physical lots and blueprint capacity | Plan material bills and slot timelines per physical blueprint job. | draft | M01 | C-03, C-05, FR-04, FR-05, FR-06, FR-07, NFR-01, NFR-02 | D-01, D-02, D-04, D-10, D-11 | [task](tasks/M02-physical-lot.md) |
| M03 | Declared lot accounting | Separate economic consumption, cash and production capital. | draft | M02 | FR-08, FR-10, FR-11, FR-13, FR-14, NFR-01, NFR-02, NFR-05 | D-01, D-11, D-12, D-13, D-14, D-15, D-16, D-26 | [task](tasks/M03-declared-costs.md) |
| M04 | Audited market quotations | Estimate eligible acquisition/opportunity depth with auditable evidence. | draft | M03 | FR-09, FR-16, FR-17, NFR-01, NFR-02, NFR-05, FR-34 | D-01, D-11, D-13, D-17, D-26 | [task](tasks/M04-market-quotes.md) |
| M05 | Verified public order collector | Collect and atomically cache complete ESI books. | draft | M04 | FR-18, NFR-03, NFR-04, NFR-06, NFR-13, NFR-14 | D-04, D-06, D-18 | [task](tasks/M05-order-collector.md) |
| M06 | Market-backed material valuation | Value purchased and owned consumption from original order packets. | draft | M05 | FR-08, FR-09, FR-10, FR-11, FR-14, FR-19, FR-31, NFR-01, NFR-02, NFR-04, NFR-05 | D-01, D-06, D-11, D-12, D-13, D-14, D-16, D-19, D-26 | [task](tasks/M06-market-costs.md) |
| M07 | Product sale projection | Compute gross/net sale, signed economic profit and cash change. | draft | M06 | C-07, FR-08, FR-14, FR-17, FR-20, FR-31, NFR-01, NFR-02, NFR-04, NFR-05 | D-01, D-06, D-11, D-12, D-16, D-17, D-20, D-26 | [task](tasks/M07-sale-projection.md) |
| M08 | Native fee profiles and client reconciliation | Validate industrial fees, profiles and a real physical/financial lot. | planned | M02, M03, M07 | C-04, FR-05, FR-07, FR-12, FR-13, NFR-07, NFR-08, FR-33 | D-03, D-10, D-11, D-15, D-27, D-28 | [task](tasks/M08-facility-reconciliation.md) |
| M09 | Regional history and sell listings | Model regional liquidity and future listings with explicit risk. | planned | M05, M07, M08 | C-07, FR-21, FR-22, FR-23, NFR-03, NFR-05, NFR-07, NFR-10, FR-33 | D-06, D-15, D-18, D-21, D-25, D-26, D-27 | [task](tasks/M09-history-listings.md) |
| M10 | Metrics, comparisons and ranking | Explain opportunities, sensitivities and scenario outcomes. | planned | M07, M08, M09 | C-07, FR-06, FR-08, FR-15, FR-23, FR-24, FR-25, FR-26, NFR-08, FR-32 | D-06, D-10, D-12, D-16, D-21, D-22, D-23, D-28, D-31 | [task](tasks/M10-ranking-comparisons.md) |
| M11 | Application data integration | Supply reusable versioned public data to app consumers. | planned | M01, M05, M08, M09 | C-01, C-04, C-05, FR-29, FR-31, NFR-03, NFR-04, NFR-06, NFR-07, NFR-09, NFR-10, FR-33, FR-34, NFR-13, NFR-14 | D-01, D-03, D-04, D-06, D-07, D-15, D-17, D-18, D-25, D-26, D-27 | [task](tasks/M11-data-integration.md) |
| M12 | Web Build experience | Expose opportunity list, detail and editable lot simulations. | planned | M10, M11 | C-01, C-04, C-05, C-07, FR-14, FR-15, FR-27, FR-28, NFR-04, NFR-05, NFR-06, NFR-09, NFR-10, FR-32 | D-01, D-03, D-04, D-06, D-07, D-16, D-24, D-25, D-26, D-31 | [task](tasks/M12-web-build.md) |
| M13 | Android Build and engine parity | Provide native Build using the same validated calculations. | planned | M10, M11 | C-01, C-04, C-05, C-07, FR-14, FR-15, FR-27, FR-28, NFR-01, NFR-04, NFR-05, NFR-06, NFR-09, FR-32 | D-01, D-03, D-04, D-06, D-07, D-16, D-24, D-26, D-31 | [task](tasks/M13-android-build.md) |
| M14 | Private drafts and wing revisions | Save private plans and share immutable previewed revisions voluntarily. | planned | M12, M13 | C-01, C-06, FR-30, FR-31, NFR-06, NFR-09 | D-01, D-04, D-05, D-07, D-26 | [task](tasks/M14-private-revisions.md) |
| M15 | Acceptance and rollout evidence | Verify all MVP gates and document a controlled release. | planned | M00, M01, M02, M03, M04, M05, M06, M07, M08, M09, M10, M11, M12, M13, M14 | C-08, NFR-08, NFR-09, NFR-11, NFR-12, NFR-14 | D-07, D-18, D-28, D-29 | [task](tasks/M15-release-acceptance.md) |
| M16 | Optional follow-ups | Evaluate optional capabilities after MVP acceptance. | deferred | M15 | OPT-01, OPT-02, OPT-03, OPT-04, OPT-05 | D-04, D-14, D-30 | [task](tasks/M16-optional-extensions.md) |

## Phase correspondence

PDF phase 1 maps to M00-M01; phase 2 to M02-M03/M06/M08; phase 3 to M04-M05/M07/M09;
phase 4 to M10; phase 5 to M11-M14, followed by M15 acceptance. M16 does not block MVP.
The original 0A/0B foundation stages are both retained in M00, without claiming that source capture validates all mechanics.

## Branch sequencing

The planning base starts at current main, not unmerged #23. Do not recreate M00 or copy all draft code onto main.
For M01-M07, continue the matching PR branch with this planning commit available as a reference (or a documentation-only
cherry-pick), then retarget/rebase or merge reviewed predecessor changes using repository policy. Confirm the current PR
head before acting: these SHAs are evidence, not a command to overwrite later work. M08+ needs the accepted earlier
features on its implementation base; a checkout of the planning branch alone will not contain draft engine modules.
