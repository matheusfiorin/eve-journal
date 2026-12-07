# PR market reconstruction evidence

Snapshot: 2026-12-07 (America/Sao_Paulo). Source: GitHub connector metadata and submitted-review lists; fetched Git objects; actual production diffs and the matching industrial briefs. This is a reconstruction audit, not approval of game formulas or a new live financial acceptance run. No production code changed, branch switched, test assertion changed, or PR merged.

## Method and status

The linked open-author query contains #17–#23. This report covers #20–#23. Read actual `git diff <base>...<head>` production changes, the full market collector/CLI, financial additions, sale engine, and corresponding briefs. Line counts are Git numstat added/deleted lines, including comments/blank lines in runtime JS/CLI files, excluding tests, Markdown and fixtures. They are incremental against each PR's selected stacked base, not cumulative against main and not code already deployed.

GitHub reports all four PRs open, Draft, merged=false, with zero submitted reviews at audit time. Their `mergeable=true` is mechanical metadata, not maintainer approval. Latest fetched main was `33182f195644fe63ab3f5006b2c683ba05b9c7a9`; do not assume these PRs include its later changes.

| PR | Base ref and SHA | Head ref and SHA | Production + / - | All changed files |
|---|---|---|---:|---:|
| [20](https://github.com/matheusfiorin/eve-journal/pull/20) | feat/industrial-lot-costs, c47df8706ec2acbd357d419949f52f0f5f73fa73 | feat/industrial-market-quotes, c0118f058552b5cdbc23763df9cf5ba66b48892e | 225 / 0 | 6 |
| [21](https://github.com/matheusfiorin/eve-journal/pull/21) | feat/industrial-market-quotes, c0118f058552b5cdbc23763df9cf5ba66b48892e | feat/industrial-order-collector, 129d2fe9cea4dc3a5c6e721e256d95082b7a8406 | 327 / 0 | 8 |
| [22](https://github.com/matheusfiorin/eve-journal/pull/22) | feat/industrial-order-collector, 129d2fe9cea4dc3a5c6e721e256d95082b7a8406 | feat/industrial-market-costs, 522aa7ec3567842561a38a1d0d1f3184c8d4ab1b | 74 / 15 | 8 |
| [23](https://github.com/matheusfiorin/eve-journal/pull/23) | feat/industrial-market-costs, 522aa7ec3567842561a38a1d0d1f3184c8d4ab1b | feat/industrial-sale-scenarios, a958a455ac2dfd338a5e192c20fe7257142746f5 | 97 / 0 | 7 |

Dependency order: #17 → #18 → #19 → #20 → #21 → #22 → #23. Do not independently merge the tip while representing its dependencies as approved. Retarget and revalidate each after preceding merges, preserving review evidence.

## #20: supplied market book and immediate depth

Production file: `industrial-market.js` +225/-0. New tests +308 lines; new brief `industrial-market.md` +141; README and feature/ESI briefs updated. Full diff +683/-2.

Actual exports: `normalizeIndustrialOrderBook`, `quoteIndustrialOrders`, version/compatibility constants and typed error. `normalizeIndustrialOrderBook` enforces complete query identities, pages, known times, generation coherence, native integer domains, duplicate IDs, type/side consistency and bounded copied native extension data. Parsed ISK prices convert by decimal representation into safe integer ISK-cent; BigInt intermediates prevent overflow. Missing source metadata/expiry makes a book incomplete. Digest shape validation does not authenticate bytes.

`quoteIndustrialOrders` handles acquisition at the exact station and net-sale against eligible buy range. Supported initial execution is declared NPC station plus repackaged goods. Structure/unrepackaged inputs are unsupported. Numeric buy ranges require declared shortest-stargate distances; unknown eligibility blocks a complete quote. Candidates sort by price, issue time, order ID; minimum-volume constraints and available depth apply. Greedy allocation can remain incomplete even when some other minimum-lot allocation might fill the lot; it is not an optimizer.

Decision `staged-price-levels-v1`: fills are hypothetical successive immediate requests at observed levels, not one broker request at a worst-price limit. This distinction is needed because weighted depth is not automatically an executable broker total. Charges must explicitly bind source, fills, quantity, time, site and distance assumptions. Unknown charges remain unknown. Signed negative net proceeds remain signed. Production hauling is a separate cost. The module has no HTTP, storage, account access, implicit clock, execution, history, ranking or UI consumer.

Remaining gates: actual docked-client execution reconciliation, staged prices/minimum quantities, topology provenance, native fee/rate semantics. The digest/authenticity gap is addressed by #21; material financial admission by #22. Neither validates all remaining client behavior.

## #21: verified, private public-order collector

Production files: `scripts/lib/industrial-orders.mjs` +304/-0; `scripts/collect-industrial-orders.mjs` +23/-0. Tests +328 lines; `industrial-orders.md` +125; four existing docs changed. Full diff +797/-9.

Actual `collectIndustrialOrders` uses fixed ESI origin, public credential-free GETs, explicit region/type/side, manual redirect rejection, pinned native OpenAPI projection, exact decoded-byte SHA-256 and pre-conversion JSON numeric literals (Node 24+ reviver context). Pure packet normalization follows schema validation. Requests are sequential, bounded and timestamped; no scheduler or app pipeline integration is introduced.

Cache behavior is concrete: verified immutable bodies plus one per-query pointer; read-back before atomic pointer replacement; exclusive collector lock whose ownership is checked and never stolen by timer; old packet remains on failed refresh. Fresh valid entire book uses no HTTP. Matching 304 preserves original observation/retrieval time. Incompatible ETag/generation marks deferred unconditional recovery after reported expiry. Whole-book pages must agree on generation/page count. Age/max-age and response delay bound actual freshness; no fabricated five-minute default.

Rate holds persist in private state across selections. 420/429/server Retry-After, legacy error budget and market token windows are respected. Unknown headers fail closed. Fallback cooldowns and five-token reserve are explicit conservative application choices, not facts about undocumented server resets. Cache files/CLI summaries omit public planning selections; CLI outputs operational counts/codes, not region/type/prices/paths. Status `retained` means previous evidence exists, not that it is still financially usable. Consumers must still apply asOf/expiry.

Remaining gates: broader live multi-page/304/rate-transition acceptance; caller coordination for other consumers sharing an IP; cache retention/eviction is unimplemented; atomic rename is not fsync-backed power-loss durability. No actual topology, native fees, order execution, history, UI or sharing. Node-only tool does not establish Android parity.

## #22: market-backed material costs without changing v1

Production file: `industrial-costs.js` +74/-15. Adds tests +281 and `industrial-market-costs.md` +118; five existing docs updated. Full diff +492/-24.

Actual v2 entry points `valueIndustrialMarketLot` and `marketLotCostContext` wrap a version-aware `valueLot`; existing v1 `valueIndustrialLot` and `lotCostContext` remain declared-only, and v1 rejects v2/market input. A material may explicitly use declared or `market-orders` evidence, but blueprints, job fees and logistics remain declared. No terminal total may be rebranded as source evidence.

The financial engine derives actual bought/consumed-owned quantity and asOf, checks product type, reconfirms allocation/site/time bindings, and reruns depth/freshness/range/charges for original packets. Allocation consumes known stock first, then buys the shortfall. Zero allocation needs no quote; missing stock remains unknown. Consumed quantities/sites are retained, not full balances or unused stock origins.

Opportunity is eligible net sale less final selling costs and alternative transport. Transport endpoints must cover used-stock origin to sale station. Production logistics are separately declared and cover actual input/asset origins. A negative net observation remains signed in evidence but contribution stays unknown: there is no invented zero-cost disposal/negative-capital policy. Accepted order IDs cannot overlap across material roles. Independent known cash can remain visible when economic totals are incomplete. Limits apply to roles/pages/rows/evidence/key sizes.

Remaining gates: native EIV/index/tax/facility profiles and real cost reconciliation; physical rounding/client profiles inherited from #18; topology provenance; no financial execution or wallet affordability. #23 addresses product sale arithmetic only. Shared pure code is not imported into Build or QuickJS.

## #23: observed buy-book product-sale projection

Production file: `industrial-sales.js` +97/-0. Tests +284 lines; new `industrial-sales.md` +113; four docs updated. Full diff +507/-4.

Actual `estimateIndustrialSale` recomputes v2 physical/cost inputs on every call. `industrialSaleContext` binds physical revision, valuation time and manufacture site. Version 1 only accepts explicit `immediate-projection`; caller product/quantity/time overrides and terminal cost/market result inputs are rejected. Product quantity comes from recipe units/run and jobs. The same pure market estimator then evaluates the entire output against current eligible buy orders.

Sale transport declares manufacture-to-execution coverage, including explicit zero for same-site hauling. `alternativeTransportCents` in the market core is deliberately reused as this sale's actual outbound leg and output as `outboundTransportCents`; production logistics must exclude that leg. Opaque declarations cannot enforce their own accounting composition, so the task acceptance must explicitly test no double counting.

Arithmetic: net revenue = gross − sale fees − outbound transport; economic profit = net revenue − production economic cost; net cash change = net revenue − production cash outlay. Margin operands use economic profit / gross revenue; exact integer numerator/denominator are returned. Production committed capital remains production-only, not all funding through settlement, ROI, payback, or turnover. Loss/break-even/negative proceeds stay signed. Missing cost/capital can preserve independently known operands while overall outcome stays unknown. Sale IDs cannot collide with production evidence; accepted product fills cannot reuse material fill IDs.

Critical scope boundary: current buy-book observation can expire before manufacturing ends. The engine never promises future liquidity/price/fill, does not advance source time to completion, does not reserve depth, and does not model a sell listing or sale delay. `sale.accepted` means evidence admission, not financial approval. Losing/incomplete outcomes cannot become positive opportunity recommendations. There is no UI, QuickJS consumer, sharing, history, ranking, order placement or installation.

## Validation evidence: reported versus independently verified here

Independently verified in this audit: exact Git head/base identities, incremental changed-file/line counts, actual runtime implementation, briefs, GitHub open/draft/unmerged metadata and empty review lists. No Node/browser/Android suite or fresh ESI/client collection was rerun by this audit. Below are historical PR-reported results, not newly executed or independently re-downloaded CI logs.

| PR | Reported new tests / full Node | Reported browser evidence | Other reported evidence |
|---|---|---|---|
| #20 | 40 / 624 | 232 first pass +3 retry; 13 existing conditional skips | 86 syntax files; app+Android CI; no completed local Node run claimed |
| #21 | 37 / 661 | 235 first pass; 13 existing conditional skips | 88 syntax files; retained 194-row replay; live 203-row then 204-row HTTP 200 refresh, **not live 304** |
| #22 | 32 / 693 | 234 first pass +1 retry; 13 existing conditional skips | 88 syntax files; original 44 v1 cost tests unchanged; app+Android CI |
| #23 | 35 / 728 | 234 first pass +1 retry; 13 existing conditional skips | 89 syntax files; app+Android CI; neutral ES2020 JSON scenario |

CI links are in the immutable PR descriptions: #20 application run 46960310203/Android 46960310156; #21 application 46982651807; #22 application 47126064558/Android 47126064541; #23 application 47172553659/Android 47172553633. Existing Android bundle/build tests are application regressions, not new industrial-engine QuickJS parity. Synthetic arithmetic is not a current market quote or client financial acceptance.

## Required plan gaps and contradictory-analysis checks

1. Keep review status distinct from code presence, CI passage, main merge and deployed availability. These four slices are implemented in draft PRs and unavailable to users through the app.
2. Include a native facility/fee/skill profile milestone: EIV, adjusted-price provenance, index/taxes, units and Alpha contradiction. Final declared charges are useful intermediate contracts, not completion of native automatic formulas.
3. Require one real physical/financial/facility/client lot reconciliation before publishing rankings; preserved Rifter time evidence cannot satisfy complete material rounding/financial acceptance.
4. Add sell-listing scenarios separately from `immediate-projection`: broker/listing/relisting fees, explicit sale duration/assumptions, no guaranteed future demand. Quoted depth is not a sell-time forecast.
5. Add regional history with horizons, volume/trend/volatility and reliable freshness; regional volume is not station demand or pilot market share.
6. Add ranking with economic profit, gross-sales margin, required capital, slot-hour profit and liquidity. Distinguish elapsed production, slot time and sale delay; define ROI/funding denominator before displaying it. Avoid hidden weights or fabricated market share. Optional scenario/score enhancements must stay optional unless approved feature decisions promote them.
7. Add public-source delivery and topology operational integration before relying on live inputs. #21 is standalone Node; there is no scheduler, server endpoint, browser fetch adapter or new permission mechanism.
8. Add explicit Web packaging/Build UX and Android QuickJS parity; neutral ES2020 tests do not prove bridge behavior. Both clients must show sources/times, unknowns, rejected assumptions and quote expiry versus completion.
9. Add private drafts and immutable voluntary wing-shared revisions with preview, membership/authorization checks, recalc-as-new-revision, and no wallet/location/stock auto-attachment. Pure result objects themselves contain private locations/fills/keys.
10. Keep source snapshots reproducible and discriminate body retrieval, latest validation and original observation; stale retention must never extend price freshness.
11. Preserve contract distinctions: recipe-ready ≠ executable; observed ≠ authenticated; estimated ≠ guaranteed fill; accepted evidence ≠ approved opportunity; reported tests ≠ audit reruns.

## Candidate decision classifications

Approved existing feature decisions: one shared JS engine, independent sites, no fixed hull/BPO-price allowlist, owned-material opportunity cost, explicit manual logistics, explainable ranking, private voluntary revision sharing.

Implemented/inferred choices to document as current contracts: integer ISK-cent and BigInt; pure/no-I/O engines; versioned v1/v2 financial boundary; staged-price-level estimation; whole-book atomic private cache with immutable bytes; confirmation keys as consistency not authorization; greedy depth/minimum allocation; negative opportunity stays unknown; margin denominator gross revenue; production-only upfront capital; immediate observed-buy projection.

Unresolved decisions: native rate/Alpha and financial-client reconciliation, full settlement/funding timing/ROI denominator, topology source/operational delivery, future listing/delay model, ranking aggregation and scenario assumptions, private revision transport/schema. Distinguish unresolved choices from defects that require rewriting accepted contracts.
