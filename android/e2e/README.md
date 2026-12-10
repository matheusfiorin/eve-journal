# Android E2E flows

Scripted user flows that run the real app on an emulator against a local fake backend, on every Android PR
(`.github/workflows/android.yml`, jobs `e2e`, `e2e-artifacts` and `e2e-report`). The contract and the decisions behind
it are in [docs/briefs/android-e2e-ci.md](../../docs/briefs/android-e2e-ci.md).

- `flows/*.yaml`: one [Maestro](https://docs.maestro.dev) flow per file; every file there is run. `flows/common/` holds
  shared steps (`launch.yaml`: a fresh app on the pilot picker; `sign-in.yaml`: sign `PILOT` in through the Custom
  Tab), which are not run on their own.
- `server.mjs`: the fake backend on `127.0.0.1:8787` (the host's loopback only, so nothing on the network reaches it),
  which the emulator reaches at `http://10.0.2.2:8787`. It serves the
  Worker API at `/` and stands in for ESI, the image server, EVE-Scout and zKillboard under `/_esi/`, `/_images/`,
  `/_evescout/` and `/_zkill/`. A path it does not know answers 599 and is written to `out/unknown-paths.log`. It also
  runs a minimal wing room at `/api/wing/socket` (the `state` snapshot, presence, pongs), so the app's wing link
  connects instead of showing "Reconnecting".
- `fixtures/*.json`: the synthetic world it serves. `allowed-locations.json` lists the only places a fixture may name.
- `run.mjs`: the runner. It switches Chrome's first-run screen off (a command-line file; the image is userdebug), then
  runs each flow, retries a failure once, records the screen from the moment the app is in front (so a demo opens on the
  app, not the home screen), checks the logs and writes the
  report. Before every attempt (retries too) it calls the fake backend's `POST /_e2e/reset`, which forgets every
  session, sign-in code and journal row, so no flow depends on another. `report.mjs` turns that report into the PR
  comment.
- `out/` (git-ignored): everything a run writes.

The app under test is the `e2e` build type (`:app:assembleE2e`, application id `com.echelon.eve.e2e`): debug with every
base URL pointed at the fake backend, the sign-in callback scheme `echelon-e2e`, cleartext to `10.0.2.2` only, no
Firebase, and a host fence that refuses any other host and logs `E2E-BLOCKED <host>`.

## What fails a run

- A flow fails twice. A flow that passes only on its retry is reported as **flaky**: a warning, the check stays green.
- A line a flow declares with `# server-log:` is missing from what the fake backend logged during that attempt.
- A demo's recording was cut (the device was lost, or the flow ran past 170 s).
- After all flows: `out/unknown-paths.log` is not empty, an `E2E-BLOCKED` line is in a logcat, a text file under
  `out/` names the production Worker host, `workers.dev`, `eveonline.com` or `evetech.net`, or `out/server.log` has a
  5xx other than 599 (`backend-errors`: a route the fake backend knows but refused or broke on, which the app would
  quietly retry).

## Add a flow

1. Create `flows/<name>.yaml`. The file name is the flow's name in the report and in its artifacts.

   ```yaml
   appId: com.echelon.eve.e2e
   name: Open Fly as Decxus
   tags: [fly]
   # server-log: POST /api/mobile/redeem 200 pilot=2124815118
   ---
   - runFlow: common/launch.yaml
   - runFlow:
       file: common/sign-in.yaml
       env:
         PILOT: Decxus
   - tapOn: "Fly"
   - extendedWaitUntil:
       visible: "Timers and help while you play"
       timeout: 15000
   ```

2. Wait on elements (`extendedWaitUntil`, `scrollUntilVisible`), never on fixed sleeps. Match the text the user sees;
   the app has no test tags.
3. A `# server-log:` comment before `---` is a line the fake backend must log during the attempt, in order, compared
   without its timestamp: `METHOD path status [pilot=<id>]`, as in `out/server.log`. Use it when the screen alone
   cannot prove the app talked to the backend (sign-in does).
4. If the app calls a path the fake backend does not serve, the run fails and `unknown-paths` names it. Add the route
   to `server.mjs` and its data to `fixtures/`, with a test in `tests/android-e2e-server.test.js`.
5. Fixtures are synthetic. The pilots' public ids and names may appear, nothing else about them: no J-space system, no
   place outside `allowed-locations.json`, no character id other than the pilots' and the synthetic block from
   9000000000, and every token or session starts with `e2e-`. `tests/android-e2e-fixtures.test.js` enforces it, so run
   `npm test`.

## Tag a demo

Add `demo` to the flow's tags (`tags: [demo]`). CI keeps the recording of a passing demo as the artifact `demo-<flow>`
(an MP4, 14 days) and links it from the PR comment. A demo must end within 170 s (adb stops recording at 180 s); a cut
recording fails the flow, and an MP4 over 30 MB is a warning. Keep demos for what a reviewer should watch: a feature's
main path, with waits that let each screen be seen.

## When a flow fails

The PR comment and the e2e job summary give each flow's result. The artifact `e2e-failure-<flow>` (7 days) holds every
attempt of a failed or flaky flow: `last.png`, `maestro.txt` and Maestro's debug folder, `screen.mp4`, `logcat.txt` and
the attempt's `server.log`. The artifact `e2e-output` (7 days) is the whole `out/` folder, `report.json` included.

## Run it on a local emulator

Needs JDK 21 and the Android SDK (see [../README.md](../README.md)), an emulator (CI uses API 35, `google_apis`, x86_64,
`pixel_6`), Node 22 and the Maestro CLI (CI pins 2.13.0).

```sh
# 1. Build and install the e2e app (one emulator running, alone on adb).
(cd android && ./gradlew :app:assembleE2e)
adb install -r -g android/app/build/outputs/apk/e2e/app-e2e.apk

# 2. Start the fake backend and keep it running (logs in android/e2e/out/).
node android/e2e/server.mjs

# 3. In another terminal, with the emulator's animations off: every flow, or only some.
node android/e2e/run.mjs
node android/e2e/run.mjs --only sign-in --only navigation
```

The emulator reaches the host's port 8787 as `10.0.2.2:8787`; do not use `adb reverse` (it lost the device in CI). The
runner needs `adb root` (a `google_apis` or other userdebug image) to switch Chrome's welcome screen off; without it
the screen shows inside the Custom Tab and the sign-in fails. A run
writes `out/report.json`, the passing demos in `out/demos/` and each attempt in `out/flows/<flow>/attempt-<n>/`. Set
`E2E_OUT` for both the server and the runner to write elsewhere. The app always expects the backend on port 8787.

To try one flow quickly without the runner: `maestro test android/e2e/flows/<flow>.yaml` (no retry, recording or log
checks).
