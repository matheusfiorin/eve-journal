# Market material costs: financial contract v2 draft

The v2 entry point connects the pure physical planner and order estimator to the lot's economic cost, new cash and
gross upfront capital. It reevaluates supplied observation packets for each actual material allocation. It does not
convert a caller-supplied terminal estimate into declared evidence. No HTTP, clock lookup, inventory read, persistence,
installation, ranking, revenue, UI or sharing is added. Native rates and real client/facility reconciliation remain gates.

## Versioned API

```js
import {marketLotCostContext, valueIndustrialMarketLot} from './industrial-costs.js';

const input = {...costInputs, version: 2, moneyUnit: 'ISK-cent',
  contextKey: marketLotCostContext(snapshot, plan)};
const preview = valueIndustrialMarketLot(snapshot, plan, input);
```

`valueIndustrialLot` / `lotCostContext` remain the v1-only API, with the same validation and output contract. V1 still
rejects version 2 and market envelopes. V2 accepts only version 2, uses a distinct physical context and reports policy
`market-materials-upfront-v2`. A mismatched physical context prevents all monetary reuse before evaluating any book.

V2 retains v1's named upfront-funding arithmetic, reusable BPO treatment, individual BPC allocation, final declared
installation fees and production-logistics coverage. See [v1 costs](industrial-lot-costs.md). Money remains safe integer
ISK-cent, 100 per ISK. No native rate convention, hidden rounding or automatic asset amortisation is introduced.

## Per-unit amounts

V2 reports `perUnit.economicCost`, `perUnit.cashOutlay` and `perUnit.capitalCommitted`. Each known amount retains the
lot total in `numeratorCents` and the physical output quantity in `denominatorUnits`. Two runs yielding three units
each use six as the denominator. This preserves fractional cents without rounding or changing the lot totals.
An unresolved total leaves only its corresponding unit amount null. Unknown output quantity prevents all three
unit amounts. The capital figure distributes the upfront commitment across units for comparison and leaves
reusable blueprint value out of operating expense. V1 has no per-unit fields.

## Material quote envelopes

Each material's purchase/opportunity field can explicitly select either the existing declared-quote contract or:

```js
{
  id: 'material-purchase', kind: 'market-orders',
  book: verifiedOrderPacket,
  scenario: {station: selectedNpcStation, repackaged: true, charges: null},
  allocationKey: null
}
```

Only material roles support this kind. Blueprint values, job fees and lot logistics remain declared; neither used
BPO/BPC market eligibility nor facility-rate semantics are inferred. There is no automatic fallback from an unresolved
market to adjusted/average prices or a manual amount. Evidence IDs must be unique across both source kinds.

The engine supplies `version`, `basis`, `quantity` and `asOf` to the market estimator. They cannot be overridden in
`scenario`; its only fields are station, repackaged state, optional declared distance profile and final charges. Material
identity is checked against the packet query. Purchase and opportunity can use independently selected stations/books.
The financial `asOf` must satisfy the market estimator's timestamp and freshness contract; an older embedded quote time
cannot make expired data usable. No weighted total is prorated after changing the split between owned and bought units.

Known owned balance is consumed first, up to requirements; only the shortfall is priced for purchase. Missing balance
remains unknown and produces no evaluated market role. A known zero allocation needs no quote for that role. Output
retains only consumed quantities and used stock sites, without copying the full available balance or unused stock site.

### Explicit confirmation

A preview with unconfirmed envelopes preserves complete gross depth where known and returns:

- `marketEvidence[].expectedAllocationKey`: expected financial material/time/location binding.
- `marketEvidence[].valuation.chargeContextKey`: the estimator's current source/fill/scenario binding.
- Source metadata, chosen fills, missing-charge diagnostics and independent known totals, where applicable.

The caller must confirm the allocation key and supply actual final charge amounts/window using that charge context.
No preview automatically declares zero fees, zero transport or financial completeness. The distinct keys are consistency
bindings, not signatures or permissions. The physical context covers source/recipe/jobs; the allocation key covers
current material requirements, consumed/purchased split, used stock origin, market site, manufacture site and valuation
time. Changing full available stock without changing consumed allocation does not reveal or unnecessarily bind surplus.

An unchanged material allocation can use still-valid observations across an explicitly reconfirmed physical revision;
the top physical context must always match and every needed market role is reevaluated. Quotes are not whole-plan
authorisations. Charge bindings independently cover source metadata/digests, actual fills, quantity, site and declared
distance assumptions. The records are private and must not be logged or published.

### Alternative-sale transport

For immediate purchases from sell orders, `feesCents` normally covers zero broker fees and zero buyer tax.
For an immediate sale of owned stock into buy orders, declare the seller's sales tax after Accounting.
Listing a new order is outside this mode. See [CCP’s fee guide](https://support.eveonline.com/hc/en-us/articles/203218962-Broker-Fee-and-Sales-Tax).
The net-sale charge key includes the inventory origin. Reconfirm freight after a move even when quantity,
station and order fills are unchanged.

An opportunity envelope also requires `transport: {from, to}`. `from` must match the used inventory site; `to` must match
the market station token `station-<id>`. Even same-site/zero-haul scenarios require that declaration plus an explicit
zero alternative transport charge. A positive charge with identical endpoints raises `market_transport_mismatch`
and leaves the net opportunity contribution unknown. Independent purchase cash remains available. Unknown origins,
missing coverage or inconsistent endpoints also prevent using the net value. The check covers declared routes only.
Navigability, cargo capacity, access, safety and shipping tariffs remain unverified.

Alternative-sale fees/transport are deducted in opportunity value only. Acquisition fees enter its final purchase
amount, and alternative-sale transport is unsupported on acquisition envelopes. Actual production logistics remains
separately declared and must cover purchased material origins derived from the market station, plus used owned stock
and referenced assets. It is not assumed free or silently included a second time in market acquisition.

## Evidence and conservative admission

V2 adds `marketEvidence`, retaining each evaluated role's expected/supplied allocation key and full pure market result.
The general `evidence` ledger keeps kind `market-orders`, links its market record and marks `accepted`; its accepted
`totalCents` is null when admission fails. `evaluatedTotalCents` preserves a computed result even when not admitted.
A missing book or scenario still counts toward the role limit and records a rejected ledger entry with unknown
amounts and timestamps. Declared evidence keeps its original kind and shape. A caller cannot pass a raw order book
as a declared quote.

The engine reevaluates depth, freshness, eligibility and final declared charges through [the market core](industrial-market.md).
Input body digests remain caller assertions at this pure boundary: use the [verified Node collector](industrial-orders.md)
to validate original bytes/schemas. The shared engine does not authenticate remote data or recreate source bytes from
parsed numbers. Accepted order IDs cannot overlap between evaluated roles in a lot. Separate lot calls are independent
estimates and do not reserve or jointly deplete stock.

Negative net sale proceeds remain signed in market evidence. V2 does not invent an accounting/disposal policy, clamp
them to free stock or produce negative committed capital. Their opportunity contribution stays unknown with an explicit
issue; independent known new-cash costs can remain visible. A genuine computed zero with complete current evidence is
different from missing data or an implicit ownership discount. Partial/mixed/stale books, missing fees and unresolved
eligibility that can change a fill prevent a complete quote. For owned stock, an unknown-range bid below the last
filled price cannot affect a fully covered sale. Ties and shortfalls still require distance evidence.

Malformed financial envelopes raise `LotCostError`; malformed market packets/scenarios retain the market core's error
type. Unknown but structurally valid observations keep contributions null. Aggregate work is bounded per valuation to
100 evaluated roles, 1,000 pages, 20,000 rows across distinct packets and 8 Mi code units of serialized market evidence.
When both roles use the identical packet object for a material, count its pages and rows once.
Distinct copies count separately. Each role still validates its own fills and consumes evidence space.
Allocation keys are limited to 4,096 code units. These are application limits, not game limits or a record allowlist.

## Acceptance and subsequent work

The [approved feature decisions](industrial-intelligence.md), v1 cost policy, market/collector contracts and their
primary-source review remain the basis. This delivery changes source admission and auditability, not native tax/time
formulas. Synthetic collector-to-financial tests do not establish a current real economic scenario. Keep Draft pending
maintainer review, real client/facility/cost reconciliation and broader source acceptance. Physical rounding gates remain.

The neutral ES2020 JSON-transport check is not Android QuickJS parity. The application still does not import this cost
engine into Build or the Android bridge. The separate [product-sale draft](industrial-sales.md) recomputes v2 costs
and observed-buy-order proceeds, retaining signed profit/cash change and an explicit gross-sales margin denominator.
Native fee/rate profiles, topology proof, future listing/delay scenarios, regional history, ranking and private versioned
UI/shared plans remain later work. No process-rule, dependency, migration,
deployment packaging, framework or hosting change is required for this unintegrated pure engine.
