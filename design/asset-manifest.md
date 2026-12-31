# Runtime and publication assets

| Theme | Editable scene | Runtime bundle and manifest |
| --- | --- | --- |
| Radio | `editor/Sources/Scenes/Hi.usda` | `app/src/main/assets/repair-workshop.bundle`, `repair-workshop.scenes.json` |
| Lamp | `editor/Sources/Scenes/Lamp.usda` | `app/src/main/assets/lamp-workshop.bundle`, `lamp-workshop.scenes.json` |
| Clock | `editor/Sources/Scenes/Clock.usda` | `app/src/main/assets/clock-workshop.bundle`, `clock-workshop.scenes.json` |

The launcher has three dedicated color layers and corresponding SDFs in `app/src/main/res/drawable`.
Editable artwork and its committed Display P3 profile are in `design/icon`.
The sound effects, tide broadcast and two character lines live in `app/src/main/res/raw`. Their sources and formats are listed in `design/audio-assets.md`.

The unused `box.usdz` template is excluded from the release inputs; a preserved copy is local verification evidence.
Publication media paths are listed in `vibelab.yaml` and are uploaded separately from the source repository.
Original tool receipts remain local evidence; they are not required for Gradle builds.

## Harbor workbench

The reel, load gauge, crank, spring and mounting parts use meshes authored by `tools/author_harbor_tools.py`. The commissioned objects and their wax seals are meshes in `app/src/main/assets/harbor/order_shelf.glb`, authored with `tools/author_order_shelf.py`. The walnut bench carries a wood, paper and brass job ticket. Its printed texture changes with the active order’s notes and test result.

## Lan, the fishmonger

The full-figure artwork in `design/characters/lan-harbor-toon-reference.jpeg` defines Lan’s cel-shaded design. `design/characters/lan-harbor-toon-portrait.jpg` shows the face at a larger scale. Jimeng’s Seed3D 3.0 generated a textured 3D figure from the design using its high-quality, detailed-texture settings.

The original 112,382,624-byte GLB has one mesh, two PNG textures and no skeleton or animation clips. Source SHA-256: `e5404ca88ad5c3b9b307c8caaac6fbf2b8d56d69f0fafe7e7e8f78e3af32bdf3`. The large original is archived separately from the Android source repository.

`editor/Sources/Characters/LanToon/lan-authored.glb` holds the reduced 59,998-triangle character and her texture. The workshop team authored the canvas bag, paper ticket and rope handles in `claim-bag.glb`. The same directory contains the source notes and offline rebuild instructions in `SOURCES.md`.

`tools/author_harbor_customer.py` builds the three runtime meshes in `app/src/main/assets/lan-customer.glb`. The runtime character uses one 4K JPEG, six facial morph targets and three body morph targets for contact, carrying and breathing. The two voiced orders drive her mouth from the recorded lines. Character credits ship in `app/src/main/assets/lan-customer-license.txt`.
