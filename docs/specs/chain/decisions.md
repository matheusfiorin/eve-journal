# Decision log

Format: context, options, **decision**, consequences, and the requirements served. Entries are never edited after
acceptance. To change one, add a new entry that says "Supersedes D-xx". Status is one of Accepted, Proposed (needs the
owner) or Superseded.

---

## D-01: Port behaviour, not the product (Accepted)
**Context.** Wanderer is a hosted multi-tenant mapper. Its self-hosted edition is MIT-licensed. Echelon is a private
console for two pilots.

**Options.**
- (a) Embed or link Wanderer.
- (b) Integrate with its API.
- (c) Re-implement the behaviour natively.

**Decision.** (c).
- We re-implement the features we need, using the teardown as a behavioural reference.
- Logic ported closely (the scanner parser rules, merge ranks, bookmark tokens, size thresholds) carries an MIT credit in
  the file header and in the app's About screen.
- There is no runtime dependency on wanderer.ltd.

**Consequences.**
- Our own Worker hosts the chain, so pilots need no second account or service.
- API integration (OPT-11) is out of scope.

**Serves:** NFR-02, NFR-11, NFR-12.

## D-02: Shared JS core, thin Kotlin (Accepted)
**Context.** Echelon already runs the web's pure planners inside the app through QuickJS (`android/js/planners.js`).

**Options.**
- (a) Write the model, parser and routing in Kotlin.
- (b) Write them as pure JS modules at the repo root, tested in Node, bundled into the app.

**Decision.** (b).
- New modules: `chain.js` (model, ops, validation, inference, layout) and `sigs.js` (scanner parser, merge, bookmark
  names). `route.js` gains extra links.
- Kotlin calls them through `PlannerBridge` for edits and paste.
- Rendering and hit-testing run in Kotlin over plain data classes decoded from the snapshot. The draw loop never calls JS.

**Consequences.**
- The web gets the same logic for free (OPT-03).
- Bridge calls cost about 1–5 ms each, which is fine for user actions but not for every frame.
- The Kotlin side needs `ChainState` data classes that mirror the JS shapes. A compatibility test fixes the shape.

**Serves:** NFR-08, NFR-03, OPT-03.

## D-03: The chain lives in the wing room Durable Object (Accepted)
**Context.** The wing room is already a Durable Object with SQLite, WebSockets, rate limits, push and an alarm. D1 holds
per-pilot data.

**Options.**
- (a) D1 tables plus a polling REST API.
- (b) New tables in the room's own SQLite, with ops over the existing socket.
- (c) A new Durable Object class.

**Decision.** (b).
- One active chain per room.
- New tables: `chain_systems`, `chain_links`, `chain_sigs`, `chain_passages` and `chain_meta`. A `chain_log` table is
  added only with OPT-06.
- Migration step 3 is added to the room's `migrate()`, so `SCHEMA_VERSION` becomes 3.

**Consequences.**
- Real-time fan-out and the offline queue reuse what exists.
- There is no D1 migration for the chain.
- Storage is bounded by MC-07.
- Multiple chains (OPT-10) would need a `chain_id` column. We leave room for it by keying every table on `(chain, id)`
  with `chain = 'main'`.

**Serves:** MC-06, MC-12, NFR-05, NFR-12, FR-20.

## D-04: Protocol 3 is additive (Accepted)
**Context.** The room speaks protocol 2. Both sides ignore unknown types (tests/wingcompat.test.js, WingCompatTest.kt).
Old APKs stay in the field.

**Decision.**
- `PROTOCOL = 3`. Chain traffic uses only new types:
  - client to room: `chain.op` (one op or a batch of up to 50) and `chain.sync` (ask for the snapshot, optionally since a
    sequence number)
  - room to client: `chain.state` (snapshot) and `chain.ops` (applied ops with server sequence numbers, sent to everyone
    including the sender as the acknowledgement)
- Rally pings reuse `ping` with an optional `target: {system}` field. Old clients show them as plain pings.
- A protocol 2 client never receives `chain.state` unless it asks, and ignoring `chain.ops` is harmless.

**Consequences.**
- Both compat tests gain protocol 3 fixtures.
- The `state` frame is unchanged apart from `proto: 3` and an optional `chain: {seq, size}` summary.

**Serves:** NFR-01, FR-17, FR-19.

## D-05: Sources for J-space and wormhole data (Accepted, with open question Q-01)
**Context.**
- The pipeline drops systems with ids of 31000000 and above (`scripts/market-pipeline.mjs`).
- The SDE has J-space systems, wormhole classes (`mapLocationWormholeClasses`) and wormhole types with dogma attributes
  (target class, lifetime, total mass, jump mass, regeneration).
- The SDE has no table of each system's statics.

**Options for statics.**
- (a) Scrape anoik.is.
- (b) Vendor a permissively licensed community table (for example the Wanderer Community Edition data files, MIT).
- (c) Hand-maintain a table.

**Decision.**
- Class, effect (from the system's secondary sun or effect beacon type) and type attributes come from the SDE in the
  existing pipeline.
- Statics come from (b), vendored under `scripts/data/wh-statics.json` with its licence and source commit. A pipeline
  check rejects a static whose type is not an SDE wormhole type.
- The site's public `system-static-info` endpoint may be used only by hand, to spot-check a sample of systems in a test
  fixture. It is never called at runtime.

**Open question Q-01.** Confirm the licence and provenance of the vendored file before S01 merges. If it fails, fall back
to (c) seeded from the SDE plus a manual check of C1–C6 static pairs.

**Serves:** MC-01, MC-02, MC-05, MC-09, MC-11, FR-01, FR-02, FR-18.

## D-06: String enums on the wire, Wanderer-compatible export (Accepted)
**Context.** Wanderer uses small integers (mass 0–2, time 0–6, size 0–4, status 0–8).

**Decision.**
- Echelon's wire and storage use the readable strings from MC-03.
- `chain.js` holds one mapping table to Wanderer's integers, used only by export and import (OPT-01).

**Consequences.** Logs and tests stay readable. The mapping is tested in one place.

**Serves:** MC-03, OPT-01.

## D-07: Time state is a stage plus a set-at time (Accepted, with open question Q-02)
**Context.**
- Wanderer stores a lifetime bucket (1h, 4h, 4.5h, 16h, 24h, 48h) and styles `time1` as critical and `time4` as EOL.
- In game, a wormhole's info text reports a stage, not a number.

**Decision.**
- A connection stores `time: fresh|eol|critical`, plus `timeAt` (when a pilot set the stage) and `born` (when the
  connection was first mapped).
- Time left is estimated:
  - fresh: up to the type's lifetime, measured from `born`
  - eol: under 4 h, measured from `timeAt`
  - critical: under 1 h, measured from `timeAt`
- The UI always shows time left as "under X". The map moves a stage on its own when the estimate crosses a threshold,
  marked "estimated" until a pilot confirms it.

**Open question Q-02.** Verify the current in-game stage texts and thresholds (EOL at under 4 h, and whether a separate
"critical" stage at under 1 h exists in the current client) before S02 merges. If the client has no critical stage,
critical becomes an estimate-only stage.

**Serves:** FR-06, FR-11, FR-19, MC-03.

## D-08: Ordering and conflicts are decided by the room (Accepted)
**Context.** The Durable Object handles one message at a time, so it is a natural sequencer. Pilots may edit offline.

**Decision.**
- Every applied op gets a room sequence number `seq`. Clients apply ops optimistically and reconcile when the op comes
  back in `chain.ops`.
- Field edits are last-write-wins in `seq` order.
- A delete leaves a tombstone for 24 h. Updates to a tombstoned id are dropped.
- Offline ops carry a client `opId` (UUID) so a replay is idempotent. The room remembers the last 500 opIds.
- On reconnect the client sends `chain.sync {since}`. The room answers with the missing ops if it still holds them (the
  last 1,000), otherwise with a full `chain.state`.

**Consequences.** There is no CRDT. That is acceptable for two pilots, and conflicts are rare and field-level.

**Serves:** FR-20, NFR-06, MC-07.

## D-09: Scanner and structure parsing rules (Accepted)
**Decision.** Follow the observed rules exactly. They are proven on real client output.
- Split the paste on newline, then each row on TAB. Accept a row only if it has 6 columns and the id matches MC-04.
- Kind and group come from a four-language dictionary (EN, RU, FR, DE).
- Each row is ranked: 0 (no group, or "Cosmic Signature"), 1 (group but no name) or 2 (group and name). An update only
  raises the rank.
- A paste reports added, updated and removed. Removed rows wait out the lazy-delete delay (0, 10 or 30 s, default 10 s,
  chosen per pilot), and Undo cancels them.
- If more rows have a valid id than parse fully, the pilot sees an "unsupported language" notice.
- Structure lines need a type id from a fixed Upwell list. Timer lines match `(\w+)\s+until\s+(\d{4}\.\d\d\.\d\d \d\d:\d\d)`.
- Bookmark tokens follow FR-10. Size thresholds by jump mass (in kg):
  - 5e6 → S
  - 62e6 → M
  - 3e8 or 375e6 → L
  - 1e9 → XL
  - 1.35e9 to 2e9 → capital

**Serves:** MC-04, FR-08, FR-09, FR-10, FR-16, NFR-10.

## D-10: Faster, scoped location polling (Accepted)
**Context.** `LivePace` polls every 60 s undocked. At that pace a pilot can make two jumps between polls, and a chain
would miss a system.

**Decision.**
- A new `LivePace` mode, *chain*, polls every 6 s. It runs when all of these hold:
  - tracking is on (per pilot, default off)
  - the pilot was last seen in J-space or on a chain system
  - the app is visible or the Cockpit foreground service is running
- It falls back to the normal pace after 10 minutes docked or offline, or when the pilot reaches known space more than
  3 jumps from the chain.
- The Worker's 5 s cache on `/api/live` is kept. 6 s is about 10 calls a minute, under the 30 a minute limit with room
  for the web.

**Consequences.**
- Battery cost applies only while actually mapping.
- A jump faster than 6 s apart is physically unlikely (session change timer).

**Serves:** FR-04, FR-12, NFR-04, MC-10.

## D-11: Jump inference rules (Accepted)
**Decision.** On a location change from A to B, the client asks `chain.infer(A, B, context)` and gets one of:
- **gate:** A and B are adjacent in the gate graph.
- **wormhole:** not adjacent, and at least one of them is J-space or already on the chain, or the pilot was in a ship
  both before and after.
- **none:** any of these:
  - the ship type became a capsule at the same time (pod death)
  - B is the pilot's clone station system right after a death
  - a jump clone (ship type and ship id both changed while docked)
  - A or B is unknown
  - the room has `tracking` off
- **ask:** a known-space to known-space jump that is not gate-adjacent and not on the chain (filament, Thera, or a bridge
  we don't know). The pilot gets a toast: "Add a connection from A to B?" with Add and Dismiss. The toast times out after
  20 s with no change.

New wormhole connections created by inference start with `time: fresh` and `mass: normal`. They are flagged
`inferred: true` until a pilot edits them or links a signature.

**Serves:** FR-04, FR-07.

## D-12: Mass is shown, not deducted (Accepted)
**Decision.** Match Wanderer:
- Show the sum of passage masses next to the type's total and jump mass.
- Never change `mass` on our own.
- A remaining-mass estimate is optional (OPT-05) and always labelled an estimate. Regeneration and unknown hostile traffic
  make it unreliable.

**Serves:** FR-07, OPT-05.

## D-13: A native Compose canvas with free positions (Accepted)
**Options.**
- (a) A WebView running a React Flow-like web map.
- (b) Compose nodes laid out in a `Layout`.
- (c) A Compose `Canvas` drawing nodes, edges and labels, with its own hit-testing.

**Decision.** (c).
- One `Canvas` with pan and zoom (`detectTransformGestures`), `TextMeasurer` caches per node, and a spatial grid for
  hit-testing.
- Selection, drag and long-press menus run in Kotlin.
- Positions are free and stored per system (MC-08).
- A new system is placed one column right of its source, at the first free row.
- "Tidy" (FR-21) runs `chain.layout()` in JS: layered BFS from the root, Reingold–Tilford-style spacing, locked systems
  pinned.

**Consequences.** We write the drawing code ourselves, but frame time stays predictable (NFR-03) and the theme stays
native.

**Serves:** NFR-03, NFR-07, MC-08, FR-21.

## D-14: J-space data in its own document (Accepted)
**Decision.**
- A new D1 market document `jspace` (systems plus wormhole types plus effects), served at `/api/market/universe?part=jspace`
  with the same ETag and 304 handling as the universe document.
- The Android `UniverseCache` gains a second entry. The k-space document's `version` hash is not affected.

**Serves:** NFR-09, FR-01, FR-02.

## D-15: Housekeeping in the room alarm (Accepted)
**Context.** A Durable Object has one alarm, and it is already used for timer ends.

**Decision.**
- `schedule()` arms the alarm for the earliest of the next timer end and the next chain housekeeping time.
- Housekeeping runs at most every 15 minutes while the chain is non-empty. It applies FR-11 and emits a `chain.ops` batch
  with `by: 0` (the room).

**Serves:** FR-11, NFR-12.

## D-16: Routing over an overlay graph (Accepted)
**Context.** `route.graph(universe)` builds typed arrays for known space only.

**Decision.**
- `route.overlay(g, {systems, links})` returns a graph that adds J-space nodes and extra edges without rebuilding the
  base.
- Extra edges carry `{kind: wormhole|thera|bridge, time, mass, size}`. A filter function decides which edges count.
- `paths()` and `leg()` accept the overlay unchanged.
- J-space systems have security -1, and their weight is set by a new `jspaceCost` option (default 1).

**Serves:** FR-13, MC-02, MC-09.

## D-17: Echelon look, accessible by default (Accepted)
**Decision.**
- Colours come from Echelon's `styles/tokens.css` and the Android theme.
- We keep only the community-standard semantics, because pilots read them across tools: class colours C1–C6, high/low/null,
  and mass and time states.
- The map has two themes: standard and accessible. Accessible pairs each state with a dash pattern and an icon, using
  the Okabe-Ito palette.
- Motion uses `ui/motion` tokens and turns off under "remove animations".

**Serves:** NFR-07, NFR-11, NFR-14.

## D-18: Kill data (Accepted)
**Decision.**
- Heat (last hour, per system) comes from the Worker's existing hourly ESI `system_kills` sample (`worker/activity.js`).
  It is extended to keep J-space systems, and served with the market meta.
- The kill list on tap calls zKillboard's per-system API from the device. It sends only the system id and is cached for
  5 minutes (like `HaulRoute`).
- The Discord alert (OPT-07) reuses `alerts.js`.

**Serves:** FR-15, NFR-02, OPT-07.

---

## Open questions (need an answer before the named spec merges)
| Id | Question | Blocks | Owner |
|---|---|---|---|
| Q-01 | Licence and provenance of the vendored statics file (D-05) | S01 | owner |
| Q-02 | Current in-game time stage texts and thresholds (D-07) | S02 | owner (check in game) |
| Q-03 | Does ESI `universe/system_kills` include J-space systems today? (D-18) | S11 | implementer (one ESI call) |
| Q-04 | Should tracking default to on for the pilot who creates the chain? (D-10 says off) | S07 | owner |
