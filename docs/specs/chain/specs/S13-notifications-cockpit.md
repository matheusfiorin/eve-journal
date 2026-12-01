# S13: notifications and the Cockpit chain card (M4)

**Covers:** FR-19 (client), FR-22, OPT-09. **Decisions:** D-04. **Depends on:** S04 (push payloads), S06, S08.

## Design
- **Push handling.** `core/push/Push.kt` maps the new payload kinds to notifications on a new `chain` channel:
  - `chain.link`: "Decxus added a connection from J123456". The pilot names come from the room, as today.
  - `chain.rally`
  - `chain.critical`: "J123456 → C3 connection is critical"
  Taps deep-link to `echelon://chain?system=<id>`. Each kind honours its setting (S09 settings).
- **Cockpit card.** `fly/cockpit/ChainCard.kt` shows when the current system is on the chain or in J-space:
  - class, effect and statics chips
  - connections out with time, mass and size icons
  - an "Open chain" button
  It reads `ChainRepository`. If the chain flag is off, it shows statics only.
- **OPT-09.** The PiP and the widget get a one-line "3 out · 1 EOL" summary. Done only if time allows.

## Files
- `core/push/Push.kt`
- `fly/cockpit/ChainCard.kt`, `CockpitScreen` wiring
- `AndroidManifest.xml` (deep link)
- widget and PiP files for OPT-09

## Tests
- `Push maps chain kinds; disabled kind posts nothing`
- `deep link opens chain at system`
- goldens: Cockpit card (J-space with links, k-space off-chain hidden)
