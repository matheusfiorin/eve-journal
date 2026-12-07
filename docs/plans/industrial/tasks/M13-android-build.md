# M13: Android Build and engine parity

Milestone: M13
Status: planned
Requirements: C-01, C-04, C-05, C-07, FR-14, FR-15, FR-27, FR-28, NFR-01, NFR-04, NFR-05, NFR-06, NFR-09, FR-32
Decisions: D-01, D-03, D-04, D-06, D-07, D-16, D-24, D-26, D-31
Dependencies: M10, M11

## Scope

Provide native Build using the same validated calculations. Integrate engines through actual QuickJS bridge and generated Android bundle; align native list/detail/lot inputs and outputs with Web contract.

Evidence anchor: no dedicated open PR in reviewed scope; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Run identical golden economic fixtures in Node and actual QuickJS, bundle check, Android build/unit/Paparazzi checks; neutral ES2020 VM alone does not satisfy parity. Native UI tests must cover independent sites, three logistics legs, separate risk, expiry/unknown/partial results and projection labels.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M13 (Android Build and engine parity) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M13-android-build.md.
Planning branch: codex/industrial-plan-base. Snapshot status: planned; evidence: no dedicated open PR in reviewed scope.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M10 M11. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Integrate engines through actual QuickJS bridge and generated Android bundle; align native list/detail/lot inputs and outputs with Web contract.
Acceptance: Run identical golden economic fixtures in Node and actual QuickJS, bundle check, Android build/unit/Paparazzi checks; neutral ES2020 VM alone does not satisfy parity. Native UI tests must cover independent sites, three logistics legs, separate risk, expiry/unknown/partial results and projection labels.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
