# S11: kill activity on the chain (M4)

**Covers:** FR-15, NFR-02, OPT-07. **Decisions:** D-18, D-25. **Depends on:** S08, S09; Q-03.

## Design
- **Heat.**
  - `worker/activity.js` `lastHour()` already keeps `[ship+pod kills, npc kills, jumps]` per system for systems that
    `keep()` accepts. `keep` comes from `empire(env)` in `worker/index.js`, which selects region-1 systems with sec > 0
    (G-13). A new `chainKeep` accepts J-space ids and null-sec as well, and is used for `chainHeat` only. The existing
    activity data is unchanged.
  - The market meta exposes `chainHeat: {id: kills}` for the last hour.
  - The app reads it with the meta it already loads, at the same 1 h cadence.
  - Buckets: 0, 1–5, 6–30, over 30.
- **List.**
  - The system sheet's Kills tab calls the Worker's `GET /api/kills?system=<id>` (authenticated, D-25).
    - The Worker asks zKillboard (`/api/kills/systemID/{id}/pastSeconds/3600/`), then ESI `killmails/{id}/{hash}/`
      (public) for up to 10 entries.
    - It caches the result 5 minutes per system and sends no pilot data.
  - The device never contacts zKillboard.
  - Each row shows ship, victim corp ticker, value, age and a zKillboard link.
- **Discord** (OPT-07). If `DISCORD_WEBHOOK_URL` is set and the pilot opted in, the hourly cron posts "Kills in your
  chain" with the system names. The chain systems come from the room through an internal binding call. Only system ids
  leave the room, never pilot data.

## Files
- `worker/activity.js`, `worker/index.js` (meta, `chainKeep`, `/api/kills`)
- `worker/alerts.js` (OPT-07)
- `fly/chain/KillsTab.kt`
- `ChainCanvas.kt` (heat ring)

## Tests
- `lastHour keeps J-space when asked`
- `chainHeat in meta`
- `/api/kills caches per system for 5 min and returns ≤ 10`
- `KillsTab shows the Worker result`
- golden: heat rings and the kills tab
- `OPT-07 posts only system names`

## Acceptance
If Q-03 shows ESI omits J-space, heat for J-space falls back to the Worker's zKillboard count. The fallback covers chain
systems only, with at most one fetch per system per 5 minutes while the map is open. The plan records the
choice in a new D-entry.
