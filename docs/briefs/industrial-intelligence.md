# Industrial Intelligence: approved scope and normalized catalog

This brief defines the industrial analyser. The existing Build screen remains the starter planner; the new catalogue
is not integrated into it and does not yet price production lots.

## Approved decisions

- Web and Android share one JavaScript engine through the existing QuickJS bridge. Keep the current framework,
  database and hosting.
- Buying, manufacturing and selling use independently configurable facilities. Validate an NPC station first;
  Kisogo/Jita are possibilities, not constants. The exact facility belongs to the first real scenario.
- Discover manufacturable T1 ships through official metadata and recipes, without a fixed ship list or BPO-price cap.
  Enable calculations only for verified classes. Capitals, faction and special variants have explicit classification;
  capitals are not automatically enabled. T2/T3, invention and recursive production are outside the MVP.
- Owned materials have opportunity cost: net sale proceeds subject to depth and fees. Separate economic cost, cash
  outlay and tied-up capital. Raw ore does not replace refined minerals in a recipe.
- Enter logistics per lot with origin/destination and explicit unknowns. Zero requires an entered value. Facility
  bonuses and taxes belong to the facility profile; transport risk remains a separate indicator.
- Explain rankings through economic profit, margin, capital, profit per slot-hour and regional liquidity. No hidden
  weights or assumed fixed market share. Losing or incomplete operations are not positive opportunities.
- Drafts are private. Sharing a revision with the wing is voluntary and has a preview. Preserve its assumptions and
  quotes; recalculation creates a new revision. Do not automatically attach current wallet, inventory or location.

## Phases and status

| Phase | Delivery | Status |
|---|---|---|
| 0A | Internal normalized catalog contract and synthetic tests | Implemented; review corrections preserve invalid references and deterministic ordering |
| 0B | Real HTTP SDE schemas/records and ESI specification review | Complete for review: source/taxonomy and contracts validated; collaborator-reported Rifter client time reconciled for one declared scenario; later financial/unit/state-transition gates retained |
| 1 | SDE adapter, incremental collection, atomic publication and cache | Implemented; full live collection, incremental reuse and failed-update preservation verified; review corrections implemented, re-review pending |
| 2 | One-lot simulator: jobs, ME/TE, economic costs and capital | In progress: physical, declared-cost, v2 market-material and product-sale profit/margin drafts implemented; real financial/facility reconciliation and native fee profiles remain pending |
| 3 | Market depth, immediate sale/orders and regional history | In progress: quotations, bounded collection/cache, material financial bridge and observed-buy-order product-sale drafts implemented; future listing/delay scenarios and regional history remain pending |
| 4 | Explainable ranking and conservative/base/optimistic assumptions | Planned |
| 5 | Web/Android Build screens and versioned shared plans | Planned |

Source capture instructions, immutable provenance and preliminary native-field mapping are in
[industrial-source-validation.md](industrial-source-validation.md). Capturing files does not homologate their schemas.
Runtime checks and session evidence belong in the PR description.
Classification decisions are specified in [policy v1](industrial-classification.md); ESI fields, freshness,
pagination and later operational acceptance checks are in [industrial-esi-contracts.md](industrial-esi-contracts.md).
The phase-1 producer, cache contract and remaining acceptance checks are in
[industrial-source-adapter.md](industrial-source-adapter.md).
Phase 2A uses formula v2 for materials. Client previews cover values below, at and above the half-hundredth
boundary for one inferred profile. Additional profiles and installation limits remain open.
The per-job input/output contract, rounding policy, scheduling and remaining valuation gates are in
[industrial-lot-planning.md](industrial-lot-planning.md).
The declared-cost input, monetary units and separate economic/cash/capital policy are specified in
[industrial-lot-costs.md](industrial-lot-costs.md).
The initial market packet, eligibility, staged execution and explicit net-charge contract are specified in
[industrial-market.md](industrial-market.md).
The separate Node collector, conditional cache and hold/publication contract are specified in
[industrial-orders.md](industrial-orders.md).
The v2 material-source admission, allocation/charge confirmation and financial evidence contract are specified in
[industrial-market-costs.md](industrial-market-costs.md).
The product-sale observation, outbound-cost boundary and exact economic-profit/gross-sales margin are specified in
[industrial-sales.md](industrial-sales.md).

## Internal contract: industrial-catalog.js

`buildIndustrialCatalog(snapshot)` is pure: no HTTP, file writes, global clock or DOM. Its input is an internal
normalized contract, not native SDE HTTP/ZIP JSON. The separate phase-1 Node adapter validates the source schema and
explicitly maps fields. Catalog unit fixtures are synthetic; separate source-contract tests use labelled official
projections. Fixture tests do not establish a completed live collection or financial/game-client reconciliation.

The module is not imported by Build, bundled for Android or copied into the Pages artifact yet. Add deployment
packaging when a browser consumer actually imports it. No endpoint or migration is added. Ajv is a development-only
dependency used by the offline Node producer and official source tests; it is not included in the browser or Android runtime.

### Input

- `source`: `provider: 'ccp-sde'`, `tenant: 'tranquility'`, unique `release: YYYYMMDDTHHMMSSZ` and a real ISO
  calendar `retrievedAt` timestamp with an explicit timezone, at or after the selected release instant. This global
  snapshot time does not replace the original body-retrieval times of reused resources in adapter provenance.
- `tables`: `types`, `groups`, `categories`, `blueprints`, each with `release`, normalized string `version` and
  `rows`. Reused tables must be confirmed as part of the selected release, not merely relabelled.
- IDs and quantities are positive safe JavaScript integers. Duplicate record IDs reject the ambiguous generation.
  A missing table object reports `invalid_table`; an actual release mismatch reports `mixed_release`.

| Record | Internal fields |
|---|---|
| Type | `id`, `name`, `groupId`, `published`; ships also need `techLevel` and `variant` |
| Group | `id`, `name`, `categoryId`; ship groups also need `shipClass` |
| Category | `id`, `name`, `kind` (such as `ship`, `material`, `blueprint`) |
| Blueprint | `id`, `manufacturing: null` or a normalized activity |
| Manufacturing | `products: [{typeId, quantity}]`, `materials: [{typeId, quantity}]`, `skills: [{typeId, level}]`, `timeSeconds` |

`variant` distinguishes `standard`, `faction`, `special` and unknown. `shipClass` distinguishes `subcapital`,
`capital` and unknown. Derive these semantic fields from official metadata, including dogma when needed, not
translated names, prices or a pilot's budget. A native `factionID` alone does not establish a faction variant.

### Output and quality

- `version: 1` is the internal contract version, separate from the SDE release and future formula versions.
- `source` preserves provider, tenant, release, normalized retrieval time and all four table versions.
- `entries` are ordered by product/blueprint and retain base quantities, time, skills and classification.
- `recipe-ready` means structurally complete, not profitable, available in a market, verified in game, permitted
  by the pilot's skills/facility or backed by an owned BPO/BPC.
- Material references must resolve to published non-blueprint types with a known category kind; required skills
  must resolve to the skill category. Wrong kinds or false/unknown material publication produce explicit incomplete
  diagnostics, without dropping recipe slots or substituting missing quantities.
- `incomplete` retains missing/invalid metadata with explicit `issues`. Invalid material IDs stay as
  `{typeId:null, name:null, quantity:...}`; invalid skill IDs/levels stay null in their original slot. Known values
  are retained. Sorting places nulls last and breaks duplicate-ID ties by quantity or skill level.
- `unsupported` means complete but not enabled (capitals). Top-level `issues` diagnose missing classification and
  multi-product recipes; never silently select the first product.
- `excluded` counts non-manufacturable, non-ship, unpublished, non-T1 and nonstandard records. `counts` reports each
  entry state. Missing values do not become zero or financial results.

Intermediate components remain market inputs rather than recursive jobs. Multiple recipes remain distinct by
blueprint. ME/TE and runs of a particular BPC do not belong to this catalogue.

## Source constraints and later acceptance criteria

[SDE HTTP](https://developers.eveonline.com/docs/services/static-data/),
[HTTP SDE announcement](https://developers.eveonline.com/blog/the-sde-over-http-static-data-dynamically),
[ESI compatibility dates](https://developers.eveonline.com/docs/services/esi/overview/).

Resolve latest once, preserve table versions/ETags and publish only a consistent generation. Build numbers are not
unique release IDs. Only the current and previous SDE releases are retained; preserve reproducible subsets and hashes.
HTTP keys are named fields, not ZIP `_key`. Do not globally advance ESI compatibility dates before migrating consumers.

To finish 0B, inspect official manifests, schemas and representative records; record source/release/versions/hashes;
test missing/changed fields and the explicit mapping. Public probes need no personal credentials. Keep CCP notices.

- Unknown adjusted price, cost index, material or book yields incomplete output, never assumed zero cost.
- Round quantities per job; model each BPC instance. Separate slot time, elapsed production and sale delay.
- EIV uses base materials and adjusted prices. Tax parameters require sources/dates; resolve the Alpha discrepancy
  in the game client before approving that profile. Research and manufacturing do not inherit the same tax by assumption.
- Orders require depth and eligibility. History is regional and an advertised price is not realised revenue.
- Define margin/ROI denominators; separate BPO investment from operating expense.
- Reconcile a real lot in EVE before publishing a ranking; do not tune constants to conceal discrepancies.
- Preserve consent rules. The basic engine works with public data and manual parameters.
- Catalog changes require its unit tests and the Node suite. Browser/Android integration adds the corresponding
  import/package checks, parity tests and UI/Android verification.
