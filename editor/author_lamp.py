import spatial_editor as se
import math
se.set_output("start")
created=[]
def part(kind,name,pos,size,color,rot=(0,0,0),parent="Root"):
    e=se.scene.create_entity(kind,name,parent)
    if e is None:
        raise Exception("creation failed: "+name)
    e.set_position(*pos)
    e.set_scale(size[0]/0.2,size[1]/0.2,size[2]/0.2)
    e.set_rotation(*rot)
    e.set_color(color[0],color[1],color[2],1)
    created.append(name)
    return e
def group(name,pos,parent="Root"):
    e=se.scene.create_entity("Scope",name,parent)
    if e is None:
        raise Exception("group failed: "+name)
    e.set_position(*pos)
    return e
wood=(0.34,0.20,0.11)
dark=(0.10,0.13,0.16)
brass=(0.78,0.55,0.23)
cream=(0.94,0.87,0.69)
teal=(0.08,0.42,0.36)
orange=(0.96,0.47,0.12)
part("Cube","repair_workbench_top",(0,0.82,-1.05),(0.82,0.04,0.50),wood)

# Base frame leaves a real accessible recess in the forward edge.
part("Cube","lamp_base",(0.06,0.866,-1.12),(0.22,0.052,0.15),teal)
part("Cube","lamp_base_left",(-0.012,0.866,-1.018),(0.076,0.052,0.054),teal)
part("Cube","lamp_base_right",(0.132,0.866,-1.018),(0.076,0.052,0.054),teal)
part("Cube","lamp_fuse_slot",(0.06,0.851,-1.018),(0.060,0.014,0.054),dark)
for x,n in [(0.033,"left"),(0.087,"right")]:
    part("Cube","lamp_contact_"+n,(x,0.866,-1.018),(0.008,0.014,0.028),brass)
part("Cylinder","lamp_stem",(0.10,1.04,-1.16),(0.021,0.30,0.021),dark)
part("Sphere","lamp_hinge",(0.10,1.18,-1.16),(0.038,0.038,0.038),brass)
part("Cylinder","lamp_arm",(0.015,1.235,-1.16),(0.018,0.21,0.018),dark,(0,0,57))
part("Sphere","lamp_shade_joint",(-0.073,1.292,-1.16),(0.026,0.026,0.026),brass)
# Cone tip +Y, broad opening -Y; opening disk sits just beneath cap.
part("Cone","lamp_shade",(-0.073,1.245,-1.16),(0.22,0.11,0.22),teal)
part("Cylinder","lamp_shade_rim",(-0.073,1.185,-1.16),(0.225,0.012,0.225),brass)
part("Cylinder","lamp_shade_inner",(-0.073,1.177,-1.16),(0.202,0.004,0.202),cream)
part("Sphere","lamp_bulb",(-0.073,1.156,-1.16),(0.042,0.042,0.042),cream)
part("Cylinder","lamp_switch",(0.14,0.904,-1.145),(0.024,0.023,0.024),brass)
part("Cube","lamp_switch_mark",(0.14,0.918,-1.145),(0.004,0.003,0.013),dark)
part("Cube","lamp_parts_tray",(-0.26,0.846,-0.91),(0.135,0.012,0.09),dark)
# Existing identity-scale pickup parent; children move as one assembled fuse.
part("Cylinder","lamp_fuse_ceramic",(0,0,0),(0.019,0.060,0.019),cream,(0,0,-90),"Root/lamp_fuse")
for x,n in [(-0.029,"left"),(0.029,"right")]:
    part("Cylinder","lamp_fuse_cap_"+n,(x,0,0),(0.025,0.018,0.025),brass,(0,0,-90),"Root/lamp_fuse")
part("Cube","lamp_fuse_band",(0,0.010,0),(0.014,0.003,0.011),orange,parent="Root/lamp_fuse")
for x in [-0.025,0.145]:
    part("Cylinder","lamp_base_screw_"+str(len(created)),(x,0.895,-1.13),(0.009,0.005,0.009),brass)
se.scene.flush_scene_state()
if not se.scene.save_current():
    raise Exception("lamp save failed")
se.set_output({"createdCount":len(created),"saved":True,"scene":se.scene.current()})

