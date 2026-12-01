# Selected official ESI contracts

`contracts.json` projects five GET operations from the captured official OpenAPI 3.1.0 document with info version
and request compatibility date `2026-11-19`. It retains the selected native parameters, responses, extensions and
referenced components without rewriting their schemas. Source and projection hashes are distinct; the projection
digest is `SHA256(JSON.stringify(projection))` with the saved key order. The original document remains outside Git.

The contract projection contains specification subtrees. Payloads constructed in `industrial-esi.test.js` are synthetic
validation cases. A separate `responses.json` retains eight labelled native row samples and real HTTP metadata from
five public responses captured on `2026-11-30`. It records raw-response and selected-record digests separately; whole
response bodies remain outside Git. Indices refer to those exact captured bodies, not later responses from a mutable URL.
The chosen region/types are diagnostic examples, not pilot locations or application defaults. Tests never request live data.

TTL/rate-limit extensions describe the dated document; observed metadata retains what the server actually returned.
The response compatibility header can identify an earlier last-change date for the route. Preserve it separately from
the requested profile. A one-page filtered response and structural validation do not establish an eligible, published
financial quote, correct tax units, execution guarantees or a complete market for every type/location.

Ajv with ajv-formats validates JSON Schema and OpenAPI numeric/date formats in strict mode without coercion,
defaults or field removal. ESI schemas here allow additional response properties; they differ from the selected SDE
schemas, which explicitly disallow extra fields. An optional field's absence is preserved, never supplied as zero.
The tests do not implement a collector, price calculator or business normalization adapter. Safe JavaScript integer
handling and monetary/rate domain rules are additional application requirements, not guarantees of the source schema.

Source: https://esi.evetech.net/meta/openapi.json?compatibility_date=2026-11-19
Documentation: https://developers.eveonline.com/docs/services/esi/
Retain the project's existing EVE/CCP attribution and developer-license notices.
