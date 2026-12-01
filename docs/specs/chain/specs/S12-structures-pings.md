# S12: structures, timers and rally pings (M4)

**Covers:** FR-16, FR-17. **Decisions:** D-09, D-21, D-23, D-24. **Depends on:** S03, S04, S09.

## Design
- **Structures tab** (system sheet):
  - Paste structure lines (`sigs.parseStructures` with the SDE `structureTypes`) to list structures on a system: type, name, owner ticker
    (optional, typed by hand) and notes.
  - Stored with the `struct.set` and `struct.del` ops (S02). Caps: 20 per system and 200 per chain (MC-07).
    - The room table is `chain_structs`, created by S04's migration step 3.
  - Pasting a timer (`sigs.parseTimer`) onto a structure sets `until`. It also creates a shared timer through the existing
    `timer.upsert`, kind `structure`. `structure` is a new `TimerKind` in `fly/timers/Timers.kt`; the room already accepts
    any kind string (G-03). Example label: "Astrahus reinforced: J123456". The existing timer system then notifies.
- **Pings:**
  - "Rally here" and "Alert here" in the node menu send `ping {kind:'rally'|'alert', system, text?}`, only when
    `state.proto` is 3 or more (D-21). The sender can cancel with `ping.cancel {ref}`.
  - The map shows the S10 ripple and a badge until the ping is acked "cant", cancelled by its sender, or 1 h old.
  - `wing/WingNotifier.kt` shows them on the existing `wing` channel (constants in `core/push/Push.kt`) with a "Show on
    chain" action.

## Files
- `chain.js` (struct ops), `worker/wingroom.js` (table)
- `fly/chain/StructuresTab.kt`
- `wing/WingNotifier.kt` (action)
- `fly/timers/Timers.kt` (kind `structure`)

## Tests
- `struct ops validate and cap`
- `timer paste creates timer.upsert with UTC end`
- `rally ping shows on map and expires at 1 h`
- `notification action deep-links to the system`
- goldens: structures tab, ping badge
