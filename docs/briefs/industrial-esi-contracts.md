# Industrial Intelligence: ESI contract review

Status: five specification contracts and five public operational response sets reviewed/validated. Financial unit/client
reconciliation remains pending. The separate [phase-3A draft](industrial-market.md) adds pure order-book normalization
and staged-price quotations from supplied pages with declared charges. Scheduled/application collection, native rates and the
reviewed financial bridge remain pending; the observations below do not become live complete books.
The separate [Node collector draft](industrial-orders.md) now implements the supplied-page boundary with native/schema
and exact-byte checks, conditional reuse, persisted holds and complete-book publication. Its operational evidence is
separate from this specification review.

## Identity and retained evidence

The source is the captured OpenAPI 3.1.0 document requested with compatibility date `2026-11-19`, info version
`2026-11-19` and SHA-256 `2fb6fe45c1e8f1830f97d86f266472bb1f237b58aa70d749b4ba8112ff5a1e04`.
`tests/fixtures/industrial-esi/2026-11-19/contracts.json` retains five GET operations, their native parameters,
responses/extensions and referenced components. Projection and original-document hashes are distinct. Synthetic
test payloads are not captured orders, prices, indices or facility taxes.

The operations are public in this specification; no SSO or pilot data is needed. Supply the explicit compatibility
header/date and tranquility tenant. An operation's `x-compatibility-date: 2020-01-01` is its recorded last-change date,
not the date to substitute for the reviewed request profile. Do not globally advance existing consumers' dates.

The following documentation was reviewed at `esi/esi-docs` commit
`0f41658898480516986e1842b523447a3515caf2`:

- [Overview/versioning](https://github.com/esi/esi-docs/blob/0f41658898480516986e1842b523447a3515caf2/docs/services/esi/overview.md).
- [Best practices/cache](https://github.com/esi/esi-docs/blob/0f41658898480516986e1842b523447a3515caf2/docs/services/esi/best-practices.md).
- [X-Pages](https://github.com/esi/esi-docs/blob/0f41658898480516986e1842b523447a3515caf2/docs/services/esi/pagination/x-pages.md).
- [Rate limiting](https://github.com/esi/esi-docs/blob/0f41658898480516986e1842b523447a3515caf2/docs/services/esi/rate-limiting.md).

Compatibility dates can receive additive fields and enum values. The retained ESI schemas allow extra response
properties; preserve them without using unreviewed semantics. This differs from the selected SDE schemas' explicit
`additionalProperties: false`. Changed known types or unreviewed enum values fail this pinned schema review; refresh
the specification/evidence deliberately rather than weakening validation. The info date alone is not a schema digest.

## Public response evidence

A bounded diagnostic capture started at `2026-11-30T13:00:23.189Z` and completed five GET requests without failures.
All 24,541 returned records validated against the selected schemas; original body digests were checked. Region
10000002 and types 34/587 were diagnostic examples, not pilot locations, a selected production scenario or app defaults.

| Response set | Received rows | Important observation |
|---|---|---|
| Industry systems | 5,485 | Industry token group and Expires/Last-Modified received |
| Industry facilities | 2,321 | No row included `tax`; there is no observed zero-tax claim |
| Reference prices | 16,116 | Legacy error-limit headers received |
| Regional orders for type 34, side all, page 1 | 194 | `X-Pages: 1`, with 74 buy and 120 sell rows |
| Regional history for type 587 | 425 | Actual expiry was supplied despite no TTL extension in the selected spec |

`responses.json` retains eight labelled native records with indices, row digests and real HTTP provenance. Full bodies
stay outside Git; a later request to these mutable URLs is not expected to reproduce the same market body. This
evidence is distinct from synthetic test payloads. One filtered page does not establish a published/eligible financial
quote or completeness for other types, regions or locations.

All five actual `X-Compatibility-Date` response headers were `2020-01-01`, agreeing with the selected operation's
last-change metadata. The request profile remained `2026-11-19`. Preserve both values; do not overwrite the requested
cache identity or reject an earlier response version solely because it is not an echo of the request date. Unexpected
or incompatible response versions still need review.

## Route and dependency contract

All paths below are the exact unversioned paths in the selected specification.

| GET path | Necessary information | Downstream dependency / unknown handling |
|---|---|---|
| `/industry/systems` | `solar_system_id`, `cost_indices[]`; each index has `activity` and `cost_index` | Select manufacturing by activity, never array position. Missing manufacturing or duplicate activity is unresolved, not index 0 |
| `/industry/facilities` | Facility, owner, type, system and region IDs; optional `tax` | Match the chosen facility. Missing tax, permissions or bonuses cannot become a zero-tax/fully available facility |
| `/markets/prices` | `type_id`; independent optional `adjusted_price` and `average_price` | Adjusted price is the EIV input. Average price is not its fallback or an executable buy/sell quote |
| `/markets/{region_id}/orders` | Explicit `order_type`; optional `type_id`; page, order identity, buy/sell, location/system, price, remaining/minimum volume, range and issuance/duration | A complete, eligible book is needed for acquisition/opportunity cost and sale depth. A posted price alone is insufficient |
| `/markets/{region_id}/history` | Region and required type ID; daily date, average/high/low, order count and volume | Regional historical activity is not local guaranteed demand or immediate sale proceeds |

The source explicitly requires `order_type` despite its documented default `all`; send the intended filter rather than
relying on a validator default. Without `type_id`, its description says both buy and sell orders are returned. Do not
claim a side-filtered book in that case. History exposes no page parameter in this contract; do not copy the orders
pagination algorithm onto it.

## Units and domain boundaries

The intended business mapping is price/average/adjusted monetary values in ISK per item and history/order volumes as
item quantities; these numeric schemas do not annotate every unit or guarantee financial consistency. Confirm the
mapping against operational evidence before enabling calculations. No price, rate or time conversion is introduced.

In particular, `tax` and `cost_index` have numeric formats without unit/range bounds in this projection. Treat them as
raw received values until the applicable fraction/percentage convention and charging basis are confirmed. Do not
silently multiply/divide by 100, clamp values or reuse an old tax formula. A valid explicit zero is distinct from absence,
but one zero field does not establish that every other cost/fee is zero.

Schema validity also permits negative remaining volume, unsafe JavaScript integer IDs and duplicate activities.
The future adapter needs safe integer handling, finite amounts, positive/nonnegative quantities where appropriate,
consistent remaining/total volume, unambiguous IDs/activities, eligibility/range checks and monetary/rate domain
validation. JSON Schema `int64` support alone does not guarantee JavaScript precision. Preserve raw values and issues;
do not coerce numeric strings, invent defaults, round an identity or publish partial input as a complete quote.

Owned materials keep opportunity cost from eligible net sale proceeds, depth and fees. Adjusted/average reference
prices do not establish that opportunity cost. SDE recipes, ESI indices/prices and facility settings have separate
provenance and freshness; one common SDE release cannot establish a common observation time for market data.

## Pagination and snapshot consistency

For orders, start at page 1 and parse the case-insensitive `X-Pages` header as a bounded positive integer. Missing,
invalid or changing page metadata leaves completeness unknown. Require every expected page for the same region,
type, side, tenant, compatibility date and language before publishing a complete book.

Do not begin a collection at cache expiry. Keep page retrieval intervals and compare available `Last-Modified`
metadata. A missing page, inconsistent generation or repeated/conflicting order ID requires a new coherent collection;
silently deduplicating does not recover skipped orders. Page ETags can differ because the bodies differ; they are not
a shared snapshot identifier. Preserve the last complete book with its real age when refresh fails. Even coherent
cached pages are an observed quote interval, not a transactional guarantee of later execution.

## Cache and request limits

The captured operation extensions specify client TTL 3,600 seconds for systems, facilities and reference prices,
and 300 seconds for regional orders. History has no such TTL extension here; its response policy must be observed.
These are dated specification facts, not a universal hard-coded freshness rule. The diagnostic responses independently
showed Expires minus Last-Modified of 3,600/300 seconds for those routes. The history response's actual expiry was
`2026-12-01T11:05:00Z`; it must not inherit a made-up 3,600-second TTL from another operation.
Use actual cache metadata, conditional requests and per-resource validators. A 304 reuses a matching stored body;
without that body it cannot mean a valid empty result. Keep the body's observation/change time separate from the
latest validation time and retain quote assumptions when recomputing a revision.

Cache identity includes path/query filters, page, tenant, compatibility date and language. Record actual Cache-Control,
Expires, ETag, Last-Modified and retrieval times when available; avoid cache-busting query parameters.

The dated rate extensions describe a shared `industry` group of 150 tokens/15 minutes for systems/facilities and
`market-order` of 12,000 tokens/15 minutes for orders. These are token budgets, not counts of successful requests.
The reviewed docs assign 2XX/3XX/4XX/5XX token costs of 2/1/5/0, excluding 429 from the 4XX charge. Routes without
this extension are not unlimited: older error limiting or server-side holds can still apply. Use actual headers to
track groups and holds; honor Retry-After in seconds and legacy error-reset information. Bound retries and concurrency;
never retry indefinitely or publish an incomplete response set as fresh data.

## Review outcome and later acceptance

The specification shapes, optional/required fields, pagination, cache/rate metadata and unknown-value policy are
reviewed and tested for this dated source. This closes the specification-review item, while keeping these later
acceptance checks explicit:

1. The diagnostic bodies/headers above establish observed shapes, not all pagination/cache state transitions. Test
   multi-page refresh, 304 body reuse, rate-limit holds and incomplete publication when implementing the collector,
   preserving each region/type/facility selection, filters, observation interval and independent freshness.
2. Confirm actual units/rate conventions and one reconciled client scenario before approving cost, net proceeds or
   time calculations. The [reported Rifter client-time baseline](industrial-source-validation.md#collaborator-reported-client-check)
   agrees for its declared scenario; schema tests and that single check do not approve broader financial formulas.
3. Keep contract tests separate from the implemented normalization/collector tests and their labelled operational
   evidence. Neither specification validity nor successful collection approves financial results or client formulas.
