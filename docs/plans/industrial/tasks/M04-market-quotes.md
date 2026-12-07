# M04: Audited market quotations

Milestone: M04
Status: draft
Requirements: FR-09, FR-16, FR-17, NFR-01, NFR-02, NFR-05, FR-34
Decisions: D-01, D-11, D-13, D-17, D-26
Dependencies: M03

## Scope

Estimate eligible acquisition/opportunity depth with auditable evidence. Continue #20 industrial-market.js; native order packets and staged levels have explicit source/fill/charge contexts.

Evidence anchor: PR #20; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Cover range/minimums, staged-price semantics, greedy allocation limits, unknown topology/access, stale/partial books, insufficient depth, final fees and transport; no order execution or unrestricted top-price extrapolation.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M04 (Audited market quotations) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M04-market-quotes.md.
Planning branch: codex/industrial-plan-base. Snapshot status: draft; evidence: PR #20.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M03. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Continue #20 industrial-market.js; native order packets and staged levels have explicit source/fill/charge contexts.
Acceptance: Cover range/minimums, staged-price semantics, greedy allocation limits, unknown topology/access, stale/partial books, insufficient depth, final fees and transport; no order execution or unrestricted top-price extrapolation.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
