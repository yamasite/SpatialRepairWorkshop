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

def gear(name,pos,radius,parent="Root"):
    if parent=="Root":
        group(name,pos)
        parent="Root/"+name
    part("Cylinder",name+"_disc",(0,0,0),(radius*1.8,0.014,radius*1.8),brass,(90,0,0),parent)
    part("Cylinder",name+"_hub",(0,0,0.010),(0.017,0.008,0.017),dark,(90,0,0),parent)
    for i in range(12):
        a=i*math.pi/6
        part("Cube",name+"_tooth_"+str(i),(radius*math.cos(a),radius*math.sin(a),0),(0.015,0.009,0.014),brass,(0,0,i*30),parent)

gear("clock_gear",(0,0,0),0.034,"Root/clock_gear")
g=se.scene.get_entity("Root/clock_gear")
g.set_position(-0.25,0.859,-0.91)
g.set_rotation(-90,0,0)
for i in range(12):
    a=i*math.pi/6
    part("Cube","clock_tick_"+str(i),(0.055+0.09*math.sin(a),1.17+0.09*math.cos(a),-1.021),(0.005,0.014 if i%3==0 else 0.009,0.003),dark,(0,0,-i*30))
# Three separated amber guides expose the missing gear location without filling it.
for i in range(3):
    a=(i*120+30)*math.pi/180
    part("Cube","clock_slot_guide_"+str(i),(0.046*math.cos(a),0.046*math.sin(a),0),(0.014,0.005,0.008),orange,(0,0,i*120+30),"Root/clock_gear_slot")
se.scene.flush_scene_state()
if not se.scene.save_current():
    raise Exception("save failed")
se.set_output({"createdCount":len(created),"saved":True})

