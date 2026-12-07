# M08: Native fee profiles and client reconciliation

Milestone: M08
Status: planned
Requirements: C-04, FR-05, FR-07, FR-12, FR-13, NFR-07, NFR-08, FR-33
Decisions: D-03, D-10, D-11, D-15, D-27, D-28
Dependencies: M02, M03, M07

## Scope

Validate industrial fees, profiles and a real physical/financial lot. Review current official manufacturing rules, EIV/base adjusted prices, SCI, SCC/facility taxes, skills and Alpha discrepancy; implement versioned profiles separately from final declared charges.

Evidence anchor: no dedicated open PR in reviewed scope; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Record exact source/date/formula units; compare client materials, duration, invoice and sales charges; explain every delta before enabling a profile. Missing adjusted price must block EIV; average/adjusted reference prices cannot stand in for eligible order depth. Retain privacy-safe evidence.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M08 (Native fee profiles and client reconciliation) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M08-facility-reconciliation.md.
Planning branch: codex/industrial-plan-base. Snapshot status: planned; evidence: no dedicated open PR in reviewed scope.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M02 M03 M07. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Review current official manufacturing rules, EIV/base adjusted prices, SCI, SCC/facility taxes, skills and Alpha discrepancy; implement versioned profiles separately from final declared charges.
Acceptance: Record exact source/date/formula units; compare client materials, duration, invoice and sales charges; explain every delta before enabling a profile. Missing adjusted price must block EIV; average/adjusted reference prices cannot stand in for eligible order depth. Retain privacy-safe evidence.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
