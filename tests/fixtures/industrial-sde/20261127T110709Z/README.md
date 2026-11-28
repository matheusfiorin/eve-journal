# Selected official SDE evidence

These are factual field projections from CCP SDE release `20261127T110709Z`, not synthetic source records or an
exhaustive catalogue. The five schema files are the exact saved response bytes. Each record projection preserves
the selected native values and field names; descriptions and translations other than `name.en` are omitted.

`provenance.json` records original source URLs, release/table versions, capture timestamps where available, source
SHA-256 and projection SHA-256. A projection digest is `SHA256(JSON.stringify(record))`, using the saved key order;
it must not be confused with the digest of the original response. Manifest/report hashes identify the full capture,
which remains outside the repository. ESI metadata identifies the captured OpenAPI document; that document is not
duplicated in these fixtures.

The main completed capture contains five schemas and twelve records. Additional group rows were selected from a
complete `groups.jsonl` body saved before a broader diagnostic probe was interrupted. Its exact body digest and row
count are retained under `artifacts.groups`. No missing HTTP headers or retrieval timestamp are reconstructed for
that body; these rows are explicitly labelled as table projections, not individually downloaded responses.

Tests use Ajv's draft-2020-12 implementation in strict mode, register the source's `x-sde-key` metadata keyword and
check numeric int32/double formats. Validation does not coerce types, add defaults or remove unknown fields.
Negative tests are synthetic mutations of these projections, clearly distinct from actual CCP responses.

Schema-valid is not business-ready: publication/tech metadata and recipe lists can be optional in the schema;
quantities have no positive minimum there. The internal catalogue has stricter readiness requirements. The schemas
do not define the application's `variant` or `shipClass`, nor annotate the unit of manufacturing `time`.
Their business mapping still requires review. This delivery does not add a production adapter or price a job.

Source: https://developers.eveonline.com/docs/services/static-data/
EVE Online data belongs to CCP hf.; retain the project's existing CCP notices and source attribution.
