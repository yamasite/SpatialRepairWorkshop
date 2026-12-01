# Editor asset handoff

Saved Editor 6.3.3 scenes: Sources/Scenes/Lamp.usda and Sources/Scenes/Clock.usda.
Direct native Editor authoring, no cloud model generation. The existing Scenes/Hi and original repair-workshop bundle/manifest retain their original SHA256 hashes (see handoff-verification.json).

| Bundle under app/src/main/assets | Runtime modelName | Sidecar |
| --- | --- | --- |
| lamp-workshop.bundle | Scenes/Lamp | lamp-workshop.scenes.json |
| clock-workshop.bundle | Scenes/Clock | clock-workshop.scenes.json |

Load only one workshop scene at a time; each contains the reused-size workbench.
All positions below are local to the identity Root in meters. Quaternions use x,y,z,w.
Scene roots stay at scale 1.

| Entity path | Initial position | Initial Euler degrees | Scale |
| --- | --- | --- | --- |
| Root/lamp_fuse | (-0.260, 0.8645, -0.910) | (0,0,0) | (1,1,1) |
| Root/lamp_fuse_slot | (0.060, 0.874, -1.018) | (0,0,0) | (1,1,1) |
| Root/clock_gear | (-0.250, 0.859, -0.910) | (-90,0,0) | (1,1,1) |
| Root/clock_gear_slot | (0.055, 0.994, -1.006) | (0,0,0) | (1,1,1) |
| Root/clock_calibration_knob | (0.172, 0.929, -1.004) | (0,0,0) | (1,1,1) |
| Root/clock_hands | (0.055, 1.170, -1.017) | (0,0,0) | (1,1,1) |
| Root/repair_workbench_top | (0,0.820,-1.050) | (0,0,0) | (4.1,0.2,2.5) |

Installation: move the pickup parent to the slot parent's position and use identity rotation for both themes. In particular, reset clock_gear from its initial -90 degrees about X to 0 degrees about X so its disc faces the player. If reparenting under the slot, use local position (0,0,0), identity quaternion and unit scale; do not double-apply the slot translation.

lamp_fuse has ceramic barrel, two brass caps and an orange marker as children. Its axis runs along X. The slot parent contains a dark recess at local Y=-0.023; do not snap to the recess child's center or its visual bounds center.

clock_gear has a disc, hub and twelve teeth as children; installed gear plane is XY. The clock slot contains an exposed spindle and three amber guide bars. Fixed clock_drive_gear and clock_escapement_gear remain on the chassis. clock_calibration_knob owns both cap and indicator; rotate that parent around Z. clock_hands is centered on the dial, and owns both hands and pin; rotation around Z changes the visible clock reading.

lamp_bulb at Root/lamp_bulb can be selected for the app's completion effect; the saved asset has an unlit cream bulb. These assets contain no authored gameplay completion logic or verified app-side collision/interaction binding.

Both sidecars: schemaVersion 0.1, one scene, exact runtimeSceneKey confirmed, empty manifest warnings. Bundle hashes match native pack receipts. Native package gate passed. Packaging reports UNMANAGED_EDITOR_PACKAGE because direct authoring has no managed revision/reviewer proof. RUNTIME_CONTAINER_VALIDATION_REQUIRED remains for caller. Editor Stage metadata includes a generic FullSpace descriptor; it does not change the app's existing Mixed Stage manifest or prove runtime container behavior.

Visual evidence inspected: lamp-front.png, lamp-side.png, clock-front.png, clock-front-close.png under editor/evidence. Saved primitive dimensions use meters, with the original 0.82 x 0.04 x 0.50 m workbench. The lamp is teal enamel/brass with a real open base fuse bay, articulated arm, shade and bulb; clock is arched wood/brass with dial, hands, pendulum and external toothed gears.

No Kotlin/design edits, emulator actions, app build or VibeLab submission were performed. Caller owns runtime verification and application behavior. Native pack additionally wrote generated provenance under app/build/editor-pack-provenance.

Saved scenes are the canonical final assets. author_*.py files retain construction batches; they are not idempotent regeneration scripts.


## Current clock revision - 2026-12-01

The current Clock scene replaces the earlier generated/primitive-shaped body with `Root/clock_case_back/clock_refined_body`, imported from `Sources/AI-Asset/atelier-clock-body.usdz`. The original mesh and texture generator is `tools/author_refined_clock.py`; it authors an external GLB candidate before Editor import. The model has 5,436 triangles, a continuous beveled walnut shell, machined brass bezel, engraved ivory dial, and an open service window.

The body is positioned at `(0.055, 0.84, -1.11)` with identity rotation and unit scale. Editor-measured bounds are approximately `(-0.125, 0.84, -1.204)` to `(0.235, 1.305, -1.015)` meters. The dial center remains aligned with `clock_hands`; `clock_gear` and `clock_gear_slot` retain the existing repair bindings. The old `clock_generated_body` was removed through Editor APIs.

The saved scene was inspected from front and a 36-degree side view and repacked as `clock-workshop.bundle` plus its co-located `clock-workshop.scenes.json`, with runtime key `Scenes/Clock`. The package is an unmanaged native Editor package; it has no managed Workflow reviewer proof. Current receipts and runtime review belong under `design/verification`. Earlier primitive-only screenshots and unchanged-hash claims above describe the original handoff, not this revision.
