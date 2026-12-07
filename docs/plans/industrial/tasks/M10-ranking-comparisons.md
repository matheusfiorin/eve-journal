# M10: Metrics, comparisons and ranking

Milestone: M10
Status: planned
Requirements: C-07, FR-06, FR-08, FR-15, FR-23, FR-24, FR-25, FR-26, NFR-08, FR-32
Decisions: D-06, D-10, D-12, D-16, D-21, D-22, D-23, D-28, D-31
Dependencies: M07, M08, M09

## Scope

Explain opportunities, sensitivities and scenario outcomes. Define ROI capital basis/timing and ISK per slot-hour; add breakeven, input-cost thresholds, make-vs-buy, mineral-sale alternatives and conservative/base/optimistic recomputation.

Evidence anchor: no dedicated open PR in reviewed scope; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Loss/high-volume and incomplete lots cannot become positive recommendations; low-liquidity risk remains visible; reconcile real lot first and test zero denominators and nonlinear depth.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M10 (Metrics, comparisons and ranking) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M10-ranking-comparisons.md.
Planning branch: codex/industrial-plan-base. Snapshot status: planned; evidence: no dedicated open PR in reviewed scope.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M07 M08 M09. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Define ROI capital basis/timing and ISK per slot-hour; add breakeven, input-cost thresholds, make-vs-buy, mineral-sale alternatives and conservative/base/optimistic recomputation.
Acceptance: Loss/high-volume and incomplete lots cannot become positive recommendations; low-liquidity risk remains visible; reconcile real lot first and test zero denominators and nonlinear depth.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
