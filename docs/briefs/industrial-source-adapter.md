# Industrial source adapter: phase 1

This delivery is a Node producer for the normalized catalog, based on the phase-0B source review and
[classification policy v1](industrial-classification.md). It collects public CCP SDE data and writes an explicitly
selected local output directory. The application does not consume this output yet. No scheduling, deployment,
Worker endpoint, D1 migration, private pilot data or market/financial calculation is introduced.

## Running

Use `npm run check` for syntax verification through the portable Node checker, including `scripts/lib`, and
`npm test` for the complete Node suite. Neither command requires Bash on Windows.

Install the repository dependencies with `npm ci`, then use Node 24 or later:

```powershell
node scripts/build-industrial-catalog.mjs --cache C:/workspace/eve-industrial-cache --output C:/workspace/eve-industrial-output
```

Both directories are required and must be separate, without nesting. Keep generated data outside Git. The default
classification file is `docs/briefs/industrial-classification-policy.json`; `--policy FILE` selects a reviewed policy.
`--release YYYYMMDDTHHMMSSZ` selects an explicit release; otherwise resolve `latest` once. Only releases still served
by CCP can be fetched. `--revalidate` checks unchanged resources with their cached ETags instead of reusing solely
by manifest version. Failure exits nonzero and does not replace an existing pointer before a complete generation
has been written and verified. A successful local publication does not mean all recipes are ready or profitable.

## Collection and provenance

- Select one Tranquility manifest and require all nine versions: types, groups, categories, blueprints, typeDogma,
  marketGroups, metaGroups, dogmaAttributes and dogmaUnits. Every normalized table belongs to that selected manifest.
- Fetch public HTTPS resources with GET only, no cookies or authorization. Redirects must retain the exact pinned
  resource, or address the exact manifest table version at `/blobs/<version>.schema.json` or `.jsonl` on the SDE origin.
  A manifest redirect must remain a Tranquility release manifest. Do not mix a later `latest` response into a run.
- Validate every complete native row against its selected strict draft-2020-12 schema, including fields omitted from
  the projection. Unknown schema keywords, types or additional properties fail closed; no coercion/default insertion.
  Validate native rows once per collection, then check projected rows against the adapter's own explicit contract.
  New required native fields or translations do not become requirements on a projection that deliberately omits them.
  Reject duplicate primary keys, invalid UTF-8, malformed JSONL and exceeded budgets. Diagnose nonpositive source
  sentinel keys and omit those records from the positive-ID normalized contract; retain their original raw bytes.
- Stream decoded table bytes to closed temporary files, then atomically rename immutable SHA-256-addressed blobs into
  the local cache. Commit the cache alias only after schema compilation or complete native-row validation succeeds.
  Verify byte length, digest, source identity and semantic validity before reuse. Ignore legacy aliases with invalid
  schemas/JSONL/rows and fetch unconditionally; retain raw invalid blobs for inspection. Replace an invalid alias only
  with a validated candidate, without deleting aliases another collector might have replaced concurrently.
  Unchanged versions retain original retrieval timestamps; a new manifest confirms membership in its own release.
  `304` requires an existing verified body and a compatible validator. A conditional `200` with identical bytes
  also preserves the original acquisition identity and cache alias. An atomic digest-bound validator file
  records a rotated or removed ETag for later checks. Revalidation records the requested release URL and
  redirect chain in `validationRequestedUrl` and `validationRedirects`. Both record `cache: 'not-modified'`,
  `validatedAt`, `validatedUrl`, `validationStatus` and the allowed public `validationHeaders` separately from the original download.
  Projection failures on validated native rows report `invalid_projection` separately from cache read failures.
  A conditional `200` with changed bytes under an unchanged verified version fails instead of rewriting that identity.
- If the local manifest clock precedes the release, an HTTP Date at or after the release can correct up to
  two minutes of skew. The manifest records `clockOffsetMs` when applied. Otherwise fail before reading tables.
- Retain manifest digest, exact URLs, redirects, selected public response headers, body digests/lengths, source
  versions, retrieval/validation times, policy version/digest and classification diagnostics. Local cache paths and
  arbitrary response headers are not publication fields. Digests establish integrity, not a CCP signature.

Default decoded limits are 256 MiB/table, 768 MiB/generation, 2 MiB/schema or manifest, 8 MiB/line,
1,000,000 records/table, 30 seconds for response headers, 30 seconds of body-read inactivity and 10 minutes total
per resource, including redirects and streaming. Progressing downloads may outlive the response-header budget.
Transport failures report `network_error`, expired budgets report `timeout`, and local cache-write failures remain
separate diagnostics. The programmatic collector accepts smaller or
larger explicit positive limits for a bounded deployment. There is no automatic retry storm: HTTP failure, including
429/503, stops the run and reports Retry-After. Cache/output directories are trusted local storage on one filesystem;
both cache and output need atomic rename; hard links are not required. Corrupt cache blobs fail closed when an existing
content address conflicts; they are not automatically deleted or overwritten.
Atomic JSON replacement retries transient Windows sharing/permission errors at most five times (310 ms total delay),
then fails while retaining the previous file. This never deletes the destination, changes permissions or retries HTTP.

## Normalization and classification

Project only needed fields after full validation; retain raw cached source bytes for inspection. Omit unused dogma
effects, unrelated attributes, translations and manufacturing fields from the explicit projection. Preserve native
quantities, units per run and manufacturing time in seconds. Do not apply Industry, ME, TE or facility bonuses here.
The reported Rifter client observation remains a phase-0B reference, not a computed bonus profile in this adapter.

Publication requires explicit native type/group/category flags: false excludes, absent remains unknown. Derive tech
from explicit metadata and check relevant dogma for conflicts. Attribute defaults never fill missing rows or flags.
Check definitions for techLevel (422), metaGroupID (1692) and isCapitalSize (1785), including Boolean unit 137.
Duplicate relevant attributes are ambiguous regardless of input order. Preserve missing and invalid recipe references
for the shared catalog's completeness diagnostics.

Follow market parents to the Ships root (4), with cycle/missing-parent and 128-node bounds. Special branch 1612 has
priority; explicit meta group 4 identifies faction variants. Standard T1 requires meta group 1, a reviewed family,
consistent tech metadata and a positive ordinary market branch: 5/6/7/8 for frigates/cruisers/battleships/haulers,
393–396 for racial shuttles, 469 for battlecruisers, 464 for destroyers, 494 for mining barges, and 2335 for industrial
command ships. Reviewed capital families additionally require capital ancestry 1381. Broad ancestors such as all
frigates never prove ordinary status. Unreviewed families/branches and sparse metadata stay unknown.

The group table must have the exact version recorded in the reviewed policy. A new group version produces an
`unreviewed_groups_version` diagnostic and unknown family classifications pending review; new data is not silently
covered by an older approval. Conflicting capital evidence on an applicable manufacturing candidate invalidates its
shared group's class for that generation. Tech/meta conflicts affect that type without poisoning unrelated family
evidence. Capitals remain explicitly unsupported for calculations; incomplete evidence cannot enable them.

## Local atomic publication

One publisher owns an exclusive `.publish.lock` per output directory. A concurrent run fails without stealing it.
If writing the owner token fails, the publisher checks the new lock's file identity before removing it.
This check cannot exclude manual replacement in the interval before unlink. After interruption a stale lock requires operator inspection/removal; the tool does not infer that an owner is dead.
Each generation has unique immutable `snapshot.json`, `catalog.json` and `provenance.json` files. Verify their writes
before atomically replacing `current.json`, which contains their relative generation identity, byte lengths and hashes.
Readers use `readPublishedIndustrialCatalog` to validate pointer identity, artifact hashes and consistent releases.
Old generations remain readable after failed updates. On an artifact-write/verification/publication failure, remove
only this run's newly created generation after checking its resolved path and proving it is not current. If ownership
or publication cannot be established, retain the directory for inspection. Old successful generations, unrelated
directories and incomplete cache evidence are retained; general retention is a later explicit operation. Atomic rename covers normal process/concurrent-read
failures, not an fsync-backed guarantee against power loss or a compromised local filesystem.

## Acceptance and remaining work

Automated tests replay labelled factual source projections through synthetic HTTP and exercise incremental reuse,
version changes, conditional reads, invalid source rows, redirect identity, byte/record budgets, conflicting metadata,
locks, artifact integrity and preservation of the prior publication. They perform no live network requests.
Audited full taxonomy captures can additionally check the streaming parser without a new network request.

Before marking phase 1 complete, collect all nine full tables together in an authorized environment, verify the
result and a second incremental run, and record exact release/versions/counts/cache behavior in the PR. Fixture replay
and partial downloads do not satisfy that live acceptance check. Review browser regressions through the repository's
existing PR CI; local browser execution is not required to bypass an environment security rejection.
UI consumption, automated scheduling, cache pruning, financial formulas and ESI quote collection belong to later work.
