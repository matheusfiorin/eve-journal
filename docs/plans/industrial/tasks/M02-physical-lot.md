# M02: Physical lots and blueprint capacity

Milestone: M02
Status: draft
Requirements: C-03, C-05, FR-04, FR-05, FR-06, FR-07, NFR-01, NFR-02
Decisions: D-01, D-02, D-04, D-10, D-11
Dependencies: M01

## Scope

Plan material bills and slot timelines per physical blueprint job. Continue #18 industrial-lot.js; distinguish units/runs/jobs, copy capacity, ME/TE, declared skills and profiles.

Evidence anchor: PR #18; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

34 PR tests are reported, not a new acceptance run; retain cases and reconcile client rounding/profile boundaries via M08 before declaring homologation.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M02 (Physical lots and blueprint capacity) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M02-physical-lot.md.
Planning branch: codex/industrial-plan-base. Snapshot status: draft; evidence: PR #18.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M01. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Continue #18 industrial-lot.js; distinguish units/runs/jobs, copy capacity, ME/TE, declared skills and profiles.
Acceptance: 34 PR tests are reported, not a new acceptance run; retain cases and reconcile client rounding/profile boundaries via M08 before declaring homologation.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
