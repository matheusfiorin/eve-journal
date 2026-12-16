# Industrial market quotations: phase 3A draft

`industrial-market.js` normalizes supplied regional-order pages and estimates acquisition or net-sale depth for a
declared docked NPC-station scenario. It is pure: no HTTP, clock lookup, cache, account access, order submission,
storage or logging. This prepares the market boundary; the phase-2B financial engine still accepts only declared
quotes. A market estimate is not silently relabelled as declared evidence or a live execution guarantee.

## API and observation packet

```js
const observed = normalizeIndustrialOrderBook(packet);
const beforeCharges = quoteIndustrialOrders(packet, request);
const result = quoteIndustrialOrders(packet, {...request, charges: {
  id: 'declared-charges', contextKey: beforeCharges.chargeContextKey,
  feesCents: 0, alternativeTransportCents: 0,
  observedAt: '2026-12-02T10:00:00Z', validUntil: '2026-12-02T10:05:00Z'
}});
```

The zero amounts and dates above are illustrative declarations, not app defaults or actual fees. Charges must describe
the whole current staged scenario. A quote is returned only when both complete observed depth and current explicit
charges are known.

An observation packet has `version: 1`, `query` and `pages[]`. The query has explicit `regionId`, `typeId`,
`orderType: all/buy/sell`, `tenant: tranquility`, `compatibilityDate: 2026-11-19`, `language: en`. Type-filtered English
books are the initial supported scope. Each page repeats the complete query plus one-based `page` and retains:

| Field | Meaning |
|---|---|
| `pageCount` | Parsed positive X-Pages value, not inferred from row count |
| `orders` | Complete parsed native body for that page; absent body differs from an empty array |
| `bodyRetrievedAt` | Original retrieval of the retained body |
| `validationStartedAt`, `validatedAt` | Latest matching resource validation interval |
| `lastModifiedAt` | Original Last-Modified observation/generation time |
| `expiresAt` | Actual response expiry, including the collector's reviewed cache policy |
| `etag`, `bodySha256` | Optional per-resource ETag and required original-body digest |
| `responseCompatibilityDate` | Reviewed operation version, currently `2020-01-01`, distinct from the request date |

Times are real ISO calendar instants with explicit zones and at most millisecond precision, normalized to UTC.
The pure module checks the digest's shape, not its cryptographic relation to network bytes. Its separate collector must
validate native schemas and compute/verify the digest from the exact retained body before constructing a packet.
The separate [Node collector draft](industrial-orders.md) implements this boundary, including exact source-number checks.
Metadata is an explicit caller assertion, not authentication. This pure module delegates 304/body cache reuse to that collector.

Every expected page must exist exactly once, use matching query filters, report the same page count and share a
known Last-Modified instant. Different page ETags are normal. Missing metadata/body, inconsistent generations or
expiry during collection leaves the book incomplete. The last validation must precede the earliest page expiry. Duplicate/conflicting orders or conflicting location/system
mappings reject the ambiguous input. A complete empty book means no depth. A common timestamp still does not make
paginated ESI responses transactional.

Native IDs/volumes are safe integers; remaining volume cannot exceed total volume. Prices are positive finite
numeric ISK/item values converted through their decimal representation into integer `ISK-cent` (100 = 1 ISK).
For example, 1.01 becomes 101 without rounding `1.01 * 100`. Finer-than-cent values, strings, unsafe amounts and invalid
known fields reject rather than coercing/rounding. BigInt handles intermediate arithmetic; JSON contains safe integers
only. This intentionally supports a subset of possible native numeric values; it does not declare the ESI schema
financially sufficient or prove the original lexical precision of an already parsed JSON number.

Reviewed enum values and additive native fields remain visible in deep-copied `native` records without interpreting
new fields. Bound work to 100 pages, 10,000 orders and 10,000 declared distances; native records have depth and
node limits plus a shared budget of 2 MiB of JavaScript code units for field names and string values. Charge context
keys have a separate limit of 2 MiB of JavaScript code units. These are application bounds.

## Scenario and eligibility

The request has `version: 1`, `basis: acquisition/net-sale`, positive `quantity`, explicit `asOf`, `station` and
`repackaged`. `station: {id, systemId, regionId, kind: npc-station}` is a declared docked execution location,
independent of the manufacturing and material-stock locations. Its NPC ID range is checked, but station ownership,
access and region membership are not looked up. Structures and unpackaged items are unsupported; unknown item or
station observations remain incomplete. Market-ineligible used BPOs/BPCs must never be relabelled as repackaged stock.

- Acquisition consumes sell depth at that exact station; cheap offers elsewhere do not become delivered materials.
- Immediate net sale consumes buy depth whose range covers that station. Station, solar-system and region scopes
  remain distinct. Numeric ranges need a declared shortest-stargate-jump distance from the execution system to the
  order's anchor system, except that a system is zero jumps from itself.
- `distanceProfile: {id, distances: [{systemId, jumps}]}` preserves these declared assumptions. Missing/null remote
  distance blocks a net quote if eligible bids leave a shortfall or the unknown bid meets or exceeds the last
  filled price. Tied bids can change fill order and expiry. A strictly cheaper bid cannot affect a fully matched
  sale. The later topology adapter must establish distances. No route, safety or access calculation is performed.
- Depleted and expired orders contribute no depth. Future-issued orders invalidate the observation. Effective
  minimum buy volume is the lesser of the posted minimum and remaining volume.
- Candidate prices sort ascending for acquisition, descending for sale. Issuance then ID breaks ties for deterministic
  estimates, not a guarantee of actual broker tie allocation. Native pages and order arrays are not mutated.

The baseline greedily fills price levels while respecting minimum quantities. It does not solve a constrained
minimum-lot optimisation: a shortfall can remain even if another allocation would cover the lot. Such output stays
incomplete. Fills/price steps describe independent estimates, not reserved stock; separate calls do not jointly reserve
or deduct shared depth.

## Execution and monetary policy

Policy `staged-price-levels-v1` assumes separate immediate requests at successive observed price levels. The
`steps[]` output makes those price/quantity stages explicit. It does not claim that one request at the worst price
limit receives a weighted average: CCP's broker matching description says immediate fills use the newly submitted
order's price. Actual fills may change between stages and always need a fresh client confirmation.

`grossCents` is known only for complete, eligible, current depth. `depth.fillsGrossCents` is the arithmetic for the
selected partial fills and must not substitute for a complete quote. Missing charges leave the final amount null,
while complete gross depth can remain visible.

The volume-weighted average price (VWAP) of the selected fills is available as `fillsVwap`. Divide
`numeratorCents` (gross before fees or transport) by `denominatorUnits` (filled quantity) for cents per unit.
For example, two units at 101 cents and one at 102 cents yield 304/3 cents per unit. Keeping both integers
preserves fractional cents. Partial depth uses only the units covered. Never apply this average to the shortfall
or submit it as a single limit price. Without fills, a current book or resolved eligibility, the field stays null.

`charges` requires an evidence ID, exact `contextKey`, `feesCents`, `alternativeTransportCents`, `observedAt` and
`validUntil`. No rates, tax rounding, skill/standing benefits or free transport are inferred. The context key binds
the query, source metadata/digests, selected fills, quantity, basis, valuation time, station, item state and declared
distances. Each fill contributes order ID, page, quantity and unit cents. The page digests cover the original
bytes. Native records remain in the returned fills. Regenerate older charge keys before confirmation.
It is a private consistency key, not a signature, authorisation or proof of market authenticity. Changing
those assumptions requires a new declaration; charges themselves must cover all steps of the current scenario.

| Basis | Final amount |
|---|---|
| Acquisition | Observed staged gross + final declared acquisition fees |
| Net sale / owned-material opportunity | Observed staged gross - final declared selling fees - alternative-sale transport |

Acquisition requires explicit zero alternative-sale transport; production-lot hauling remains separately priced by
the financial engine. Sale transport concerns only realising the alternative sale and must not be deducted twice.
Fee/transport amounts are final aggregate declarations, not estimates from a borrowed historical tax rate. Validity
requires observed <= asOf < expiry, and the output expires at the earliest book, selected-order or charge expiry.

A negative net sale amount remains signed and visible; it is not clamped into zero/free inventory. The current
nonnegative declared-cost contract cannot accept it automatically. In fact all market estimates use the distinct kind
`esi-orders-with-declared-charges`, which the phase-2B v1 API does not accept. The [v2 bridge draft](industrial-market-costs.md)
reevaluates original packets and binds actual allocations/transport; the versioned bridge must reconcile money,
signed values, physical allocation, evidence and scenario ownership before feeding financial lots. Merely changing
the kind to `declared` is not that bridge.

## Sources and remaining acceptance

Reviewed 2026-12-02:

- The retained [ESI source contracts](industrial-esi-contracts.md) pin native field/range enums, request compatibility,
  per-page identity, original observation time and incomplete-generation handling.
- CCP [Buy and Sell Orders](https://support.eveonline.com/hc/en-us/articles/203218932-Buy-and-Sell-Orders), updated
  2020-03-10, describes docked sell locations, buy ranges, stackable-market eligibility and matching at the submitted
  price. Staging is this application's explicit estimation policy derived from that description.
- CCP [Industrialist / Market Trading](https://www.eveonline.com/eve-academy/careers/industrialist) describes market
  offers in ISK. This supports the explicit ISK/item mapping; client financial reconciliation remains required.
- CCP [Revelations 2.0.1 notes](https://www.eveonline.com/news/view/patch-notes-for-revelations-2.0.1-1), 2007-07-03,
  documents minimum buy quantity shrinking to remaining volume. This is historical primary evidence, not an approval
  of all current execution edge cases or a source of current fee rates.

Remain in Draft pending maintainer review and an actual client/financial scenario. No native fee/rate conversion,
order-placement delay, regional history, ranking, complete HTTP collector or browser/Android consumer is added.
The separate [Node collector draft](industrial-orders.md) implements bounded collection, conditional body reuse, rate
holds and failed-refresh preservation. The [v2 material-cost bridge](industrial-market-costs.md) is implemented as a separate draft.
The separate [product-sale scenario](industrial-sales.md) reuses observed buy depth for planned output, retaining
actual outbound sale costs, signed economic profit and explicit margin operands without claiming future fills.
The phase-2A physical-rounding and phase-2B facility/financial gates
remain in force. ES2020 bundle tests establish a neutral runtime boundary, not actual Android QuickJS parity.

All scenario locations, charge evidence, fills and context keys are private. Keep them out of public logs/endpoints
and voluntary wing sharing until the later previewed/versioned sharing flow exists.
