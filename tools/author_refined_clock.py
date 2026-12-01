#!/usr/bin/env python3
"""Author a continuous beveled mantel-clock asset outside Editor-managed paths."""
import json
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont
import trimesh
from shapely.geometry import Polygon
from shapely.ops import triangulate

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "design/model-generation/clock-refined"
OUTPUT.mkdir(parents=True, exist_ok=True)
SCENE = trimesh.Scene()
N = 128


def wood_texture():
    y, x = np.mgrid[0:1024, 0:1024] / 1024
    rng = np.random.default_rng(37)
    bend = .022 * np.sin(y * 16) + .008 * np.sin(y * 39 + x * 4)
    grain = np.sin((x + bend) * 430) * .035 + np.sin((x + bend) * 121) * .028
    grain += rng.normal(0, .007, x.shape)
    broad = .035 * np.sin(x * 8 + y * 2)
    rgb = np.stack([.29 + grain + broad, .135 + grain * .50 + broad * .5,
                    .064 + grain * .23 + broad * .2], axis=2)
    im = Image.fromarray(np.uint8(np.clip(rgb, 0, 1) * 255))
    im.save(OUTPUT / "walnut.png")
    return im


def dial_texture():
    y, x = np.mgrid[0:1024, 0:1024]
    radial = np.sqrt((x - 512) ** 2 + (y - 512) ** 2) / 724
    rgb = np.stack([245 - radial * 13, 236 - radial * 16, 215 - radial * 16], axis=2)
    im = Image.fromarray(rgb.astype(np.uint8))
    d = ImageDraw.Draw(im)
    for radius, width in [(485, 4), (468, 2), (345, 2)]:
        d.ellipse((512 - radius, 512 - radius, 512 + radius, 512 + radius), outline=(135, 108, 71), width=width)
    for tick in range(60):
        angle = tick * math.tau / 60
        r0, r1 = (438, 462) if tick % 5 == 0 else (451, 461)
        d.line([(512 + math.sin(angle) * r0, 512 - math.cos(angle) * r0),
                (512 + math.sin(angle) * r1, 512 - math.cos(angle) * r1)], fill=(39, 35, 30), width=5 if tick % 5 == 0 else 2)
    font_path = "/System/Library/Fonts/Supplemental/Georgia.ttf"
    font = ImageFont.truetype(font_path, 59)
    for i, text in enumerate(["XII", "I", "II", "III", "IIII", "V", "VI", "VII", "VIII", "IX", "X", "XI"]):
        angle = i * math.tau / 12
        d.text((512 + math.sin(angle) * 386, 512 - math.cos(angle) * 386), text, font=font, fill=(41, 37, 30), anchor="mm")
    d.text((512, 652), "ATELIER", font=ImageFont.truetype(font_path, 29), fill=(105, 81, 51), anchor="mm")
    d.text((512, 697), "PRECISION", font=ImageFont.truetype(font_path, 18), fill=(105, 81, 51), anchor="mm")
    im.save(OUTPUT / "dial.png")
    return im


WOOD = trimesh.visual.material.PBRMaterial(name="polished_walnut", baseColorTexture=wood_texture(),
    metallicFactor=.02, roughnessFactor=.31)
BRASS = trimesh.visual.material.PBRMaterial(name="aged_brass", baseColorFactor=[185, 145, 78, 255],
    metallicFactor=.88, roughnessFactor=.24)
DARK = trimesh.visual.material.PBRMaterial(name="mechanism_backplate", baseColorFactor=[24, 29, 31, 255],
    metallicFactor=.35, roughnessFactor=.48)
DIAL = trimesh.visual.material.PBRMaterial(name="ivory_dial", baseColorTexture=dial_texture(),
    metallicFactor=0, roughnessFactor=.57)


def add(name, vertices, faces, material, uv=None):
    mesh = trimesh.Trimesh(vertices=vertices, faces=faces, process=False)
    if uv is None:
        points = np.array(vertices)
        uv = np.column_stack((points[:, 0] / .36 + .5, points[:, 1] / .5))
    mesh.visual = trimesh.visual.TextureVisuals(uv=uv, material=material)
    SCENE.add_geometry(mesh, node_name=name, geom_name=name)


def circle(cx, cy, radius):
    return [(cx + radius * math.cos(i * math.tau / N), cy + radius * math.sin(i * math.tau / N)) for i in range(N)]


def cap(name, polygon, z, material, front=True):
    vertices, faces = [], []
    for triangle in triangulate(polygon):
        if not polygon.covers(triangle):
            continue
        points = list(triangle.exterior.coords)[:3]
        normal = (points[1][0] - points[0][0]) * (points[2][1] - points[0][1]) - (points[1][1] - points[0][1]) * (points[2][0] - points[0][0])
        if (normal > 0) != front:
            points.reverse()
        start = len(vertices)
        vertices.extend([(x, y, z) for x, y in points])
        faces.append([start, start + 1, start + 2])
    add(name, vertices, faces, material)


def strips(name, rings, material, inward=False):
    vertices = [(x, y, z) for ring, z in rings for x, y in ring]
    count = len(rings[0][0])
    faces = []
    for layer in range(len(rings) - 1):
        for i in range(count):
            a, b = layer * count + i, layer * count + (i + 1) % count
            c, e = b + count, a + count
            faces.extend([[a, c, b], [a, e, c]] if inward else [[a, b, c], [a, c, e]])
    add(name, vertices, faces, material)


def lathe(name, profile, cx, cy, material):
    vertices, faces, uv = [], [], []
    for j, (radius, z) in enumerate(profile):
        for i in range(N):
            angle = i * math.tau / N
            vertices.append((cx + radius * math.cos(angle), cy + radius * math.sin(angle), z))
            uv.append((i / N, j / (len(profile) - 1)))
    for j in range(len(profile) - 1):
        for i in range(N):
            a = j * N + i
            b = j * N + (i + 1) % N
            faces.extend([[a, b, b + N], [a, b + N, a + N]])
    add(name, vertices, faces, material, uv)


def disc(name, cx, cy, radius, z, material):
    vertices = [(cx, cy, z)] + [(x, y, z) for x, y in circle(cx, cy, radius)]
    faces = [[0, i + 1, (i + 1) % N + 1] for i in range(N)]
    uv = [[.5, .5]] + [[(x - cx) / radius / 2 + .5, (y - cy) / radius / 2 + .5] for x, y, _ in vertices[1:]]
    add(name, vertices, faces, material, uv)


def main():
    outline = [(-.16, .036), (.16, .036)] + [(.16 * math.cos(i * math.pi / N), .305 + .16 * math.sin(i * math.pi / N)) for i in range(N + 1)]
    inset = [(x * .97, .24 + (y - .24) * .979) for x, y in outline]
    holes = [circle(0, .33, .101), circle(0, .154, .052)]
    polygon = Polygon(inset, holes)
    assert polygon.is_valid
    cap("walnut_front_with_service_opening", polygon, .079, WOOD)
    cap("walnut_back", Polygon(inset), -.075, WOOD, False)
    strips("continuous_beveled_clock_shell", [(inset, -.075), (outline, -.066), (outline, .064), (inset, .079)], WOOD)
    for index, hole in enumerate(holes):
        strips("recess_wall_" + str(index), [(hole, .079), (hole, -.06)], DARK, True)
    inner = [(x * .982, .24 + (y - .24) * .985) for x, y in inset]
    strips("brass_case_inlay", [(inset, .080), (inner, .081)], BRASS)
    # Rounded concentric profile produces a machined bezel rather than stacked cylinders.
    lathe("machined_dial_bezel", [(.097, .079), (.100, .080), (.104, .083), (.106, .087),
        (.105, .092), (.102, .094), (.098, .093), (.095, .089)], 0, .33, BRASS)
    disc("engraved_ivory_clock_face", 0, .33, .096, .085, DIAL)
    lathe("service_window_brass_lip", [(.050, .074), (.052, .079), (.056, .083),
        (.057, .087), (.054, .090), (.050, .088)], 0, .154, BRASS)
    disc("recessed_service_backplate", 0, .154, .051, -.025, DARK)
    # Single sweeping plinth with a rounded edge, grounded at y=0.
    base = [(-.18, 0), (.18, 0), (.18, .039), (-.18, .039)]
    innerbase = [(-.169, .003), (.169, .003), (.169, .035), (-.169, .035)]
    strips("beveled_walnut_plinth", [(innerbase, -.094), (base, -.081), (base, .075), (innerbase, .094)], WOOD)
    cap("plinth_front", Polygon(innerbase), .094, WOOD)
    cap("plinth_back", Polygon(innerbase), -.094, WOOD, False)
    trim = [(-.176, .010), (.176, .010), (.176, .014), (-.176, .014)]
    cap("plinth_brass_inlay", Polygon(trim), .095, BRASS)
    path = OUTPUT / "atelier-clock-body.glb"
    path.write_bytes(SCENE.export(file_type="glb"))
    triangles = sum(len(mesh.faces) for mesh in SCENE.geometry.values())
    report = {"source": "Original modeled mesh with continuous beveled shell and original textured dial",
              "file": str(path), "triangles": triangles, "boundsMeters": SCENE.bounds.tolist(),
              "placementMeters": [.055, .84, -1.11], "dialCenterMeters": [.055, 1.17, -1.025],
              "preserved": ["independent clock hands", "repair gear and socket", "existing calibration rules"],
              "validation": "Candidate exported; Editor import and runtime inspection pending"}
    (OUTPUT / "candidate.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
