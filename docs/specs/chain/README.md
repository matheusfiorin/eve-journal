# Chain: a shared wormhole chain map for Echelon (spec-driven plan)

Status: **planned, ready to implement** (branch `spec/chain`, cut from `main` at 0304702, 1 Dec 2026).

## What we are building
A live map of the wormhole chain the two wing pilots are in, shared through the wing room, on Android first.

- Pilots add systems and connections by hand, or the app adds them as each pilot jumps.
- Each connection carries the wormhole type, mass state, time state and largest ship that fits.
- Pilots paste signatures straight from the in-game scanner. Signatures link to connections, and the app names bookmarks
  from a template.
- The map shows where each pilot is, kill activity, and routes out through the chain to hubs, home or Thera/Turnur.
- It also carries rally/alert pings, structure timers pasted from the game, and notifications to an offline wingmate.

The feature set was mapped from wanderer.ltd, a public wormhole mapper (Phoenix LiveView + React Flow; its self-hosted
edition is MIT-licensed). We reproduce **behaviour**, not branding or look: Echelon keeps its own design tokens, copy and
motion. See [decisions.md](decisions.md) D-01 and D-17.

## Documents
| File | What it holds |
|---|---|
| [requirements.md](requirements.md) | Requirement matrix: map/domain constraints (MC), functional (FR), non-functional (NFR), optional (OPT), each with priority, milestone, spec and how it is verified |
| [decisions.md](decisions.md) | Decision log (D-xx): context, options, choice, consequences, and the requirements each decision serves |
| [specs/](specs/) | One small spec per deliverable (S01–S15): scope, requirements covered, design, files, migrations, tests, acceptance |
| [tasks.md](tasks.md) | Task breakdown per spec (T-Sxx-nn), with dependencies, size and done-when |
| [traceability.md](traceability.md) | Requirement → spec → task → test, and the open questions |
| [review/](review/) | 01 coverage proof, 02 contradiction analysis, 03 codebase grounding, 04 resolution log (every finding and what changed), 05 re-verification |
| [reference/wanderer-teardown.md](reference/wanderer-teardown.md) | The reverse-engineered reference: protocol, data shapes, parser rules, tokens, API |

## Milestones
| Milestone | Specs | Outcome | Ships to pilots? |
|---|---|---|---|
| **M0 Data and core** | S01, S02, S03, S05 | J-space and wormhole data in the universe docs; pure, Node-tested `chain.js`, `sigs.js` and routing over extra links | No (library only) |
| **M1 Shared room** | S04, S06 | Wing room protocol 3 stores and fans out the chain; Android repository with an offline queue | Behind a flag |
| **M2 Map MVP** | S08, S09 (plus `:benchmark`) | Map screen, system and connection sheets, signature paste, manual mapping, base accessibility | Yes (flag on) |
| **M3 Auto-mapping** | S07 | Faster J-space polling, jump detection, passages and pilot markers | Yes |
| **M4 Intel and polish** | S10, S11, S12, S13 | Motion, haptics and accessible theme; kills; structures and pings; notifications and the Cockpit card | Yes |
| **M5 Optional and release** | S14, S15 | Export/import, web view, jump link, mass estimate; docs, goldens, signed release | Yes |

Order of work inside a milestone follows the dependencies in [tasks.md](tasks.md). M0 can be built by several agents in
parallel, because S01, S03 then S02, and S05 do not touch the same files. Everything a pilot sees at M2 already has 48 dp
targets, TalkBack, contrast and reduced motion (D-28). The accessible palette and the motion polish come at M4.

## How to work a spec
1. Read the spec, its decisions and its rows in requirements.md. Read `docs/briefs/agent-rules.md` (common rules) and,
   for Android work, `docs/briefs/android-design.md`.
2. Write the tests named in the spec's **Tests** section first. They are the acceptance criteria in code.
3. Implement the tasks in order. A task is done when its *done when* holds and `npm run check`, `npm test` and (for
   Android) `./gradlew :app:testDebugUnitTest :app:verifyPaparazziDebug` pass.
4. Tick the task in tasks.md and update traceability.md if a test name changed.
5. A change to a decision needs a new D-xx entry that supersedes the old one. Do not edit history.

## Glossary
- **Chain:** the systems and connections one wing room is mapping. There is one active chain per room (D-03).
- **System (node):** a solar system on the chain. **Connection (link):** a wormhole, gate or jump bridge between two systems.
- **Signature (sig):** a scanner result `ABC-123`. A wormhole sig can be **linked** to the connection it leads through.
- **Passage:** one recorded jump through a connection, with the ship and its mass.
- **Mass state:** normal (more than 50% left), half (10–50%, "destab") and verge (under 10%, "crit").
- **Time state:** fresh, decaying (under 24 h), end of life (EOL, under 4 h) and critical (under 1 h). With the type's
  lifetime it gives the time left (D-07, D-24). The word "critical" means only this. The verge mass state shows as "Crit"
  in bookmarks (D-29).
- **K162:** the exit side of a wormhole. Its real type is known only from the side it was opened on.
