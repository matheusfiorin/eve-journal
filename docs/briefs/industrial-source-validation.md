# Industrial Intelligence: source validation (0B)

Status: structural validation passed for pinned schemas, complete taxonomy tables and representative records.
Classification policy v1, five ESI specification contracts and public response samples are documented and tested.
The single Rifter time baseline is reconciled from a collaborator's client observation; financial unit and broader
formula checks remain pending. The internal catalog contract is not native CCP JSON; the production source
adapter is documented separately in [phase 1](industrial-source-adapter.md).

## Official sources and capture contract

- [HTTP SDE](https://developers.eveonline.com/docs/services/static-data/): resolve
  `https://sde.evetech.net/tranquility/latest/` once, then use the exact release for schemas and record probes.
  Build numbers do not identify releases; only the current and previous releases are retained.
- [SDE announcement](https://developers.eveonline.com/blog/the-sde-over-http-static-data-dynamically).
- [ESI compatibility](https://developers.eveonline.com/docs/services/esi/overview/): the diagnostic tool uses
  `2026-11-19` in the header and query parameter, without changing existing consumers' compatibility dates.
  The [OpenAPI migration announcement](https://developers.eveonline.com/blog/changing-specs-from-swagger-to-openapi)
  links to `https://esi.evetech.net/meta/openapi.json`. The capture adds `?compatibility_date=2026-11-19`.
  Do not substitute [removed Swagger specs](https://developers.eveonline.com/blog/goodbye-swagger-removing-the-last-remnants).

`scripts/capture-industrial-contracts.mjs` makes public GET requests without SSO, pilot data or pipeline writes.
It does not normalize records, publish a snapshot or homologate schemas.

```sh
node scripts/capture-industrial-contracts.mjs --output ../industrial-captures
```

The output root is required. Each run creates a unique subdirectory without overwriting earlier evidence.
An incomplete report is checkpointed before requests and after each resource/failure, replacing the report only after
its new JSON is written. An interrupted run keeps its last completed checkpoint with `completedAt: null`; it must not
be treated as a completed capture. Files absent from that checkpoint still require independent verification.
`--release YYYYMMDDTHHMMSSZ` pins a known retained release; repeated `--record TABLE:ID` adds up to 24 probes and
their table schemas. If a release disappears, start another capture instead of mixing generations.

Initial schemas are types/groups/categories/blueprints. Initial record probes are types:587, types:691,
blueprints:691, groups:25, categories:6 and categories:9. These are investigation examples, not a ship allowlist or
complete classification coverage. Add missing recipe references and representative classes after inspecting the source.

## Resource identity and provenance

The manifest selects the release and each table version. SDE resources record their table/version/release alongside
the requested/final URL, redirects, UTC retrieval time, byte count, SHA-256 and selected public cache/content headers.
The original manifest preserves the native metadata. A missing table version leaves the capture incomplete.

Only same-origin redirects are followed. A schema can additionally resolve to exactly
`https://sde.evetech.net/blobs/<that table's manifest version>.schema.json`; another hash, query, origin or release
is rejected. Record requests do not receive this exception. The table version is not claimed to be the hash of schema
bytes: the saved schema has its own independently calculated digest.

Hashes cover the exact saved bytes after Fetch decompression, not the gzip/brotli transport. Invalid JSON within
the size limit is retained for inspection. Cookies and authentication headers are not recorded. Limits are 30 seconds
per request, six redirect iterations, 8 MiB decoded per response and 32 MiB saved response bytes per run; no automatic
429 retry. Network/HTTP/validation failures produce an incomplete report and exit code 1; local write errors abort.
Unexpected CLI failures retain a bounded safe system error code when present. Only recognized filesystem errors are
described as local file failures; other errors are identified as unexpected, without printing their raw message/path.

Even `status: captured` keeps `homologation: pending-review`. Select minimal official fixtures after review;
do not commit bulk captures or treat successful downloads as schema compatibility.

## First real capture: immutable evidence

Captured by the collaborator at `2026-11-28T00:37:06.039Z`, release `20261127T110709Z`, build `3754864`.
All eight file hashes were recalculated and matched. The manifest, six SDE records and OpenAPI were received.

The collaborator supplied an HTTP 302 Location for types.schema.json:
`/blobs/3dc7b00c365b3ad41774beffb27a741036745e8eae3f8b4ae0aff70f57fbc8d4.schema.json`.
It matches the types table version. The initial exact-URL rule was too restrictive; the corrected tool binds this
schema alias to the selected manifest version. Raw captured files are preserved in the capture directory.

| Table | Manifest version |
|---|---|
| `types` | `3dc7b00c365b3ad41774beffb27a741036745e8eae3f8b4ae0aff70f57fbc8d4` |
| `groups` | `82e6a9786ac87d5390cb585850ae343530d53455ae82f602a35f6f633a6dbe35` |
| `categories` | `d18645f30d42450d55a25d8e8cd1c9f57e16fd491c97b00f2233d5daec10fa43` |
| `blueprints` | `cb15f95c63521cd3226716044514417a72dadf9fbca266f6eee328840a4ca3af` |

| Saved file | SHA-256 |
|---|---|
| `sde-manifest.json` | `fa18b25dd11cc2fc45fe009b0879429ffa8f8ce76b52b98aa9b56a39d2a1b996` |
| `types-587.json` | `c4ea36237e2dc2526b2c55d20339b451657e164b76fab7d79b1a38b379678e5f` |
| `types-691.json` | `f01ba41121df884e633b5ae2e1c61cd4e63e98e857c6df884dc978d5879bfa5a` |
| `blueprints-691.json` | `e17eb40df79f9365aa8600acc1804f7a5f108040661cf1785317088398f77f76` |
| `groups-25.json` | `684f0e7ec216f63565f55e4e010172e0d93e1ead17581ca45628a73281c56b17` |
| `categories-6.json` | `429c79e137e287ee8b1d241047ef15959387ee3f5f3bee20d4589ec8ac3710bb` |
| `categories-9.json` | `76048c72285886d65dbbd3cbe1e11cc3b39a9403b7be0813923e49e9f7af5fff` |
| `esi-openapi.json` | `2fb6fe45c1e8f1830f97d86f266472bb1f237b58aa70d749b4ba8112ff5a1e04` |

## Completed structural capture and selected fixtures

The recapture started at `2026-11-28T15:36:55.861Z`, pinned to the same `20261127T110709Z` release. It completed with
19 resources: the manifest, five schemas, twelve native records and the ESI OpenAPI document. All saved-file hashes
were checked. The schemas use JSON Schema draft 2020-12 and identify their native keys through `x-sde-key`.
The five schema blobs resolve to the versions selected in the manifest, independently of their own byte digests.

The complete `groups.jsonl` body was initially saved before a broader probe was interrupted. Its 1,633 records validate
against the groups schema. Body SHA-256: `d3cfe6b5a1b5a58ee2fb4cb679e9a6b4eac82cc11cea62a42f100448c484f48f`.
No HTTP headers or timestamp were reconstructed for that interrupted capture. A later complete taxonomy capture
contains the identical groups body and supplies verified retrieval metadata for the selected group projections.

Minimal evidence lives in `tests/fixtures/industrial-sde/20261127T110709Z/`: ten byte-exact schemas, 143 factual
record projections, provenance and an explanation of the projection. Descriptions, extra translations and bulk tables
are not committed. Original-response/table hashes and projected-record hashes are distinct. Table-derived rows are
explicitly labelled rather than presented as individual HTTP responses.

`tests/industrial-source.test.js` uses Ajv 8.20.0 as a development dependency, with the draft-2020-12 implementation,
strict keywords, explicit `x-sde-key`/`x-enum-varnames` metadata and numeric formats, no coercion, no defaults and no
removal of extra fields. The enum-name annotation does not replace or disable its underlying numeric enum constraint.
It validates the selected source structures and tests synthetic mutations for missing fields, changed types,
unreviewed properties, optional fields and domain constraints. These tests do not implement the production adapter.
See [Ajv's JSON Schema version support](https://ajv.js.org/json-schema.html#draft-2020-12).

## Mapping review and unresolved semantics

- `tables` is keyed by table name, with `version`, `record.schemaUrl`, `record.urlTemplate` and
  `jsonl.recordSchemaUrl`. Selected links in this manifest use the exact release.
- Native IDs are `typeID`, `groupID`, `categoryID` and `blueprintTypeID`; names are language objects.
  Explicit normalization is necessary; do not assume Portuguese translations exist.
- Rifter/type 587 has techLevel 1, metaGroupID 1, metaLevel 0 and factionID 500002. A factionID's presence alone must
  not classify a standard T1 hull as a faction variant. The wider observed taxonomy is recorded below.
- Blueprint 691 uses `activities.manufacturing`, with materials/products/skills/time and item `typeID` fields.
  It produces one type 587, needs types 34/35/36/37 and skill 3380, and has time 6000. Those references are captured;
  confirm the remaining semantics/units before using them in calculations.
- The received OpenAPI is 3.1.0, with info.version and response compatibility header equal to 2026-11-19.
  It describes industry systems/facilities, market prices, regional orders and regional history; operational
  responses from those routes have not been captured by this tool.
- Adjusted/average prices and facility tax are optional in that specification. Missing values remain unknown,
  never zero. Regional orders have page/X-Pages, remaining/minimum volume and range constraints.

| Source field or condition | Internal mapping requirement |
|---|---|
| Native IDs and `name.en` | Explicitly map to `id`/`typeId`, `groupId`/`categoryId` and the selected display name |
| Optional `published` and `techLevel` | Preserve uncertainty; schema-valid absence is not verified publication or Tech I |
| `activities.manufacturing` absent vs null | Absence is schema-valid; explicit null is not. Do not confuse this with a complete recipe |
| Manufacturing lists absent | Schema-valid; do not invent products/materials or assume zero skill requirements without confirmed semantics |
| `quantity` and `time` integers | The schema has no positive minimum. Apply the catalog's stricter rules independently |
| Manufacturing `time` | Map to `timeSeconds` without scaling, using the documented seconds convention below; reconcile the current-client baseline before approving calculations |
| `metaGroupID`/affiliation | Explicit metagroup and ancestry evidence are separate from faction affiliation; missing metadata remains absent |
| Ship group/category | No native `shipClass` flag exists. Use reviewed inventory-group semantics and corroborating dogma/ancestry; unknown/new groups remain unclassified |

The source contains group 5120, Command Carrier. Its existence is evidence against assuming every unseen ship group
is subcapital; this delivery does not classify it automatically. Representative capital/faction/T2/T3/special records
are now captured, but broader group policy and current-client checks still need review. Source tests establish structural conformance, not
game-client reconciliation or readiness for financial calculation.

## Complete taxonomy capture and representative evidence

Three complementary captures on `2026-11-28`, all pinned to release `20261127T110709Z`, completed without failures:

| Started at (UTC) | Saved resources | Purpose |
|---|---|---|
| `18:03:02.489` | 16 | Eight complete taxonomy tables plus their schemas |
| `18:06:05.117` | 37 | Representative types, dogma, recipes, manifest, schemas and OpenAPI |
| `18:07:40.221` | 21 | Additional special/faction/corvette types and dogma, with standard capture resources |

Every saved response hash and manifest/table version was checked. The eight tables contain 6,892 schema-valid
records: groups 1,633; categories 48; metagroups 15; market groups 2,125; ship-tree groups 52; ship-tree elements 30;
dogma attributes 2,929; dogma units 60. The representative captures add 30 and 14 validated native record responses,
including repeated standard probes. These totals are not unique ship counts or full recipe-reference closure.
For whole-table evidence, the public probe also bound JSONL redirects to the exact
`/blobs/<manifest table version>.jsonl` resource; requested/final URLs are retained. This does not change the stricter
individual-record redirect rule of the committed capture tool.

The selected type observations are:

| Type | Type ID | Tech / meta group | Capital override 1785 | Evidence relevant to mapping |
|---|---|---|---|---|
| Rifter | 587 | 1 / 1 | absent | Standard frigate ancestry; faction affiliation is present |
| Venture | 32880 | 1 / 1 | absent | Standard frigate ancestry; inventory group 25 also contains combat frigates |
| Wolf | 11371 | 2 / 2 | absent | Explicit T2, corroborated by dogma attribute 422 |
| Loki | 29990 | 3 / 14 | absent | Explicit T3, corroborated by dogma attribute 422 |
| Republic Fleet Firetail | 17812 | 1 / 4 | absent | Navy faction ancestry and explicit faction metagroup |
| Dramiel | 17932 | 1 / 4 | absent | Pirate faction ancestry and explicit faction metagroup |
| Brutix Navy Issue | 33151 | 1 / 4 | absent | Navy battlecruiser ancestry and explicit faction metagroup |
| Praxis | 47466 | 1 / absent | absent | Special-edition market ancestor 1612 |
| Marshal | 44996 | 2 / 2 | absent | Special-edition market ancestor 1612, independently of tech |
| Revelation | 19720 | 1 / 1 | 1 | Capital market ancestor 1381 |
| Providence | 20183 | 1 / 1 | 1 | Freighter branch under capital ancestor 1381 |
| Bowhead | 34328 | 1 / absent | 1 | Freighter branch under capital ancestor 1381 |
| Orca | 28606 | 1 / absent | absent | Industrial-command branch 2335 under 1382 |
| Impairor | 596 | 1 / absent | absent | Corvette market branch; recipe availability is not established by this type record |

### Requirements for the future mapper

The [classification policy v1](industrial-classification.md) and its source-backed inventory-group registry specify
the decision order, special/faction precedence, unknown handling and group-level conflict behaviour. The registry
is application policy; its publication does not implement the adapter or enable calculations.

- Validate each native table against its pinned schema and retain provenance before normalizing. Category ID 6 is
  the observed ship category; ID 9 is blueprints. Keep inventory groups separate from ship-tree groups: their ID 25
  means Frigate and Navy Battlecruiser respectively. Use `types.groupID` for inventory classification and the explicit
  `shipTreeGroupID` relationship for the tree; matching numeric values across namespaces is insufficient.
- Use explicit `techLevel`; dogma attribute 422 corroborates it in the samples. Metagroups 1/2/14 describe T1/T2/T3,
  and metagroup 4 describes faction. Conflicting explicit metadata must produce an issue, not a preferred silent default.
- Special ancestry is a separate dimension: both Praxis and Marshal descend from market group 1612. The native
  `techLevel` alone cannot distinguish standard and special ships. A validated ancestry walk needs all parents,
  cycle detection and the correct root; absent parents are unknown, not proof of a standard variant.
- Metagroup 4 and corroborating dogma 1692 establish faction in the samples; `factionID` does not. Standard T1 requires
  positive reviewed metadata, including exclusion of special ancestry. Missing metagroup, as observed for Orca,
  Bowhead and Impairor, must not be silently replaced with 1 or `standard`. Keep an unknown variant until an explicit
  reviewed rule establishes it. Unknown/new metagroups and contradictory evidence also remain unresolved.
- Dogma attribute 1785 is named `isCapitalSize`, has unit 137 (`Boolean`) and a definition default of 0. The capital
  examples explicitly override it with 1 and descend from market group 1381. This includes freighters; combat-group
  IDs alone do not cover capital classification. Their inclusion in the MVP remains disabled.
- Numeric schema validity does not establish a Boolean capital flag: reject values outside 0/1 and conflicting or
  duplicate attribute overrides. The source schema permits these shapes; domain validation must be stricter.
- An absent override stays absent in the captured/normalized evidence; a default in an attribute definition is not
  a received per-type zero. It cannot rescue a missing or failed type-dogma request. Subcapital classification needs
  reviewed group/family evidence without conflicting capital indicators. Do not classify every remaining ship by
  subtraction, and do not enable an unknown group from a single member or a translated name. If a normalized group's
  `shipClass` cannot represent its included members consistently, retain unknown classification and report the conflict.
- Preserve missing publication, recipe fields and reference data as unknown. The selected capital recipes do not
  contain all referenced input types; only the Rifter fixture establishes complete material/skill name references.

These are conservative requirements for implementation review. Source tests verify the observed relationships and
fail-closed schema behaviour; they do not normalize native records or implement a classifier inside the tests.

## Manufacturing time: unit evidence

CCP Greyscale's [EVE Industry - All you want to know](https://www.eveonline.com/news/view/eve-industry-all-you-want-to-know)
(2014-07-17, Blueprint Data) explicitly describes base build times in seconds. The captured Rifter blueprint has a raw
manufacturing `time` of 6000, consistent with that convention: 100 minutes of base time. The mapping decision is to
preserve that number as `timeSeconds`, without multiplying by 60 or dividing by 1000. The JSON Schema itself does not
annotate the unit, and a schema assertion cannot establish it independently.

That historical reference supports the unit, not a universal current rank formula or current taxes/bonuses. Do not
reconstruct today's recipes from the old rank rules. Base time is separate from the final job time.

### Collaborator-reported client check

On `2026-11-30`, the collaborator explicitly confirmed that the following manufacturing values were observed in the
EVE client for the Rifter Blueprint. This is a reported manual observation, not an automated client capture. No
manufacturing screenshot, client-build identifier or installation identity was retained with the report. The times
were reported in hours/minutes; a seconds-resolution client reading was not supplied.

| Condition or value | Reported observation / comparison |
|---|---|
| Blueprint / product | Rifter Blueprint 691 / Rifter 587 |
| Runs | 1 |
| Blueprint TE | 0% |
| Base time | 1h 40min = 6,000 seconds, matching the pinned native recipe |
| Skill | Industry I, with a reported 4% time reduction |
| Installation bonus | None reported |
| Client time | 1h 36min as reported, without a separate seconds reading |
| Reconciliation | `6000 × (1 - 0.04) = 5760 seconds = 1h 36min`; agreement at the reported time precision |

This closes the manual time/unit baseline check for phase 0B for this declared scenario. No additional modifiers
are inferred. General skill/TE/facility formulas, other recipes and financial profiles retain their later-stage
reconciliation requirements. Research duration and manufacturing duration remain separate activities.

## Completing 0B

Completed evidence: pinned manifests/versions/hashes, source schemas and optional/required fields, complete taxonomy
tables, representative type/dogma/recipe records, selected provenance-tracked projections and negative schema tests.

Classification criteria are specified in [policy v1](industrial-classification.md). The [ESI contract review](industrial-esi-contracts.md)
covers five specification routes, typed fields, optional values, pagination, dated cache/rate metadata and five public
response sets. Its tests distinguish native observed samples from synthetic cases; they do not publish financial quotes.
Financial units, cache/pagination transitions and client reconciliation remain explicit later acceptance checks.

The collaborator-reported baseline above completes the manual check for this source-review delivery. Phase 0B is
complete for review with that limited evidence and the documented later acceptance checks. The next delivery is the
source adapter, explicit normalization tests, incremental cache and atomic publication; review/merge is separate from
implementation status and no broader financial result is implied by this baseline.

Capture-behaviour tests use synthetic HTTP fixtures. Catalog tests use synthetic internal records. Source-contract
tests use the labelled official projections and synthetic negative mutations. Runtime results and environment-specific
diagnostics belong in the PR description, not in this source contract.
