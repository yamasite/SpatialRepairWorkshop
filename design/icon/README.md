# Repair Workshop launcher artwork

Three text-free layers form a wrench, radio, lamp and clock emblem.

| Back-to-front layer | Editable source PNG |
| --- | --- |
| Background | [icon_bg.png](artwork/icon_bg.png) |
| Radio, lamp and clock | [icon_fg2.png](artwork/icon_fg2.png) |
| Foreground wrench | [icon_fg3.png](artwork/icon_fg3.png) |

All three PNGs are 1024 by 1024 and embed a Display P3 profile.
The [composite](artwork/icon_preview.png) uses those layers in the listed order.

[render_icon.py](source/render_icon.py) uses the committed [display-p3.icc](source/display-p3.icc)
and requires Python, NumPy and Pillow. Run it from any working directory after creating the
`artwork` and `review` output directories. It does not require the author's plugin cache or a reference board.
Portable regeneration produced byte-identical layer and composite PNGs.

Runtime resources use `icon_3d_layer_0`, `icon_3d_layer_1`, and `icon_3d_layer_2`,
with corresponding SDFs. The paired resource arrays use order 2, 1, 0.
The launcher fallback is `app/src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png`.

Original integration and alpha/SDF tool receipts remain local evidence in `reports`.
The prepared publication source omits those machine-specific receipts and reference-board review crops.
Regenerating artwork is a local authoring task; Gradle consumes the committed runtime PNGs.
Headset launcher/parallax behavior and portal acceptance remain unverified.

On 2026-12-01, the local icon generator recreated the three SDF resources and resource arrays.
Its PNG re-encoding dropped the artwork ICC profiles, so the runtime image layers and fallback
were restored from the exact authoritative PNG bytes after generation; the SDFs were retained.
`reports/profile-restoration.json` records that repair, and
`reports/apk-image-profile-check.json` confirms all four PNGs in the rebuilt APK retain their profiles.
The rebuilt APK was installed on `emulator-5554`; the workshop scene and 3/3 completion history
restored, with receipts under `../verification/icon-final-runtime/`.
Initial system launcher inspection on the 6.3 emulator did not expose a usable app-library view, so it supplied no evidence
for the icon's launcher appearance or depth/parallax behavior.

During the public SDK 6.2.8 migration, the 6.2.1 emulator's system menu showed the workshop icon
and application name. The screenshot and visual receipt are under
`../verification/sdk-628-matching-rom62/`. This verifies one emulator launcher view;
headset parallax remains unverified.
