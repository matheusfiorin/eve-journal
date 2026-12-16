# Industrial lot planning: phase 2A draft

This is the first physical-planning slice of the one-lot simulator. `industrial-lot.js` consumes the normalized
snapshot contract and a caller-declared plan, without HTTP, storage, DOM, installation or market access. It is not
connected to Build or the Android bridge. Financial valuation belongs to the separate declared-cost slice; no price/tax
defaults are imported from the existing starter planner. The feature is stacked on the phase-1 adapter PR until that
foundation merges.

## Contract

`planIndustrialLot(snapshot, plan)` first builds the conservative catalog through `buildIndustrialCatalog`.
The exact blueprint/product pair must resolve to a recipe-ready entry. Missing/incomplete recipes cannot produce
requirements; unsupported capitals remain unsupported. Catalog/source validation failures retain their catalog errors.

The plan version is `1`. Unknown scalar observations may be omitted or null; malformed values, duplicate identities,
unsupported fields and unsafe arithmetic throw `LotPlanError` rather than being coerced or silently ignored.

| Plan field | Contract |
|---|---|
| `version` | Exactly 1 |
| `blueprintTypeId`, `productTypeId` | Positive safe integers selecting one exact recipe |
| `blueprints[]` | Individual instances: unique local `id`, `kind: bpo/bpc`, `mePercent`, `tePercent`, `runsRemaining` |
| `jobs[]` | Caller-ordered jobs: unique local `id`, `blueprintId`, positive safe integer `runs` or unknown |
| `profile` | Declared `id`, `materialMultiplierBps`, `timeMultiplierBps`; absence stays unknown |
| `skills[]` | Required skill observations: unique `typeId`, `activeLevel` 0..5 or unknown |
| `slotCount` | Currently free manufacturing slots declared by the caller; zero differs from unknown |

ME is an integer percentage 0..10. TE is an even percentage 0..20, not a research-level index. A BPO has no finite
licensed-run field; a BPC needs its own nonnegative remaining runs. Copies do not pool capacity. Unknown kind/research
or insufficient licensed runs yields an incomplete estimate. Only instances referenced by jobs appear in the result.
Unrelated skill observations are not copied into the result. Missing required skill levels remain unknown, while an
explicit zero proves insufficiency. Skill observations establish declared prerequisites; they do not derive modifiers.

Each job requires at least one run. If the known runs plus one per unknown job exceed a copy's capacity, the planner
reports both `insufficient_blueprint_runs` and `unknown_runs`. This lower bound also detects a shortage with a declared licence limit and unknown blueprint kind.
The unknown kind still prevents inferring the remaining balance.
Exact usage and remaining runs for that copy stay unknown, as do lot totals and the schedule.

Multiplier basis points are integer factors 1..10000: **10000 means 1x**, and **9600 means 0.96x**. They cover all
declared non-blueprint effects for one pilot/facility profile; ME/TE are applied separately once. No facility, rig,
implant, skill or Alpha/Omega default is inferred. A profile requiring precision finer than one basis point cannot
be silently rounded into v1; retain it as unresolved until the contract is extended. A profile ID identifies an
assumption set, not proof that the game has validated it.

One request is bounded to 1000 instances, jobs and skill observations, 128 declared free slots and 100000 job-material
pairs. These are application
work/size bounds, not claims about game skill caps. All jobs use the selected recipe/profile, start with declared
slots free at relative time zero, and assume material/blueprint availability at the selected facility. Availability,
location, access, account state and existing jobs are not queried or verified.

## Quantity and time policy: job-quantities-v2

Reviewed primary sources on 2026-12-02:

- CCP [Material Efficiency Research](https://support.eveonline.com/hc/en-us/articles/203210542-Material-Efficiency-Research),
  updated 2024-07-15: ME has ten one-percent steps; reduce the complete job and round materials upward. Each listed
  material retains at least one unit per run.
- CCP [Time Efficiency Research](https://support.eveonline.com/hc/en-us/articles/203210512-Time-Efficiency-Research),
  updated 2024-07-15: TE has ten two-percent steps and applies to the complete manufacturing job.
- CCP [Blueprints](https://support.eveonline.com/hc/en-us/articles/203269951-Blueprints), updated 2024-08-29:
  originals have unlimited licensed manufacturing runs; copies have limited runs.
- CCP Greyscale's historical [EVE Industry - All you want to know](https://www.eveonline.com/news/view/eve-industry-all-you-want-to-know),
  2014-07-17: per-job rounding, per-run minimum, base-time seconds and a physical blueprint's exclusive use. Only those
  narrow statements support this policy. Its old tax tables, facility/team bonuses and Advanced Industry value are
  not current defaults.

For each material and each job, with base quantity `q`, runs `r`, ME percentage `m` and declared material factor `b`:

```text
raw = q * r * (100 - m) * b / 1000000
required = max(r, ceil(roundToHundredthsTiesToEven(raw)))
```

Plan version 1 is unchanged. Formula v2 replaces the direct ceiling in v1. Compute the quotient and remainder
with integer arithmetic. For nonnegative quantities, the final ceiling adds one unit only when the remainder
exceeds 5000 millionths of a unit. Exactly 0.005 above an integer stays at that integer. Other cent ties
cannot affect the final ceiling. The 49.005 tie was observed in a preview. Larger ties are synthetic tests. This policy matches the client previews checked so far. The help pages do
not specify the intermediate operation or guarantee it across profiles.

Apply the minimum per job and aggregate the rounded bills. Splitting a job can increase or decrease the total.
For example, with a base quantity of 7, ME 7 and a declared factor of 9900, two nine-run jobs use 58 each.
One eighteen-run job uses 117. Time calculations are unchanged.

Time uses native base seconds `s`, runs `r`, TE percentage `t` and declared time factor `b`:

```text
durationSeconds = s * r * (100 - t) * b / 1000000
```

Retain fractional seconds; do not infer how the client displays/rounds them. Internal integer microseconds make
scheduling arithmetic exact for the accepted inputs. Material quantities, units, runs and microsecond totals must
remain safe JavaScript integers or the request fails. BigInt is internal only; public results are JSON-safe numbers.
The neutral ES2020 bundle check does not establish actual Android/QuickJS runtime parity; integration retains that gate.

The existing collaborator-reported Rifter baseline is reused, not requested again: one run, TE 0, native 6000 seconds,
declared Industry-I factor 9600 and no reported facility bonus give 5760 seconds. This limited reported observation
does not validate every profile, material boundary or financial formula.

## Output and scheduling

Output contains the source release/table versions, exact selection, declared profile, required skill observations,
referenced blueprint states, per-job materials/units/durations, aggregate requirements, preserved recipe issue codes
and structured `{code,path}` planning issues.
It has no economic-cost, cash, capital, fee, profit or quote field.

- `estimated` means the declared physical inputs and recipe prerequisites suffice for this policy's estimate.
- `incomplete` preserves known per-job values and exposes unknowns/insufficiencies; it cannot yield a full schedule.
- `unsupported` retains the catalog's unsupported recipe gate. An absent/excluded recipe is unresolved.
- If any job's bill is unknown, the aggregate bill is null; a shorter partial bill must not appear complete.
- `slotSeconds` sums all requested job durations. `elapsedSeconds` is the estimated final completion offset, not
  delivery/sale time; incomplete scheduling leaves it null.

Jobs are scheduled in caller queue order onto their earliest available slot, ties choosing the lowest slot index.
A blueprint instance is locked for its job duration, including when other slots are free. This is deterministic
application policy, not an optimal job-partitioning algorithm; changing queue order may change elapsed time. Unknown
duration, required skills, copy capacity, research or free slots prevents publishing any complete schedule.

No recipe-ready/estimated status proves installation eligibility, inventory reservation, applicable client job-duration
limits, financial viability or market demand. Native maxProductionLimit is not silently treated as a per-job run cap.
Limits and a real installation scenario still need separate verification before an execution-facing feature.

## Financial input contract and separate valuation slice

Keep physical planning independent from valuation. The separate [declared-cost draft](industrial-lot-costs.md)
implements explicit cent units and final declared fee inputs; raw ESI/rate adapters and real reconciliation remain
pending. The cost inputs distinguish:

| Input | Required meaning |
|---|---|
| Material acquisition | ISK per item plus covered quantity, fees/basis, location/filter and observation/expiry provenance |
| Owned materials | Available item quantity and eligible net sale value/depth; ownership never implies zero economic cost |
| Installation | Per-job cost or separately validated EIV/index/tax inputs with explicit fraction/percentage units |
| Blueprint | Reusable BPO capital separate from consumed/allocated BPC expense and current cash outlay |
| Logistics | Explicit per-lot cost and origin/destination assumptions; unknown is not zero |

Adjusted/average ESI reference prices cannot replace acquisition or owned-material opportunity quotes. Economic cost,
cash outlay and committed capital need named denominators/bases and independent unknown states. Do not automatically
price BPOs at zero, expense their whole reusable value per lot, or allocate one BPC across copies with different ME/TE.
Raw ESI rate conventions and the unresolved Alpha tax profile retain their reviewed acceptance gates. This module
rejects financial plan fields so unsupported costs cannot be mistaken for applied inputs.

## Remaining acceptance

1. Maintainer review of this physical contract and the underlying phase-1 PR.
2. Client reconciliation for per-job material rounding boundaries, additional modifier profiles and job limits.
3. Review the separate declared-cost valuation and reconcile actual financial units/facility inputs; implement reviewed market adapters.
4. Actual QuickJS parity, browser packaging, UI and explicit versioned sharing when those consumers are added.

The engine performs no external action, persists no plan, and shares no pilot information. Source tests use retained
official projections; queue/research/profile mutations are labelled synthetic. Session counts and CI evidence belong
in the feature PR, not in this durable contract.
