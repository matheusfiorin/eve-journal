# M11: Application data integration

Milestone: M11
Status: planned
Requirements: C-01, C-04, C-05, FR-29, FR-31, NFR-03, NFR-04, NFR-06, NFR-07, NFR-09, NFR-10, FR-33, FR-34, NFR-13, NFR-14
Decisions: D-01, D-03, D-04, D-06, D-07, D-15, D-17, D-18, D-25, D-26, D-27
Dependencies: M01, M05, M08, M09

## Scope

Supply reusable versioned public data to app consumers. Inspect scripts/market-pipeline.mjs, worker/index.js and its market_docs routes, existing cache and frontend client; decide refresh/storage boundaries and deployment budgets without publishing private context.

Evidence anchor: no dedicated open PR in reviewed scope; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Verify caching/pagination/budgets, stale fallback, source recipe changes, public/private isolation and compatibility; document cache retention/eviction, shared-IP budget coordination and topology/access provenance before rollout; declared or unknown distance must not become claimed native proof.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M11 (Application data integration) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M11-data-integration.md.
Planning branch: codex/industrial-plan-base. Snapshot status: planned; evidence: no dedicated open PR in reviewed scope.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M01 M05 M08 M09. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Inspect scripts/market-pipeline.mjs, worker/index.js and its market_docs routes, existing cache and frontend client; decide refresh/storage boundaries and deployment budgets without publishing private context.
Acceptance: Verify caching/pagination/budgets, stale fallback, source recipe changes, public/private isolation and compatibility; document cache retention/eviction, shared-IP budget coordination and topology/access provenance before rollout; declared or unknown distance must not become claimed native proof.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
