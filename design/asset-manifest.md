# Runtime and publication assets

| Theme | Editable scene | Runtime bundle and manifest |
| --- | --- | --- |
| Radio | `editor/Sources/Scenes/Hi.usda` | `app/src/main/assets/repair-workshop.bundle`, `repair-workshop.scenes.json` |
| Lamp | `editor/Sources/Scenes/Lamp.usda` | `app/src/main/assets/lamp-workshop.bundle`, `lamp-workshop.scenes.json` |
| Clock | `editor/Sources/Scenes/Clock.usda` | `app/src/main/assets/clock-workshop.bundle`, `clock-workshop.scenes.json` |

The launcher has three dedicated color layers and corresponding SDFs in `app/src/main/res/drawable`.
Editable artwork and its committed Display P3 profile are in `design/icon`.
The six repair sound clips are PCM files in `app/src/main/res/raw`; see `design/audio-assets.md`.

The unused `box.usdz` template is excluded from the release inputs; a preserved copy is local verification evidence.
Publication media paths are listed in `vibelab.yaml` and are uploaded separately from the source repository.
Original tool receipts remain local evidence; they are not required for Gradle builds.

## Harbor workbench

The customer is adapted from the original DockStore fishmonger. The portable Blender source is in `editor/Sources/Characters`, with the export steps in `tools/author_harbor_customer.py`. The rod reel, load gauge, crank, spring and mounting parts use meshes authored by `tools/author_harbor_tools.py`. The assembled exhibits reuse the walnut bench.
