# Vendored data

## wh-statics.json

Each J-space system's static wormholes: `{"source", "licence", "commit", "systems": {"<systemId>": ["H121", "C140"]}}`.
The SDE has wormhole types but not which ones a system spawns, so this table comes from the Wanderer Community
Edition data files (MIT), per decisions D-05 and D-32 (Q-01).

The file is a placeholder with an empty `systems` map until task T-S01-01 fills it: copy the table from a pinned commit of
`wanderer-industries/community-edition`, record that commit hash in `commit`, and check the licence file in that commit
before merge. Until then `jspace()` runs with no statics.

`jspace()` rejects any static whose type name is not a wormhole type in the SDE, so a stale or misspelt entry fails the
pipeline run instead of shipping.
