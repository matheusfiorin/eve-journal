# Evidence and unresolved delivery gates

Snapshot 2026-12-07, America/Sao_Paulo. Live GitHub connector search of
[open SamukaM PRs](https://github.com/matheusfiorin/eve-journal/pulls?q=author%3ASamukaM+sort%3Aupdated-desc+is%3Apr+state%3Aopen)
returned exactly #17-#23. Agents inspected metadata, review state, actual production diffs and durable contracts.
The earlier #7 was also inspected to establish what is already merged. The unrelated `spec/chain` branch is not part
of this industrial plan and was not changed. Current main also contains later Android work; draft branches are not
automatically rebased onto it by this reconstruction.

Planning base: `33182f195644fe63ab3f5006b2c683ba05b9c7a9` (`origin/main`).
Merged foundation: #7, merge `01f0137c11866ddd1606627340ca83130154fc8a`.
The original working checkout was on `feat/industrial-catalog-foundation` at `dff6ab3`; it was preserved.

## PR snapshot

Production lines below mean executable JS/MJS, including operational scripts and comments, excluding documentation,
tests, fixtures, policies and package configuration. Deltas are against each selected stacked base, not cumulative
against main and not proof of deployment. Detailed per-file counts, full identities and actual behavior are retained
in [foundation evidence](evidence/pr-foundation.md) and [market evidence](evidence/pr-market.md).

| PR | Head | Selected base | Production + / - | Status | Conceptual delivery and remaining gate |
|---|---|---|---:|---|---|
| [#7](https://github.com/matheusfiorin/eve-journal/pull/7) | 51163e7 | 0304702 | 283 / 0 | merged | Catalog/source contracts; no Build consumer or complete financial acceptance. |
| [#17](https://github.com/matheusfiorin/eve-journal/pull/17) | ea4501d | 01f0137 | 508 / 2 | open, review | Pinned SDE producer and atomic local cache; changes-requested review awaits re-review after fixes. |
| [#18](https://github.com/matheusfiorin/eve-journal/pull/18) | a2e85f3 | ea4501d | 145 / 0 | open, draft | Physical jobs, blueprint capacity and time; client rounding and profiles remain gates. |
| [#19](https://github.com/matheusfiorin/eve-journal/pull/19) | c47df87 | a2e85f3 | 191 / 0 | open, draft | Declared economic/cash/capital accounting; no native fee/profile homologation. |
| [#20](https://github.com/matheusfiorin/eve-journal/pull/20) | c0118f0 | c47df87 | 225 / 0 | open, draft | Eligible order depth and charge context; staged-price execution and topology still declared. |
| [#21](https://github.com/matheusfiorin/eve-journal/pull/21) | 129d2fe | c0118f0 | 327 / 0 | open, draft | Verified public ESI collector; no scheduler/app integration, cache eviction or complete live transition acceptance. |
| [#22](https://github.com/matheusfiorin/eve-journal/pull/22) | 522aa7e | 129d2fe | 74 / 15 | open, draft | Market-backed material costs; v1 preserved and financial client gates retained. |
| [#23](https://github.com/matheusfiorin/eve-journal/pull/23) | a958a45 | 522aa7e | 97 / 0 | open, draft | Immediate product-sale projection; no sell-listing, history, ranking, ROI or clients. |

The seven open PRs total **1,567 added / 17 deleted executable lines** under that definition; do not sum their
reported cumulative Node counts as new tests. Reported CI is historical PR evidence, not rerun by the code-reading agents.
No production merge or release is part of this planning commit.

## Proposal and precedence

The [proposal analysis](evidence/proposal-analysis.md) covers all 24 pages and 59 extracted topic groups, including the
16 explicit acceptance examples. Those groups are consolidated into the requirement matrix rather than copied 1:1.
The PDF's tentative class restriction and optional C/B/O language are resolved by the later approved feature brief:
data-driven T1 scope, conservative enablement and explicit scenario assumptions. Other optional features remain deferred.
The PDF's original prohibition on editing belongs to its earlier analysis request; the current user explicitly authorized
the MD's documentation, checker and commit workflow. No authorization to implement product behavior is inferred.

Official API/mechanics statements in old briefs are versioned evidence, not newly verified current mechanics. Before
implementing M08/M09, read the current official sources and record versions/date. This audit does not invent rates or
reinterpret historical source claims as current financial approval.

## Codebase grounding and next integration decisions

- Pure domain modules: `industrial-catalog.js` on main; `industrial-lot.js`, `industrial-costs.js`,
  `industrial-market.js` and `industrial-sales.js` in the open stack. Existing `industry.js` is the starter planner.
- SDE tooling in #17: `scripts/build-industrial-catalog.mjs`, `scripts/lib/industrial-source.mjs`,
  `industrial-cache.mjs`, `industrial-publication.mjs`. Market tooling in #21: `scripts/collect-industrial-orders.mjs`
  and `scripts/lib/industrial-orders.mjs`. These publish locally, not to app consumers.
- Existing application boundaries to inspect for M11-M14: `scripts/market-pipeline.mjs`, `worker/index.js`, `worker/wingroom.js`, frontend `ui/`, native Android sources and `scripts/bundle-android.mjs`.
  Choose actual insertion points against the current base; do not assume the old Build accepts the new contracts.
- M08 must settle native fee/profile/Alpha and physical rounding interpretations. M09 must settle history windows,
  sparse-day rules, listing/relisting fees and non-guaranteed delay models. M10 must settle ROI/funding basis and
  comparable make/buy and sell-minerals alternatives. These are proposed design work, not retroactive approvals.
- M11 must address cache retention/eviction, shared-IP ESI request coordination, actual topology/access evidence and
  measured service budgets. An atomic pointer is not power-loss fsync durability. Actual execution remains outside MVP.
- M13 must prove new-engine QuickJS parity. Existing Android CI and neutral ES2020 VM checks do not suffice.
- M14 must define bounded, compatible private storage/revision transport with preview and consent before rollout.

## Outstanding acceptance distinctions

Recipe-ready is not executable. Parsed digest shape is not verified source bytes. A retained book is not necessarily
fresh. Final declared costs are not validated native tax rates. A current buy book is not future reserved demand.
Production capital is not total funding through settlement. Evidence admission is not a profitable recommendation.
Code/CI in an unmerged draft is not user-facing availability. Structural traceability is not semantic or financial proof.

No exact client facility, pilot holdings, current location or private financial capture was supplied for the outstanding
real-lot gate. Keep that gate pending; do not invent a completed acceptance scenario or publish private evidence.
