# Industrial lot costs: phase 2B draft

The v1 API in `industrial-costs.js` values the phase-2A physical plan using explicit, declared cost evidence. It is a pure private
estimate: no HTTP, clock lookup, inventory read, installation, storage, UI or sharing. The existing starter planner
and its tax constants are unchanged. Actual financial/client reconciliation and market-adapter approval remain gates.

The separate [v2 material-market entry point](industrial-market-costs.md) reevaluates observed order packets without
changing this v1 contract or relabelling market evidence as declared. Its acceptance gates remain explicit.

## API, units and context

```js
const contextKey = lotCostContext(snapshot, plan);
const result = valueIndustrialLot(snapshot, plan, {...declaredCosts, contextKey});
```

The engine recalculates the conservative physical plan; it does not trust a caller-forged bill. `contextKey` is the
JSON representation of that complete physical result wrapped with cost version 1, limited to 8388608 JavaScript code
units. It binds recipe/source versions, jobs, individual copies, research, profiles, skills, slots and requirements.
It is a consistency key, not a hash, signature, authentication token or market-freshness proof. A mismatch rejects
all monetary reuse and returns the expected key with null totals. Context keys contain private plan assumptions;
do not publish or log them. Revisions may need new quantity-specific evidence even when a physical key is unchanged,
for example after changing the available owned balance.

Cost version 1 requires `moneyUnit: 'ISK-cent'`: one integer cent is **0.01 ISK**, with output `unitScale: 100`.
For example, a declared 2.00 ISK/item is `unitCents: 200`; an installation fee of 1.00 ISK is `totalCents: 100`.
This is an internal application unit, not an assertion that raw ESI fields arrive in cents. No float/string coercion,
implicit percentage conversion or rounding of finer precision occurs. Future raw ESI adapters must establish units
and a charging/rounding policy before constructing this contract. BigInt handles internal arithmetic; JSON output
uses safe integer cents. Overflow fails instead of returning an imprecise amount or infinity.

## Declared input

| Field | Meaning |
|---|---|
| `version`, `moneyUnit`, `contextKey` | Exactly 1, ISK-cent and the matching physical context |
| `asOf` | Explicit valuation instant with real ISO calendar date and timezone; no default current time |
| `manufacturingSite` | Opaque local site reference, independently selected from purchase/opportunity sites |
| `materials[]` | `typeId`, nonnegative `ownedQuantity`, owned `inventorySite`, purchase and opportunity quotes |
| `blueprints[]` | Referenced physical `id`, `origin: owned/purchase`, owned `inventorySite`, full-value quote, optional BPC allocation |
| `jobFees[]` | Physical job `id` and final installation quote for that job at the manufacturing site |
| `logistics` | Explicit aggregate quote plus declared `{from,to}` route coverage |

Missing observations remain null/unknown. Invalid domains, unsupported fields/units/kinds, duplicate row/quote IDs,
unrelated cost rows and unsafe amounts raise `LotCostError`. Input arrays are bounded to 1000 rows/route legs each.
Only required material quantities and referenced blueprints are valued; unused inventory is not committed to the lot.
Breakdown rows retain the inventory site of used owned materials and referenced owned blueprints so declared transport
coverage is auditable per item. They do not copy the full available inventory balance or unused stock-site observations.

### Quote contract

Each supplied quote has these fields; missing observations prevent its amount from being used:

- `id`: unique local evidence reference; `kind: declared` is the only supported source kind in v1.
- `subject`: exactly `material:<typeId>`, `blueprint:<instanceId>`, `job:<jobId>` or `logistics:lot`.
- `basis`: `acquisition`, `net-sale`, `installation` or `logistics`, matching its role.
- `quantity`: the exact quantity priced, not a larger weighted quote to prorate. Insufficient coverage is incomplete.
- Exactly one known `unitCents` or `totalCents`: a constant all-in unit amount or the final amount for that exact
  quantity. Total quotes support multi-price depth without inventing an average. Zero is valid only when explicit.
- `site`, `observedAt`, `validUntil`: retain the declared place and original observation/validity window.

Valuation and quote timestamps accept UTC or offsets through ±14:00, with up to three fractional digits.
Reject finer precision because truncation to milliseconds can make a future observation appear current.

Evidence must satisfy `observedAt <= asOf < validUntil` with `observedAt < validUntil`. Unknown, future or expired
evidence does not become zero and its observation time is not advanced. These are declared validity assumptions,
not verified server TTLs or a transactional execution guarantee. Market observations remain independent of SDE dates.
Cleaned used evidence is retained for audit; unrelated/unused quotes are not promoted into the result.

An acquisition quote includes all declared acquisition charges, excluding production-lot logistics priced separately.
A net-sale quote is the opportunity value after all costs needed to realise that alternative sale, including applicable
depth, fees and alternative-sale transport. Do not deduct the same costs again. A constant unit quote is suitable only
when that amount applies to every priced unit; aggregate fees or mixed depth require a final total quote.

Owned quantities are consumed first up to the bill. Only the shortfall is purchased. Missing owned balance is unknown,
not an instruction to buy everything. No available market is not a zero-value quote. Adjusted/average reference prices
cannot automatically substitute for acquisition or opportunity evidence. The future market adapter must establish
actual eligibility, range, depth and completeness before any executable-price claim.

## Named policy: declared-upfront-v1

Let `P` be purchased-material acquisition, `O` consumed owned-material net opportunity value, `I` installation,
`L` declared lot logistics, `D` consumed BPC value, `A` newly acquired full BPO/BPC value and `B` full value of referenced
already-owned BPO/BPC instances. The policy reports three distinct amounts:

```text
economicCost = P + O + I + L + D
cashOutlay = P + I + L + A
capitalCommitted = P + O + I + L + A + B
```

Capital means gross resources committed at the start under the explicit assumption that acquisitions, installation
and transport are funded upfront and each referenced blueprint is committed in full. It is not cash still needed,
end-of-lot liquidation value, a balance-sheet measure or an optimised rolling working-capital peak. No later sale
proceeds or resource recycling are subtracted. Only the material units consumed are committed, not surplus stock.

Reusable BPOs are capital rather than a full-value per-lot expense. This baseline has no amortisation, asset-price
forecast or financing charge. An owned BPO has no new acquisition cash; a new BPO requires its full acquisition amount.
Unknown BPO value can therefore leave capital unknown while operating cost and cash remain known. Derived zero cash
for already-owned assets or zero expense for reusable BPOs differs from guessing an unknown asset price as zero.

### Individual copies

Full BPC value is committed once per physical instance, not per job. New purchases require the whole purchase amount,
even if some runs remain after the lot. When all known remaining runs are consumed, the whole accepted basis becomes
economic consumption. For partial use, require an explicit `allocation: {runs, basisCents, consumedCents}`:

- `runs` must equal the instance's total used runs in this plan.
- `basisCents` must equal its current accepted full acquisition/net-sale value.
- `consumedCents` must be known, nonnegative and no greater than that basis; full exhaustion must consume all of it.
  A caller may explicitly allocate zero to partial use and retain the entire declared basis. Missing amounts stay unknown.

The engine does not invent linear price per run or pool copies with different ME/TE. Allocation is a declared valuation
policy bound to the current instance/basis, not a prediction of resale depreciation. `retainedValueCents` is the declared
basis less allocated consumption, not a fresh sell quote. Missing partial allocation can leave economic cost null while
cash and committed capital remain known. BPO allocation fields are unsupported instead of silently ignored.

If the material bill is unknown, the planner still validates blueprint and job IDs, valuation time and
manufacturing site. When the recipe is ready it retains independently known blueprint values and job fees.
An incomplete recipe emits neither. A charge still requires a referenced, declared blueprint instance. Material membership checks
wait for the bill, and freight and lot totals stay unknown until the required materials are known.

### Installation and logistics

Declare the lot freight quote at its manufacturing destination (`logistics.quote.site === manufacturingSite`).
Route coverage alone cannot validate a quote at a pickup site.

Use a final declared fee for each job, with subject and manufacturing-site checks. Rates and tax defaults are not
inferred. Transport requires an explicit amount, even zero, and known origin/destination coverage for purchased inputs
and referenced owned stock/blueprints. Directed reachability of the declared legs must cover each origin to manufacture.
This verifies declared coverage only, not actual gates, volume, cargo capacity, access, safety or navigability. An empty
route set is an explicit no-haul declaration only when all required origins already match the manufacturing site.
The declared quote must cover the current quantities and origin split; changes to ownership/location allocations
can require re-quoting even when the physical key is unchanged. V1 checks reachability, not transport pricing/capacity.
An unknown material split or blueprint origin leaves route coverage unresolved. The logistics amount and all three
lot totals stay null even with a declared zero fee. Independent job fees remain available for inspection.
Product-sale fees/revenue are not automatically priced here;
later sale/ranking calculations must account for the complete selling scenario without double counting.

## Illustrative arithmetic (synthetic)

For 31 required units, 10 owned at a net opportunity value of 1.50 ISK/unit, 21 purchased at 2.00 ISK/unit, a 1.00 ISK
installation fee, 2.00 ISK logistics and a referenced owned BPO valued at 500.00 ISK:

| Measure | ISK |
|---|---:|
| Economic consumption | 60.00 |
| New cash outlay | 45.00 |
| Gross upfront committed resources | 560.00 |

The owned inputs contribute 15.00 ISK even though they require no new purchase cash. The reusable BPO contributes
500.00 ISK to capital, not operating expense. This is an executable synthetic test example, not observed game prices.

## Source review and acceptance gates

Reviewed 2026-12-02: CCP [Manufacturing](https://support.eveonline.com/hc/en-us/articles/203210292-Manufacturing)
describes chosen-facility costs; [Viridian notes](https://www.eveonline.com/news/view/viridian-expansion-notes),
2023-06-09, describe EIV-based installation components and an Alpha rate of 0.25%. The
[Alpha/Omega help](https://support.eveonline.com/hc/en-us/articles/213020969-Alpha-and-Omega-Clone), updated 2026-02-04,
still states 2%. This conflict does not approve either as a current default. Historical SCC/research changes also do
not establish one timeless manufacturing rate. No automatic EIV/index/rate conversion is implemented here; final
declared job fees allow meaningful estimates without importing unreviewed rates. Raw ESI conventions retain the
[source-review gates](industrial-esi-contracts.md#units-and-domain-boundaries).

`estimated` means complete declared inputs under this policy, not a live eligible market opportunity. `incomplete`
preserves independent known totals/components while marking unresolved inputs; physical incompleteness also prevents
a complete overall status. Unsupported physical recipes cannot produce monetary totals. No profit, margin, ROI,
ranking, available-wallet check or installation is returned.

Remain in Draft pending maintainer review, actual cost-unit/facility/client reconciliation and reviewed market adapters.
The physical rounding/job-limit gates in phase 2A remain in force. The neutral ES2020 bundle test is not actual Android
QuickJS parity. UI integration, persistence and versioned voluntary sharing remain later work. All outputs, sites,
evidence and context keys are private plan data; the engine performs no network action or logging.
