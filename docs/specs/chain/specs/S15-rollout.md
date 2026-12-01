# S15: rollout, docs, review checklists and release (M5, with checkpoints in every milestone)

**Covers:** NFR-02 (review), NFR-07 (review), NFR-11, NFR-12, NFR-14 (review), NFR-15. **Decisions:** D-01, D-17, D-28, D-30.

## Rollout
| Step | When | What |
|---|---|---|
| R1 | M1 merged | Deploy the Worker with protocol 3. Older APKs keep working (NFR-01). Watch Workers Logs reject counts for 48 h. |
| R2 | M2 merged | Turn the `chain` flag on by default and ship APK `v0.3.0` (manual Android workflow run with a version, which publishes a release). |
| R3 | M3 merged | Mapping is available, default off (Q-04). Release `v0.4.0`. |
| R4 | M4/M5 merged | Release `v0.5.0`. Update docs. |
Rollback: the flag off hides the UI. The room ignores chain ops if `CHAIN_DISABLED` is set (a Worker variable, checked in
`chain.op`).

## Docs
- `android/README.md` and `android/ARCHITECTURE.md`: the chain package and the bridge calls.
- `worker/README.md`: the protocol 3 table.
- `docs/ANDROID_PLAN.md`: status.
- `RESUME.md`: done and not done.
- About screen: "Chain mapping rules adapted from Wanderer (MIT)".

## Review checklists (each PR that touches the area ticks them)
- **Privacy** (NFR-02):
  - no system, pilot or chain data in logs, analytics, public routes or third-party calls beyond system ids
  - the opt-ins are respected
- **Accessibility** (NFR-07):
  - targets of at least 48 dp
  - TalkBack walk-through recorded
  - contrast test passes
  - reduced motion checked
- **Motion** (NFR-14):
  - tokens used, interruptible, no input blocked
  - p95 frame time recorded
- **Branding** (NFR-11):
  - no Wanderer name, logo, palette file or copy in the UI; the MIT credit is present
- **Cost** (NFR-12):
  - room storage after the soak test recorded
  - no new paid bindings
- **Build** (NFR-15):
  - `pages.yml` copy line, `modulepreload`, android bundle rebuilt, goldens re-recorded only for intended changes

## Tests
- `tests/package.test.js` walks only modules reachable from index.html (G-16), so it gets a new assertion: every lazy
  root module (`chain.js`, `sigs.js`) is on the `pages.yml` copy line.
- `android-bundle.test.js` checks the Android bundle is up to date.
- **Branding (D-30):** `tests/branding.test.js` greps `android/app/src/main/res` and the UI string sources for
  "Wanderer"; only the About credit may match. It also checks that `chain.js` and `sigs.js` start with the MIT header.
