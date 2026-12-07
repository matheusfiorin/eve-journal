# M07: Product sale projection

Milestone: M07
Status: draft
Requirements: C-07, FR-08, FR-14, FR-17, FR-20, FR-31, NFR-01, NFR-02, NFR-04, NFR-05
Decisions: D-01, D-06, D-11, D-12, D-16, D-17, D-20, D-26
Dependencies: M06

## Scope

Compute gross/net sale, signed economic profit and cash change. Continue #23 industrial-sales.js immediate-projection only; derive full physical output and separate outbound from input logistics.

Evidence anchor: PR #23; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Test loss/breakeven/negative net, margin operands, evidence collisions and expiring books; do not claim sale listing, ROI, funding adequacy or future demand.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M07 (Product sale projection) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M07-sale-projection.md.
Planning branch: codex/industrial-plan-base. Snapshot status: draft; evidence: PR #23.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M06. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Continue #23 industrial-sales.js immediate-projection only; derive full physical output and separate outbound from input logistics.
Acceptance: Test loss/breakeven/negative net, margin operands, evidence collisions and expiring books; do not claim sale listing, ROI, funding adequacy or future demand.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
