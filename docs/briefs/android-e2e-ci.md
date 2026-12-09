# Android E2E and demo videos in CI (spec, plan, tasks)

Status: **spec approved by the owner (Dec 2026); T001–T007 done; the owner's review of PR #28 addressed (5 items, see
"Delivery status"); delivered by PR #28 from `feat/android-e2e-ci` (merge authorized by the owner).**
Rev. 2 (forge review, after approval): FRs made testable; FR-012 added because the app calls ESI, the image server,
EVE-Scout and zKillboard directly, which the approved FR-003 already forbids. No other scope change.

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
  shall run every E2E flow under `android/e2e/flows/` (not `common/`) on an Android emulator.
- **FR-002** The E2E job shall test an APK built from the same commit, from a dedicated build type whose only
  differences from debug are the network base URLs (the local fake backend, FR-012), cleartext allowed to `10.0.2.2`
  only, the sign-in callback scheme `echelon-e2e` and its own application id suffix `.e2e`.
- **FR-003** The E2E build shall never reach the production Worker, EVE SSO or ESI. If the app requests a path the
  fake backend does not know, the fake backend shall answer 599 and append `METHOD path` to
  `android/e2e/out/unknown-paths.log`. If that log is not empty when the flows end, then the job shall fail, even when
  every flow passed (the app may swallow the error).
- **FR-004** The fake backend shall serve only synthetic data: no pilot location, wallet, asset, contact or token from
  the real pilots may appear in fixtures, logs, screenshots or videos. The pilots' public ids and names may be used
  (they are already in the repo). A Node test (`tests/android-e2e-fixtures.test.js`) shall fail when any fixture:
  (a) contains the production Worker host, `eveonline.com` or `evetech.net`;
  (b) has a `token`, `session`, `code`, `refresh` or `access` value that does not start with `e2e-`;
  (c) has a solar system id in J-space (31000000–31999999), or a location/station/structure id that is not in
  `android/e2e/fixtures/allowed-locations.json` (public high-sec NPC places only: Jita, Amarr, Tama, Jita IV-4, …);
  (d) has a character id that is neither one of the two pilots' public ids nor in the synthetic block ≥ 9000000000.
  After the flows, the job shall scan the text artifacts (Maestro output, logcat, server log) for the strings in (a)
  and fail if any is found.
- **FR-005** The sign-in flow shall be tested through the app's real path: Connect → `/auth/start` (fake) →
  `echelon-e2e://auth/callback?code=…` → `POST /api/mobile/redeem` (fake) → the pilot shows as connected. The fake
  `/auth/start` shall require `pilot`, `client=android` and a `challenge`; the fake redeem shall answer 400 unless the
  code is one it issued and the S256 of the sent verifier equals that challenge. The flow passes only if the server
  log shows `GET /auth/start` followed by a 200 `POST /api/mobile/redeem` for the same pilot, and the UI shows the
  pilot as connected. If T001 shows the Custom Tab cannot follow the 302 to the custom scheme, the callback may be
  fired with Maestro `openLink` (the Custom Tab still loads `/auth/start`; the PKCE redeem stays real); T001 records
  that decision in this brief and the owner is told in the T001 report.
- **FR-006** If a flow fails, then the job shall upload, for that flow: the last screenshot, the Maestro output,
  the recording up to the failure, the app's logcat and the server log, as artifact `e2e-failure-<flow>`, kept 7 days.
- **FR-007** Where a flow carries the `demo` tag, the job shall record the screen for that flow and upload the MP4 as
  an artifact named `demo-<flow>`, kept 14 days. A demo flow shall record at most 170 s (adb `screenrecord` stops at
  180 s); the runner shall fail a demo whose recording is cut. If a demo MP4 is larger than 30 MB, the job shall emit
  a warning annotation.
- **FR-008** If an E2E flow fails, then the job shall retry that flow exactly once. A flow that fails twice fails the
  job. A flow that passes only on retry shall be reported as **flaky** in the job summary, in the PR comment (FR-009)
  and as a `::warning` annotation naming the flow — never silently as passed; the check stays green. The first
  attempt's FR-006 evidence is uploaded for flaky flows too.
- **FR-009** When the E2E job finishes on a pull request from this repository, the workflow shall create or update a
  single PR comment (found by the hidden marker `<!-- echelon-android-e2e -->`) with each flow's result
  (passed / flaky / failed), links to the run's demo artifacts and the list of files changed under
  `android/app/src/test/snapshots/images/` in the PR (`git diff --name-only <base>...<head>`). A second run updates
  the same comment; it never adds another. On a push to main, or a PR from a fork, there is no comment; the same
  report goes to the job summary only.
- **FR-010** The E2E job shall run in parallel with the existing build job (no `needs: build`) and shall have
  `timeout-minutes: 30`. Target: under 25 minutes with a warm cache, measured on the T005 run and recorded here.
- **FR-011** The existing checks (bundle check, assembleDebug/Release, unit tests, verifyPaparazzi, release job)
  shall keep running unchanged.
- **FR-012** The E2E build shall send every request the app makes on its own (the Worker API, public ESI
  `esi.evetech.net`, the image server `images.evetech.net`, EVE-Scout `api.eve-scout.com`, zKillboard `zkillboard.com`)
  to the fake backend, under the prefixes `/`, `/_esi/`, `/_images/`, `/_evescout/`, `/_zkill/`. In the e2e build,
  the app's HTTP clients shall refuse any request to a host other than `10.0.2.2:8787` and log `E2E-BLOCKED <host>`;
  if that line appears in logcat, then the job shall fail. A Node test shall fail if a hard-coded `https://` URL that
  is used for a network call appears in `android/app/src/main/java` outside the configurable base URLs.

### Acceptance criteria
- A PR with these changes shows a green `Android / e2e` check, with at least: shell navigation across Plan, Fly and
  Corp; sign-in for one pilot (FR-005); one demo flow producing a playable MP4.
- Breaking a flow on purpose (e.g. renaming a tab label in a throwaway commit) turns the check red and uploads the
  FR-006 evidence. That commit is not merged.
- A deliberate request to an unknown path (throwaway commit) turns the check red through FR-003. Not merged.
- Grepping the fixtures and the artifacts for the production API host, `eveonline.com` and `evetech.net` finds
  nothing (automated by FR-004).
- `npm run check` and `npm test` pass locally, including the new fixture, server and host tests.

### Out of scope
- Physical devices, Firebase Test Lab, multiple API levels or a device matrix (later, if needed).
- Background push (FCM) and the Wing live channel beyond what the fake backend can stub with plain HTTP.
- Performance or benchmark runs; baseline-profile generation.
- Publishing videos anywhere public (GitHub Pages, releases). They stay as run artifacts.
- Web Playwright videos (`pages.yml`): a separate, smaller card if wanted.

### Clarifications (resolved)
- Tool: Maestro (YAML flows, built-in recording), chosen by the owner over Compose UI tests.
- Videos only for flows tagged `demo`, not for every flow.
- Owner approved the spec, pushes to `feat/android-e2e-ci` / `spike/*`, and a single final PR ("Aprovo tudo, apenas
  um PR final").
- Defaults taken in rev. 2 (owner may override): a flaky flow keeps the check green with a warning (FR-008); e2e runs
  on every Android PR, no label gate (FR-001); `openLink` is the accepted FR-005 fallback.

## Plan

### Technical context
- CI: GitHub-hosted `ubuntu-latest` (KVM available; the repo is public, so minutes are free).
- Emulator: `reactivecircus/android-emulator-runner`, API 35, `google_apis` x86_64, AVD snapshot cached by
  `actions/cache` (key: API level + target + runner image). Actions pinned by SHA like the rest of the workflow.
- Flows: Maestro CLI, pinned version, installed in the job; flows in `android/e2e/flows/*.yaml`, shared sub-flows in
  `android/e2e/flows/common/`.
- Fake backend: a small Node server (`android/e2e/server.mjs`, no new dependencies) on `127.0.0.1:8787` (loopback only;
  owner review of PR #28), reached from
  the emulator at `http://10.0.2.2:8787`. Fixtures in `android/e2e/fixtures/*.json`, derived where possible from the
  web's mocked backend (`e2e/fixtures.js`) so both clients see the same synthetic world.
- Hosts the app calls directly today (found in `android/app/src/main/java`): `EveNames.ESI`
  (`core/esi/EveNames.kt`), `Portrait.BASE` (`ui/components/Portrait.kt`), EVE-Scout (`plan/explore/ExploreRoute.kt`),
  zKillboard (`plan/haul/HaulRoute.kt`). Links opened in the browser (dotlan) are not requests and are not touched.

### Files
- `android/app/build.gradle.kts`: new build type `e2e` (`initWith(debug)`, `applicationIdSuffix = ".e2e"`,
  `API_BASE = "http://10.0.2.2:8787"`, plus `ESI_BASE`, `IMAGES_BASE`, `EVESCOUT_BASE`, `ZKILL_BASE` fields whose
  default/debug/release values are today's URLs, `authScheme = "echelon-e2e"`, `matchingFallbacks += "debug"`,
  `resValue shortcut_package`).
- The four call sites above read their base from `BuildConfig` instead of a constant (same values outside e2e).
- `android/app/src/e2e/`: network security config + manifest overlay (cleartext only for `10.0.2.2`), and an OkHttp
  interceptor that blocks other hosts (FR-012), installed only in the e2e source set. (As built, T003: the interceptor
  lives in `main` as `core.api.HostGuard` and is turned on only when `BuildConfig.E2E_HOST` is set, so unit tests
  cover it.)
- `android/e2e/server.mjs`, `android/e2e/fixtures/` (incl. `allowed-locations.json`), `android/e2e/flows/`,
  `android/e2e/README.md` (how to add a flow, how to tag a demo, how to run it on a local emulator).
- `.github/workflows/android.yml`: new `e2e` job (builds `:app:assembleE2e` itself to stay parallel), then a report
  step for FR-009 with `pull-requests: write` scoped to that job only.
- A runner script (`android/e2e/run.mjs`): run flows one by one, retry once (FR-008), record demos (FR-007), check
  `unknown-paths.log`, `E2E-BLOCKED` and the forbidden-host scan (FR-003/004/012), write `$GITHUB_STEP_SUMMARY` and a
  `report.json` for the comment step.
- `tests/`: `android-e2e-fixtures.test.js` (FR-004 rules a–d), `android-e2e-server.test.js` (599 + log for unknown
  paths, PKCE redeem, prefixes), `android-e2e-hosts.test.js` (FR-012 static check), runner/report unit tests.

### Contracts
- Fake endpoints (first cut, from `EchelonApi.kt` and `AuthManager.kt`): `GET /auth/start?pilot&client=android&challenge`
  → 302 to `echelon-e2e://auth/callback?code=e2e-<pilot>-<n>&pilot=<id>`; `POST /api/mobile/redeem {code, verifier}` →
  `{pilot, session, expires}` (`session` = `e2e-` + 39 chars, expiry within 31 days) or 400; `GET /api/session`,
  `/api/sync`, `/api/public/pilots`, `/api/market?v=2`, `/api/market/universe`, `/api/wing`, `/api/live`,
  `GET/POST /api/journal`; `POST /api/session/revoke`, `/api/disconnect`, `/api/forget` → 204; `/_esi/…`,
  `/_images/…` (placeholder PNG), `/_evescout/…`, `/_zkill/…` for the paths the flows use. Everything else → 599
  (FR-003).
- As built in T002 (`android/e2e/server.mjs`, `node android/e2e/server.mjs` → `127.0.0.1:8787` since the PR #28 review,
  `E2E_PORT`/`E2E_OUT`
  override): the routes above, plus what the app calls right after sign-in (T001): `GET /api/corp`,
  `GET /api/assets`, `POST /api/push/register` → `{registered:true}`, `GET /api/wing/socket` → 426 without a WebSocket
  upgrade, 401 without a session, and with one a minimal wing room (101; since the demo-polish fix, before it a 503),
  `GET /favicon.ico` → 404 (Chrome asks for it in the
  Custom Tab). Changes from the first cut: revoke, disconnect and forget answer 200 JSON like the Worker
  (`{revoked}`, `{disconnected, revoked}`, `{forgotten, revoked, goals}`), because the app decodes a JSON object
  from disconnect and forget and an empty 204 would fail; session routes answer 401 without a session the redeem
  issued, and revoke/disconnect/forget end it. `/api/market` sends an ETag and answers 304 to it. `/_esi/` serves
  `status`, `universe/names|ids` (POST), `universe/types|groups|categories|stargates|stations/{id}`,
  `corporations/{id}`, `characters/{id}` (+ `corporationhistory`), `markets/prices`, `markets/{region}/orders`
  (`X-Pages: 1`), `industry/systems`, `universe/system_kills|system_jumps`, `incursions` — a known route with an id
  the fixtures lack is a 404, any other path 599. `/_images/{characters|corporations|alliances|types}/{id}/{kind}` →
  a 1x1 PNG; `/_evescout/v2/public/signatures`; `/_zkill/api/regionID/{id}/pastSeconds/{n}/`. Logs in
  `android/e2e/out/` (git-ignored): `server.log` (`<iso> METHOD path status [pilot=<id>]`, no query strings, no
  tokens) and `unknown-paths.log` (`METHOD path`). Fixtures (`android/e2e/fixtures/*.json`, derived from
  `e2e/fixtures.js`) write times as `{now+30h}` (ISO), `{ms now-2h}` (epoch ms) or `{day now-48h}` (date), filled at
  serve time. EVE-Scout lists Turnur only (Thera is J-space, which FR-004 c bars from every fixture).
- PR comment marker: `<!-- echelon-android-e2e -->`.

### Risks
- **Emulator in CI.** Boot time, KVM availability and animation flakiness. Mitigation: AVD snapshot cache, animations
  disabled via adb, Maestro waits on elements instead of sleeps, one retry reported as flaky (FR-008). No test is
  loosened to pass. T001 proves boot + install before anything else is built.
- **Custom Tab + custom-scheme redirect.** `google_apis` images may not ship a browser able to follow the 302 to
  `echelon-e2e://`, or may show a chooser. Spike first (T001). Fallbacks: `google_apis_playstore` (has Chrome), or
  `openLink` for the callback (FR-005).
- **CI minutes and video size.** ~10–15 min extra per Android PR, in parallel (free on a public repo; 30-min cap).
  Videos: 170 s cap per demo, 30 MB warning, 14-day retention; failure evidence 7 days.
- **Direct third-party calls.** The app calls ESI, the image server, EVE-Scout and zKillboard without the Worker; a
  missed call site would leak to the internet. Mitigated by the e2e host-blocking interceptor and the static test
  (FR-012).
- **Artifacts are visible** to signed-in GitHub users on a public repo. Acceptable only because of FR-004; the
  fixture test and the artifact scan enforce it.

### Constitution check (`docs/briefs/agent-rules.md`, `RESUME.md`)
- Tests are added, none weakened; flaky retries are reported, not hidden (FR-008).
- Pilots' private data: synthetic only, enforced by a test and an artifact scan (FR-004); no production or
  third-party calls (FR-003, FR-012). No J-space location can reach a fixture.
- One branch / PR for this functionality; feature status kept in this brief.
- No new top-level browser modules; `pages.yml` copy line and `modulepreload` are untouched.

### Spike results (T001)
Throwaway branch `spike/android-e2e-emulator` (deleted after this note): a debug APK pointed at a Node fake server,
API 35 x86_64, `pixel_6`, android-emulator-runner v2.38.0, Maestro 2.13.0 (zip pinned, sha256 checked), a matrix over
`google_apis` and `google_apis_playstore`, three sign-in variants per run: (a) `/auth/start` answers 302 straight to
the custom scheme, (b) a page whose link 302s, (c) the page, then Maestro `openLink` for the callback. A variant passed
only if the server logged `GET /auth/start` then `POST /api/mobile/redeem 200` with a PKCE verifier matching the
challenge. Runs: [1](https://github.com/matheusfiorin/eve-journal/actions/runs/48074632775) (cold cache; the app
crashed at start, see T003 below),
[2](https://github.com/matheusfiorin/eve-journal/actions/runs/48076403235),
[3](https://github.com/matheusfiorin/eve-journal/actions/runs/48078479825),
[4](https://github.com/matheusfiorin/eve-journal/actions/runs/48078511537) (via `adb reverse`, localhost),
[5](https://github.com/matheusfiorin/eve-journal/actions/runs/48081844203),
[6](https://github.com/matheusfiorin/eve-journal/actions/runs/48081870323) (via `10.0.2.2`).
- **Custom Tab → custom scheme works on both images.** Both ship Chrome 124 as the Custom Tabs provider and default
  browser. The immediate 302 (variant a) reached `MainActivity` (`ActivityTaskManager: START … dat=echelon://auth/…`)
  and the app redeemed and opened the shell as Fiofka. All three variants passed in every image-run that kept its adb
  connection.
- **Chrome's first-run screen appears inside the Custom Tab** ("Welcome to Chrome"); the flow must tap
  "Use without an account" when it is visible. No other prompt was seen. (Superseded by the demo-polish fix: the runner
  switches it off with Chrome's command-line file, and the flow no longer taps through it.)
- **Use `10.0.2.2`, not `adb reverse`.** With `adb reverse` (and the API base on localhost), 2 of 6 image-runs lost the
  device (`adb: device offline` at Maestro `launchApp` with clear state, while the app kept reconnecting through the
  tunnel), which failed the remaining flows of that run. With `10.0.2.2` and no tunnel: 4 of 4 image-runs,
  12 of 12 flows, no `device offline`. Wait for `10.0.2.2:8787` to answer before the first flow (the wait took
  0–3 s after the APK install; one probe right after boot got "Network is unreachable").
- **Boot and cache.** Cold boot 32–36 s, plus 82–99 s to create the AVD snapshot on a cache miss. The AVD cache
  (`actions/cache`, key API + target + arch + `$ImageOS-$ImageVersion`) restored in every later run (16–50 s); boot
  from the snapshot took 10–13 s. The system image is still downloaded each run (`sdkmanager`, 27–30 s); caching it is
  optional. Emulator job, warm, 3 flows: about 5.0 min on `google_apis`, 5.1–6.4 min on `google_apis_playstore`;
  the debug APK build on its own took 94–137 s.
- **Maestro.** `startRecording` produced a playable MP4 (0.8 MB for about 50 s). Recording and screenshot paths must be
  relative: absolute paths are refused ("resolves outside this run's output folder"); files land in
  `--test-output-dir`.
- **The app reached the internet** (Fiofka's portrait came from `images.evetech.net`): the emulator has network
  access, so the FR-012 interceptor is needed, not optional.

Decisions:
- **Image: `google_apis`** (as planned). Same result as `google_apis_playstore`, a little faster, and `userdebug`
  (`adb root` available if Chrome's first run ever needs to be switched off with a command-line file).
- **FR-005: the real Custom Tab redirect**, with the 302 straight from the fake `/auth/start`. The `openLink`
  fallback is not needed; it also worked, so it stays the fallback if Chrome changes.
- For T003: `EchelonApi` refuses `http` except `localhost`/`127.0.0.1` (the debug app crashed at start on
  `http://10.0.2.2`; the spike patched the check). The e2e build needs an exception for `10.0.2.2` that only that build
  type turns on (e.g. a `BuildConfig` field passed to `EchelonApi`), with a unit test that debug and release still
  refuse it. `AuthManager.SCHEME` is a constant `"echelon"` that `isCallback` checks, so the `echelon-e2e` scheme must
  come from `BuildConfig` as well.
- For T005: wait for the fake server from the emulator before the first flow; set animations off (the runner's
  `disable-animations`); give each flow its own logcat capture, since a lost adb connection ends a running
  `adb logcat`.

### As built (T003)
- Build type `e2e` in `android/app/build.gradle.kts` (`initWith(debug)`, `.e2e`, `matchingFallbacks += "debug"`):
  `API_BASE` `http://10.0.2.2:8787`, `ESI_BASE` `…/_esi/`, `IMAGES_BASE` `…/_images`, `EVESCOUT_BASE` `…/_evescout`,
  `ZKILL_BASE` `…/_zkill`, `AUTH_SCHEME` and the manifest's `authScheme` `echelon-e2e`, `E2E_HOST` `10.0.2.2:8787`
  (empty in debug and release). `EveNames.ESI`, `EveImages`, the EVE-Scout and zKillboard calls and
  `AuthManager.SCHEME` read `BuildConfig`; SellData, CorpData, BuildRoute and ProfileData go through `EveNames.ESI`.
- `src/e2e`: manifest overlay with a network security config (base cleartext off, `10.0.2.2` on, no subdomains).
  `EchelonApi` takes a `cleartextHost` (`e2eCleartextHost()`, null outside e2e) instead of a wider `http` rule.
- Host fence (FR-012): `core.api.HostGuard` is an OkHttp application interceptor (wrong host or port → IOException
  before a connection), a network interceptor (every hop, a redirect's included: an IP literal or the fake backend's
  host on another port, which `Dns` never sees, fails before the request is sent; PR #28 review) and the client's `Dns`
  (any other name → UnknownHostException); each refusal logs `E2E-BLOCKED <host>` (tag `Echelon`). It lives in `main`
  and is installed by
  `AppContainer` only when `BuildConfig.E2E_HOST` is set, rather than in the e2e source set, so the debug unit tests
  exercise it; in debug and release `e2eOnly("")` leaves the client untouched. Coil and the wing socket share that
  client.
- No Firebase in e2e: `processE2eGoogleServices` is disabled (the committed `google-services.json` has no client for
  `com.echelon.eve.e2e`, and FCM would reach Google outside the OkHttp fence), so FirebaseApp never initialises.
- AGP 9 creates unit tests for the tested build type only; `androidComponents.beforeVariants` turns them on for e2e.
  The e2e checks are in `src/testE2e` (run `:app:testE2eUnitTest --tests 'com.echelon.eve.e2e.*'`); the debug ones in
  `src/testDebug` and `src/test` (`HostGuardTest`). `tests/android-e2e-hosts.test.js` is the FR-012 static check.
- CI: a temporary `E2E build type` step in the build job runs `:app:assembleE2e` and the e2e unit tests; T005 moves it
  into the e2e job. Gradle warns `resValue 'string/shortcut_package' value is being replaced` for e2e (it overrides the
  value `initWith(debug)` copied); harmless.

### As built (T004)
- Flows in `android/e2e/flows/`: `navigation` (Plan → Fly → Corp → Plan on public data; each tab checked by the bar's
  selected cell, `selected: true` + `containsChild: "<label>"` because the label is a child of the selected node, and
  by the hub's line under its title), `sign-in` (Fiofka through the Custom Tab; then the pilot badge's menu says
  "Connected on this phone") and `haul-route` (tag `demo`: sign in, Plan → Haul routes, Jita → Amarr, Safest, the live
  gate-kill note and the jumps). Shared steps: `common/launch.yaml` (fresh app on the picker), `common/sign-in.yaml`
  (`PILOT` env). Element waits only; no Compose `testTag` was needed, so no Paparazzi golden changed.
- A flow declares the server-log lines it needs in its header, in order (`# server-log: GET /auth/start 302 pilot=…`);
  the runner compares them, without the timestamp, with what the fake backend logged during that attempt (FR-005).
- Runner `android/e2e/run.mjs` (`node android/e2e/run.mjs [--only <flow>]`, with the emulator on adb, the backend
  running and the APK installed): waits for `10.0.2.2:8787` from the emulator, then per attempt closes system dialogs,
  clears and captures logcat, records the screen (`screenrecord --time-limit 170`), runs `maestro test`, and keeps
  `out/flows/<flow>/attempt-<n>/` (maestro.txt, maestro/, logcat.txt, server.log; screen.mp4 and last.png when it
  failed). A passing demo is copied to `out/demos/<flow>.mp4`; a demo whose recorder stopped on its own was cut and
  fails. One retry; a pass on the retry is flaky (`::warning`), two failures are an `::error` and exit 1. Writes
  `out/report.json` and the summary table to `$GITHUB_STEP_SUMMARY`; a demo over 30 MB is a warning.
- CI: a minimal `e2e` job in android.yml (its own `assembleE2e`, KVM, Maestro 2.13.0 checksum-verified, AVD cache,
  fake backend, runner), artifacts `demo-haul-route` (14 days) and `e2e-output` (7 days). T005 replaces the fixed demo
  artifact with one per demo flow, uploads the FR-006 evidence per flow and adds the scans and the duration measure.
- Found by the first runs: (1) right after boot a "Pixel Launcher isn't responding" system dialog covered the app in
  every flow; `common/launch.yaml` answers it with Wait and the runner broadcasts `CLOSE_SYSTEM_DIALOGS` before each
  attempt. (2) A real app crash: `Call.await()` resumed on the caller's dispatcher and callers read the body there, on
  the main thread, so a body that arrived in pieces threw `NetworkOnMainThreadException` (EchelonApi.request and every
  direct `http.newCall(...).await()` caller). `await()` now reads the body on OkHttp's thread (`AwaitTest`).
- First green run: [48112491419](https://github.com/matheusfiorin/eve-journal/actions/runs/48112491419): haul-route
  120 s (MP4 117 s, 3.2 MB), navigation 43 s, sign-in 41 s, each on its first attempt.

### As built (T005)
- Runner (`android/e2e/run.mjs`): after the flows, three run-wide checks fail the job even when every flow passed:
  `unknown-paths` (`out/unknown-paths.log` not empty, FR-003), `e2e-blocked` (an `E2E-BLOCKED <host>` line in any
  attempt's `logcat.txt`, FR-012) and `forbidden-hosts` (every text file under `out/` — Maestro output, logcat, server
  log, the server's stdout `server.out` — scanned case-insensitively for the Worker host read from `build.gradle.kts`,
  `workers.dev`, `eveonline.com`, `evetech.net`; images and videos skipped, FR-004). Each failed check is a line in the
  job summary and an `::error` annotation. `report.json` is `{flows, checks, artifacts}` (for T006) and is rewritten
  after every flow, so a run the step's time limit cuts short still leaves one.
- Artifacts: the runner lists them in `out/artifacts.json`: `demo-<flow>` (the passing demo's MP4, 14 days, FR-007)
  and `e2e-failure-<flow>` (`flows/<flow>/`, every attempt of a failed or flaky flow: `last.png`, Maestro output and
  debug folder, `screen.mp4`, `logcat.txt`, the attempt's `server.log`; 7 days, FR-006/FR-008). `upload-artifact` takes
  one fixed name per step, so a matrix job `e2e-artifacts` (`needs: e2e`, `if: always()`) uploads each entry from the
  e2e job's `e2e-output` artifact (the whole `out/`, 7 days).
- Workflow: the build job is back to what `main` has (the T003 step is gone); the e2e job builds `:app:assembleE2e` and
  runs the e2e unit tests itself, in parallel with build (no `needs`, FR-010/FR-011). AVD cache key per API level,
  image, arch, device profile and runner image; the Flows step has `timeout-minutes: 20` inside the job's 30 so the
  output is always uploaded.
- A demo whose recorder stopped before Maestro ended fails as before, but with the time the flow really ran: run
  48118581746 lost the device 26 s into its first flow and the summary said 170 s.
- Runs (all `workflow_dispatch`, e2e job wall time; the build job takes 8–9 min beside it):
  - cold AVD cache: [48116597621](https://github.com/matheusfiorin/eve-journal/actions/runs/48116597621), green,
    7 min 37 s (APK + e2e unit tests 1 min 41 s, AVD + snapshot 83 s, flows 2 min 25 s); `demo-haul-route` 2.4 MB.
  - warm: [48118504623](https://github.com/matheusfiorin/eve-journal/actions/runs/48118504623), green, 6 min 01 s
    (haul-route 67 s, navigation 34 s, sign-in 33 s). FR-010 target (under 25 min warm) met.
  - deliberate flow break (throwaway branch `spike/android-e2e-break-flow`, navigation taps a "Corporation" tab):
    [48118574350](https://github.com/matheusfiorin/eve-journal/actions/runs/48118574350), red after two attempts,
    `::error` "navigation failed twice", `e2e-failure-navigation` with both attempts' evidence (Maestro: `Tap on
    "Corporation"... FAILED`, last.png, screen.mp4, logcat, server log); the other flows passed.
  - deliberate unknown path (throwaway branch `spike/android-e2e-break-unknown`, the fake backend forgets
    `GET /api/journal`): [48118581746](https://github.com/matheusfiorin/eve-journal/actions/runs/48118581746), red only
    through the check (`unknown-paths: … GET /api/journal`), every flow passed. The same run hit a real `device offline`
    (adb lost the emulator during the first `launchApp`, the T001 symptom), so haul-route passed on the retry: it was
    reported flaky (`::warning`, summary), its first attempt's evidence uploaded as `e2e-failure-haul-route`, and the
    demo video still uploaded. Both throwaway branches were deleted after the runs.

### As built (T006)
- `android/e2e/report.mjs` builds the report from the e2e job's `report.json`: the marker on the first line, the
  runner's own flow table and checks (`summary()` from `run.mjs`, so passed / **flaky** / **failed** read the same as in
  the e2e job summary), the e2e job result, a link to each `demo-<flow>` and `e2e-failure-<flow>` artifact (its page in
  the run, from `GET /actions/runs/{id}/artifacts`; the run page when the id is unknown or expired) and the changed
  snapshots. If the e2e job stopped before writing `report.json`, the report says so instead of a table.
- Snapshots: `git diff --name-status <base>...<head>` (the same files as `--name-only`, plus whether each was added,
  changed, renamed or deleted), kept under `android/app/src/test/snapshots/images/`, each linked at the head commit
  (deleted ones are not linked), at most 50 listed. Range: the PR's base and head SHAs; a push's `before...after` (none
  on a new branch's first push); a manual run's `origin/<default branch>...<sha>`.
- Where it goes: a pull request whose head is in this repository gets the comment. `upsertComment` updates the first
  comment by `github-actions[bot]` that starts with the marker, otherwise creates one; a person's comment quoting the
  marker is never touched. Pushes, manual runs and fork PRs get a dry run in the job summary ("No comment was posted
  (…). The comment would read:", the marker shown escaped, then the body). On a PR the body also goes to the summary.
- Workflow: job `e2e-report` (`needs: [e2e, e2e-artifacts]`, `if: !cancelled() && needs.e2e.result != 'skipped'`, so it
  also reports a red e2e job), the only job with `pull-requests: write` (plus `actions: read` for the artifact list,
  `contents: read`); checkout with full history for the diff, `e2e-output` downloaded with `continue-on-error`.
- Tests: `tests/android-e2e-report.test.js` (14: body, links, snapshots, context per event, upsert against an
  in-memory thread, the REST calls against a fetch stand-in, `publish` end to end).
- Dry run on CI: [48123715869](https://github.com/matheusfiorin/eve-journal/actions/runs/48123715869)
  (`workflow_dispatch` on 5796b5e), every job green; `e2e-report` 57 s, token permissions `Actions: read, Contents:
  read, Metadata: read, PullRequests: write`; the body in its log shows 3 passed, all checks passed and
  `demo-haul-route` linked to `…/artifacts/16196142831`. The comment created and then updated on a real PR is checked
  on the final PR (T007).

### Delivery status (T007)
- Done: T001 spike, T002 fake backend, T003 `e2e` build type, T004 flows (`navigation`, `sign-in`, demo `haul-route`),
  T005 e2e job, T006 PR report, T007 docs (`android/e2e/README.md`, a section in `android/README.md`, this status).
- Owner review of PR #28, addressed: (1) `Call.await()` hands any exception from the body read to the caller
  (`AwaitTest`); (2) `HostGuard` is also a network interceptor, so a redirect to an IP literal or to the fake backend's
  host on another port is refused (`HostGuardTest`); (3) the runner resets the fake backend (`POST /_e2e/reset`)
  before every attempt, retries included; (4) the fake backend listens on `127.0.0.1`; (5) one auth scheme value per
  build type feeds the manifest and `BuildConfig`. The tests for 1 and 2 were red on CI run 48200778186 before the
  fixes; run 48202327102 is green (3/3 flows, all checks, three resets in `server.log`).
- FR → what checks it:
  - FR-001: the `e2e` job (same `paths` as the workflow) runs every `flows/*.yaml`; `discoverFlows` test in
    `tests/android-e2e-flows.test.js`; green runs above.
  - FR-002: `E2eConfigTest` (testE2e) and `DebugConfigTest` (testDebug); `tests/android-e2e-hosts.test.js` (base URLs
    are BuildConfig fields, the e2e build type points all of them at the fake backend, cleartext to `10.0.2.2` only).
  - FR-003: `tests/android-e2e-server.test.js` (unknown path → 599 + `unknown-paths.log`); `postChecks` test in
    `tests/android-e2e-runner.test.js`; deliberate break run 48118581746, red through the check alone.
  - FR-004: `tests/android-e2e-fixtures.test.js` (rules a–d, the checker catches each leak); the `forbidden-hosts`
    output scan, tested in the runner tests and run on every CI run.
  - FR-005: the `sign-in` flow with its `# server-log:` lines; the server's PKCE tests; flows test "sign-in goes
    through the real path"; T001 decision: the real Custom Tab redirect, `openLink` not needed.
  - FR-006: `deviceAttempt` and `artifacts` tests; deliberate break run 48118574350 uploaded `e2e-failure-navigation`.
  - FR-007: `judge` (170 s cap, cut recording) and `artifacts` tests; `demo-haul-route` on every green run.
  - FR-008: `runFlows` retry/flaky tests and `annotations`; run 48118581746 reported haul-route as flaky with its
    first attempt's evidence.
  - FR-009: `tests/android-e2e-report.test.js` (marker, upsert, dry run); on PR #28, run 48128653574 created the comment
    (id 7526815879) and the follow-up push updated that same comment (run in the PR description).
  - FR-010: no `needs` on `e2e`, `timeout-minutes: 30`; warm run 6 min 01 s, cold 7 min 37 s.
  - FR-011: the build and release jobs are unchanged from `main` (the e2e jobs are additions only); green on every run.
  - FR-012: `HostGuardTest`, `E2eConfigTest`, `tests/android-e2e-hosts.test.js` (no hard-coded network URL); the
    `e2e-blocked` logcat check in the runner.
- Acceptance: green `e2e` with the three flows and a playable MP4 (runs above); flow break and unknown path turned it
  red (T005, throwaway branches deleted); fixtures and outputs scanned on every run; `npm run check` and `npm test`
  green.
- Left, by design (Out of scope): a device matrix, FCM and the wing room beyond connecting (it starts empty and drops
  what the app sends), performance runs, web videos. Known: the
  pinned actions run on Node 20 and GitHub warns about it (pre-existing in this workflow).

### Demo polish (after PR #28)
Three defects the owner saw in the `demo-haul-route` video (runs 48116597621, 48130675156; still there on the merged
head, run 48203715085), each fixed at its cause:
- **"Reconnecting" in the top bar.** The chip is `WingIndicator` showing `WingChannel.Status.Retrying`: the wing room
  WebSocket, `GET /api/wing/socket`. The fake backend answered the upgrade with 503 on purpose (the room was out of
  scope), OkHttp failed the socket, and the channel retried with backoff for the whole flow (`server.log`: six 503s,
  3, 5, 10, 18 and 34 s after the first). `unknown-paths` could not see it: the route was known, and no check looked at
  the status. Fixes: the fake backend runs a minimal room as `worker/wingroom.js` does on connect (RFC 6455 handshake
  for a signed-in pilot, 401 without a session, the `state` snapshot first, presence, pong, close; a reset and
  `close()` end open sockets), and a fourth run-wide check, `backend-errors`, fails a run whose `server.log` has a 5xx
  other than 599. That check is red on run 48203715085's output (`GET /api/wing/socket 503`).
- **The video opened on the launcher** with its long-press menu open (10–20 s while Maestro installed its driver).
  Each attempt now starts with the app force-stopped and HOME pressed, and `screenrecord` starts once
  `dumpsys activity activities` shows the app resumed (after 60 s it records anyway, as evidence).
- **Chrome's welcome screen in the sign-in.** `prepareChrome` (before the first flow): `adb root`,
  `/data/local/tmp/chrome-command-line` with `--disable-fre --no-default-browser-check --no-first-run`, Chrome as
  debug app, force-stop. Chrome 124.0.6367.219 logs `cr_CommandLine: COMMAND-LINE FLAGS: [_, --disable-fre, …] (from
  /data/local/tmp/chrome-command-line)`. `common/sign-in.yaml` no longer taps through the screen, so a welcome screen
  that comes back fails the flow.
- Verified on run 48207163081: 3/3 flows on their first attempt, all four checks passed, the wing socket answered 101
  once per sign-in, recording started with the app in front (15.4 s, 12.4 s, 8.2 s into each flow), and the demo
  is 37 s instead of 101 s, with no launcher, welcome screen or "Reconnecting" in any frame.

## Tasks
Each Android task ends with the CI run on its branch green (local Android builds are not possible on the agent
machine). Node tasks verify with `npm run check` and `npm test` locally. On the board the cards run in sequence on
the shared branch `feat/android-e2e-ci` (T002 could run beside T001, but they share one worktree).
- **T001 Spike: emulator + Custom Tab + custom scheme** (risk for FR-001, FR-005). Throwaway branch: boot the
  emulator in CI, install the debug APK, check whether a 302 to a custom scheme from a Custom Tab reaches the app;
  measure cold/warm boot. Decide the image and the FR-005 approach. Output: a note in this brief.
- **T002 Fake backend + privacy tests** (FR-003, FR-004, FR-005 server side, FR-012 prefixes): `server.mjs`,
  fixtures, `allowed-locations.json`, Node tests. Tests first. Verify: `npm run check`, `npm test`.
- **T003 `e2e` build type** (FR-002, FR-011, FR-012): build type, BuildConfig base URLs, network security config,
  scheme, host-blocking interceptor, static host test. Depends on T001. Verify: CI builds `assembleE2e`; unit test
  asserts every e2e base URL points at `http://10.0.2.2:8787`; existing checks unchanged; `npm test`.
- **T004 First flows** (FR-001, FR-005, FR-007 tag): shell navigation; sign-in; one `demo` flow. Depends on T002 and
  T003. Verify: flows pass in CI.
- **T005 E2E job in android.yml** (FR-001, FR-003, FR-004 scan, FR-006, FR-007, FR-008, FR-010, FR-011, FR-012 check):
  emulator, cache, server, runner, retry, recording, artifacts. Depends on T004. Verify: green run; deliberate breaks
  (flow and unknown path) turn it red with evidence (then dropped); duration recorded.
- **T006 PR report comment** (FR-008 reporting, FR-009). Depends on T005. Verify: comment created on the PR, then
  updated (not duplicated) by a second push.
- **T007 Docs**: `android/e2e/README.md`, `android/README.md` section, status in this brief. Depends on T005 and T006.
