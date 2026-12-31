# Spatial Repair Workshop · 空间整理工坊

A PICO Spatial tabletop repair game built with Kotlin, SpatialUI and a Mixed Stage.
Five harbor orders cover two radio faults, a tabletop fishing reel under load, lamp contacts and clock gears. The physical room stays visible around the bench.
Current readiness is tracked in `design/verification`; this README is not a release approval.

## Play

Choose an order. Compare the response to pressing the radio cover and sweeping the dial, or compare the reel under load with its free-running motion. Select a part, place it in its socket,
calibrate the control, hold it steady in the target range for 0.8 seconds, and test the result.
Wrong parts, incorrect placement and failed calibration keep the repair open. Each theme retains
its own progress. Restart replays the current theme; theme selection resumes another repair.

The game stays on a table in front of the player. Spatial gesture and screen-reader actions
enter the same repair controller. Accessible actions operate the current step; they cannot
mark an uncalibrated device repaired.

## Build

Android SDK 35, Gradle 8.13 and AGP 8.13.x are required. Run from this repository root:

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
pico-cli app bundle verify app/build/outputs/apk/debug/app-debug.apk
```

The namespace/Application ID is `com.pico.spatial.repairworkshop`. Kotlin source packages use
`com.example.spatialrepairworkshop`. The repository includes prepacked Editor scenes; no Editor
process is needed at build time. `.bundle` entries must remain uncompressed.

The current SDK declaration in `gradle/libs.versions.toml` uses public Spatial SDK 6.2.8.
Gradle resolves Android and Kotlin dependencies from Google, Maven Central and the Gradle
Plugin Portal, and PICO artifacts from the public Volcengine Maven repository. A local
successful build does not prove cloud portability. Cloud Java/Kotlin targets must not exceed
17 and release signing is supplied
by the platform. Local SDK paths and signing secrets are excluded from Git.

## Architecture

- `RepairTheme`: recipe metadata, stable IDs, target bands and per-step instructions.
- `RepairOrderState`: pure phase transitions, stability observation and versioned snapshots.
- `RepairController`: shared business operations, persistence, feedback and lifecycle gates.
- `HomeStage` and scene implementation: SpatialUI, authored assets and owner semantics.
- `RepairAudio`: original short PCM clips, stopped and released with the scene/app lifecycle.

New themes should supply a recipe and an authored model with a part, socket and result state.
The reducer should remain shared. Completion checks must continue to require installation,
valid calibration and a test; theme-specific visuals are verified independently.

## Verify and release

`tools/check_release_ready.py --apk app/build/outputs/apk/release/app-release-unsigned.apk --apkanalyzer <Android-SDK-apkanalyzer>` checks local
metadata, artwork dimensions, repository references, original audio, bundle manifests and
packaged source hashes, final APK version/features and local-only permission/backup configuration. It requires Python 3, PyYAML and Pillow. Its output intentionally lists
the runtime, headset and cloud checks it does not cover.

Run zero-error accessibility project/runtime audits, normal and error paths for every theme,
reset and relaunch recovery, screenshot review, and headset audio/comfort/performance checks.
Keep the tested commit/APK hash with the evidence. Upload a source repository plus a full
40-character commit SHA through the catalog-selected PICO Release CLI after the materials are
ready. Final preview and agreement confirmation are part of formal submission.

## Asset provenance

Scene sources are under `editor/`. Launcher artwork sources are under `design/icon/`.
The six audio clips are original mathematical synthesis; see `design/audio-assets.md`.
Publishing screenshots must show the actual candidate application. Personal/SDK caches,
credentials, keystores and root publishing `assets/` do not belong in the source repository.
