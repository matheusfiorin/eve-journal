# S04: wing room protocol 3 and chain storage (M1)

**Covers:**
- MC-06, MC-07, MC-12
- FR-03, FR-11, FR-17 (room part), FR-19 (push), FR-20
- NFR-01, NFR-02, NFR-05, NFR-06, NFR-12, NFR-13

**Decisions:** D-03, D-04, D-08, D-15. **Depends on:** S02.

## Scope
Store the chain in the room's SQLite, validate and apply ops with `chain.js`, fan them out, and serve snapshots and catch-up.
Extend pings and push.

## Design
- **Migration step 3** in `migrate()`, so `SCHEMA_VERSION` becomes 3. It creates:
  ```sql
  chain_meta (chain TEXT, key TEXT, value TEXT, PRIMARY KEY(chain, key))   -- seq, home, settings
  chain_systems (chain TEXT, id INTEGER, data TEXT, at INTEGER, PRIMARY KEY(chain, id))
  chain_links (chain TEXT, id TEXT, a INTEGER, b INTEGER, data TEXT, at INTEGER, PRIMARY KEY(chain, id))
  chain_sigs (chain TEXT, sys INTEGER, id TEXT, data TEXT, gone INTEGER, PRIMARY KEY(chain, sys, id))
  chain_passages (chain TEXT, link TEXT, id TEXT, data TEXT, at INTEGER, PRIMARY KEY(chain, link, id))
  chain_ops (seq INTEGER PRIMARY KEY, op_id TEXT, data TEXT, at INTEGER)   -- last 1,000 for catch-up
  chain_tomb (chain TEXT, key TEXT, at INTEGER, PRIMARY KEY(chain, key))
  chain_structs (chain TEXT, sys INTEGER, id TEXT, data TEXT, PRIMARY KEY(chain, sys, id))   -- S12
  ```
  The step is additive. It uses `CREATE TABLE IF NOT EXISTS` and changes no protocol 2 tables.
- **In memory.** The room loads the chain lazily on the first chain message and keeps it in memory while awake. Each
  applied op is written through to SQLite in the same turn.
- **Messages** (D-04):
  - `chain.op {ops:[…≤50]}`. Each op is checked by `chain.validate`, then by caps and rate limits (one `chain.op` counts
    once against the 40 per 10 s budget), then applied. Duplicate `opId`s are acknowledged without being re-applied.
    Results go to every socket as `chain.ops {from, ops:[{seq, by, at, …op}], rejected:[{opId, error}]}`. The sender gets
    its rejections, and the other pilot does not.
  - `chain.sync {since?}`. If `since` is within the kept ops, the room replies with `chain.ops`. Otherwise it sends
    `chain.state {seq, chain}` (up to 512 KB; outbound frames are not bound by the 8 KB inbound limit).
  - `state` adds `proto: 3` and `chain: {seq, systems, links}` counts only, so old clients see nothing new.
  - `ping` gets an optional `target: {system}` and `kind: 'rally'|'alert'` added to `PING_KINDS`. Old clients ignore
    unknown kinds (check `WingProtocol.kt`; S06 adds them).
- **Push** (FR-19). When the other pilot has no socket, these send a push through the existing `push` path. Each kind
  follows the receiver's setting, stored as `chain_meta` key `push:<pilot>`.
  - `link.add` touching home's connected component
  - a rally ping
  - housekeeping moving a home-chain link to critical
- **Housekeeping** (D-15). `schedule()` takes the minimum of the next timer end and `nextHousekeep`. `alarm()` runs both.
- **Privacy** (NFR-02):
  - Room logs count rejects by error kind only.
  - Nothing chain-related goes into `LOGGED` request bodies.
  - `/api/public/pilots` is untouched.
- **REST fallback.** `GET /api/wing/chain` (authenticated, the pilot's own room) returns the snapshot for the web view
  (OPT-03) and for debugging. It is not used by the app.

## Files
- `worker/wingroom.js`
- `worker/index.js` (route `/api/wing/chain`, and the import of `chain.js`)
- `worker/README.md` (protocol table)
- `tests/wingroom.test.js`, `tests/wingcompat.test.js`, `tests/worker.test.js`

## Tests
- `migrate v2→v3 keeps timers, items, statuses, sessions`
- `migrate is idempotent on repeated wake`
- `chain.op applies, fans out with seq, acks sender, rejects with reasons`
- `duplicate opId is acknowledged, not re-applied`
- `caps: 301st system, 601st link, 201st sig, 51st passage, oversize notes`
- `rate limit counts a batch once`
- `chain.sync since recent seq returns ops; since old seq returns state`
- `protocol 2 client fixture receives no chain frames unless it asks`
- `rally ping with target fans out; old-kind clients unaffected`
- `push only to an offline wingmate, per kind setting`
- `alarm runs timers and housekeeping, re-arms to the earliest`
- `logs contain no system ids or names` (asserts on the captured console)

## Acceptance
All of the above pass. A soak test of 2 sockets × 5,000 ops leaves storage under 2 MB and catch-up correct.
