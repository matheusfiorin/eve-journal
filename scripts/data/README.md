# Vendored data

## wh-statics.json

The static wormholes of each J-space system, plus the shattered constellations:
`{"source", "licence", "commit", "systems": {"<systemId>": ["H121", "C140"]}, "shatteredConstellations": [id, …]}`.
The SDE has wormhole types, but not which ones a system spawns, so this table is vendored (decisions D-05, D-32 / Q-01).

- **Source:** `wanderer-industries/wanderer`, `priv/repo/data/wormholeSystems.json` and `shatteredConstellations.json`,
  commit `9e36a42a880fe197e9af57a51945b5b97e56cb8b` (1 Dec 2026).
- **Licence:** MIT, Copyright (c) 2024 Wanderer Industries. The licence file at that commit was checked (T-S01-01).
- **Contents:** 2,604 J-space systems, 43 distinct static types, and 8 shattered constellations.

To refresh it, copy the same files from a newer commit and update `commit`. `jspace()` rejects any static whose type
is not an SDE wormhole type, so a stale or misspelt entry fails the pipeline run instead of shipping.

## Wormhole type attributes: the SDE is authoritative

Lifetimes and masses come from the SDE dogma attributes (`wormholeMaxStableTime`, `wormholeMaxStableMass`,
`wormholeMaxJumpMass`, `wormholeMassRegeneration`, `wormholeTargetSystemClass`), never from Wanderer.

A check on 1 Dec 2026 compared the JSONL SDE with Wanderer's `wormholes.json` at the same commit:
- 100 types were compared, and 25 differ.
- Wanderer's file looks older than CCP's current values (recent lifetime and jump-mass changes).
- The SDE wins (D-33).

| Type | SDE (lifetime / total / jump) | Wanderer |
|---|---|---|
| A009 | 4.5 h / 3 Gt / 5 Mt | 4.5 h / 0.5 Gt / 5 Mt |
| B041 | 48 h / 3 Gt / 1000 Mt | 48 h / 3 Gt / 375 Mt |
| B520 | 48 h / 3 Gt / 1000 Mt | 48 h / 3 Gt / 375 Mt |
| C008 | 4.5 h / 3 Gt / 5 Mt | 4.5 h / 1 Gt / 5 Mt |
| C140 | 24 h / 3.3 Gt / 2000 Mt | 24 h / 3.3 Gt / 1350 Mt |
| C248 | 16 h / 3.3 Gt / 2000 Mt | 24 h / 3.3 Gt / 1350 Mt |
| C391 | 48 h / 3.3 Gt / 2000 Mt | 48 h / 3.3 Gt / 1000 Mt |
| C729 | 12 h / 1 Gt / 410 Mt | 12 h / 1 Gt / 1000 Mt |
| E004 | 4.5 h / 3 Gt / 5 Mt | 4.5 h / 1 Gt / 5 Mt |
| E587 | 16 h / 3 Gt / 1000 Mt | 48 h / 3 Gt / 1000 Mt |
| G008 | 4.5 h / 3 Gt / 5 Mt | 4.5 h / 1 Gt / 5 Mt |
| I078 | 12 h / 0.75 Gt / 62 Mt | 4.5 h / 0.1 Gt / 62 Mt |
| J492 | 24 h / 1 Gt / 62 Mt | 24 h / 0.1 Gt / 62 Mt |
| K162 | 0 h / 0 Gt / 0 Mt | null h / 0 Gt / 0 Mt |
| K329 | 16 h / 3 Gt / 375 Mt | 24 h / 3 Gt / 375 Mt |
| L005 | 4.5 h / 3 Gt / 5 Mt | 4.5 h / 1 Gt / 5 Mt |
| L687 | 12 h / 0.75 Gt / 62 Mt | 4.5 h / 0.1 Gt / 62 Mt |
| M001 | 4.5 h / 3 Gt / 5 Mt | 4.5 h / 1 Gt / 5 Mt |
| M164 | 16 h / 2 Gt / 1000 Mt | 16 h / 2 Gt / 375 Mt |
| O546 | 12 h / 0.75 Gt / 62 Mt | 4.5 h / 0.1 Gt / 62 Mt |
| Q003 | 4.5 h / 3 Gt / 5 Mt | 4.5 h / 1 Gt / 5 Mt |
| S199 | 16 h / 3.3 Gt / 2000 Mt | 24 h / 3.3 Gt / 2000 Mt |
| V898 | 16 h / 2 Gt / 1000 Mt | 16 h / 2 Gt / 375 Mt |
| X450 | 12 h / 1 Gt / 375 Mt | 12 h / 1 Gt / 62 Mt |
| Z006 | 4.5 h / 3 Gt / 5 Mt | 4.5 h / 1 Gt / 5 Mt |

Other facts confirmed against the SDE in the same check:
- The class field is `wormholeClassID` on systems, constellations and regions (Q-05).
- Effects come from `mapSecondarySuns.effectBeaconTypeID`.
- SDE type names carry a "Wormhole " prefix, which is stripped.
- Zarzakh (30100000) has stargates, for example to Turnur.
- Thera's class is 12, through its constellation or region.
- The jspace doc is about 26 KB gzipped.
