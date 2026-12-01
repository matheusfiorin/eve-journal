# S13: notifications and the Cockpit chain card (M4)

**Covers:** FR-19 (client), FR-22, NFR-02 (data-only pushes), OPT-09. **Decisions:** D-21, D-25, D-29. **Depends on:** S04 (push payloads), S06, S08.

## Design
- **Push handling.** Payloads are data-only `{kind, ids}` (D-25). `core/push/Push.kt` writes the text from the local chain
  state onto a new `chain` channel, falling back to a generic line:
  - `chain.link`: "Decxus added a connection at home", or "3 new connections at home" when coalesced
  - `chain.critical`: "J123456 → C3: about to collapse (under 1 h)"
  - Rally pings arrive through the existing ping push and are shown by `wing/WingNotifier.kt`.
- **Deep link (G-14).**
  - Taps open `echelon://chain?system=<id>`.
  - This needs a new `<intent-filter>` (host `chain`) in `AndroidManifest.xml`, routing in `MainActivity.kt` (today it
    handles only `auth/callback`), and a new `PushText.open` value ("Fly/chain").
  - Each kind honours its setting (S09 settings).
- **Cockpit card.** `fly/cockpit/ChainCard.kt` shows when the current system is on the chain or in J-space:
  - class, effect and statics chips
  - connections out with time, mass and size icons
  - an "Open chain" button
  It reads `ChainRepository`. If the chain flag is off, it shows statics only.
- **OPT-09.** The PiP and the widget get a one-line "3 out · 1 EOL" summary. Done only if time allows.

## Files
- `core/push/Push.kt`
- `fly/cockpit/ChainCard.kt`, `CockpitScreen` wiring
- `AndroidManifest.xml` and `MainActivity.kt` (deep link)
- widget and PiP files for OPT-09

## Tests
- `Push renders text locally from data-only payloads; disabled kind posts nothing; missing state gives a generic line`
- `deep link opens chain at system`
- goldens: Cockpit card (J-space with links, k-space off-chain hidden)
