# Echelon for Android

A native client (Kotlin, Jetpack Compose, Material 3) of the Echelon Worker backend for Fiofka and Decxus: **Plan**
what to do next, help while you **Fly**, and run the **Corp**. The Worker keeps the EVE tokens and syncs ESI; the app
holds only per-pilot sessions, sealed with an Android Keystore key.

## Build

Needs JDK 17 or newer (21 is used here) and an Android SDK with `platforms;android-36` and `build-tools;36.0.0`.

```sh
cd android
echo "sdk.dir=$HOME/android-sdk" > local.properties   # or export ANDROID_HOME
./gradlew :app:assembleDebug                          # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest                      # JVM unit tests, including the JS planner bridge
./gradlew :app:verifyPaparazziDebug                   # screenshot tests against app/src/test/snapshots
./gradlew :app:recordPaparazziDebug                   # re-record the goldens after an intended UI change
```

Without a local Android SDK: push the UI change in a pull request. When `verifyPaparazziDebug` fails there, CI records
the new goldens and pushes them to the side branch `paparazzi/<your branch>`; look at the images there and take them
into the pull request (`git checkout origin/paparazzi/<branch> -- android/app/src/test/snapshots`).

The planner bundle in `app/src/main/assets/planners.js` is built from the web's root modules: run
`npm run bundle:android` at the repository root after changing any planner, and commit the result (CI checks it is
current).

Background pushes from the wing room are optional: put the Firebase console's `google-services.json` in `app/` and the
build applies the google-services plugin. Without it everything else works the same.

Release builds are signed in CI from the `ANDROID_KEYSTORE_*` secrets; see `.github/workflows/android.yml`.

## End-to-end flows

Every Android PR also runs scripted user flows (Maestro) on an emulator in CI, against a local fake backend with
synthetic data: the `e2e` build type (`./gradlew :app:assembleE2e`) sends every request to `http://10.0.2.2:8787` and
refuses any other host. A flow tagged `demo` is recorded, and the PR gets one comment with each flow's result, links to
the demo videos and the Paparazzi snapshots that changed. See [e2e/README.md](e2e/README.md) to add a flow, tag a demo
or run the flows on a local emulator.

See [ARCHITECTURE.md](ARCHITECTURE.md) for the packages, the design system and how to add a screen.
