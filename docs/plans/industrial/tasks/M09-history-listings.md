# M09: Regional history and sell listings

Milestone: M09
Status: planned
Requirements: C-07, FR-21, FR-22, FR-23, NFR-03, NFR-05, NFR-07, NFR-10, FR-33
Decisions: D-06, D-15, D-18, D-21, D-25, D-26, D-27
Dependencies: M05, M07, M08

## Scope

Model regional liquidity and future listings with explicit risk. Implement regional history collector/cache/contract, 7/30-day indicators, sparse-day policy, local competition and sell-order fee/relisting/delay assumptions.

Evidence anchor: no dedicated open PR in reviewed scope; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Compare immediate vs listing, variable fees and insufficient history; regional demand is not station turnover and current depth never guarantees future fills.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M09 (Regional history and sell listings) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M09-history-listings.md.
Planning branch: codex/industrial-plan-base. Snapshot status: planned; evidence: no dedicated open PR in reviewed scope.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M05 M07 M08. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Implement regional history collector/cache/contract, 7/30-day indicators, sparse-day policy, local competition and sell-order fee/relisting/delay assumptions.
Acceptance: Compare immediate vs listing, variable fees and insufficient history; regional demand is not station turnover and current depth never guarantees future fills.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
