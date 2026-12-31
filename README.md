# Spatial Repair Workshop · 空间整理工坊

A PICO Spatial mixed-reality game about repairing the harbor’s everyday belongings on a workbench in your room.
Five harbor orders cover two radio faults, a tabletop fishing reel under load, lamp contacts and clock gears. The physical room stays visible around the bench.
Current readiness is tracked in `design/verification`; this README is not a release approval.

## Play

Pick a miniature from the two-tier shelf to open its repair order. The radio with the antenna and the one with the exposed battery lead to different faults. Tap the brass-clipped paper ticket to bring the customer's complaint and the current repair notes closer. Tap it again to put it down. Finished jobs leave a wax seal on the shelf. Deliver all five and open the journal to read Lan’s note from the morning market.

Check the radio by pressing the cover and turning the dial. At the reel, turn the crank, then pull and release the test clamp twice, once lightly and once firmly. Fit the replacement part, adjust the mechanism and replay those same loads. The reel has to take up slack under light load and let line out under heavy load. The customer can hear the repaired radio play the morning tide bulletin. The lamp and clock have their own calibration range and acceptance test.

The five jobs save independently. The physical controls and their accessible actions share the same repair controller. Players can operate the bench from one spot.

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
- `HarborOrders`, `BenchJournal` and `RepairScene` attach input, accessible actions and visual feedback to the shelf, job ticket and repair tools.
- `RepairAudio` plays the workshop sounds and harbor voices. `HarborCustomer` follows the owner’s voice envelope at 20 Hz and animates her eyes, jaw and expression.

New themes should supply a recipe and an authored model with a part, socket and result state.
The reducer should remain shared. Completion checks must continue to require installation,
valid calibration and a test; theme-specific visuals are verified independently.

## Verify and release

`tools/check_release_ready.py --apk app/build/outputs/apk/release/app-release-unsigned.apk --apkanalyzer <Android-SDK-apkanalyzer>` checks local
metadata, artwork dimensions, repository references, original audio, bundle manifests and
packaged source hashes, final APK version/features and local-only permission/backup configuration. It requires Python 3, PyYAML, Pillow and FFmpeg (ffprobe). Its output intentionally lists
the runtime, headset and cloud checks it does not cover.

Run zero-error accessibility project/runtime audits, normal and error paths for every theme,
reset and relaunch recovery, screenshot review, and headset audio/comfort/performance checks.
Keep the tested commit/APK hash with the evidence. Upload a source repository plus a full
40-character commit SHA through the catalog-selected PICO Release CLI after the materials are
ready. Final preview and agreement confirmation are part of formal submission.

## Asset provenance

Scene sources are under `editor/`. Launcher artwork sources are under `design/icon/`.
The workshop synthesizes its music and mechanical cues. Jimeng AI generated Lan’s two spoken lines and the tide bulletin. See `design/audio-assets.md` for the sources and playback details.
Publishing screenshots must show the actual candidate application. Personal/SDK caches,
credentials, keystores and root publishing `assets/` do not belong in the source repository.
