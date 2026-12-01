# S08: the Chain map screen (M2)

**Covers:** MC-03 (styles), MC-08, FR-03 (UI), FR-09 (sig label on links), FR-12 (markers), FR-15 (heat ring), FR-21 (Tidy),
NFR-03, NFR-07 (targets, semantics, contrast, reduced motion). **Decisions:** D-13, D-17, D-28, D-30. **Depends on:** S06.

## Scope
A new Fly feature, **Chain**: a pannable, zoomable map of the room's chain.

## Design
- **Placement.** `fly/chain/ChainFeature.kt`, registered in `nav/Registry.kt` under Fly, behind the S06 flag.
  - Entry points: the Fly list, a Cockpit shortcut, and an app shortcut ("Chain").
- **Canvas.** `fly/chain/ChainCanvas.kt` draws one `Canvas`:
  - **Edges:** a cubic curve between node sides. A two-layer stroke shows time (outer) and mass (inner).
    - Gates are solid green-family lines. Bridges are dashed.
    - Inferred links get a subtle dotted outer stroke.
    - A linked signature shows its id (`ABC`) as a small label at that end of the link (FR-09).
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
- **Hit-testing (D-28).** A linear scan over nodes, and a point-to-curve distance check of 24 dp or less for links. Every
  target is at least 48 dp after zoom compensation (NFR-07): small nodes grow their hit box, not their drawing.
- **Text (D-28).** Labels are drawn in screen space at three quantised sizes, one per level-of-detail band, with a cached
  `TextLayoutResult` per (node, size).
- **Reduced motion and contrast at M2 (D-28).** The screen reads the "remove animations" setting from the start, so any
  M2 transition is instant under it. The contrast unit test runs over the standard theme.
- **Top bar.**
  - Chain name ("Chain"), Mapping on/off (S07), a search field (jump to a system), and the theme toggle (standard or
    accessible, S10).
  - Add system opens a picker over `chain.search` (k-space and J-space names, FR-03).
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
- `fly/chain/ChainFeature.kt`, `ChainScreen.kt`, `ChainCanvas.kt`, `ChainHitTest.kt`, `ChainStyle.kt`, `ChainList.kt`,
  `AddSystemPicker.kt`
- `android/benchmark/` (new `:benchmark` macrobenchmark module, T-S08-00; G-06)
- `nav/Registry.kt`
- tests and Paparazzi goldens under `src/test/.../fly/chain/`

## Tests
- `ChainHitTest: node, edge and empty hits at 0.35×, 1×, 2×`
- `ChainStyle maps every MC-03 state to a stroke` (standard and accessible). In the standard theme, decaying uses a
  tone halfway between normal and EOL.
- Goldens:
  - empty
  - a 12-system chain (every state)
  - LOD at 0.5×
  - accessible theme
  - offline banner
  - list view
- `contrast ≥ 4.5:1 over the standard theme`
- `reduced motion: transitions are instant`
- `linked sig label drawn at the link end` (golden)
- Macrobenchmark during a fling: p95 ≤ 18 ms at 150/300 and ≤ 25 ms at 300/600 (NFR-03, D-30)

## Acceptance
Goldens are recorded and reviewed. The benchmark passes on the reference phone. TalkBack reads every node.
