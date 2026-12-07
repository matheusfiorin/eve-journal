# M16: Optional follow-ups

Milestone: M16
Status: deferred
Requirements: OPT-01, OPT-02, OPT-03, OPT-04, OPT-05
Decisions: D-04, D-14, D-30
Dependencies: M15

## Scope

Evaluate optional capabilities after MVP acceptance. Assess weighted score/confidence, amortisation, computed logistics, advanced industry and private account automation separately; no implementation is authorized by this deferred task.

Evidence anchor: no dedicated open PR in reviewed scope; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

A new scoped decision defines requirements, mechanics, consent and tests before activation; existing mandatory uncertainty/financial gates remain intact.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M16 (Optional follow-ups) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M16-optional-extensions.md.
Planning branch: codex/industrial-plan-base. Snapshot status: deferred; evidence: no dedicated open PR in reviewed scope.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M15. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Assess weighted score/confidence, amortisation, computed logistics, advanced industry and private account automation separately; no implementation is authorized by this deferred task.
Acceptance: A new scoped decision defines requirements, mechanics, consent and tests before activation; existing mandatory uncertainty/financial gates remain intact.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
