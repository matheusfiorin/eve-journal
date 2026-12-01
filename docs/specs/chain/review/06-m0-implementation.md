# Review 06: M0 implementation (1 Dec 2026)

M0 (S01, S02, S03, S05) was built by four agents in parallel, each in its own git worktree. Each agent read only its own
spec, decisions and code. The main session merged the work, reviewed it and validated it against real data.

| Spec | Agent model | Result | Main-session fixes after review |
|---|---|---|---|
| S01 J-space data | Sonnet | `jspace()`, the `jspace` doc with ETag/304, `JspaceCache`, `jspace.load` | Checked against the real JSONL SDE (D-33): effects come from `mapSecondarySuns`; the "Wormhole " name prefix is stripped; shattered comes from the vendored constellations; Wanderer statics vendored (MIT, 9e36a42); 25 type differences recorded (the SDE wins) |
| S02 chain.js | Opus | 680 lines, every op, causal tombstones, epoch, infer, housekeep, layout, view deltas, Wanderer tables | Conflict merge only |
| S03 sigs.js | Sonnet | parse, merge, structures, timers, bookmark | `merge` now removes missing sigs by default (`removeMissing`), so FR-08's lazy delete with Undo works. The draft spec said the opposite. |
| S05 routing | Sonnet | `overlay`, `chainFilter`, `nearestBy`, `chainRoute`, bench | None |

**Results:**
- `npm run check` is clean.
- `npm test` gives 452 pass and 0 fail.
- The Android CI build was dispatched for the Kotlin side (`JspaceCache`).

## Choices the agents made where the spec left room (accepted)
**S02:**
- **Model.** It adds bookkeeping fields: `v:{field:seq}` per entity, `hv`, the `ops` opId window, `pend` for held paste
  removals, and `idle` on systems.
- **Room-only ops.** `sig.purge`, plus `link.set {collapsed}` and `link.set {estimated:true}`. These only move forward.
- **Stages.**
  - Stage thresholds use ≤, so a 24 h type starts as `decaying`.
  - A pilot confirming `fresh` guarantees at least 24 h.
  - Setting `time` clears `timeEstimated` and `collapsed`.
- **Zarzakh.** A non-gate hop into or out of Zarzakh asks the pilot instead of mapping a wormhole.
- **Signatures.**
  - A deleted sig keeps its link until it is purged, so Undo restores it.
  - Paste removals default to a 10 s delay.
- **`link.split`.** The near-side link keeps the hole's state and passages.
- **`fromWanderer`.** It returns `{chain, skipped}`, rebuilds through `apply()`, and uses 8 px per grid unit.

**S03:**
- RU/FR/DE strings are best-effort guesses until real fixtures exist. The comment in `sigs.js` says so.
- `{size}` treats anything above 1e9 as capital.

**S05:**
- `skipEol` also drops critical links.
- An unknown size passes with `warn` only when `minSize` is set.
- A link touching Thera or Turnur is a `thera` link.
- An attached overlay can reorder equal-cost ties on base pairs. Costs and hop counts stay identical (tested).
