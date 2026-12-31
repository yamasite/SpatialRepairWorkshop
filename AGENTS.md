<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:start -->
## Plugin Context

### Spatial Accessibility Runtime Fast Path

For gameplay or a business goal, load the `spatial-accessibility` Skill directly.
Reject requests requiring real-time reactions before code, device queries or dispatch.
Unknown scenes fail closed. A supplied source-proven static initial state uses one goal
call without an extra setup query; cosmetic NPC movement alone does not reject the task.

For a clear single action, when project instructions already declare the CLI entry, device,
package, target and action arguments, use this fast path:
- execute exactly one declared `interact act` command, one `interact route` command for a
  Contract-declared cross-surface target, or one `interact batch` command for multiple
  ordered actions;
- do not read additional plugin context, invoke a Skill, inspect source, query first, call
  `--help`, or repeat a performed mutation;
- use `--action <string-key>` and `--arguments '<json-object>'`; never use `--args`,
  `--key`, or put JSON after `--action`;
- append `--refresh never --compact --format json` for local transform actions;
- return dispatch results separately from application goal completion; `performed` is not
  completion evidence.

Exact single-action shape:

```bash
pico-cli interact act --device <serial> --package <package> \
  --semantic-id <semantic-id> --action <string-key> \
  --arguments '<json-object>' --refresh never --compact --format json
```

Exact cross-surface shape:

```bash
pico-cli interact route --device <serial> --project <app-project> \
  --component <contract-id> --action <string-key> \
  --arguments '<json-object>' --compact --format json
```

For development, authoring, audit, unknown targets or arguments, ambiguity, or runtime failure, read `./PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md` for the full PICO Spatial plugin guidance.
<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:end -->

## Project Notes: Spatial Repair Workshop

The active user goal is at least three complete repair themes, an extensible architecture,
automated debugging with evidence, and PICO Vibe Lab release readiness. This supersedes the
older radio-only slice restriction. Keep Spatial Android/Kotlin, DefaultStage Mixed and
native SpatialUI under PicoTheme.

### Ownership and architecture

- `content/HomeStage.kt` owns the persistent Mixed Stage, physical order rack, paper journal and themed scene lifecycle.
- `content/RepairTheme.kt` defines stable theme IDs and data for five orders across radio, reel, lamp and clock.
- `content/RepairOrderState.kt` owns pure phase gates, dwell and versioned per-theme persistence.
- `content/RepairController.kt` connects pointer and published accessibility actions to the
  same business rules. A performed action is not proof that an order was completed.
- Scene files and prepacked bundles live in `app/src/main/assets`; every `.bundle` must have
  its co-located `.scenes.json`. The Editor project remains under `editor/`.
- `design/design-spec.json` and `design/product-brief.md` define the current physical workbench scope.
  Update the spec before adding visible controls or changing spatial layouts.

### Gameplay invariants

Diagnose, select the correct part, place it in the socket, calibrate, then test.
A wrong part, wrong position or calibration outside the target band never completes an order.
For the reel, record separate light and heavy pulls, then replay the same trace after repair to test clutch slip. For other devices calibration must remain stable in the target band for the configured dwell; app pause, manipulation,
theme switch and restore invalidate dwell. Theme switching resumes independent progress.
Restart resets the active repair without deleting completion history.

Publish accessible owner labels, stable literal semantic IDs, current values and supported
current-step actions. Screen-reader equivalents must use the same controller rules as physical
input. Never add an action that jumps directly to completed. Dispose Entity/resource/audio/
listener ownership on scene teardown and app lifecycle changes.

### Build and verification

The effective Application ID is `com.pico.spatial.repairworkshop`; Kotlin source packages retain
`com.example.spatialrepairworkshop`. Do not confuse the two during device queries.

Use a verified JDK 17 for release builds; set JAVA_HOME to its installation:

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
pico-cli app bundle verify app/build/outputs/apk/debug/app-debug.apk
```

Cloud builds use JDK 17; source/bytecode targets must not exceed 17. SDK changes require the
user's explicit migration authorization. The user authorized migration to public 6.2.8 on
2026-12-01; the current BOM is 6.2.8 and internal Maven repositories have been removed.
Never claim cloud portability from a warmed local cache.

Run the installed experimental opt-in check before Gradle. Build and install the candidate,
refresh accessibility inventory/contract, then require zero-error project/runtime audits.
Verify all five orders’ normal/error paths, reset and relaunch. Save receipts and screenshots
under `design/verification` and `design/screenshots`, with the tested APK hash and device.
Semantic automation does not prove hand/controller comfort; headset FPS/audio/comfort remain
separate checks. Do not report overall acceptance while these are unverified.

### Vibe Lab

`vibelab.yaml` contains local draft metadata. `tools/check_release_ready.py` checks release inputs
and APK source matching; it does not verify gameplay, cloud build or review approval. Root
publishing `assets/` and `.vibelab/` are excluded from Git; application bundles, wrapper and
runtime resources must be committed. Supply the actual GitHub repository and final 40-character
SHA. All dependencies must come from public Maven; no private credentials, internal repositories,
local machine paths, build-time Editor or Node. Platform signs the release APK.

Complete code, verification, release inputs and reviewable materials before asking about formal
submission. Follow the catalog-selected Release workflow for preview and agreement confirmation.
Never create false receipt/pass artifacts or label emulator evidence as headset validation.
