# Requirement matrix

Each row has:
- **id**
- the requirement
- **priority:** Must, Should, Could or Won't
- **milestone:** when it is first delivered; later polish is named in the spec column
- the **spec(s)** that deliver it
- the **decision(s)** behind it
- **verification**

Verification is one of:
- unit test (Node `tests/` or Kotlin `src/test`)
- worker test (`tests/worker*.test.js`, `tests/wingroom.test.js`)
- compatibility test (`tests/wingcompat.test.js`, `WingCompatTest.kt`)
- golden (Paparazzi)
- e2e (Playwright)
- benchmark (the `:benchmark` module or a Node bench, with a stated threshold)
- review (a checklist item in S15)

Sources: `W` means the requirement was observed in Wanderer (reference/wanderer-teardown.md). `E` means it comes from
Echelon's own rules (docs/briefs/agent-rules.md, android-design.md, RESUME.md). Rows changed in the review round cite the
D-19 to D-30 entries.

The **M** column is the milestone where a requirement first ships. Some are then extended by a later spec, named in the
spec column. FR-12 ships instant marker moves at M3 and the animation at M4 (S10). NFR-07 ships targets, TalkBack,
contrast and reduced motion at M2, and the accessible palette at M4 (S10). Their trace rows cite the later tasks on
purpose.

## MC: map and domain constraints

| Id | Constraint | Pri | M | Spec | Dec | Verification |
|---|---|---|---|---|---|---|
| MC-01 | J-space systems are SDE solar systems with ids from 31000000 to 31999999 (Abyssal and other ranges excluded). Their class comes from the SDE, not from the id. Thera is 31000005. | Must | M0 | S01 | D-05, D-24 | unit: pipeline fixture covers C1–C6, C13, Thera, Drifter; a 32xxxxxx id is excluded |
| MC-02 | Special cases. Pochven (region 10000070) is classed `pochven`. Zarzakh (30100000) is classed `zarzakh`: gates are allowed and wormholes are not. Turnur is low-sec with Thera-style EVE-Scout links. | Must | M0 | S01, S05 | D-05, D-24 | unit |
| MC-03 | Fixed sets. **Type:** wormhole, gate, bridge. **Mass:** normal, half, verge. **Time:** fresh, decaying, eol, critical. **Size:** S, M, L, XL, capital. **System status:** none, home, friendly, lookingFor, warning, target, dangerous. The wire uses these strings. | Must | M0 | S02, S08 | D-06, D-07, D-24 | unit: the validator rejects anything else; the style test maps every state |
| MC-04 | A signature id matches `^[A-Z]{3}-\d{3}$`. A scanner paste row has exactly 6 TAB-separated columns: id, kind, group, name, signal %, distance. | Must | M0 | S03 | D-09 | unit |
| MC-05 | A wormhole type is `K162` or one letter plus three digits. K162 is the exit side, and its source type is unknown unless the far side has been seen. A type may lead to more than one destination class. | Must | M0 | S01, S03 | D-05, D-24 | unit |
| MC-06 | A chain belongs to one wing room. A room has exactly the two wing pilots (Echelon's existing rule). | Must | M1 | S04 | D-03 | worker test |
| MC-07 | Caps per chain: 300 systems, 600 links, 200 sigs per system and 3,000 in total, 20 passages per link and 2,000 in total, notes ≤ 2,000 characters per system and 20 KB in total, 20 structures per system and 200 in total. Inbound `chain.op` ≤ 32 KB; other frames ≤ 8 KB. | Must | M1 | S02, S04 | D-08, D-22, D-23, D-31 | worker test: each cap gives a clear error; snapshot at the caps < 1 MB |
| MC-08 | Node positions are integer grid units within ±5000 on each axis. One unit is a quarter of a node height. | Must | M0 | S02, S08 | D-13 | unit |
| MC-09 | A gate link joins two systems that are gate-adjacent in the universe graph. A wormhole link may join any two systems except Zarzakh. | Must | M0 | S02, S05 | D-05, D-16, D-24 | unit |
| MC-10 | ESI caches character location for about 5 s. `/api/live` allows 30 calls a minute per session. A system change happens at most once per session-change timer (about 10 s). | Must | M3 | S07 | D-10, D-19 | unit (pace) + benchmark |
| MC-11 | Lifetimes and masses come from the SDE dogma attributes of wormhole types (max stable time, max stable mass, max jump mass, mass regeneration, target class), read by attribute name. Statics are not in the SDE. | Must | M0 | S01 | D-05 | unit |
| MC-12 | One active chain per room. Its **home** system is optional, and either pilot can set it. | Must | M1 | S02, S04 | D-03 | unit |

## FR: functional requirements

| Id | Requirement | Pri | M | Spec | Dec | Src | Verification |
|---|---|---|---|---|---|---|---|
| FR-01 | The universe data includes every J-space system with its class, effect, statics, shattered flag and region/constellation names. Known-space data is unchanged. | Must | M0 | S01 | D-05, D-14, D-24 | W | unit (pipeline) + worker test (doc served with ETag) |
| FR-02 | A wormhole type table, `{type, dest[], lifetimeH, totalMass, jumpMass, regen, size}`, plus ship mass and structure type tables, is available to the app and the web. | Must | M0 | S01 | D-05, D-24 | W | unit |
| FR-03 | Either pilot can: add a system (search by name over k-space and J-space); add a connection between two chain systems (or a second one between the same pair); move systems; delete systems or connections. A deleted system takes its links and their sig links with it. | Must | M2 | S02, S04, S08, S09 | D-03, D-06, D-20 | W | unit + worker + golden |
| FR-04 | With tracking on, each pilot's jumps add the new system and a link: gate if adjacent, wormhole by D-20's rules. Ship changes and unknown known-space hops ask first. | Must | M3 | S02, S07 | D-19, D-20 | W | unit (inference table) + Kotlin test + trace replay |
| FR-05 | System editing: custom name (≤ 24 chars), temporary name, tag (one letter or digit), status, up to 3 labels, notes, lock. A locked system cannot be moved, deleted or removed by housekeeping. | Must | M2 | S02, S09 | D-06 | W | unit + golden |
| FR-06 | Connection editing: type, wormhole type (K162 with a destination class, including grouped classes), mass, time stage, size, "save mass" lock. The stage's set time drives a time-left estimate. | Must | M2 | S02, S09 | D-07, D-24 | W | unit + golden |
| FR-07 | Each wormhole jump is logged as a passage (pilot, ship type, ship mass, time). The connection shows passed mass next to the type's total and jump mass. Passage mass can be edited. | Must | M3 | S02, S07, S09 | D-12, D-24 | W | unit + golden |
| FR-08 | Pasting a scanner copy into a system parses signatures (EN Must; RU, FR, DE Should). The merge goes by rank. The pilot sees added, updated and removed counts before applying. Removals wait out the lazy-delete delay (0, 10 or 30 s, default 10), and Undo cancels them. | Must | M2 | S03, S09 | D-09, D-28 | W | unit (fixtures) + golden |
| FR-09 | A wormhole sig can be linked to a link that leaves its system, and the map shows the sig id at that end of the link. Changing the sig's group away from Wormhole, or deleting either side, unlinks it. | Must | M2 | S02, S03, S08, S09 | D-09 | W | unit + golden |
| FR-10 | Bookmark names come from a template with the tokens defined in S03 (`{index}`, `{chain}`, `{sig}`, `{sig3}`, `{type}`, `{dest}`, `{size}`, `{gt}`, `{mass}`, `{time}`, `{dir}`, `{spawn}`, `{temp}`). Copy puts the name on the clipboard. | Should | M2 | S03, S09 | D-09, D-29 | W | unit |
| FR-11 | Housekeeping. A link moves to the next time stage by estimate. A link past its estimated end plus 1 h is marked collapsed, then removed 24 h later. A system with no links, no pilot, no lock and not home is removed after 24 h. Both pilots see the changes. | Should | M2 | S02, S04 | D-15, D-24, D-27 | W | unit + worker test (alarm) |
| FR-12 | The map shows each pilot's current system and ship, and a jump moves the pilot's badge with an animation (instant under reduced motion). Visibility follows the pilot's existing "share status" opt-in. | Must | M3 | S07, S08, S10 | D-10, D-19 | W, E | golden + Kotlin test |
| FR-13 | Routes through the chain plus the gate map: to home, to a chosen system, and the nearest trade hub, Thera, Turnur or EVE-Scout exit. Filters: skip EOL, critical, verge mass or holes too small for a chosen size; avoid Pochven, Thera, high, low or null. | Must | M4 | S05, S06, S09 | D-16 | W | unit (route) |
| FR-14 | From a system, set it as my destination or add a waypoint (existing `/api/waypoints`, my own pilot). Share the route with my wingmate through the existing follow mode. | Should | M2 | S09 | — | W | Kotlin test |
| FR-15 | Kill heat per system for the last hour (0, 1–5, 6–30, over 30). Tapping shows recent kills with zKillboard links, fetched through the Worker. | Should | M4 | S08, S11 | D-18, D-25 | W | unit + golden |
| FR-16 | Pasting a structure line (any SDE structure type) or a reinforcement timer from the game adds a structure to a system. A timer also creates a shared timer (`structure` kind). | Could | M4 | S02, S03, S12 | D-09, D-24 | W | unit |
| FR-17 | Rally and alert pings on a system reuse the wing room `ping` (its `system` field and two new kinds). They show on the map until the sender cancels, the receiver acks "can't", or 1 h passes. | Should | M4 | S04, S12 | D-21 | W | worker + compat test |
| FR-18 | A system info sheet shows class, effect, statics (type, destination, size, lifetime, mass) and links to anoik.is, dotlan and zKillboard. | Must | M2 | S01, S09 | D-05 | W | golden |
| FR-19 | An offline wingmate gets a push for: a new link at home (coalesced, at most one per 5 min), a rally ping (the existing ping push), and a home-chain link reaching critical. Each kind can be turned off. | Should | M4 | S04, S13 | D-21, D-25, D-29 | E | worker test (data-only payloads) |
| FR-20 | Offline edits are queued (up to 500 ops) and replayed in order on reconnect. Field edits are last-write-wins by server order. An update written against state older than a delete is dropped. An explicit add brings an entity back. | Must | M1 | S02, S04, S06 | D-08, D-22 | — | unit + worker + Kotlin test |
| FR-21 | "Tidy" lays out the chain as a tree from home (or the current system), keeping locked systems in place. | Should | M2 | S02, S08 | D-13 | W | unit |
| FR-22 | The Cockpit shows a card for the current system: class, statics, and links out with their states. | Should | M4 | S13 | — | E | golden |

## NFR: non-functional requirements

| Id | Requirement | Pri | M | Spec | Dec | Verification |
|---|---|---|---|---|---|---|
| NFR-01 | **Compatibility.** Protocol 2 clients keep working against a protocol 3 room. Chain traffic uses only new types and reaches only sockets that sent `chain.sync`. Existing frames are never renamed. | Must | M1 | S04, S06 | D-04, D-21, D-22 | compat tests in both languages |
| NFR-02 | **Privacy.** Chain contents and pilot locations never reach a public endpoint, a log line or analytics. Third parties get only what D-25 allows: FCM data-only ids, and the Worker's zKillboard and ESI calls. | Must | all | S04, S07, S11, S13, S15 | D-18, D-25 | worker test (logs, payloads) + review |
| NFR-03 | **Performance.** p95 frame time ≤ 18 ms at 150 systems / 300 links and ≤ 25 ms at 300/600. Parsing 500 scanner rows in QuickJS < 100 ms. Delta apply < 16 ms. Cold load < 500 ms at 300/600. | Must | M2 | S03, S06, S08 | D-02, D-13, D-26, D-30 | benchmark (automated measurement: Node benches in CI, `:benchmark` on the reference phone) |
| NFR-04 | **Battery and network.** Chain pace is 6 s (never more than 12 calls a minute), only under D-19's conditions. Chain mode costs at most 3 percentage points more battery per 30 minutes than the normal pace. | Must | M3 | S07 | D-10, D-19 | unit (pace table) + benchmark |
| NFR-05 | **Durability.** The room migration to `SCHEMA_VERSION` 3 is additive and idempotent on every wake. No timer, item, status or session data is lost. | Must | M1 | S04 | D-03 | worker test (v2 → v3 with data) |
| NFR-06 | **Abuse and limits.** The server enforces every cap, length and rate with a clear error. Chain messages cost `ceil(bytes / 8 KB)` of the room's 40 per 10 s budget. | Must | M1 | S04 | D-08, D-22, D-23 | worker test |
| NFR-07 | **Accessibility.** Targets ≥ 48 dp. TalkBack descriptions on every node and link, plus a list view. Text contrast ≥ 4.5:1. The app follows "remove animations". All of these ship at M2. The accessible theme (dash patterns, icons, Okabe-Ito) ships at M4. | Must | M2 | S08, S10, S15 | D-17, D-28 | golden + contrast unit test + review |
| NFR-08 | **Testability.** Pure logic (model, parser, naming, routing, inference) lives in JS modules tested in Node and runs unchanged in QuickJS. Kotlin keeps the UI and platform glue thin. | Must | M0 | S02, S03, S05, S06 | D-02 | CI: `tests/chain.test.js`, `tests/sigs.test.js`, `tests/route.test.js`, `android-bundle.test.js` |
| NFR-09 | **Data size.** J-space data is a separate versioned document with an ETag, under 150 KB gzipped. The k-space universe document does not change. | Must | M0 | S01 | D-14 | unit (size check) |
| NFR-10 | **Localisation.** The parser accepts English scanner text (Must) and RU, FR, DE (Should). UI copy is plain, sentence-case English. | Must | M0 | S03 | D-09, D-28 | unit |
| NFR-11 | **Licensing and branding.** Ported logic credits Wanderer's MIT licence. The UI never uses Wanderer's name, logo, theme or text, except in the About credit. | Must | all | S03, S15 | D-01, D-17, D-30 | unit (string grep and header test) + review |
| NFR-12 | **Cost.** No new paid service; the free plan stays sufficient. Per room: < 5 ms CPU per op, < 2,000 Durable Object requests a day while mapping, < 2 MB storage. | Must | all | S04, S15 | D-03, D-27, D-30 | worker test (soak with recorded figures) + review |
| NFR-13 | **Observability.** Chain rejects are counted in Workers Logs by kind, without ids, names or systems. | Should | M1 | S04 | — | worker test |
| NFR-14 | **Motion quality.** Animations use Echelon's motion tokens, can be interrupted, never block input, and stay within NFR-03's frame budget. | Should | M4 | S10, S15 | D-17, D-30 | golden + benchmark + review |
| NFR-15 | **Build health.** Android, web and Worker CI stay green on each spec's PR. Top-level web modules are listed and tested (S15). | Must | all | S02, S03, S15 | — | CI: `package.test.js` (with the lazy-module assertion), `android-bundle.test.js` |

## OPT: optional requirements

| Id | Requirement | Pri | Spec | Dec | Verification |
|---|---|---|---|---|---|
| OPT-01 | Export the chain as JSON in Wanderer's export shape and import it back (merge or replace). Import maps statuses we lack to `none` and drops `custom_info`. | Could | S02, S14 | D-06 | unit (round trip of our own fields; lossy import tested) |
| OPT-03 | Web app: a read-only chain view in the Map tab. | Could | S04, S14 | D-02 | e2e |
| OPT-04 | A capital jump planning link to dotlan for a system. | Could | S14 | — | unit |
| OPT-05 | A remaining-mass estimate (total minus passed, plus regeneration), always labelled an estimate, with a "can my ship go" check against ship mass. | Could | S14 | D-12 | unit |
| OPT-07 | A Discord alert for kills in chain systems through the existing webhook. | Could | S11 | D-18 | worker test |
| OPT-09 | Picture-in-picture and the home widget show the current system's links. | Could | S13 | — | golden |
| OPT-02 | Lasso copy and paste of chain areas. | Won't (this plan) | — | D-28 | — |
| OPT-06 | An audit log of chain edits. | Won't (this plan) | — | D-28 | — |
| OPT-08 | Comment threads per system. Notes cover the need. | Won't (this plan) | — | D-28 | — |
| OPT-10 | More than one chain per room. | Won't (this plan) | — | D-03 | — |
| OPT-11 | Read a Wanderer map through its API. | Won't (this plan) | — | D-01 | — |
| OPT-12 | ACLs and roles, several characters per pilot, activity statistics, map subscriptions. These don't apply to a fixed two-pilot room. | Won't | — | D-03 | — |
| OPT-13 | "Routes by" blue or red loot buyers or security offices, EDENCOM and Triglavian avoidance, and user-defined hubs. | Won't (this plan; revisit after M4) | — | D-16 | — |
