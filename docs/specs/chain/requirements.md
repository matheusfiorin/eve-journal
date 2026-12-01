# Requirement matrix

Each row has: **id**, the requirement, **priority** (Must, Should or Could), **milestone**, the **spec(s)** that deliver it,
the **decision(s)** behind it, and **verification**. Verification is one of: unit test (Node `tests/` or Kotlin `src/test`),
worker test (`tests/worker*.test.js`, `tests/wingroom.test.js`), compatibility test (`tests/wingcompat.test.js`, `WingCompatTest.kt`),
golden (Paparazzi), e2e (Playwright), measurement (a benchmark with a stated threshold), or review (a checklist item in S15).

Sources: `W` means the requirement was observed in Wanderer (reference/wanderer-teardown.md). `E` means it comes from
Echelon's own rules (docs/briefs/agent-rules.md, android-design.md, RESUME.md).

## MC: map and domain constraints
Facts and limits of EVE and of this product that every spec must respect.

| Id | Constraint | Pri | M | Spec | Dec | Verification |
|---|---|---|---|---|---|---|
| MC-01 | J-space systems are SDE solar systems with ids from 31000000 to 31999999. Their class comes from the SDE wormhole-class tables, not from the id range. Thera is 31000005. | Must | M0 | S01 | D-05 | unit: pipeline fixture covers C1–C6, C13, Thera, Drifter |
| MC-02 | Special known-space cases: Pochven (region 10000070, classed `pochven`) and Zarzakh (30100000, no gates in or out, classed `zarzakh`). Turnur is ordinary low-sec but takes Thera-style EVE-Scout links. | Must | M0 | S01, S05 | D-05 | unit |
| MC-03 | Connection fields come from fixed sets: **type** is wormhole, gate or bridge. **mass** is normal, half or verge. **time** is fresh, eol or critical. **size** is S, M, L, XL or capital. **System status** is none, home, friendly, lookingFor, warning, target or dangerous. The wire uses these strings (D-06). | Must | M0 | S02 | D-06, D-07 | unit: validator rejects anything else |
| MC-04 | A signature id matches `^[A-Z]{3}-\d{3}$`. A scanner paste row has exactly 6 TAB-separated columns: id, kind, group, name, signal %, distance. | Must | M0 | S03 | D-09 | unit |
| MC-05 | A wormhole type name is `K162` or one letter plus three digits (e.g. `C247`). A K162 is the exit side, and its source type is unknown unless the far side has been seen. | Must | M0 | S01, S03 | D-05 | unit |
| MC-06 | A chain belongs to one wing room, and a room has exactly the two wing pilots (Echelon's existing rule, SessionStore and agent-rules). | Must | M1 | S04 | D-03, D-04 | worker test |
| MC-07 | Caps per chain: 300 systems, 600 connections, 200 signatures per system, 50 passages per connection, notes of 2,000 characters. Client messages stay under the room's 8 KB `MAX_MESSAGE`. | Must | M1 | S02, S04 | D-08 | worker test: each cap returns a clear error |
| MC-08 | Node positions are integers in grid units within ±5000 on each axis. One unit is a quarter of a node height. | Must | M0 | S02, S08 | D-13 | unit |
| MC-09 | A gate connection exists only between two known-space systems that are gate-adjacent in the universe graph. A wormhole connection may join any two systems except Zarzakh. | Must | M0 | S02 | D-05 | unit |
| MC-10 | ESI and Worker limits: character location is cached about 5 s, and `/api/live` allows 30 calls a minute per session. Location can change only once per jump session change (about 10 s minimum). | Must | M3 | S07 | D-10 | unit (pace) + measurement |
| MC-11 | Lifetimes and masses come from the SDE dogma attributes of wormhole types: max stable time, max stable mass, max jump mass, mass regeneration and target class. Statics are not in the SDE (D-05). | Must | M0 | S01 | D-05 | unit |
| MC-12 | One active chain per room. Its **home** (root) system is optional and can be changed by either pilot. | Must | M1 | S02, S04 | D-03 | unit |

## FR: functional requirements

| Id | Requirement | Pri | M | Spec | Dec | Src | Verification |
|---|---|---|---|---|---|---|---|
| FR-01 | The universe data includes every J-space system with its class, effect, statics, shattered flag and region/constellation names. Known-space data is unchanged. | Must | M0 | S01 | D-05, D-14 | W | unit (pipeline) + worker test (doc served with ETag) |
| FR-02 | A wormhole type table, `{type, dest, lifetimeH, totalMass, jumpMass, regen, size}`, is available to the app and the web. | Must | M0 | S01 | D-05 | W | unit |
| FR-03 | Either pilot can add a system (searched by name, k-space or J-space), add a connection between two chain systems, move systems, and delete systems or connections. A deletion takes the deleted system's connections and their signature links with it. | Must | M2 | S02, S04, S08, S09 | D-03, D-06 | W | unit + worker + golden |
| FR-04 | With tracking on, each pilot's jumps add the new system and a connection automatically: gate if gate-adjacent, otherwise wormhole. Pod deaths, clone jumps and filaments do not create connections (D-11). | Must | M3 | S07, S02 | D-10, D-11 | W | unit (inference table) + Kotlin test |
| FR-05 | System editing: custom name (≤ 24 chars), temporary name, tag (one letter or digit), status, up to 3 labels, notes, and lock. A locked system cannot be moved, deleted or auto-removed. | Must | M2 | S02, S09 | D-06 | W | unit + golden |
| FR-06 | Connection editing: type, wormhole type (with K162 destination class), mass state, time state, size, and "save mass" (locked). The time state's set-at time drives a time-left estimate (D-07). | Must | M2 | S02, S09 | D-07 | W | unit + golden |
| FR-07 | Each jump through a wormhole connection is logged as a passage: pilot, ship type, ship mass and time. The connection shows the passed mass next to the type's total and jump mass, and passage mass can be edited. | Must | M3 | S07, S09 | D-12 | W | unit + golden |
| FR-08 | Pasting a scanner copy into a system parses signatures (EN, RU, FR, DE). It merges by rank and shows added, updated and removed counts before applying. Removals wait out a lazy-delete delay (0, 10 or 30 s, default 10) that Undo cancels. | Must | M2 | S03, S09 | D-09 | W | unit (fixtures per language) + golden |
| FR-09 | A wormhole signature can be linked to a connection that leaves its system, and the link shows on the map. Changing the signature's group away from Wormhole, or deleting either side, unlinks it. | Must | M2 | S02, S03, S09 | D-09 | W | unit |
| FR-10 | Bookmark names come from a template with tokens: `{index}`, `{chain}`, `{sig}`, `{sig3}`, `{type}`, `{dest}`, `{size}`, `{mass}`, `{time}`, `{dir}`, `{spawn}`, `{temp}`. Copy puts the name on the clipboard. | Should | M2 | S03, S09 | D-09 | W | unit |
| FR-11 | Housekeeping: a connection past its time left plus 1 h is marked collapsed and removed after 24 h. A system with no connections, no pilot, no lock and not home is removed after 24 h. Both pilots see the removal. | Should | M2 | S02, S04 | D-15 | W | worker test (alarm) |
| FR-12 | The map shows each pilot's current system and ship, and the pilot is moved with a short animation on each jump. Each pilot's own toggle can stop sharing. | Must | M3 | S07, S08 | D-10 | W, E | golden + Kotlin test |
| FR-13 | Routes through the chain plus the gate map: to home, to a chosen system, and "nearest" for trade hubs, Thera, Turnur and EVE-Scout exits. Filters: skip EOL, skip critical, skip verge mass, skip holes too small for a chosen size, and avoid Pochven, Thera, high, low or null. | Must | M4 | S05, S09 | D-16 | W | unit (route) |
| FR-14 | From a system: set destination or add a waypoint for one pilot (existing `/api/waypoints`). | Should | M2 | S09 | — | W | Kotlin test |
| FR-15 | Kill heat per system for the last hour (0, 1–5, 6–30, over 30) and, on tap, a list of recent kills with zKillboard links. | Should | M4 | S11 | D-18 | W | unit + golden |
| FR-16 | Pasting a structure line or a reinforcement timer from the game adds a structure to a system. A timer creates a shared timer in the existing timer system. | Could | M4 | S12 | D-09 | W | unit |
| FR-17 | Rally and alert pings on a chain system reuse the wing room `ping` with a new `system` target. They show on the map until cancelled or for at most 1 h. | Should | M4 | S12 | D-04 | W | worker + compat test |
| FR-18 | A system info sheet shows the class, effect, statics (type, destination, size, lifetime, mass) and links to anoik.is, dotlan and zKillboard. | Must | M2 | S09, S01 | D-05 | W | golden |
| FR-19 | A wingmate who is offline gets a push for: a new connection off home, a rally ping, and a home-chain connection going critical. Each kind can be turned off. | Should | M4 | S13, S04 | D-04 | E | worker test (push payloads) |
| FR-20 | Edits made offline are queued and replayed in order on reconnect. Conflicting field edits resolve last-write-wins by server order. A delete wins over a later update to the same entity for 24 h. | Must | M1 | S02, S04, S06 | D-08 | — | unit + worker + Kotlin test |
| FR-21 | A "Tidy" action lays out the chain as a tree from home (or the current system), keeping locked systems in place. | Should | M2 | S02, S08 | D-13 | W | unit |
| FR-22 | The Cockpit shows a card for the current system: class, statics and connections out with their states. | Should | M4 | S13 | — | E | golden |

## NFR: non-functional requirements

| Id | Requirement | Pri | M | Spec | Dec | Verification |
|---|---|---|---|---|---|---|
| NFR-01 | **Compatibility.** Protocol 2 clients (older APKs, the web) keep working against a protocol 3 room. The chain only uses new message types, unknown types are ignored, and existing frames are never renamed. | Must | M1 | S04, S06 | D-04 | compat tests in both languages |
| NFR-02 | **Privacy.** Chain contents and pilot locations never reach a public endpoint, a log line, an analytics call or a third party. zKillboard and EVE-Scout get system ids only, never pilot ids. | Must | all | S04, S07, S11, S15 | D-18 | worker test (logs), review |
| NFR-03 | **Performance.** The map draws 150 systems and 300 connections at 55 fps or better on a Pixel 6-class device, and pan and zoom stay smooth at 300/600. Parsing 500 scanner rows in QuickJS takes under 100 ms. Applying a chain snapshot takes under 300 ms. | Must | M2 | S08, S03, S06 | D-02, D-13 | measurement (macrobenchmark + node bench) |
| NFR-04 | **Battery and network.** Fast location polling (5–10 s) runs only with tracking on and the pilot in J-space or on a chain system, while the app is visible or the Cockpit service is running. It backs off to the normal pace after 10 minutes docked or offline. It never goes over 12 calls a minute. | Must | M3 | S07 | D-10 | unit (pace table) + measurement |
| NFR-05 | **Durability.** The room's SQLite migration to `SCHEMA_VERSION` 3 is additive and idempotent on every wake. No timer, item, status or session data is lost. | Must | M1 | S04 | D-03 | worker test (v2 → v3 with data) |
| NFR-06 | **Abuse and limits.** The server enforces each cap, field length and rate limit with a clear error. Chain ops share the room's 40 per 10 s budget, and a paste is one op. | Must | M1 | S04 | D-08 | worker test |
| NFR-07 | **Accessibility.** Touch targets are at least 48 dp. Every node and connection has a TalkBack description. An accessible theme pairs colours with dash patterns and icons. The app follows the system "remove animations" setting. Text contrast is at least 4.5:1. | Must | M4 | S08, S10 | D-17 | golden + review |
| NFR-08 | **Testability.** Pure logic (model, parser, naming, routing, inference) lives in JS modules tested in Node and runs unchanged in QuickJS. Kotlin keeps the UI and the platform glue thin. | Must | M0 | S02, S03, S05 | D-02 | CI |
| NFR-09 | **Data size.** J-space data is a separate versioned document with an ETag, under 150 KB gzipped. The k-space universe document does not grow. | Must | M0 | S01 | D-14 | unit (size check in pipeline test) |
| NFR-10 | **Localisation.** The parser accepts EN, RU, FR and DE scanner text. UI copy is plain, sentence-case English (Echelon rule). | Must | M0 | S03 | D-09 | unit |
| NFR-11 | **Licensing and branding.** Ported logic credits Wanderer's MIT licence. Nothing uses Wanderer's name, logo, theme or text in the UI. | Must | all | S15 | D-01, D-17 | review |
| NFR-12 | **Cost.** No new paid service. Room storage is bounded by MC-07 and housekeeping. Cloud work for a full chain stays within the current Workers plan. | Must | all | S04, S15 | D-03 | review + measurement |
| NFR-13 | **Observability.** Chain errors and rejects are counted in Workers Logs by kind, without ids, names or systems. | Should | M1 | S04 | — | worker test |
| NFR-14 | **Motion quality.** Animations use Echelon's motion tokens (`ui/motion`), run at 60 fps, can be interrupted, and never block input. | Should | M4 | S10 | D-17 | golden + review |
| NFR-15 | **Build health.** The Android bundle, the web and the Worker keep their CI green on each spec's PR. New top-level web files go in the `pages.yml` copy line, and new boot modules in `modulepreload` (tests/package.test.js). | Must | all | all | — | CI |

## OPT: optional requirements (delivered in M5 if time allows)

| Id | Requirement | Pri | Spec | Dec | Verification |
|---|---|---|---|---|---|
| OPT-01 | Export the chain to JSON in Wanderer's export shape, and import it back (merge or replace). | Could | S14 | D-06 | unit (round trip) |
| OPT-02 | Copy selected systems and connections and paste them into the chain at a point. | Could | S14 | — | unit |
| OPT-03 | Web app: a read-only chain view in the Map tab (mapview.js layer). | Could | S14 | D-02 | e2e |
| OPT-04 | Capital jump planning link to dotlan for a system. | Could | S14 | — | unit |
| OPT-05 | A remaining-mass estimate (total minus passed, with regeneration) and a "can my ship go" check for the current fit. | Could | S14 | D-12 | unit |
| OPT-06 | An audit log of chain edits (who, what, when) kept 30 days. | Could | S14 | D-03 | worker test |
| OPT-07 | A Discord alert for kills in chain systems through the existing webhook (alerts.js). | Could | S11 | D-18 | worker test |
| OPT-08 | Comment threads per system (beyond the single notes field). | Could | S14 | — | unit |
| OPT-09 | Picture-in-picture and home widget show the current system's connections. | Could | S13 | — | golden |
| OPT-10 | More than one chain per room (named maps). | Won't (this plan) | — | D-03 | — |
| OPT-11 | Read a pilot's Wanderer map through its API with a map key the pilot supplies. | Won't (this plan) | — | D-01 | — |
