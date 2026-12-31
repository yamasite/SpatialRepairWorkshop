"""Build miniature possessions and their wooden ticket rack. Run with Blender in background."""
import bpy
from math import pi, sin, cos, radians
from mathutils import Vector
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "app/src/main/assets/harbor/order_shelf.glb"
bpy.ops.wm.read_factory_settings(use_empty=True)

def mat(name, rgb, rough=.5, metal=0):
    m = bpy.data.materials.new(name)
    m.diffuse_color = (*rgb, 1)
    m.use_nodes = True
    shader = m.node_tree.nodes.get("Principled BSDF")
    for key, value in [('Base Color', (*rgb,1)),('Roughness',rough),('Metallic',metal)]:
        shader.inputs[key].default_value = value
    return m

wood=mat("Oiled teak",(.27,.111,.046),.48)
edge=mat("Edge grain",(.455,.226,.095),.53)
trim=mat("Waxed end grain",(.18,.075,.035),.54)
brass=mat("Brushed brass",(.65,.415,.16),.32,.68)
copper=mat("Contact copper",(.64,.26,.096),.30,.72)
steel=mat("Pewter",(.50,.55,.54),.32,.74)
cream=mat("Bone",(.87,.79,.59),.49)
ink=mat("Blue black",(.024,.047,.046),.53)
teal=mat("Kiln green",(.035,.245,.185),.32,.34)
navy=mat("Midnight case",(.037,.087,.138),.38,.26)
burgundy=mat("Oxblood leather",(.34,.061,.037),.59)
paper=mat("Chit paper",(.82,.71,.51),.81)
paper2=mat("Dark ticket edge",(.55,.42,.264),.7)
red=mat("Cinnabar",(.71,.105,.045),.35,.19)
wax=mat("Delivery wax",(.57,.078,.036),.27,.07)
bulb=mat("Milk glass",(.93,.72,.38),.25,.08)

def empty(name, pos=(0,0,0), parent=None):
    obj=bpy.data.objects.new(name,None)
    bpy.context.collection.objects.link(obj)
    obj.parent=parent
    obj.location=pos
    return obj

def finish(o, name, p, loc, m):
    o.name=name
    o.parent=p
    o.location=loc
    o.data.materials.append(m)
    return o

def box(p, m, loc, dims, r=.001):
    bpy.ops.mesh.primitive_cube_add(size=1)
    o=bpy.context.object
    for v in o.data.vertices:
        for i in range(3): v.co[i]*=dims[i]
    if r>0:
        mod=o.modifiers.new("Worn edges","BEVEL")
        mod.width=min(r,min(dims)*.4)
        mod.segments=3
        mod.harden_normals=True
        normals=o.modifiers.new("Weighted normals","WEIGHTED_NORMAL")
    return finish(o,"Joinery",p,loc,m)

def cyl(p,m,loc,r,h,n=28,rotation=None):
    bpy.ops.mesh.primitive_cylinder_add(vertices=n,radius=r,depth=h)
    o=finish(bpy.context.object,"Turned",p,loc,m)
    if rotation:o.rotation_euler=rotation
    for face in o.data.polygons:face.use_smooth=len(face.vertices)==4
    return o

def rod(p,m,a,b,r):
    a,b=Vector(a),Vector(b)
    o=cyl(p,m,(a+b)/2,r,(b-a).length,12)
    o.rotation_euler=(b-a).to_track_quat('Z','Y').to_euler()
    return o

def orb(p,m,loc,dimensions):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=24,ring_count=12,radius=1)
    o=finish(bpy.context.object,"Glass",p,loc,m)
    o.scale=tuple(s/2 for s in dimensions)
    for f in o.data.polygons:f.use_smooth=True
    return o

def face(p,m,x,y,z,r,h):
    return cyl(p,m,(x,y,z),r,h,32,(pi/2,0,0))

def motto(p,cn,en,m,loc,size,rotation=(pi/2,0,0)):
    curve=bpy.data.curves.new("Type","FONT")
    curve.body=cn if CN else en
    if CN:curve.font=CN
    curve.size=size
    curve.align_x='CENTER'
    curve.align_y='CENTER'
    curve.extrude=.00005
    o=bpy.data.objects.new("Lettering",curve)
    bpy.context.collection.objects.link(o)
    o.parent=p
    o.location=loc
    o.rotation_euler=rotation
    curve.materials.append(m)
    bpy.context.view_layer.objects.active=o
    o.select_set(True)
    bpy.ops.object.convert(target='MESH')
    o.select_set(False)

f=Path('/System/Library/Fonts/STHeiti Medium.ttc')
CN=bpy.data.fonts.load(str(f)) if f.exists() else None
shelf=empty("HarborOrderShelf")
joinery=empty("JoineryAndTickets",parent=shelf)
# Back row is high enough to clear both front radios even at seated eye level.
box(joinery,wood,(0,0,.007),(.404,.223,.014),.004)
box(joinery,edge,(0,-.108,.023),(.407,.009,.028),.002)
box(joinery,wood,(0,.050,.125),(.404,.112,.013),.003)
box(joinery,trim,(0,.103,.080),(.402,.010,.145),.003)
for x in [-.198,.198]:
    box(joinery,edge,(x,.041,.08),(.010,.126,.155),.004)
    box(joinery,trim,(x,-.062,.029),(.010,.09,.044),.004)
    for z in [.024,.124]:
        face(joinery,brass,x,-.023,z,.0024,.0015)
# A real folded table bracket under the rack supports the overhanging front.
for x in [-.15,.15]:
    box(joinery,ink,(x,0,-.012),(.014,.155,.026),.003)
    rod(joinery,brass,(x,-.06,-.014),(x,.061,-.088),.004)
    box(joinery,ink,(x,.065,-.041),(.018,.013,.089),.002)
# Tucked repair slips drape over the tier fronts.
placements=[
    ("Radio",-.132,-.062,.014,.041,"调台","TUNE"),("Contact",0,-.063,.014,.040,"供电","CELL"),
    ("Reel",.137,-.054,.014,.037,"泄力","DRAG"),("Lamp",-.100,.050,.1315,.056,"灯座","LAMP"),
    ("Clock",.10,.050,.1315,.050,"校时","TIME")]
owners={}
for name,x,y,z,center,label,eng in placements:
    lift=empty("Order"+name,(x,y,z+center),shelf)
    owners[name]=empty(name+"Rest",(0,0,-center),lift)
    fy=-.111 if z<.1 else -.008
    # A narrow paper tab slips over each shelf lip, secured by one tiny tack.
    box(joinery,paper,(x,fy,z+.003),(.066,.014,.0011),.0003)
    box(joinery,paper,(x,fy-.0068,z-.005),(.066,.0015,.018),.0003)
    motto(joinery,label,eng,ink,(x,fy-.0078,z-.0055),.014)
    face(joinery,brass,x-.027,fy-.0081,z-.001,.002,.001)
    # A physically separate red wax seal appears on the docket when delivered.
    seal=empty("Seal"+name,(x+.025,fy-.010,z-.007),shelf)
    face(seal,wax,0,0,0,.0083,.0025)
    rod(seal,cream,(-.004,-.002,0),(-.001,-.002,-.003),.001)
    rod(seal,cream,(-.001,-.002,-.003),(.0045,-.002,.0035),.001)

# Lacquered tuner with ferrite mast, ivory speaker bars, and station pointer.
p=owners['Radio']
box(p,burgundy,(0,0,.038),(.100,.051,.072),.008)
box(p,brass,(0,-.025,.041),(.093,.004,.064),.003)
box(p,navy,(0,-.028,.041),(.089,.004,.060),.003)
for i in range(6):
    box(p,cream,(-.017,-.0305,.024+i*.0055),(.041,.002,.002),.0005)
box(p,ink,(.018,-.0305,.059),(.040,.0015,.009),.0008)
for i in range(7):
    box(p,cream,(.002+i*.005,-.032,.059),(.0009,.0015,.004),0)
box(p,red,(.016,-.033,.059),(.0018,.0013,.007),.0004)
for z in [.026,.043]:
    face(p,brass,.026,-.033,z,.008,.006)
    box(p,cream,(.028,-.0365,z+.002),(.002,.001,.006),0)
rod(p,steel,(.028,.014,.073),(.042,.015,.120),.0017)
orb(p,brass,(.043,.015,.12),(.006,.006,.006))

# Field set presented back-first with removable battery door and visible cell ends.
p=owners['Contact']
box(p,teal,(0,0,.038),(.094,.048,.069),.007)
box(p,ink,(0,-.0245,.035),(.074,.004,.048),.003)
for x in [-.019,0,.019]:
    cyl(p,steel,(x,-.028,.037),.0072,.035)
    cyl(p,copper,(x,-.028,.056),.005,.003)
for i in range(3):
    rod(p,copper,(.027+i*.0025,-.034,.016),(.030+i*.0025,-.034,.022),.0011)
door=box(p,teal,(.037,-.032,.031),(.030,.005,.049),.002)
door.rotation_euler.y=radians(-12)
for z in [.022,.026,.030]:
    box(p,brass,(.042,-.035,z),(.012,.0015,.001),0)
for x in [-.028,.028]:
    box(p,ink,(x,0,.079),(.005,.008,.017),.002)
box(p,burgundy,(0,0,.086),(.060,.008,.006),.003)

# Anglepoise lamp, hinged elongated stem and open flared shade.
p=owners['Lamp']
cyl(p,ink,(0,0,.005),.034,.010)
cyl(p,teal,(0,0,.013),.029,.008)
rod(p,brass,(0,0,.013),(-.012,.006,.082),.004)
rod(p,teal,(-.012,.006,.082),(.010,-.007,.110),.0045)
face(p,brass,-.012,.005,.083,.006,.009)
# Conical profile, underside ivory so the lamp reads clearly from below.
bpy.ops.mesh.primitive_cone_add(vertices=36,radius1=.026,radius2=.009,depth=.026)
shade=finish(bpy.context.object,"EnamelShade",p,(.016,-.016,.098),teal)
shade.rotation_euler.x=radians(-17)
cyl(p,cream,(.016,-.019,.086),.023,.002,rotation=(radians(-17),0,0))
orb(p,bulb,(.016,-.020,.083),(.018,.018,.017))

# Stepped brass mantel clock, an ivory dial under the arched top.
p=owners['Clock']
box(p,trim,(0,0,.007),(.084,.056,.014),.003)
box(p,brass,(0,0,.016),(.078,.05,.005),.0013)
box(p,wood,(0,0,.043),(.069,.044,.05),.005)
face(p,wood,0,0,.064,.035,.044)
face(p,brass,0,-.024,.062,.030,.006)
face(p,cream,0,-.028,.062,.0267,.003)
for i in range(12):
    a=2*pi*i/12
    rod(p,ink,(.021*sin(a),-.030,.062+.021*cos(a)),(.024*sin(a),-.030,.062+.024*cos(a)),.0009)
rod(p,ink,(0,-.031,.062),(-.012,-.031,.073),.0017)
rod(p,ink,(0,-.032,.062),(.006,-.032,.082),.0013)
face(p,red,0,-.033,.062,.0024,.0012)

# Collect the actual fishing order Chassis, Spool and Crank on a common miniature shoe.
p=owners['Reel']
for name,offset,pitch in [('reel_chassis',(0,0,0),0),('reel_spool',(.045,0,.161),-90),
                          ('reel_crank',(0,-.068,.09),0)]:
    before=set(bpy.context.scene.objects)
    bpy.ops.import_scene.gltf(filepath=str(OUT.parent/(name+'.glb')))
    roots=[o for o in set(bpy.context.scene.objects)-before if not o.parent]
    holder=empty("MiniatureMount",tuple(.41*v for v in offset),p)
    holder.scale=(.41,.41,.41)
    holder.rotation_euler[2]=radians(pitch)
    for o in roots:o.parent=holder

# Collapse decorative parts into unit-scale visual meshes. Parents remain identity EC owners,
# giving each object a stable grab/pick origin independent of material batching.
def bake(group,label):
    bpy.context.view_layer.update()
    group_inv=group.matrix_world.inverted()
    meshes=[]
    deps=bpy.context.evaluated_depsgraph_get()
    for original in list(group.children_recursive):
        if original.type != 'MESH': continue
        evaluated=original.evaluated_get(deps)
        data=bpy.data.meshes.new_from_object(evaluated,depsgraph=deps)
        data.transform(group_inv @ original.matrix_world)
        new=bpy.data.objects.new(label,data)
        bpy.context.collection.objects.link(new)
        meshes.append(new)
    for old in reversed(list(group.children_recursive)):
        bpy.data.objects.remove(old,do_unlink=True)
    bpy.ops.object.select_all(action='DESELECT')
    for o in meshes:o.select_set(True)
    bpy.context.view_layer.objects.active=meshes[0]
    bpy.ops.object.join()
    merged=bpy.context.object
    merged.name=label
    merged.parent=group

bake(joinery,"Shelf")
for name,*unused in placements:
    bake(bpy.data.objects["Order"+name],name+"Model")
    bake(bpy.data.objects["Seal"+name],name+"Seal")
OUT.parent.mkdir(exist_ok=True)
bpy.ops.export_scene.gltf(filepath=str(OUT),export_format='GLB',export_animations=False,export_yup=True)
