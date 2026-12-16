# Product-sale scenarios: net proceeds, economic profit and margin

Status: pure draft engine implemented; maintainer review, a real financial/facility/client reconciliation, physical
rounding acceptance and application integration remain pending. No order is submitted or reserved. This delivery
models immediate sale against observed buy orders, not a future sell listing, guaranteed demand or realised profit.

## Entry points and scope

```js
import {industrialSaleContext, estimateIndustrialSale} from './industrial-sales.js';

const sale = {version: 1, moneyUnit: 'ISK-cent', mode: 'immediate-projection', id: 'hull-sale',
  contextKey: industrialSaleContext(snapshot, plan, costInputs),
  book: verifiedOriginalOrderPacket,
  scenario: {station: selectedNpcStation, repackaged: true, charges: null},
  transport: {from: costInputs.manufacturingSite, to: 'station-' + selectedNpcStation.id}};
const preview = estimateIndustrialSale(snapshot, plan, costInputs, sale);
```

`costInputs` uses [financial version 2](industrial-market-costs.md). Every call recomputes the physical plan and its
costs through `valueIndustrialMarketLot`; a previously returned cost estimate is not accepted as an input. The existing
v1/v2 cost APIs, tests and output shapes remain unchanged. Declared and observed material sources remain explicitly
distinguished by the existing financial engine. The sale side accepts original order packets, not a terminal amount,
average/adjusted reference price or a manual amount disguised as an observed quote.

The product type and complete output quantity come from the selected recipe and jobs, including units per run.
The cost input supplies the valuation time. Callers cannot override type, quantity, basis, time or totals in the sale
scenario. Missing/unsupported physical plans are not priced as saleable output. Structure execution, unrepackaged
products, future sell orders, partial-sale accounting and recursive jobs are outside this draft.

## Time, source and confirmation

The required `immediate-projection` mode and `observed-buy-orders-net-v1` policy mean: estimate the planned output at
the valuation-time buy book under the existing staged-price-levels execution policy. A production lot may finish
after that book expires. No current book establishes depth, price, access or execution when those products become
available. The engine does not advance a quote's timestamp to job completion, extrapolate prices or reserve orders.
For an admitted sale, `sale.quoteExpiresByCompletion` compares the effective quote expiry (including charges) with
the projected end of production assuming an immediate start at `asOf`. Expiry at that instant counts as expired.
The flag is null without admission. It does not change valuation-time proceeds. Even a false value cannot guarantee
a fill or account for delays and outbound travel.

The sale context binds the physical cost revision, valuation time and manufacturing site. A mismatch prevents sale
evaluation. Building this key checks the envelope and the physical plan without walking the market books.
Each estimate recomputes costs, material allocations and market admission. Changing
an unrelated material price does not pretend to change the product's buy book. Bindings are consistency keys, not
signatures, source authentication or permissions.

The preview exposes `sale.market.chargeContextKey` and independent complete gross depth where available. Supply
explicit final `scenario.charges` with that key, an ID, `feesCents`, `alternativeTransportCents`, `observedAt` and
`validUntil`, then reevaluate. The market key binds source provenance, actual fills, quantity, site, time and declared
distance assumptions plus the manufacturing origin. Moving the factory requires new freight confirmation,
even after regenerating the sale key and route endpoints. No fee or transport charge defaults to zero. Changed source bytes/metadata or fills invalidate
previous charge confirmation. The [collector](industrial-orders.md), not this pure engine, verifies original bytes.

Full-lot depth, freshness, minimum volumes, range and charge admission use [the market core](industrial-market.md).
An incomplete/wrong-product book leaves accepted sale amounts unknown; partial fills remain audit evidence rather
than a prorated profitable lot. The sale ID must not collide with active production-cost evidence. Product fills
cannot reuse an order ID already accepted for a material role. Separate estimates do not jointly deplete a book.

## Actual outbound transport and cost boundaries

`transport.from` must match the manufacturing site and `transport.to` the selected execution station token
`station-<id>`. Both endpoints and a final charge are required. When manufacture and execution share a station,
declare zero explicitly. A positive charge there raises `sale_transport_mismatch` and leaves net proceeds unknown.
This checks declared coverage only. Route safety, cargo capacity and shipping tariffs remain outside the calculation.

For a product sale, the market core's field `charges.alternativeTransportCents` represents the **actual outbound
transport of the produced lot**. The result names it `outboundTransportCents`. The role is explicit; it is not the
owned-material alternative-sale transport already included in production opportunity costs. `feesCents` is the final
declared charge for this sale. An immediate sale into existing bids normally incurs sales tax after Accounting.
Broker fees apply to listing a new order outside this mode. See [CCP’s fee guide](https://support.eveonline.com/hc/en-us/articles/203218962-Broker-Fee-and-Sales-Tax).
No raw tax, cost index, skill/standing formula, broker default or implicit percentage
conversion is introduced.

Production logistics in `costInputs` must cover the production inputs/assets to manufacture and exclude this outbound
sale leg. Deduct outbound transport and sale fees once, from gross sales. Opaque caller-declared amounts cannot prove
their own accounting composition; the caller must not also include sale costs inside production logistics/fees.

## Named arithmetic and exact margin operands

All amounts are safe integer ISK-cent, 100 per ISK. BigInt performs intermediate arithmetic; overflow fails instead
of returning an imprecise number. Given complete eligible gross sales `G`, final sale fees `F`, actual outbound
transport `T`, production economic consumption `E` and production cash outlay `C`:

- Net revenue = `G - F - T`.
- Total economic cost = `E + F + T`.
- Economic profit = net revenue minus `E` = `G - total economic cost`.
- Net cash change = net revenue minus `C`; it is distinct from economic profit.
- Profit margin = economic profit divided by **gross revenue**, not cost or net revenue.

The top-level `perUnit` gives exact `{numeratorCents, denominatorUnits}` pairs for gross revenue, sale fees,
outbound transport, net revenue, total economic cost, economic profit and net cash change. Each known lot amount
keeps its sign and uses the full physical output as denominator. Unknown amounts stay null. Partial fills may have
a `sale.market.fillsVwap` but cannot supply full-lot revenue. Production-only amounts remain in `costs.perUnit`.

`profitMargin` returns `{basis: 'economic-profit/gross-revenue', numeratorCents, denominatorCents}` rather than a
rounded floating percentage. A later consumer can format the percentage deliberately. Unknown numerator/denominator
stays null. BPO/BPC retained and consumed values follow the existing cost policy; a new reusable BPO affects cash and
production capital independently from operating profit.

`productionCapitalCommittedCents` retains the cost engine's upfront **production** capital. It is not total capital
until the sale, a funding schedule or a return-on-capital denominator. The cash-change arithmetic deducts the final
sale charges from proceeds; it does not prove those charges can be financed before settlement. No wallet affordability,
capital turnover, payback, cash-flow timing, revenue-per-day or ROI is inferred.

Negative net proceeds, negative economic profit and negative cash change remain signed. A complete scenario reports
`outcome: 'profit' | 'break-even' | 'loss'`; all incomplete/unsupported scenarios report `unknown`. A known zero differs
from absent data. Independently known proceeds/cost components remain visible when another component is missing.
For example, unknown retained BPO value can leave economic profit arithmetically known but capital and the overall
scenario incomplete. Neither a positive operand nor `sale.accepted` publishes an approved opportunity: `accepted`
only identifies an admitted sale observation inside the private estimate.

## Compatibility, limits and subsequent work

The shared module has no HTTP, wall-clock lookup, account access, storage, logging, DOM or order submission. Results
retain the recomputed cost evidence and product market evidence; they include private sites, fills and context keys
that must not reach public logs/endpoints. No pilot data is automatically attached. The underlying physical, financial
and market work limits remain; sale contexts are limited to 8 Mi code units and serialized complete results to 16 Mi.

Neutral ES2020 JSON-transport tests do not establish actual Android QuickJS parity or live financial/client acceptance.
The engine remains outside Build/the Android bundle until consumer integration adds the relevant packaging and parity
checks. No dependency, migration, workflow, process-rule, framework or hosting change is required here.

Next: reconcile a complete real lot and native fee/facility profiles; then review future sell-order/delay assumptions,
regional history and conservative/base/optimistic ranking before the Web/Android screens and versioned private sharing.
Losing or incomplete operations must never be presented as positive opportunities.
