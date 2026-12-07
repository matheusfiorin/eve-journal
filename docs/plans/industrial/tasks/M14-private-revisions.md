# M14: Private drafts and wing revisions

Milestone: M14
Status: planned
Requirements: C-01, C-06, FR-30, FR-31, NFR-06, NFR-09
Decisions: D-01, D-04, D-05, D-07, D-26
Dependencies: M12, M13

## Scope

Save private plans and share immutable previewed revisions voluntarily. Extend existing private persistence/wing protocol only after reviewing current schema; define bounded revision payload, migration/compatibility and equal-pilot authorization.

Evidence anchor: no dedicated open PR in reviewed scope; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Verify privacy defaults, preview fidelity, unchanged shared historical quotes, recalculation-new-revision, permission denial and no automatic live wallet/inventory/location attachment.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M14 (Private drafts and wing revisions) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M14-private-revisions.md.
Planning branch: codex/industrial-plan-base. Snapshot status: planned; evidence: no dedicated open PR in reviewed scope.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M12 M13. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Extend existing private persistence/wing protocol only after reviewing current schema; define bounded revision payload, migration/compatibility and equal-pilot authorization.
Acceptance: Verify privacy defaults, preview fidelity, unchanged shared historical quotes, recalculation-new-revision, permission denial and no automatic live wallet/inventory/location attachment.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
