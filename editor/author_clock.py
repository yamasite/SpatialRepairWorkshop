import spatial_editor as se
if not se.scene.create("Clock"):
    raise Exception("Clock scene exists or cannot create")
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

part("Cube","clock_plinth",(0.055,0.86,-1.085),(0.32,0.04,0.17),wood)
part("Cube","clock_case_back",(0.055,1.045,-1.125),(0.265,0.33,0.06),wood)
part("Cylinder","clock_case_arch",(0.055,1.17,-1.105),(0.265,0.10,0.265),wood,(90,0,0))
part("Cube","clock_mechanism_back",(0.055,0.976,-1.088),(0.235,0.18,0.012),dark)
for x,n in [(-0.082,"left"),(0.192,"right")]:
    part("Cube","clock_pillar_"+n,(x,1.02,-1.05),(0.020,0.28,0.08),wood)
part("Cylinder","clock_dial_bezel",(0.055,1.17,-1.045),(0.236,0.024,0.236),brass,(90,0,0))
part("Cylinder","clock_dial",(0.055,1.17,-1.029),(0.215,0.008,0.215),cream,(90,0,0))
# Hands parent pivots are at dial center for actual calibration.
group("clock_hands",(0.055,1.17,-1.017))
part("Cube","clock_hour_hand",(-0.024,0.015,0),(0.060,0.009,0.006),dark,(0,0,-32),"Root/clock_hands")
part("Cube","clock_minute_hand",(0.015,0.036,0.004),(0.007,0.078,0.006),dark,(0,0,-23),"Root/clock_hands")
part("Cylinder","clock_hand_pin",(0,0,0.010),(0.018,0.010,0.018),brass,(90,0,0),"Root/clock_hands")
part("Cube","clock_pendulum_rod",(0.055,0.93,-1.024),(0.006,0.075,0.008),brass)
part("Cylinder","clock_pendulum_bob",(0.055,0.895,-1.018),(0.036,0.012,0.036),brass,(90,0,0))
group("clock_gear_slot",(0.055,0.994,-1.006))
part("Cylinder","clock_gear_socket",(0,0,-0.010),(0.073,0.008,0.073),dark,(90,0,0),"Root/clock_gear_slot")
part("Cylinder","clock_gear_axle",(0,0,0.006),(0.012,0.027,0.012),brass,(90,0,0),"Root/clock_gear_slot")
part("Cylinder","clock_calibration_knob",(0.172,0.929,-1.004),(0.037,0.023,0.037),brass,(90,0,0))
part("Cube","clock_calibration_mark",(0.172,0.940,-0.990),(0.004,0.014,0.003),dark)
part("Cube","clock_parts_tray",(-0.25,0.846,-0.91),(0.14,0.012,0.10),dark)
group("clock_gear",(-0.25,0.873,-0.91))
se.scene.flush_scene_state()
if not se.scene.save_current():
    raise Exception("clock save failed")
se.set_output({"createdCount":len(created),"saved":True})

