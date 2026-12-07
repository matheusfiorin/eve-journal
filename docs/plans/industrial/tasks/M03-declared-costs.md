# M03: Declared lot accounting

Milestone: M03
Status: draft
Requirements: FR-08, FR-10, FR-11, FR-13, FR-14, NFR-01, NFR-02, NFR-05
Decisions: D-01, D-11, D-12, D-13, D-14, D-15, D-16, D-26
Dependencies: M02

## Scope

Separate economic consumption, cash and production capital. Continue #19 industrial-costs.js v1; final ISK declarations, BPO/BPC ledger and manual logistics stay explicit.

Evidence anchor: PR #19; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Reconcile mixed-stock arithmetic, unknown vs zero, allocation reuse, bounds and BPO/BPC cases; no native fee automation is claimed.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M03 (Declared lot accounting) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M03-declared-costs.md.
Planning branch: codex/industrial-plan-base. Snapshot status: draft; evidence: PR #19.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M02. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Continue #19 industrial-costs.js v1; final ISK declarations, BPO/BPC ledger and manual logistics stay explicit.
Acceptance: Reconcile mixed-stock arithmetic, unknown vs zero, allocation reuse, bounds and BPO/BPC cases; no native fee automation is claimed.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
