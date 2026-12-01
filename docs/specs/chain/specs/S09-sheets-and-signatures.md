# S09: system and connection sheets, signatures, routes (M2, routes in M4)

**Covers:**
- FR-03 (add, delete and second connection from the sheets), FR-05, FR-06, FR-07 (display and edit), FR-08 (UI), FR-09 (UI), FR-10 (UI), FR-13 (UI), FR-14, FR-18

**Decisions:** D-07, D-09, D-12, D-16, D-24, D-29. **Depends on:** S06, S08; S05 for the routes tab.

## Scope
The bottom sheets and screens that edit the chain.

## Design
- **System sheet** (`fly/chain/SystemSheet.kt`). The header shows name, class chip, effect and region.
  - **Overview tab:**
    - statics, each with type, destination class, size, lifetime and total mass (FR-18)
    - tag, status, labels, custom name, temporary name, notes (Markdown text, no images), lock
    - waypoint actions: set destination or add waypoint for me (`/api/waypoints` acts on the caller's own pilot), and
      "Share route with wingmate" through the existing follow mode (FR-14)
    - links to anoik.is, dotlan and zKillboard
  - **Signatures tab:**
    - the list grouped by group. Each row shows id, name, a link chip and an age.
    - **Paste** button, which reads the clipboard in the foreground on tap (Android 12+ shows its own "pasted" toast). It
      shows a preview: "3 new, 2 updated, 1 to remove". Large pastes are sent as chunks of up to 100 rows (D-22).
    - the Apply button sends the paste as `sig.paste` chunks of up to 100 rows. Removals go on the last chunk (D-31). A
      200-row paste is tested.
    - removed rows show a countdown, and a snackbar offers Undo (FR-08).
    - swipe a row to delete, with the same lazy delete and undo.
    - long-press a row: link to a connection (a chooser of this system's links), set type, copy bookmark name (FR-10).
      On API 33+ the system shows its own copy overlay, so the app shows no "copied" snackbar there.
  - **Kills tab:** S11. **Structures tab:** S12.
- **Connection sheet** (`fly/chain/LinkSheet.kt`):
  - Type: wormhole, gate or bridge.
  - Wormhole type: a picker with search, showing K162 and the statics of both ends first. For K162, a destination class
    chooser that includes the grouped classes C1–C3 and C4–C5 (D-24).
  - "Add another connection" (`link.add` with `second: true`) and "Insert a system between" (`link.split`) (D-20).
  - Segmented controls for mass, time (fresh, decaying, EOL, critical) and size. "Save mass" lock. A stage set by
    housekeeping shows "estimated" until a pilot confirms it.
  - **Time left:** "under 4 h (estimated)" (D-07).
  - **Mass:** passed mass, total and jump mass, as a bar (D-12), and the passages list with pilot, ship, mass and time.
    Tap a passage to edit its mass.
  - Linked signatures on each side. Delete connection.
- **Routes** (M4, `fly/chain/RoutesSheet.kt`). Opened from the system sheet or the top bar.
  - Destinations: home, a picked system, or nearest hub, Thera, Turnur or EVE-Scout exit.
  - Filter chips (FR-13). The result is a path list with via icons and warnings, plus "Set as autopilot route" through
    `/api/waypoints`.
- **Settings** (in the chain overflow):
  - lazy delete delay (0, 10 or 30 s; default 10 s, FR-08)
  - the bookmark template, with a live preview and a token help list
  - enabled kinds for paste
  - push kinds (FR-19): new link at home, link critical

## Files
- `fly/chain/SystemSheet.kt`, `LinkSheet.kt`, `SignatureList.kt`, `PastePreview.kt`, `RoutesSheet.kt`, `ChainSettings.kt`
- `wing/WingSettings.kt`
- tests and goldens

## Tests
- Goldens:
  - system sheet (J-space with statics, k-space)
  - signatures with preview and undo
  - connection sheet (K162 with dest, mass bar)
  - routes with warnings
- `PastePreview counts match sigs.merge`
- `bookmark template preview updates live`
- `waypoint action calls /api/waypoints with the right body` (fake backend)

## Acceptance
Every field in FR-05 and FR-06 can be set and round-trips through the room. A real scanner paste from each language
applies.
