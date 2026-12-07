# M15: Acceptance and rollout evidence

Milestone: M15
Status: planned
Requirements: C-08, NFR-08, NFR-09, NFR-11, NFR-12, NFR-14
Decisions: D-07, D-18, D-28, D-29
Dependencies: M00, M01, M02, M03, M04, M05, M06, M07, M08, M09, M10, M11, M12, M13, M14

## Scope

Verify all MVP gates and document a controlled release. Keep requirement/decision/task mappings current; reconcile 16 PDF acceptance cases, implementation reviews, consent, source notices and compatibility; prepare release evidence, not automatic deployment.

Evidence anchor: no dedicated open PR in reviewed scope; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Checker and mutation suite pass; full relevant application/Android tests and real-client financial evidence are attached; all mandatory gaps resolved or explicitly remain blockers, with no waived assertion.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M15 (Acceptance and rollout evidence) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M15-release-acceptance.md.
Planning branch: codex/industrial-plan-base. Snapshot status: planned; evidence: no dedicated open PR in reviewed scope.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M00 M01 M02 M03 M04 M05 M06 M07 M08 M09 M10 M11 M12 M13 M14. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Keep requirement/decision/task mappings current; reconcile 16 PDF acceptance cases, implementation reviews, consent, source notices and compatibility; prepare release evidence, not automatic deployment.
Acceptance: Checker and mutation suite pass; full relevant application/Android tests and real-client financial evidence are attached; all mandatory gaps resolved or explicitly remain blockers, with no waived assertion.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
