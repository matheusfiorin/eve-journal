# Selected official SDE evidence

These are factual field projections from CCP SDE release `20261127T110709Z`, not synthetic source records or an
exhaustive catalogue. The ten schema files are the exact saved response bytes. Each record projection preserves
the selected native values and field names; descriptions and translations other than `name.en` are omitted.

`provenance.json` records original source URLs, release/table versions, capture timestamps where available, source
SHA-256 and projection SHA-256. A projection digest is `SHA256(JSON.stringify(record))`, using the saved key order;
it must not be confused with the digest of the original response. Manifest/report hashes identify the full capture,
which remains outside the repository. ESI metadata identifies the captured OpenAPI document; that document is not
duplicated in these fixtures.

The initial completed capture contains five schemas and twelve records. Three complementary completed captures
provide eight full taxonomy tables (6,892 records), representative type/dogma records and additional recipes. Their
report/manifest hashes and timestamps are recorded under `captures`. Selected table rows retain their body digest,
row count and real HTTP metadata under `artifacts`; they are not individually downloaded responses. The complete
taxonomy capture supersedes the earlier interrupted group-table probe as the evidence source for selected groups.
Top-level capture-report/retrieval fields identify the initial capture; per-record and complementary-capture metadata
identify the additions. They must not be read as one retrieval time for all projected records.

The 143 factual projections include fourteen ship types spanning T1/T2/T3, navy/pirate faction, special editions,
combat capitals, freighters, industrial command ships and a corvette. The source's inventory `groupID` namespace is
distinct from the ship-tree `groupID` namespace. These are investigation examples, not a production ship allowlist
or evidence that all ships in a native group have been semantically classified.
Additional published inventory-group rows support the separate application family registry under `docs/briefs/`.
That registry is reviewed application policy, not a CCP-provided classification field.

Type-dogma projections retain only attributes 422, 1692 and 1785 (technology, meta group and capital size), with their
original values and presence/absence, plus all source dogma effects. Their projection notes explicitly identify that
subset. Other attributes were omitted; no missing override was replaced with a zero. Recipe reference closure is
tested for the Rifter sample; the selected capital recipes are not claimed to include all referenced material types.

Tests use Ajv's draft-2020-12 implementation in strict mode, register the source's `x-sde-key` and `x-enum-varnames` metadata keywords and
check numeric int32/double formats. Validation does not coerce types, add defaults or remove unknown fields.
Negative tests are synthetic mutations of these projections, clearly distinct from actual CCP responses.

Schema-valid is not business-ready: publication/tech metadata and recipe lists can be optional in the schema;
quantities have no positive minimum there. The internal catalogue has stricter readiness requirements. The schemas
do not define the application's `variant` or `shipClass`, nor annotate the unit of manufacturing `time`.
The source brief records the seconds convention's CCP reference and the conservative mapping requirements;
current-client reconciliation and production mapping remain pending. This delivery does not add a production
adapter or price a job. Assertions of observed metadata relationships are not an implementation of the mapper.

Source: https://developers.eveonline.com/docs/services/static-data/
EVE Online data belongs to CCP hf.; retain the project's existing CCP notices and source attribution.
