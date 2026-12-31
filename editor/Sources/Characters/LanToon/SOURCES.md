# Harbor customer

Lan is the game's original fishmonger, generated from the approved Dreamina character reference in design/characters/lan-harbor-toon-reference.jpeg. Her head, hair, skin, clothes and boots all derive from the newly generated asset. No prior actor mesh or texture is present. claim-bag.glb contains only the workshop-authored canvas bag, paper ticket and rope handles.

The original 112,382,624-byte output contained one unrigged 2,500,000-triangle mesh and two 8192-square images. It is not required by Gradle. lan-authored.glb is the 59,998-triangle, one-JPEG source used by tools/author_harbor_customer.py. To reproduce the runtime GLB from this folder, run that script from the repository's Python environment with NumPy and Pillow installed. The script creates the additional local eye/lip support geometry, authored blend shapes, measured contact/carry poses and collection bag. These authoring tools are not run in the Android build.

Original GLB SHA-256: e5404ca88ad5c3b9b307c8caaac6fbf2b8d56d69f0fafe7e7e8f78e3af32bdf3
