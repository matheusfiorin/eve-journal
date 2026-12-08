# Android E2E and demo videos in CI (spec, plan, tasks)

Status: **spec approved by the owner (Dec 2026); implementation in progress.** Delivery: one final PR from `feat/android-e2e-ci`.

## Spec

### Problem
The Android workflow (`.github/workflows/android.yml`) builds the APKs, runs the JVM unit tests and verifies the
Paparazzi goldens. Nothing runs the app on a device, so navigation, the sign-in callback, real Compose layout on a
phone, network handling and process restarts are never exercised before a merge. Agents working on the app cannot
build it on their own machine (1 vCPU, 2 GB), so CI is the only place the app runs, and the owner has no way to see
a new feature without installing the APK.

### Users
- The owner, reviewing a PR from the phone: wants to watch the feature working.
- Agents implementing Android cards: need a device-level check that fails when a flow breaks.

### User stories
- **P1 — E2E on every Android PR.** When a PR touches the app, CI installs it on an emulator and runs scripted user
  flows against a fake backend. A broken flow fails the check, with enough evidence (screenshot, logcat, the flow's
  output) to debug without a device.
- **P2 — Demo video of a new feature.** A flow marked as a demo is recorded; the MP4 is kept with the run so it can be
  watched (and forwarded to the owner) without installing anything.
- **P3 — Visible PR report.** The PR gets one comment, updated in place, listing the flows that ran, their result,
  the demo videos, and the Paparazzi snapshots that changed.

### Functional requirements (EARS)
- **FR-001** When a pull request or a push to main changes the paths the Android workflow already watches, the workflow
  shall run every E2E flow under `android/e2e/flows/` on an Android emulator.
- **FR-002** The E2E job shall test an APK built from the same commit, from a dedicated build type whose only
  differences from debug are the API base URL (the local fake backend), cleartext allowed to that host only, the
  sign-in callback scheme and its own application id suffix.
- **FR-003** The E2E build shall never reach the production Worker, EVE SSO or ESI. If the app requests a path the
  fake backend does not know, the fake backend shall answer 599 and log the path, and the job shall fail.
- **FR-004** The fake backend shall serve only synthetic data: no pilot location, wallet, asset, contact or token from
  the real pilots may appear in fixtures, logs, screenshots or videos. The pilots' public ids and names may be used
  (they are already in the repo).
- **FR-005** The sign-in flow shall be tested through the app's real path: Connect → `/auth/start` (fake) →
  `echelon-e2e://auth/callback?code=…` → `POST /api/mobile/redeem` (fake) → the pilot shows as connected.
- **FR-006** If a flow fails, then the job shall upload, for that flow: the last screenshot, the Maestro output,
  the recording up to the failure, and the app's logcat.
- **FR-007** Where a flow carries the `demo` tag, the job shall record the screen for that flow and upload the MP4 as
  an artifact named `demo-<flow>`, kept 14 days.
- **FR-008** If an E2E flow fails, then the job shall retry that flow once; a flow that passes only on retry shall be
  reported as flaky in the job summary, not silently as passed.
- **FR-009** When the E2E job finishes on a pull request, the workflow shall create or update a single PR comment
  (found by a hidden marker) with each flow's result, links to the demo artifacts and the list of changed Paparazzi
  snapshots.
- **FR-010** The E2E job shall run in parallel with the existing build job and not slow it down. It shall finish in
  under 25 minutes with a warm cache.
- **FR-011** The existing checks (bundle check, assembleDebug/Release, unit tests, verifyPaparazzi) shall keep running
  unchanged.

### Acceptance criteria
- A PR with these changes shows a green `Android / e2e` check, with at least: shell navigation across Plan, Fly and
  Corp; sign-in for one pilot (FR-005); one demo flow producing a playable MP4.
- Breaking a flow on purpose (e.g. renaming a tab label in a throwaway commit) turns the check red and uploads the
  FR-006 evidence. That commit is not merged.
- Grepping the fixtures and the artifacts for the production API host finds nothing.

### Out of scope
- Physical devices, Firebase Test Lab, multiple API levels or a device matrix (later, if needed).
- Background push (FCM) and the Wing live channel beyond what the fake backend can stub with plain HTTP.
- Performance or benchmark runs; baseline-profile generation.
- Publishing videos anywhere public (GitHub Pages, releases). They stay as run artifacts.
- Web Playwright videos (`pages.yml`): a separate, smaller card if wanted.

### Clarifications (resolved)
- Tool: Maestro (YAML flows, built-in recording), chosen by the owner over Compose UI tests.
- Videos only for flows tagged `demo`, not for every flow.

## Plan

### Technical context
- CI: GitHub-hosted `ubuntu-latest` (KVM available, free for this public repo).
- Emulator: `reactivecircus/android-emulator-runner`, API 35, `google_apis` x86_64, AVD snapshot cached by
  `actions/cache` (key: API level + target + runner image).
- Flows: Maestro CLI, pinned version, installed in the job; flows in `android/e2e/flows/*.yaml`, shared sub-flows in
  `android/e2e/flows/common/`.
- Fake backend: a small Node server (`android/e2e/server.mjs`, no new dependencies) on `0.0.0.0:8787`, reached from
  the emulator at `http://10.0.2.2:8787`. Fixtures in `android/e2e/fixtures/*.json`, derived where possible from the
  web's mocked backend (`e2e/fixtures.js`, `e2e/data/`) so both clients see the same synthetic world.

### Files
- `android/app/build.gradle.kts`: new build type `e2e` (`initWith(debug)`, `applicationIdSuffix = ".e2e"`,
  `API_BASE = "http://10.0.2.2:8787"`, `authScheme = "echelon-e2e"`, `matchingFallbacks += "debug"`).
- `android/app/src/e2e/res/xml/network_security_config.xml` + manifest overlay: cleartext only for `10.0.2.2`.
- `android/e2e/server.mjs`, `android/e2e/fixtures/`, `android/e2e/flows/`, `android/e2e/README.md` (how to add a flow,
  how to tag a demo, how to run it on a local emulator).
- `.github/workflows/android.yml`: new `e2e` job (builds `:app:assembleE2e` itself to stay parallel), then a report
  step for FR-009 with `pull-requests: write` scoped to that job only.
- A runner script (`android/e2e/run.sh` or `.mjs`): run flows one by one, retry once (FR-008), record demos (FR-007),
  write `$GITHUB_STEP_SUMMARY`.
- `tests/`: a Node test that loads every fixture and fails on the production host or on fields that look like real
  private data (FR-004), plus a test that `server.mjs` answers 599 to unknown paths (FR-003).

### Contracts
- Fake endpoints (first cut, from `EchelonApi.kt` and `AuthManager.kt`): `GET /auth/start` → 302 to
  `echelon-e2e://auth/callback?code=e2e-<pilot>&pilot=<id>`; `POST /api/mobile/redeem` → `{pilot, session, expires}`
  (43-char token, expiry within 31 days); `GET /api/session`, `/api/sync`, `/api/public/pilots`, `/api/market?v=2`,
  `/api/market/universe`, `/api/wing`, `/api/live`, `GET/POST /api/journal`; `POST /api/session/revoke`,
  `/api/disconnect`, `/api/forget` → 204. Everything else → 599 (FR-003).
- PR comment marker: `<!-- echelon-android-e2e -->`.

### Risks
- **Custom Tab on the emulator.** `google_apis` images may not ship a browser able to follow the 302 to the custom
  scheme. Spike first (T001). Fallback: `google_apis_playstore` (has Chrome), or let the flow tap Connect (which
  stores the PKCE verifier) and then fire the callback with Maestro `openLink`; the redeem path stays real.
- **Flakiness.** Emulator boot and animations. Mitigation: snapshot cache, animations disabled via adb, Maestro waits
  on elements instead of sleeps, one retry reported as flaky (FR-008). No test is loosened to pass.
- **Run time / cost.** ~10–15 min extra per Android PR, in parallel. Free on public repos.
- **Artifacts are visible** to signed-in GitHub users on a public repo. Acceptable only because of FR-004; the
  fixture test enforces it.

### Constitution check (`docs/briefs/agent-rules.md`, `RESUME.md`)
- Tests are added, none weakened; flaky retries are reported, not hidden.
- Pilots' private data: synthetic only, enforced by a test (FR-004); no production calls (FR-003).
- One branch / PR for this functionality; feature status kept in this brief.
- No new top-level browser modules; `pages.yml` copy line and `modulepreload` are untouched.

## Tasks
Each task ends with the CI run on its branch green (local Android builds are not possible on the agent machine).
- **T001 Spike: emulator + Custom Tab + custom scheme.** Throwaway branch: boot the emulator in CI, install the debug
  APK, check whether a 302 to a custom scheme from a Custom Tab reaches the app. Decide the image and the FR-005
  approach. Output: a note in this brief.
- **T002 Fixture privacy test + fake backend** (`android/e2e/server.mjs`, fixtures, Node tests for FR-003/FR-004).
  Tests first. Verify: `npm run check`, `npm test`.
- **T003 `e2e` build type** (build.gradle.kts, network security config, scheme). Depends on T001. Verify: CI builds
  `assembleE2e`; a unit test asserts the e2e `API_BASE` points at `10.0.2.2`.
- **T004 First flows**: shell navigation; sign-in (FR-005); one `demo` flow. Depends on T002 and T003. Verify: flows
  pass in CI.
- **T005 E2E job in android.yml**: emulator, cache, server, flows, retry, recording, artifacts (FR-001, 006, 007, 008,
  010, 011). Depends on T004. Verify: green run; a deliberate break turns it red with evidence (then dropped).
- **T006 PR report comment** (FR-009). Depends on T005. Verify: comment created on the PR, then updated (not
  duplicated) by a second push.
- **T007 Docs**: `android/e2e/README.md`, `android/README.md` section, status in this brief. Depends on T006.
