# S04: wing room protocol 3 and chain storage (M1)

**Covers:**
- MC-06, MC-07, MC-12
- FR-03, FR-11, FR-17 (room part), FR-19 (push), FR-20
- NFR-01, NFR-02, NFR-05, NFR-06, NFR-12, NFR-13
- OPT-03 (REST snapshot)

**Decisions:** D-03, D-04, D-08, D-15, D-21, D-22, D-23, D-25, D-27, D-29, D-30. **Depends on:** S02.

## Scope
- Store the chain in the room's SQLite.
- Validate and apply ops with `chain.js` (imported as `../chain.js`, like `../auth.js` today, G-15).
- Fan ops out to subscribed sockets, and serve chunked snapshots and catch-up.
- Extend pings and push.

## Design
- **Migration step 3.** Push a third entry onto `migrate()`'s `steps` and set `SCHEMA_VERSION = 3`, `PROTOCOL = 3`. The
  step is additive (`CREATE TABLE IF NOT EXISTS`) and leaves every protocol 2 table alone.
  ```sql
  chain_meta (chain TEXT, key TEXT, value TEXT, PRIMARY KEY(chain, key))          -- seq, epoch, home, push:<pilot>
  chain_systems (chain TEXT, id INTEGER, data TEXT, at INTEGER, due INTEGER, PRIMARY KEY(chain, id))
  chain_links (chain TEXT, id TEXT, a INTEGER, b INTEGER, data TEXT, at INTEGER, due INTEGER, PRIMARY KEY(chain, id))
  chain_sigs (chain TEXT, sys INTEGER, id TEXT, data TEXT, due INTEGER, PRIMARY KEY(chain, sys, id))
  chain_passages (chain TEXT, link TEXT, id TEXT, data TEXT, at INTEGER, PRIMARY KEY(chain, link, id))
  chain_structs (chain TEXT, sys INTEGER, id TEXT, data TEXT, PRIMARY KEY(chain, sys, id))
  chain_tomb (chain TEXT, key TEXT, seq INTEGER, PRIMARY KEY(chain, key))
  chain_ops (seq INTEGER PRIMARY KEY, op_id TEXT UNIQUE, data TEXT, at INTEGER)  -- room-wide; last 1,000 (D-22)
  CREATE INDEX chain_links_due ON chain_links(due); -- and the same for systems and sigs
  ```
- **In memory.** The room loads the chain lazily on the first `chain.sync` or `chain.op`, and keeps it in memory while
  awake. Each applied op is written through to SQLite in the same turn.
- **Messages:**
  - **`chain.op {ops:[…≤50]}`.** The inbound limit is 32 KB for this type only; everything else keeps 8 KB. The rate cost
    is `ceil(bytes / 8 KB)` (D-22).
    - Steps: validate (`chain.validate`), then the epoch check, the causal tombstone check, the caps (D-23), and apply.
    - A duplicate `op_id` is acknowledged and not applied again.
    - Results go to every **subscribed** socket as `chain.ops {from, ops:[{seq, by, at, …op}]}`. The sender also gets
      `rejected:[{opId, error}]`.
  - **`chain.sync {since?}`.** It subscribes the socket.
    - If `since` is still within the kept ops, the reply is `chain.ops`.
    - Otherwise the reply is `chain.state {seq, epoch, part, parts, chunk}` in parts of up to 256 KB.
  - **`state`** adds `proto: 3` and `chain: {seq, systems, links}` (counts only).
  - **Pings (D-21).**
    - `PING_KINDS` gains `rally` and `alert`, using the existing `system` field.
    - A new type `ping.cancel {ref}` can come only from the ping's sender.
- **Push (FR-19, D-25, D-29).** These go to an offline wingmate through the existing `push(sender, data)`, as data-only
  payloads `{kind, ids}`, each gated by `chain_meta push:<pilot>`:
  - `chain.link`: a new link with home at one end, coalesced to at most one per 5 minutes per receiver
  - `chain.critical`: housekeeping moving a home-chain link to critical
  Rally pings use the existing ping push.
- **Housekeeping (D-27).**
  - `schedule()` is rewritten to arm the alarm for the minimum of the next timer end and `min(due)` over the chain
    tables.
  - `alarm()` runs the timer work, then `housekeep()` over the due rows only. It emits `chain.ops` with `by: 0` and
    re-arms.
- **Kill-switch.** If the Worker variable `CHAIN_DISABLED` is set, `chain.*` answers `{error:'chain disabled'}`.
- **Privacy (NFR-02).**
  - Logs count rejects by error kind only.
  - `/api/wing/chain` is added to `LOGGED` (route name only).
  - Push payloads carry ids, never names or texts.
- **REST.** `GET /api/wing/chain` returns the snapshot for the pilot's own room. It is authenticated and is for the web
  view (OPT-03).

## Files
- `worker/wingroom.js`
- `worker/index.js` (route, `LOGGED`, `CHAIN_DISABLED`)
- `worker/README.md` (protocol table)
- `tests/wingroom.test.js`, `tests/wingcompat.test.js`, `tests/worker.test.js`

## Tests
- `migrate v2→v3 keeps timers, items, statuses, sessions`
- `migrate is idempotent on repeated wake`
- `chain.op applies, fans out to subscribed sockets with seq, acks sender, rejects with reasons`
- `duplicate opId is acknowledged, not re-applied, after hibernation`
- `causal tombstone: stale update dropped, add brings back`
- `chain.clear bumps epoch; old-epoch op dropped`
- `caps: 301st system, 601st link, 201st sig in a system, 3,001st sig in the chain, 21st passage on a link, 2,001st passage in the chain, notes over 20 KB, 21st structure`
- `snapshot at the caps is under 1 MB and arrives in ≤ 256 KB parts`
- `32 KB chain.op accepted; 33 KB rejected; other types still 8 KB`
- `rate cost is ceil(bytes/8 KB)`
- `chain.sync since recent seq returns ops; since old seq returns parted state`
- `protocol 2 socket that never sent chain.sync receives no chain frames`
- `rally ping uses system; ping.cancel only from sender`
- `push: data-only payload; only to an offline wingmate; chain.link coalesced to one per 5 min; per-kind setting`
- `alarm runs timers and due housekeeping, re-arms to the earliest due`
- `logs contain no system ids or names` (asserts on the captured console)
- `CHAIN_DISABLED rejects chain ops`

## Acceptance
- All of the above pass.
- A soak test of 2 sockets × 5,000 ops leaves storage under 2 MB, CPU under 5 ms per op and correct catch-up. The figures
  are recorded in the PR (D-30).
