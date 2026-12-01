# Decision log

Format: context, options, **decision**, consequences, and the requirements served. The body of an entry is never edited
after acceptance. To change one, add a new entry that says "Supersedes D-xx", and update only the old entry's status
line ("partly superseded by D-yy"). Status is one of Accepted, Proposed (needs the owner) or Superseded. D-19 to D-30
came out of the review round (review/04-resolution.md).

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

**Serves:** NFR-02, NFR-11, NFR-12, OPT-11.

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

## D-03: The chain lives in the wing room Durable Object (Accepted; partly superseded by D-22, D-28, D-31)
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

**Serves:** MC-06, MC-12, NFR-05, NFR-12, FR-20, OPT-06, OPT-10.

## D-04: Protocol 3 is additive (Accepted; partly superseded by D-21, D-22)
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

## D-05: Sources for J-space and wormhole data (Accepted, with open question Q-01; partly superseded by D-24)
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

## D-07: Time state is a stage plus a set-at time (Accepted, with open question Q-02; partly superseded by D-24)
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

## D-08: Ordering and conflicts are decided by the room (Accepted; partly superseded by D-22, D-23)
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

## D-09: Scanner and structure parsing rules (Accepted; partly superseded by D-24, D-28, D-31)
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

## D-10: Faster, scoped location polling (Accepted; partly superseded by D-19, D-32)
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

## D-11: Jump inference rules (Superseded by D-20)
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

## D-13: A native Compose canvas with free positions (Accepted; partly superseded by D-28)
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

## D-14: J-space data in its own document (Accepted; partly superseded by D-31)
**Decision.**
- A new D1 market document `jspace` (systems plus wormhole types plus effects), served at `/api/market/universe?part=jspace`
  with the same ETag and 304 handling as the universe document.
- The Android `UniverseCache` gains a second entry. The k-space document's `version` hash is not affected.

**Serves:** NFR-09, FR-01, FR-02.

## D-15: Housekeeping in the room alarm (Accepted; partly superseded by D-27)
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

## D-18: Kill data (Accepted; partly superseded by D-25)
**Decision.**
- Heat (last hour, per system) comes from the Worker's existing hourly ESI `system_kills` sample (`worker/activity.js`).
  It is extended to keep J-space systems, and served with the market meta.
- The kill list on tap calls zKillboard's per-system API from the device. It sends only the system id and is cached for
  5 minutes (like `HaulRoute`).
- The Discord alert (OPT-07) reuses `alerts.js`.

**Serves:** FR-15, NFR-02, OPT-07.

---

# Review round (1 Dec 2026)
These entries resolve the findings in review/01–03. Each says what it supersedes.

## D-19: Tracking runs in its own foreground service (Accepted; default changed by D-32). Supersedes D-10's "Cockpit foreground service" condition
**Context.**
- There is no Cockpit foreground service. The only one is `TimerService`.
- `CockpitLive` polls only while a screen is started (G-09).
- Each `/api/live` call makes three ESI reads, and `online` is cached 60 s by ESI (CX-25).

**Decision.**
- **`ChainTrackingService`.** A new foreground service (`foregroundServiceType="specialUse"`, like `TimerService`, with a
  "Mapping the chain" ongoing notification and a Stop action). It runs only while all of these hold:
  - `chain.tracking` is on for this pilot
  - the pilot was last seen in J-space or on a chain system
  - no stop condition has fired
- **Stop conditions:**
  - 10 minutes docked or offline
  - more than 3 jumps from the chain in known space
  - the pilot taps Stop
- **Without the service,** the visible Chain or Cockpit screen uses the same pace while it is started.
- **Pace.** 6 s. The call is `GET /api/live?parts=location,ship`, a new query that skips `/online/`. A full call (with
  online) is made at most once a minute. That is about 10 Worker calls and about 21 ESI reads a minute per pilot, under the
  Worker's 30-a-minute limit.
- **Battery is measured as a delta.** Run 30 minutes at the normal pace, then 30 minutes in chain mode, on the same phone
  and screen state. Chain mode may cost at most 3 percentage points more.

**Serves:** FR-04, FR-12, NFR-04, MC-10.

## D-20: Jump inference, revised (Accepted). Supersedes D-11
**Inputs.** `/api/live` gives `{system, station, structure, shipType, shipItem, online}` (G-10). There is no clone data,
and the plan does not add the clones scope. Tracking is a per-pilot setting (CX-28).

**Rules.** For a location change from A to B, apply these in order:
1. **none:** tracking is off, or A or B is unknown.
2. **Ship item changed.** `shipItem` changed between the two polls, which means a death, a new ship, a jump clone or a
   self-destructed pod.
   - B in known space: **none**.
   - B in J-space: **ask**. Losing a ship and moving the pod through a hole within one poll is possible.
3. **gate:** A and B are adjacent in the gate graph.
4. **wormhole:** A or B is J-space, or both are known-space systems already on the chain (CX-04: the old "ship before
   and after" clause is removed).
5. **ask:** everything else, which covers known-space pairs off the chain: a filament, a Thera/Turnur hop or an unknown
   bridge. The toast reads "Add a connection from A to B?" with Add and Dismiss, and lapses after 20 s.

**Duplicates (CX-15).**
- `link.add` on a pair that already has a live (not collapsed) link is a no-op that returns that link's id.
- A second hole between the same pair needs an explicit `second: true`. Only the connection sheet's "Add another
  connection" sets it, and inference never does.

**Known limitation (CX-45).**
- Two wormhole hops inside one poll (up to about 11 s with both caches) show as A→C.
- If A→C is not a known link and both systems are J-space, the new link is flagged `inferred` with a "check this link"
  hint. The pilot can split it in the connection sheet ("Insert a system between"), which is op `link.split {id, via}`.

**Serves:** FR-04, FR-07.

## D-21: Pings reuse `system`; new kinds are gated on the protocol (Accepted). Supersedes D-04's ping part
**Context.**
- `ping` already carries a top-level `system` (wingroom.js:266) and every ping is already pushed (G-11, CX-19).
- Old apps keep the kind as a string, so they show unknown kinds as a plain ping.

**Decision.**
- `PING_KINDS` gains `rally` and `alert`. There is no `target` field.
- A client sends the new kinds only to a room whose `state.proto` is 3 or more. An older room would answer `invalid ping`.
- A new type, `ping.cancel {ref}`, comes from the ping's sender. Old clients ignore it, and their ping expires as today.
- Rally pings use the existing ping push. There is no separate `chain.rally` push.
- A ping expires when its sender cancels it, when the receiver acks `cant`, or after 1 h (FR-17).

**Serves:** FR-17, FR-19, NFR-01.

## D-22: Message sizes, chain subscription, causal tombstones and replay (Accepted). Supersedes parts of D-04 and D-08
- **Size (G-12, CX-03).**
  - An inbound `chain.op` may be up to 32 KB, with up to 50 ops. Every other type keeps the 8 KB `MAX_MESSAGE`.
  - The rate cost of one message is `ceil(bytes / 8 KB)` against the 40 per 10 s budget.
  - Clients chunk a paste into ops of up to 100 rows each.
- **Subscription (CX-16).**
  - A socket gets `chain.ops` only after it has sent `chain.sync`. Protocol 2 clients never send it, so they never get
    chain frames.
  - The `state` summary is `chain: {seq, systems, links}` (CX-20).
- **Causal tombstones (CX-02).**
  - Every op carries `base`, the room seq the client had last seen.
  - An update or delete of an entity whose tombstone seq is greater than `base` is dropped, because it was written
    against older state.
  - `sys.add` and `link.add` always bring the entity back, whatever the tombstone says.
  - This replaces the 24 h "delete wins" rule.
- **`chain.clear`.** It bumps `chain_meta.epoch`. Ops carrying an older epoch are dropped. No per-entity tombstones are
  written.
- **Idempotence (CX-14).**
  - It is one mechanism: `chain_ops.op_id` is indexed, and the last 1,000 ops are kept in SQLite, so it survives
    hibernation.
  - The "500 opIds in memory" rule is removed.
  - The client queue is capped at 500 ops. Repeated `sys.move`s of one system are coalesced before the cap applies.
- **Replay (CX-13).**
  - On reconnect the client sends `chain.sync {since: base}`.
  - It applies the server's ops, then re-applies its pending ops on top, in order (rebase). Edits are field-level LWW, so
    this is a replay with no merge logic.
  - A rejected op is dropped on its own, with a snackbar naming it. The rest of the queue continues.
- **Schema (CX-29).** `chain_ops` is room-wide (no `chain` column), because it is the room's sequence. Every other chain
  table has `chain` in its key (D-03).

**Serves:** FR-20, NFR-01, NFR-06, MC-07.

## D-23: Caps per chain and a chunked snapshot (Accepted; partly superseded by D-31). Supersedes MC-07's values
**Context.** The draft caps per system and per link allowed snapshots of about 13–15 MB (CX-01).

**Decision.**
- **Caps:**
  - 300 systems and 600 links
  - 200 signatures per system and 3,000 per chain
  - 20 passages per link, the oldest dropped first
  - notes of up to 2,000 characters per system and 20 KB in total
  - 20 structures per system and 200 per chain
- **Snapshot.** At the caps a snapshot is estimated at 0.8 MB or less, with a test at the caps (T-S04-05).
  `chain.state` is sent in parts of up to 256 KB, as `{seq, part, parts, chunk}`, and the client applies it only once
  every part has arrived.

**Serves:** MC-07, NFR-06, NFR-12.

## D-24: EVE facts, corrected (Accepted, with Q-02 and Q-05). Supersedes parts of D-05 and D-07
- **J-space ids (CX-08).** J-space is 31000000–31999999 only. Abyssal (32xxxxxx) and other ranges are excluded.
- **Zarzakh (CX-06).**
  - Zarzakh has stargates but no wormholes, so a gate to Zarzakh is allowed and a wormhole to Zarzakh is rejected.
  - Medium confidence. T-S01-06 checks the SDE gates.
- **Class source (CX-07).**
  - The pipeline uses CCP's JSONL SDE. The wormhole class is read from the class field on the system, constellation and
    region records (system first) if the current SDE has one, otherwise from the class table.
  - T-S01-02 records which one the current SDE has (Q-05).
- **Time stages (CX-09).**
  - `fresh` (at least 24 h)
  - `decaying` (under 24 h; in game, "beginning to decay")
  - `eol` (under 4 h)
  - `critical` (under 1 h; whether this stage exists in game is Q-02, and if not it is estimate-only)
  - D-07's claim that Wanderer's `time4` means EOL is withdrawn: in Wanderer's enum 2 is 4 h and 4 is 16 h (CX-10).
- **Destinations (CX-35).**
  - A type's `dest` is an array.
  - The K162 destination chooser also offers the grouped values `c1_c2_c3` and `c4_c5`.
- **Unknown lifetime (CX-21).** A link with no type (a K162 whose source is unknown, or an inferred link) uses the
  longest lifetime in the type table for collapse. A stage set by a pilot always takes precedence.
- **Housekeeping advances the stage.** It moves a link to the next stage by estimate. It emits
  `link.set {time, estimated: true}`, which feeds FR-19's push and fills the coverage gap the audit found.
- **Structure types (CX-23, CX-22).**
  - Structure types come from the SDE (category Structure, published) at pipeline time, shipped as `structureTypes` in
    the jspace doc.
  - That includes the Metenox and the Ansiblex, Pharolux and Tenebrex. The hard-coded id range is dropped.
- **Ship mass (G-07).** It also comes from the SDE: a `shipMass` table in the jspace doc, ships only.
- **Shattered.** True for class C13, and for J-space systems whose name starts `J0`. Medium confidence; T-S01-06 checks it.

**Serves:** MC-01, MC-02, MC-05, MC-09, MC-11, FR-01, FR-02, FR-06, FR-07, FR-11, FR-16, FR-19.

## D-25: Privacy of pushes and kill lookups (Accepted). Supersedes D-18's device-side zKillboard call
**Context (CX-11).**
- Push texts pass through Google FCM.
- A zKillboard call from the phone pairs the pilot's IP with a J-space system id.

**Decision.**
- **Data-only pushes.** Chain pushes carry `{type, kind, ids}` only. The device writes the text from its own chain state,
  and shows a generic line if that state is missing.
- **Kill list through the Worker.** The kill list comes from `GET /api/kills?system=<id>` (authenticated). The Worker asks
  zKillboard and ESI, caches for 5 minutes per system, and returns at most 10 entries. Each uncached call costs 1 to 11
  subrequests (one zKillboard call plus up to 10 ESI killmail reads), under the free plan's 50.
- **EVE-Scout.** Calls are unchanged. They fetch the whole public list and reveal no location.

NFR-02 now names FCM data-only messages as an allowed transport.

**Serves:** NFR-02, FR-15, FR-19.

## D-26: View deltas over the bridge (Accepted). Extends D-02
**Context.** Decoding the whole view on every remote op is too slow (CX-12).

**Decision.**
- `chain.apply` returns `{seq, changed:{systems, links, sigs}, removed:{systems, links, sigs}}`. `ChainRepository` patches
  its maps.
- A full `view()` is built only on load or resync.
- **Budgets:**
  - delta apply round trip under 16 ms
  - cold load (`fromSnapshot` plus `view` in QuickJS, then the Kotlin decode) under 500 ms at 300/600

**Serves:** NFR-03.

## D-27: Housekeeping only when something is due (Accepted). Supersedes D-15's 15-minute cadence
**Decision.**
- The room keeps a `due` column on links, systems and sigs. The alarm is armed for the earliest of these:
  - the next timer end
  - the next due link stage or collapse
  - the next due system removal
  - the next due signature purge
- Housekeeping reads only due rows by index and never loads the whole chain.
- An idle chain wakes the room only when something is actually due (CX-17).

**Serves:** FR-11, NFR-12.

## D-28: Scope trims and accessibility from the first release (Accepted). Supersedes parts of D-13, NFR-10, OPT-02/06/08
- **Accessibility at M2 (CX-39).** These ship with the map at M2 (S08): reduced motion, the contrast test, semantics and
  48 dp targets. S10 (M4) keeps the accessible palette and dashes, and the motion polish.
- **Text (CX-40).** Labels are drawn in screen space at three quantised sizes that match the level-of-detail bands. A
  `TextLayoutResult` is cached per (node, size).
- **Hit-testing (CX-41).** A linear scan over nodes and curves. A grid is added only if the benchmark shows a need.
- **Languages (CX-42).** English parsing is Must: the pilots' client language (Q-06 confirms it). RU, FR and DE dictionary
  rows from the teardown are Should, with fixtures when available.
- **Cuts (CX-43).** OPT-02 (lasso copy and paste), OPT-06 (audit log) and OPT-08 (comments) move to Won't for this plan.
  OPT-01 (export, useful as a backup) and OPT-03 (web view) stay Could.

**Serves:** NFR-03, NFR-07, NFR-10, NFR-12.

## D-29: Push scope and word choice (Accepted)
- **`chain.link` push (CX-30).**
  - It fires only for a new link with home as one end.
  - Pushes are coalesced to at most one per 5 minutes per receiver ("3 new connections at home").
- **Critical push (CX-31).** Text: "J123456 → C3: about to collapse (under 1 h)".
- **Bookmark tokens.**
  - `{time}` prints Decay, EOL or <1h.
  - `{mass}` prints Destab or Crit.
  - The word "critical" is used for the time stage only. The verge mass state shows as Crit.

**Serves:** FR-10, FR-19.

## D-30: Measurable cost and performance targets (Accepted)
- **Cost (CX-44).**
  - The account is on Cloudflare's free plan (worker/README.md). Durable Objects with SQLite storage are available on it.
  - Targets per room:
    - CPU under 5 ms per `chain.op`
    - under 2,000 Durable Object requests a day while mapping
    - storage under 2 MB after the soak test
  - These are recorded in T-S04-09.
- **Frames (CX-27).**
  - p95 frame time of 18 ms or less at 150/300, and 25 ms or less at 300/600.
  - Measured in a new `:benchmark` macrobenchmark module (G-06, T-S08-00).
  - NFR-14 uses the same budget.
- **Branding, automated (audit check 6).**
  - A test greps `android/app/src/main/res` and the UI string sources for "Wanderer". Only the About credit may match.
  - A test checks that `chain.js` and `sigs.js` start with the MIT credit header.

**Serves:** NFR-03, NFR-11, NFR-12, NFR-14.

## D-31: Final corrections from re-verification (Accepted). Supersedes parts of D-03, D-09, D-14 and D-23
- **Passage cap (N-01).**
  - At 600 links × 20 passages, passages alone are about 1.2 MB, so D-23's snapshot bound did not hold.
  - Add a cap of 2,000 passages per chain. The oldest passage in the chain is dropped first.
  - With this cap the snapshot at the caps is estimated at 0.8 MB or less, and the "< 1 MB" test stands.
- **Cache (G-08).** The jspace document is cached by a separate `JspaceCache` (prefix `jspace-`), not as a second
  `UniverseCache` entry (supersedes that line of D-14).
- **Tables (CX-29).** D-03's five-table list and `chain_log` are superseded by S04's table list (D-22) and by the cut of
  OPT-06 (D-28).
- **Parsing lists (CX-22, CX-23, CX-42).** D-09's fixed Upwell id list is superseded by the SDE `structureTypes` table
  (D-24). Its four-language Must is superseded by English as Must and RU, FR and DE as Should (D-28).
- **Paste chunks (N-05).**
  - `sig.paste` gets `chunk: {i, n}`.
  - Removals (`removed: [ids]`) travel only on the last chunk (`i = n - 1`), and the room applies them after it has
    applied every earlier chunk of that paste (`pasteId`).
  - A chunk that arrives without its earlier chunks applies its rows and holds back the removals until the 30 s
    lazy-delete window has passed.
- **Export time mapping (N-06).** Echelon to Wanderer `time_status`:
  - critical → 1 (1h)
  - eol → 2 (4h)
  - decaying → 5 (24h)
  - fresh → the type's lifetime bucket (3, 4, 5 or 6), or 6 when the type is unknown

  Import applies the inverse: 1 → critical, 2 → eol, 3 or 4 → eol (lifetimes under a day), 5 → decaying, 6 → fresh.

**Serves:** MC-07, NFR-06, NFR-09, FR-08, FR-16, NFR-10, OPT-01.

## D-32: Owner answers to the open questions (Accepted, 1 Dec 2026)
- **Q-01 (statics source).** Vendor the Wanderer Community Edition static table (MIT) under `scripts/data/wh-statics.json`,
  with source, commit and licence recorded. T-S01-01 checks the licence file before merge. The pipeline check against SDE
  wormhole types stays.
- **Q-02 (time stages).** The current client has a separate under-1 h stage, so `critical` is a real in-game state that
  pilots read and set. It is not an estimate-only stage. Housekeeping still advances to it by estimate, marked
  "estimated", when nobody has set it.
- **Q-04 (tracking default).** Supersedes D-10 and D-19's "default off". Mapping turns on by itself when a pilot enters
  J-space, with the "Mapping the chain" notification and its Stop button. Stop turns it off until the pilot next enters
  J-space from known space. A pilot can switch the automatic start off in settings. The other D-19 stop conditions are
  unchanged.
- **Q-06 (client language).** Both pilots use the English client. EN parsing is Must, and RU, FR and DE stay Should (D-28).
- **Still open:**
  - Q-03 (ESI J-space kills) is answered by T-S11-01.
  - Q-05 (SDE class field) is answered by T-S01-02.

**Serves:** FR-04, FR-06, FR-08, FR-12, NFR-04, NFR-10, MC-11.

## D-33: Data checked against the real SDE (Accepted, 1 Dec 2026). Answers Q-05; closes T-S01-01 and T-S01-06
A check ran `jspace()` on the current JSONL SDE with the vendored statics.
- **Q-05.** The class is `wormholeClassID` on systems, constellations and regions. The old table is only a fallback.
- **Effects.** They come from `mapSecondarySuns.effectBeaconTypeID`, not from a field on the system.
- **Type names.** SDE names carry a "Wormhole " prefix, which is stripped.
- **Shattered.** It comes from the vendored `shatteredConstellations` (8 constellations, 105 systems). The `J0` name rule
  is kept only as a fallback.
- **Zarzakh.** It has stargates (to Turnur and others), confirming D-24.
- **Type attributes.** The SDE is authoritative. 25 of 100 types differ from Wanderer's `wormholes.json`; the list is in
  `scripts/data/README.md`.
- **Result.** 2,604 J-space systems, 104 types, 430 ships, 18 structure types including the Metenox and Ansiblex. The
  document is 26 KB gzipped.

**Serves:** MC-01, MC-02, MC-11, FR-01, FR-02, NFR-09.

---

## Open questions (need an answer before the named spec merges)
| Id | Question | Blocks | Owner |
|---|---|---|---|
| Q-01 (answered, D-32) | Licence and provenance of the vendored statics file (D-05) | S01 | owner |
| Q-02 (answered, D-32) | Current in-game time stage texts and thresholds (D-07) | S02 | owner (check in game) |
| Q-03 | Does ESI `universe/system_kills` include J-space systems today? (D-18) | S11 | implementer (one ESI call) |
| Q-04 (answered, D-32) | Should tracking default to on for the pilot who creates the chain? (D-10 says off) | S07 | owner |
| Q-05 (answered, D-33) | Which SDE field or table holds the wormhole class in the current JSONL SDE? (D-24) | S01 | implementer (T-S01-02) |
| Q-06 (answered, D-32) | Which client language(s) do the pilots use? English is assumed (D-28) | S03 | owner |
