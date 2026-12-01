# S08: the Chain map screen (M2)

**Covers:** FR-03 (UI), FR-12 (markers), FR-15 (heat ring), FR-21 (Tidy), MC-08, NFR-03, NFR-07. **Decisions:** D-13,
D-17. **Depends on:** S06.

## Scope
A new Fly feature, **Chain**: a pannable, zoomable map of the room's chain.

## Design
- **Placement.** `fly/chain/ChainFeature.kt`, registered in `nav/Registry.kt` under Fly, behind the S06 flag.
  - Entry points: the Fly list, a Cockpit shortcut, and an app shortcut ("Chain").
- **Canvas.** `fly/chain/ChainCanvas.kt` draws one `Canvas`:
  - **Edges:** a cubic curve between node sides. A two-layer stroke shows time (outer) and mass (inner).
    - Gates are solid green-family lines. Bridges are dashed.
    - Inferred links get a subtle dotted outer stroke.
    - Collapsed links fade out.
  - **Nodes:** a 130×34 dp rounded rect. The class chip is coloured (C1–C6, high/low/null, Thera, C13, Pochven) and sits
    next to the name, or the custom name with the real name small.
    - It also shows the tag badge, the status tint, up to 3 label dots, a statics line in small text when zoomed in, a
      signature count, and a pilot-present dot.
    - A **home** marker sits on the root.
  - **Kill heat:** a soft outer ring at three intensities (S11 provides the data; an empty ring is used until then).
  - **Pilots:** an avatar badge (from images.evetech.net, cached by Coil) on the node, with a ship-type glyph.
  - **Level of detail:** below 0.6× zoom it draws only name and class, and below 0.35× only class dots.
- **Gestures.**
  - Tap a node: the system sheet (S09). Tap an edge: the connection sheet.
  - Long-press a node: the quick menu (tag, status, waypoint, rally, lock, delete).
  - Long-press empty space: add system, paste, tidy.
  - Drag a node to move it (snap to grid, batched `sys.move` on release). Pan and zoom with two fingers.
  - Double-tap: zoom to fit.
- **Hit-testing.** A uniform spatial grid of 4×4 node cells. For edges, a point-to-curve distance check of 24 dp or less.
  Every target is at least 48 dp after zoom compensation (NFR-07): small nodes grow their hit box, not their drawing.
- **Top bar.**
  - Chain name ("Chain"), Mapping on/off (S07), a search field (jump to a system), and the theme toggle (standard or
    accessible, S10).
  - Overflow menu: tidy, clear chain, export (S14).
- **Empty state.** "No chain yet. Add your home system, or turn on mapping and jump in." with Add system and Turn on
  mapping buttons.
- **Offline banner.** "Offline, showing the last chain. Edits will be sent when you reconnect."
- **Accessibility.**
  - Each node and edge is a semantics node with a content description, for example "J123456, C3, home, 2 pilots, 1
    connection end of life".
  - The semantics tree follows chain order from home. A list view toggle shows the same content as a tree list for
    TalkBack users.

## Files
- `fly/chain/ChainFeature.kt`, `ChainScreen.kt`, `ChainCanvas.kt`, `ChainHitTest.kt`, `ChainStyle.kt`, `ChainList.kt`
- `nav/Registry.kt`
- tests and Paparazzi goldens under `src/test/.../fly/chain/`

## Tests
- `ChainHitTest: node, edge and empty hits at 0.35×, 1×, 2×`
- `ChainStyle maps every MC-03 state to a stroke` (standard and accessible)
- Goldens:
  - empty
  - a 12-system chain (every state)
  - LOD at 0.5×
  - accessible theme
  - offline banner
  - list view
- Macrobenchmark: a 150/300 fixture, frame time p95 ≤ 18 ms during a fling (NFR-03)

## Acceptance
Goldens are recorded and reviewed. The benchmark passes on the reference phone. TalkBack reads every node.
