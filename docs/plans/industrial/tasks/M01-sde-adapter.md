# M01: SDE producer and atomic cache

Milestone: M01
Status: review
Requirements: C-02, FR-01, FR-02, FR-03, NFR-03, NFR-04
Decisions: D-02, D-06, D-08, D-09, D-18
Dependencies: M00

## Scope

Produce consistent catalog generations from pinned official tables. Continue #17 scripts/build-industrial-catalog.mjs and scripts/lib modules; preserve review corrections, original evidence and failed-refresh behavior.

Evidence anchor: PR #17; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Resolve outstanding maintainer review; test real source replay, ETag/304, invalid projections, lock/write failures and last-good preservation on the rebased head.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M01 (SDE producer and atomic cache) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M01-sde-adapter.md.
Planning branch: codex/industrial-plan-base. Snapshot status: review; evidence: PR #17.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M00. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Continue #17 scripts/build-industrial-catalog.mjs and scripts/lib modules; preserve review corrections, original evidence and failed-refresh behavior.
Acceptance: Resolve outstanding maintainer review; test real source replay, ETag/304, invalid projections, lock/write failures and last-good preservation on the rebased head.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
