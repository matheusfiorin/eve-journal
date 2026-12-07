# Industrial Intelligence reconstruction

The user asked to follow “Plan and consolidate ongoing feature.md”: reconstruct the proposal and open SamukaM PRs,
create traceable planning artifacts and a deterministic checker, independently review them and commit a development base.
This is a 2026-12-07 snapshot, not recovery of the lost conversation and not a new production feature implementation.

## Read and resume

1. [Requirements](requirements.md): 61 indexed requirements, including optional/deferred scope.
2. [Decisions](decisions.md): 31 decisions with approval/inference/proposal distinguished.
3. [Specification](specification.md): 17 milestones and dependency/status table.
4. [Evidence](evidence.md): proposal/PR identities, actual production deltas and known gaps.
5. [Review](review.md): independent coverage and contradiction findings, acceptance cases and checks.
6. [Tasks](tasks/): one task per milestone, each with a self-contained fresh-session prompt.

Proposal: supplied `Proposta tecnica EVE.pdf`, 24 pages, SHA-256 `01106bc180ea7352b2761cfd3e3cdcdb956df5ed15d75830f928f5de3d80a4a7`.
The local PDF is not copied into this public repository. Its analysis-only/no-edit restrictions describe the earlier
analysis stage; the current MD authorizes these planning documents, checker and commit. It does not authorize changing
production behavior or merging the draft stack. Later approved brief decisions take precedence over tentative PDF choices;
PR behavior is evidence of implementation, not proof of founder approval of every inferred policy.

## Base and use

Branch: [codex/industrial-plan-base](https://github.com/matheusfiorin/eve-journal/tree/codex/industrial-plan-base).
Base main: `33182f1` (full identity in evidence). This branch adds only planning/checker artifacts.

```sh
git fetch origin
git switch -c codex/industrial-next origin/codex/industrial-plan-base
python scripts/check_industrial_plan.py
python -m unittest discover -s tests -p test_industrial_plan_check.py
```

Choose the task prompt from the specification table. Existing PR work follows #17 -> #18 -> #19 -> #20 -> #21 -> #22 -> #23;
none is merged by this planning delivery. For new implementation, first integrate accepted prerequisites on the chosen
base through normal review; do not assume they exist just because their task is documented.

## Validation contract

The standard-library Python checker validates IDs, reciprocal links, dependency cycles, task metadata/paths and coverage.
It does not prove mechanics, semantics, implementation, CI or financial profitability. A successful audit can include
planned and deferred requirements: status is intentionally independent of structural coverage. Run mutation tests too.
Use Python 3.10+; no additional Python packages are needed. `--root PATH` checks another repository checkout.

## Continuity

Durable evidence, decisions, open gates and handoff prompts are committed together so interrupted sessions can resume.
Refresh PR state before each implementation; do not replace this snapshot silently. Update evidence, status and mappings
in the same change, rerun the checker and record tests. Remaining product blockers are M08-M15 plus review/acceptance of
M01-M07. M16 is optional. The existing Build UI remains the starter planner until explicit consumer integration.
