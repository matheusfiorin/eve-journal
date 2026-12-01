# S14: optional features (M5)

**Covers:** OPT-01, OPT-03, OPT-04, OPT-05. **Decisions:** D-06, D-12, D-28. OPT-02, OPT-06 and OPT-08 are Won't for
this plan (D-28). Their rows are kept below, struck through, for a later plan.
**Depends on:** M2 done. Each item stands alone and can be dropped without affecting the rest.

| Item | Design | Files | Test |
|---|---|---|---|
| OPT-01 Export/import | `chain.toWanderer` and `fromWanderer`. Import maps statuses we lack to `none` and drops `custom_info` (CX-36). Shape: `{systems:[{solar_system_id, position_x, position_y, status, tag, labels, temporary_name, description, locked}], connections:[{solar_system_source, solar_system_target, type, mass_status, time_status, ship_size_type, wormhole_type, locked}], signatures:[…]}`, using Wanderer's integer enums (D-06), with the time-stage mapping in D-31. Import has merge (ops) and replace (`chain.clear` and then ops), with a confirmation. Android uses the share sheet and the file picker (SAF). | `chain.js`, `fly/chain/ChainExport.kt` | `round trip preserves every Echelon field; enum map both ways; lossy import maps unknown status to none` |
| ~~OPT-02 Copy and paste of an area~~ (Won't) | Multi-select (long-press then drag a lasso) and Copy, which puts base64 JSON `{systems, connections}` on the clipboard. Paste on empty space re-centres the copied systems on the touch point and sends a batch of ops. | `chain.js` (`extract`, `place`), `ChainCanvas.kt` | `extract/place keeps relative positions` |
| OPT-03 Web view | A read-only chain layer in the Map tab: `ui/chainview.js` draws with Canvas 2D from `GET /api/wing/chain`, reusing `chain.js` styles. It is lazy and not in the boot graph. | `ui/chainview.js`, `mapview.js` hook, `pages.yml` | e2e: chain shows with the fixture |
| OPT-04 Jump planner | A "Plan capital jump" link builds `https://evemaps.dotlan.net/jump/{ship},{skills}/{route}` from the system and the chosen ship. | `route.js` (`dotlanJump`) | unit |
| OPT-05 Remaining mass | `chain.massLeft(link, types, now)` gives total minus passed, plus regen × elapsed, clamped. It is always labelled "estimate". "Can I go?" compares it with the ship's mass from `shipMass` (hull mass; module mass is not modelled). | `chain.js`, `LinkSheet.kt` | unit |
| ~~OPT-06 Audit log~~ (Won't) | `chain_log` table (who, op, at), kept 30 days, shown as an "Activity" list in the overflow. It reuses the `chain_ops` row data. | `wingroom.js`, `ChainActivity.kt` | worker test |
| ~~OPT-08 Comments~~ (Won't) | `comment.add` and `comment.del` ops, up to 30 per system and 500 characters each, in a thread under notes. | `chain.js`, `SystemSheet.kt` | unit |
