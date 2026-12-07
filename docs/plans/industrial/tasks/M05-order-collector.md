# M05: Verified public order collector

Milestone: M05
Status: draft
Requirements: FR-18, NFR-03, NFR-04, NFR-06, NFR-13, NFR-14
Decisions: D-04, D-06, D-18
Dependencies: M04

## Scope

Collect and atomically cache complete ESI books. Continue #21 scripts/lib/industrial-orders.mjs and CLI; fixed public origin, bounded pagination, verified byte evidence and persistent holds.

Evidence anchor: PR #21; exact heads and limitations are in [evidence](../evidence.md).
This task records delivered/in-review work as well as missing work; it does not authorize replaying completed changes.

## Acceptance

Replay captured responses and inject 304/429/420/mixed/expired/corrupt/disk/lock failures; private operational output remains redacted. Close controlled live multi-page/conditional-revalidation gates without deliberately triggering server throttling; coordinate shared-IP holds and cache lifecycle in M11.

Verify every requirement listed above using its row in [requirements](../requirements.md). Read
[decisions](../decisions.md) before choosing formulas, accounting policy or a new source. Record actual checks and
unresolved blockers; historical PR test counts are not a fresh run. Private client evidence must stay private or be redacted.

## Fresh-session prompt

```text
Work on M05 (Verified public order collector) in matheusfiorin/eve-journal.
Read docs/briefs/agent-rules.md, README.md, RESUME.md, worker/README.md, then
docs/plans/industrial/README.md, requirements.md, decisions.md, specification.md,
evidence.md, review.md and tasks/M05-order-collector.md.
Planning branch: codex/industrial-plan-base. Snapshot status: draft; evidence: PR #21.
Check live Git/PR status and preserve existing work. Use an isolated feature branch.
Prerequisites: M04. For M01-M07 continue the existing PR, not a duplicate implementation.
For later milestones verify the accepted prerequisite code is actually on your base;
the planning branch contains main plus docs/checker, not the unmerged industrial stack.
Implement or review this scope: Continue #21 scripts/lib/industrial-orders.mjs and CLI; fixed public origin, bounded pagination, verified byte evidence and persistent holds.
Acceptance: Replay captured responses and inject 304/429/420/mixed/expired/corrupt/disk/lock failures; private operational output remains redacted. Close controlled live multi-page/conditional-revalidation gates without deliberately triggering server throttling; coordinate shared-IP holds and cache lifecycle in M11.
Honor mapped requirements and decisions; keep uncertainties explicit and private data private.
Do not invent game rates or treat current books as future fills. Keep optional work deferred.
Run python scripts/check_industrial_plan.py and python -m unittest discover -s tests -p test_industrial_plan_check.py.
Run repository checks appropriate to the implementation and report exact results/blockers.
Update milestone/task status and evidence only when justified; commit focused changes.
Do not merge, deploy or push main. A request merely to implement this task does not authorize publishing a PR.
```

The deferred M16 requires a new scope decision before implementation. M00 is a verification/maintenance task,
not a request to recreate the merged foundation. Apply those status guards when using the prompt above.
