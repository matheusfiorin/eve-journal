# S11: kill activity on the chain (M4)

**Covers:** FR-15, NFR-02, OPT-07. **Decisions:** D-18. **Depends on:** S08, S09; Q-03.

## Design
- **Heat.**
  - `worker/activity.js` `lastHour()` already keeps `[ship+pod kills, npc kills, jumps]` per system for systems that
    `keep()` accepts. It is extended to accept J-space ids.
  - The market meta exposes `chainHeat: {id: kills}` for the last hour.
  - The app reads it with the meta it already loads, at the same 1 h cadence.
  - Buckets: 0, 1–5, 6–30, over 30.
- **List.**
  - The system sheet's Kills tab calls `https://zkillboard.com/api/kills/systemID/{id}/pastSeconds/3600/` from the
    device, cached 5 minutes per system, like `plan/haul/HaulRoute.kt`.
  - It then reads killmail details from ESI `killmails/{id}/{hash}/` (public, no scope) for up to 10 entries.
  - Each row shows ship, victim corp ticker, value, age and a zKillboard link.
  - It sends no pilot ids.
- **Discord** (OPT-07). If `DISCORD_WEBHOOK_URL` is set and the pilot opted in, the hourly cron posts "Kills in your
  chain" with the system names. The chain systems come from the room through an internal binding call. Only system ids
  leave the room, never pilot data.

## Files
- `worker/activity.js`, `worker/index.js` (meta)
- `worker/alerts.js` (OPT-07)
- `fly/chain/KillsTab.kt`
- `ChainCanvas.kt` (heat ring)

## Tests
- `lastHour keeps J-space when asked`
- `chainHeat in meta`
- `KillsTab caches per system for 5 min`
- golden: heat rings and the kills tab
- `OPT-07 posts only system names`

## Acceptance
If Q-03 shows ESI omits J-space, heat for J-space falls back to the zKillboard count fetched with the list. The fallback
covers chain systems only, with at most one fetch per system per 5 minutes while the map is open. The plan records the
choice in a new D-entry.
