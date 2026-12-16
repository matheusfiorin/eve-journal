# Industrial orders collector: phase 3B draft

The standalone Node collector supplies validated observation packets to the [market estimator](industrial-market.md).
It reads only public, type-filtered regional ESI orders. It does not read accounts, price a financial lot, install jobs,
place orders, deploy, publish market selections or change the existing market pipeline/Web/Android application.

## Entry points and runtime

Node 24+ and the repository's locked development dependencies are required. No new dependency is added. The source
schema is the provenance-tracked official projection at `tests/fixtures/industrial-esi/2026-11-19/contracts.json`, not
a synthetic schema. Its projection digest is pinned independently from the original OpenAPI document digest.

```sh
node scripts/collect-industrial-orders.mjs --cache <private-directory> --region <region-id> --type <type-id> --side all
```

All four flags are required. `--side` is explicitly `all`, `buy` or `sell`; no pilot location, type or side is inferred.
`--help` makes no request. The CLI returns 0 for `collected/cached`, 2 for a failed refresh with a retained complete
book, and 1 for incomplete input or collection. Its JSON output contains only status, operational counts, hold times
and diagnostic codes. Selections, paths, source bodies, prices and internal exception messages are omitted.

The Node API is `collectIndustrialOrders({cacheDir, selection: {regionId, typeId, orderType}})`. Tests can inject fetch,
clock and file writes, and lower the bounded limits. Query identity additionally pins tranquility, English and request
compatibility `2026-11-19`. The reviewed response operation version remains `2020-01-01`, not a request-date echo.
Only public GETs at the fixed ESI origin/path are allowed; redirects and a changed response URL fail. Requests omit
credentials and include a generic project user agent. Caller-supplied URLs/authentication headers are unsupported.

## Publication and result

| Status | Packet and meaning |
|---|---|
| `collected` | All observed pages validated and atomically published locally |
| `cached` | Entire verified book remains within its original validity window; no HTTP request |
| `retained` | Refresh failed; original previous complete packet remains available with unchanged dates |
| `incomplete` | No usable complete packet is available |

Results include `packet`, explicit query and an operational report. Attempt start/finish times never replace the
packet's observation or validation times. A retained book can be stale or future-dated and must pass the estimator's
explicit `asOf` gate before use. These statuses do not approve financial costs, station access, eligible routes or
actual execution. Charges remain explicit; the separate [v2 financial bridge draft](industrial-market-costs.md) binds
these supplied packets to actual material allocations while preserving its own acceptance gates.

Each page retains exact Fetch-decoded body bytes with a SHA-256 filename under `blobs/`. Native JSON is checked against
the pinned OpenAPI schema, then against the existing normalization/domain contract. Known numeric source literals are
checked through Node's JSON reviver source context before conversion: fractional/unsafe IDs or sub-cent amounts cannot
silently collapse into safe-looking JavaScript numbers. Equivalent exact decimal/exponent representations are allowed;
unsupported precision fails rather than rounding. Additive fields remain uninterpreted and bounded by the core.

`books/<query-hash>.json` is the sole mutable pointer for that selection. Its descriptors contain body hashes, byte
counts, HTTP headers, query/page identity and observation metadata. Every raw file is read back and verified before
pointer replacement; fresh/cache/304 reuse revalidates bytes, schemas and semantic completeness. A missing/corrupt or
semantically invalid cache is never used as a conditional body. Reuse also cross-checks the stored ETag, page count,
operation version, Last-Modified and corrected expiry against the retained HTTP headers. A successful full download
can atomically repair a corrupt content-addressed file. The cache provides local state without authenticating users
or establishing consent.

No partial page alias is published. All expected pages must share a known Last-Modified instant and X-Pages count;
IDs cannot repeat or conflict across pages. Publication rechecks lock ownership, remaining time and freshness after writing
the temporary pointer and before each rename attempt. The collector closes the temporary file in the destination
directory before renaming it and bounds retries for busy Windows files. The old pointer stays intact
when a new write/validation fails. Unpublished immutable blobs may remain after a failure; automatic eviction is not
implemented. Atomic rename is not a power-loss durability guarantee.

One exclusive `collector.lock` serializes cooperating collectors sharing that directory. It is never stolen on a timer. A separate open handle keeps the original file identity alive through
initialization and failure cleanup, even if the writer closes its handle. Do not replace locks manually during a run.
Cleanup removes only the current run's proven lock. Changed ownership prevents publication. A stale lock requires an
operator to establish that its owner is no longer running. Cache/state/lock files belong in a private directory; raw
public orders can still reveal private planning selections. There is no upload, public log or voluntary sharing flow.

## HTTP freshness and conditional reuse

- A fresh complete cache causes zero HTTP requests. There is no cache-busting or force-refresh-before-expiry flag.
- Each page request retains its validation interval; 304 reuse preserves original body retrieval/Last-Modified times.
  `If-None-Match` is sent only for a verified cached body and valid matching ETag. An orphan 304 fails.
  Invalid 304 metadata also forces a full download on the next permitted refresh, even after a missing page count.
  A changed ETag on 304 defers unconditional recovery until expiry, even if Last-Modified also changed.
- If a 304 explicitly changes Last-Modified with no ETag conflict, record `generation_changed_on_304` and
  restart once from page one without validators in this run. The code remains in the report on success.
  Only the newly fetched bodies can supply the replacement generation. If this pass or its publication fails,
  retain the old book and keep unconditional recovery scheduled after the hold expires.
- Inconsistent page counts or Last-Modified dates after a successful 304 reuse use the same single restart.
  Discard the partial book and recalculate the page count and earliest expiry. Both passes share request,
  download, time and rate limits. A second split or an unsolicited 304 fails without another pass.
- Only successful pointer publication clears a persisted recovery flag. If cleanup fails, the collector reports
  `hold_write_failed` and keeps the published book. The next refresh may download the full book again.
- Each actual response must supply valid X-Pages and the reviewed response version. Missing metadata is not inferred
  from row count or silently inherited as proof of current pagination. Page-specific ETags may differ.
- Initial scope requires IMF-fixdate Date/Last-Modified and a positive cache window from Expires or max-age.
  Max-age takes precedence, with RFC 9111 corrected age from Date, Age and request delay. No fixed 300-second fallback
  overrides actual HTTP freshness. Unsupported no-store/private/no-cache or unknown/expired policy fails closed.
- Cached policy can be merged with a matching 304's new metadata; its new validation does not change original body age.
  Missing new metadata that cannot establish freshness remains unresolved. The module does not promise transactional
  pagination or that advertised orders remain executable after observation.
- Each new page request or retry checks the earliest expiry across all pages already collected. Failed partial
  collections defer that query through the latest known page expiry to avoid repeated requests for the failed generation.

## Limits and holds

| Resource | Default/hard upper bound |
|---|---:|
| Decoded bytes per page / total downloads | 2 MiB / 16 MiB |
| Pages / total rows | 100 / 10,000 |
| Requests / attempts per page | 120 / 2 |
| Header / idle-body / whole-resource budget | 15 s / 15 s / 30 s |
| Whole collection request/processing budget | 120 s |
| Pointer metadata / hold file | 512 KiB / 256 KiB |

Defaults space sequential requests by at least 100 ms and require more than 3 seconds of freshness before continuing
or publishing. Header, idle and total deadlines use monotonic time; wall clocks only record provenance and must not
regress. Retryable network/5xx errors have bounded backoff; size, identity, schema and semantic failures do not retry.
For a slow clock, a response Date up to 120 seconds ahead may anchor retrieval and validation when Last-Modified
is ahead of the local clock and no later than Date. This never extends the expiry or relaxes the quote time check.
Local filesystem operations still depend on OS completion; timers cannot cancel arbitrary disk operations.

`holds.json` persists conservative shared-cache holds across processes and selections. Retry-After accepts seconds or an IMF-fixdate.
Malformed 5xx Retry-After values trigger a 15-minute hold. Corrupt JSON or an invalid hold schema yields
`invalid_hold_state` and a replacement 15-minute global hold before recovery. 420/429/server holds return promptly instead of sleeping through them. The legacy error-reset header is also
honoured. Missing/invalid 429 Retry-After uses a documented 15-minute application cooldown; a 420 without a usable reset
uses 60 seconds. These are fallback policies, not assertions that an undocumented server limiter has reset.

Observed market-group budgets below five tokens defer for their full reported floating window, conservatively covering
the maximum documented response charge. No fixed-window refill is inferred. Unknown/malformed group metadata fails
closed with a conservative hold. Holds from other consumers on the same source IP cannot be coordinated unless those
consumers share this state; this tool does not create a global IP limiter. A caller must honour report status and
`notBefore`, not loop immediately after failures. Fresh cached data can still be read without spending tokens.

## Evidence and remaining acceptance

Primary sources are the [dated ESI contracts](industrial-esi-contracts.md) and official `esi/esi-docs` at
`0f41658898480516986e1842b523447a3515caf2`: [pagination](https://github.com/esi/esi-docs/blob/0f41658898480516986e1842b523447a3515caf2/docs/services/esi/pagination/x-pages.md),
[cache/error limits](https://github.com/esi/esi-docs/blob/0f41658898480516986e1842b523447a3515caf2/docs/services/esi/best-practices.md),
and [floating windows](https://github.com/esi/esi-docs/blob/0f41658898480516986e1842b523447a3515caf2/docs/services/esi/rate-limiting.md).
Corrected age follows [RFC 9111 section 4.2.3](https://www.rfc-editor.org/rfc/rfc9111.html#section-4.2.3).
The implementation's whole-window reserve, fallback cooldowns and near-expiry margin are explicit application policies.

Synthetic response/IO tests exercise pagination, 304 body reuse, holds, corrupt caches, exact numeric parsing, bounded
streams and failed publication. Retained-source replays and live operational checks are separately labelled in the PR;
they do not turn synthetic transitions into observed production behaviour. Keep Draft for maintainer review and further
operational acceptance. Real facility/client financial reconciliation, topology provenance, native fee/rate adapters,
approval of the v2 financial bridge, history, ranking, UI and previewed sharing remain later work. No automatic scheduler,
market-pipeline integration, endpoint, database migration or Android runtime change is introduced.
