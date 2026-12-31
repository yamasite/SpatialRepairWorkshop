"""Prepare the workshop customer from DockStore/art/blender/FishmongerCel.blend.

From the project directory:
  blender -b editor/Sources/Characters/FishmongerCel.blend --python tools/author_harbor_customer.py -- app/src/main/assets/lan-customer.glb
The source is the original DockStore procedural character with its packed illustrated atlas.
No external textures, fonts, scenery or online generators are needed.
"""
import math
import sys
from pathlib import Path

import bpy
from mathutils import Vector

source = bpy.context.scene.objects.get("LanPortrait")
if source is None or len(source.data.vertices) != 21471:
    raise ValueError("Expected the illustrated FishmongerCel.blend from DockStore")
bpy.context.view_layer.objects.active = source
source.select_set(True)
bpy.ops.object.mode_set(mode="EDIT")
bpy.ops.mesh.select_all(action="SELECT")
bpy.ops.mesh.separate(type="LOOSE")
bpy.ops.object.mode_set(mode="OBJECT")
# Preserve the illustrated face under MR lighting. A lit diffuse response helps the
# uniform share the workshop lighting, while modest emission protects the ink shadows.
atlas = bpy.data.materials["Painted portrait atlas"]
nodes = atlas.node_tree.nodes
texture = next(node for node in nodes if node.type == "TEX_IMAGE")
surface = nodes.new("ShaderNodeBsdfPrincipled")
surface.inputs["Roughness"].default_value = .9
surface.inputs["Specular IOR Level"].default_value = .1
surface.inputs["Emission Strength"].default_value = .35
atlas.node_tree.links.new(texture.outputs["Color"], surface.inputs["Base Color"])
atlas.node_tree.links.new(texture.outputs["Color"], surface.inputs["Emission Color"])
output = next(node for node in nodes if node.type == "OUTPUT_MATERIAL")
atlas.node_tree.links.new(surface.outputs[0], output.inputs["Surface"])
groups = {name: [] for name in ("WorkClothes", "Head", "BagArm", "FreeArm")}
for obj in bpy.context.selected_objects:
    vertices = [obj.matrix_world @ vertex.co for vertex in obj.data.vertices]
    min_z = min(point.z for point in vertices)
    min_y = min(point.y for point in vertices)
    mid_x = sum(point.x for point in vertices) / len(vertices)
    if min_z > 1.36:
        group = "Head"
    elif abs(mid_x) > .11 and min_y < -.17 and min_z > 1.0:
        group = "BagArm" if mid_x < 0 else "FreeArm"
    else:
        group = "WorkClothes"
    groups[group].append(obj)

def combine(objects, name, pivot):
    bpy.ops.object.select_all(action="DESELECT")
    for obj in objects:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = objects[0]
    bpy.ops.object.join()
    joined = bpy.context.object
    joined.name = name
    bpy.context.scene.cursor.location = Vector(pivot)
    bpy.ops.object.origin_set(type="ORIGIN_CURSOR")
    return joined

pivots = {"WorkClothes": (0,0,0), "Head": (0,0,1.407),
          "BagArm": (-.236,-.066,1.066), "FreeArm": (.236,-.066,1.092)}
for name, parts in groups.items():
    assert parts, name
    combine(parts, name, pivots[name])

# A waxed-canvas collection bag, with rolled rim, a stitched paper claim pocket and rope handle.
def material(name, color, roughness):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    shader = mat.node_tree.nodes.get("Principled BSDF")
    shader.inputs["Base Color"].default_value = (*color, 1)
    shader.inputs["Roughness"].default_value = roughness
    return mat

canvas = material("Deep sea canvas", (.046,.19,.17), .86)
binding = material("Worn leather", (.18,.075,.031), .72)
ticket = material("Paper label", (.82,.67,.40), .94)
ink = material("Label print", (.065,.14,.14), .81)
rope = material("Hemp handle", (.50,.34,.17), .87)
parts = []

def record(obj, mat):
    obj.data.materials.append(mat)
    parts.append(obj)

def box(location, size, bevel, mat):
    bpy.ops.mesh.primitive_cube_add(size=1,location=location)
    obj=bpy.context.object
    obj.dimensions=size
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    mod=obj.modifiers.new("Rolled edges", "BEVEL")
    mod.width=bevel
    mod.segments=3
    bpy.ops.object.modifier_apply(modifier=mod.name)
    record(obj,mat)

def cord(points, radius, mat):
    profile=bpy.data.curves.new("Cord","CURVE")
    profile.dimensions="3D"
    profile.bevel_depth=radius
    profile.bevel_resolution=2
    spline=profile.splines.new("POLY")
    spline.points.add(len(points)-1)
    for pt,co in zip(spline.points,points):
        pt.co=(*co,1)
    obj=bpy.data.objects.new("Cord",profile)
    bpy.context.collection.objects.link(obj)
    bpy.ops.object.select_all(action="DESELECT")
    obj.select_set(True)
    bpy.context.view_layer.objects.active=obj
    bpy.ops.object.convert(target="MESH")
    record(bpy.context.object,mat)

box((0,0,-.155),(.216,.103,.143),.013,canvas)
box((0,0,-.091),(.218,.105,.016),.007,binding)
box((.021,-.052,-.15),(.076,.004,.047),.002,ticket)
for i, length in enumerate((.049,.037,.043)):
    box((.015,-.055,-.141-.007*i),(length,.0015,.002),.0005,ink)
for s in (-1,1):
    cord([(.078*math.cos(math.pi*i/20),s*(.038-.021*math.sin(math.pi*i/20)),
           -.09+.09*math.sin(math.pi*i/20)) for i in range(21)],.0045,rope)
combine(parts,"ClaimBag",(0,0,0))

# Group at identity so runtime placement does not overwrite mesh pivot transforms.
root=bpy.data.objects.new("HarborCustomer",None)
bpy.context.collection.objects.link(root)
for obj in list(bpy.context.scene.objects):
    if obj!=root:
        obj.parent=root
destination=Path(sys.argv[sys.argv.index("--")+1]).resolve()
bpy.ops.export_scene.gltf(filepath=str(destination), export_format="GLB", export_animations=False)
