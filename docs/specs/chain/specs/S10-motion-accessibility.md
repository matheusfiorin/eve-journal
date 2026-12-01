# S10: motion, haptics and the accessible theme (M4)

**Covers:** NFR-07 (accessible theme), NFR-14, FR-12 (jump animation). **Decisions:** D-17, D-28, D-30. Reduced motion,
contrast, semantics and targets already ship in S08 (M2). This spec adds the motion polish and the accessible palette. **Depends on:** S08, S09.

## Scope
The UX polish pass over the chain screens, using Echelon's existing motion system (`ui/motion`: Entrance, Presence,
Reveal, Haptics and others).

## Design
| Moment | Motion | Haptic | Reduced-motion behaviour |
|---|---|---|---|
| A system appears (local or remote) | Scale 0.85 → 1 with a fade, 180 ms, `Motion` standard easing; the camera nudges if it is off-screen | none for remote; `Haptics.confirm` for own add | Instant |
| A connection is created | Path draws in from source to target, 240 ms | `Haptics.tick` | Instant |
| A pilot jumps | The badge travels along the edge, 320 ms, then lands with a small bounce | `Haptics.tick` for own jump | Badge jumps to the end |
| A link turns EOL or critical | The outer stroke "breathes" (alpha 0.6 → 1, 2.4 s loop, EOL); critical breathes faster (1.2 s); paused when off-screen | none | Static stroke with an icon |
| Collapse or removal | Fade and shrink, 200 ms | none | Instant |
| Paste applied | Rows slide in by group; changed rows glow for 1 s (like Wanderer's highlight, our accent colour) | `Haptics.confirm` | Glow without movement |
| Undo countdown | A ring shrinks on the removed rows | none | A number countdown |
| Rally ping on a system | 3 ripples from the node, then a steady badge | `Haptics.heavy` on receive | Badge only |
| Tidy | Systems animate to new positions, 300 ms, staggered by depth | none | Instant |

- **Accessible theme** (D-17):
  - Okabe-Ito colours.
  - Each time state is a dash pattern: decaying `20,6`, EOL `12,5`, critical `2,5`. Fresh is solid.
  - Each mass state is an inner dash: half `14,4`, verge `3,3`.
  - Strokes are thicker (+1 dp).
  - Status shows an icon and a tint.
  - Every state also shows an icon on the edge midpoint when zoom is at least 1×.
- **Remove animations.** Read the system setting (`Settings.Global.ANIMATOR_DURATION_SCALE == 0`) through the existing
  motion helper, so every row above takes its reduced form.
- **Performance.** Breathing and badge travel are driven by one `withFrameNanos` clock per screen, never per node, and
  pause when the screen is not resumed.

## Files
- `fly/chain/ChainMotion.kt`
- `ChainStyle.kt`, `ChainCanvas.kt`
- `ui/motion/*` (only if a token is missing; add it, and don't duplicate)

## Tests
- Goldens:
  - accessible theme with every state
  - reduced-motion frames
  - EOL and critical frames at t0 and t½
- `ChainMotion clock pauses when not resumed`
- `p95 ≤ 18 ms with 20 breathing links` (macrobenchmark, T-S10-05)
- Contrast check over the theme pairs is 4.5:1 or better (a unit test over the colour table)

## Acceptance
- Motion review checklist in S15 signed off.
- p95 ≤ 18 ms with 20 breathing links (macrobenchmark, D-30).
