# M12: Web Build experience

Milestone: M12
Status: planned
Requirements: C-01, C-04, C-05, C-07, FR-14, FR-15, FR-27, FR-28, NFR-04, NFR-05, NFR-06, NFR-09, NFR-10, FR-32
Decisions: D-01, D-03, D-04, D-06, D-07, D-16, D-24, D-25, D-26, D-31
Dependencies: M10, M11

## Scope

Expose opportunity list, detail and editable lot simulations. Integrate engines through current Build UI and package new browser imports; show economics, liquidity, sources/timestamps, independent sites and scenario assumptions.

Evidence anchor: no dedicated open PR in reviewed scope; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Run package/Node and full browser tests on a dedicated port; cover loading/error/stale/incomplete states, edits, filters and keyboard/accessibility conventions.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M12 (Web Build experience) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M12-web-build.md.
Planning branch: codex/industrial-plan-base. Snapshot status: planned; evidence: no dedicated open PR in reviewed scope.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M10 M11. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Integrate engines through current Build UI and package new browser imports; show economics, liquidity, sources/timestamps, independent sites and scenario assumptions.
Acceptance: Run package/Node and full browser tests on a dedicated port; cover loading/error/stale/incomplete states, edits, filters and keyboard/accessibility conventions.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
